package app.qinfiles;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import com.artifex.mupdf.fitz.Buffer;
import com.artifex.mupdf.fitz.Document;
import com.artifex.mupdf.fitz.Image;
import com.artifex.mupdf.fitz.Matrix;
import com.artifex.mupdf.fitz.PDFDocument;
import com.artifex.mupdf.fitz.PDFGraftMap;
import com.artifex.mupdf.fitz.PDFObject;
import com.artifex.mupdf.fitz.PDFPage;
import com.artifex.mupdf.fitz.Rect;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * Changes to PDF files with MuPDF, after Prism's PdfOperations. The original is never written over:
 * every change makes a new file.
 */
final class PdfEdit {
    private PdfEdit() {}

    private static final String PACK = "compress,garbage=compact";

    static PDFDocument open(File f, String password) throws IOException {
        Document d = Document.openDocument(f.getAbsolutePath());
        if (d.needsPassword() && (password == null || !d.authenticatePassword(password))) {
            d.destroy();
            throw new IOException("Wrong password");
        }
        PDFDocument p = d.asPDF();
        if (p == null) throw new IOException("Not a PDF");
        return p;
    }

    static boolean locked(File f) {
        Document d = Document.openDocument(f.getAbsolutePath());
        try {
            return d.needsPassword();
        } finally {
            d.destroy();
        }
    }

    private static void save(PDFDocument doc, File to, String options) throws IOException {
        try {
            doc.save(to.getAbsolutePath(), options);
        } catch (RuntimeException e) {
            to.delete();
            throw new IOException("Could not save the PDF");
        }
    }

    /** Keeps the pages listed, in that order: deleting, extracting and moving are all this. */
    static void pages(File from, String password, int[] keep, File to) throws IOException {
        PDFDocument doc = open(from, password);
        try {
            doc.rearrangePages(keep);
            save(doc, to, PACK);
        } finally {
            doc.destroy();
        }
    }

    static void rotate(File from, String password, int page, File to) throws IOException {
        PDFDocument doc = open(from, password);
        try {
            PDFObject p = doc.findPage(page);
            PDFObject now = p.getInheritable("Rotate");
            int was = now == null || now.isNull() ? 0 : now.asInteger();
            p.put("Rotate", (was + 90) % 360);
            save(doc, to, PACK);
        } finally {
            doc.destroy();
        }
    }

    static void merge(List<File> from, File to) throws IOException {
        PDFDocument out = new PDFDocument();
        try {
            for (File f : from) {
                PDFDocument src = open(f, null);
                PDFGraftMap map = out.newPDFGraftMap();
                try {
                    for (int i = 0; i < src.countPages(); i++) map.graftPage(-1, src, i);
                } finally {
                    map.destroy();
                    src.destroy();
                }
            }
            save(out, to, PACK);
        } finally {
            out.destroy();
        }
    }

    /** One page for each picture, the page taking the picture's shape. */
    static final class Builder {
        private final PDFDocument out = new PDFDocument();

        /** [jpeg] is the encoded picture and w, h its size in pixels. */
        void add(byte[] jpeg, int w, int h) {
            float pw = 595, ph = 595f * h / w;
            PDFObject image = out.addImage(new Image(jpeg));
            PDFObject res = out.newDictionary(), x = out.newDictionary();
            x.put("Im0", image);
            res.put("XObject", x);
            Buffer content = new Buffer();
            content.writeLine("q " + num(pw) + " 0 0 " + num(ph) + " 0 0 cm /Im0 Do Q");
            out.insertPage(-1, out.addPage(new Rect(0, 0, pw, ph), 0, res, content));
        }

        void save(File to) throws IOException {
            try {
                PdfEdit.save(out, to, PACK);
            } finally {
                out.destroy();
            }
        }
    }

    static void protect(File from, String password, String add, File to) throws IOException {
        if (add != null && add.indexOf(',') >= 0) throw new IOException("A password cannot hold a comma");
        PDFDocument doc = open(from, password);
        try {
            save(doc, to, add == null ? PACK + ",encrypt=none"
                    : PACK + ",encrypt=aes-256,user-password=" + add + ",owner-password=" + add);
        } finally {
            doc.destroy();
        }
    }

    static void compress(File from, String password, File to) throws IOException {
        PDFDocument doc = open(from, password);
        try {
            save(doc, to, "compress,compress-images,compress-fonts,garbage=deduplicate");
        } finally {
            doc.destroy();
        }
    }

