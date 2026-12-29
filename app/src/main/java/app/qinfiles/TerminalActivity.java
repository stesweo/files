package app.qinfiles;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Environment;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;

import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A terminal running Android's own shell in a folder, on the Termux terminal that Prism uses. It can
 * do what this app can: work with files in shared storage.
 */
public class TerminalActivity extends Screen implements TerminalSessionClient, TerminalViewClient {
    private TerminalView view;
    private TerminalSession session;
    private int size;
    private boolean held;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String at = getIntent().getStringExtra("path");
        File dir = at == null ? Environment.getExternalStorageDirectory() : new File(at);
        if (!dir.isDirectory()) dir = Environment.getExternalStorageDirectory();
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        view = new TerminalView(this, null);
        size = Theme.px(18);
        view.setTextSize(size);
        view.setTerminalViewClient(this);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setKeepScreenOn(true);
        view.setPadding(Theme.px(6), Theme.px(4), Theme.px(6), 0);
        root.addView(view, Ui.lp(Ui.MATCH, 0, 1f));
        root.addView(Ui.hint(this, "OK: enter  hold #: menu"));
        setContentView(root);
        String[] env = {"TERM=xterm-256color", "HOME=" + getFilesDir().getAbsolutePath(),
                "TMPDIR=" + getCacheDir().getAbsolutePath(), "PATH=" + System.getenv("PATH"),
                "ANDROID_ROOT=" + System.getenv("ANDROID_ROOT"), "ANDROID_DATA=" + System.getenv("ANDROID_DATA"),
                "EXTERNAL_STORAGE=" + Environment.getExternalStorageDirectory().getPath()};
        session = new TerminalSession("/system/bin/sh", dir.getAbsolutePath(), new String[]{"sh"}, env, 2000, this);
        view.attachSession(session);
        view.requestFocus();
    }

    private void keyboard() {
        view.requestFocus();
        getSystemService(InputMethodManager.class).showSoftInput(view, 0);
    }

    @Override
    void openMenu() {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Keyboard", () -> ui.postDelayed(this::keyboard, 200));
        m.put("Type a command", () -> form("Command", new String[]{"For example: ls -l"}, new String[]{""}, -1,
                v -> session.write(v[0] + "\r")));
        m.put("Paste", () -> onPasteTextFromClipboard(session));
        m.put("Tab (complete)", () -> session.write("\t"));
        m.put("Stop (Ctrl+C)", () -> session.write("\u0003"));
        m.put("Previous command", () -> session.write("\u001b[A"));
        m.put("Clear", () -> session.write("\u000c"));
        m.put("Bigger text", () -> view.setTextSize(size += 2));
        m.put("Smaller text", () -> view.setTextSize(size = Math.max(10, size - 2)));
        m.put("Close terminal", this::finish);
        Ui.menu(this, "Terminal", m);
    }

    /** A short press of # types it; holding it opens the menu. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() != KeyEvent.KEYCODE_POUND) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) held = false;
            else if (!held) {
                held = true;
                openMenu();
            }
        } else if (!held) {
            session.write("#");
        }
        return true;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (session != null) session.finishIfRunning();
    }

    @Override public void onTextChanged(TerminalSession s) { view.onScreenUpdated(); }
    @Override public void onTitleChanged(TerminalSession s) {}
    @Override public void onSessionFinished(TerminalSession s) { finish(); }

    @Override
    public void onCopyTextToClipboard(TerminalSession s, String text) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("terminal", text));
    }

    @Override
    public void onPasteTextFromClipboard(TerminalSession s) {
        ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
        if (c != null && c.getItemCount() > 0 && session.getEmulator() != null) {
            session.getEmulator().paste(c.getItemAt(0).coerceToText((Context) this).toString());
        }
    }

    @Override public void onBell(TerminalSession s) {}
    @Override public void onColorsChanged(TerminalSession s) {}
    @Override public void onTerminalCursorStateChange(boolean state) {}
    @Override public void setTerminalShellPid(TerminalSession s, int pid) {}
    @Override public Integer getTerminalCursorStyle() { return 0; }

    @Override public float onScale(float scale) { return 1f; }
    @Override public void onSingleTapUp(MotionEvent e) { keyboard(); }
    @Override public boolean shouldBackButtonBeMappedToEscape() { return false; }
    @Override public boolean shouldEnforceCharBasedInput() { return true; }
    @Override public boolean shouldUseCtrlSpaceWorkaround() { return false; }
    @Override public boolean shouldSupportClipboardKeybindings() { return true; }
    @Override public boolean isTerminalViewSelected() { return true; }
    @Override public void copyModeChanged(boolean on) {}
    @Override public boolean onKeyDown(int code, KeyEvent e, TerminalSession s) { return false; }
    @Override public boolean onKeyUp(int code, KeyEvent e) { return super.onKeyUp(code, e); }
    @Override public boolean onLongPress(MotionEvent e) { return false; }
    @Override public boolean readControlKey() { return false; }
    @Override public boolean readAltKey() { return false; }
    @Override public boolean readShiftKey() { return false; }
    @Override public boolean readFnKey() { return false; }
    @Override public boolean onCodePoint(int codePoint, boolean ctrl, TerminalSession s) { return false; }
    @Override public void onEmulatorSet() {}
    @Override public void logError(String tag, String m) {}
    @Override public void logWarn(String tag, String m) {}
    @Override public void logInfo(String tag, String m) {}
    @Override public void logDebug(String tag, String m) {}
    @Override public void logVerbose(String tag, String m) {}
    @Override public void logStackTraceWithMessage(String tag, String m, Exception e) {}
    @Override public void logStackTrace(String tag, Exception e) {}
}
