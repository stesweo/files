package app.qinfiles;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** A heading over a list of rows: what the folder chooser and folder comparison are made of. */
abstract class Pages extends Screen {
    static final class Row {
        final String title, sub;
        final Runnable action;
        Runnable menu;
        String right;

        Row(String title, String sub, Runnable action) {
            this.title = title;
            this.sub = sub;
            this.action = action;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private TextView title, hint;
    ListView list;

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return rows.get(i).action != null; }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            Row r = rows.get(i);
            if (r.action == null) {
                TextView t = Ui.text(Pages.this, r.title, 18, Theme.dim);
                t.setPadding(Theme.px(8), Theme.px(8), Theme.px(8), Theme.px(2));
                return t;
            }
            LinearLayout v = Ui.row(Pages.this);
            v.setBackground(Theme.shape(Theme.surface, Theme.line, 1, 6));
            v.setMinimumHeight(Theme.px(60));
            v.setPadding(Theme.px(12), Theme.px(8), Theme.px(12), Theme.px(8));
            LinearLayout col = Ui.column(Pages.this);
            TextView name = Ui.text(Pages.this, r.title, 20, Theme.text);
            name.setMaxLines(2);
            col.addView(name);
            if (r.sub != null) {
                TextView sub = Ui.text(Pages.this, r.sub, 14, Theme.dim);
                sub.setPadding(0, Theme.px(6), 0, 0);
                col.addView(sub);
            }
            v.addView(col, Ui.lp(0, Ui.WRAP, 1f));
            if (r.right != null) v.addView(Ui.text(Pages.this, r.right, 17, Theme.dim));
            return v;
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Theme.surface);
        title = Ui.text(this, "", 24, Theme.text);
        title.setPadding(Theme.px(16), Theme.px(14), Theme.px(16), Theme.px(8));
        root.addView(title);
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
        root.addView(list, Ui.lp(Ui.MATCH, 0, 1f));
        hint = Ui.hint(this, "OK: open  hold #: menu");
        root.addView(hint);
        setContentView(root);
        list.requestFocus();
    }

    void page(String heading, List<Row> content) {
        title.setText(heading);
        rows.clear();
        rows.addAll(content);
        adapter.notifyDataSetChanged();
        if (getCurrentFocus() == null) list.requestFocus();
    }

    /** The menu of the whole page, for when no row has one. */
    Runnable pageMenu() {
        return null;
    }

    @Override
    void openMenu() {
        int i = list.getSelectedItemPosition();
        if (i >= 0 && i < rows.size() && rows.get(i).menu != null) rows.get(i).menu.run();
        else if (pageMenu() != null) pageMenu().run();
    }
}
