package app.qinfiles;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** What differs between two folders. No Android, so it can be tested on a computer. */
final class Compare {
    private Compare() {}

    static final class Result {
        /** Paths relative to the two folders; a name ending in / is a whole folder. */
        final List<String> onlyFirst = new ArrayList<>(), onlySecond = new ArrayList<>(),
                different = new ArrayList<>();
        int same;
    }

    static Result folders(File a, File b) throws IOException {
        Result r = new Result();
        walk(a, b, "", r);
        return r;
    }

    private static void walk(File a, File b, String at, Result r) throws IOException {
        if (Fs.cancelled) throw new IOException("Cancelled");
        String[] inA = a.list(), inB = b.list();
        if (inA == null || inB == null) throw new IOException("Cannot read " + (inA == null ? a : b).getName());
        Set<String> names = new TreeSet<>();
        for (String n : inA) names.add(n);
        for (String n : inB) names.add(n);
        for (String n : names) {
            File x = new File(a, n), y = new File(b, n);
            boolean hasX = x.exists(), hasY = y.exists();
            if (!hasY) r.onlyFirst.add(at + n + (x.isDirectory() ? "/" : ""));
            else if (!hasX) r.onlySecond.add(at + n + (y.isDirectory() ? "/" : ""));
            else if (x.isDirectory() != y.isDirectory()) r.different.add(at + n);
            else if (x.isDirectory()) {
                if (!Fs.isLink(x) && !Fs.isLink(y)) walk(x, y, at + n + "/", r);
            } else if (same(x, y)) r.same++;
            else r.different.add(at + n);
        }
    }

    static boolean same(File x, File y) throws IOException {
        if (x.length() != y.length()) return false;
        try (InputStream p = new BufferedInputStream(new FileInputStream(x), 1 << 16);
             InputStream q = new BufferedInputStream(new FileInputStream(y), 1 << 16)) {
            byte[] m = new byte[1 << 16], n = new byte[1 << 16];
            while (true) {
                int got = p.read(m);
                if (got < 0) return true;
                for (int have = 0; have < got; ) {
                    int more = q.read(n, have, got - have);
                    if (more < 0) return false;
                    have += more;
                }
                for (int i = 0; i < got; i++) if (m[i] != n[i]) return false;
            }
        }
    }
}
