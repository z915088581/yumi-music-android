package yumi.music.store;
import yumi.music.model.Song;
import yumi.music.model.SongKey;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** 本地收藏（SharedPreferences + JSON） */
public class FavoritesStore {

    private static final String PREFS = "yumi_favs";
    private static final String KEY = "list";
    private static final String DEL_PREFS = "yumi_fav_deleted";
    private static final String DEL_KEY = "list";
    private static final String SORT_KEY = "sort_mode"; // 0 最新 1 最早 2 手动
    private static final String ORDER_KEY = "manual_order";

    private final SharedPreferences sp;
    private final SharedPreferences delSp;

    public FavoritesStore(Context ctx) {
        String owner = LibraryScope.active(ctx);
        sp = LibraryScope.open(ctx, PREFS, owner);
        delSp = LibraryScope.open(ctx, DEL_PREFS, owner);
    }

    public boolean isFav(long id) {
        for (Song s : getAll()) {
            if (s.id == id) return true;
        }
        return false;
    }

    /** 跨音源判重：不同平台的数字 id 可能相同，不能只按 id 判断是否已收藏。 */
    public boolean isFav(Song song) {
        if (song == null) return false;
        for (Song x : getAll()) {
            if (sameSong(x, song)) return true;
        }
        return false;
    }

    public void add(Song s) {
        if (s == null) return;
        List<Song> all = getAll();
        for (Song x : all) {
            if (sameSong(x, s)) return;
        }
        clearDeleted(s);
        s.addedAt = System.currentTimeMillis();
        all.add(0, s);
        save(all);
    }

    /** 只取消当前这首歌（按跨源身份），不会误删另一平台上同数字 id 的收藏。 */
    public void remove(Song song) {
        if (song == null) return;
        List<Song> all = getAll();
        List<Song> out = new ArrayList<Song>();
        Song removed = null;
        for (Song x : all) {
            if (sameSong(x, song)) {
                if (removed == null) removed = x;
                removed = x;
            } else {
                out.add(x);
            }
        }
        if (removed != null) markDeleted(removed);
        save(out);
    }

    public void remove(long id) {
        List<Song> all = getAll();
        List<Song> out = new ArrayList<Song>();
        Song removed = null;
        for (Song x : all) {
            if (x.id == id) {
                if (removed == null) removed = x;
            } else {
                out.add(x);
            }
        }
        if (removed != null) markDeleted(removed);
        save(out);
    }

    /** 云端已删除的歌曲标记；本地保留，下一次快照继续带着，防止又被另一台设备并回来。 */
    public String deletedJson() {
        String raw = delSp.getString(DEL_KEY, "[]");
        return raw == null || raw.trim().length() == 0 ? "[]" : raw;
    }

    public void setDeletedJson(String raw) {
        delSp.edit().putString(DEL_KEY,
                raw == null || raw.trim().length() == 0 ? "[]" : raw).apply();
    }

    private void markDeleted(Song s) {
        try {
            JSONArray arr = new JSONArray(deletedJson());
            JSONArray out = new JSONArray();
            HashSet<String> seen = new HashSet<String>();
            String key = songKey(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String k = songKey(o);
                if (k.equals(key) || seen.contains(k)) continue;
                seen.add(k);
                out.put(o);
            }
            JSONObject o = songToJson(s);
            o.put("at", System.currentTimeMillis());
            out.put(o);
            delSp.edit().putString(DEL_KEY, out.toString()).apply();
        } catch (Throwable ignored) { }
    }

