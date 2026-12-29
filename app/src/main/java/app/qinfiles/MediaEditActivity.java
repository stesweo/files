package app.qinfiles;

import android.app.Dialog;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.RgbFilter;
import androidx.media3.effect.ScaleAndRotateTransformation;
import androidx.media3.effect.SpeedChangeEffect;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cuts and converts sound and video with Android's Media3, and joins several files into one. The
 * result is always a new MP4 (or M4A for sound).
 */
public class MediaEditActivity extends Screen {
    private final ArrayList<String> paths = new ArrayList<>();
    private File file;
    private boolean sound;
    private VideoView video;
    private TextView time, marks;
    private long from, to = -1;
    private Transformer running;
    private Dialog progress;
    private File making;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            time.setText(clock(video.getCurrentPosition()) + " / " + clock(Math.max(video.getDuration(), 0)));
            ui.postDelayed(this, 300);
        }
    };

    private static String clock(long ms) {
        long s = ms / 1000;
        return String.format(java.util.Locale.US, "%d:%02d.%d", s / 60, s % 60, ms % 1000 / 100);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ArrayList<String> given = getIntent().getStringArrayListExtra("paths");
        if (given == null || given.isEmpty()) {
            finish();
            return;
        }
        paths.addAll(given);
        file = new File(paths.get(0));
        sound = Fs.AUDIO.equals(Fs.kind(file.getName()));
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        TextView title = Ui.text(this, paths.size() > 1 ? "Join " + paths.size() + " files" : file.getName(), 20,
                Theme.text);
        title.setMaxLines(2);
        title.setPadding(Theme.px(14), Theme.px(12), Theme.px(14), Theme.px(10));
        root.addView(title);
        FrameLayout stage = new FrameLayout(this);
        video = new VideoView(this);
        stage.addView(video, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        root.addView(stage, Ui.lp(Ui.MATCH, 0, 1f));
        time = Ui.text(this, "", 22, Theme.text);
        time.setGravity(Gravity.CENTER);
        time.setPadding(0, Theme.px(8), 0, 0);
        root.addView(time);
        marks = Ui.text(this, "", 17, Theme.dim);
        marks.setGravity(Gravity.CENTER);
        marks.setPadding(0, Theme.px(6), 0, 0);
        root.addView(marks);
        root.addView(Ui.hint(this, paths.size() > 1 ? "OK: play  hold #: join"
                : "OK: play  1: start  3: end  hold #: save"));
        setContentView(root);
        video.setOnErrorListener((m, what, extra) -> true);
        video.setVideoURI(Uri.fromFile(file));
        video.seekTo(1);
        mark();
    }

    private void mark() {
        if (paths.size() > 1) return;
        marks.setText("From " + clock(from) + "  to " + (to < 0 ? "the end" : clock(to)));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN;
        int k = e.getKeyCode();
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (press && e.getRepeatCount() == 0) {
                    if (video.isPlaying()) video.pause();
                    else video.start();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (press) {
                    int step = k == KeyEvent.KEYCODE_DPAD_LEFT ? -1000 : k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1000
                            : k == KeyEvent.KEYCODE_DPAD_UP ? 10000 : -10000;
                    video.seekTo(Math.max(1, video.getCurrentPosition() + step));
                }
                return true;
            case KeyEvent.KEYCODE_1:
                if (press) {
                    from = video.getCurrentPosition();
                    if (to >= 0 && to <= from) to = -1;
                    mark();
                }
                return true;
            case KeyEvent.KEYCODE_3:
                if (press && video.getCurrentPosition() > from) {
                    to = video.getCurrentPosition();
                    mark();
                }
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    /** What to do to the picture and the sound while writing. */
    private static final class Change {
        boolean noSound, noPicture;
        float speed = 1;
        Effect effect;
    }

    @Override
    void openMenu() {
        video.pause();
        Map<String, Runnable> m = new LinkedHashMap<>();
        if (paths.size() > 1) {
            m.put("Join in this order", () -> export(new Change(), "joined"));
        } else {
            boolean cut = from > 0 || to >= 0;
            m.put(cut ? "Save the marked part" : "Save a copy", () -> export(new Change(), cut ? "trimmed" : "copy"));
            if (!sound) {
                m.put("Save the sound only", () -> {
                    Change c = new Change();
                    c.noPicture = true;
                    export(c, "sound");
                });
                m.put("Remove the sound", () -> {
                    Change c = new Change();
                    c.noSound = true;
                    export(c, "silent");
                });
                m.put("Turn right", () -> picture(new ScaleAndRotateTransformation.Builder()
                        .setRotationDegrees(270).build(), "turned"));
                m.put("Turn left", () -> picture(new ScaleAndRotateTransformation.Builder()
                        .setRotationDegrees(90).build(), "turned"));
                m.put("Smaller (480p)", () -> picture(Presentation.createForHeight(480), "480p"));
                m.put("Black and white", () -> picture(RgbFilter.createGrayscaleFilter(), "grey"));
            }
            for (float s : new float[]{0.5f, 1.5f, 2f}) {
                m.put("Speed " + (s == 2f ? "2" : String.valueOf(s)) + "x", () -> {
                    Change c = new Change();
                    c.speed = s;
                    export(c, "speed " + (int) (s * 100));
                });
            }
        }
        Ui.menu(this, "Save as a new file", m);
    }

    private void picture(Effect effect, String suffix) {
        Change c = new Change();
        c.effect = effect;
        export(c, suffix);
    }

    private EditedMediaItem item(String path, Change c) {
        MediaItem.Builder b = new MediaItem.Builder().setUri(Uri.fromFile(new File(path)));
        if (paths.size() == 1 && (from > 0 || to >= 0)) {
            MediaItem.ClippingConfiguration.Builder clip = new MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(from);
            if (to >= 0) clip.setEndPositionMs(to);
            b.setClippingConfiguration(clip.build());
        }
        List<AudioProcessor> audio = new ArrayList<>();
        List<Effect> visual = new ArrayList<>();
        if (c.speed != 1) {
            SonicAudioProcessor sonic = new SonicAudioProcessor();
            sonic.setSpeed(c.speed);
            audio.add(sonic);
            if (!sound) visual.add(new SpeedChangeEffect(c.speed));
        }
        if (c.effect != null) visual.add(c.effect);
        return new EditedMediaItem.Builder(b.build())
                .setRemoveAudio(c.noSound)
                .setRemoveVideo(c.noPicture)
                .setEffects(new Effects(audio, visual))
                .build();
    }

    private void export(Change c, String suffix) {
        if (running != null) return;
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        making = Fs.free(Open.folderFor(this, file), (dot > 0 ? name.substring(0, dot) : name) + " (" + suffix + ")"
                + (sound || c.noPicture ? ".m4a" : ".mp4"), false);
        List<EditedMediaItem> items = new ArrayList<>();
        for (String p : paths) items.add(item(p, c));
        running = new Transformer.Builder(this).addListener(new Transformer.Listener() {
            @Override
            public void onCompleted(Composition composition, ExportResult result) {
                finished("Saved " + making.getName());
            }

            @Override
            public void onError(Composition composition, ExportResult result, ExportException error) {
                making.delete();
                finished(paths.size() > 1 ? "Could not join these files" : "This phone cannot convert that file");
            }
        }).build();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        progress = new Dialog(this);
        TextView t = Ui.text(this, "Working...  BACK: cancel", 20, Theme.text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Theme.px(24), Theme.px(20), Theme.px(24), Theme.px(20));
        t.setBackground(Theme.shape(0xFF1F1F22, 0, 0, 7));
        progress.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        progress.setContentView(t);
        progress.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        progress.setOnCancelListener(d -> cancel());
        progress.show();
        try {
            if (items.size() == 1) {
                running.start(items.get(0), making.getAbsolutePath());
            } else {
                EditedMediaItemSequence sequence = new EditedMediaItemSequence(items);
                running.start(new Composition.Builder(Collections.singletonList(sequence)).build(),
                        making.getAbsolutePath());
            }
        } catch (RuntimeException e) {
            finished("Could not start");
            return;
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (running == null) return;
                ProgressHolder h = new ProgressHolder();
                if (running.getProgress(h) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    t.setText("Working... " + h.progress + "%  BACK: cancel");
                }
                ui.postDelayed(this, 500);
            }
        });
    }

    private void finished(String said) {
        running = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (progress != null) progress.dismiss();
        if (making.exists()) scan(making);
        toast(said);
    }

    private void cancel() {
        if (running == null) return;
        running.cancel();
        running = null;
        making.delete();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        video.pause();
        ui.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        cancel();
        super.onDestroy();
    }
}
