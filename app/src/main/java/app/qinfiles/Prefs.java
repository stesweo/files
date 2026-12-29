package app.qinfiles;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Set;
import java.util.TreeSet;

final class Prefs {
    private Prefs() {}

    static final String HIDE_HINT = "hideHint", HIDDEN = "showHidden", DELETE_NOW = "deleteNow";

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("files", Context.MODE_PRIVATE);
    }

    static boolean on(Context c, String key) {
        return sp(c).getBoolean(key, false);
    }

    static void toggle(Context c, String key) {
        sp(c).edit().putBoolean(key, !on(c, key)).apply();
    }

    /** Fs.BY_NAME and friends. */
    static int sort(Context c) {
        return sp(c).getInt("sort", 0);
    }

    static void setSort(Context c, int by) {
        sp(c).edit().putInt("sort", by).apply();
    }

    static Set<String> favorites(Context c) {
        return new TreeSet<>(sp(c).getStringSet("favorites", new TreeSet<>()));
    }

    static void setFavorite(Context c, String path, boolean on) {
        Set<String> s = favorites(c);
        if (on) s.add(path); else s.remove(path);
        sp(c).edit().putStringSet("favorites", s).apply();
    }
}
