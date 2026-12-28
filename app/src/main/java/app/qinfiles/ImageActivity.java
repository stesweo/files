package app.qinfiles;

import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Animatable;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Shows a picture; Left and Right step through the others in its folder. OK turns it. */
public class ImageActivity extends Screen {
    private final List<File> others = new ArrayList<>();
    private ImageView view;
    private TextView title;
    private int at;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri uri = getIntent().getData();
        if (uri == null) {
            finish();
            return;
        }
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        title = Ui.text(this, "", 17, Theme.dim);
        Ui.oneLine(title);
        title.setPadding(Theme.px(12), Theme.px(10), Theme.px(12), Theme.px(8));
        root.addView(title);
        view = new ImageView(this);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setOnClickListener(v -> view.setRotation((view.getRotation() + 90) % 360));
        root.addView(view, Ui.lp(Ui.MATCH, 0, 1f));
        root.addView(Ui.hint(this, "LEFT/RIGHT: next  OK: turn"));
        setContentView(root);
        view.requestFocus();

        String path = getIntent().getStringExtra("path");
        if (path != null && Share.uri(new File(path)).equals(uri)) {
            File f = new File(path);
            for (File o : Fs.list(f.getParentFile(), Prefs.on(this, Prefs.HIDDEN), Prefs.sort(this))) {
                if (o.isFile() && Fs.IMAGE.equals(Fs.kind(o.getName()))) others.add(o);
            }
            at = Math.max(0, others.indexOf(f));
        }
        show(uri);
    }

    private void show(Uri uri) {
        String name = uri.getLastPathSegment();
        title.setText(others.size() > 1 ? (at + 1) + "/" + others.size() + "  " + name : name);
        view.setRotation(0);
        view.setImageDrawable(null);
        int max = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels) * 2;
        int wanted = at;
        io.execute(() -> {
            Drawable d = null;
            try {
                d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(getContentResolver(), uri),
                        (dec, info, src) -> {
                            int big = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                            if (big > max) dec.setTargetSampleSize((big + max - 1) / max);
                        });
            } catch (Exception | OutOfMemoryError ignored) {
                // Reported below.
            }
            Drawable done = d;
            ui.post(() -> {
                if (wanted != at) return;
                view.setImageDrawable(done);
                if (done instanceof Animatable) ((Animatable) done).start();
                if (done == null) title.setText("Cannot show " + name);
            });
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && others.size() > 1) {
                at = (at + (k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : others.size() - 1)) % others.size();
                show(Share.uri(others.get(at)));
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
