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
                s.localPath = o.optString("local");
                s.forceUnlock = o.optBoolean("force", false);
                out.add(s);
            }
        } catch (Exception e) {
        }
        return out;
    }

    public int songCount(String name) {
        return songsOf(name).size();
    }

    /** 添加歌曲：同名同 id 去重；返回 true 表示本次真的加进去了 */
    public boolean addSong(String name, yumi.music.model.Song song) {
        if (name == null || song == null) return false;
        List<yumi.music.model.Song> list = songsOf(name);
        for (yumi.music.model.Song x : list) {
            if (x.id == song.id && song.id != 0) return false;
        }
        list.add(song);
        saveSongs(name, list);
        return true;
    }

    /** 批量添加（导入歌单用）：不设曲目上限，去重后只写一次 SharedPreferences。 */
    public int addSongs(String name, List<yumi.music.model.Song> songs) {
        if (name == null || name.length() == 0 || songs == null || songs.isEmpty()) return 0;
        List<yumi.music.model.Song> list = songsOf(name);
        HashSet<Long> ids = new HashSet<Long>();
        for (yumi.music.model.Song x : list) {
            if (x != null && x.id != 0) ids.add(x.id);
        }
        int added = 0;
        for (yumi.music.model.Song s : songs) {
            if (s == null || s.name == null || s.name.trim().length() == 0) continue;
            if (s.id != 0 && ids.contains(s.id)) continue;
            if (s.id != 0) ids.add(s.id);
            list.add(s);
            added++;
        }
        if (added > 0) saveSongs(name, list);
        return added;
    }

    public void removeSong(String name, long id) {
        List<yumi.music.model.Song> list = songsOf(name);
        List<yumi.music.model.Song> out = new ArrayList<yumi.music.model.Song>();
        for (yumi.music.model.Song x : list) {
            if (x.id != id) out.add(x);
        }
        saveSongs(name, out);
    }

    private void saveSongs(String name, List<yumi.music.model.Song> list) {
        org.json.JSONArray arr = new org.json.JSONArray();
        try {
            for (yumi.music.model.Song s : list) {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("id", s.id);
                o.put("source", s.source == null ? "netease" : s.source);
                o.put("sid", s.sid == null ? "" : s.sid);
                o.put("name", s.name);
                o.put("artist", s.artist);
                o.put("album", s.album);
                o.put("picUrl", s.picUrl);
                o.put("dt", s.durationMs);
                o.put("local", s.localPath);
                o.put("force", s.forceUnlock);
                arr.put(o);
            }
        } catch (Exception e) {
        }
        sp.edit().putString("songs_" + name, arr.toString()).apply();
    }
}
