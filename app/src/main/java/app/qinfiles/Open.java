package app.qinfiles;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Environment;
import android.util.TypedValue;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Which screen or app shows a file. */
final class Open {
    private Open() {}

    static void file(Screen s, File f) {
        String k = Fs.kind(f.getName()), e = Fs.ext(f.getName()), path = f.getAbsolutePath();
        if (Fs.TEXT.equals(k) || Fs.IMAGE.equals(k) && !e.equals("svg")) {
            s.startActivity(view(f, Share.mime(f.getName()))
                    .setClass(s, Fs.TEXT.equals(k) ? TextActivity.class : ImageActivity.class)
                    .putExtra("path", path));
        } else if (e.equals("pdf")) {
            s.startActivity(view(f, "application/pdf").setClass(s, PdfActivity.class).putExtra("path", path));
        } else if (Fs.AUDIO.equals(k) || Fs.VIDEO.equals(k)) {
            s.startActivity(view(f, Share.mime(f.getName())).setClass(s, PlayerActivity.class)
                    .putExtra("path", path));
        } else if (isDocument(e)) {
            s.startActivity(new Intent(s, DocActivity.class).putExtra("path", path).putExtra("hex", false));
        } else if (e.equals("apks") || e.equals("xapk") || e.equals("apkm")) {
            s.startActivity(new Intent(s, InstallActivity.class)
                    .putStringArrayListExtra("paths", new ArrayList<>(Collections.singletonList(path))));
        } else if (e.equals("ttf") || e.equals("otf")) {
            fontSample(s, f);
        } else if (e.equals("cbz") || e.equals("cbr")) {
            Map<String, Runnable> m = new LinkedHashMap<>();
            m.put("Read as comic", () -> comic(s, f));
            m.put("Look inside", () -> archive(s, f));
            Ui.menu(s, f.getName(), m);
        } else if (Fs.ZIP.equals(k)) {
            archive(s, f);
        } else {
            try {
                s.startActivity(view(f, Share.mime(f.getName())));
            } catch (Exception none) {
                as(s, f);
            }
        }
    }

    static void archive(Screen s, File f) {
        s.startActivity(new Intent(s, ArchiveActivity.class).putExtra("path", f.getAbsolutePath()));
    }

    private static boolean isDocument(String ext) {
        switch (ext) {
            case "docx": case "xlsx": case "pptx": case "odt": case "ods": case "odp": case "epub":
            case "svg": case "db": case "sqlite": case "sqlite3": case "tsv": return true;
            default: return false;
        }
    }

    static Intent view(File f, String mime) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(Share.uri(f), mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static void with(Screen s, File f, String mime) {
        s.startActivity(Intent.createChooser(view(f, mime), "Open with"));
    }

    static void as(Screen s, File f) {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Text", () -> s.startActivity(view(f, "text/plain").setClass(s, TextActivity.class)
                .putExtra("path", f.getAbsolutePath())));
        m.put("Image", () -> with(s, f, "image/*"));
        m.put("Audio", () -> with(s, f, "audio/*"));
        m.put("Video", () -> with(s, f, "video/*"));
        m.put("Any app", () -> with(s, f, "*/*"));
        Ui.menu(s, "Open as", m);
    }

    /** A copy made only for looking at, such as a file taken from an archive. */
    static boolean temporary(Context c, File f) {
        File cache = c.getExternalCacheDir();
        return cache != null && f.getAbsolutePath().startsWith(cache.getAbsolutePath() + "/");
    }

    /** Where new files made from [f] go: beside it, or Downloads if [f] is only a temporary copy. */
    static File folderFor(Context c, File f) {
        return temporary(c, f) ? Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                : f.getParentFile();
    }

    private static void fontSample(Screen s, File f) {
        try {
            Typeface face = Typeface.createFromFile(f);
            Dialog d = new Dialog(s);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout box = Ui.column(s);
            box.setBackground(Theme.shape(0xFF1F1F22, 0, 0, 7));
            box.setPadding(Theme.px(16), Theme.px(14), Theme.px(16), Theme.px(14));
            box.addView(Ui.text(s, f.getName(), 18, Theme.dim));
            TextView t = new TextView(s);
            t.setTypeface(face);
            t.setTextColor(Theme.text);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Theme.textPx(28));
            t.setText("The quick brown fox jumps over the lazy dog\n0123456789 !?&@");
            t.setPadding(0, Theme.px(12), 0, Theme.px(8));
            box.addView(t);
            d.setContentView(box);
            d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
            d.getWindow().setLayout(Theme.px(440), Ui.WRAP);
            d.show();
        } catch (RuntimeException e) {
            s.toast("Cannot show this font");
        }
    }

    /** A comic is unpacked into the cache and read as pictures. */
    private static void comic(Screen s, File f) {
        File cache = new File(s.getCacheDir(), "comic");
        File[] first = new File[1];
        s.work("Opening", () -> {
            if (cache.exists()) Fs.delete(cache);
            if (!cache.mkdirs()) throw new IOException("No room");
            File out = Archive.extract(f, cache, null);
            List<File> found = new ArrayList<>();
            gather(out, found);
            if (found.isEmpty()) throw new IOException("No pictures inside");
            found.sort((a, b) -> a.getPath().compareToIgnoreCase(b.getPath()));
            first[0] = found.get(0);
            return null;
        }, () -> s.startActivity(new Intent(s, ImageActivity.class).setData(Uri.fromFile(first[0]))
                .putExtra("path", first[0].getAbsolutePath())));
    }

    private static void gather(File dir, List<File> out) {
        File[] all = dir.listFiles();
        if (all == null) return;
        for (File f : all) {
            if (f.isDirectory()) gather(f, out);
            else if (Fs.IMAGE.equals(Fs.kind(f.getName()))) out.add(f);
        }
    }
}
