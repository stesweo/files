package app.qinfiles;

import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

/** Turns office files, tables and Markdown into simple HTML pages. No Android, so it can be tested. */
final class DocText {
    private DocText() {}

    private static final int MAX_ROWS = 1000;

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static void parse(ZipFile z, String name, DefaultHandler h) throws IOException {
        ZipEntry e = z.getEntry(name);
        if (e == null) throw new IOException("This file is missing a part");
        try (InputStream in = z.getInputStream(e)) {
            SAXParserFactory f = SAXParserFactory.newInstance();
            f.setNamespaceAware(false);
            f.newSAXParser().parse(in, h);
        } catch (SAXException | ParserConfigurationException x) {
            throw new IOException("This file is damaged");
        }
    }

    private static List<String> numbered(ZipFile z, String prefix) {
        List<String> out = new ArrayList<>();
        Enumeration<? extends ZipEntry> all = z.entries();
        while (all.hasMoreElements()) {
            String n = all.nextElement().getName();
            if (n.startsWith(prefix) && n.endsWith(".xml") && n.indexOf('/', prefix.length()) < 0) out.add(n);
        }
        out.sort((a, b) -> number(a) - number(b));
        return out;
    }

    private static int number(String s) {
        String d = s.substring(s.lastIndexOf('/') + 1).replaceAll("\\D", "");
        return d.isEmpty() || d.length() > 8 ? 0 : Integer.parseInt(d);
    }

    /** One page for each sheet. */
    static List<String> xlsx(File file) throws IOException {
        try (ZipFile z = new ZipFile(file)) {
            List<String> shared = new ArrayList<>();
            if (z.getEntry("xl/sharedStrings.xml") != null) {
                parse(z, "xl/sharedStrings.xml", new DefaultHandler() {
                    final StringBuilder s = new StringBuilder();
                    boolean in;

                    @Override public void startElement(String u, String l, String q, Attributes a) {
                        if (q.equals("si")) s.setLength(0);
                        if (q.equals("t")) in = true;
                    }

                    @Override public void characters(char[] c, int from, int n) {
                        if (in) s.append(c, from, n);
                    }

                    @Override public void endElement(String u, String l, String q) {
                        if (q.equals("t")) in = false;
                        if (q.equals("si")) shared.add(s.toString());
                    }
                });
            }
            List<String> out = new ArrayList<>();
            for (String sheet : numbered(z, "xl/worksheets/")) {
                StringBuilder html = new StringBuilder("<table>");
                parse(z, sheet, new DefaultHandler() {
                    final StringBuilder v = new StringBuilder();
                    String type;
                    boolean in;
                    int column, rows;

                    @Override public void startElement(String u, String l, String q, Attributes a) {
                        if (q.equals("row")) {
                            rows++;
                            column = 0;
                            if (rows <= MAX_ROWS) html.append("<tr>");
                        }
                        if (q.equals("c")) {
                            type = a.getValue("t");
                            v.setLength(0);
                            int at = columnOf(a.getValue("r"));
                            for (; column < at && column < 200; column++) if (rows <= MAX_ROWS) html.append("<td></td>");
                        }
                        if (q.equals("v") || q.equals("t")) in = true;
                    }

                    @Override public void characters(char[] c, int from, int n) {
                        if (in) v.append(c, from, n);
                    }

                    @Override public void endElement(String u, String l, String q) {
                        if (q.equals("v") || q.equals("t")) in = false;
                        if (q.equals("c")) {
                            String s = v.toString();
                            if ("s".equals(type)) {
                                try {
                                    s = shared.get(Integer.parseInt(s.trim()));
                                } catch (RuntimeException ignored) {
                                    s = "";
                                }
                            }
                            column++;
                            if (rows <= MAX_ROWS) html.append("<td>").append(escape(s)).append("</td>");
                        }
                        if (q.equals("row") && rows <= MAX_ROWS) html.append("</tr>");
                    }
                });
                out.add(html.append("</table>").toString());
            }
            return out;
        }
    }

