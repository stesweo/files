package app.qinfiles;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;

import org.apache.commons.compress.PasswordRequiredException;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Lists archives and takes files out of them. ZIP, 7z, TAR, GZ, XZ and BZ2 are read in Java; RAR
 * (including RAR5) by the 7-Zip program from Prism. Nothing is ever written outside the folder given.
 */
final class Archive {
    private Archive() {}

    /** Path of the 7-Zip program, set by the app at start. */
    static String sevenZip;

    /** One file or folder in an archive; [path] uses / and never starts with one. */
    static class Item {
        final String path;
        final boolean dir;
        final long size;

        Item(String path, boolean dir, long size) {
            this.path = path;
            this.dir = dir;
            this.size = size;
        }
    }

    /** Sees every entry in turn; returns where to write it, or null to pass it by. */
    private interface Visitor {
        OutputStream open(Item item) throws IOException;
    }

    private static boolean isRar(File f) {
        String e = Fs.ext(f.getName());
        return e.equals("rar") || e.equals("cbr");
    }

    static boolean isArchive(String name) {
        return Fs.ZIP.equals(Fs.kind(name));
    }

    /** The archive kind from the file's first bytes, for files that arrive without a usable name. */
    static String sniff(File f) {
        byte[] h = new byte[265];
        try (InputStream in = new FileInputStream(f)) {
            int n = 0, r;
            while (n < h.length && (r = in.read(h, n, h.length - n)) > 0) n += r;
        } catch (IOException e) {
            return null;
        }
        if (h[0] == 'P' && h[1] == 'K') return "zip";
        if (h[0] == '7' && h[1] == 'z' && h[2] == (byte) 0xBC) return "7z";
        if (h[0] == 'R' && h[1] == 'a' && h[2] == 'r' && h[3] == '!') return "rar";
        if (h[0] == 0x1f && h[1] == (byte) 0x8b) return "gz";
        if (h[0] == (byte) 0xFD && h[1] == '7' && h[2] == 'z') return "xz";
        if (h[0] == 'B' && h[1] == 'Z' && h[2] == 'h') return "bz2";
        if (h[257] == 'u' && h[258] == 's' && h[259] == 't' && h[260] == 'a' && h[261] == 'r') return "tar";
        return null;
    }

    static boolean locked(File f) {
        try {
            String e = Fs.ext(f.getName());
            if ((e.equals("rar") || e.equals("cbr"))) {
                for (String line : run(Arrays.asList("l", "-slt", "-p", f.getPath()), null)) {
                    if (line.equals("Encrypted = +")) return true;
                }
            } else if (e.equals("7z")) {
                try (SevenZFile z = SevenZFile.builder().setFile(f).get()) {
                    for (SevenZArchiveEntry first; (first = z.getNextEntry()) != null; ) {
                        if (first.isDirectory() || first.getSize() == 0) continue;
                        z.read(new byte[1]);
                        break;
                    }
                }
            } else if (e.equals("zip") || e.equals("jar") || e.equals("cbz")) {
                try (ZipFile z = new ZipFile(f)) {
                    return z.isEncrypted();
                }
            }
        } catch (PasswordRequiredException e) {
            return true;
        } catch (Exception e) {
            // Listing reports what is wrong; a RAR with hidden names says so only in words.
            String why = String.valueOf(e.getMessage());
            return why.contains("password") || why.contains("encrypted");
        }
        return false;
    }

    /** A clean relative path, or null for names that would climb out of a folder. */
    static String clean(String name) {
        StringBuilder out = new StringBuilder();
        for (String part : name.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..") || part.indexOf('\0') >= 0) return null;
            if (out.length() > 0) out.append('/');
            out.append(part);
        }
        return out.length() == 0 ? null : out.toString();
    }

    static List<Item> list(File f, String password) throws IOException {
        List<Item> out = new ArrayList<>();
        try {
            if (isRar(f)) rarList(f, password, out);
            else {
                walk(f, password, item -> {
                    out.add(item);
                    return null;
                });
            }
        } catch (Exception | OutOfMemoryError e) {
            throw explain(e, password);
        }
        return out;
    }

