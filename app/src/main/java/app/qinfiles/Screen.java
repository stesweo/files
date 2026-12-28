package app.qinfiles;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.EditText;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** What all screens share: the theme, a worker thread and the menu keys. */
abstract class Screen extends Activity {
    static final ExecutorService io = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        Theme.bars(getWindow());
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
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