    /** The column number in a cell name such as BC12, counting from 0. */
    static int columnOf(String cell) {
        if (cell == null) return 0;
        int n = 0;
        for (int i = 0; i < cell.length() && Character.isLetter(cell.charAt(i)); i++) {
            n = n * 26 + (Character.toUpperCase(cell.charAt(i)) - 'A' + 1);
        }
        return Math.max(0, n - 1);
    }

    /** Collects text, with paragraphs and table cells kept apart. */
    private static final class Body extends DefaultHandler {
        final StringBuilder html = new StringBuilder();
        private final boolean slides;
        private boolean in;
        private int depth;

        Body(boolean slides) {
            this.slides = slides;
        }

        @Override public void startElement(String u, String l, String q, Attributes a) {
            if (slides) {
                if (q.equals("a:p")) html.append("<p>");
                if (q.equals("a:t")) in = true;
                return;
            }
            if (q.equals("text:p") || q.equals("text:h")) {
                depth++;
                html.append(q.endsWith("h") ? "<h3>" : "<p>");
            }
            if (q.equals("table:table")) html.append("<table>");
            if (q.equals("table:table-row")) html.append("<tr>");
            if (q.equals("table:table-cell")) html.append("<td>");
            if (q.equals("text:tab") || q.equals("text:s")) html.append(' ');
            if (q.equals("text:line-break")) html.append("<br>");
            if (q.equals("draw:page")) html.append("<hr>");
        }

        @Override public void characters(char[] c, int from, int n) {
            if (in || depth > 0) html.append(escape(new String(c, from, n)));
        }

        @Override public void endElement(String u, String l, String q) {
            if (slides) {
                if (q.equals("a:t")) in = false;
                if (q.equals("a:p")) html.append("</p>");
                return;
            }
            if (q.equals("text:p") || q.equals("text:h")) {
                depth--;
                html.append(q.endsWith("h") ? "</h3>" : "</p>");
            }
            if (q.equals("table:table")) html.append("</table>");
            if (q.equals("table:table-row")) html.append("</tr>");
            if (q.equals("table:table-cell")) html.append("</td>");
        }
    }

    /** One page for each slide. */
    static List<String> pptx(File file) throws IOException {
        try (ZipFile z = new ZipFile(file)) {
            List<String> out = new ArrayList<>();
            for (String slide : numbered(z, "ppt/slides/")) {
                Body b = new Body(true);
                parse(z, slide, b);
                out.add(b.html.toString());
            }
            return out;
        }
    }

    /** OpenDocument text, sheets and slides. */
    static List<String> odf(File file) throws IOException {
        try (ZipFile z = new ZipFile(file)) {
            Body b = new Body(false);
            parse(z, "content.xml", b);
            List<String> out = new ArrayList<>();
            out.add(b.html.toString());
            return out;
        }
    }

    /** The chapters of an e-book in reading order, as paths inside the archive. */
    static List<String> epub(File file) throws IOException {
        try (ZipFile z = new ZipFile(file)) {
            String[] opf = new String[1];
            parse(z, "META-INF/container.xml", new DefaultHandler() {
                @Override public void startElement(String u, String l, String q, Attributes a) {
                    if (q.endsWith("rootfile") && opf[0] == null) opf[0] = a.getValue("full-path");
                }
            });
            if (opf[0] == null) throw new IOException("This book is damaged");
            Map<String, String> items = new HashMap<>();
            List<String> order = new ArrayList<>();
            parse(z, opf[0], new DefaultHandler() {
                @Override public void startElement(String u, String l, String q, Attributes a) {
                    if (q.equals("item") || q.endsWith(":item")) items.put(a.getValue("id"), a.getValue("href"));
                    if (q.equals("itemref") || q.endsWith(":itemref")) order.add(a.getValue("idref"));
                }
            });
            String base = opf[0].contains("/") ? opf[0].substring(0, opf[0].lastIndexOf('/') + 1) : "";
            List<String> out = new ArrayList<>();
            for (String id : order) {
                String href = items.get(id);
                if (href != null) out.add(base + href);
            }
            return out;
        }
    }

