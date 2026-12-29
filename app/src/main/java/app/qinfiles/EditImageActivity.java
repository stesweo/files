package app.qinfiles;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Edits a picture with the keys: turn, mirror, crop, colour, text, drawing and size. Saving makes a
 * new file.
 */
public class EditImageActivity extends Screen {
    private static final int LOOK = 0, CROP = 1, DRAW = 2;
    private static final int[] INKS = {0xFF000000, 0xFFFFFFFF, 0xFFD9625B, 0xFF4A90E2, 0xFFF5C542, 0xFF4CAF50};
    private static final String[] INK_NAMES = {"Black", "White", "Red", "Blue", "Yellow", "Green"};

    private final ArrayDeque<Bitmap> undo = new ArrayDeque<>();
    private Bitmap picture;
    private File file;
    private TextView hint;
    private Board board;
    private int mode = LOOK, ink = 2;
    private boolean changed, corner, penDown;
    private final RectF crop = new RectF();
    private float penX, penY;

    private final class Board extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final RectF at = new RectF();

        Board(Context c) {
            super(c);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (picture == null) return;
            float s = Math.min(getWidth() / (float) picture.getWidth(), getHeight() / (float) picture.getHeight());
            float w = picture.getWidth() * s, h = picture.getHeight() * s;
            at.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
            c.drawBitmap(picture, null, at, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Theme.px(3));
            if (mode == CROP) {
                RectF r = new RectF(at.left + crop.left * s, at.top + crop.top * s, at.left + crop.right * s,
                        at.top + crop.bottom * s);
                paint.setColor(0xFFFFFFFF);
                c.drawRect(r, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(corner ? r.right : r.left, corner ? r.bottom : r.top, Theme.px(9), paint);
                Path outside = new Path();
                outside.addRect(at, Path.Direction.CW);
                outside.addRect(r, Path.Direction.CCW);
                paint.setColor(0x99000000);
                c.drawPath(outside, paint);
            } else if (mode == DRAW) {
                float x = at.left + penX * s, y = at.top + penY * s;
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(x, y, Theme.px(9), paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(INKS[ink]);
                c.drawCircle(x, y, Theme.px(penDown ? 7 : 3), paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra("path");
        if (path == null) {
            finish();
            return;
        }
        file = new File(path);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        TextView title = Ui.text(this, file.getName(), 17, Theme.dim);
        Ui.oneLine(title);
        title.setPadding(Theme.px(12), Theme.px(8), Theme.px(12), Theme.px(8));
        root.addView(title);
        board = new Board(this);
        root.addView(board, Ui.lp(Ui.MATCH, 0, 1f));
        hint = Ui.hint(this, "OK: tools  BACK: leave");
        root.addView(hint);
        setContentView(root);
        board.requestFocus();
        io.execute(() -> {
            try {
                Bitmap p = Pictures.load(file, 3000);
                ui.post(() -> {
                    picture = p;
                    board.invalidate();
                });
            } catch (Exception | OutOfMemoryError e) {
                ui.post(() -> {
                    toast("Cannot open this picture");
                    finish();
                });
            }
        });
    }

    /** Keeps the last few states to go back to. */
    private void remember() {
        undo.push(picture.copy(Bitmap.Config.ARGB_8888, true));
        while (undo.size() > 3) undo.removeLast();
        changed = true;
    }

    private void apply(Bitmap next) {
        picture = next;
        board.invalidate();
    }

    private void turn(float degrees, float sx, float sy) {
        remember();
        Matrix m = new Matrix();
        m.postScale(sx, sy);
        m.postRotate(degrees);
        apply(Bitmap.createBitmap(picture, 0, 0, picture.getWidth(), picture.getHeight(), m, true)
                .copy(Bitmap.Config.ARGB_8888, true));
    }

    private void colour(ColorMatrix m) {
        remember();
        Bitmap out = Bitmap.createBitmap(picture.getWidth(), picture.getHeight(), Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setColorFilter(new ColorMatrixColorFilter(m));
        new Canvas(out).drawBitmap(picture, 0, 0, p);
        apply(out);
    }

    private static ColorMatrix levels(float contrast, float light) {
        float t = 128 * (1 - contrast) + light;
        return new ColorMatrix(new float[]{contrast, 0, 0, 0, t, 0, contrast, 0, 0, t, 0, 0, contrast, 0, t,
                0, 0, 0, 1, 0});
    }

    private static ColorMatrix saturation(float s) {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(s);
        return m;
    }

    private void tools() {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Save a copy", this::save);
        if (!undo.isEmpty()) m.put("Undo", () -> apply(undo.pop()));
        m.put("Turn right", () -> turn(90, 1, 1));
        m.put("Turn left", () -> turn(270, 1, 1));
        m.put("Mirror", () -> turn(0, -1, 1));
        m.put("Flip upside down", () -> turn(0, 1, -1));
        m.put("Crop", this::startCrop);
        m.put("Draw", this::startDraw);
        m.put("Add text", this::addText);
        m.put("Colour and light", this::colours);
        m.put("Resize", this::resize);
        Ui.menu(this, "Edit", m);
    }

    private void colours() {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Brighter", () -> colour(levels(1, 20)));
        m.put("Darker", () -> colour(levels(1, -20)));
        m.put("More contrast", () -> colour(levels(1.2f, 0)));
        m.put("Less contrast", () -> colour(levels(0.83f, 0)));
        m.put("Richer colour", () -> colour(saturation(1.3f)));
        m.put("Softer colour", () -> colour(saturation(0.7f)));
        m.put("Black and white", () -> colour(saturation(0)));
        m.put("Scan (crisp black and white)", () -> {
            ColorMatrix c = saturation(0);
            c.postConcat(levels(1.8f, 25));
            colour(c);
        });
        m.put("Sepia", () -> colour(new ColorMatrix(new float[]{0.39f, 0.77f, 0.19f, 0, 0, 0.35f, 0.69f, 0.17f,
                0, 0, 0.27f, 0.53f, 0.13f, 0, 0, 0, 0, 0, 1, 0})));
        m.put("Negative", () -> colour(new ColorMatrix(new float[]{-1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1,
                0, 255, 0, 0, 0, 1, 0})));
        Ui.menu(this, "Colour and light", m);
    }

    private void resize() {
        Map<String, Runnable> m = new LinkedHashMap<>();
        for (int percent : new int[]{75, 50, 25}) {
            int w = Math.max(1, picture.getWidth() * percent / 100);
            int h = Math.max(1, picture.getHeight() * percent / 100);
            m.put(percent + "%  (" + w + " x " + h + ")", () -> {
                remember();
                apply(Bitmap.createScaledBitmap(picture, w, h, true));
            });
        }
        Ui.menu(this, picture.getWidth() + " x " + picture.getHeight(), m);
    }

    private void addText() {
        form("Add text", new String[]{"Text"}, new String[]{""}, -1, v -> {
            if (v[0].isEmpty()) return;
            Map<String, Runnable> m = new LinkedHashMap<>();
            String[] where = {"Top", "Middle", "Bottom"};
            for (int i = 0; i < 3; i++) {
                float down = i == 0 ? 0.1f : i == 1 ? 0.5f : 0.92f;
                m.put(where[i], () -> write(v[0], down));
            }
            Ui.menu(this, "Where", m);
        });
    }

    private void write(String s, float down) {
        remember();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Theme.bold);
        p.setTextAlign(Paint.Align.CENTER);
        float size = picture.getWidth() / 12f;
        p.setTextSize(size);
        Rect box = new Rect();
        p.getTextBounds(s, 0, s.length(), box);
        if (box.width() > picture.getWidth() * 0.92f) p.setTextSize(size * picture.getWidth() * 0.92f / box.width());
        p.setColor(INKS[ink]);
        p.setShadowLayer(p.getTextSize() / 10, 0, 0, INKS[ink] == 0xFF000000 ? 0xFFFFFFFF : 0xFF000000);
        new Canvas(picture).drawText(s, picture.getWidth() / 2f, picture.getHeight() * down, p);
        board.invalidate();
    }

    private void startCrop() {
        mode = CROP;
        corner = false;
        crop.set(picture.getWidth() * 0.1f, picture.getHeight() * 0.1f, picture.getWidth() * 0.9f,
                picture.getHeight() * 0.9f);
        hint.setText("Arrows: move corner  *: other corner  OK: crop");
        board.invalidate();
    }

    private void startDraw() {
        mode = DRAW;
        penDown = false;
        penX = picture.getWidth() / 2f;
        penY = picture.getHeight() / 2f;
        hint.setText("Arrows: move  OK: pen up/down  *: colour  BACK: done");
        board.invalidate();
    }

    private void look() {
        mode = LOOK;
        hint.setText("OK: tools  BACK: leave");
        board.invalidate();
    }

    private void cropNow() {
        Rect r = new Rect();
        crop.round(r);
        if (r.width() < 2 || r.height() < 2) return;
        remember();
        apply(Bitmap.createBitmap(picture, r.left, r.top, r.width(), r.height()).copy(Bitmap.Config.ARGB_8888, true));
        look();
    }

    private void move(int dx, int dy, int repeat) {
        float step = Math.max(picture.getWidth(), picture.getHeight()) / (repeat > 2 ? 30f : 100f);
        float w = picture.getWidth(), h = picture.getHeight();
        if (mode == CROP) {
            if (corner) {
                crop.right = Math.max(crop.left + 2, Math.min(w, crop.right + dx * step));
                crop.bottom = Math.max(crop.top + 2, Math.min(h, crop.bottom + dy * step));
            } else {
                crop.left = Math.max(0, Math.min(crop.right - 2, crop.left + dx * step));
                crop.top = Math.max(0, Math.min(crop.bottom - 2, crop.top + dy * step));
            }
        } else {
            float x = Math.max(0, Math.min(w, penX + dx * step)), y = Math.max(0, Math.min(h, penY + dy * step));
            if (penDown) line(x, y);
            penX = x;
            penY = y;
        }
        board.invalidate();
    }

    private void line(float x, float y) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(INKS[ink]);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(3, Math.max(picture.getWidth(), picture.getHeight()) / 150f));
        new Canvas(picture).drawLine(penX, penY, x, y, p);
    }

    private void save() {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        String ext = Fs.ext(name);
        if (!ext.equals("png") && !ext.equals("webp")) ext = "jpg";
        String start = (dot > 0 ? name.substring(0, dot) : name) + " (edited)." + ext;
        form("Save as (.jpg, .png or .webp)", new String[]{"Name"}, new String[]{start}, -1, v -> {
            if (!Fs.validName(v[0])) {
                toast("Not a valid name");
                return;
            }
            File to = Fs.free(Open.folderFor(this, file), v[0], false);
            Bitmap b = picture;
            work("Saving", () -> {
                Pictures.save(b, to);
                scan(to);
                return "Saved " + to.getName();
            }, () -> changed = false);
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (picture == null) return super.dispatchKeyEvent(e);
        int k = e.getKeyCode();
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER;
        if (ok) {
            if (!press && !e.isCanceled()) {
                if (mode == LOOK) tools();
                else if (mode == CROP) cropNow();
                else {
                    if (!penDown) {
                        remember();
                        line(penX, penY);
                    }
                    penDown = !penDown;
                    board.invalidate();
                }
            }
            return true;
        }
        if (mode == LOOK) return super.dispatchKeyEvent(e);
        if (k >= KeyEvent.KEYCODE_DPAD_UP && k <= KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (press) {
                move(k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0,
                        k == KeyEvent.KEYCODE_DPAD_UP ? -1 : k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0,
                        e.getRepeatCount());
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_STAR) {
            if (press && e.getRepeatCount() == 0) {
                if (mode == CROP) {
                    corner = !corner;
                } else {
                    ink = (ink + 1) % INKS.length;
                    toast(INK_NAMES[ink]);
                }
                board.invalidate();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onBackPressed() {
        if (mode != LOOK) look();
        else if (changed) Ui.confirm(this, "Leave without saving?", "Leave", this::finish);
        else super.onBackPressed();
    }
}
