package yumi.music;
import yumi.music.model.*;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.math.BigInteger;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 业务接口：官方音源网关（网易云 / 酷狗 / 酷我 / QQ / 汽水）。
 * 音乐相关逻辑全部走 SourceHub，不含 SPlayer 中转与 UnblockNeteaseMusic 解灰。
 * 旧版云服务（反馈 / MIYO / 崩溃上报）地址留空即关闭，开源版不依赖私有 Worker。
 */
public class Api {

    public static final String OFFICIAL = "https://music.163.com";
    /** 旧版 YUMI 云服务（反馈/MIYO/崩溃上报）；开源版默认关闭，不填即不走这些入口 */
    public static final String BASE = "";
    /** 音源偏好：0自动 1网易云 2酷狗 3酷我 4QQ 5汽水 6自填接口 */
    private static int srcPref = 0;
    /** 默认音质档：0超清 1高品 2中品 3低品（由设置面板写入） */
    private static int qualityPref = 0;

    public static void setSrcPref(int p) {
        if (p < 0 || p > 6) p = 0;
        srcPref = p;
        SourceHub.setPref(p);
    }

    public static int getSrcPref() {
        return srcPref;
    }

    /** 自填接口：与 Web / Windows 同一套 /api 协议；空则不启用 */
    public static void setCustomBase(String u) {
        SourceHub.setCustomBase(u);
    }

    public static String getCustomBase() {
        return SourceHub.getCustomBase();
    }

    public static void setQualityPref(int q) {
        if (q < 0 || q > 3) q = 0;
        qualityPref = q;
    }

    public static int getQualityPref() {
        return qualityPref;
    }

    /** 并行双源竞速：两源同时请求，返回第一个非空结果；都失败/空则等满 waitMs 抛异常 */
    /** v149 首次失败自动重试一次：车机首次 TLS 握手慢→超时，第二次往往秒回（连接池/会话复用）。
     *  全部详情/列表类接口套用，消灭"第一次点栏目必网络失败"现象 */
    private static <T> T retryOnce(final java.util.concurrent.Callable<T> c) throws Exception {
        try {
            return c.call();
        } catch (Exception e1) {
            YLog.log("RETRY " + (System.currentTimeMillis() % 100000) + " first=" + e1.getClass().getSimpleName());
            try { Thread.sleep(2000); } catch (InterruptedException ie) { }
            return c.call();
        }
    }
    private interface Src<T> { T run() throws Exception; }
    @SuppressWarnings("unchecked")
    private static <T> T race(final Src<T> a, final Src<T> b, final long waitMs) throws Exception {
        final Object lock = new Object();
        final Object[] box = new Object[1];
        final boolean[] done = {false};
        Thread ta = new Thread(new Runnable() {
            public void run() {
                try {
                    T r = a.run();
                    synchronized (lock) {
                        if (!done[0] && useful(r)) { done[0] = true; box[0] = r; lock.notifyAll(); }
                    }
                } catch (Exception e) { }
            }
        });
        Thread tb = new Thread(new Runnable() {
            public void run() {
                try {
                    T r = b.run();
                    synchronized (lock) {
                        if (!done[0] && useful(r)) { done[0] = true; box[0] = r; lock.notifyAll(); }
                    }
                } catch (Exception e) { }
            }
        });
        ta.setDaemon(true); tb.setDaemon(true);
        ta.start(); tb.start();
        long t0 = System.currentTimeMillis();
        synchronized (lock) {
            while (!done[0] && System.currentTimeMillis() - t0 < waitMs) {
                try { lock.wait(100); } catch (InterruptedException e) { }
            }
        }
        if (done[0]) return (T) box[0];
        throw new Exception("all sources failed");
    }
    private static boolean useful(Object r) {
        if (r == null) return false;
        if (r instanceof List) return ((List) r).size() > 0;
        return true;
    }

    /** 只用网易云官方直连；不再有 takin / moibox / splayer 中转 */
    private static String httpGet(String u) throws Exception {
        return Http.getOfficial(mapOfficial(u));
    }

    /** v149 预热官方连接：建立 TLS 会话 + 连接池，后续官方接口首击提速
     *  v150：预热内容改根路径（握手即够，最轻最快），失败由调用方按 3s 间隔重试 */
    public static void warmOfficial() throws Exception {
        Http.getOfficial(OFFICIAL + "/");
    }

