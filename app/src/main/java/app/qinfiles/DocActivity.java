package app.qinfiles;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.util.Base64;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

/**
 * Reads documents: Word, Excel, PowerPoint, OpenDocument, e-books, Markdown, web pages, tables,
 * databases, and anything else as bytes. Nothing on a page can reach outside it: there is no
 * network permission and links are not followed.
 */
public class DocActivity extends Screen {
    private final List<String> pages = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private WebView web;
    private TextView title;
    private File file, book;
    private int at, zoom = 100;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra("path");
        if (path == null) {
            finish();
            return;
        }
        file = new File(path);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        title = Ui.text(this, file.getName(), 17, Theme.dim);
        Ui.oneLine(title);
        title.setPadding(Theme.px(12), Theme.px(8), Theme.px(12), Theme.px(8));
        root.addView(title);
        web = new WebView(this);
        web.setBackgroundColor(Theme.surface);
        WebSettings s = web.getSettings();
        s.setBlockNetworkLoads(true);
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (url.endsWith("docx/index.html")) sendDocx();
            }
        });
        root.addView(web, Ui.lp(Ui.MATCH, 0, 1f));
        root.addView(Ui.hint(this, "UP/DOWN: scroll  L/R: page  1/3: zoom"));
        setContentView(root);
        web.requestFocus();
        load();
    }

    private void load() {
        String ext = Fs.ext(file.getName());
        if (getIntent().getBooleanExtra("hex", false)) ext = "";
        if (ext.equals("docx")) {
            web.getSettings().setJavaScriptEnabled(true);
            web.getSettings().setAllowFileAccess(true);
            web.addJavascriptInterface(this, "AndroidDocx");
            web.loadUrl("file:///android_asset/docx/index.html");
            return;
        }
        String kind = ext;
        io.execute(() -> {
            String error = null;
            try {
                read(kind);
            } catch (Exception | OutOfMemoryError e) {
                error = e instanceof IOException && e.getMessage() != null ? e.getMessage() : "Cannot read this file";
            }
            String said = error;
            ui.post(() -> {
                if (said != null) title.setText(said);
                else if (pages.isEmpty()) title.setText("Nothing to show");
                else show(0);
            });
        });
    }

    private void read(String ext) throws Exception {
        switch (ext) {
            case "xlsx": pages.addAll(DocText.xlsx(file)); break;
            case "pptx": pages.addAll(DocText.pptx(file)); break;
            case "odt": case "ods": case "odp": pages.addAll(DocText.odf(file)); break;
            case "csv": pages.add(DocText.csv(file, ',')); break;
            case "tsv": pages.add(DocText.csv(file, '\t')); break;
            case "md": pages.add(DocText.markdown(file)); break;
            case "html": case "htm": case "svg":
                pages.add(new String(Files.readAllBytes(file.toPath()), "UTF-8"));
                break;
            case "epub": epub(); break;
            case "db": case "sqlite": case "sqlite3": database(); break;
            default: pages.add(DocText.hex(file));
        }
    }

    /** The book is unpacked into the cache so its pictures and styles load. */
    private void epub() throws IOException {
        List<String> chapters = DocText.epub(file);
        book = new File(getCacheDir(), "book");
        if (book.exists()) Fs.delete(book);
        if (!book.mkdirs()) throw new IOException("No room to open the book");
        File inner = Fs.unzip(file, book);
        for (String c : chapters) {
            File f = new File(inner, c);
            if (Fs.inside(f, inner) && f.isFile()) pages.add(f.toURI().toString());
        }
    }

    private void database() {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY,
                x -> {})) {
            List<String> tables = new ArrayList<>();
            try (Cursor c = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name", null)) {
                while (c.moveToNext()) tables.add(c.getString(0));
            }
            for (String t : tables) {
                StringBuilder s = new StringBuilder("<h3>" + DocText.escape(t) + "</h3><table><tr>");
                try (Cursor c = db.rawQuery("SELECT * FROM \"" + t.replace("\"", "\"\"") + "\" LIMIT 200", null)) {
                    for (String n : c.getColumnNames()) s.append("<th>").append(DocText.escape(n)).append("</th>");
                    while (c.moveToNext()) {
                        s.append("</tr><tr>");
                        for (int i = 0; i < c.getColumnCount(); i++) {
                            String v = c.getType(i) == Cursor.FIELD_TYPE_BLOB ? "(data)" : c.getString(i);
                            s.append("<td>").append(v == null ? "" : DocText.escape(v)).append("</td>");
                        }
                    }
                }
                names.add(t);
                pages.add(s.append("</tr></table>").toString());
            }
        }
    }

    private static final String STYLE = "<meta name='viewport' content='width=device-width'><style>"
            + "body{background:#000;color:#C7C7CC;font-size:15px;margin:10px;word-wrap:break-word}"
            + "table{border-collapse:collapse}td,th{border:1px solid #3A3A3C;padding:4px 6px;vertical-align:top}"
            + "pre{background:#141416;padding:8px;border-radius:8px;overflow:auto;font-size:12px}"
            + "blockquote{border-left:3px solid #3A3A3C;margin-left:0;padding-left:10px}</style>";

    private void show(int to) {
        at = to;
        String p = pages.get(at);
        title.setText((pages.size() > 1 ? (at + 1) + "/" + pages.size() + "  " : "")
                + (at < names.size() ? names.get(at) : file.getName()));
        String ext = Fs.ext(file.getName());
        if (ext.equals("epub")) {
            web.getSettings().setAllowFileAccess(true);
            web.loadUrl(p);
        } else if (ext.equals("html") || ext.equals("htm") || ext.equals("svg")) {
            web.setBackgroundColor(0xFFFFFFFF);
            web.loadDataWithBaseURL(null, p, ext.equals("svg") ? "image/svg+xml" : "text/html", "UTF-8", null);
        } else {
            web.loadDataWithBaseURL(null, STYLE + p, "text/html", "UTF-8", null);
        }
    }

    private void sendDocx() {
        io.execute(() -> {
            try {
                if (file.length() > 12_000_000) throw new IOException("This document is too big to show");
                String data = Base64.encodeToString(Files.readAllBytes(file.toPath()), Base64.NO_WRAP);
                ui.post(() -> web.evaluateJavascript("renderDocx('" + data + "')", null));
            } catch (IOException | OutOfMemoryError e) {
                ui.post(() -> title.setText("Cannot show this document"));
            }
        });
    }

    @JavascriptInterface
    public void onRendered() {
    }

    @JavascriptInterface
    public void onFailed(String why) {
        ui.post(() -> title.setText("Cannot show this document"));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (press) web.scrollBy(0, (k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1) * web.getHeight() / 3);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (!press) return true;
                int to = at + (k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                if (pages.size() > 1) {
                    if (to >= 0 && to < pages.size()) show(to);
                } else {
                    web.scrollBy((k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1) * web.getWidth() / 3, 0);
                }
                return true;
            case KeyEvent.KEYCODE_1:
            case KeyEvent.KEYCODE_3:
                if (press) {
                    zoom = Math.max(60, Math.min(220, zoom + (k == KeyEvent.KEYCODE_3 ? 20 : -20)));
                    web.getSettings().setTextZoom(zoom);
                }
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    @Override
    void openMenu() {
        if (pages.size() < 2) return;
        Map<String, Runnable> m = new LinkedHashMap<>();
        for (int i = 0; i < pages.size() && i < 200; i++) {
            int to = i;
            m.put(i < names.size() ? names.get(i) : "Page " + (i + 1), () -> show(to));
        }
        Ui.menu(this, "Go to", m);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        web.destroy();
        if (book != null) {
            try {
                Fs.delete(book);
            } catch (IOException ignored) {
                // Cleared with the cache.
            }
        }
    }
}
