package yumi.music.store;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import yumi.music.model.Song;

/**
 * 回收站：软删除的歌单（含完整曲目）与从歌单移除的歌曲。
 * 数据按账号隔离存储，导出 JSON 后随云快照同步；purged 记录用于把“彻底删除/已找回”
 * 传播到其它设备，避免旧设备上的回收站记录又把东西带回来。
 */
public class TrashStore {
    private final SharedPreferences sp;

    public TrashStore(Context c) {
        this(c, LibraryScope.active(c));
    }

    public TrashStore(Context c, String owner) {
        sp = LibraryScope.open(c, "yumi_trash", owner);
    }

    public synchronized String exportJson() {
        String raw = sp.getString("data", "");
        return raw == null || raw.trim().length() == 0 ? emptyRoot().toString() : raw;
    }

    public synchronized void importJson(String raw) {
        if (raw == null || raw.trim().length() == 0) return;
        try {
            JSONObject o = new JSONObject(raw);
            normalize(o);
            sp.edit().putString("data", o.toString()).apply();
        } catch (Throwable ignored) { }
    }

    public synchronized List<JSONObject> playlists() {
        List<JSONObject> out = new ArrayList<JSONObject>();
        JSONObject root = parse(exportJson());
        JSONArray arr = root.optJSONArray("playlists");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) out.add(o);
        }
        sortByDeletedAt(out);
        return out;
    }

    public synchronized List<JSONObject> songs() {
        List<JSONObject> out = new ArrayList<JSONObject>();
        JSONObject root = parse(exportJson());
        JSONArray arr = root.optJSONArray("songs");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) out.add(o);
        }
        sortByDeletedAt(out);
        return out;
    }

    public synchronized int playlistCount() { return playlists().size(); }
    public synchronized int songCount() { return songs().size(); }

    public synchronized void addPlaylist(String name, String cover, List<Song> songs, long at) {
        try {
            JSONObject root = parse(exportJson());
            JSONArray arr = root.optJSONArray("playlists");
            if (arr == null) { arr = new JSONArray(); root.put("playlists", arr); }
            String id = "pl:" + name + ":" + at;
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name == null ? "" : name);
            o.put("cover", cover == null ? "" : cover);
            o.put("deletedAt", at);
            JSONArray list = new JSONArray();
            if (songs != null) for (Song s : songs) if (s != null) list.put(songToJson(s));
            o.put("songs", list);
            arr.put(o);
            sp.edit().putString("data", normalize(root).toString()).apply();
        } catch (Throwable ignored) { }
    }

    public synchronized void addSong(String playlist, Song song, long at) {
        if (song == null) return;
        try {
            JSONObject root = parse(exportJson());
            JSONArray arr = root.optJSONArray("songs");
            if (arr == null) { arr = new JSONArray(); root.put("songs", arr); }
            JSONObject o = new JSONObject();
            o.put("id", "sg:" + (playlist == null ? "" : playlist) + ":" + key(song) + ":" + at);
            o.put("playlist", playlist == null ? "" : playlist);
            o.put("deletedAt", at);
            o.put("song", songToJson(song));
            arr.put(o);
            sp.edit().putString("data", normalize(root).toString()).apply();
        } catch (Throwable ignored) { }
    }

    /** 只读取一条已删除歌曲记录，不把它移出回收站。 */
    public synchronized JSONObject songRecord(String id) {
        if (id == null) return null;
        JSONObject root = parse(exportJson());
        JSONArray arr = root.optJSONArray("songs");
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) return o;
        }
        return null;
    }

    /** 从回收站取出一条歌单记录并从回收站移除（找回用）。 */
    public synchronized JSONObject takePlaylist(String id) {
        return take(id, "playlists");
    }

    public synchronized JSONObject takeSong(String id) {
        return take(id, "songs");
    }

    private JSONObject take(String id, String type) {
        if (id == null) return null;
        try {
            JSONObject root = parse(exportJson());
            JSONArray arr = root.optJSONArray(type);
            JSONObject found = null;
            JSONArray rest = new JSONArray();
            if (arr != null) for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (found == null && id.equals(o.optString("id"))) found = o;
                else rest.put(o);
            }
            if (found == null) return null;
            root.put(type, rest);
            markPurged(root, id, System.currentTimeMillis());
            sp.edit().putString("data", normalize(root).toString()).apply();
            return found;
        } catch (Throwable t) {
            return null;
        }
    }

    public synchronized void purge(String id) {
        if (id == null) return;
        try {
            JSONObject root = parse(exportJson());
            removeFrom(root, "playlists", id);
            removeFrom(root, "songs", id);
            markPurged(root, id, System.currentTimeMillis());
            sp.edit().putString("data", normalize(root).toString()).apply();
        } catch (Throwable ignored) { }
    }

    public synchronized void purgeAll() {
        try {
            JSONObject root = parse(exportJson());
            long now = System.currentTimeMillis();
            JSONArray pl = root.optJSONArray("playlists");
            JSONArray sg = root.optJSONArray("songs");
            if (pl != null) for (int i = 0; i < pl.length(); i++) {
                JSONObject o = pl.optJSONObject(i);
                if (o != null) markPurged(root, o.optString("id"), now);
            }
            if (sg != null) for (int i = 0; i < sg.length(); i++) {
                JSONObject o = sg.optJSONObject(i);
                if (o != null) markPurged(root, o.optString("id"), now);
            }
            root.put("playlists", new JSONArray());
            root.put("songs", new JSONArray());
            sp.edit().putString("data", normalize(root).toString()).apply();
        } catch (Throwable ignored) { }
    }

    private static void removeFrom(JSONObject root, String type, String id) {
        JSONArray arr = root.optJSONArray(type);
        if (arr == null) return;
        JSONArray rest = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !id.equals(o.optString("id"))) rest.put(o);
        }
        try { root.put(type, rest); } catch (Throwable ignored) { }
    }

    private static void markPurged(JSONObject root, String id, long at) {
        if (id == null || id.length() == 0) return;
        try {
            JSONObject purged = root.optJSONObject("purged");
            if (purged == null) { purged = new JSONObject(); root.put("purged", purged); }
            long old = purged.optLong(id, 0);
            if (at > old) purged.put(id, at);
        } catch (Throwable ignored) { }
    }

    public static JSONObject songToJson(Song s) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", s.id);
            o.put("source", s.source == null ? "netease" : s.source);
            o.put("sid", s.sid == null ? "" : s.sid);
            o.put("name", s.name == null ? "" : s.name);
            o.put("artist", s.artist == null ? "" : s.artist);
            o.put("album", s.album == null ? "" : s.album);
            o.put("picUrl", s.picUrl == null ? "" : s.picUrl);
            o.put("dt", s.durationMs);
            o.put("vip", s.vip);
            o.put("local", s.localPath == null ? "" : s.localPath);
            o.put("force", s.forceUnlock);
            o.put("at", s.addedAt);
        } catch (Throwable ignored) { }
        return o;
    }

    public static Song songFromJson(JSONObject o) {
        Song s = new Song();
        if (o == null) return s;
        s.id = o.optLong("id");
        s.source = o.optString("source", "netease");
        s.sid = o.optString("sid", "");
        s.name = o.optString("name");
        s.artist = o.optString("artist");
        s.album = o.optString("album");
        s.picUrl = o.optString("picUrl");
        s.durationMs = o.optLong("dt");
        s.vip = o.optBoolean("vip", false);
        s.localPath = o.optString("local");
        s.forceUnlock = o.optBoolean("force", false);
        s.addedAt = o.optLong("at", 0);
        return s;
    }

    private static String key(Song s) {
        if (s.id != 0) return "i" + s.id;
        return "n" + (s.name == null ? "" : s.name) + "|" + (s.artist == null ? "" : s.artist);
    }

    private static void sortByDeletedAt(List<JSONObject> list) {
        Collections.sort(list, new Comparator<JSONObject>() {
            public int compare(JSONObject a, JSONObject b) {
                long x = a == null ? 0 : a.optLong("deletedAt", 0);
                long y = b == null ? 0 : b.optLong("deletedAt", 0);
                return x == y ? 0 : (x > y ? -1 : 1);
            }
        });
    }

    private static JSONObject emptyRoot() {
        JSONObject o = new JSONObject();
        try {
            o.put("playlists", new JSONArray());
            o.put("songs", new JSONArray());
            o.put("purged", new JSONObject());
        } catch (Throwable ignored) { }
        return o;
    }

    private static JSONObject parse(String raw) {
        if (raw == null || raw.trim().length() == 0) return emptyRoot();
        try {
            JSONObject o = new JSONObject(raw);
            normalize(o);
            return o;
        } catch (Throwable t) {
            return emptyRoot();
        }
    }

    private static JSONObject normalize(JSONObject root) {
        try {
            if (root.optJSONArray("playlists") == null) root.put("playlists", new JSONArray());
            if (root.optJSONArray("songs") == null) root.put("songs", new JSONArray());
            if (root.optJSONObject("purged") == null) root.put("purged", new JSONObject());
        } catch (Throwable ignored) { }
        return root;
    }

    /** 云同步合并：记录按 id 并集取较新，purged 并集后过滤掉已彻底删除/已找回的记录。 */
    public static String merge(String localRaw, String remoteRaw) {
        try {
            JSONObject local = parse(localRaw);
            JSONObject remote = parse(remoteRaw);
            LinkedHashMap<String, JSONObject> pl = new LinkedHashMap<String, JSONObject>();
            LinkedHashMap<String, JSONObject> sg = new LinkedHashMap<String, JSONObject>();
            collect(local.optJSONArray("playlists"), pl);
            collect(remote.optJSONArray("playlists"), pl);
            collect(local.optJSONArray("songs"), sg);
            collect(remote.optJSONArray("songs"), sg);
            JSONObject purged = new JSONObject();
            mergePurged(purged, local.optJSONObject("purged"));
            mergePurged(purged, remote.optJSONObject("purged"));
            JSONArray plOut = new JSONArray();
            JSONArray sgOut = new JSONArray();
            for (JSONObject o : pl.values()) {
                if (o != null && purged.optLong(o.optString("id"), 0) == 0) plOut.put(o);
            }
            for (JSONObject o : sg.values()) {
                if (o != null && purged.optLong(o.optString("id"), 0) == 0) sgOut.put(o);
            }
            JSONObject out = new JSONObject();
            out.put("playlists", plOut);
            out.put("songs", sgOut);
            out.put("purged", purged);
            return out.toString();
        } catch (Throwable t) {
            return localRaw != null && localRaw.length() > 0 ? localRaw
                    : (remoteRaw == null ? emptyRoot().toString() : remoteRaw);
        }
    }

    private static void collect(JSONArray arr, LinkedHashMap<String, JSONObject> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            if (id.length() == 0) continue;
            JSONObject old = out.get(id);
            if (old == null || o.optLong("deletedAt", 0) > old.optLong("deletedAt", 0)) out.put(id, o);
        }
    }

    private static void mergePurged(JSONObject out, JSONObject src) {
        if (src == null) return;
        Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String k = it.next();
            long at = src.optLong(k, 0);
            if (at > out.optLong(k, 0)) {
                try { out.put(k, at); } catch (Throwable ignored) { }
            }
        }
    }
}