    /** 把 /api/netease/xxx 路径映射为网易云官方原生路径 */
    private static String mapOfficial(String u) {
        int idx = u.indexOf("/api/netease/");
        if (idx < 0) return u;
        String p = u.substring(idx + "/api/netease/".length());
        if (p.startsWith("cloudsearch")) {
            String kw = "";
            int ki = p.indexOf("keywords=");
            if (ki >= 0) {
                String tail = p.substring(ki + 9);
                int amp = tail.indexOf('&');
                kw = amp >= 0 ? tail.substring(0, amp) : tail;
            }
            return OFFICIAL + "/api/search/get?s=" + kw + "&type=1&limit=30";
        }
        if (p.startsWith("top/playlist")) {
            String q = p.substring("top/playlist".length());
            if (q.startsWith("?")) q = q.substring(1);
            if (q.indexOf("cat=") >= 0 && q.indexOf("cat=%E5%85%A8%E9%83%A8") < 0
                    && q.indexOf("cat=" + "全部") < 0) {
                // 保留分类参数
            }
            return OFFICIAL + "/api/playlist/list?" + q;
        }
        if (p.startsWith("playlist/detail")) {
            String q = p.substring("playlist/detail".length());
            if (q.startsWith("?")) q = q.substring(1);
            return OFFICIAL + "/api/v6/playlist/detail?" + q + "&n=1000";
        }
        if (p.startsWith("artist/list")) {
            String q = p.substring("artist/list".length());
            if (q.startsWith("?")) q = q.substring(1);
            return OFFICIAL + "/api/artist/list?" + q;
        }
        if (p.startsWith("artist/top/song")) {
            String q = p.substring("artist/top/song".length());
            if (q.startsWith("?")) q = q.substring(1);
            return OFFICIAL + "/api/artist/top/song?" + q;
        }
        if (p.startsWith("lyric")) {
            String q = p.substring("lyric".length());
            if (q.startsWith("?")) q = q.substring(1);
            return OFFICIAL + "/api/song/lyric?" + q + "&lv=-1&kv=-1&tv=-1";
        }
        if (p.startsWith("dj/")) {
            return OFFICIAL + "/api/dj/recommend?type=1&limit=24";
        }
        return OFFICIAL + "/api/" + p;
    }

    /** 搜索歌曲（官方直连优先，失败回落多源代理） */
    public static List<Song> search(final String keyword) throws Exception {
        return retryOnce(new java.util.concurrent.Callable<List<Song>>() {
            public List<Song> call() throws Exception {
        return searchOnce(keyword);
            }
        });
    }
    private static List<Song> searchOnce(String keyword) throws Exception {
        return SourceHub.search(keyword);
    }

    /** 推荐页：直接取热歌榜详情（单次请求，最快） */
    public static List<Song> getToplistSongs() throws Exception {
        return getPlaylistDetail(3778678L);
    }

    /** 热门歌单列表（官方直连优先） */
    public static List<CatalogItem> getHotPlaylists(final int limit) throws Exception {
        return retryOnce(new java.util.concurrent.Callable<List<CatalogItem>>() {
            public List<CatalogItem> call() throws Exception {
        try {
            String s = Http.getOfficial(OFFICIAL + "/api/playlist/list?order=hot&limit=" + limit);
            List<CatalogItem> list = parsePlaylists(s);
            if (list.size() > 0) return list;
        } catch (Exception e) { /* 回落代理 */ }
        String u = OFFICIAL + "/api/playlist/list?order=hot&limit=" + limit;
        return parsePlaylists(httpGet(u));
            }
        });
    }

    /** 分类歌单列表（cat 为空=全部，官方直连优先） */
    public static List<CatalogItem> getPlaylistByCat(final String cat, final int limit) throws Exception {
        return retryOnce(new java.util.concurrent.Callable<List<CatalogItem>>() {
            public List<CatalogItem> call() throws Exception {
        try {
            String ocat = (cat == null || cat.length() == 0) ? "全部" : cat;
            String s = Http.getOfficial(OFFICIAL + "/api/playlist/list?order=hot&cat="
                    + URLEncoder.encode(ocat, "UTF-8") + "&limit=" + limit);
            List<CatalogItem> list = parsePlaylists(s);
            if (list.size() > 0) return list;
        } catch (Exception e) { /* 回落代理 */ }
        String u = OFFICIAL + "/api/playlist/list?order=hot&limit=" + limit;
        if (cat != null && cat.length() > 0) {
            u += "&cat=" + URLEncoder.encode(cat, "UTF-8");
        }
        return parsePlaylists(httpGet(u));
            }
        });
    }

