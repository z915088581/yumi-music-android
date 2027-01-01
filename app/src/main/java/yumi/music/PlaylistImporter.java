package yumi.music;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import yumi.music.model.Song;

/**
 * v387：导入其他平台歌单。
 *
 * 支持：
 * - 网易云音乐 playlist?id= / /playlist/{id}
 * - QQ 音乐 /playlist/{id} / disstid={id}
 * - 酷我音乐 /playlist_detail/{id} / pid={id}
 * - 纯文本清单：每行“歌名 - 歌手”，或只有歌名
 *
 * 平台歌单先取曲目元信息，再逐首用现有网易云搜索解析成可播放 Song；
 * 解析不到的歌会跳过并在结果里说明，绝不把 id=0 的死链塞进用户歌单。
 */
public final class PlaylistImporter {

    public static class Result {
        public boolean ok;
        public String name = "";
        public String message = "";
        public List<Song> songs = new ArrayList<Song>();
    }

    private static class Track {
        String name;
        String artist;
        long durationMs;
        Track(String n, String a, long d) { name = n; artist = a; durationMs = d; }
    }

    // v389：导入不再限制歌曲数量，整张歌单原样导入。

    private PlaylistImporter() { }

    public static Result importFrom(String input) {
        Result r = new Result();
        String raw = input == null ? "" : input.trim();
        if (raw.length() == 0) {
            r.message = "请粘贴歌单链接或歌曲清单";
            return r;
        }
        try {
            String lower = raw.toLowerCase(Locale.ROOT);
            if (lower.contains("music.163.com") || lower.contains("163cn.tv")
                    || lower.contains("y.qq.com") || lower.contains("qq.com")
                    || lower.contains("kuwo.cn")) {
                if (lower.contains("163cn.tv")) raw = resolveRedirect(raw);
                lower = raw.toLowerCase(Locale.ROOT);
            }
            if (lower.contains("music.163.com") || lower.contains("163cn.tv")) {
                return importNetease(raw);
            }
            if (lower.contains("y.qq.com") || lower.contains("qq.com") || lower.contains("qqmusic")) {
                return importQq(raw);
            }
            if (lower.contains("kuwo.cn")) {
                return importKuwo(raw);
            }
            return importText(raw);
        } catch (Exception e) {
            r.message = "导入失败：" + e.getClass().getSimpleName();
            return r;
        }
    }

    private static Result importNetease(String raw) throws Exception {
        long id = numberAfter(raw, "id=", "/playlist/");
        if (id <= 0) {
            Result r = new Result();
            r.message = "没有识别到网易云歌单 ID";
            return r;
        }
        Result r = new Result();
        r.name = neteaseName(id);
        List<Song> songs = Api.getPlaylistDetail(id);
        for (int i = 0; i < songs.size(); i++) {
            Song s = songs.get(i);
            if (s != null && s.id != 0 && s.name != null && s.name.trim().length() > 0) {
                s.forceUnlock = true;
                r.songs.add(s);
            }
        }
        r.ok = !r.songs.isEmpty();
        r.message = r.ok ? "网易云歌单 · 已导入 " + r.songs.size() + " 首"
                : "网易云歌单为空或接口暂不可用";
        return r;
    }

    private static String neteaseName(long id) {
        try {
            JSONObject root = new JSONObject(Http.getOfficial(
                    Api.OFFICIAL + "/api/playlist/detail?id=" + id));
            JSONObject pl = root.optJSONObject("result");
            if (pl == null) pl = root.optJSONObject("playlist");
            String n = pl == null ? "" : pl.optString("name", "");
            if (n.length() > 0) return cleanName(n);
        } catch (Throwable ignored) { }
        try {
            JSONObject root = new JSONObject(Http.getOfficial(
                    Api.OFFICIAL + "/api/v6/playlist/detail?id=" + id + "&n=1"));
            JSONObject pl = root.optJSONObject("playlist");
            String n = pl == null ? "" : pl.optString("name", "");
            return n.length() == 0 ? "网易云歌单 " + id : cleanName(n);
        } catch (Throwable t) {
            return "网易云歌单 " + id;
        }
    }

