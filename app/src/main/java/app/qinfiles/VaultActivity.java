package app.qinfiles;

import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Environment;
import android.view.WindowManager;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.qinfiles.prism.VaultFileRecord;
import app.qinfiles.prism.VaultService;

/** Prism's private vault: files encrypted into the app's own storage, behind a PIN. */
public class VaultActivity extends Pages {
    private String pin;
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        page("Private vault", new ArrayList<>());
        ask();
    }

    private void ask() {
        boolean fresh = !VaultService.INSTANCE.isPasswordSet(this);
        List<Row> out = new ArrayList<>();
        out.add(new Row(fresh ? "Choose a PIN" : "Enter your PIN", fresh
                ? "Nobody can recover it. Uninstalling Files deletes the vault." : null, this::ask));
        page("Private vault", out);
        if (fresh) {
            form("New PIN", new String[]{"PIN, 4 or more", "Again"}, new String[]{"", ""}, 0, v -> {
                if (v[0].length() < 4 || !v[0].equals(v[1])) {
                    toast("PINs must match and be 4 or more");
                    return;
                }
                VaultService.INSTANCE.setPassword(this, v[0]);
                unlocked(v[0]);
            });
        } else {
            form("PIN", new String[]{"PIN"}, new String[]{""}, 0, v -> {
                if (VaultService.INSTANCE.verifyPassword(this, v[0])) unlocked(v[0]);
                else toast("Wrong PIN");
            });
        }
    }

    private void unlocked(String entered) {
        pin = entered;
        show();
        String add = getIntent().getStringExtra("add");
        getIntent().removeExtra("add");
        if (add != null) lock(new File(add));
    }

    private void show() {
        List<Row> out = new ArrayList<>();
        for (VaultFileRecord r : VaultService.INSTANCE.loadRecords(this)) {
            Row row = new Row(r.getOriginalName() + (r.isFolder() ? "/" : ""), "From " + r.getOriginalPath(),
                    () -> itemMenu(r));
            row.menu = () -> itemMenu(r);
            out.add(row);
        }
        if (out.isEmpty()) out.add(new Row("Empty. Use a file's menu, Move to vault.", null, null));
        page("Private vault", out);
    }

    private void itemMenu(VaultFileRecord r) {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Restore", () -> {
            File to = new File(r.getOriginalPath());
            if (to.exists()) {
                toast("Something is already at " + to.getName() + ". Rename it first.");
                return;
            }
            work("Restoring", () -> {
                File parent = to.getParentFile();
                if (parent != null) parent.mkdirs();
                VaultService.INSTANCE.unlockFile(this, r, pin);
                scan(to);
            });
        });
        m.put("Delete for good", () -> Ui.confirm(this, "Delete " + r.getOriginalName() + "?", "Delete",
                () -> work("Deleting", () -> {
                    new File(r.getScrambledPath()).delete();
                    List<VaultFileRecord> left = new ArrayList<>(VaultService.INSTANCE.loadRecords(this));
                    left.removeIf(x -> x.getId().equals(r.getId()));
                    VaultService.INSTANCE.saveRecords(this, left);
                })));
        Ui.menu(this, r.getOriginalName(), m);
    }

    private void lock(File f) {
        if (f.equals(Environment.getExternalStorageDirectory()) || !f.exists()) return;
        Ui.confirm(this, "Encrypt and move " + f.getName() + " into the vault?", "Move",
                () -> work("Encrypting", () -> {
                    if (f.isDirectory()) VaultService.INSTANCE.lockDirectory(this, f, pin, false);
                    else VaultService.INSTANCE.lockFile(this, f, pin, false, null, null, false);
                    scan(f);
                }));
    }

    private void scan(File f) {
        MediaScannerConnection.scanFile(getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
    }

    private interface Work {
        void run() throws Exception;
    }

    private void work(String what, Work job) {
        if (busy) return;
        busy = true;
        toast(what + "...");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        io.execute(() -> {
            String error = null;
            try {
                job.run();
            } catch (Throwable e) {
                error = what + " failed: " + e.getMessage();
            }
            String said = error;
            ui.post(() -> {
                busy = false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (said != null) toast(said);
                if (!isDestroyed()) show();
            });
        });
    }

    /** The vault closes as soon as it is out of sight. */
    @Override
    protected void onStop() {
        super.onStop();
        if (!busy) finish();
    }
}
