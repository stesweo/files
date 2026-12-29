package app.qinfiles;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.File;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.qinfiles.prism.Bridge;
import app.qinfiles.prism.FtpServer;
import app.qinfiles.prism.NetworkConnectionModel;
import app.qinfiles.prism.RemoteClient;
import app.qinfiles.prism.RemoteFileItem;
import app.qinfiles.prism.WebSharingServer;

/** Sharing this phone's files, and browsing other machines', using Prism's servers and clients. */
public class NetActivity extends Pages {
    private static final int PICK = 1, FTP_PORT = 2221;
    private static final String[] TYPES = {"FTP", "SFTP", "LAN/SMB", "WebDav"};

    /** Network work, one thing at a time so a connection is never used twice at once. */
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private RemoteClient client;
    private NetworkConnectionModel connection;
    private String path, busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Bridge.init(this);
        home();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (connection == null) home();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        disconnect();
        net.shutdown();
    }

    private String sharedFolder() {
        return Environment.getExternalStorageDirectory().getAbsolutePath();
    }

    private String ftpPassword() {
        String p = Prefs.sp(this).getString("ftpPassword", null);
        if (p == null) {
            p = String.valueOf(100000 + new SecureRandom().nextInt(900000));
            Prefs.sp(this).edit().putString("ftpPassword", p).apply();
        }
        return p;
    }

    private void refresh() {
        ui.postDelayed(() -> {
            if (isDestroyed()) return;
            ServerService.update(getApplicationContext());
            if (connection == null) home();
        }, 400);
    }

    private void home() {
        List<Row> out = new ArrayList<>();
        out.add(new Row("Share this phone", null, null));
        boolean ftp = FtpServer.INSTANCE.isRunning();
        Row f = new Row("FTP server", ftp ? "ftp://" + FtpServer.INSTANCE.getLocalIpAddress() + ":" + FTP_PORT
                + "\nUser files, password " + ftpPassword() : "Reach your files from a computer", () -> {
            if (FtpServer.INSTANCE.isRunning()) Bridge.ftpStop(this::refresh);
            else Bridge.ftpStart(FTP_PORT, sharedFolder(), "files", ftpPassword(), this::refresh);
            refresh();
        });
        f.right = ftp ? "[ON]" : "[OFF]";
        out.add(f);
        boolean web = WebSharingServer.INSTANCE.isLocalActive();
        Row w = new Row("Web share", web ? WebSharingServer.INSTANCE.getLocalUrl() + "\nHold # for a QR code"
                : "Open your files in a browser on the same Wi-Fi", () -> {
            if (WebSharingServer.INSTANCE.isLocalActive()) Bridge.webStop(this::refresh);
            else Bridge.webStart(this, sharedFolder(), this::refresh);
            refresh();
        });
        w.right = web ? "[ON]" : "[OFF]";
        if (web) w.menu = () -> code(WebSharingServer.INSTANCE.getLocalUrl());
        out.add(w);
        boolean far = WebSharingServer.INSTANCE.isInternetActive();
        Row t = new Row("Internet link", far ? WebSharingServer.INSTANCE.getInternetUrl() + "\nHold # for a QR code"
                : "A public link through localhost.run", () -> {
            if (WebSharingServer.INSTANCE.isInternetActive()) {
                WebSharingServer.INSTANCE.stopInternetTunnel();
                refresh();
            } else {
                Ui.confirm(this, "Share your storage over the internet?", "Share", () -> {
                    WebSharingServer.INSTANCE.startInternetTunnel(getApplicationContext(), sharedFolder(), () -> {
                        refresh();
                        return kotlin.Unit.INSTANCE;
                    });
                    refresh();
                });
            }
        });
        t.right = far ? "[ON]" : "[OFF]";
        if (far) t.menu = () -> code(WebSharingServer.INSTANCE.getInternetUrl());
        out.add(t);
        out.add(new Row("Other machines", null, null));
        for (NetworkConnectionModel c : Bridge.connections(this)) {
            Row r = new Row(c.getName(), c.getUsername().isEmpty() ? "No sign-in" : c.getUsername(), () -> connect(c));
            r.menu = () -> {
                Map<String, Runnable> m = new LinkedHashMap<>();
                m.put("Open", () -> connect(c));
                m.put("Edit", () -> edit(c.getType(), c));
                m.put("Forget", () -> {
                    Bridge.forget(this, c.getId());
                    home();
                });
                Ui.menu(this, c.getName(), m);
            };
            out.add(r);
        }
        out.add(new Row("+ Add a server", "FTP, SFTP, Windows share or WebDAV", () -> {
            Map<String, Runnable> m = new LinkedHashMap<>();
            for (String type : TYPES) m.put(type, () -> edit(type, null));
            Ui.menu(this, "Kind of server", m);
        }));
        page("Network", out);
    }

    private void code(String url) {
        BitMatrix bits;
        try {
            bits = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 360, 360);
        } catch (Exception e) {
            toast("No link yet");
            return;
        }
        Bitmap b = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 360; y++) {
            for (int x = 0; x < 360; x++) b.setPixel(x, y, bits.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
        }
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = Ui.column(this);
        ImageView v = new ImageView(this);
        v.setImageBitmap(b);
        box.addView(v, Ui.lp(Theme.px(400), Theme.px(400)));
        TextView t = Ui.text(this, url, 15, Theme.text);
        t.setPadding(Theme.px(8), Theme.px(8), Theme.px(8), Theme.px(8));
        box.addView(t);
        d.setContentView(box);
        d.show();
    }

    private void edit(String type, NetworkConnectionModel old) {
        int usual = type.equals("FTP") ? 21 : type.equals("SFTP") ? 22 : type.equals("LAN/SMB") ? 445 : 443;
        String[] start = old == null ? new String[]{"", String.valueOf(usual), "", "", "/"}
                : new String[]{old.getHost(), String.valueOf(old.getPort()), old.getUsername(), old.getPassword(),
                        old.getRootPath()};
        form(type, new String[]{"Address", "Port", "User (empty for guest)", "Password", "Folder"}, start, 3, v -> {
            if (v[0].isEmpty()) return;
            int port;
            try {
                port = Integer.parseInt(v[1]);
            } catch (NumberFormatException e) {
                port = usual;
            }
            // WebDAV is encrypted unless the address says otherwise.
            boolean https = !v[0].startsWith("http://") && port != 80;
            Bridge.save(this, old == null ? null : old.getId(), type,
                    v[0].replaceFirst("^[a-z]+://", ""), port, v[2], v[3], v[4], https);
            home();
        });
    }

    private interface Work {
        void run() throws Exception;
    }

    private void work(String what, Work job, Runnable then) {
        if (busy != null) {
            toast("Still " + busy.toLowerCase(java.util.Locale.ROOT));
            return;
        }
        busy = what;
        toast(what + "...");
        net.execute(() -> {
            String error = null;
            try {
                job.run();
            } catch (Throwable e) {
                error = e.getMessage() == null ? what + " failed" : e.getMessage();
            }
            String said = error;
            ui.post(() -> {
                busy = null;
                if (isDestroyed()) return;
                if (said != null) toast(said);
                then.run();
            });
        });
    }

    private void connect(NetworkConnectionModel c) {
        RemoteClient next = Bridge.client(this, c);
        boolean[] ok = new boolean[1];
        work("Connecting", () -> {
            next.connect();
            ok[0] = true;
        }, () -> {
            if (!ok[0]) return;
            client = next;
            connection = c;
            path = c.getRootPath();
            open(path);
        });
    }

    private void disconnect() {
        RemoteClient old = client;
        client = null;
        connection = null;
        if (old != null && !net.isShutdown()) {
            net.execute(() -> {
                try {
                    old.disconnect();
                } catch (Throwable ignored) {
                    // Gone either way.
                }
            });
        }
    }

    private void open(String folder) {
        RemoteClient c = client;
        List<RemoteFileItem> items = new ArrayList<>();
        boolean[] ok = new boolean[1];
        work("Listing", () -> {
            items.addAll(c.listDirectory(folder));
            ok[0] = true;
        }, () -> {
            if (!ok[0] || c != client) return;
            path = folder;
            items.sort((a, b) -> a.isDirectory() != b.isDirectory() ? (a.isDirectory() ? -1 : 1)
                    : a.getName().compareToIgnoreCase(b.getName()));
            List<Row> out = new ArrayList<>();
            for (RemoteFileItem i : items) {
                Row r = new Row(i.getName() + (i.isDirectory() ? "/" : ""),
                        i.isDirectory() ? "Folder" : Fs.size(i.getSize()), () -> {
                    if (i.isDirectory()) open(i.getPath());
                    else download(i);
                });
                r.menu = () -> itemMenu(i);
                out.add(r);
            }
            Row add = new Row("+ Upload or new folder", null, () -> pageMenu().run());
            out.add(add);
            page(folder, out);
            list.setSelection(0);
        });
    }

    @Override
    Runnable pageMenu() {
        if (connection == null) return null;
        return () -> {
            Map<String, Runnable> m = new LinkedHashMap<>();
            m.put("Upload a file", () -> startActivityForResult(new Intent(this, MainActivity.class)
                    .setAction(Intent.ACTION_GET_CONTENT), PICK));
            m.put("New folder", () -> form("New folder", new String[]{"Name"}, new String[]{""}, -1, v -> {
                if (!Fs.validName(v[0])) return;
                RemoteClient c = client;
                String to = join(v[0]);
                work("Creating", () -> c.createDirectory(to), () -> open(path));
            }));
            m.put("Disconnect", () -> {
                disconnect();
                home();
            });
            Ui.menu(this, connection.getName(), m);
        };
    }

    private String join(String name) {
        return (path.endsWith("/") ? path : path + "/") + name;
    }

    private void itemMenu(RemoteFileItem i) {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Download", () -> download(i));
        m.put("Rename", () -> form("Rename", new String[]{"Name"}, new String[]{i.getName()}, -1, v -> {
            if (!Fs.validName(v[0]) || v[0].equals(i.getName())) return;
            RemoteClient c = client;
            String to = join(v[0]);
            work("Renaming", () -> {
                if (c.exists(to)) throw new java.io.IOException("That name is taken");
                c.rename(i.getPath(), to);
            }, () -> open(path));
        }));
        m.put("Delete", () -> Ui.confirm(this, "Delete " + i.getName() + " from the server?", "Delete", () -> {
            RemoteClient c = client;
            work("Deleting", () -> c.deleteRecursive(i.getPath(), i.isDirectory()), () -> open(path));
        }));
        m.put("Upload or new folder", () -> pageMenu().run());
        Ui.menu(this, i.getName(), m);
    }

    private void download(RemoteFileItem i) {
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        RemoteClient c = client;
        work("Downloading", () -> fetch(c, i, dir), () -> toast("Saved in Download"));
    }

    private void fetch(RemoteClient c, RemoteFileItem i, File dir) throws Exception {
        // A server chooses these names, so they may not point anywhere else.
        if (!Fs.validName(i.getName())) throw new java.io.IOException("Unsafe file name from the server");
        File to = Fs.free(dir, i.getName(), i.isDirectory());
        if (i.isDirectory()) {
            if (!to.mkdirs()) throw new java.io.IOException("Cannot create " + to.getName());
            for (RemoteFileItem child : c.listDirectory(i.getPath())) fetch(c, child, to);
        } else {
            boolean done = false;
            try {
                Bridge.download(c, i.getPath(), to.getAbsolutePath(), x -> {});
                done = true;
            } finally {
                if (!done) to.delete();
            }
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code != PICK || result != RESULT_OK || data == null || client == null) return;
        Uri u = data.getData();
        if (u == null || u.getPath() == null) return;
        File f = new File(u.getPath());
        RemoteClient c = client;
        String to = join(f.getName());
        work("Uploading", () -> {
            if (c.exists(to)) throw new java.io.IOException("The server already has " + f.getName());
            Bridge.upload(c, f.getAbsolutePath(), to, x -> {});
        }, () -> open(path));
    }

    @Override
    public void onBackPressed() {
        if (connection == null) {
            super.onBackPressed();
        } else if (path.equals(connection.getRootPath()) || path.equals("/")) {
            disconnect();
            home();
        } else {
            String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
            int slash = p.lastIndexOf('/');
            open(slash <= 0 ? "/" : p.substring(0, slash));
        }
    }
}
