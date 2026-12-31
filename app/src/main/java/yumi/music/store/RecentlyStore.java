package yumi.music.store;
import yumi.music.model.Song;
import yumi.music.model.SongKey;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 最近播放（SharedPreferences + JSON，上限 50 条） */
public class RecentlyStore {

    private static final String PREFS = "yumi_recent";
    private static final String KEY = "list";
    private static final int MAX = 50;

    private final SharedPreferences sp;

    public RecentlyStore(Context ctx) {
        sp = LibraryScope.open(ctx, PREFS);
    }

    /** 记录一次播放（移到最前，去重） */
    public void record(Song s) {
        List<Song> all = getAll();
        List<Song> out = new ArrayList<Song>();
        s.playedAt = System.currentTimeMillis();
        out.add(s);
        for (Song x : all) {
            if (out.size() >= MAX) break;
            boolean dup = false;
            for (Song y : out) {
                if (SongKey.same(y, x)) { dup = true; break; }
            }
            if (!dup) out.add(x);
        }
        save(out);
    }

    public void clear() {
        sp.edit().putString(KEY, "").apply();
    }

    public List<Song> getAll() {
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
                s.localPath = o.optString("path");
                s.forceUnlock = o.optBoolean("force", false);
                s.playedAt = o.optLong("at", 0);
                list.add(s);
            }
        } catch (Exception e) {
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
                o.put("path", s.localPath);
                o.put("force", s.forceUnlock);
                o.put("at", s.playedAt);
                arr.put(o);
            }
        } catch (Exception e) {
        }
        sp.edit().putString(KEY, arr.toString()).apply();
    }
}
