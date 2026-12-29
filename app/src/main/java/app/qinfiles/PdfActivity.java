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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PDF pages: Left and Right turn, Up and Down scroll, OK zooms. For a file in shared storage the
 * menu edits it; every change is saved as a new file beside it.
 */
public class PdfActivity extends Screen {
    private PdfRenderer pdf;
    private ImageView view;
    private ScrollView down;
    private HorizontalScrollView across;
    private TextView title;
    private Bitmap shown;
    private File file;
    private String password;
    private int at, zoom = 1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri uri = getIntent().getData();
        String path = getIntent().getStringExtra("path");
        if (path != null && Share.uri(new File(path)).equals(uri)) file = new File(path);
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
        root.addView(Ui.hint(this, file == null ? "LEFT/RIGHT: page  OK: zoom"
                : "L/R: page  OK: zoom  hold #: edit"));
        setContentView(root);
        view.setOnClickListener(v -> zoom());
        try {
            ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(uri, "r");
            pdf = new PdfRenderer(fd);
            draw();
        } catch (SecurityException locked) {
            title.setText("This PDF has a password.");
            if (file != null) unlock();
        } catch (Exception e) {
            title.setText("Cannot open this PDF. It may be damaged.");
        }
    }

    /** A locked file is opened into a plain copy in the cache, only to show it. */
    private void unlock() {
        form("Password", new String[]{"Password"}, new String[]{""}, 0, v -> {
            File plain = new File(getCacheDir(), "open.pdf");
            work("Opening", () -> {
                PdfEdit.protect(file, v[0], null, plain);
                return null;
            }, () -> {
                password = v[0];
                try {
                    pdf = new PdfRenderer(ParcelFileDescriptor.open(plain, ParcelFileDescriptor.MODE_READ_ONLY));
                    draw();
                } catch (IOException e) {
                    title.setText("Cannot open this PDF.");
                }
                // The open handle keeps the pages readable; the plain copy does not stay on disk.
                plain.delete();
            });
        });
    }

    private void zoom() {
        zoom = zoom == 1 ? 2 : 1;
        draw();
    }

    private void draw() {
        if (pdf == null || pdf.getPageCount() == 0) return;
        title.setText((at + 1) + " / " + pdf.getPageCount());
        try (PdfRenderer.Page page = pdf.openPage(at)) {
            shown = render(page, getResources().getDisplayMetrics().widthPixels * zoom);
            view.setImageBitmap(shown);
        } catch (RuntimeException | OutOfMemoryError e) {
            title.setText("Cannot show page " + (at + 1));
        }
    }

    private static Bitmap render(PdfRenderer.Page page, int w) {
        int h = Math.min(Math.round(w * (float) page.getHeight() / page.getWidth()), 4096);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFFFFFFFF);
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        return bmp;
    }

    private interface Change {
        void to(File out) throws Exception;
    }

    private void change(String suffix, Change c) {
        String name = file.getName().replaceFirst("\\.[^.]+$", "");
        File to = Fs.free(Open.folderFor(this, file), name + " (" + suffix + ").pdf", false);
        work("Saving", () -> {
            c.to(to);
            scan(to);
            return "Saved " + to.getName();
        });
    }

    private static int[] without(int count, int skip) {
        int[] out = new int[count - 1];
        for (int i = 0, n = 0; i < count; i++) if (i != skip) out[n++] = i;
        return out;
    }

    /** "1-3, 7" as page indexes, or null if it is not that. */
    static int[] range(String typed, int count) {
        List<Integer> out = new ArrayList<>();
        for (String part : typed.split("[, ]+")) {
            if (part.isEmpty()) continue;
            if (!part.matches("\\d{1,5}(-\\d{1,5})?")) return null;
            String[] ends = part.split("-");
            int a = Integer.parseInt(ends[0]), b = Integer.parseInt(ends[ends.length - 1]);
            if (a < 1 || b > count || a > b) return null;
            for (int i = a; i <= b; i++) out.add(i - 1);
        }
        return out.isEmpty() ? null : out.stream().mapToInt(i -> i).toArray();
    }

    @Override
    void openMenu() {
        if (pdf == null || file == null) return;
        int page = at, count = pdf.getPageCount();
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Go to page", () -> form("Page 1 to " + count, new String[]{"Page"}, new String[]{""}, -1, v -> {
            int[] to = range(v[0], count);
            if (to == null) return;
            at = to[0];
            draw();
        }));
        m.put("Rotate this page", () -> change("rotated", out -> PdfEdit.rotate(file, password, page, out)));
        if (count > 1) {
            m.put("Delete this page", () -> change("page removed",
                    out -> PdfEdit.pages(file, password, without(count, page), out)));
            m.put("Move this page", () -> form("Move to position 1 to " + count, new String[]{"Position"},
                    new String[]{""}, -1, v -> {
                        int[] to = range(v[0], count);
                        if (to == null) {
                            toast("No such position");
                            return;
                        }
                        List<Integer> order = new ArrayList<>();
                        for (int i : without(count, page)) order.add(i);
                        order.add(to[0], page);
                        change("reordered", out -> PdfEdit.pages(file, password,
                                order.stream().mapToInt(i -> i).toArray(), out));
                    }));
        }
        m.put("Extract pages", () -> form("Pages, for example 1-3, 7", new String[]{"Pages"},
                new String[]{String.valueOf(page + 1)}, -1, v -> {
                    int[] keep = range(v[0], count);
                    if (keep == null) toast("No such pages");
                    else change("pages", out -> PdfEdit.pages(file, password, keep, out));
                }));
        m.put("Add text to this page", () -> form("Text", new String[]{"Text or signature name"},
                new String[]{""}, -1, v -> place(v[0], page)));
        m.put("Watermark all pages", () -> form("Watermark", new String[]{"Text"}, new String[]{""}, -1, v -> {
            if (!v[0].isEmpty()) {
                change("watermarked", out -> PdfEdit.text(file, password, -1, v[0], 0.5f, 0.5f, 0.8f,
                        0x55808080, out));
            }
        }));
        m.put("Add page numbers", () -> change("numbered", out -> PdfEdit.pageNumbers(file, password, out)));
        m.put("Make smaller", () -> change("smaller", out -> PdfEdit.compress(file, password, out)));
        m.put("Set a password", () -> form("New password", new String[]{"Password", "Again"},
                new String[]{"", ""}, 0, v -> {
                    if (v[0].isEmpty() || !v[0].equals(v[1])) toast("The passwords do not match");
                    else change("locked", out -> PdfEdit.protect(file, password, v[0], out));
                }));
        if (password != null) {
            m.put("Remove the password", () -> change("unlocked",
                    out -> PdfEdit.protect(file, password, null, out)));
        }
        m.put("Read text on this page (OCR)", this::ocr);
        m.put("Save this page as a picture", this::picture);
        Ui.menu(this, "Page " + (page + 1), m);
    }

    private void place(String words, int page) {
        if (words.isEmpty()) return;
        String[] where = {"Top left", "Top right", "Middle", "Bottom left", "Bottom right"};
        float[][] spot = {{0, 0}, {1, 0}, {0.5f, 0.5f}, {0, 1}, {1, 1}};
        Map<String, Runnable> m = new LinkedHashMap<>();
        for (int i = 0; i < where.length; i++) {
            float[] p = spot[i];
            float share = Math.min(0.6f, 0.022f * Math.max(4, words.length()));
            m.put(where[i], () -> change("text added",
                    out -> PdfEdit.text(file, password, page, words, p[0], p[1], share, 0xFF000000, out)));
        }
        Ui.menu(this, "Where", m);
    }

    private Bitmap sharp() {
        try (PdfRenderer.Page page = pdf.openPage(at)) {
            return render(page, 1800);
        }
    }

    private void ocr() {
        String name = file.getName().replaceFirst("\\.[^.]+$", "") + " page " + (at + 1) + ".txt";
        Ocr.read(this, sharp(), new File(Open.folderFor(this, file), name));
    }

    private void picture() {
        Bitmap b = sharp();
        String name = file.getName().replaceFirst("\\.[^.]+$", "") + " page " + (at + 1) + ".png";
        File to = Fs.free(Open.folderFor(this, file), name, false);
        work("Saving", () -> {
            Pictures.save(b, to);
            scan(to);
            return "Saved " + to.getName();
        });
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
