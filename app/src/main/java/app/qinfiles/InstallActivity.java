package app.qinfiles;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Installs split apps: an .apks, .xapk or .apkm bundle, or several .apk parts picked together. */
public class InstallActivity extends Screen {
    private static final String RESULT = "app.qinfiles.INSTALLED";
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        root.setGravity(Gravity.CENTER);
        status = Ui.text(this, "Preparing...", 21, Theme.text);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Theme.px(20), 0, Theme.px(20), 0);
        root.addView(status);
        setContentView(root);
        if (b != null) return;
        ArrayList<String> paths = getIntent().getStringArrayListExtra("paths");
        if (paths == null || paths.isEmpty()) {
            finish();
            return;
        }
        io.execute(() -> {
            try {
                install(paths);
                ui.post(() -> status.setText("Waiting for Android..."));
            } catch (Exception e) {
                ui.post(() -> status.setText("Could not install: " + e.getMessage()));
            }
        });
    }

    /** Parts built for other processors are left out. */
    static boolean fits(String name, String[] abis) {
        String n = name.toLowerCase(Locale.ROOT).replace('-', '_');
        for (String abi : new String[]{"arm64_v8a", "armeabi_v7a", "x86_64", "x86"}) {
            if (n.contains("config." + abi) || n.contains("split_" + abi)) {
                for (String have : abis) if (have.replace('-', '_').equals(abi)) return true;
                return false;
            }
        }
        return true;
    }

    private void install(List<String> paths) throws IOException {
        PackageInstaller installer = getPackageManager().getPackageInstaller();
        int id = installer.createSession(new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL));
        try (PackageInstaller.Session session = installer.openSession(id)) {
            int n = 0;
            for (String path : paths) {
                File f = new File(path);
                if (Fs.ext(f.getName()).equals("apk")) {
                    try (InputStream in = new FileInputStream(f)) {
                        add(session, n++, in, f.length());
                    }
                    continue;
                }
                try (ZipFile z = new ZipFile(f)) {
                    Enumeration<? extends ZipEntry> all = z.entries();
                    while (all.hasMoreElements()) {
                        ZipEntry e = all.nextElement();
                        String name = e.getName();
                        if (name.endsWith(".obb") && name.startsWith("Android/obb/")) obb(z, e);
                        if (!name.endsWith(".apk") || !fits(name, Build.SUPPORTED_ABIS)) continue;
                        try (InputStream in = z.getInputStream(e)) {
                            add(session, n++, in, e.getSize());
                        }
                    }
                }
            }
            if (n == 0) throw new IOException("No app inside");
            Intent back = new Intent(this, InstallActivity.class).setAction(RESULT);
            session.commit(PendingIntent.getActivity(this, id, back, PendingIntent.FLAG_UPDATE_CURRENT)
                    .getIntentSender());
        } catch (IOException | RuntimeException e) {
            try {
                installer.abandonSession(id);
            } catch (RuntimeException gone) {
                // Already closed.
            }
            throw e;
        }
    }

    private static void add(PackageInstaller.Session session, int n, InputStream in, long size) throws IOException {
        try (OutputStream out = session.openWrite("part" + n + ".apk", 0, size)) {
            pump(in, out);
            session.fsync(out);
        }
    }

    /** Game data that comes inside an .xapk. */
    private static void obb(ZipFile z, ZipEntry e) {
        try {
            File shared = Environment.getExternalStorageDirectory();
            File to = new File(shared, e.getName());
            if (!Fs.inside(to, new File(shared, "Android/obb"))) return;
            to.getParentFile().mkdirs();
            try (InputStream in = z.getInputStream(e); OutputStream out = new FileOutputStream(to)) {
                pump(in, out);
            }
        } catch (IOException ignored) {
            // The app may still install and fetch its data itself.
        }
    }

    private static void pump(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!RESULT.equals(i.getAction())) return;
        int code = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            startActivity((Intent) i.getParcelableExtra(Intent.EXTRA_INTENT));
        } else if (code == PackageInstaller.STATUS_SUCCESS) {
            toast("Installed");
            finish();
        } else {
            String why = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            status.setText("Not installed" + (why == null ? "" : ": " + why));
        }
    }
}