    private static List<CatalogItem> parsePlaylists(String t) throws Exception {
        JSONObject root = new JSONObject(t);
        JSONArray arr = root.optJSONArray("playlists");
        List<CatalogItem> list = new ArrayList<CatalogItem>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            String desc = "";
            JSONObject creator = o.optJSONObject("creator");
            if (creator != null) desc = creator.optString("nickname", "");
            int cnt = o.optInt("trackCount", 0);
            if (desc.length() == 0) desc = cnt + " 首";
            else desc = desc + " · " + cnt + " 首";
            list.add(new CatalogItem(o.optLong("id"),
                    o.optString("name"), desc, toHttps(o.optString("coverImgUrl")), 1));
        }
        return list;
    }

    /** 歌手列表（官方直连 与 worker 并行竞速，先到非空者胜，type=1男/2女/3组合，area=7华语/96欧美/8日本/16韩国） */
    public static List<ArtistItem> getArtists(final String type, final String area, final int limit) throws Exception {
        // v149 套 retryOnce：首次失败自动重试一次（车机首次握手慢的根治）
        return retryOnce(new java.util.concurrent.Callable<List<ArtistItem>>() {
            public List<ArtistItem> call() throws Exception {
        // v133：官方 v1 接口才真正按 type/area 过滤（旧 /api/artist/list 忽略参数，返回同一批歌手）
        // 单请求优先（弱车机并行竞速易超时），失败再回落 worker
        try {
            String s = Http.getOfficial(OFFICIAL + "/api/v1/artist/list?type=" + type
                    + "&area=" + area + "&limit=" + limit + "&offset=0&total=true");
            List<ArtistItem> r = parseArtists(s);
            if (r.size() > 0) return r;
        } catch (Exception e) { }
        String u = OFFICIAL + "/api/artist/list?type=" + type + "&area=" + area
                + "&limit=" + limit + "&offset=0";
        return parseArtists(httpGet(u));
            }
        });
    }

    /** v354：按歌手名搜索，供歌曲行/播放页歌手名直接跳转歌手页 */
    public static List<ArtistItem> searchArtists(String keyword) throws Exception {
        List<ArtistItem> list = new ArrayList<ArtistItem>();
        if (keyword == null || keyword.trim().length() == 0) return list;
        String s = Http.getOfficial(OFFICIAL + "/api/search/get?s="
                + java.net.URLEncoder.encode(keyword.trim(), "UTF-8") + "&type=100&limit=5");
        JSONObject root = new JSONObject(s);
        JSONObject result = root.optJSONObject("result");
        JSONArray arr = result == null ? null : result.optJSONArray("artists");
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            list.add(new ArtistItem(o.optLong("id"), o.optString("name"),
                    toHttps(o.optString("picUrl", o.optString("img1v1Url", ""))),
                    o.optInt("albumSize", 0), o.optInt("musicSize", 0)));
        }
        return list;
    }

    public static List<MvItem> getMvList(int limit) throws Exception {
        return getMvList("推荐", limit);
    }

    /** v355：MV 分类列表。area=推荐 时合并编辑推荐+内地+欧美，保证不再只有两条。 */
    public static List<MvItem> getMvList(String area, int limit) throws Exception {
        List<MvItem> all = new ArrayList<MvItem>();
        if ("推荐".equals(area)) {
            try { all.addAll(parseMvList(Http.getOfficial(
                    OFFICIAL + "/api/personalized/mv?limit=" + Math.max(6, limit)), true)); }
            catch (Exception e) { }
            addMvArea(all, "内地", limit);
            addMvArea(all, "欧美", limit);
        } else {
            addMvArea(all, area, limit);
        }
        // 去重，避免推荐与分类重复
        List<MvItem> out = new ArrayList<MvItem>();
        java.util.HashSet<Long> ids = new java.util.HashSet<Long>();
        for (MvItem m : all) {
            if (m == null || m.id <= 0 || ids.contains(m.id)) continue;
            ids.add(m.id);
            out.add(m);
        }
        return out;
    }

    private static void addMvArea(List<MvItem> out, String area, int limit) {
        try {
            String s = Http.getOfficial(OFFICIAL + "/api/mv/first?limit=" + limit
                    + "&area=" + java.net.URLEncoder.encode(area, "UTF-8"));
            out.addAll(parseMvList(s, false));
        } catch (Exception e) { }
    }

    /** v356：按风格关键词搜 MV（网易云搜索 type=1004 返回 mv 列表）。 */
    public static List<MvItem> searchMv(String keyword, int limit) throws Exception {
        List<MvItem> out = new ArrayList<MvItem>();
        if (keyword == null || keyword.trim().length() == 0) return out;
        try {
            String s = Http.getOfficial(OFFICIAL + "/api/search/get?s="
                    + java.net.URLEncoder.encode(keyword.trim(), "UTF-8")
                    + "&type=1004&limit=" + Math.max(1, limit));
            JSONObject root = new JSONObject(s);
            JSONObject result = root.optJSONObject("result");
            JSONArray arr = result == null ? null : result.optJSONArray("mvs");
            out.addAll(parseMvObjects(arr));
        } catch (Exception e) {
        }
        return out;
    }

    /** v356：按歌手名取 MV；先搜 artist id，再走 artist/mvs（实测比 artist/mv 可用）。 */
    public static List<MvItem> getArtistMv(String artistName, int limit) throws Exception {
        List<MvItem> out = new ArrayList<MvItem>();
        if (artistName == null || artistName.trim().length() == 0) return out;
        try {
            List<ArtistItem> artists = searchArtists(artistName.trim());
            if (artists.isEmpty()) return out;
            long artistId = artists.get(0).id;
            String s = Http.getOfficial(OFFICIAL + "/api/artist/mvs?artistId="
                    + artistId + "&limit=" + Math.max(1, limit));
            JSONObject root = new JSONObject(s);
            out.addAll(parseMvObjects(root.optJSONArray("mvs")));
        } catch (Exception e) {
        }
        return out;
    }

    /** 兼容编辑推荐（result）和分类（data）两套返回。 */
    private static List<MvItem> parseMvList(String t, boolean personalized) throws Exception {
        JSONObject root = new JSONObject(t);
        JSONArray arr = root.optJSONArray("result");
        if (arr == null) arr = root.optJSONArray("data");
        return parseMvObjects(arr);
    }

    private static List<MvItem> parseMvObjects(JSONArray arr) throws Exception {
        List<MvItem> list = new ArrayList<MvItem>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            JSONArray as = o.optJSONArray("artists");
            String artist = o.optString("artistName", "");
            if (artist.length() == 0 && as != null && as.length() > 0) {
                artist = as.optJSONObject(0) == null ? "" : as.optJSONObject(0).optString("name", "");
            }
            String pic = o.optString("cover", "");
            if (pic.length() == 0) pic = o.optString("imgurl", "");
            if (pic.length() == 0) pic = o.optString("picUrl", "");
            long duration = o.optLong("duration", 0);
            if (duration > 0 && duration < 3000) duration *= 1000; // 分类接口偶发秒单位
            list.add(new MvItem(o.optLong("id"), o.optString("name"),
                    toHttps(pic), artist, duration, o.optLong("playCount", 0)));
        }
        return list;
    }

    /** v354：MV 播放直链（1080P 优先，取不到返回空） */
    public static String getMvUrl(long id) throws Exception {
        String s = Http.getOfficial(OFFICIAL + "/api/song/enhance/play/mv/url?id="
                + id + "&r=1080");
        JSONObject root = new JSONObject(s);
        JSONObject data = root.optJSONObject("data");
        if (data == null) return "";
        return data.optString("url", "");
    }

    private static List<ArtistItem> parseArtists(String t) throws Exception {        JSONObject root = new JSONObject(t);
        JSONArray arr = root.optJSONArray("artists");
        List<ArtistItem> list = new ArrayList<ArtistItem>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            list.add(new ArtistItem(o.optLong("id"), o.optString("name"),
                    toHttps(o.optString("img1v1Url")),
                    o.optInt("albumSize", 0), o.optInt("musicSize", 0)));
        }
        return list;
    }

    /** 歌手热门歌曲（官方 与 worker 并行竞速，先到非空者胜） */
    public static List<Song> getArtistHotSongs(final long id) throws Exception {
        return retryOnce(new java.util.concurrent.Callable<List<Song>>() {
            public List<Song> call() throws Exception {
        return race(new Src<List<Song>>() {
            public List<Song> run() throws Exception {
                String s = Http.getOfficial(OFFICIAL + "/api/artist/top/song?id=" + id + "&limit=50");
                JSONObject root = new JSONObject(s);
                JSONArray arr = root.optJSONArray("songs");
                if (arr == null) return new ArrayList<Song>();
                return parseSongs(arr);
            }
        }, new Src<List<Song>>() {
            public List<Song> run() throws Exception {
                String u = OFFICIAL + "/api/artist/top/song?id=" + id + "&limit=50";
                String t = httpGet(u);
                JSONObject root = new JSONObject(t);
                JSONArray arr = root.optJSONArray("songs");
                if (arr == null) return new ArrayList<Song>();
                return parseSongs(arr);
            }
        }, 20000);
            }
        });
    }

    /**
     * v361：歌手页兜底。先走 artist/top/song；接口失败/为空时再按歌手名搜索，
     * 保证点击歌手后至少能看到并播放真实歌曲，不再是一片空白。
     */
    public static List<Song> getArtistSongsSafe(long id, String name) throws Exception {
        List<Song> out = new ArrayList<Song>();
        if (id > 0) {
            try {
                List<Song> hot = getArtistHotSongs(id);
                if (hot != null && !hot.isEmpty()) return hot;
            } catch (Exception ignored) { }
        }
        if (name == null || name.trim().length() == 0) return out;
        List<Song> found = search(name.trim());
        java.util.HashSet<Long> ids = new java.util.HashSet<Long>();
        for (Song s : found) {
            if (s == null) continue;
            String ar = s.artist == null ? "" : s.artist;
            if (ar.contains(name.trim()) || name.trim().contains(ar)) {
                if (ids.add(s.id)) out.add(s);
            }
        }
        if (out.isEmpty() && found != null) {
            for (Song s : found) if (s != null && ids.add(s.id)) out.add(s);
        }
        return out;
    }

    /**
     * 歌单详情 -> 歌曲列表（官方直连优先）。
     * 旧版 /api/playlist/detail 会直接返回完整 tracks；新版 /api/v6/playlist/detail
     * 在未登录/风控下可能只给前 60 首或直接 -462，所以优先走旧接口，数量不足再用新版 trackIds 补齐。
     */
    public static List<Song> getPlaylistDetail(final long id) throws Exception {
        return retryOnce(new java.util.concurrent.Callable<List<Song>>() {
            public List<Song> call() throws Exception {
        List<Song> best = new ArrayList<Song>();
        int expected = -1;
        // 1) 旧版原生接口：未登录也能直接拿到完整 tracks（实测 200+ 首榜单一次返回）。
        try {
            String oldBody = Http.getOfficial(OFFICIAL + "/api/playlist/detail?id=" + id);
            JSONObject oldRoot = new JSONObject(oldBody);
            JSONObject oldPl = oldRoot.optJSONObject("result");
            if (oldPl == null) oldPl = oldRoot.optJSONObject("playlist");
            if (oldPl != null) {
                expected = oldPl.optInt("trackCount", -1);
                // 旧接口的 tracks 可能被截成 60 首，但 trackIds 仍是全量：统一按 trackIds 补齐。
                List<Song> oldList = parsePlaylistDetailSongs(oldBody);
                if (!oldList.isEmpty()) best = oldList;
            }
        } catch (Exception e) { /* 继续尝试新版 */ }
        if (playlistLooksComplete(best, expected)) return best;

        // 2) 新版接口：tracks 不完整时按 trackIds 批量 song/detail 补全。
        try {
            String s = Http.getOfficial(OFFICIAL + "/api/v6/playlist/detail?id=" + id + "&n=1000");
            List<Song> list = parsePlaylistDetailSongs(s);
            if (list.size() > best.size()) best = list;
        } catch (Exception e) { /* 回落旧接口结果或再试一次 */ }
        if (playlistLooksComplete(best, expected)) return best;
        try {
            String u = OFFICIAL + "/api/v6/playlist/detail?id=" + id;
            String t = httpGet(u);
            List<Song> list = parsePlaylistDetailSongs(t);
            if (list.size() > best.size()) best = list;
        } catch (Exception e) { /* 保留已有结果 */ }
        if (playlistLooksComplete(best, expected)) return best;

        // 3) 普通 v6 可能被风控为 -462 或把 trackCount/tracks 一起截成 60 首；
        //    走网易云网页端同款 weapi 签名接口（带 os=pc Cookie）拿完整 trackIds/tracks。
        try {
            List<Song> list = fetchPlaylistDetailWeapi(id, expected);
            if (list.size() > best.size()) best = list;
        } catch (Exception e) { /* 保留已有结果 */ }
        if (playlistLooksComplete(best, expected)) return best;
        return best;
            }
        });
    }

    /** 60 首是网易云未登录/风控接口最常见的截断值；即使 trackCount 也被写成 60 也再试一次兜底接口。 */
    private static boolean playlistLooksComplete(List<Song> list, int expected) {
        if (list == null || list.isEmpty()) return false;
        if (expected > 0) {
            if (list.size() < expected) return false;
            if (expected == 60 && list.size() == 60) return false;
            return true;
        }
        return list.size() > 60;
    }

    private static List<Song> fetchPlaylistDetailWeapi(long id, int expected) throws Exception {
        List<Song> best = new ArrayList<Song>();
        JSONObject payload = new JSONObject();
        payload.put("id", id);
        payload.put("n", 1000);
        payload.put("s", 8);
        String[] paths = {
                "/weapi/v6/playlist/detail",
                "/weapi/v3/playlist/detail",
                "/weapi/playlist/detail",
        };
        for (int i = 0; i < paths.length; i++) {
            try {
                String body = weapiPost(paths[i], payload, 20000);
                List<Song> got = parsePlaylistDetailSongs(body);
                if (got.size() > best.size()) best = got;
                boolean looksFull = expected > 0
                        ? (best.size() >= expected && !(expected == 60 && best.size() == 60))
                        : best.size() > 60;
                if (looksFull) break;
            } catch (Exception ignored) { /* 尝试下一条 weapi 路径 */ }
        }
        return best;
    }

    private static final String WEAPI_IV = "0102030405060708";
    private static final String WEAPI_FIXED_KEY = "0CoJUm6Qyw8W8jud";
    private static final String WEAPI_PUB_MOD =
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7";

    private static String weapiPost(String path, JSONObject payload, int timeoutMs) throws Exception {
        byte[] raw = payload.toString().getBytes("UTF-8");
        String first = weapiAes(raw, WEAPI_FIXED_KEY.getBytes("UTF-8"));
        String secret = weapiSecret();
        String params = weapiAes(first.getBytes("UTF-8"), secret.getBytes("UTF-8"));
        byte[] secBytes = secret.getBytes("UTF-8");
        byte[] rev = new byte[secBytes.length];
        for (int i = 0; i < secBytes.length; i++) rev[i] = secBytes[secBytes.length - 1 - i];
        BigInteger enc = new BigInteger(1, rev).modPow(
                new BigInteger("010001", 16), new BigInteger(WEAPI_PUB_MOD, 16));
        String encSecKey = enc.toString(16);
        while (encSecKey.length() < 256) encSecKey = "0" + encSecKey;
        String form = "params=" + URLEncoder.encode(params, "UTF-8")
                + "&encSecKey=" + URLEncoder.encode(encSecKey, "UTF-8");
        return Http.postOfficialWeapi(OFFICIAL + path, form, timeoutMs);
    }

    private static String weapiSecret() {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 16; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }

    private static String weapiAes(byte[] data, byte[] key) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(key, "AES"),
                new IvParameterSpec(WEAPI_IV.getBytes("UTF-8")));
        return android.util.Base64.encodeToString(cipher.doFinal(data), android.util.Base64.NO_WRAP);
    }

    private static List<Song> parsePlaylistDetailSongs(String t) throws Exception {
        JSONObject root = new JSONObject(t);
        JSONObject pl = root.optJSONObject("playlist");
        if (pl == null) pl = root.optJSONObject("result");
        if (pl == null) return new ArrayList<Song>();
        JSONArray tracks = pl.optJSONArray("tracks");
        List<Song> base = tracks == null ? new ArrayList<Song>() : parseSongs(tracks);
        JSONArray trackIds = pl.optJSONArray("trackIds");
        if (trackIds == null || trackIds.length() == 0) return base;

        // playlist/detail 的 tracks 可能只给前 10/60 首，完整曲目顺序在 trackIds。
        LinkedHashSet<Long> order = new LinkedHashSet<Long>();
        for (int i = 0; i < trackIds.length(); i++) {
            JSONObject o = trackIds.optJSONObject(i);
            long id = o == null ? 0 : o.optLong("id");
            if (id != 0) order.add(id);
        }
        if (order.isEmpty()) return base;

        Map<Long, Song> known = new LinkedHashMap<Long, Song>();
        for (Song s : base) {
            if (s != null && s.id != 0) known.put(s.id, s);
        }
        List<Long> missing = new ArrayList<Long>();
        for (Long id : order) {
            if (!known.containsKey(id)) missing.add(id);
        }
        // 每批 100 首，POST 表单不会撞 URL 长度；失败批次只影响该批。
        for (int i = 0; i < missing.size(); i += 100) {
            int end = Math.min(missing.size(), i + 100);
            try {
                List<Song> got = fetchSongDetails(missing.subList(i, end));
                for (Song s : got) {
                    if (s != null && s.id != 0 && !known.containsKey(s.id)) known.put(s.id, s);
                }
            } catch (Throwable ignored) { }
        }

        List<Song> out = new ArrayList<Song>();
        for (Long id : order) {
            Song s = known.get(id);
            if (s != null && s.name != null && s.name.trim().length() > 0) out.add(s);
        }
        // trackIds 全部取不到时退回 tracks，避免空白。
        return out.isEmpty() ? base : out;
    }

    /** v2.10.15：按歌曲 id 批量取详情，供完整歌单导入。 */
    private static List<Song> fetchSongDetails(List<Long> ids) throws Exception {
        if (ids == null || ids.isEmpty()) return new ArrayList<Song>();
        StringBuilder c = new StringBuilder("[");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) c.append(',');
            c.append("{\"id\":").append(ids.get(i)).append('}');
        }
        c.append(']');
        String form = "c=" + URLEncoder.encode(c.toString(), "UTF-8");
        String body = null;
        try {
            body = Http.postOfficialFast(OFFICIAL + "/api/v3/song/detail", form, 12000);
        } catch (Throwable ignored) { }
        if (body == null || body.trim().length() == 0 || body.trim().startsWith("<")) {
            body = Http.postOfficial(OFFICIAL + "/api/v3/song/detail", form);
        }
        JSONObject root = new JSONObject(body);
        JSONArray songs = root.optJSONArray("songs");
        return songs == null ? new ArrayList<Song>() : parseSongs(songs);
    }

    /** 推荐电台列表（v124：官方单分类快速请求，弱车机不再 9 分类串行竞速） */
    public static List<CatalogItem> getDjRecommend(final int limit) throws Exception {
        return retryOnce(new java.util.concurrent.Callable<List<CatalogItem>>() {
            public List<CatalogItem> call() throws Exception {
        return getDjRecommendOnce(limit);
            }
        });
    }
    private static List<CatalogItem> getDjRecommendOnce(final int limit) throws Exception {
        List<CatalogItem> all = null;
        String[] cates = {"3", "2", "1"};
        for (String c : cates) {
            try {
                String s = Http.getOfficial(OFFICIAL + "/api/djradio/hot?cateId=" + c + "&limit=" + Math.max(12, limit));
                JSONObject root = new JSONObject(s);
                JSONArray arr = root.optJSONArray("djRadios");
                if (arr != null && arr.length() > 0) {
                    List<CatalogItem> one = new ArrayList<CatalogItem>();
                    for (int i = 0; i < arr.length() && one.size() < limit; i++) {
                        JSONObject o = arr.getJSONObject(i);
                        String desc = "";
                        JSONObject dj = o.optJSONObject("dj");
                        if (dj != null) desc = dj.optString("nickname", "");
                        int pc = o.optInt("programCount", 0);
                        if (desc.length() == 0) desc = pc + " 期";
                        else desc = desc + " · " + pc + " 期";
                        one.add(new CatalogItem(o.optLong("id"),
                                o.optString("name"), desc, toHttps(o.optString("picUrl")), 2));
                    }
                    if (one.size() > 0) { all = one; break; }
                }
            } catch (Exception e) { }
        }
        if (all != null && all.size() > 0) return all;
        // worker 兜底
        try {
            String u = OFFICIAL + "/api/dj/recommend?type=1&limit=" + limit;
            String t = httpGet(u);
            JSONObject root = new JSONObject(t);
            JSONArray arr = root.optJSONArray("djRadios");
            if (arr == null) return new ArrayList<CatalogItem>();
            List<CatalogItem> list = new ArrayList<CatalogItem>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String desc = "";
                JSONObject dj = o.optJSONObject("dj");
                if (dj != null) desc = dj.optString("nickname", "");
                int pc = o.optInt("programCount", 0);
                if (desc.length() == 0) desc = pc + " 期";
                else desc = desc + " · " + pc + " 期";
                list.add(new CatalogItem(o.optLong("id"),
                        o.optString("name"), desc, toHttps(o.optString("picUrl")), 2));
            }
            return list;
        } catch (Exception e) {
            return new ArrayList<CatalogItem>();
        }
    }

    /** 电台节目 -> 歌曲列表（官方 dj/program/byradio 与 worker 并行竞速，先到非空者胜，取 mainSong） */
    public static List<Song> getDjPrograms(final long rid, final int limit) throws Exception {
        return retryOnce(new java.util.concurrent.Callable<List<Song>>() {
            public List<Song> call() throws Exception {
        return race(new Src<List<Song>>() {
            public List<Song> run() throws Exception {
                String s = Http.getOfficial(OFFICIAL + "/api/dj/program/byradio?radioId=" + rid + "&limit=" + limit);
                JSONObject root = new JSONObject(s);
                JSONArray arr = root.optJSONArray("programs");
                List<Song> list = new ArrayList<Song>();
                if (arr == null || arr.length() == 0) return list;
                JSONArray songs = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject p = arr.getJSONObject(i);
                    JSONObject ms = p.optJSONObject("mainSong");
                    if (ms != null) songs.put(ms);
                }
                return parseSongs(songs);
            }
        }, new Src<List<Song>>() {
            public List<Song> run() throws Exception {
                String u = OFFICIAL + "/api/dj/program?rid=" + rid + "&limit=" + limit;
                String t = httpGet(u);
                JSONObject root = new JSONObject(t);
                JSONArray arr = root.optJSONArray("programs");
                List<Song> list = new ArrayList<Song>();
                if (arr == null) return list;
                JSONArray songs = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject p = arr.getJSONObject(i);
                    JSONObject ms = p.optJSONObject("mainSong");
                    if (ms != null) songs.put(ms);
                }
                return parseSongs(songs);
            }
        }, 20000);
            }
        });
    }

    /** 统一解析歌曲数组（兼容官方原生与规范化结构：ar/artists、al/album、dt/duration） */
    private static List<Song> parseSongs(JSONArray songs) {
        List<Song> list = new ArrayList<Song>();
        for (int i = 0; i < songs.length(); i++) {
            JSONObject o = songs.optJSONObject(i);
            if (o == null) continue;
            Song s = new Song();
            s.id = o.optLong("id");
            s.name = o.optString("name");

            JSONArray ar = o.optJSONArray("ar");
            if (ar == null) ar = o.optJSONArray("artists");
            StringBuilder art = new StringBuilder();
            if (ar != null) {
                for (int j = 0; j < ar.length(); j++) {
                    if (j > 0) art.append("、");
                    JSONObject ao = ar.optJSONObject(j);
                    if (ao != null) art.append(ao.optString("name"));
                }
            }
            s.artist = art.toString();

            JSONObject al = o.optJSONObject("al");
            if (al == null) al = o.optJSONObject("album");
            if (al != null) {
                s.album = al.optString("name");
                s.picUrl = toHttps(hiresPic(al.optString("picUrl")));
            }
            s.durationMs = o.optLong("dt");
            if (s.durationMs == 0) s.durationMs = o.optLong("duration");
            if (o.optInt("fee", 0) != 0) s.vip = true;
            JSONObject priv = o.optJSONObject("privilege");
            if (priv != null && priv.optInt("fee", 0) != 0) s.vip = true;
            if (s.id != 0) list.add(s);
        }
        return list;
    }

    /** v274：网易封面默认给 200x200，大播放页圆盘里放大后必然糊；统一提到 800x800 */
    private static String hiresPic(String u) {
        if (u == null || u.length() == 0) return u;
        try {
            if (u.contains("param=")) {
                return u.replaceAll("param=[0-9]+y[0-9]+", "param=800y800");
            }
            return u + (u.contains("?") ? "&" : "?") + "param=800y800";
        } catch (Throwable t) {
            return u;
        }
    }

    /** 封面 http -> https（Android 原生禁明文 http） */
    private static String toHttps(String u) {
        if (u == null) return "";
        if (u.startsWith("http://")) return "https://" + u.substring(7);
        return u;
    }

    /** 取播放地址：按 Song.source 走对应官方接口，失败才跨源匹配（不做任何解灰） */
    public static String getPlayUrl(Song song, int levelIdx) throws Exception {
        return SourceHub.play(song, levelIdx);
    }

    /** 兼容只传网易云 id 的旧调用 */
    public static String getPlayUrl(long id, int levelIdx) throws Exception {
        Song s = new Song();
        s.source = "netease";
        s.id = id;
        s.sid = String.valueOf(id);
        return SourceHub.play(s, levelIdx);
    }

    public static String getPlayUrl(long id) throws Exception {
        return getPlayUrl(id, 0);
    }

    /** 取带时间轴的歌词（按音源走官方接口，含翻译，如有） */
    public static List<Lyric> getLyricLines(Song song) {
        String[] raw = SourceHub.lyric(song);
        return buildLyric(raw[0], raw[1]);
    }

    public static List<Lyric> getLyricLines(long id) {
        Song s = new Song();
        s.source = "netease";
        s.id = id;
        s.sid = String.valueOf(id);
        return getLyricLines(s);
    }

    private static List<Lyric> buildLyric(String lrcText, String transText) {
        List<Lyric> empty = new ArrayList<Lyric>();
        try {
            List<Lyric> lines = parseLrc(lrcText);
            if (lines.size() == 0) return empty;
            List<Lyric> trans = parseLrc(transText);
            if (trans.size() > 0) {
                boolean[] used = new boolean[trans.size()];
                for (int i = 0; i < lines.size(); i++) {
                    Lyric L = lines.get(i);
                    for (int k = 0; k < trans.size(); k++) {
                        if (!used[k] && Math.abs(trans.get(k).time - L.time) <= 600) {
                            L.trans = trans.get(k).text;
                            used[k] = true;
                            break;
                        }
                    }
                }
            }
            return lines;
        } catch (Exception e) {
            return empty;
        }
    }

    /** 解析 LRC 文本（过滤 作词/作曲/编曲/制作 等元信息行） */
    private static List<Lyric> parseLrc(String raw) {
        List<Lyric> list = new ArrayList<Lyric>();
        if (raw == null || raw.length() == 0) return list;
        String[] rows = raw.split("\n");
        for (String row : rows) {
            List<Long> ts = new ArrayList<Long>();
            int pos = 0;
            while (true) {
                int lb = row.indexOf('[', pos);
                if (lb < 0) break;
                int rb = row.indexOf(']', lb);
                if (rb < 0) break;
                Long ms = parseTag(row.substring(lb + 1, rb));
                if (ms != null) ts.add(ms);
                pos = rb + 1;
            }
            if (ts.isEmpty()) continue;
            String text = row.substring(pos).trim();
            if (text.length() == 0) text = "\u266A";
            if (isMetaLine(text)) continue;
            for (int i = 0; i < ts.size(); i++) {
                list.add(new Lyric(ts.get(i), text));
            }
        }
        Collections.sort(list, new Comparator<Lyric>() {
            public int compare(Lyric a, Lyric b) {
                return a.time < b.time ? -1 : (a.time > b.time ? 1 : 0);
            }
        });
        return list;
    }

    /** 判断是否歌词元信息行（作词/作曲/编曲/制作 等，不显示） */
    private static boolean isMetaLine(String t) {
        if (t == null) return false;
        if (t.indexOf('：') < 0 && t.indexOf(':') < 0) return false;
        String[] keys = {"作词", "作曲", "编曲", "制作", "录音", "混音", "监制",
                "企划", "出品", "发行", "和声", "配唱", "文案", "OP", "SP"};
        for (String k : keys) {
            if (t.startsWith(k)) return true;
        }
        return false;
    }

    private static Long parseTag(String tag) {
        try {
            int c1 = tag.indexOf(':');
            if (c1 < 0) return null;
            int mm = Integer.parseInt(tag.substring(0, c1).trim());
            double ss = Double.parseDouble(tag.substring(c1 + 1).trim());
            return (long) (mm * 60000 + ss * 1000);
        } catch (Exception e) {
            return null;
        }
    }
}
