package app.qinfiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** File work. Plain java.io and no Android, so it can be tested on a computer. Nothing is overwritten. */
final class Fs {
    private Fs() {}

    static final int BY_NAME = 0, BY_DATE = 1, BY_SIZE = 2, BY_TYPE = 3;

    /** Set to stop the running job. */
    static volatile boolean cancelled;

    static final String IMAGE = "image", VIDEO = "video", AUDIO = "audio", TEXT = "text", APK = "apk",
            ZIP = "zip", DOC = "doc", OTHER = "other";

    static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    static String kind(String name) {
        switch (ext(name)) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp": case "heic": return IMAGE;
            case "mp4": case "mkv": case "webm": case "3gp": case "avi": case "mov": return VIDEO;
            case "mp3": case "m4a": case "ogg": case "opus": case "wav": case "flac": case "aac": case "amr":
                return AUDIO;
            case "txt": case "md": case "log": case "json": case "xml": case "csv": case "html": case "htm":
            case "ini": case "conf": case "cfg": case "properties": case "yml": case "yaml": case "sh":
            case "py": case "java": case "kt": case "js": case "css": case "c": case "h": case "cpp":
            case "gradle": case "vcf": case "srt": case "lrc": return TEXT;
            case "apk": case "apks": case "xapk": case "apkm": return APK;
            case "zip": case "jar": case "cbz": case "7z": case "rar": case "tar": case "gz": case "tgz":
            case "xz": case "bz2": case "cbr": return ZIP;
            case "pdf": case "doc": case "docx": case "xls": case "xlsx": case "ppt": case "pptx": case "odt":
            case "epub": case "ods": case "odp": return DOC;
            default: return OTHER;
        }
    }

    static List<File> list(File dir, boolean hidden, int sort) {
        List<File> out = new ArrayList<>();
        File[] all = dir.listFiles();
        if (all == null) return out;
        for (File f : all) if (hidden || !f.getName().startsWith(".")) out.add(f);
        sort(out, sort);
        return out;
    }

    /** Folders first; newest or biggest first for date and size. */
    static void sort(List<File> files, int by) {
        Collections.sort(files, (a, b) -> {
            boolean da = a.isDirectory(), db = b.isDirectory();
            if (da != db) return da ? -1 : 1;
            int r = 0;
            if (by == BY_DATE) r = Long.compare(b.lastModified(), a.lastModified());
            else if (by == BY_SIZE && !da) r = Long.compare(b.length(), a.length());
            else if (by == BY_TYPE && !da) r = ext(a.getName()).compareTo(ext(b.getName()));
            return r != 0 ? r : a.getName().compareToIgnoreCase(b.getName());
        });
    }

    static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes / 1024.0;
        int u = 0;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024;
            u++;
        }
        return String.format(Locale.US, v < 10 ? "%.1f %s" : "%.0f %s", v, units[u]);
    }

    /** Dec 16, with the year only when it is not this one. */
    static String date(long millis) {
        SimpleDateFormat year = new SimpleDateFormat("yyyy", Locale.US);
        Date d = new Date(millis);
        boolean now = year.format(d).equals(year.format(new Date()));
        return new SimpleDateFormat(now ? "MMM d" : "MMM d yyyy", Locale.US).format(d);
    }

    static boolean isLink(File f) {
        return Files.isSymbolicLink(f.toPath());
    }

    /** True if [f] is [dir] or somewhere inside it. */
    static boolean inside(File f, File dir) throws IOException {
        String p = f.getCanonicalPath(), d = dir.getCanonicalPath();
        return p.equals(d) || p.startsWith(d.endsWith(File.separator) ? d : d + File.separator);
    }

    /** A name that is safe to create in a folder. */
    static boolean validName(String s) {
        return !s.isEmpty() && !s.equals(".") && !s.equals("..") && s.indexOf('/') < 0 && s.indexOf('\0') < 0;
    }

    /** dir/name, or "name (1).ext" and so on if that is taken. */
    static File free(File dir, String name, boolean folder) {
        File f = new File(dir, name);
        int dot = folder ? -1 : name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, end = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; f.exists() || isLink(f); i++) f = new File(dir, base + " (" + i + ")" + end);
        return f;
    }

    private static void check() throws IOException {
        if (cancelled) throw new IOException("Cancelled");
    }

    private static void pump(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0; ) {
            check();
            out.write(buf, 0, n);
        }
    }

    /** Copies into [dir] and returns what was made. A half-made copy is removed. */
    static File copy(File from, File dir) throws IOException {
        if (from.isDirectory() && inside(dir, from)) throw new IOException("Cannot put a folder inside itself");
        File to = free(dir, from.getName(), from.isDirectory());
        try {
            copyInto(from, to);
        } catch (IOException e) {
            delete(to);
            throw e;
        }
        return to;
    }

    private static void copyInto(File from, File to) throws IOException {
        check();
        if (from.isDirectory()) {
            if (isLink(from)) return;
            if (!to.mkdir()) throw new IOException("Cannot create " + to.getName());
            File[] all = from.listFiles();
            if (all == null) throw new IOException("Cannot read " + from.getName());
            for (File f : all) copyInto(f, new File(to, f.getName()));
        } else {
            try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
                pump(in, out);
            }
        }
        to.setLastModified(from.lastModified());
    }

    /** Renames when it can; across storage devices it copies and only then removes the original. */
    static File move(File from, File dir) throws IOException {
        if (dir.getCanonicalFile().equals(from.getCanonicalFile().getParentFile())) return from;
        if (from.isDirectory() && inside(dir, from)) throw new IOException("Cannot put a folder inside itself");
        File to = free(dir, from.getName(), from.isDirectory());
        if (from.renameTo(to)) return to;
        to = copy(from, dir);
        delete(from);
        return to;
    }

    /** Removes a file or a whole folder. Links are removed, never followed. */
    static void delete(File f) throws IOException {
        if (f.isDirectory() && !isLink(f)) {
            File[] all = f.listFiles();
            if (all != null) for (File c : all) delete(c);
        }
        if (!f.delete() && (f.exists() || isLink(f))) throw new IOException("Cannot delete " + f.getName());
    }

    static void zip(List<File> from, File to) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(to))) {
            for (File f : from) add(out, f, f.getName(), to);
        } catch (IOException e) {
            to.delete();
            throw e;
        }
    }

    private static void add(ZipOutputStream out, File f, String name, File self) throws IOException {
        check();
        if (f.equals(self)) return;
        if (f.isDirectory()) {
            if (isLink(f)) return;
            out.putNextEntry(new ZipEntry(name + "/"));
            out.closeEntry();
            File[] all = f.listFiles();
            if (all == null) throw new IOException("Cannot read " + f.getName());
            for (File c : all) add(out, c, name + "/" + c.getName(), self);
        } else {
            ZipEntry e = new ZipEntry(name);
            e.setTime(f.lastModified());
            out.putNextEntry(e);
            try (InputStream in = new FileInputStream(f)) {
                pump(in, out);
            }
            out.closeEntry();
        }
    }

    /** Unpacks into a new folder beside the archive, refusing entries that point outside it. */
    static File unzip(File archive, File dir) throws IOException {
        String n = archive.getName();
        int dot = n.lastIndexOf('.');
        File to = free(dir, dot > 0 ? n.substring(0, dot) : n + " files", true);
        try (ZipFile z = new ZipFile(archive, StandardCharsets.UTF_8)) {
            if (!to.mkdir()) throw new IOException("Cannot create " + to.getName());
            Enumeration<? extends ZipEntry> all = z.entries();
            while (all.hasMoreElements()) {
                check();
                ZipEntry e = all.nextElement();
                File f = new File(to, e.getName());
                if (!inside(f, to)) throw new IOException("Unsafe path in archive");
                if (e.isDirectory()) {
                    f.mkdirs();
                    continue;
                }
                f.getParentFile().mkdirs();
                try (InputStream in = z.getInputStream(e); OutputStream out = new FileOutputStream(f)) {
                    pump(in, out);
                }
            }
        } catch (IOException | RuntimeException e) {
            if (to.exists()) delete(to);
            throw e instanceof IOException ? (IOException) e : new IOException("Bad archive");
        }
        return to;
    }

    /** {bytes, files, folders} under [f]. */
    static void measure(File f, long[] total) {
        if (cancelled) return;
        if (f.isDirectory()) {
            if (isLink(f)) return;
            File[] all = f.listFiles();
            if (all == null) return;
            for (File c : all) {
                if (c.isDirectory()) total[2]++;
                measure(c, total);
            }
        } else {
            total[0] += f.length();
            total[1]++;
        }
    }

    /** Names containing [query], anywhere below [dir]. */
    static void search(File dir, String query, boolean hidden, List<File> out, int max) {
        File[] all = dir.listFiles();
        if (all == null || cancelled) return;
        for (File f : all) {
            if (out.size() >= max) return;
            if (!hidden && f.getName().startsWith(".")) continue;
            if (f.getName().toLowerCase(Locale.ROOT).contains(query)) out.add(f);
            if (f.isDirectory() && !isLink(f)) search(f, query, hidden, out, max);
        }
    }
}