    private void clearDeleted(Song s) {
        try {
            JSONArray arr = new JSONArray(deletedJson());
            JSONArray out = new JSONArray();
            String key = songKey(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !songKey(o).equals(key)) out.put(o);
            }
            delSp.edit().putString(DEL_KEY, out.toString()).apply();
        } catch (Throwable ignored) { }
    }

    private static boolean sameSong(Song a, Song b) {
        return SongKey.same(a, b);
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private static String songKey(Song s) {
        if (s.id != 0) {
            String src = s.source == null || s.source.length() == 0 ? "netease" : s.source;
            return "i" + src + ":" + s.id;
        }
        return "n" + SongKey.norm(s.name) + "|" + SongKey.norm(s.artist);
    }

    private static String songKey(JSONObject o) {
        long id = o.optLong("id");
        if (id != 0) {
            String src = o.optString("source", "");
            if (src.length() == 0) src = "netease";
            return "i" + src + ":" + id;
        }
        return "n" + SongKey.norm(o.optString("name", ""))
                + "|" + SongKey.norm(o.optString("artist", ""));
    }

    private static JSONObject songToJson(Song s) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", s.id);
        o.put("source", s.source == null ? "netease" : s.source);
        o.put("sid", s.sid == null ? "" : s.sid);
        o.put("name", s.name == null ? "" : s.name);
        o.put("artist", s.artist == null ? "" : s.artist);
        o.put("album", s.album == null ? "" : s.album);
        o.put("picUrl", s.picUrl == null ? "" : s.picUrl);
        o.put("dt", s.durationMs);
        o.put("vip", s.vip);
        return o;
    }

    public int getSortMode() {
        return sp.getInt(SORT_KEY, 0);
    }

    public void removeMany(List<Song> songs) {
        if (songs == null || songs.isEmpty()) return;
        List<Song> all = getAll();
        List<Song> out = new ArrayList<Song>();
        for (Song x : all) {
            boolean hit = false;
            for (Song t : songs) if (sameSong(x, t)) { hit = true; break; }
            if (hit) markDeleted(x);
            else out.add(x);
        }
        save(out);
    }

    public void setSortMode(int mode) {
        if (mode < 0 || mode > 4) mode = 0;
        if (mode == 2) saveManualOrder(getAll());
        sp.edit().putInt(SORT_KEY, mode).apply();
    }

    /** 长按拖动排序：只在手动模式生效。 */
    public void move(int from, int to) {
        // 必须按用户当前看到的顺序移动；直接动原始存储会在“最新/最早”切到手动后错位。
        List<Song> list = getAll();
        if (from < 0 || from >= list.size() || to < 0 || to >= list.size() || from == to) return;
        Song s = list.remove(from);
        list.add(to, s);
        save(list);
        saveManualOrder(list);
        sp.edit().putInt(SORT_KEY, 2).apply();
    }

    private void saveManualOrder(List<Song> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\u0001');
            sb.append(songKey(list.get(i)));
        }
        sp.edit().putString(ORDER_KEY, sb.toString()).apply();
    }

    private List<Song> rawList() {
        List<Song> list = new ArrayList<Song>();
        String raw = sp.getString(KEY, "");
        if (raw.length() == 0) return list;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Song s = new Song();
                s.id = o.optLong("id");
                s.source = o.optString("source", "netease");
                s.sid = o.optString("sid", "");
                s.name = o.optString("name");
                s.artist = o.optString("artist");
                s.album = o.optString("album");
                s.picUrl = o.optString("picUrl");
                s.durationMs = o.optLong("dt");
                s.vip = o.optBoolean("vip", false);
                s.addedAt = o.optLong("at", 0);
                list.add(s);
            }
        } catch (Exception e) {
        }
        return list;
    }

    public List<Song> getAll() {
        List<Song> list = rawList();
        if (list.isEmpty()) return list;
        int mode = getSortMode();
        if (mode == 2) {
            final List<String> order = new ArrayList<String>();
            String rawOrder = sp.getString(ORDER_KEY, "");
            if (rawOrder.length() > 0) {
                String[] arr = rawOrder.split("\u0001");
                for (int i = 0; i < arr.length; i++) order.add(arr[i]);
            }
            if (order.isEmpty()) {
                saveManualOrder(list);
                return SongKey.dedupe(list);
            }
            Collections.sort(list, new Comparator<Song>() {
                public int compare(Song a, Song b) {
                    int ia = order.indexOf(songKey(a));
                    int ib = order.indexOf(songKey(b));
                    if (ia < 0) ia = 9999;
                    if (ib < 0) ib = 9999;
                    return ia - ib;
                }
            });
        } else if (mode == 1) {
            Collections.sort(list, new Comparator<Song>() {
                public int compare(Song a, Song b) {
                    if (a == null || b == null) return 0;
                    if (a.addedAt > b.addedAt) return 1;
                    if (a.addedAt < b.addedAt) return -1;
                    return 0;
                }
            });
        } else if (mode == 3 || mode == 4) {
            final java.text.Collator coll = java.text.Collator.getInstance(java.util.Locale.CHINA);
            Collections.sort(list, new Comparator<Song>() {
                public int compare(Song a, Song b) {
                    if (a == null || b == null) return 0;
                    String ka = mode == 4 ? (safe(a.artist) + "\u0001" + safe(a.name)) : safe(a.name);
                    String kb = mode == 4 ? (safe(b.artist) + "\u0001" + safe(b.name)) : safe(b.name);
                    return coll.compare(ka, kb);
                }
            });
        } else {
            // v392：默认按收藏时间倒序；老数据没有 at 的保持原有顺序。
            Collections.sort(list, new Comparator<Song>() {
                public int compare(Song a, Song b) {
                    if (a == null || b == null) return 0;
                    if (b.addedAt > a.addedAt) return 1;
                    if (b.addedAt < a.addedAt) return -1;
                    return 0;
                }
            });
        }
        return SongKey.dedupe(list);
    }

    private void save(List<Song> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Song s : list) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("source", s.source == null ? "netease" : s.source);
                o.put("sid", s.sid == null ? "" : s.sid);
                o.put("name", s.name);
                o.put("artist", s.artist);
                o.put("album", s.album);
                o.put("picUrl", s.picUrl);
                o.put("dt", s.durationMs);
                o.put("vip", s.vip);
                o.put("at", s.addedAt);
                arr.put(o);
            }
        } catch (Exception e) {
        }
        sp.edit().putString(KEY, arr.toString()).apply();
    }
}
