package app.qinfiles;

import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Looks inside an archive like a folder, taking out only what is opened or asked for. */
public class ArchiveActivity extends Pages {
    private File archive;
    private boolean incoming, busy;
    private String password, inside = "", name = "Archive";
    private List<Archive.Item> items;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) inside = b.getString("inside", "");
        String path = getIntent().getStringExtra("path");
        Uri uri = getIntent().getData();
        if (path == null && uri == null) {
            finish();
            return;
        }
        page("Opening...", new ArrayList<>());
        io.execute(() -> {
            try {
                File f = path != null ? new File(path) : received(uri);
                boolean secret = Archive.locked(f);
                ui.post(() -> {
                    archive = f;
                    name = f.getName();
                    if (secret) askPassword();
                    else load();
                });
            } catch (Exception | OutOfMemoryError e) {
                ui.post(() -> fail("Cannot open this archive"));
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("inside", inside);
    }

    /** The file behind an address another app sent, copied here if it cannot be read in place. */
    private File received(Uri uri) throws IOException {
        if ("file".equals(uri.getScheme())) return new File(uri.getPath());
        String called = null;
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) called = c.getString(0);
        } catch (RuntimeException ignored) {
            // The address alone has to do.
        }
        if (called == null) called = uri.getLastPathSegment();
        called = called == null ? "archive" : new File(called).getName();
        if (!Fs.validName(called)) called = "archive";
        File dir = new File(getExternalCacheDir(), "incoming/" + System.currentTimeMillis());
        if (!dir.mkdirs()) throw new IOException("No room");
        File to = new File(dir, called);
        try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        if (!Archive.isArchive(called)) {
            String kind = Archive.sniff(to);
            File named = new File(dir, called + "." + kind);
            if (kind != null && to.renameTo(named)) to = named;
        }
        incoming = true;
        return to;
    }

    private void fail(String why) {
        toast(why);
        finish();
    }

    private void askPassword() {
        form("Password", new String[]{"Password"}, new String[]{""}, 0, v -> {
            password = v[0];
            load();
        });
    }

    private void load() {
        page("Reading...", new ArrayList<>());
        io.execute(() -> {
            try {
                List<Archive.Item> got = Archive.list(archive, password);
                ui.post(() -> {
                    items = got;
                    show();
                });
            } catch (IOException e) {
                ui.post(() -> {
                    // Names can be hidden too, so a failure may only mean a wrong password.
                    if (password != null) askPassword();
                    toast(e.getMessage());
                    page(name, new ArrayList<>());
                });
            }
        });
    }

    private void show() {
        // Folders are often only implied by the paths of the files in them.
        Map<String, Integer> folders = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Archive.Item> files = new java.util.TreeMap<>();
        String under = inside.isEmpty() ? "" : inside + "/";
        for (Archive.Item i : items) {
            if (!i.path.startsWith(under)) continue;
            String rest = i.path.substring(under.length());
            int slash = rest.indexOf('/');
            if (slash >= 0) folders.merge(rest.substring(0, slash), 1, Integer::sum);
            else if (i.dir) folders.merge(rest, 0, Integer::sum);
            else files.put(rest, i);
        }
        List<Row> rows = new ArrayList<>();
        folders.forEach((folder, n) -> {
            String path = under + folder;
            Row r = new Row(folder + "/", n + (n == 1 ? " entry" : " entries"), () -> enter(path));
            r.menu = () -> menu(path, folder, true);
            rows.add(r);
        });
        files.forEach((file, i) -> {
            Row r = new Row(file, i.size < 0 ? null : Fs.size(i.size), () -> look(i.path, false));
            r.menu = () -> menu(i.path, file, false);
            rows.add(r);
        });
        if (rows.isEmpty()) rows.add(new Row("Empty", null, null));
        page(inside.isEmpty() ? name : name + " / " + inside, rows);
        list.setSelection(0);
    }

    private void enter(String path) {
        inside = path;
        show();
    }

    private void menu(String path, String label, boolean folder) {
        Map<String, Runnable> m = new LinkedHashMap<>();
        if (folder) m.put("Open", () -> enter(path));
        else {
            m.put("Open", () -> look(path, false));
            m.put("Open with", () -> look(path, true));
        }
        m.put("Extract", () -> extract(path, home()));
        m.put("Extract to...", () -> extractTo(path));
        m.put("Extract all", () -> extract("", home()));
        m.put("Extract all to...", () -> extractTo(""));
        Ui.menu(this, label, m);
    }

    @Override
    Runnable pageMenu() {
        return items == null ? null : () -> menu(inside, name, true);
    }

    /** Where "Extract" puts things: beside the archive, or Downloads for one that came from elsewhere. */
    private File home() {
        return incoming || Open.temporary(this, archive)
                ? Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                : archive.getParentFile();
    }

    private void extractTo(String path) {
        form("Extract to folder", new String[]{"Folder"}, new String[]{home().getPath()}, -1, v -> {
            File dir = new File(v[0].startsWith("~") ? Environment.getExternalStorageDirectory() + v[0].substring(1) : v[0]);
            if (!dir.isAbsolute()) toast("Start the folder with / or ~");
            else extract(path, dir);
        });
    }

    private void extract(String path, File dir) {
        if (!Environment.isExternalStorageManager()) {
            toast("Open Files once and allow file access");
            return;
        }
        job("Extracting...", () -> {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot use that folder");
            File made = Archive.pull(archive, path, dir, password);
            MediaScannerConnection.scanFile(getApplicationContext(), new String[]{made.getPath()}, null, null);
            ui.post(() -> toast("Extracted to " + made.getPath()));
        });
    }

    /** Takes one file out to the cache and opens it. */
    private void look(String path, boolean choose) {
        job("Opening...", () -> {
            File dir = new File(getExternalCacheDir(), "looked/" + System.currentTimeMillis());
            if (!dir.mkdirs()) throw new IOException("No room");
            File f = Archive.pull(archive, path, dir, password);
            ui.post(() -> {
                if (choose) Open.with(this, f, Share.mime(f.getName()));
                else Open.file(this, f);
            });
        });
    }

    private interface Job {
        void run() throws IOException;
    }

    private void job(String what, Job job) {
        if (busy) return;
        busy = true;
        Fs.cancelled = false;
        toast(what);
        io.execute(() -> {
            String error = null;
            try {
                job.run();
            } catch (IOException | RuntimeException e) {
                error = e.getMessage() == null ? "Failed" : e.getMessage();
            }
            String said = error;
            ui.post(() -> {
                busy = false;
                Fs.cancelled = false;
                if (said == null) return;
                toast(said);
                // Ask again next time.
                if (said.startsWith("Wrong password")) askPassword();
            });
        });
    }

    @Override
    public void onBackPressed() {
        if (busy) {
            Fs.cancelled = true;
        } else if (!inside.isEmpty()) {
            int slash = inside.lastIndexOf('/');
            enter(slash < 0 ? "" : inside.substring(0, slash));
        } else {
            super.onBackPressed();
        }
    }
}