    /** Where a stamp goes: across and down are 0 (left, top), 0.5 or 1. */
    static void text(File from, String password, int only, String words, float across, float down,
                     float widthShare, int color, File to) throws IOException {
        PDFDocument doc = open(from, password);
        try {
            Bitmap b = words(words, color);
            PDFObject image = doc.addImage(new Image(png(b)));
            for (int i = 0; i < doc.countPages(); i++) {
                if (only < 0 || only == i) stamp(doc, i, image, b, across, down, widthShare);
            }
            save(doc, to, PACK);
        } finally {
            doc.destroy();
        }
    }

    static void pageNumbers(File from, String password, File to) throws IOException {
        PDFDocument doc = open(from, password);
        try {
            int n = doc.countPages();
            for (int i = 0; i < n; i++) {
                String s = (i + 1) + " / " + n;
                Bitmap b = words(s, 0xFF000000);
                stamp(doc, i, doc.addImage(new Image(png(b))), b, 0.5f, 1f, 0.018f * s.length());
            }
            save(doc, to, PACK);
        } finally {
            doc.destroy();
        }
    }

    private static Bitmap words(String s, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(96);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(color);
        Paint.FontMetrics m = p.getFontMetrics();
        int w = Math.max(1, (int) Math.ceil(p.measureText(s))), h = (int) Math.ceil(m.descent - m.ascent);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new Canvas(b).drawText(s, 0, -m.ascent, p);
        return b;
    }

    private static byte[] png(Bitmap b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    private static String num(float v) {
        return String.format(java.util.Locale.US, "%.4f", v);
    }

    /** Draws the image over a page, upright as the page is shown, whatever its rotation. */
    private static void stamp(PDFDocument doc, int index, PDFObject image, Bitmap b, float across,
                              float down, float widthShare) {
        PDFPage page = (PDFPage) doc.loadPage(index);
        Rect box = page.getBounds();
        Matrix m = page.getTransform();
        float pw = box.x1 - box.x0, ph = box.y1 - box.y0;
        float w = pw * Math.min(0.94f, widthShare), h = w * b.getHeight() / b.getWidth();
        float x = box.x0 + pw * 0.03f + (pw * 0.94f - w) * across;
        float y = box.y0 + ph * 0.03f + (ph * 0.94f - h) * down;
        // The page matrix takes PDF space to what is seen; its inverse takes our corners back.
        float det = m.a * m.d - m.b * m.c;
        float ia = m.d / det, ib = -m.b / det, ic = -m.c / det, id = m.a / det;
        float ie = -(m.e * ia + m.f * ic), inf = -(m.e * ib + m.f * id);
        float x0 = x * ia + (y + h) * ic + ie, y0 = x * ib + (y + h) * id + inf;
        float x1 = (x + w) * ia + (y + h) * ic + ie, y1 = (x + w) * ib + (y + h) * id + inf;
        float x2 = x * ia + y * ic + ie, y2 = x * ib + y * id + inf;
        page.destroy();

        PDFObject obj = doc.findPage(index);
        // Resources can be shared between pages, so the stamp takes a name nothing else has.
        PDFObject res = obj.getInheritable("Resources");
        if (res == null || res.isNull()) res = doc.newDictionary();
        PDFObject xs = res.get("XObject");
        if (xs == null || xs.isNull()) {
            xs = doc.newDictionary();
            res.put("XObject", xs);
        }
        String name = "QfStamp";
        for (int i = 0; used(xs.get(name)); i++) name = "QfStamp" + i;
        xs.put(name, image);
        obj.put("Resources", res);

        PDFObject all = doc.newArray();
        all.push(stream(doc, "q"));
        PDFObject old = obj.get("Contents");
        if (old.isArray()) {
            for (int i = 0; i < old.size(); i++) all.push(old.get(i));
        } else if (!old.isNull()) {
            all.push(old);
        }
        all.push(stream(doc, "Q q " + num(x1 - x0) + " " + num(y1 - y0) + " " + num(x2 - x0) + " "
                + num(y2 - y0) + " " + num(x0) + " " + num(y0) + " cm /" + name + " Do Q"));
        obj.put("Contents", all);
    }

    private static PDFObject stream(PDFDocument doc, String s) {
        Buffer b = new Buffer();
        b.writeLine(s);
        return doc.addStream(b);
    }

    private static boolean used(PDFObject o) {
        return o != null && !o.isNull();
    }
}
