package app.qinfiles;

import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads a text file, and edits it if it is one of ours, small enough and really UTF-8. */
public class TextActivity extends Screen {
    private static final int MAX = 256 * 1024;

    private EditText body;
    private TextView hint;
    private File file;
    private boolean editable, editing;
    private String saved = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri uri = getIntent().getData();
        if (uri == null) {
            finish();
            return;
        }
        String path = getIntent().getStringExtra("path");
        if (path != null && Share.uri(new File(path)).equals(uri)) file = new File(path);

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        TextView title = Ui.text(this, uri.getLastPathSegment(), 19, Theme.dim);
        Ui.oneLine(title);
        title.setPadding(Theme.px(14), Theme.px(12), Theme.px(14), Theme.px(8));
        root.addView(title);
        body = new EditText(this);
        body.setBackground(null);
        body.setGravity(Gravity.TOP);
        body.setTypeface(Theme.regular);
        body.setTextSize(TypedValue.COMPLEX_UNIT_PX, Theme.textPx(18));
        body.setTextColor(Theme.text);
        body.setPadding(Theme.px(14), 0, Theme.px(14), Theme.px(14));
        body.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        body.setShowSoftInputOnFocus(false);
        body.setKeyListener(null);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(body);
        root.addView(scroll, Ui.lp(Ui.MATCH, 0, 1f));
        hint = Ui.hint(this, "");
        root.addView(hint);
        setContentView(root);
        load(uri);
    }

    private void load(Uri uri) {
        io.execute(() -> {
            String text;
            boolean whole = false, clean = false;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; out.size() <= MAX && (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                byte[] data = out.toByteArray();
                whole = data.length <= MAX;
                text = new String(data, 0, Math.min(data.length, MAX), StandardCharsets.UTF_8);
                try {
                    StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data));
                    clean = true;
                } catch (CharacterCodingException ignored) {
                    // Saving would damage it, so it stays read only.
                }
            } catch (Exception e) {
                text = "Cannot read this file";
            }
            String s = text;
            boolean can = file != null && whole && clean && !Open.temporary(this, file);
            boolean cut = !whole;
            ui.post(() -> {
                saved = s;
                editable = can;
                body.setText(s);
                hint.setText(can ? "MENU or hold #: edit" : cut ? "First 256 KB, read only" : "Read only");
                body.requestFocus();
            });
        });
    }

    private void edit() {
        editing = true;
        body.setKeyListener(android.text.method.TextKeyListener.getInstance());
        body.setRawInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.setShowSoftInputOnFocus(true);
        body.requestFocus();
        hint.setText("MENU: save  BACK: close");
    }

    /** Writes beside the file first, so a failure leaves the old one whole. */
    private void save(boolean close) {
        String s = body.getText().toString();
        io.execute(() -> {
            boolean ok = false;
            File tmp = Fs.free(file.getParentFile(), "." + file.getName() + ".tmp", false);
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(s.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
                ok = true;
            } catch (Exception ignored) {
                // Reported below.
            }
            ok = ok && tmp.renameTo(file);
            if (!ok) tmp.delete();
            boolean done = ok;
            ui.post(() -> {
                toast(done ? "Saved" : "Could not save");
                if (done) {
                    saved = s;
                    if (close) finish();
                }
            });
        });
    }

    @Override
    void openMenu() {
        if (!editable) return;
        if (!editing) {
            edit();
            return;
        }
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Save", () -> save(false));
        m.put("Save and close", () -> save(true));
        Ui.menu(this, "Text", m);
    }

    @Override
    public void onBackPressed() {
        if (!editing || body.getText().toString().equals(saved)) {
            super.onBackPressed();
            return;
        }
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Save", () -> save(true));
        m.put("Discard", this::finish);
        m.put("Keep editing", () -> {});
        Ui.menu(this, "Unsaved changes", m);
    }
}
