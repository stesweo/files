package app.qinfiles;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Plays music and video, going on to the next file in the folder. */
public class PlayerActivity extends Screen {
    private final List<File> queue = new ArrayList<>();
    private VideoView video;
    private TextView title, time;
    private int at, resume;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            int d = video.getDuration();
            time.setText(clock(video.getCurrentPosition()) + " / " + clock(Math.max(d, 0)));
            ui.postDelayed(this, 500);
        }
    };

    private static String clock(int ms) {
        int s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Uri uri = getIntent().getData();
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        title = Ui.text(this, "", 20, Theme.text);
        title.setMaxLines(2);
        title.setPadding(Theme.px(14), Theme.px(12), Theme.px(14), Theme.px(10));
        root.addView(title);
        FrameLayout stage = new FrameLayout(this);
        video = new VideoView(this);
        stage.addView(video, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        root.addView(stage, Ui.lp(Ui.MATCH, 0, 1f));
        time = Ui.text(this, "", 22, Theme.text);
        time.setGravity(Gravity.CENTER);
        time.setPadding(0, Theme.px(10), 0, Theme.px(4));
        root.addView(time);
        root.addView(Ui.hint(this, "OK: pause  L/R: seek  hold #: edit"));
        setContentView(root);
        video.setOnCompletionListener(m -> {
            if (at + 1 < queue.size()) skip(1);
        });
        video.setOnErrorListener((m, what, extra) -> {
            toast("Cannot play this file");
            return true;
        });

        String path = getIntent().getStringExtra("path");
        if (path != null && Share.uri(new File(path)).equals(uri)) {
            File f = new File(path);
            String kind = Fs.kind(f.getName());
            for (File o : Fs.list(f.getParentFile(), Prefs.on(this, Prefs.HIDDEN), Prefs.sort(this))) {
                if (o.isFile() && kind.equals(Fs.kind(o.getName()))) queue.add(o);
            }
            at = Math.max(0, queue.indexOf(f));
        }
        play(uri);
    }

    private void play(Uri uri) {
        title.setText(queue.size() > 1 ? (at + 1) + "/" + queue.size() + "  " + uri.getLastPathSegment()
                : uri.getLastPathSegment());
        video.setVideoURI(uri);
        video.start();
    }

    private void skip(int by) {
        if (queue.isEmpty()) return;
        at = (at + by + queue.size()) % queue.size();
        play(Share.uri(queue.get(at)));
    }

    @Override
    void openMenu() {
        File f = queue.isEmpty() ? null : queue.get(at);
        if (f == null) return;
        video.pause();
        startActivity(new Intent(this, MediaEditActivity.class).putStringArrayListExtra("paths",
                new ArrayList<>(Collections.singletonList(f.getAbsolutePath()))));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (press && e.getRepeatCount() == 0) {
                    if (video.isPlaying()) video.pause();
                    else video.start();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (press) video.seekTo(Math.max(0, video.getCurrentPosition() - 10000));
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (press) video.seekTo(video.getCurrentPosition() + 10000);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (press) skip(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (press) skip(1);
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (resume > 0) video.seekTo(resume);
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resume = video.getCurrentPosition();
        video.pause();
        ui.removeCallbacks(tick);
    }
}
