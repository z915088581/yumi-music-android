package yumi.music.store;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import yumi.music.model.Song;
import yumi.music.model.SongKey;

/**
 * v359：正在播放的歌曲、队列、下标、进度和播放模式落盘。
 * 退出软件/进程被回收后，下一次打开由 MusicService 恢复，不清空当前歌曲与进度。
 * 队列最多保留 300 首，围绕当前曲目截取，避免 SharedPreferences 过大。
 */
public class PlaybackStateStore {

    private static final String PREFS = "yumi_playback_state";
    private static final String KEY = "state";
    private static final int MAX_QUEUE = 300;

    public static class State {
        public final List<Song> songs = new ArrayList<Song>();
        public int index = -1;
        public int position = 0;
        public boolean playing = false;
        public int mode = 0;
        public long updated = 0;
    }

    private final SharedPreferences sp;

    public PlaybackStateStore(Context ctx) {
        sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public void save(List<Song> list, int index, int position, boolean playing, int mode) {
        save(list, index, position, playing, mode, false);
    }

    /** sync=true 在退出/进程回收前同步落盘，避免 apply 还没写完就被杀。 */
    public void save(List<Song> list, int index, int position, boolean playing, int mode,
                     boolean sync) {
        if (list == null || list.size() == 0 || index < 0 || index >= list.size()) return;
        try {
            int total = list.size();
            int start = 0;
            if (total > MAX_QUEUE) {
                start = Math.max(0, index - MAX_QUEUE / 2);
                start = Math.min(start, Math.max(0, total - MAX_QUEUE));
            }
            int end = Math.min(total, start + MAX_QUEUE);
            JSONArray arr = new JSONArray();
            for (int i = start; i < end; i++) {
                Song s = list.get(i);
                if (s == null) continue;
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("source", s.source == null ? "netease" : s.source);
                o.put("sid", s.sid == null ? "" : s.sid);
                o.put("name", s.name == null ? "" : s.name);
                o.put("artist", s.artist == null ? "" : s.artist);
                o.put("album", s.album == null ? "" : s.album);
                o.put("pic", s.picUrl == null ? "" : s.picUrl);
                o.put("dt", s.durationMs);
                o.put("vip", s.vip);
                o.put("path", s.localPath == null ? "" : s.localPath);
                o.put("force", s.forceUnlock);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("queue", arr);
            root.put("index", index - start);
            root.put("position", Math.max(0, position));
            root.put("playing", playing);
            root.put("mode", mode);
            root.put("updated", System.currentTimeMillis());
            android.content.SharedPreferences.Editor e = sp.edit().putString(KEY, root.toString());
            if (sync) e.commit();
            else e.apply();
        } catch (Throwable ignored) {
        }
    }

    public State load() {
        String raw = sp.getString(KEY, "");
        if (raw == null || raw.length() == 0) return null;
        try {
            JSONObject root = new JSONObject(raw);
            JSONArray arr = root.optJSONArray("queue");
            if (arr == null || arr.length() == 0) return null;
            State st = new State();
            for (int i = 0; i < arr.length() && i < MAX_QUEUE; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Song s = new Song();
                s.id = o.optLong("id", 0);
                s.source = o.optString("source", "netease");
                s.sid = o.optString("sid", "");
                s.name = o.optString("name", "");
                s.artist = o.optString("artist", "");
                s.album = o.optString("album", "");
                s.picUrl = o.optString("pic", "");
                s.durationMs = o.optLong("dt", 0);
                s.vip = o.optBoolean("vip", false);
                s.localPath = o.optString("path", "");
                s.forceUnlock = o.optBoolean("force", false);
                st.songs.add(s);
            }
            if (st.songs.size() == 0) return null;
            int idx = root.optInt("index", -1);
            if (idx < 0 || idx >= st.songs.size()) {
                long id = root.optLong("currentId", 0);
                idx = -1;
                if (id > 0) {
                    for (int i = 0; i < st.songs.size(); i++) {
                        if (st.songs.get(i).id == id) { idx = i; break; }
                    }
                }
            }
            if (idx < 0) return null;
            // 旧版本落盘的队列可能残留多个音源的同一首歌，恢复时统一去重并保持当前曲目不变。
            Song current = st.songs.get(idx);
            List<Song> unique = SongKey.dedupe(st.songs);
            if (unique.isEmpty()) return null;
            idx = SongKey.indexAfterDedupe(unique, current, idx);
            st.songs.clear();
            st.songs.addAll(unique);
            st.index = idx;
            st.position = Math.max(0, root.optInt("position", 0));
            st.playing = root.optBoolean("playing", false);
            st.mode = root.optInt("mode", 0);
            st.updated = root.optLong("updated", 0);
            return st;
        } catch (Throwable t) {
            return null;
        }
    }

    public void clear() {
        try { sp.edit().remove(KEY).commit(); } catch (Throwable ignored) { }
    }
}
