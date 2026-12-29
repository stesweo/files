package app.qinfiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/** Checksums, duplicates and space by type. No Android, so it can be tested on a computer. */
final class Tools {
    private Tools() {}

    static String checksums(File f) throws IOException {
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5"), sha1 = MessageDigest.getInstance("SHA-1"),
                    sha256 = MessageDigest.getInstance("SHA-256");
            CRC32 crc = new CRC32();
            try (InputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) {
                    md5.update(buf, 0, n);
                    sha1.update(buf, 0, n);
                    sha256.update(buf, 0, n);
                    crc.update(buf, 0, n);
                }
            }
            return "CRC32: " + String.format("%08x", crc.getValue()) + "\nMD5: " + hex(md5.digest())
                    + "\nSHA-1: " + hex(sha1.digest()) + "\nSHA-256: " + hex(sha256.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 255));
        return s.toString();
    }

    private static void walk(File dir, List<File> out) {
        File[] all = dir.listFiles();
        if (all == null || Fs.cancelled) return;
        for (File f : all) {
            if (f.getName().startsWith(".") || Fs.isLink(f)) continue;
            if (f.isDirectory()) walk(f, out);
            else out.add(f);
        }
    }

    /** Sets of identical files, the most wasted space first. Sizes are compared before contents. */
    static List<List<File>> duplicates(File dir) throws IOException {
        List<File> all = new ArrayList<>();
        walk(dir, all);
        Map<Long, List<File>> bySize = new HashMap<>();
        for (File f : all) {
            if (f.length() > 0) bySize.computeIfAbsent(f.length(), k -> new ArrayList<>()).add(f);
        }
        List<List<File>> out = new ArrayList<>();
        for (List<File> same : bySize.values()) {
            if (same.size() < 2) continue;
            Map<String, List<File>> byHash = new HashMap<>();
            for (File f : same) {
                if (Fs.cancelled) throw new IOException("Cancelled");
                try {
                    byHash.computeIfAbsent(checksums(f), k -> new ArrayList<>()).add(f);
                } catch (IOException unreadable) {
                    // Left out.
                }
            }
            for (List<File> set : byHash.values()) if (set.size() > 1) out.add(set);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.get(0).length() * (b.size() - 1),
                a.get(0).length() * (a.size() - 1)));
        return out;
    }

    /** Name of the type to {bytes, files}. */
    static Map<String, long[]> byType(File dir) {
        List<File> all = new ArrayList<>();
        walk(dir, all);
        String[] kinds = {Fs.IMAGE, Fs.VIDEO, Fs.AUDIO, Fs.DOC, Fs.TEXT, Fs.APK, Fs.ZIP, Fs.OTHER};
        String[] names = {"Pictures", "Videos", "Audio", "Documents", "Text", "Apps", "Archives", "Other"};
        Map<String, long[]> out = new LinkedHashMap<>();
        for (String n : names) out.put(n, new long[2]);
        for (File f : all) {
            String k = Fs.kind(f.getName());
            for (int i = 0; i < kinds.length; i++) {
                if (!kinds[i].equals(k)) continue;
                long[] v = out.get(names[i]);
                v[0] += f.length();
                v[1]++;
            }
        }
        return out;
    }
}
