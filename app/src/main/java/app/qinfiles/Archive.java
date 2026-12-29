package app.qinfiles;

import com.github.junrar.rarfile.FileHeader;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;

/** 7z, RAR, TAR, GZ, XZ, BZ2 and ZIP, with passwords. Always into a new folder, never outside it. */
final class Archive {
    private Archive() {}

    static boolean locked(File f) {
        try {
            String e = Fs.ext(f.getName());
            if (e.equals("zip")) {
                try (ZipFile z = new ZipFile(f)) {
                    return z.isEncrypted();
                }
            }
            if (e.equals("rar") || e.equals("cbr")) {
                try (com.github.junrar.Archive a = new com.github.junrar.Archive(f)) {
                    return a.isPasswordProtected();
                }
            }
            if (e.equals("7z")) {
                try (SevenZFile z = SevenZFile.builder().setFile(f).get()) {
                    SevenZArchiveEntry first;
                    while ((first = z.getNextEntry()) != null) {
                        if (first.isDirectory() || first.getSize() == 0) continue;
                        z.read(new byte[1]);
                        break;
                    }
                }
            }
        } catch (org.apache.commons.compress.PasswordRequiredException e) {
            return true;
        } catch (Exception e) {
            // Extraction reports what is wrong.
        }
        return false;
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

    static File extract(File from, File dir, String password) throws IOException {
        String name = from.getName(), low = name.toLowerCase(Locale.ROOT), ext = Fs.ext(name);
        if (ext.equals("zip") && password == null) return Fs.unzip(from, dir);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name + " files";
        if (base.toLowerCase(Locale.ROOT).endsWith(".tar")) base = base.substring(0, base.length() - 4);
        File to = Fs.free(dir, base, true);
        if (!to.mkdir()) throw new IOException("Cannot create " + to.getName());
        try {
            if (ext.equals("zip") || ext.equals("jar") || ext.equals("cbz")) zip(from, to, password);
            else if (ext.equals("7z")) sevenZ(from, to, password);
            else if (ext.equals("rar") || ext.equals("cbr")) rar(from, to, password);
            else if (ext.equals("tar")) tar(open(from), to);
            else if (low.endsWith(".tar.gz") || ext.equals("tgz")) tar(new GzipCompressorInputStream(open(from)), to);
            else if (low.endsWith(".tar.xz")) tar(new XZCompressorInputStream(open(from)), to);
            else if (low.endsWith(".tar.bz2")) tar(new BZip2CompressorInputStream(open(from)), to);
            else if (ext.equals("gz")) write(new GzipCompressorInputStream(open(from)), new File(to, base));
            else if (ext.equals("xz")) write(new XZCompressorInputStream(open(from)), new File(to, base));
            else if (ext.equals("bz2")) write(new BZip2CompressorInputStream(open(from)), new File(to, base));
            else throw new IOException("Unknown kind of archive");
        } catch (Exception | OutOfMemoryError e) {
            Fs.delete(to);
            String why = String.valueOf(e.getMessage());
            throw new IOException(why.equals("Cancelled") || why.startsWith("Unsafe") ? why
                    : password != null ? "Wrong password or damaged archive" : "Cannot extract this archive");
        }
        return to;
    }

    private static InputStream open(File f) throws IOException {
        return new BufferedInputStream(new FileInputStream(f));
    }

    /** Where an entry goes, refusing names that climb out of the folder. */
    private static File target(File to, String entry) throws IOException {
        if (Fs.cancelled) throw new IOException("Cancelled");
        File f = new File(to, entry);
        if (!Fs.inside(f, to)) throw new IOException("Unsafe path in archive");
        return f;
    }

    private static void write(InputStream in, File f) throws IOException {
        try (InputStream source = in; OutputStream out = new FileOutputStream(f)) {
            copy(source, out);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0; ) {
            if (Fs.cancelled) throw new IOException("Cancelled");
            out.write(buf, 0, n);
        }
    }

    private static void tar(InputStream in, File to) throws IOException {
        try (TarArchiveInputStream tar = new TarArchiveInputStream(in)) {
            for (TarArchiveEntry e; (e = tar.getNextEntry()) != null; ) {
                File f = target(to, e.getName());
                if (e.isDirectory()) {
                    f.mkdirs();
                } else if (e.isFile()) {        // Links are skipped.
                    f.getParentFile().mkdirs();
                    try (OutputStream out = new FileOutputStream(f)) {
                        copy(tar, out);
                    }
                }
            }
        }
    }

    private static void zip(File from, File to, String password) throws IOException {
        try (ZipFile z = new ZipFile(from, password == null ? null : password.toCharArray())) {
            for (net.lingala.zip4j.model.FileHeader h : z.getFileHeaders()) {
                File f = target(to, h.getFileName());
                if (h.isDirectory()) {
                    f.mkdirs();
                    continue;
                }
                f.getParentFile().mkdirs();
                try (InputStream in = z.getInputStream(h); OutputStream out = new FileOutputStream(f)) {
                    copy(in, out);
                }
            }
        }
    }

    private static void sevenZ(File from, File to, String password) throws IOException {
        SevenZFile.Builder b = SevenZFile.builder().setFile(from);
        if (password != null) b.setPassword(password.toCharArray());
        try (SevenZFile z = b.get()) {
            for (SevenZArchiveEntry e; (e = z.getNextEntry()) != null; ) {
                File f = target(to, e.getName());
                if (e.isDirectory()) {
                    f.mkdirs();
                    continue;
                }
                f.getParentFile().mkdirs();
                try (OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = z.read(buf)) > 0; ) {
                        if (Fs.cancelled) throw new IOException("Cancelled");
                        out.write(buf, 0, n);
                    }
                }
            }
        }
    }

    private static void rar(File from, File to, String password) throws Exception {
        try (com.github.junrar.Archive a = new com.github.junrar.Archive(from, password)) {
            for (FileHeader h; (h = a.nextFileHeader()) != null; ) {
                File f = target(to, h.getFileName().replace('\\', '/'));
                if (h.isDirectory()) {
                    f.mkdirs();
                    continue;
                }
                f.getParentFile().mkdirs();
                try (OutputStream out = new FileOutputStream(f)) {
                    a.extractFile(h, out);
                }
            }
        }
    }
}
