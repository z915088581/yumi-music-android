package yumi.music.store;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * v233：搜索历史（本地持久化，最多 12 条，重复关键词提到最前）。
 * 存在独立的 yumi_search 包里，清数据不会丢（和 yumi_account 一样走 LocalBackup 吗？
 * 这里只存关键词，不涉账号，没必要进备份）。
 */
public class SearchHistory {

    private static final String PREFS = "yumi_search";
    private static final String KEY = "hist";
    private static final int MAX = 12;

    private final SharedPreferences sp;

    public SearchHistory(Context c) {
        sp = LibraryScope.open(c, PREFS);
    }

    public List<String> list() {
        ArrayList<String> out = new ArrayList<String>();
        String raw = null;
        try {
            raw = sp.getString(KEY, "");
        } catch (Throwable t) {
            raw = "";
        }
        if (raw == null || raw.length() == 0) return out;
        String[] arr = raw.split("\n");
        for (String x : arr) {
            if (x != null && x.trim().length() > 0) out.add(x.trim());
        }
        return out;
    }

    public void add(String kw) {
        if (kw == null) return;
        String k = kw.trim();
        if (k.length() == 0) return;
        ArrayList<String> out = new ArrayList<String>();
        out.add(k);
        for (String x : list()) {
            if (!x.equalsIgnoreCase(k)) out.add(x);
        }
        while (out.size() > MAX) out.remove(out.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(out.get(i));
        }
        try {
            sp.edit().putString(KEY, sb.toString()).apply();
        } catch (Throwable t) {
        }
    }

    public void clear() {
        try {
            sp.edit().remove(KEY).apply();
        } catch (Throwable t) {
        }
    }
}
