package app.qinfiles;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The recycle bin: a hidden folder on the same storage as the file, so binning is a rename. Each
 * item sits in its own folder named time-random, beside a note of where it came from.
 */
final class Bin {
    private Bin() {}

    static final String NAME = ".FilesBin";
    private static final String NOTE = "from";

    static final class Entry {
        File box, item, origin;
        long when;
    }

    static void put(File f, File root) throws IOException {
        File bin = new File(root, NAME);
        if (Fs.inside(f, bin) || Fs.inside(bin, f)) throw new IOException("Cannot bin " + f.getName());
        long now = System.currentTimeMillis();
        File box = new File(bin, now + "-" + (int) (Math.random() * 1000000));
        if (!box.mkdirs()) throw new IOException("Cannot use the recycle bin");
        java.nio.file.Files.write(new File(box, NOTE).toPath(), f.getAbsolutePath().getBytes("UTF-8"));
        File in = new File(box, "item");
        if (!in.mkdir() || !f.renameTo(new File(in, f.getName()))) {
            Fs.delete(box);
            throw new IOException("Cannot bin " + f.getName());
        }
    }

    static List<Entry> list(File root) {
        List<Entry> out = new ArrayList<>();
        File[] all = new File(root, NAME).listFiles();
        if (all == null) return out;
        for (File box : all) {
            File[] in = new File(box, "item").listFiles();
            if (in == null || in.length == 0) continue;
            try {
                Entry e = new Entry();
                e.box = box;
                e.item = in[0];
                e.origin = new File(new String(java.nio.file.Files.readAllBytes(
                        new File(box, NOTE).toPath()), "UTF-8"));
                e.when = Long.parseLong(box.getName().split("-")[0]);
                out.add(e);
            } catch (IOException | NumberFormatException ignored) {
                // Not one of ours.
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.when, a.when));
        return out;
    }

    /** Puts it back where it was, under a new name if that one is now taken. */
    static File restore(Entry e) throws IOException {
        File dir = e.origin.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot recreate the folder");
        File to = Fs.free(dir, e.origin.getName(), e.item.isDirectory());
        if (!e.item.renameTo(to)) throw new IOException("Cannot restore " + e.origin.getName());
        Fs.delete(e.box);
        return to;
    }

    static void empty(File root) throws IOException {
        File bin = new File(root, NAME);
        if (bin.exists()) Fs.delete(bin);
    }
}
