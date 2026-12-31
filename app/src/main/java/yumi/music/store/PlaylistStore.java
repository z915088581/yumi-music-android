package yumi.music.store;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** 我的歌单（本地创建/收藏的歌单，仅存名称，车机离线可用） */
public class PlaylistStore {
    private SharedPreferences sp;
    public PlaylistStore(Context c) {
        this(c, LibraryScope.active(c));
    }
    public PlaylistStore(Context c, String owner) {
        sp = LibraryScope.open(c, "yumi_playlists", owner);
    }
    public List<String> names() {
        String raw = sp.getString("names", "");
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.length() == 0) return out;
        String[] arr = raw.split("\u0001");
        for (String s : arr) if (s != null && s.length() > 0) out.add(s);
        return out;
    }
    /** 名称串（\u0001 分隔），云同步签名/快照使用。 */
    public String namesString() {
        StringBuilder sb = new StringBuilder();
        for (String s : names()) {
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(s);
        }
        return sb.toString();
    }
    public boolean add(String name) {
        if (name == null) return false;
        name = name.trim();
        if (name.length() == 0) return false;
        List<String> l = names();
        if (l.contains(name)) return false;
        l.add(name);
        save(l);
        // 重新创建同名歌单时撤销删除墓碑，否则下一次云同步会把它再删掉。
        removeDeleted(name);
        putTime("added_at", name, System.currentTimeMillis());
        return true;
    }

    /** v435：删除歌单同时写墓碑。云同步 mergeNames 是并集，没有墓碑会把删掉的歌单并回来。 */
    public void remove(String name) {
        if (name == null) return;
        List<String> l = names();
        l.remove(name);
        save(l);
        sp.edit().remove("cover_" + name).remove("songs_" + name).apply();
        addDeleted(name);
        putTime("deleted_at", name, System.currentTimeMillis());
    }

    /** 歌单创建/恢复时间（毫秒），用于和删除墓碑比较决定哪边更新。 */
    public String addedAtJson() {
        return sp.getString("added_at", "{}");
    }

    public void setAddedAtJson(String raw) {
        if (raw == null) return;
        sp.edit().putString("added_at", raw).apply();
    }

    public String deletedAtJson() {
        return sp.getString("deleted_at", "{}");
    }

    public void setDeletedAtJson(String raw) {
        if (raw == null) return;
        sp.edit().putString("deleted_at", raw).apply();
    }

    private void putTime(String key, String name, long at) {
        if (name == null) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject(sp.getString(key, "{}"));
            o.put(name, at);
            sp.edit().putString(key, o.toString()).apply();
        } catch (Throwable ignored) { }
    }

    private void removeTime(String key, String name) {
        if (name == null) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject(sp.getString(key, "{}"));
            if (o.has(name)) {
                o.remove(name);
                sp.edit().putString(key, o.toString()).apply();
            }
        } catch (Throwable ignored) { }
    }

    /** 每张歌单被移除的歌曲墓碑（JSON 对象，键为歌单名，值为带 at 的歌曲数组）。 */
    public String songsDeletedJson() {
        return sp.getString("songs_deleted", "{}");
    }

    public void setSongsDeletedJson(String raw) {
        if (raw == null) return;
        sp.edit().putString("songs_deleted", raw).apply();
    }

    private void addSongTombstone(String name, yumi.music.model.Song song) {
        if (name == null || song == null) return;
        try {
            org.json.JSONObject map = new org.json.JSONObject(songsDeletedJson());
            org.json.JSONArray arr = map.optJSONArray(name);
            if (arr == null) arr = new org.json.JSONArray();
            org.json.JSONArray out = new org.json.JSONArray();
            String key = songKey(song);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (!songKey(o).equals(key)) out.put(o);
            }
            org.json.JSONObject o = songJson(song);
            o.put("at", System.currentTimeMillis());
            out.put(o);
            map.put(name, out);
            sp.edit().putString("songs_deleted", map.toString()).apply();
        } catch (Throwable ignored) { }
    }

    private void clearSongTombstone(String name, yumi.music.model.Song song) {
        if (name == null || song == null) return;
        try {
            org.json.JSONObject map = new org.json.JSONObject(songsDeletedJson());
            org.json.JSONArray arr = map.optJSONArray(name);
            if (arr == null) return;
            org.json.JSONArray out = new org.json.JSONArray();
            String key = songKey(song);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o != null && !songKey(o).equals(key)) out.put(o);
            }
            map.put(name, out);
            sp.edit().putString("songs_deleted", map.toString()).apply();
        } catch (Throwable ignored) { }
    }

    private static String songKey(yumi.music.model.Song s) {
        if (s.id != 0) return "i" + s.id;
        return "n" + (s.name == null ? "" : s.name) + "|" + (s.artist == null ? "" : s.artist);
    }

    private static String songKey(org.json.JSONObject o) {
        long id = o.optLong("id");
        return id != 0 ? ("i" + id) : ("n" + o.optString("name", "")
                + "|" + o.optString("artist", ""));
    }

    public String deletedString() {
        return sp.getString("deleted", "");
    }

    public List<String> deleted() {
        List<String> out = new ArrayList<String>();
        String raw = deletedString();
        if (raw == null || raw.length() == 0) return out;
        String[] arr = raw.split("\u0001");
        for (int i = 0; i < arr.length; i++) {
            String n = arr[i].trim();
            if (n.length() > 0 && !out.contains(n)) out.add(n);
        }
        return out;
    }

    public boolean isDeleted(String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() == 0) return false;
        return deleted().contains(n);
    }

    public void setDeletedString(String raw) {
        if (raw == null) return;
        List<String> list = new ArrayList<String>();
        String[] arr = raw.split("\u0001");
        for (int i = 0; i < arr.length; i++) {
            String n = arr[i].trim();
            if (n.length() > 0 && !list.contains(n)) list.add(n);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\u0001');
            sb.append(list.get(i));
        }
        sp.edit().putString("deleted", sb.toString()).apply();
    }

    private void addDeleted(String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() == 0) return;
        List<String> list = deleted();
        if (!list.contains(n)) list.add(0, n);
        while (list.size() > 300) list.remove(list.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\u0001');
            sb.append(list.get(i));
        }
        sp.edit().putString("deleted", sb.toString()).apply();
    }

    private void removeDeleted(String name) {
        List<String> list = deleted();
        if (!list.remove(name)) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\u0001');
            sb.append(list.get(i));
        }
        sp.edit().putString("deleted", sb.toString()).apply();
    }

    /** 歌单封面：preset:序号 或 file:绝对路径；空 = 跟随主题的默认封面 */
    public String coverOf(String name) {
        return sp.getString("cover_" + name, "");
    }

    public void setCover(String name, String value) {
        if (name == null) return;
        sp.edit().putString("cover_" + name, value == null ? "" : value).apply();
    }

    // ---------------- v436：公开主页的歌单隐私（默认公开，可逐张关闭） ----------------

    public boolean isPublic(String name) {
        if (name == null) return false;
        return sp.getBoolean("pub_" + name, true);
    }

    public void setPublic(String name, boolean pub) {
        if (name == null) return;
        sp.edit().putBoolean("pub_" + name, pub).apply();
    }

    /** 公开歌单名称串，供个人展示页生成公开快照。 */
    public String publicNamesString() {
        StringBuilder sb = new StringBuilder();
        for (String s : names()) {
            if (!isPublic(s)) continue;
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(s);
        }
        return sb.toString();
    }

    /** 改名：名称与封面一起搬 */
    public boolean rename(String from, String to) {
        if (to == null) return false;
        to = to.trim();
        if (to.length() == 0 || from == null || from.equals(to)) return false;
        List<String> l = names();
        if (l.contains(to)) return false;
        int i = l.indexOf(from);
        if (i < 0) return false;
        l.set(i, to);
        save(l);
        String cover = coverOf(from);
        String songs = sp.getString("songs_" + from, "");
        sp.edit().remove("cover_" + from).remove("songs_" + from)
                .putString("cover_" + to, cover)
                .putString("songs_" + to, songs).apply();
        // 改名也要给旧名立墓碑，否则云端旧名会在下一次同步时复活成重复歌单。
        addDeleted(from);
        removeDeleted(to);
        return true;
    }
    private void save(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(s);
        }
        sp.edit().putString("names", sb.toString()).apply();
    }

    // ---------------- v268：歌单内歌曲（SharedPreferences + JSON，离线可用） ----------------

    /** 歌单内歌曲；歌单不存在或为空时返回空列表 */
    public List<yumi.music.model.Song> songsOf(String name) {
        List<yumi.music.model.Song> out = new ArrayList<yumi.music.model.Song>();
        if (name == null) return out;
        String raw = sp.getString("songs_" + name, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                yumi.music.model.Song s = new yumi.music.model.Song();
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
                out.add(s);
            }
        } catch (Exception e) {
        }
        return yumi.music.model.SongKey.dedupe(out);
    }

    public int songCount(String name) {
        return songsOf(name).size();
    }

    /** 添加歌曲：同名同 id 去重；返回 true 表示本次真的加进去了 */
    public boolean addSong(String name, yumi.music.model.Song song) {
        if (name == null || song == null) return false;
        List<yumi.music.model.Song> list = songsOf(name);
        for (yumi.music.model.Song x : list) {
            if (yumi.music.model.SongKey.same(x, song)) return false;
        }
        song.addedAt = System.currentTimeMillis();
        list.add(song);
        saveSongs(name, list);
        clearSongTombstone(name, song);
        return true;
    }

    /** 批量添加（导入歌单用）：不设曲目上限，去重后只写一次 SharedPreferences。 */
    public int addSongs(String name, List<yumi.music.model.Song> songs) {
        if (name == null || name.length() == 0 || songs == null || songs.isEmpty()) return 0;
        List<yumi.music.model.Song> list = songsOf(name);
        HashSet<String> keys = new HashSet<String>();
        for (yumi.music.model.Song x : list) {
            if (x != null) {
                String k = yumi.music.model.SongKey.identity(x);
                if (k.length() > 0) keys.add(k);
            }
        }
        int added = 0;
        for (yumi.music.model.Song s : songs) {
            if (s == null || s.name == null || s.name.trim().length() == 0) continue;
            String k = yumi.music.model.SongKey.identity(s);
            if (k.length() > 0 && !keys.add(k)) continue;
            s.addedAt = System.currentTimeMillis();
            list.add(s);
            clearSongTombstone(name, s);
            added++;
        }
        if (added > 0) saveSongs(name, list);
        return added;
    }

    /** 手动调整歌单内曲目顺序，顺序会随 plData 云同步。 */
    public boolean moveSong(String name, int from, int to) {
        if (name == null) return false;
        List<yumi.music.model.Song> list = songsOf(name);
        if (from < 0 || from >= list.size() || to < 0 || to >= list.size() || from == to) return false;
        yumi.music.model.Song s = list.remove(from);
        list.add(to, s);
        saveSongs(name, list);
        return true;
    }

    /** mode: 1 歌名 2 歌手 3 最新添加 4 最早添加。 */
    public boolean sortSongs(String name, final int mode) {
        if (name == null || mode <= 0) return false;
        List<yumi.music.model.Song> list = songsOf(name);
        if (list.size() < 2) return false;
        if (mode == 3 || mode == 4) {
            java.util.Collections.sort(list, new java.util.Comparator<yumi.music.model.Song>() {
                public int compare(yumi.music.model.Song a, yumi.music.model.Song b) {
                    long x = a == null ? 0 : a.addedAt;
                    long y = b == null ? 0 : b.addedAt;
                    return mode == 3 ? Long.compare(y, x) : Long.compare(x, y);
                }
            });
        } else {
            final java.text.Collator coll = java.text.Collator.getInstance(java.util.Locale.CHINA);
            java.util.Collections.sort(list, new java.util.Comparator<yumi.music.model.Song>() {
                public int compare(yumi.music.model.Song a, yumi.music.model.Song b) {
                    if (a == null || b == null) return 0;
                    String sa = a.artist == null ? "" : a.artist;
                    String sb = b.artist == null ? "" : b.artist;
                    String na = a.name == null ? "" : a.name;
                    String nb = b.name == null ? "" : b.name;
                    if (mode == 2) {
                        int c = coll.compare(sa, sb);
                        return c != 0 ? c : coll.compare(na, nb);
                    }
                    return coll.compare(na, nb);
                }
            });
        }
        saveSongs(name, list);
        return true;
    }

    /** 批量移除并保留墓碑，供批量管理使用。 */
    public int removeSongs(String name, List<yumi.music.model.Song> targets) {
        if (name == null || targets == null || targets.isEmpty()) return 0;
        List<yumi.music.model.Song> list = songsOf(name);
        List<yumi.music.model.Song> out = new ArrayList<yumi.music.model.Song>();
        int removed = 0;
        for (yumi.music.model.Song x : list) {
            boolean hit = false;
            for (yumi.music.model.Song t : targets) {
                if (t != null && (x.id == t.id || (x.id == 0 && songKey(x).equals(songKey(t))))) { hit = true; break; }
            }
            if (hit) { addSongTombstone(name, x); removed++; }
            else out.add(x);
        }
        if (removed > 0) saveSongs(name, out);
        return removed;
    }

    public void removeSong(String name, long id) {
        List<yumi.music.model.Song> list = songsOf(name);
        List<yumi.music.model.Song> out = new ArrayList<yumi.music.model.Song>();
        for (yumi.music.model.Song x : list) {
            if (x.id != id) out.add(x);
            else addSongTombstone(name, x);
        }
        saveSongs(name, out);
    }

    private static org.json.JSONObject songJson(yumi.music.model.Song s) throws Exception {
        org.json.JSONObject o = new org.json.JSONObject();
        o.put("id", s.id);
        o.put("source", s.source == null ? "netease" : s.source);
        o.put("sid", s.sid == null ? "" : s.sid);
        o.put("name", s.name);
        o.put("artist", s.artist);
        o.put("album", s.album);
        o.put("picUrl", s.picUrl);
        o.put("dt", s.durationMs);
        o.put("vip", s.vip);
        o.put("local", s.localPath);
        o.put("force", s.forceUnlock);
        o.put("at", s.addedAt);
        return o;
    }

    private void saveSongs(String name, List<yumi.music.model.Song> list) {
        org.json.JSONArray arr = new org.json.JSONArray();
        try {
            for (yumi.music.model.Song s : list) arr.put(songJson(s));
        } catch (Exception e) {
        }
        sp.edit().putString("songs_" + name, arr.toString()).apply();
    }

    /** 把回收站里的歌单原样放回（名称占用时自动改名）。返回最终名称，失败为空串。 */
    public String restorePlaylist(String name, String cover, List<yumi.music.model.Song> songs) {
        if (name == null || name.trim().length() == 0) return "";
        String finalName = name.trim();
        List<String> existing = names();
        String alt = finalName + " · 找回";
        int n = 2;
        while (existing.contains(finalName) && n < 30) {
            finalName = alt + (n == 2 ? "" : " " + n);
            n++;
        }
        if (existing.contains(finalName)) finalName = alt + " " + System.currentTimeMillis() % 1000;
        if (!add(finalName)) return "";
        if (cover != null && cover.length() > 0) setCover(finalName, cover);
        if (songs != null && !songs.isEmpty()) addSongs(finalName, songs);
        return finalName;
    }

    /** 仅按歌曲 id/名称恢复单曲（用于回收站找回），不修改 addedAt 让同步识别为最新。 */
    public boolean restoreSong(String playlist, yumi.music.model.Song song) {
        if (playlist == null || !names().contains(playlist) || song == null) return false;
        long now = System.currentTimeMillis();
        for (yumi.music.model.Song x : songsOf(playlist)) {
            if (x.id == song.id && song.id != 0) { clearSongTombstone(playlist, song); return true; }
        }
        song.addedAt = now;
        List<yumi.music.model.Song> list = songsOf(playlist);
        list.add(song);
        saveSongs(playlist, list);
        clearSongTombstone(playlist, song);
        return true;
    }
}
