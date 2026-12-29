package app.qinfiles;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaScannerConnection;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** The three tabs (Files, Library, Tools) and everything that can be done to a file. */
public class MainActivity extends Screen {
    private static final int FILES = 0, LIBRARY = 1, TOOLS = 2, KIND = 3, BIN = 4, FOUND = 5;

    /** One row of whichever page is open. */
    private static final class Row {
        String title, sub, right;
        int icon;
        File file;
        boolean header, strong;
        Runnable action, menu;
    }

    /** Copying and zipping, apart from the listing so the screen stays live. */
    private static final ExecutorService jobs = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbs = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> cache = new LruCache<>(60);

    private final List<Row> rows = new ArrayList<>();
    private final Set<File> selected = new LinkedHashSet<>();
    private final Set<File> clip = new LinkedHashSet<>();
    private boolean cutting, picking, busy;
    private File comparing;
    private int page = FILES, generation;
    private File dir, root;
    private String kind, query;
    private LinearLayout tabs, search;
    private final ImageView[] tabIcons = new ImageView[3];
    private final TextView[] tabNames = new TextView[3];
    private TextView title, paste, hint;
    private EditText field;
    private View more;
    private ListView list;

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return rows.get(i).action != null; }
        @Override public View getView(int i, View old, ViewGroup parent) { return view(rows.get(i)); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        picking = Intent.ACTION_GET_CONTENT.equals(getIntent().getAction());
        root = Environment.getExternalStorageDirectory();
        dir = root;
        if (b != null) {
            String d = b.getString("dir");
            if (d != null) dir = new File(d);
        }

        LinearLayout all = Ui.column(this);
        all.setBackgroundColor(Theme.surface);
        tabs = Ui.row(this);
        tabs.setPadding(Theme.px(10), Theme.px(8), Theme.px(10), 0);
        String[] names = {"Files", "Library", "Tools"};
        for (int i = 0; i < 3; i++) {
            int which = i;
            LinearLayout tab = Ui.column(this);
            tab.setGravity(Gravity.CENTER);
            tabIcons[i] = new ImageView(this);
            tabIcons[i].setPadding(0, Theme.px(2), 0, Theme.px(2));
            tab.addView(tabIcons[i], Ui.lp(Theme.px(84), Theme.px(34)));
            tabNames[i] = Ui.text(this, names[i], 19, Theme.dim);
            tabNames[i].setGravity(Gravity.CENTER);
            tabNames[i].setPadding(0, Theme.px(2), 0, 0);
            tab.addView(tabNames[i]);
            tab.setOnClickListener(v -> show(which));
            tab.setFocusable(false);
            tabs.addView(tab, Ui.lp(0, Theme.px(68), 1f));
        }
        tabs.setBackground(Theme.card());
        tabs.setPadding(Theme.px(6), Theme.px(6), Theme.px(6), Theme.px(6));
        LinearLayout.LayoutParams bp = Ui.lp(Ui.MATCH, Ui.WRAP);
        bp.setMargins(Theme.px(10), Theme.px(8), Theme.px(10), 0);
        all.addView(tabs, bp);

        title = Ui.text(this, "", 17, Theme.dim);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.START);
        title.setPadding(Theme.px(16), Theme.px(10), Theme.px(16), Theme.px(4));
        all.addView(title);

        search = Ui.row(this);
        search.setBackground(Theme.shape(Theme.FIELD, Theme.line, 1, 6));
        search.setPadding(Theme.px(8), 0, Theme.px(4), 0);
        field = new EditText(this);
        field.setBackground(null);
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN
                | EditorInfo.IME_ACTION_SEARCH);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, Theme.textPx(20));
        field.setTypeface(Theme.regular);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setIncludeFontPadding(false);
        field.setMinHeight(0);
        field.setPadding(Theme.px(8), 0, 0, 0);
        field.setTextColor(Theme.text);
        field.setHintTextColor(Theme.dim);
        field.setHint("Search this folder");
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                ui.removeCallbacks(typed);
                ui.postDelayed(typed, 300);
            }
        });
        search.addView(Ui.button(this, R.drawable.ic_search, "Search", () -> field.requestFocus()),
                Ui.lp(Theme.px(48), Theme.px(48)));
        search.addView(field, Ui.lp(0, Ui.MATCH, 1f));
        more = Ui.button(this, R.drawable.ic_more, "Options", this::options);
        search.addView(more, Ui.lp(Theme.px(48), Theme.px(48)));
        LinearLayout.LayoutParams sp = Ui.lp(Ui.MATCH, Theme.px(58));
        sp.setMargins(Theme.px(10), Theme.px(4), Theme.px(10), Theme.px(4));
        all.addView(search, sp);

        list = Ui.list(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            if (rows.get(i).action != null) rows.get(i).action.run();
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            if (rows.get(i).menu == null) return false;
            rows.get(i).menu.run();
            return true;
        });
        list.setBackground(Theme.card());
        list.setClipToPadding(true);
        list.setPadding(Theme.px(6), Theme.px(6), Theme.px(6), Theme.px(6));
        LinearLayout.LayoutParams listAt = Ui.lp(Ui.MATCH, 0, 1f);
        listAt.setMargins(Theme.px(10), 0, Theme.px(10), 0);
        all.addView(list, listAt);

        paste = Ui.text(this, "", 19, Theme.text);
        paste.setGravity(Gravity.CENTER);
        paste.setPadding(Theme.px(8), Theme.px(12), Theme.px(8), Theme.px(12));
        paste.setBackground(Theme.shape(Theme.cardHi, Theme.text, 1, 6));
        paste.setFocusable(true);
        paste.setDefaultFocusHighlightEnabled(false);
        paste.setForeground(Ui.selector());
        paste.setOnClickListener(v -> paste());
        LinearLayout.LayoutParams pp = Ui.lp(Ui.MATCH, Ui.WRAP);
        pp.setMargins(Theme.px(10), Theme.px(4), Theme.px(10), 0);
        all.addView(paste, pp);

        hint = Ui.hint(this, "");
        all.addView(hint);
        setContentView(all);
        show(FILES);
        list.requestFocus();
    }

    private final Runnable typed = () -> {
        String q = field.getText().toString().trim();
        if (page == FILES && !q.isEmpty()) {
            query = q.toLowerCase(java.util.Locale.ROOT);
            page = FOUND;
            reload();
        } else if (page == FOUND) {
            if (q.isEmpty()) page = FILES;
            else query = q.toLowerCase(java.util.Locale.ROOT);
            reload();
        }
    };

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("dir", dir.getPath());
    }

    private boolean allowed() {
        return Environment.isExternalStorageManager();
    }

    private void askAll() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        thumbs.shutdownNow();
    }

    /** The storage the file is on: the phone or a memory card. */
    private File volume(File f) {
        StorageVolume v = getSystemService(StorageManager.class).getStorageVolume(f);
        File d = v == null ? null : v.getDirectory();
        return d == null ? root : d;
    }

    private List<StorageVolume> volumes() {
        List<StorageVolume> out = new ArrayList<>();
        for (StorageVolume v : getSystemService(StorageManager.class).getStorageVolumes()) {
            if (v.getDirectory() != null) out.add(v);
        }
        return out;
    }

    private void show(int to) {
        page = to;
        selected.clear();
        if (field.length() > 0) field.setText("");
        reload();
        list.setSelection(0);
        list.requestFocus();
    }

    private void go(File to) {
        dir = to;
        show(FILES);
    }

    private void chrome() {
        int current = page == FILES || page == FOUND ? FILES : page == KIND || page == LIBRARY ? LIBRARY : TOOLS;
        String[] icons = {"files", "kinds", "tools"};
        int[] off = {R.drawable.ic_tab_files, R.drawable.ic_tab_kinds, R.drawable.ic_tab_tools};
        int[] lit = {R.drawable.ic_tab_files_on, R.drawable.ic_tab_kinds_on, R.drawable.ic_tab_tools_on};
        for (int i = 0; i < icons.length; i++) {
            boolean on = i == current;
            int color = on ? Theme.text : Theme.dim;
            tabIcons[i].setImageResource(on ? lit[i] : off[i]);
            tabIcons[i].setImageTintList(ColorStateList.valueOf(color));
            ((View) tabIcons[i].getParent()).setBackground(on ? Theme.shape(Theme.cardHi, 0, 0, 6) : null);
            tabNames[i].setTextColor(color);
        }
        String head = page == FILES || page == FOUND ? shortPath(dir) : page == KIND ? kind
                : page == BIN ? "Recycle bin" : "";
        if (picking) head = "Choose a file  " + head;
        if (!selected.isEmpty()) head = selected.size() + " selected";
        title.setText(head);
        title.setVisibility(head.isEmpty() ? View.GONE : View.VISIBLE);
        search.setVisibility(page == FILES || page == FOUND ? View.VISIBLE : View.GONE);
        paste.setVisibility(!clip.isEmpty() && page == FILES ? View.VISIBLE : View.GONE);
        paste.setText((cutting ? "Move " : "Paste ") + clip.size() + " here");
        hint.setVisibility(Prefs.on(this, Prefs.HIDE_HINT) ? View.GONE : View.VISIBLE);
        hint.setText(!selected.isEmpty() ? "OK: tick  hold #: actions  BACK: clear"
                : page == FILES ? "OK: open  *: select  hold #: menu" : "OK: open  BACK: back");
    }

    private String shortPath(File f) {
        for (StorageVolume v : volumes()) {
            String base = v.getDirectory().getPath(), p = f.getPath();
            if (p.equals(base) || p.startsWith(base + "/")) {
                return (v.isPrimary() ? "~" : v.getDescription(this)) + p.substring(base.length()) + "/";
            }
        }
        return f.getPath();
    }

    /** Lists the page on the worker thread and keeps the cursor where it was. */
    private void reload() {
        int mine = ++generation;
        int where = page;
        File in = dir;
        String what = kind, q = query;
        chrome();
        io.execute(() -> {
            List<Row> out = !allowed() ? locked() : where == FILES ? files(in) : where == FOUND ? found(in, q)
                    : where == LIBRARY ? library() : where == KIND ? ofKind(what) : where == BIN ? binned()
                    : tools();
            ui.post(() -> {
                if (mine != generation) return;
                rows.clear();
                rows.addAll(out);
                adapter.notifyDataSetChanged();
                if (getCurrentFocus() == null) list.requestFocus();
            });
        });
    }

    private static Row row(int icon, String title, String sub, Runnable action) {
        Row r = new Row();
        r.icon = icon;
        r.title = title;
        r.sub = sub;
        r.action = action;
        return r;
    }

    private static Row header(String title) {
        Row r = row(0, title, null, null);
        r.header = true;
        return r;
    }

    private List<Row> locked() {
        List<Row> out = new ArrayList<>();
        Row r = row(R.drawable.ic_folder, "Allow file access", "OK, then turn on for Files", this::askAll);
        r.strong = true;
        out.add(r);
        return out;
    }

    private static int icon(File f) {
        if (f.isDirectory()) return R.drawable.ic_folder;
        switch (Fs.kind(f.getName())) {
            case Fs.IMAGE: return R.drawable.ic_image;
            case Fs.VIDEO: return R.drawable.ic_video;
            case Fs.AUDIO: return R.drawable.ic_audio;
            case Fs.TEXT: case Fs.DOC: return R.drawable.ic_text;
            case Fs.APK: return R.drawable.ic_apk;
            case Fs.ZIP: return R.drawable.ic_zip;
            default: return R.drawable.ic_file;
        }
    }

    private Row entry(File f, String where) {
        boolean folder = f.isDirectory();
        String sub;
        if (folder) {
            String[] in = f.list();
            int n = in == null ? 0 : in.length;
            sub = n + (n == 1 ? " item" : " items") + "  " + Fs.date(f.lastModified());
        } else {
            sub = Fs.size(f.length()) + "  " + Fs.date(f.lastModified());
        }
        Row r = row(icon(f), f.getName(), where == null ? sub : where, null);
        r.file = f;
        r.action = () -> {
            if (!selected.isEmpty()) tick(f);
            else if (folder) go(f);
            else open(f);
        };
        r.menu = () -> fileMenu(f);
        return r;
    }

    private List<Row> files(File in) {
        List<Row> out = new ArrayList<>();
        if (!in.isDirectory()) {
            out.add(row(R.drawable.ic_folder, "This folder is gone", "OK to go home", () -> go(root)));
            return out;
        }
        for (File f : Fs.list(in, Prefs.on(this, Prefs.HIDDEN), Prefs.sort(this))) out.add(entry(f, null));
        if (out.isEmpty()) out.add(header("Empty folder"));
        return out;
    }

    private List<Row> found(File in, String q) {
        List<File> hits = new ArrayList<>();
        Fs.search(in, q, Prefs.on(this, Prefs.HIDDEN), hits, 200);
        List<Row> out = new ArrayList<>();
        for (File f : hits) out.add(entry(f, shortPath(f.getParentFile())));
        if (out.isEmpty()) out.add(header("No match"));
        if (hits.size() >= 200) out.add(header("Showing the first 200"));
        return out;
    }

    private static final String[] KINDS = {"Images", "Videos", "Audio", "Documents", "Downloads", "APKs",
            "Archives"};

    private List<Row> library() {
        List<Row> out = new ArrayList<>();
        int[] icons = {R.drawable.ic_image, R.drawable.ic_video, R.drawable.ic_audio, R.drawable.ic_text,
                R.drawable.ic_download, R.drawable.ic_apk, R.drawable.ic_zip};
        for (int i = 0; i < KINDS.length; i++) {
            String k = KINDS[i];
            out.add(row(icons[i], k, null, () -> {
                if (k.equals("Downloads")) {
                    go(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
                } else {
                    kind = k;
                    show(KIND);
                }
            }));
        }
        out.add(header("Favorites"));
        boolean any = false;
        for (String p : Prefs.favorites(this)) {
            File f = new File(p);
            if (!f.exists()) continue;
            out.add(entry(f, shortPath(f.getParentFile())));
            any = true;
        }
        if (!any) out.add(header("Add from a file's menu"));
        return out;
    }

    /** Newest first, from Android's media index. */
    private List<Row> ofKind(String what) {
        String want = what.equals("Images") ? Fs.IMAGE : what.equals("Videos") ? Fs.VIDEO
                : what.equals("Audio") ? Fs.AUDIO : what.equals("APKs") ? Fs.APK
                : what.equals("Archives") ? Fs.ZIP : null;
        List<Row> out = new ArrayList<>();
        try (Cursor c = getContentResolver().query(MediaStore.Files.getContentUri("external"),
                new String[]{MediaStore.MediaColumns.DATA}, null, null,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            while (c != null && out.size() < 500 && c.moveToNext()) {
                String path = c.getString(0);
                if (path == null || path.contains("/.")) continue;
                File f = new File(path);
                String k = Fs.kind(f.getName());
                boolean match = want != null ? want.equals(k) : Fs.DOC.equals(k) || Fs.TEXT.equals(k);
                if (match && f.isFile()) out.add(entry(f, null));
            }
        }
        if (out.isEmpty()) out.add(header("Nothing here"));
        return out;
    }

    private List<Row> tools() {
        List<Row> out = new ArrayList<>();
        out.add(header("Storage"));
        for (StorageVolume v : volumes()) {
            File d = v.getDirectory();
            StatFs s = new StatFs(d.getPath());
            out.add(row(R.drawable.ic_folder, v.isPrimary() ? "Phone storage" : v.getDescription(this),
                    Fs.size(s.getAvailableBytes()) + " free of " + Fs.size(s.getTotalBytes()), () -> go(d)));
        }
        out.add(row(R.drawable.ic_file, "What takes space", "Folder sizes, biggest first", this::usage));
        out.add(row(R.drawable.ic_image, "Space by type", "Pictures, video, music and more", this::byType));
        out.add(row(R.drawable.ic_file, "Duplicate files", "In the current folder and below", this::duplicates));
        out.add(row(R.drawable.ic_folder, "Go to path", null, () -> ask("Go to path", shortPath(dir), this::jump)));
        out.add(row(R.drawable.ic_text, "Terminal", "Android shell, in the current folder", () -> terminal(dir)));
        int n = 0;
        for (StorageVolume v : volumes()) n += Bin.list(v.getDirectory()).size();
        out.add(row(R.drawable.ic_zip, "Recycle bin", n + (n == 1 ? " item" : " items"), () -> show(BIN)));
        out.add(header("Settings"));
        out.add(sortRow());
        out.add(toggle("Show hidden files", Prefs.HIDDEN));
        out.add(toggle("Delete without bin", Prefs.DELETE_NOW));
        out.add(toggle("Hide key hints", Prefs.HIDE_HINT));
        return out;
    }

    private Row toggle(String name, String key) {
        Row r = row(0, name, null, () -> {
            Prefs.toggle(this, key);
            reload();
        });
        r.right = Prefs.on(this, key) ? "[ON]" : "[OFF]";
        return r;
    }

    private static final String[] SORTS = {"Name", "Date", "Size", "Type"};

    private Row sortRow() {
        Row r = row(0, "Sort by", null, this::chooseSort);
        r.right = "[" + SORTS[Prefs.sort(this)] + "]";
        return r;
    }

    private void chooseSort() {
        Map<String, Runnable> m = new LinkedHashMap<>();
        for (int i = 0; i < SORTS.length; i++) {
            int by = i;
            m.put(SORTS[i], () -> {
                Prefs.setSort(this, by);
                reload();
            });
        }
        Ui.menu(this, "Sort by", m);
    }

    private List<Row> binned() {
        List<Row> out = new ArrayList<>();
        for (StorageVolume v : volumes()) {
            for (Bin.Entry e : Bin.list(v.getDirectory())) {
                Row r = row(icon(e.item), e.origin.getName(),
                        "Deleted " + Fs.date(e.when) + " from " + shortPath(e.origin.getParentFile()), null);
                r.action = r.menu = () -> {
                    Map<String, Runnable> m = new LinkedHashMap<>();
                    m.put("Restore", () -> run("Restoring", () -> changed(Bin.restore(e)), "Restored"));
                    m.put("Delete for good", () -> Ui.confirm(this, "Delete for good?", "Delete",
                            () -> run("Deleting", () -> Fs.delete(e.box), "Deleted")));
                    Ui.menu(this, e.origin.getName(), m);
                };
                out.add(r);
            }
        }
        if (out.isEmpty()) {
            out.add(header("The bin is empty"));
        } else {
            Row empty = row(R.drawable.ic_zip, "Empty the bin", null, () -> Ui.confirm(this,
                    "Delete everything in the bin?", "Delete all", () -> run("Deleting", () -> {
                        for (StorageVolume v : volumes()) Bin.empty(v.getDirectory());
                    }, "Bin emptied")));
            empty.strong = true;
            out.add(0, empty);
        }
        return out;
    }

    private View view(Row r) {
        if (r.header) {
            TextView t = Ui.text(this, r.title, 18, Theme.dim);
            t.setPadding(Theme.px(8), Theme.px(8), Theme.px(8), Theme.px(2));
            return t;
        }
        boolean ticked = r.file != null && selected.contains(r.file);
        LinearLayout v = Ui.row(this);
        v.setBackground(Theme.shape(ticked || r.strong ? Theme.cardHi : Theme.surface,
                ticked || r.strong ? Theme.text : Theme.line, 1, 6));
        v.setMinimumHeight(Theme.px(62));
        v.setPadding(Theme.px(10), Theme.px(8), Theme.px(12), Theme.px(8));
        if (r.icon != 0) {
            ImageView i = new ImageView(this);
            i.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture(i, r, ticked);
            LinearLayout.LayoutParams ip = Ui.lp(Theme.px(38), Theme.px(38));
            ip.rightMargin = Theme.px(12);
            v.addView(i, ip);
        }
        LinearLayout col = Ui.column(this);
        TextView name = Ui.text(this, r.title, 19, Theme.text);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(name);
        if (r.sub != null) {
            TextView sub = Ui.text(this, r.sub, 14, Theme.dim);
            Ui.oneLine(sub);
            sub.setPadding(0, Theme.px(6), 0, 0);
            col.addView(sub);
        }
        v.addView(col, Ui.lp(0, Ui.WRAP, 1f));
        if (r.right != null) {
            TextView right = Ui.text(this, r.right, 17, Theme.dim);
            right.setPadding(Theme.px(8), 0, 0, 0);
            v.addView(right);
        }
        return v;
    }

    /** The type icon, replaced by a thumbnail for pictures and videos. */
    private void picture(ImageView v, Row r, boolean ticked) {
        File f = r.file;
        String k = f == null || f.isDirectory() ? "" : Fs.kind(f.getName());
        boolean media = !ticked && (Fs.IMAGE.equals(k) || Fs.VIDEO.equals(k));
        String key = media ? f.getPath() + f.lastModified() : null;
        Bitmap have = key == null ? null : cache.get(key);
        if (have != null) {
            v.setImageBitmap(have);
            return;
        }
        v.setImageResource(ticked ? R.drawable.ic_check : r.icon);
        v.setImageTintList(ColorStateList.valueOf(Theme.text));
        if (!media) return;
        v.setTag(key);
        Size size = new Size(Theme.px(76), Theme.px(76));
        thumbs.execute(() -> {
            try {
                Bitmap b = Fs.IMAGE.equals(k) ? ThumbnailUtils.createImageThumbnail(f, size, null)
                        : ThumbnailUtils.createVideoThumbnail(f, size, null);
                cache.put(key, b);
                ui.post(() -> {
                    if (!key.equals(v.getTag())) return;
                    v.setImageTintList(null);
                    v.setImageBitmap(b);
                });
            } catch (IOException | RuntimeException ignored) {
                // The type icon stays.
            }
        });
    }

    private void open(File f) {
        if (picking) {
            setResult(RESULT_OK, new Intent().setData(Share.uri(f))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            finish();
            return;
        }
        String k = Fs.kind(f.getName()), e = Fs.ext(f.getName());
        if (Fs.TEXT.equals(k) || Fs.IMAGE.equals(k) && !e.equals("svg")) {
            startActivity(view(f, Share.mime(f.getName()))
                    .setClass(this, Fs.TEXT.equals(k) ? TextActivity.class : ImageActivity.class)
                    .putExtra("path", f.getAbsolutePath()));
        } else if (e.equals("pdf")) {
            startActivity(view(f, "application/pdf").setClass(this, PdfActivity.class)
                    .putExtra("path", f.getAbsolutePath()));
        } else if (Fs.AUDIO.equals(k) || Fs.VIDEO.equals(k)) {
            startActivity(view(f, Share.mime(f.getName())).setClass(this, PlayerActivity.class)
                    .putExtra("path", f.getAbsolutePath()));
        } else if (isDocument(e)) {
            read(f, false);
        } else if (e.equals("apks") || e.equals("xapk") || e.equals("apkm")) {
            install(java.util.Collections.singletonList(f));
        } else if (e.equals("ttf") || e.equals("otf")) {
            fontSample(f);
        } else if (Fs.ZIP.equals(k)) {
            Map<String, Runnable> m = new LinkedHashMap<>();
            if (e.equals("cbz") || e.equals("cbr")) m.put("Read as comic", () -> comic(f));
            m.put("Extract here", () -> extract(f));
            m.put("Open with", () -> openWith(f, Share.mime(f.getName())));
            Ui.menu(this, f.getName(), m);
        } else {
            try {
                startActivity(view(f, Share.mime(f.getName())));
            } catch (Exception none) {
                openAs(f);
            }
        }
    }

    private static boolean isDocument(String ext) {
        switch (ext) {
            case "docx": case "xlsx": case "pptx": case "odt": case "ods": case "odp": case "epub":
            case "svg": case "db": case "sqlite": case "sqlite3": case "tsv": return true;
            default: return false;
        }
    }

    private void read(File f, boolean hex) {
        startActivity(new Intent(this, DocActivity.class).putExtra("path", f.getAbsolutePath())
                .putExtra("hex", hex));
    }

    private static ArrayList<String> paths(List<File> files) {
        ArrayList<String> out = new ArrayList<>();
        for (File f : files) out.add(f.getAbsolutePath());
        return out;
    }

    private void install(List<File> files) {
        startActivity(new Intent(this, InstallActivity.class).putStringArrayListExtra("paths", paths(files)));
    }

    private void editMedia(List<File> files) {
        startActivity(new Intent(this, MediaEditActivity.class).putStringArrayListExtra("paths", paths(files)));
    }

    private void terminal(File folder) {
        startActivity(new Intent(this, TerminalActivity.class).putExtra("path", folder.getAbsolutePath()));
    }

    private void fontSample(File f) {
        try {
            android.graphics.Typeface face = android.graphics.Typeface.createFromFile(f);
            Dialog d = panel(f.getName());
            LinearLayout box = d.findViewById(android.R.id.custom);
            TextView t = new TextView(this);
            t.setTypeface(face);
            t.setTextColor(Theme.text);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Theme.textPx(28));
            t.setText("The quick brown fox jumps over the lazy dog\n0123456789 !?&@");
            t.setPadding(0, Theme.px(12), 0, Theme.px(8));
            box.addView(t);
            d.show();
        } catch (RuntimeException e) {
            toast("Cannot show this font");
        }
    }

    /** A comic is unpacked into the cache and read as pictures. */
    private void comic(File f) {
        File cache = new File(getCacheDir(), "comic");
        File[] first = new File[1];
        work("Opening", () -> {
            if (cache.exists()) Fs.delete(cache);
            if (!cache.mkdirs()) throw new IOException("No room");
            File out = Archive.extract(f, cache, null);
            List<File> found = new ArrayList<>();
            gather(out, found);
            if (found.isEmpty()) throw new IOException("No pictures inside");
            found.sort((a, b) -> a.getPath().compareToIgnoreCase(b.getPath()));
            first[0] = found.get(0);
            return null;
        }, () -> startActivity(new Intent(this, ImageActivity.class).setData(Uri.fromFile(first[0]))
                .putExtra("path", first[0].getAbsolutePath())));
    }

    private static void gather(File dir, List<File> out) {
        File[] all = dir.listFiles();
        if (all == null) return;
        for (File f : all) {
            if (f.isDirectory()) gather(f, out);
            else if (Fs.IMAGE.equals(Fs.kind(f.getName()))) out.add(f);
        }
    }

    private void compareWith(File folder) {
        comparing = folder;
        startActivityForResult(new Intent(this, SaveActivity.class).setAction(SaveActivity.PICK), 1);
    }

    private void compare(File a, File b) {
        startActivity(new Intent(this, CompareActivity.class).putExtra("first", a.getAbsolutePath())
                .putExtra("second", b.getAbsolutePath()));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1 && result == RESULT_OK && data != null && comparing != null) {
            compare(comparing, new File(data.getStringExtra("path")));
        }
    }

    private Intent view(File f, String mime) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(Share.uri(f), mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    private void openWith(File f, String mime) {
        startActivity(Intent.createChooser(view(f, mime), "Open with"));
    }

    private void openAs(File f) {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Text", () -> startActivity(view(f, "text/plain").setClass(this, TextActivity.class)
                .putExtra("path", f.getAbsolutePath())));
        m.put("Image", () -> openWith(f, "image/*"));
        m.put("Audio", () -> openWith(f, "audio/*"));
        m.put("Video", () -> openWith(f, "video/*"));
        m.put("Any app", () -> openWith(f, "*/*"));
        Ui.menu(this, "Open as", m);
    }

    private void share(List<File> files) {
        ArrayList<Uri> uris = new ArrayList<>();
        ClipData data = null;
        for (File f : files) {
            if (f.isDirectory()) {
                toast("Zip folders before sharing");
                return;
            }
            Uri u = Share.uri(f);
            uris.add(u);
            if (data == null) data = ClipData.newRawUri("", u);
            else data.addItem(new ClipData.Item(u));
        }
        Intent i = uris.size() == 1
                ? new Intent(Intent.ACTION_SEND).setType(Share.mime(files.get(0).getName()))
                        .putExtra(Intent.EXTRA_STREAM, uris.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        i.setClipData(data);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private void tick(File f) {
        if (!selected.remove(f)) selected.add(f);
        chrome();
        adapter.notifyDataSetChanged();
    }

    private void fileMenu(File f) {
        if (picking) return;
        if (!selected.isEmpty()) {
            selectionMenu();
            return;
        }
        Map<String, Runnable> m = new LinkedHashMap<>();
        List<File> one = new ArrayList<>();
        one.add(f);
        if (page != FILES) m.put("Show in folder", () -> go(f.getParentFile()));
        m.put("Select", () -> tick(f));
        m.put("Copy", () -> hold(one, false));
        m.put("Move", () -> hold(one, true));
        m.put("Rename", () -> ask("Rename", f.getName(), name -> rename(f, name)));
        m.put("Delete", () -> delete(one));
        if (!f.isDirectory()) {
            m.put("Share", () -> share(one));
            m.put("Open with", () -> openWith(f, Share.mime(f.getName())));
            m.put("Open as", () -> openAs(f));
        }
        if (Fs.ZIP.equals(Fs.kind(f.getName())) && f.isFile()) m.put("Extract here", () -> extract(f));
        m.put("Zip", () -> zip(one));
        m.put("Zip with password", () -> zipLocked(one));
        String ext = Fs.ext(f.getName()), kind = Fs.kind(f.getName());
        if (f.isDirectory()) {
            m.put("Compare with...", () -> compareWith(f));
            m.put("Terminal here", () -> terminal(f));
        } else {
            if (Fs.IMAGE.equals(kind)) {
                m.put("Edit picture", () -> startActivity(new Intent(this, EditImageActivity.class)
                        .putExtra("path", f.getAbsolutePath())));
                m.put("Read text (OCR)", () -> ocr(f));
                m.put("Make a PDF", () -> makePdf(one));
            }
            if (Fs.AUDIO.equals(kind) || Fs.VIDEO.equals(kind)) m.put("Edit and convert", () -> editMedia(one));
            if (ext.equals("md") || ext.equals("html") || ext.equals("htm") || ext.equals("csv")) {
                m.put("Preview", () -> read(f, false));
            }
            m.put("View as bytes", () -> read(f, true));
        }
        if (f.isFile()) m.put("Checksums", () -> checksums(f));
        boolean fav = Prefs.favorites(this).contains(f.getPath());
        m.put(fav ? "Remove favorite" : "Add favorite", () -> {
            Prefs.setFavorite(this, f.getPath(), !fav);
            reload();
        });
        m.put("Details", () -> details(f));
        if (page == FILES) m.put("Folder options", this::options);
        Ui.menu(this, f.getName(), m);
    }

    private void selectionMenu() {
        List<File> all = new ArrayList<>(selected);
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("Copy", () -> hold(all, false));
        m.put("Move", () -> hold(all, true));
        m.put("Delete", () -> delete(all));
        m.put("Share", () -> share(all));
        m.put("Zip", () -> zip(all));
        m.put("Zip with password", () -> zipLocked(all));
        if (all.size() == 2 && all.get(0).isDirectory() && all.get(1).isDirectory()) {
            m.put("Compare folders", () -> compare(all.get(0), all.get(1)));
        }
        if (every(all, f -> Fs.ext(f.getName()).equals("pdf")) && all.size() > 1) {
            m.put("Merge into one PDF", () -> merge(all));
        }
        if (every(all, f -> Fs.IMAGE.equals(Fs.kind(f.getName())))) m.put("Make a PDF", () -> makePdf(all));
        if (all.size() > 1 && (every(all, f -> Fs.AUDIO.equals(Fs.kind(f.getName())))
                || every(all, f -> Fs.VIDEO.equals(Fs.kind(f.getName()))))) {
            m.put("Join into one", () -> editMedia(all));
        }
        if (all.size() > 1 && every(all, f -> Fs.ext(f.getName()).equals("apk"))) {
            m.put("Install as one split app", () -> install(all));
        }
        m.put("Select all", () -> {
            for (Row r : rows) if (r.file != null) selected.add(r.file);
            chrome();
            adapter.notifyDataSetChanged();
        });
        m.put("Clear selection", this::clearSelection);
        Ui.menu(this, all.size() + " selected", m);
    }

    private static boolean every(List<File> files, java.util.function.Predicate<File> test) {
        for (File f : files) if (!f.isFile() || !test.test(f)) return false;
        return true;
    }

    private void merge(List<File> pdfs) {
        File in = pdfs.get(0).getParentFile();
        selected.clear();
        work("Merging", () -> {
            File to = Fs.free(in, "Merged.pdf", false);
            PdfEdit.merge(pdfs, to);
            changed(to);
            return "Made " + to.getName();
        }, this::reload);
    }

    private void makePdf(List<File> pictures) {
        File in = pictures.get(0).getParentFile();
        String name = pictures.size() == 1 ? pictures.get(0).getName().replaceFirst("\\.[^.]+$", "") : "Pictures";
        selected.clear();
        work("Making a PDF", () -> {
            PdfEdit.Builder pdf = new PdfEdit.Builder();
            for (File f : pictures) {
                Bitmap b = Pictures.load(f, 2200);
                java.io.ByteArrayOutputStream jpeg = new java.io.ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 90, jpeg);
                pdf.add(jpeg.toByteArray(), b.getWidth(), b.getHeight());
                b.recycle();
            }
            File to = Fs.free(in, name + ".pdf", false);
            pdf.save(to);
            changed(to);
            return "Made " + to.getName();
        }, this::reload);
    }

    private void ocr(File f) {
        io.execute(() -> {
            try {
                Bitmap b = Pictures.load(f, 2400);
                String name = f.getName().replaceFirst("\\.[^.]+$", "") + ".txt";
                ui.post(() -> Ocr.read(this, b, new File(f.getParentFile(), name)));
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                ui.post(() -> toast("Cannot open this picture"));
            }
        });
    }

    private void clearSelection() {
        selected.clear();
        chrome();
        adapter.notifyDataSetChanged();
    }

    private void options() {
        Map<String, Runnable> m = new LinkedHashMap<>();
        m.put("New folder", () -> ask("New folder", "", name -> make(name, true)));
        m.put("New text file", () -> ask("New text file", ".txt", name -> make(name, false)));
        if (!clip.isEmpty()) {
            m.put((cutting ? "Move " : "Paste ") + clip.size() + " here", this::paste);
            m.put("Forget copied files", () -> {
                clip.clear();
                chrome();
            });
        }
        m.put("Select all", () -> {
            for (Row r : rows) if (r.file != null) selected.add(r.file);
            chrome();
            adapter.notifyDataSetChanged();
        });
        m.put("Sort by", this::chooseSort);
        m.put("Terminal here", () -> terminal(dir));
        m.put(Prefs.on(this, Prefs.HIDDEN) ? "Hide hidden files" : "Show hidden files", () -> {
            Prefs.toggle(this, Prefs.HIDDEN);
            reload();
        });
        m.put("Home", () -> go(root));
        Ui.menu(this, "Folder", m);
    }

    private void make(String name, boolean folder) {
        File f = new File(dir, name);
        if (f.exists()) {
            toast("That name is taken");
            return;
        }
        boolean ok;
        try {
            ok = folder ? f.mkdir() : f.createNewFile();
        } catch (IOException e) {
            ok = false;
        }
        if (!ok) toast("Could not create it");
        else changed(f);
        reload();
    }

    private void rename(File f, String name) {
        File to = new File(f.getParentFile(), name);
        if (name.equals(f.getName())) return;
        // Shared storage ignores case, so a change of case alone finds the file itself.
        if (to.exists() && !name.equalsIgnoreCase(f.getName())) {
            toast("That name is taken");
            return;
        }
        if (!f.renameTo(to)) {
            toast("Could not rename");
            return;
        }
        if (Prefs.favorites(this).contains(f.getPath())) {
            Prefs.setFavorite(this, f.getPath(), false);
            Prefs.setFavorite(this, to.getPath(), true);
        }
        clip.remove(f);
        changed(f);
        changed(to);
        reload();
    }

    private void hold(List<File> files, boolean move) {
        clip.clear();
        clip.addAll(files);
        cutting = move;
        selected.clear();
        if (page != FILES) show(FILES);
        chrome();
        adapter.notifyDataSetChanged();
        toast("Open a folder, then " + (move ? "Move" : "Paste") + " here");
    }

    private void paste() {
        List<File> from = new ArrayList<>(clip);
        File to = dir;
        boolean move = cutting;
        run(move ? "Moving" : "Copying", () -> {
            for (File f : from) {
                if (!f.exists()) throw new IOException(f.getName() + " is gone");
                changed(move ? Fs.move(f, to) : Fs.copy(f, to));
                if (move) changed(f);
            }
        }, move ? "Moved" : "Copied");
        if (move) clip.clear();
        chrome();
    }

    private void delete(List<File> files) {
        boolean forGood = Prefs.on(this, Prefs.DELETE_NOW);
        String what = files.size() == 1 ? files.get(0).getName() : files.size() + " items";
        Ui.confirm(this, (forGood ? "Delete for good: " : "Move to bin: ") + what + "?", "Delete", () -> {
            selected.clear();
            run("Deleting", () -> {
                for (File f : files) {
                    for (StorageVolume v : volumes()) {
                        if (v.getDirectory().equals(f)) throw new IOException("Cannot delete a whole storage");
                    }
                    if (forGood) Fs.delete(f);
                    else Bin.put(f, volume(f));
                    clip.remove(f);
                    changed(f);
                }
            }, forGood ? "Deleted" : "Moved to bin");
        });
    }

    private void zip(List<File> files) {
        File in = files.get(0).getParentFile();
        String name = files.size() == 1 ? files.get(0).getName() : in.getName();
        ask("Zip name", name + ".zip", n -> {
            File to = Fs.free(in, n.endsWith(".zip") ? n : n + ".zip", false);
            selected.clear();
            run("Zipping", () -> {
                Fs.zip(files, to);
                changed(to);
            }, "Made " + to.getName());
        });
    }

    private void extract(File f) {
        io.execute(() -> {
            boolean locked = Archive.locked(f);
            ui.post(() -> {
                if (locked) ask("Password", "", p -> extract(f, p));
                else extract(f, null);
            });
        });
    }

    private void extract(File f, String password) {
        run("Extracting", () -> changed(Archive.extract(f, f.getParentFile(), password)), "Extracted");
    }

    private void zipLocked(List<File> files) {
        File in = files.get(0).getParentFile();
        String name = files.size() == 1 ? files.get(0).getName() : in.getName();
        ask("Password", "", password -> {
            File to = Fs.free(in, name + ".zip", false);
            selected.clear();
            run("Encrypting", () -> {
                Archive.zipWithPassword(files, to, password);
                changed(to);
            }, "Made " + to.getName());
        });
    }

    private void jump(String typed) {
        String p = typed.startsWith("~") ? root.getPath() + typed.substring(1) : typed;
        File f = new File(p);
        if (f.isDirectory()) go(f);
        else if (f.isFile()) go(f.getParentFile());
        else toast("No such folder");
    }

    private void checksums(File f) {
        toast("Working...");
        io.execute(() -> {
            String body;
            try {
                body = Tools.checksums(f);
            } catch (IOException e) {
                body = "Cannot read this file";
            }
            String b = "Path: " + f.getAbsolutePath() + "\n" + body;
            ui.post(() -> info("Checksums", b));
        });
    }

    private void byType() {
        File in = volume(dir);
        toast("Measuring...");
        io.execute(() -> {
            Map<String, long[]> sizes = Tools.byType(in);
            ui.post(() -> {
                Map<String, Runnable> m = new LinkedHashMap<>();
                sizes.forEach((k, v) -> m.put(Fs.size(v[0]) + "  " + k + " (" + v[1] + ")", () -> {}));
                Ui.menu(this, "Space by type", m);
            });
        });
    }

    private void duplicates() {
        File in = dir;
        run("Looking for copies", () -> {
            List<List<File>> found = Tools.duplicates(in);
            ui.post(() -> showDuplicates(found));
        }, "Done");
    }

    private void showDuplicates(List<List<File>> found) {
        if (found.isEmpty()) {
            toast("No duplicates");
            return;
        }
        Map<String, Runnable> m = new LinkedHashMap<>();
        for (List<File> set : found) {
            if (m.size() >= 40) break;
            m.put(set.size() + " x " + Fs.size(set.get(0).length()) + "  " + set.get(0).getName(), () -> {
                Map<String, Runnable> copies = new LinkedHashMap<>();
                for (File f : set) {
                    copies.put(shortPath(f.getParentFile()) + f.getName(), () -> delete(java.util.Collections
                            .singletonList(f)));
                }
                Ui.menu(this, "OK deletes that copy", copies);
            });
        }
        Ui.menu(this, "Duplicates", m);
    }

    private interface Job {
        void run() throws IOException;
    }

    /** Runs file work behind a panel with a Cancel button. */
    private void run(String what, Job job, String done) {
        if (busy) return;
        busy = true;
        Dialog d = panel(what + "...");
        LinearLayout box = d.findViewById(android.R.id.custom);
        box.addView(button("Cancel", () -> Fs.cancelled = true));
        d.setCancelable(false);
        d.show();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        jobs.execute(() -> {
            Fs.cancelled = false;
            String said = done;
            try {
                job.run();
            } catch (IOException | RuntimeException e) {
                said = e.getMessage() == null ? "Failed" : e.getMessage();
            }
            String s = said;
            ui.post(() -> {
                busy = false;
                Fs.cancelled = false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (!isDestroyed()) d.dismiss();
                toast(s);
                reload();
            });
        });
    }

    /** Tells Android's media index, so galleries and players see the change. */
    private void changed(File f) {
        MediaScannerConnection.scanFile(getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
    }

    private Dialog panel(String head) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = Ui.column(this);
        box.setId(android.R.id.custom);
        box.setBackground(Theme.shape(Theme.surface, Theme.text, 1.5f, 7));
        box.setPadding(Theme.px(16), Theme.px(14), Theme.px(16), Theme.px(14));
        box.addView(Ui.text(this, head, 18, Theme.dim));
        d.setContentView(box);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        d.getWindow().setLayout(Theme.px(440), Ui.WRAP);
        return d;
    }

    private TextView button(String name, Runnable action) {
        TextView t = Ui.text(this, name, 20, Theme.text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Theme.px(12), 0, Theme.px(12));
        t.setBackground(Theme.shape(Theme.cardHi, Theme.line, 1, 6));
        t.setFocusable(true);
        t.setDefaultFocusHighlightEnabled(false);
        t.setForeground(Ui.selector());
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private void ask(String head, String start, Consumer<String> then) {
        boolean path = head.equals("Go to path"), secret = head.equals("Password");
        Dialog d = panel(head);
        LinearLayout box = d.findViewById(android.R.id.custom);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setTypeface(Theme.bold);
        name.setTextColor(Theme.text);
        name.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_DONE);
        name.setText(start);
        if (secret) name.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        // The cursor goes before the extension, which is the part usually kept.
        int dot = start.lastIndexOf('.');
        name.setSelection(dot >= 0 ? dot : start.length());
        box.addView(name);
        box.addView(button("OK", () -> {
            String s = name.getText().toString().trim();
            if (!path && !secret && !Fs.validName(s) || s.isEmpty()) {
                toast("Not a valid name");
                return;
            }
            d.dismiss();
            then.accept(s);
        }));
        d.show();
        name.requestFocus();
    }

    private void info(String head, String body) {
        Dialog d = panel(head);
        LinearLayout box = d.findViewById(android.R.id.custom);
        TextView t = Ui.text(this, body, 17, Theme.text);
        t.setPadding(0, Theme.px(10), 0, Theme.px(12));
        t.setLineSpacing(Theme.px(5), 1f);
        box.addView(t);
        box.addView(button("Copy path", () -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("path",
                    body.substring(body.indexOf('/'), body.indexOf('\n', body.indexOf('/')))));
            toast("Path copied");
        }));
        d.show();
    }

    private void details(File f) {
        io.execute(() -> {
            long[] total = new long[3];
            Fs.measure(f, total);
            String body = "Path: " + f.getAbsolutePath() + "\nSize: " + Fs.size(total[0]) + " (" + total[0]
                    + " B)" + (f.isDirectory() ? "\nHolds: " + total[1] + " files, " + total[2] + " folders"
                    : "\nType: " + Share.mime(f.getName())) + "\nChanged: " + Fs.date(f.lastModified());
            ui.post(() -> info(f.getName(), body));
        });
    }

    /** Sizes of everything in the current folder, biggest first. */
    private void usage() {
        File in = dir;
        toast("Measuring...");
        io.execute(() -> {
            List<File> all = Fs.list(in, true, Fs.BY_NAME);
            Map<File, Long> sizes = new java.util.HashMap<>();
            for (File f : all) {
                long[] t = new long[3];
                Fs.measure(f, t);
                sizes.put(f, t[0]);
            }
            all.sort((a, b) -> Long.compare(sizes.get(b), sizes.get(a)));
            ui.post(() -> {
                Map<String, Runnable> m = new LinkedHashMap<>();
                for (File f : all) {
                    if (m.size() >= 40) break;
                    m.put(Fs.size(sizes.get(f)) + "  " + f.getName() + (f.isDirectory() ? "/" : ""), () -> {
                        if (f.isDirectory()) {
                            dir = f;
                            usage();
                        } else {
                            go(in);
                        }
                    });
                }
                if (m.isEmpty()) m.put("Empty folder", () -> {});
                Ui.menu(this, "Space in " + shortPath(in), m);
            });
        });
    }

    private Row current() {
        int i = list.hasFocus() ? list.getSelectedItemPosition() : -1;
        return i >= 0 && i < rows.size() ? rows.get(i) : null;
    }

    @Override
    void openMenu() {
        Row r = current();
        if (!selected.isEmpty()) selectionMenu();
        else if (r != null && r.menu != null && !picking) r.menu.run();
        else if (page == FILES && !picking && allowed()) options();
    }

    /** Left and Right step through the tabs; * ticks the file under the cursor. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_STAR && !field.hasFocus()) {
            Row r = current();
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && r != null
                    && r.file != null && !picking) tick(r.file);
            return true;
        }
        boolean left = k == KeyEvent.KEYCODE_DPAD_LEFT, right = k == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!(left || right)) return super.dispatchKeyEvent(e);
        if (field.hasFocus() && field.length() > 0
                && (left || field.getSelectionEnd() < field.length())) return super.dispatchKeyEvent(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return true;
        if (field.hasFocus() && right) more.requestFocus();
        else if (more.hasFocus() && left) field.requestFocus();
        else {
            int tab = page == FILES || page == FOUND ? FILES : page == KIND || page == LIBRARY ? LIBRARY : TOOLS;
            show((tab + (right ? 1 : 2)) % 3);
        }
        return true;
    }

    @Override
    public void onBackPressed() {
        if (!selected.isEmpty()) {
            clearSelection();
        } else if (page == FOUND || field.length() > 0) {
            show(FILES);
        } else if (page == KIND) {
            show(LIBRARY);
        } else if (page == BIN) {
            show(TOOLS);
        } else if (page != FILES) {
            show(FILES);
        } else if (!dir.equals(volume(dir)) && dir.getParentFile() != null) {
            File from = dir;
            go(dir.getParentFile());
            // Puts the cursor back on the folder just left, once it is listed.
            io.execute(() -> ui.post(() -> {
                for (int i = 0; i < rows.size(); i++) {
                    if (from.equals(rows.get(i).file)) {
                        list.setSelection(i);
                        break;
                    }
                }
            }));
        } else if (!dir.equals(root)) {
            show(TOOLS);
            dir = root;
        } else {
            super.onBackPressed();
        }
    }
}