    /**
     * Takes [path] (a file, or a folder with all in it; "" for everything) out into [dir], under its
     * own name, without overwriting. Returns what was made.
     */
    static File pull(File archive, String path, File dir, String password) throws IOException {
        boolean all = path.isEmpty();
        String name = all ? baseName(archive.getName()) : path.substring(path.lastIndexOf('/') + 1);
        boolean folder = all;
        if (!all) {
            folder = true;
            for (Item i : list(archive, password)) {
                if (i.path.equals(path)) {
                    folder = i.dir;
                    break;
                }
            }
        }
        File to = Fs.free(dir, name, folder);
        if (folder && !to.mkdirs()) throw new IOException("Cannot create " + to.getName());
        boolean isFolder = folder;
        Visitor v = item -> {
            if (Fs.cancelled) throw new IOException("Cancelled");
            File f;
            if (all) f = new File(to, item.path);
            else if (item.path.equals(path) && !isFolder) f = to;
            else if (isFolder && item.path.startsWith(path + "/")) f = new File(to, item.path.substring(path.length() + 1));
            else return null;
            if (!Fs.inside(f, to)) throw new IOException("Unsafe path in archive");
            if (item.dir) {
                f.mkdirs();
                return null;
            }
            f.getParentFile().mkdirs();
            return new FileOutputStream(f);
        };
        try {
            if (isRar(archive)) rarPull(archive, password, v);
            else walk(archive, password, v);
            if (!to.exists()) throw new IOException("Not found in the archive");
        } catch (Exception | OutOfMemoryError e) {
            if (to.exists()) Fs.delete(to);
            throw explain(e, password);
        }
        return to;
    }

    static File extract(File from, File dir, String password) throws IOException {
        return pull(from, "", dir, password);
    }

    private static IOException explain(Throwable e, String password) {
        String why = String.valueOf(e.getMessage());
        if (why.equals("Cancelled") || why.startsWith("Unsafe") || why.startsWith("Not found")) return new IOException(why);
        return new IOException(password != null && !password.isEmpty() ? "Wrong password or damaged archive"
                : "Cannot read this archive");
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name + " files";
        return base.toLowerCase(Locale.ROOT).endsWith(".tar") ? base.substring(0, base.length() - 4) : base;
    }