    private static Result importQq(String raw) throws Exception {
        long id = numberAfter(raw, "disstid=", "id=", "/playlist/");
        Result r = new Result();
        if (id <= 0) {
            r.message = "没有识别到 QQ 音乐歌单 ID";
            return r;
        }
        String api = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg"
                + "?type=1&json=1&utf8=1&onlysong=0&disstid=" + id + "&format=json&g_tk=5381";
        String body = Http.getWithReferer(api, "https://y.qq.com/");
        JSONObject root = new JSONObject(extractJson(body));
        JSONArray cdlist = root.optJSONArray("cdlist");
        if (cdlist == null || cdlist.length() == 0) {
            r.message = "QQ 音乐歌单不存在或需要登录";
            return r;
        }
        JSONObject cd = cdlist.optJSONObject(0);
        r.name = cleanName(cd.optString("dissname", ""));
        if (r.name.length() == 0) r.name = "QQ音乐歌单 " + id;
        JSONArray list = cd.optJSONArray("songlist");
        List<Track> tracks = new ArrayList<Track>();
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("songname", o.optString("songorig", "")).trim();
                if (name.length() == 0) continue;
                String artist = "";
                JSONArray singers = o.optJSONArray("singer");
                if (singers != null && singers.length() > 0) {
                    JSONObject a = singers.optJSONObject(0);
                    if (a != null) artist = a.optString("name", "").trim();
                }
                tracks.add(new Track(name, artist, o.optLong("interval", 0) * 1000L));
            }
        }
        return resolveTracks(r, tracks, "QQ音乐");
    }

    private static Result importKuwo(String raw) throws Exception {
        long id = numberAfter(raw, "pid=", "/playlist_detail/", "/playlist/");
        Result r = new Result();
        if (id <= 0) {
            r.message = "没有识别到酷我歌单 ID";
            return r;
        }
        List<Track> tracks = new ArrayList<Track>();
        int pageSize = 200;
        boolean first = true;
        // v389：酷我单页最多 200 首，分页取完整张歌单，不再截断。
        for (int pn = 0; pn < 200; pn++) {
            String api = "https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=" + id
                    + "&pn=" + pn + "&rn=" + pageSize
                    + "&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.0.0";
            String body = Http.getString(api);
            JSONObject root = new JSONObject(extractJson(body));
            if (first) {
                r.name = cleanName(root.optString("title", ""));
                if (r.name.length() == 0) r.name = "酷我歌单 " + id;
                first = false;
            }
            JSONArray list = root.optJSONArray("musiclist");
            if (list == null || list.length() == 0) break;
            int added = 0;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "").trim();
                if (name.length() == 0) name = o.optString("FSONGNAME", "").trim();
                if (name.length() == 0) continue;
                String artist = o.optString("artist", "").trim();
                if (artist.length() == 0) artist = o.optString("FARTIST", "").trim();
                long ms = o.optLong("duration", 0) * 1000L;
                tracks.add(new Track(name, artist, ms));
                added++;
            }
            if (added == 0 || list.length() < pageSize) break;
        }
        if (tracks.isEmpty()) {
            r.message = "酷我歌单不存在、为空或接口暂不可用";
            return r;
        }
        return resolveTracks(r, tracks, "酷我");
    }

    private static Result importText(String raw) {
        Result r = new Result();
        String[] lines = raw.split("\n");
        String name = "导入歌单";
        List<Track> tracks = new ArrayList<Track>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i] == null ? "" : lines[i].trim();
            if (line.length() == 0 || line.startsWith("//")) continue;
            if (line.startsWith("#") && line.contains(":")) {
                // 支持首行“# 歌单名: xxx”
                String n = line.substring(line.indexOf(':') + 1).trim();
                if (n.length() > 0) name = cleanName(n);
                continue;
            }
            line = line.replaceFirst("^\\d+[.、)]\\s*", "").trim();
            if (line.length() == 0) continue;
            String song;
            String artist = "";
            int cut = line.lastIndexOf(" - ");
            if (cut > 0) {
                song = line.substring(0, cut).trim();
                artist = line.substring(cut + 3).trim();
            } else {
                int tab = line.indexOf('\t');
                if (tab > 0) {
                    song = line.substring(0, tab).trim();
                    artist = line.substring(tab + 1).trim();
                } else {
                    song = line;
                }
            }
            if (song.length() > 0) tracks.add(new Track(song, artist, 0));
        }
        r.name = name;
        if (tracks.isEmpty()) {
            r.message = "清单里没有识别到歌曲";
            return r;
        }
        return resolveTracks(r, tracks, "文本");
    }

    /** 逐首搜索成可播放 Song；并发 4 路，单首超时 15 秒就跳过。 */
    private static Result resolveTracks(Result r, List<Track> tracks, String platform) {
        if (tracks.isEmpty()) {
            r.message = platform + "歌单没有曲目";
            return r;
        }
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Song>> futures = new ArrayList<Future<Song>>();
        for (int i = 0; i < tracks.size(); i++) {
            final Track t = tracks.get(i);
            futures.add(pool.submit(new Callable<Song>() {
                public Song call() {
                    return resolveOne(t);
                }
            }));
        }
        pool.shutdown();
        for (int i = 0; i < futures.size(); i++) {
            try {
                Song s = futures.get(i).get(15, TimeUnit.SECONDS);
                if (s != null) r.songs.add(s);
            } catch (Throwable ignored) {
                // 单首失败/超时不影响整张歌单
            }
        }
        try { pool.shutdownNow(); } catch (Throwable ignored) { }
        r.ok = !r.songs.isEmpty();
        int miss = tracks.size() - r.songs.size();
        r.message = platform + "歌单 · 已匹配 " + r.songs.size() + " 首"
                + (miss > 0 ? "，跳过 " + miss + " 首（平台限制或搜不到）" : "");
        if (!r.ok) r.message += "；没有可播放曲目";
        return r;
    }

    private static Song resolveOne(Track t) {
        try {
            String q = (t.name + (t.artist == null || t.artist.length() == 0 ? "" : " " + t.artist)).trim();
            List<Song> found = Api.search(q);
            if (found == null || found.isEmpty()) return null;
            String want = normalize(t.name);
            Song best = null;
            int bestScore = -1;
            for (int i = 0; i < found.size(); i++) {
                Song s = found.get(i);
                if (s == null || s.id == 0) continue;
                int score = 0;
                String got = normalize(s.name);
                if (got.equals(want)) score += 100;
                else if (got.contains(want) || want.contains(got)) score += 55;
                if (t.artist != null && t.artist.length() > 0 && s.artist != null
                        && normalize(s.artist).contains(normalize(t.artist))) score += 40;
                if (score > bestScore) {
                    bestScore = score;
                    best = s;
                }
            }
            if (best == null || bestScore < 55) return null;
            if (best.id == 0) return null;
            if (best.name == null || best.name.trim().length() == 0) return null;
            // 导入歌曲走官方音源；VIP/版权受限时由播放页明确提示。
            best.forceUnlock = true;
            return best;
        } catch (Throwable t2) {
            return null;
        }
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}，。！？、·（）()《》「」]", "");
    }

    private static String cleanName(String s) {
        if (s == null) return "";
        s = s.replace('\n', ' ').replace('\r', ' ').trim();
        if (s.length() > 36) s = s.substring(0, 36);
        return s;
    }

    /** 从链接里依次尝试多个前缀后的数字；找不到返回 0。 */
    private static long numberAfter(String s, String... keys) {
        if (s == null) return 0;
        for (String key : keys) {
            int at = s.indexOf(key);
            if (at < 0) continue;
            int i = at + key.length();
            StringBuilder sb = new StringBuilder();
            while (i < s.length() && Character.isDigit(s.charAt(i)) && sb.length() < 20) {
                sb.append(s.charAt(i));
                i++;
            }
            if (sb.length() > 0) {
                try { return Long.parseLong(sb.toString()); } catch (Throwable ignored) { }
            }
        }
        return 0;
    }

    /** QQ 接口有时包一层 callback(...)，截取第一个完整 JSON 对象。 */
    private static String extractJson(String raw) {
        if (raw == null) return "{}";
        int start = raw.indexOf('{');
        if (start < 0) return "{}";
        int depth = 0;
        boolean inStr = false, esc = false;
        for (int i = start; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
            } else {
                if (c == '"') inStr = true;
                else if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    if (depth == 0) return raw.substring(start, i + 1);
                }
            }
        }
        return raw.substring(start);
    }

    /** 163cn.tv 短链：跟随 3 次重定向拿到真实地址。 */
    private static String resolveRedirect(String url) {
        String cur = Transport.mediaUrl(url, false);
        for (int i = 0; i < 4; i++) {
            HttpURLConnection conn = null;
            try {
                conn = Transport.openHttps(new URL(cur));
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android)");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc != null && loc.length() > 0) {
                        cur = Transport.redirect(new URL(cur), loc).toString();
                        continue;
                    }
                }
                return cur;
            } catch (Throwable t) {
                return cur;
            } finally {
                if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) { }
            }
        }
        return cur;
    }
}
