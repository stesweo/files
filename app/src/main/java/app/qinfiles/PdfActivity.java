package app.qinfiles;

import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.KeyEvent;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** PDF pages: Left and Right turn, Up and Down scroll, OK zooms. */
public class PdfActivity extends Screen {
    private PdfRenderer pdf;
    private ImageView view;
    private ScrollView down;
    private HorizontalScrollView across;
    private TextView title;
    private int at, zoom = 1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri uri = getIntent().getData();
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        title = Ui.text(this, "", 17, Theme.dim);
        title.setPadding(Theme.px(12), Theme.px(8), Theme.px(12), Theme.px(8));
        root.addView(title);
        view = new ImageView(this);
        view.setAdjustViewBounds(true);
        across = new HorizontalScrollView(this);
        across.addView(view);
        down = new ScrollView(this);
        down.addView(across);
        root.addView(down, Ui.lp(Ui.MATCH, 0, 1f));
        root.addView(Ui.hint(this, "LEFT/RIGHT: page  OK: zoom"));
        setContentView(root);
        view.setOnClickListener(v -> zoom());
        try {
            ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(uri, "r");
            pdf = new PdfRenderer(fd);
            draw();
        } catch (Exception e) {
            title.setText("Cannot open this PDF. It may be locked or damaged.");
        }
    }

    private void zoom() {
        zoom = zoom == 1 ? 2 : 1;
        draw();
    }

    private void draw() {
        if (pdf == null || pdf.getPageCount() == 0) return;
        title.setText((at + 1) + " / " + pdf.getPageCount());
        try (PdfRenderer.Page page = pdf.openPage(at)) {
            int w = getResources().getDisplayMetrics().widthPixels * zoom;
            int h = Math.min(Math.round(w * (float) page.getHeight() / page.getWidth()), 4096);
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(0xFFFFFFFF);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            view.setImageBitmap(bmp);
        } catch (RuntimeException | OutOfMemoryError e) {
            title.setText("Cannot show page " + (at + 1));
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN;
        if (pdf == null) return super.dispatchKeyEvent(e);
        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int to = at + (k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            if (press && to >= 0 && to < pdf.getPageCount()) {
                at = to;
                draw();
                down.scrollTo(0, 0);
                across.scrollTo(0, 0);
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (press) down.smoothScrollBy(0, (k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1) * down.getHeight() / 2);
            return true;
        }
        // While zoomed, 4 and 6 move sideways.
        if (k == KeyEvent.KEYCODE_4 || k == KeyEvent.KEYCODE_6) {
            if (press) across.smoothScrollBy((k == KeyEvent.KEYCODE_6 ? 1 : -1) * across.getWidth() / 2, 0);
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
            if (e.getAction() == KeyEvent.ACTION_UP) zoom();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pdf != null) pdf.close();
    }
}
