package app.qinfiles;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaScannerConnection;
import android.text.InputType;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.EditText;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** What all screens share: the theme, a worker thread and the menu keys. */
abstract class Screen extends Activity {
    static final ExecutorService io = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        Archive.sevenZip = getApplicationInfo().nativeLibraryDir + "/lib7za.so";
        Theme.bars(getWindow());
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** File work that may fail; returns what to tell the user. */
    interface Task {
        String run() throws Exception;
    }

    private static final ExecutorService jobs = Executors.newSingleThreadExecutor();

    /** Runs [task] behind a "working" panel, then says what it returned. */
    void work(String what, Task task) {
        work(what, task, null);
    }

    void work(String what, Task task, Runnable after) {
        Dialog d = new Dialog(this);
        LinearLayout box = panel(d, what + "...");
        d.setCancelable(false);
        d.show();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        jobs.execute(() -> {
            Fs.cancelled = false;
            String said;
            boolean ok = false;
            try {
                said = task.run();
                ok = true;
            } catch (Exception | OutOfMemoryError e) {
                said = what + " failed" + (e.getMessage() == null ? "" : ": " + e.getMessage());
            }
            String s = said;
            boolean good = ok;
            ui.post(() -> {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (isDestroyed()) return;
                d.dismiss();
                if (s != null) toast(s);
                if (good && after != null) after.run();
            });
        });
    }

    private LinearLayout panel(Dialog d, String head) {
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = Ui.column(this);
        box.setBackground(Theme.shape(0xFF1F1F22, 0, 0, 7));
        box.setPadding(Theme.px(16), Theme.px(14), Theme.px(16), Theme.px(14));
        box.addView(Ui.text(this, head, 18, Theme.dim));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        d.setContentView(scroll);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        d.getWindow().setLayout(Theme.px(440), Ui.WRAP);
        return box;
    }

    private TextView button(String name, Runnable action) {
        TextView t = Ui.text(this, name, 20, Theme.text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Theme.px(12), 0, Theme.px(12));
        t.setBackground(Theme.shape(Theme.cardHi, Theme.line, 1, 6));
        t.setFocusable(true);
        t.setDefaultFocusHighlightEnabled(false);
        t.setForeground(Ui.selector());
        t.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = Ui.lp(Ui.MATCH, Ui.WRAP);
        p.topMargin = Theme.px(8);
        t.setLayoutParams(p);
        return t;
    }

    /** A dialog of text fields; [secret] is the index of a password field, or -1. */
    void form(String head, String[] labels, String[] start, int secret, Consumer<String[]> then) {
        Dialog d = new Dialog(this);
        LinearLayout box = panel(d, head);
        EditText[] fields = new EditText[labels.length];
        for (int i = 0; i < labels.length; i++) {
            EditText f = new EditText(this);
            f.setSingleLine(true);
            f.setTypeface(Theme.regular);
            f.setTextColor(Theme.text);
            f.setHintTextColor(Theme.dim);
            f.setHint(labels[i]);
            if (i == secret) f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            f.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            f.setText(start[i]);
            box.addView(f);
            fields[i] = f;
        }
        box.addView(button("OK", () -> {
            String[] out = new String[fields.length];
            for (int i = 0; i < out.length; i++) out[i] = fields[i].getText().toString().trim();
            d.dismiss();
            then.accept(out);
        }));
        d.show();
        if (fields.length > 0) fields[0].requestFocus();
    }

    /** Text to read, with a button to copy it and, if [save] is given, one to keep it as a file. */
    void textBox(String head, String body, File save) {
        Dialog d = new Dialog(this);
        LinearLayout box = panel(d, head);
        TextView t = Ui.text(this, body, 17, Theme.text);
        t.setPadding(0, Theme.px(10), 0, Theme.px(4));
        t.setLineSpacing(Theme.px(5), 1f);
        box.addView(button("Copy", () -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(head, body));
            toast("Copied");
        }));
        if (save != null) box.addView(button("Save as text file", () -> {
            try {
                File to = Fs.free(save.getParentFile(), save.getName(), false);
                Files.write(to.toPath(), body.getBytes(StandardCharsets.UTF_8));
                toast("Saved " + to.getName());
                d.dismiss();
            } catch (IOException e) {
                toast("Cannot save here");
            }
        }));
        box.addView(t);
        d.show();
    }

    /** Tells Android's media index about a new file. */
    void scan(File f) {
        MediaScannerConnection.scanFile(getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
    }

    /** The Menu key, or holding #. */
    void openMenu() {}

    /** Holding # opens the menu, except while typing, where # belongs to the keyboard. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_POUND && !(getCurrentFocus() instanceof EditText)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 1) openMenu();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_MENU) {
            openMenu();
            return true;
        }
        return super.onKeyUp(code, e);
    }
}