    private static InputStream open(File f) throws IOException {
        return new BufferedInputStream(new FileInputStream(f));
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0; ) {
            if (Fs.cancelled) throw new IOException("Cancelled");
            out.write(buf, 0, n);
        }
    }

    private static void walk(File f, String password, Visitor v) throws IOException {
        String name = f.getName(), low = name.toLowerCase(Locale.ROOT), ext = Fs.ext(name);
        char[] key = password == null || password.isEmpty() ? null : password.toCharArray();
        if (ext.equals("zip") || ext.equals("jar") || ext.equals("cbz")) {
            try (ZipFile z = new ZipFile(f, key)) {
                // Names without the UTF-8 mark are nearly always UTF-8 too.
                z.setCharset(StandardCharsets.UTF_8);
                if (!z.isValidZipFile()) throw new IOException("Not a ZIP");
                for (net.lingala.zip4j.model.FileHeader h : z.getFileHeaders()) {
                    String p = clean(h.getFileName());
                    if (p == null) continue;
                    try (OutputStream out = v.open(new Item(p, h.isDirectory(), h.getUncompressedSize()))) {
                        if (out == null) continue;
                        try (InputStream in = z.getInputStream(h)) {
                            copy(in, out);
                        }
                    }
                }
            }
        } else if (ext.equals("7z")) {
            SevenZFile.Builder b = SevenZFile.builder().setFile(f);
            if (key != null) b.setPassword(key);
            try (SevenZFile z = b.get()) {
                for (SevenZArchiveEntry e; (e = z.getNextEntry()) != null; ) {
                    String p = e.getName() == null ? baseName(name) : clean(e.getName());
                    if (p == null) continue;
                    try (OutputStream out = v.open(new Item(p, e.isDirectory(), e.getSize()))) {
                        if (out == null) continue;
                        byte[] buf = new byte[1 << 16];
                        for (int n; (n = z.read(buf)) > 0; ) {
                            if (Fs.cancelled) throw new IOException("Cancelled");
                            out.write(buf, 0, n);
                        }
                    }
                }
            }
        } else if (ext.equals("tar")) {
            tar(open(f), v);
        } else if (low.endsWith(".tar.gz") || ext.equals("tgz")) {
            tar(new GzipCompressorInputStream(open(f), true), v);
        } else if (low.endsWith(".tar.xz")) {
            tar(new XZCompressorInputStream(open(f), true), v);
        } else if (low.endsWith(".tar.bz2")) {
            tar(new BZip2CompressorInputStream(open(f), true), v);
        } else if (ext.equals("gz") || ext.equals("xz") || ext.equals("bz2")) {
            // One compressed file, not a collection.
            try (OutputStream out = v.open(new Item(baseName(name), false, -1))) {
                if (out == null) return;
                try (InputStream in = ext.equals("gz") ? new GzipCompressorInputStream(open(f), true)
                        : ext.equals("xz") ? new XZCompressorInputStream(open(f), true)
                        : new BZip2CompressorInputStream(open(f), true)) {
                    copy(in, out);
                }
            }
        } else {
            throw new IOException("Unknown kind of archive");
        }
    }

    private static void tar(InputStream in, Visitor v) throws IOException {
        try (TarArchiveInputStream tar = new TarArchiveInputStream(in)) {
            for (TarArchiveEntry e; (e = tar.getNextEntry()) != null; ) {
                String p = clean(e.getName());
                // Links are skipped: they could point anywhere.
                if (p == null || !(e.isDirectory() || e.isFile())) continue;
                try (OutputStream out = v.open(new Item(p, e.isDirectory(), e.getSize()))) {
                    if (out != null) copy(tar, out);
                }
            }
        }
    }

    // ----- RAR, through 7-Zip -----

    /** Runs 7-Zip; its output goes to [to], or is returned as lines when [to] is null. */
    private static List<String> run(List<String> args, OutputStream to) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(sevenZip);
        command.addAll(args);
        ProcessBuilder b = new ProcessBuilder(command);
        File errors = File.createTempFile("seven", ".log", new File(System.getProperty("java.io.tmpdir", "/tmp")));
        b.redirectError(errors);
        Process p = b.start();
        List<String> lines = new ArrayList<>();
        try {
            p.getOutputStream().close();
            if (to != null) {
                try (InputStream in = p.getInputStream()) {
                    copy(in, to);
                }
            } else {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    for (String line; (line = r.readLine()) != null; ) lines.add(line);
                }
            }
            if (p.waitFor() != 0) {
                String why = new String(java.nio.file.Files.readAllBytes(errors.toPath()), StandardCharsets.UTF_8);
                throw new IOException(why.contains("password") || why.contains("encrypted")
                        ? "Needs a password" : "7-Zip could not read it");
            }
        } catch (InterruptedException e) {
            throw new IOException("Cancelled");
        } finally {
            p.destroy();
            errors.delete();
        }
        return lines;
    }

    private static void rarList(File f, String password, List<Item> out) throws IOException {
        List<String> lines = run(Arrays.asList("l", "-slt", "-sccUTF-8", "-p" + (password == null ? "" : password),
                f.getPath()), null);
        boolean entries = false, dir = false;
        String path = null;
        long size = 0;
        lines.add("");
        for (String line : lines) {
            if (line.startsWith("----------")) entries = true;
            else if (!entries) continue;
            else if (line.startsWith("Path = ")) path = line.substring(7);
            else if (line.startsWith("Folder = ")) dir = line.endsWith("+");
            else if (line.startsWith("Size = ") && line.length() > 7) size = Long.parseLong(line.substring(7));
            else if (line.isEmpty() && path != null) {
                if (clean(path) != null) out.add(new RarItem(clean(path), dir, size, path));
                path = null;
                dir = false;
                size = 0;
            }
        }
    }

    /** Keeps the name exactly as 7-Zip printed it, which is what it wants back. */
    private static final class RarItem extends Item {
        final String raw;

        RarItem(String path, boolean dir, long size, String raw) {
            super(path, dir, size);
            this.raw = raw;
        }
    }

    private static void rarPull(File f, String password, Visitor v) throws IOException {
        List<Item> items = new ArrayList<>();
        rarList(f, password, items);
        for (Item item : items) {
            try (OutputStream out = v.open(item)) {
                if (out == null) continue;
                // -spd: take the name literally, not as a wildcard.
                run(Arrays.asList("x", "-so", "-spd", "-p" + (password == null ? "" : password), f.getPath(),
                        "--", ((RarItem) item).raw), out);
            }
        }
    }

    static void zipWithPassword(List<File> files, File to, String password) throws IOException {
        ZipParameters p = new ZipParameters();
        p.setEncryptFiles(true);
        p.setEncryptionMethod(EncryptionMethod.AES);
        p.setAesKeyStrength(AesKeyStrength.KEY_STRENGTH_256);
        p.setSymbolicLinkAction(ZipParameters.SymbolicLinkAction.INCLUDE_LINK_ONLY);
        try (ZipFile z = new ZipFile(to, password.toCharArray())) {
            for (File f : files) {
                if (Fs.cancelled) throw new IOException("Cancelled");
                if (f.isDirectory()) z.addFolder(f, p);
                else z.addFile(f, p);
            }
        } catch (IOException e) {
            to.delete();
            throw e;
        }
    }
}
