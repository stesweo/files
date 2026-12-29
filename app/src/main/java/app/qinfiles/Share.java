package app.qinfiles;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Hands single files to other apps. Not exported: an app can read only what it was granted. */
public class Share extends ContentProvider {
    private static final String AUTHORITY = "app.qinfiles.share";

    static Uri uri(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).path(f.getAbsolutePath()).build();
    }

    static String mime(String name) {
        if (Fs.ext(name).equals("apk")) return "application/vnd.android.package-archive";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Fs.ext(name));
        if (m != null) return m;
        return Fs.TEXT.equals(Fs.kind(name)) ? "text/plain" : "application/octet-stream";
    }

    /** Only shared storage and memory cards, never this app's own files. */
    private File file(Uri uri) throws FileNotFoundException {
        try {
            File f = new File(uri.getPath()).getCanonicalFile();
            String p = f.getPath();
            if (p.startsWith("/storage/") || Fs.inside(f, Environment.getExternalStorageDirectory())) return f;
        } catch (IOException ignored) {
            // Falls through to the refusal.
        }
        throw new FileNotFoundException("Not shared");
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read only");
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String s, String[] a, String o) {
        File f;
        try {
            f = file(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        MatrixCursor c = new MatrixCursor(cols);
        c.addRow(row);
        return c;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return mime(uri.getLastPathSegment()); }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