    private static String read(File f, int max) throws IOException {
        StringBuilder s = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f),
                StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            for (int n; s.length() < max && (n = r.read(buf)) > 0; ) s.append(buf, 0, n);
        }
        return s.toString();
    }

    static String csv(File f, char separator) throws IOException {
        String s = read(f, 400_000);
        StringBuilder out = new StringBuilder("<table><tr><td>"), cell = new StringBuilder();
        boolean quoted = false;
        int rows = 0;
        for (int i = 0; i < s.length() && rows < MAX_ROWS; i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c != '"') cell.append(c);
                else if (i + 1 < s.length() && s.charAt(i + 1) == '"') cell.append(s.charAt(++i));
                else quoted = false;
            } else if (c == '"') {
                quoted = true;
            } else if (c == separator) {
                out.append(escape(cell.toString())).append("</td><td>");
                cell.setLength(0);
            } else if (c == '\n') {
                out.append(escape(cell.toString())).append("</td></tr><tr><td>");
                cell.setLength(0);
                rows++;
            } else if (c != '\r') {
                cell.append(c);
            }
        }
        return out.append(escape(cell.toString())).append("</td></tr></table>").toString();
    }

    /** Headings, lists, code, bold, italics and links: the everyday part of Markdown. */
    static String markdown(File f) throws IOException {
        StringBuilder out = new StringBuilder();
        boolean code = false, list = false;
        for (String line : read(f, 400_000).split("\r?\n", -1)) {
            if (line.trim().startsWith("```")) {
                out.append(code ? "</pre>" : "<pre>");
                code = !code;
                continue;
            }
            if (code) {
                out.append(escape(line)).append('\n');
                continue;
            }
            String t = line.trim();
            boolean item = t.matches("([-*+]|\\d+\\.)\\s+.*");
            if (item != list) out.append(item ? "<ul>" : "</ul>");
            list = item;
            if (t.isEmpty()) continue;
            int level = 0;
            while (level < t.length() && level < 6 && t.charAt(level) == '#') level++;
            if (item) {
                out.append("<li>").append(inline(t.replaceFirst("([-*+]|\\d+\\.)\\s+", ""))).append("</li>");
            } else if (level > 0 && level < t.length() && t.charAt(level) == ' ') {
                out.append("<h").append(level).append('>').append(inline(t.substring(level + 1)))
                        .append("</h").append(level).append('>');
            } else if (t.matches("(-{3,}|\\*{3,})")) {
                out.append("<hr>");
            } else if (t.startsWith(">")) {
                out.append("<blockquote>").append(inline(t.substring(1).trim())).append("</blockquote>");
            } else {
                out.append("<p>").append(inline(t)).append("</p>");
            }
        }
        if (list) out.append("</ul>");
        if (code) out.append("</pre>");
        return out.toString();
    }

    private static String inline(String s) {
        return escape(s).replaceAll("`([^`]+)`", "<code>$1</code>")
                .replaceAll("\\*\\*([^*]+)\\*\\*", "<b>$1</b>")
                .replaceAll("\\*([^*]+)\\*", "<i>$1</i>")
                .replaceAll("\\[([^\\]]+)\\]\\(([^)]+)\\)", "<u>$1</u>");
    }

    static String hex(File f) throws IOException {
        byte[] b = new byte[8192];
        int n = 0;
        try (InputStream in = new FileInputStream(f)) {
            for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
        }
        StringBuilder s = new StringBuilder("<pre>");
        for (int i = 0; i < n; i += 8) {
            StringBuilder text = new StringBuilder();
            s.append(String.format("%06x ", i));
            for (int j = i; j < i + 8; j++) {
                if (j < n) {
                    s.append(String.format("%02x ", b[j] & 255));
                    text.append(b[j] >= 32 && b[j] < 127 ? (char) b[j] : '.');
                } else {
                    s.append("   ");
                }
            }
            s.append(escape(text.toString())).append('\n');
        }
        return s.append("</pre>").toString();
    }
}
