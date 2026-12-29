package app.qinfiles;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * "Save to Files" in other apps' share lists, after Prism's share receiver. Also the folder chooser
 * for this app's own screens ({@link #PICK}).
 */
public class SaveActivity extends Pages {
    static final String PICK = "app.qinfiles.PICK_FOLDER";

    private final List<Uri> incoming = new ArrayList<>();
    private String words;
    private boolean picking;
    private File root, dir;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        picking = PICK.equals(i.getAction());
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri one = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (one != null) incoming.add(one);
            else {
                CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if (t != null) words = t.toString();
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> many = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) incoming.addAll(many);
        }
        // Only what other apps hand over: a file path here could point into this app's own data.
        incoming.removeIf(u -> !"content".equals(u.getScheme()) || "app.qinfiles.share".equals(u.getAuthority()));
        if (!picking && incoming.isEmpty() && words == null) {
            toast("Nothing to save");
            finish();
            return;
        }
        root = Environment.getExternalStorageDirectory();
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dir = !picking && downloads.isDirectory() ? downloads : root;
        show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (dir != null) show();
    }

    private void show() {
        List<Row> out = new ArrayList<>();
        if (!Environment.isExternalStorageManager()) {
            out.add(new Row("Allow file access", "Open Files once and allow it", () -> {
                startActivity(new Intent(this, MainActivity.class));
            }));
            page("Save to Files", out);
            return;
        }
        String what = incoming.size() > 1 ? incoming.size() + " files" : words != null ? "this text" : "this file";
        out.add(new Row(picking ? "Choose this folder" : "Save " + what + " here", null, this::choose));
        out.add(new Row("New folder", null, () -> form("New folder", new String[]{"Name"}, new String[]{""}, -1,
                v -> {
                    if (Fs.validName(v[0]) && new File(dir, v[0]).mkdir()) dir = new File(dir, v[0]);
                    else toast("Could not create it");
                    show();
                })));
        if (!dir.equals(root)) {
            out.add(new Row("Up one folder", null, () -> {
                dir = dir.getParentFile();
                show();
            }));
        }
        for (File f : Fs.list(dir, false, Fs.BY_NAME)) {
            if (f.isDirectory()) {
                out.add(new Row(f.getName() + "/", null, () -> {
                    dir = f;
                    show();
                }));
            }
        }
        String p = dir.getPath();
        page(p.startsWith(root.getPath()) ? "~" + p.substring(root.getPath().length()) + "/" : p, out);
        list.setSelection(0);
    }

    private void choose() {
        if (picking) {
            setResult(RESULT_OK, new Intent().putExtra("path", dir.getAbsolutePath()));
            finish();
            return;
        }
        File in = dir;
        work("Saving", () -> {
            if (words != null) {
                File f = Fs.free(in, "Shared text.txt", false);
                Files.write(f.toPath(), words.getBytes(StandardCharsets.UTF_8));
                scan(f);
                return "Saved " + f.getName();
            }
            for (Uri u : incoming) scan(copy(u, in));
            return incoming.size() == 1 ? "Saved" : "Saved " + incoming.size() + " files";
        }, this::finish);
    }

    private File copy(Uri u, File in) throws IOException {
        String name = null;
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (RuntimeException ignored) {
            // Falls back to the address.
        }
        if (name == null) name = u.getLastPathSegment();
        if (name != null) name = name.substring(name.lastIndexOf('/') + 1);
        if (name == null || !Fs.validName(name)) name = "Shared file";
        File to = Fs.free(in, name, false);
        try (InputStream source = getContentResolver().openInputStream(u);
             OutputStream out = new FileOutputStream(to)) {
            if (source == null) throw new IOException("Cannot read what was shared");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = source.read(buf)) > 0; ) out.write(buf, 0, n);
        } catch (IOException | RuntimeException e) {
            to.delete();
            throw e;
        }
        return to;
    }

    @Override
    public void onBackPressed() {
        if (dir != null && !dir.equals(root) && dir.getParentFile() != null) {
            dir = dir.getParentFile();
            show();
        } else {
            super.onBackPressed();
        }
    }
}
