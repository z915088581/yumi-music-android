package yumi.music;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

import yumi.music.model.Song;
import yumi.music.model.SongKey;

/**
 * 官方音源网关（App 内置版）。
 *
 * 只走五个平台的官方公开接口，不包含任何 SPlayer 中转 / UnblockNeteaseMusic 解灰逻辑。
 * 设置里填了「自填接口」时优先走自建服务（与 Web / Windows 同一套 /api 协议），
 * 这样 Android 也能拿到五源聚合搜索与汽水搜索结果。
 */
public class SourceHub {

    public static final int SRC_AUTO = 0;
    public static final int SRC_NETEASE = 1;
    public static final int SRC_KUGOU = 2;
    public static final int SRC_KUWO = 3;
    public static final int SRC_QQ = 4;
    public static final int SRC_SODA = 5;
    public static final int SRC_CUSTOM = 6;

    public static final String[] NAMES = {"自动", "网易云", "酷狗", "酷我", "QQ音乐", "汽水音乐", "自填接口"};
    public static final String[] IDS = {"auto", "netease", "kugou", "kuwo", "qq", "soda", "custom"};

    private static final String OFFICIAL = "https://music.163.com";
    private static final String KUWO_SEARCH = "https://search.kuwo.cn/r.s";
    private static final String KUWO_PLAY = "https://antiserver.kuwo.cn/anti.s";
    private static final String KUGOU_SEARCH = "https://songsearch.kugou.com/song_search_v2";
    private static final String QQ_SEARCH = "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp";
    private static final String QQ_MUSICU = "https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String SODA_SEO = "https://beta-luna.douyin.com/luna/h5/seo_track";

    private static final String UA_REF_KUWO = "https://www.kuwo.cn/";
    private static final String UA_REF_KUGOU = "https://www.kugou.com/";
    private static final String UA_REF_QQ = "https://y.qq.com/";
    private static final String UA_REF_SODA = "https://www.qishui.com/";

    private static final Pattern SPAM = Pattern.compile(
            "原唱|翻唱|女声|男声|钢琴版|dj版|伴奏|ktv|铃声|片段|cover|翻自|remix|抖音|慢摇|车载",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");

    private static volatile int pref = SRC_AUTO;

    public static void setPref(int p) {
        if (p < 0 || p > SRC_CUSTOM) p = SRC_AUTO;
        pref = p;
    }

    public static int getPref() {
        return pref;
    }

    public static void setCustomBase(String base) {
        Transport.setGateway(base);
    }

    public static String getCustomBase() {
        return Transport.gateway();
    }

    public static boolean hasCustom() {
        return !getCustomBase().isEmpty();
    }

    public static String sourceId(int p) {
        if (p < 0 || p >= IDS.length) return "all";
        return p == SRC_AUTO || p == SRC_CUSTOM ? "all" : IDS[p];
    }

    // ===================== 搜索 =====================

    public static List<Song> search(String keyword) throws Exception {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.length() == 0) return new ArrayList<Song>();

        if (pref == SRC_SODA) {
            Song s = resolveSoda(kw);
            List<Song> one = new ArrayList<Song>();
            one.add(s);
            return one;
        }

        if (hasCustom()) {
            List<Song> list = customSearch(kw, sourceId(pref));
            if (list.size() > 0) return list;
            if (pref == SRC_CUSTOM) throw new Exception("自填接口没有返回结果，请检查服务地址");
        } else if (pref == SRC_CUSTOM) {
            throw new Exception("还没有填写自填接口地址");
        }

        if (pref == SRC_AUTO) return autoSearch(kw);
        return searchSource(pref, kw);
    }

    private static List<Song> autoSearch(final String kw) {
        // 五源并发，最多等 7 秒；先返回已到的源，别让最慢的站点把整页拖住。
        List<Callable<List<Song>>> tasks = new ArrayList<Callable<List<Song>>>();
        int[] order = {SRC_NETEASE, SRC_KUWO, SRC_QQ, SRC_KUGOU};
        for (int i = 0; i < order.length; i++) {
            final int src = order[i];
            tasks.add(new Callable<List<Song>>() {
                public List<Song> call() {
                    try {
                        return searchSource(src, kw);
                    } catch (Throwable t) {
                        return new ArrayList<Song>();
                    }
                }
            });
        }
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        List<List<Song>> parts = new ArrayList<List<Song>>();
        List<Future<List<Song>>> futures;
        try {
            futures = pool.invokeAll(tasks, 7, TimeUnit.SECONDS);
        } catch (Throwable t) {
            futures = new ArrayList<Future<List<Song>>>();
        }
        for (int i = 0; i < futures.size(); i++) {
            try {
                Future<List<Song>> f = futures.get(i);
                parts.add(f.isCancelled() ? new ArrayList<Song>() : f.get());
            } catch (Throwable t) {
                parts.add(new ArrayList<Song>());
            }
        }
        pool.shutdownNow();

        // 轮询交错，避免网易云把整屏刷满
        List<Song> out = new ArrayList<Song>();
        Set<String> seen = new HashSet<String>();
        int max = 0;
        for (int i = 0; i < parts.size(); i++) max = Math.max(max, parts.get(i).size());
        for (int i = 0; i < max && out.size() < 40; i++) {
            for (int p = 0; p < parts.size(); p++) {
                List<Song> list = parts.get(p);
                if (i >= list.size()) continue;
                Song s = list.get(i);
                String key = SongKey.identity(s);
                if (key.length() == 0) key = norm(s.name) + "|" + norm(s.artist);
                if (seen.add(key)) out.add(s);
                if (out.size() >= 40) break;
            }
        }
        return out;
    }

    public static List<Song> searchSource(int src, String kw) throws Exception {
        if (src == SRC_NETEASE) return searchNetease(kw, 1, 24);
        if (src == SRC_KUGOU) return searchKugou(kw, 1, 24);
        if (src == SRC_KUWO) return searchKuwo(kw, 1, 24);
        if (src == SRC_QQ) return searchQQ(kw, 1, 24);
        if (src == SRC_SODA) {
            List<Song> one = new ArrayList<Song>();
            one.add(resolveSoda(kw));
            return one;
        }
        return new ArrayList<Song>();
    }

    private static List<Song> searchNetease(String kw, int page, int limit) throws Exception {
        String url = OFFICIAL + "/api/cloudsearch/pc?s=" + enc(kw) + "&type=1&offset="
                + ((page - 1) * limit) + "&limit=" + limit;
        List<Song> list = new ArrayList<Song>();
        try {
            JSONObject root = new JSONObject(Http.getOfficialFast(url, 8000));
            JSONObject result = root.optJSONObject("result");
            JSONArray songs = result == null ? null : result.optJSONArray("songs");
            if (songs != null) {
                for (int i = 0; i < songs.length(); i++) {
                    Song s = parseNeteaseSong(songs.optJSONObject(i));
                    if (s != null && s.name.length() > 0) list.add(s);
                }
            }
        } catch (Exception e) {
            // 回落到老搜索接口
        }
        if (list.size() == 0) {
            try {
                JSONObject root = new JSONObject(Http.getOfficialFast(
                        OFFICIAL + "/api/search/get?s=" + enc(kw) + "&type=1&limit=30", 8000));
                JSONObject result = root.optJSONObject("result");
                JSONArray songs = result == null ? null : result.optJSONArray("songs");
                if (songs != null) {
                    for (int i = 0; i < songs.length(); i++) {
                        Song s = parseNeteaseSong(songs.optJSONObject(i));
                        if (s != null && s.name.length() > 0) list.add(s);
                    }
                }
            } catch (Exception e) {
                // 完全失败返回空
            }
        }
        return filterSpam(kw, list);
    }

    private static Song parseNeteaseSong(JSONObject o) {
        if (o == null) return null;
        Song s = new Song();
        s.source = "netease";
        s.id = o.optLong("id", 0);
        s.sid = String.valueOf(s.id);
        s.name = clean(o.optString("name", ""));
        JSONArray ar = o.optJSONArray("ar");
        if (ar == null) ar = o.optJSONArray("artists");
        if (ar != null) s.artist = joinNames(ar);
        JSONObject al = o.optJSONObject("al");
        if (al == null) al = o.optJSONObject("album");
        if (al != null) {
            s.album = clean(al.optString("name", ""));
            s.picUrl = al.optString("picUrl", "");
        }
        long dt = o.optLong("dt", 0);
        if (dt <= 0) dt = o.optLong("duration", 0);
        s.durationMs = dt;
        s.vip = neteaseVip(o);
        return s;
    }

    /** 网易云 fee：0 免费，1 VIP，4 付费专辑，8 低音质免费/高音质 VIP；都按 VIP 优先走洛雪。 */
    private static boolean neteaseVip(JSONObject o) {
        if (o == null) return false;
        if (o.optInt("fee", 0) != 0) return true;
        JSONObject priv = o.optJSONObject("privilege");
        return priv != null && priv.optInt("fee", 0) != 0;
    }

    private static List<Song> searchKuwo(String kw, int page, int limit) throws Exception {
        String url = KUWO_SEARCH + "?all=" + enc(kw) + "&ft=music&itemset=web_2013&client=kt"
                + "&pn=" + Math.max(0, page - 1) + "&rn=" + limit + "&rformat=json&encoding=utf8";
        String body = Http.getFastWithReferer(url, UA_REF_KUWO, 8000);
        return filterSpam(kw, parseKuwo(body));
    }

    /** 酷我老接口是单引号伪 JSON，按对象层级扫描 + 字段正则解析 */
    private static List<Song> parseKuwo(String text) {
        List<Song> list = new ArrayList<Song>();
        if (text == null) return list;
        String key = "'abslist':[";
        int start = text.indexOf(key);
        if (start < 0) return list;
        int i = start + key.length();
        int depth = 0;
        int objStart = -1;
        boolean inQuote = false;
        List<String> chunks = new ArrayList<String>();
        for (; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuote) {
                if (ch == '\\') i++;
                else if (ch == '\'') inQuote = false;
                continue;
            }
            if (ch == '\'') {
                inQuote = true;
            } else if (ch == '{') {
                if (depth == 0) objStart = i;
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0 && objStart >= 0) {
                    chunks.add(text.substring(objStart, i + 1));
                    objStart = -1;
                }
            } else if (ch == ']' && depth == 0) {
                break;
            }
        }
        for (int k = 0; k < chunks.size(); k++) {
            Song s = parseKuwoItem(chunks.get(k));
            if (s != null && s.sid.length() > 0) list.add(s);
        }
        return list;
    }

    private static final Pattern KUWO_FIELD =
            Pattern.compile("'([A-Za-z0-9_]+)':'((?:\\\\.|[^'])*)'");

    private static Song parseKuwoItem(String chunk) {
        java.util.HashMap<String, String> f = new java.util.HashMap<String, String>();
        Matcher m = KUWO_FIELD.matcher(chunk);
        while (m.find()) f.put(m.group(1), unescape(m.group(2)));
        String rid = f.get("DC_TARGETID");
        if (rid == null || rid.length() == 0) {
            rid = f.get("MUSICRID");
            if (rid != null) rid = rid.replaceFirst("MUSIC_", "");
        }
        if (rid == null || rid.length() == 0) return null;
        Song s = new Song();
        s.source = "kuwo";
        s.sid = rid;
        s.id = stableId("kuwo", rid);
        String name = f.get("SONGNAME");
        if (name == null) name = f.get("NAME");
        s.name = clean(name == null ? "" : name);
        s.artist = clean(f.get("ARTIST") == null ? "" : f.get("ARTIST"));
        s.album = clean(f.get("ALBUM") == null ? "" : f.get("ALBUM"));
        String dur = f.get("DURATION");
        try {
            s.durationMs = (long) (Double.parseDouble(dur == null ? "0" : dur) * 1000);
        } catch (Exception e) {
            s.durationMs = 0;
        }
        String pic = f.get("PICPATH");
        if (pic != null) s.picUrl = pic.replace("{size}", "300");
        s.vip = posInt(f.get("PAY")) > 0 || posInt(f.get("IS_POINT")) > 0;
        return s;
    }

    private static int posInt(String v) {
        if (v == null) return 0;
        try {
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static List<Song> searchKugou(String kw, int page, int limit) throws Exception {
        String url = KUGOU_SEARCH + "?keyword=" + enc(kw) + "&page=" + page + "&pagesize=" + limit
                + "&platform=WebFilter&tag=em&filter=2&iscorrection=1&privilege_filter=0";
        JSONObject root = new JSONObject(Http.getFastWithReferer(url, UA_REF_KUGOU, 8000));
        JSONObject data = root.optJSONObject("data");
        JSONArray lists = data == null ? null : data.optJSONArray("lists");
        List<Song> out = new ArrayList<Song>();
        if (lists != null) {
            for (int i = 0; i < lists.length(); i++) {
                JSONObject o = lists.optJSONObject(i);
                if (o == null) continue;
                String hash = firstNonEmpty(o.optString("SQFileHash"), o.optString("HQFileHash"),
                        o.optString("ResFileHash"), o.optString("FileHash"));
                if (hash.length() == 0) continue;
                Song s = new Song();
                s.source = "kugou";
                s.sid = hash;
                s.id = stableId("kugou", hash);
                s.name = clean(o.optString("SongName", ""));
                s.artist = clean(o.optString("SingerName", ""));
                s.album = clean(o.optString("AlbumName", ""));
                s.durationMs = o.optLong("Duration", 0) * 1000;
                s.picUrl = o.optString("Image", "").replace("{size}", "300");
                s.vip = o.optInt("Privilege", 0) > 0
                        || o.optInt("PayType", 0) > 0 || o.optInt("Price", 0) > 0;
                out.add(s);
            }
        }
        return filterSpam(kw, out);
    }

    private static List<Song> searchQQ(String kw, int page, int limit) throws Exception {
        String url = QQ_SEARCH + "?w=" + enc(kw) + "&format=json&n=" + limit + "&p=" + page
                + "&catZhida=1&remoteplace=txt.yqq.center";
        JSONObject root = new JSONObject(Http.getFastWithReferer(url, UA_REF_QQ, 8000));
        JSONObject data = root.optJSONObject("data");
        JSONObject song = data == null ? null : data.optJSONObject("song");
        JSONArray lists = song == null ? null : song.optJSONArray("list");
        List<Song> out = new ArrayList<Song>();
        if (lists != null) {
            for (int i = 0; i < lists.length(); i++) {
                JSONObject o = lists.optJSONObject(i);
                if (o == null) continue;
                String mid = o.optString("songmid", "");
                if (mid.length() == 0) continue;
                Song s = new Song();
                s.source = "qq";
                s.sid = mid;
                s.id = stableId("qq", mid);
                s.name = clean(o.optString("songname", ""));
                s.artist = joinNames(o.optJSONArray("singer"));
                s.album = clean(o.optString("albumname", ""));
                s.durationMs = o.optLong("interval", 0) * 1000;
                String albumMid = o.optString("albummid", "");
                if (albumMid.length() > 0) {
                    s.picUrl = "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                }
                s.vip = qqVip(o);
                out.add(s);
            }
        }
        return filterSpam(kw, out);
    }

    /** QQ 搜索返回的 pay/fee 付费标记，用于决定是否优先洛雪音源。 */
    private static boolean qqVip(JSONObject o) {
        if (o == null) return false;
        if (o.optInt("fee", 0) > 0) return true;
        Object pay = o.opt("pay");
        if (pay instanceof JSONObject) {
            JSONObject p = (JSONObject) pay;
            return p.optInt("pay_play", 0) > 0 || p.optInt("pay_down", 0) > 0
                    || p.optInt("pay_month", 0) > 0 || p.optInt("price_track", 0) > 0;
        }
        if (pay instanceof Number) return ((Number) pay).intValue() > 0;
        return false;
    }

    // ===================== 取播放地址 =====================

    public static String play(Song song, int levelIdx) throws Exception {
        if (song == null) throw new Exception("无效歌曲");
        String quality = levelName(levelIdx);

        if (hasCustom()) {
            String url = customPlay(song, quality);
            if (url != null && url.length() > 0) return url;
            if (pref == SRC_CUSTOM) throw new Exception("自填接口没有返回播放地址");
        }

        // VIP/付费曲目优先走洛雪音源，避免官方接口先返回试听片段或逐个音质超时。
        if (song.vip) {
            try {
                String lxUrl = LxMusicSource.resolve(song, quality);
                if (lxUrl != null && lxUrl.length() > 0) return lxUrl;
            } catch (Throwable ignored) {
            }
        }

        Exception first = null;
        try {
            String url = directPlay(song, levelIdx);
            if (url != null && url.length() > 0) return url;
        } catch (Exception e) {
            first = e;
        }

        // 非 VIP 优先官方；官方直链拿不到时，再用洛雪音源兜底。VIP 已在前面优先尝试过。
        if (!song.vip) {
            try {
                String lxUrl = LxMusicSource.resolve(song, quality);
                if (lxUrl != null && lxUrl.length() > 0) return lxUrl;
            } catch (Throwable ignored) {
            }
        }

        // 跨源回退先走酷我：一次搜索就能拿到可播地址，VIP 不必先等站点中继超时。
        Song matched = match(song);
        if (matched != null) {
            try {
                String url = directPlay(matched, levelIdx);
                if (url != null && url.length() > 0) return url;
            } catch (Exception e) {
                // 继续走站点解灰
            }
        }

        throw new Exception(first != null ? first.getMessage() : "该曲目在官方接口没有可用地址（可能为付费/版权受限）");
    }

    private static String directPlay(Song s, int levelIdx) throws Exception {
        if ("netease".equals(s.source)) return playNetease(s.playId(), levelIdx);
        if ("kuwo".equals(s.source)) return playKuwo(s.playId());
        if ("kugou".equals(s.source)) return playKugou(s.playId());
        if ("qq".equals(s.source)) return playQQ(s.playId());
        if ("soda".equals(s.source)) return playSoda(s.playId());
        return "";
    }

    private static String playNetease(String id, int levelIdx) throws Exception {
        String[] levels = {"exhigh", "high", "medium", "low"};
        String[] brs = {"320000", "192000", "128000", "64000"};
        int li = Math.max(0, Math.min(3, levelIdx));
        String url = OFFICIAL + "/api/song/enhance/player/url?ids=%5B" + id + "%5D&br=" + brs[li];
        JSONObject root = new JSONObject(Http.getOfficialFast(url, 8000));
        JSONArray data = root.optJSONArray("data");
        if (data == null || data.length() == 0) throw new Exception("网易云未返回播放地址");
        JSONObject o = data.optJSONObject(0);
        String u = o.optString("url", "");
        if (u.length() == 0) throw new Exception("网易云该曲目不可用（可能为 VIP/版权受限）");
        if (o.opt("freeTrialInfo") != null && !o.isNull("freeTrialInfo")) {
            throw new Exception("网易云仅返回试听片段，请前往官方客户端收听");
        }
        if (o.optInt("fee", 0) == 1 && o.optInt("payed", 0) == 0) {
            throw new Exception("网易云 VIP 曲目未返回完整地址");
        }
        return prefUrl(u);
    }

    private static String playKuwo(String rid) throws Exception {
        String url = KUWO_PLAY + "?type=convert_url&format=mp3&rid=MUSIC_"
                + rid.replace("MUSIC_", "") + "&response=url";
        String text = Http.getFastWithReferer(url, UA_REF_KUWO, 8000).trim();
        if (!text.startsWith("http")) throw new Exception("酷我应该曲目不可用（可能为付费曲目）");
        return prefUrl(text.split("\n")[0].trim());
    }

    private static String playKugou(String hash) throws Exception {
        String url = "https://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash="
                + enc(hash.toUpperCase());
        JSONObject root = new JSONObject(Http.getFastWithReferer(url, "https://m.kugou.com/", 8000));
        String u = root.optString("url", "");
        if (u.length() == 0) throw new Exception("酷狗该曲目不可用（可能为付费曲目）");
        return prefUrl(u);
    }

    private static String playQQ(String mid) throws Exception {
        String[] prefixes = {"M500", "M800", "C400"};
        for (int i = 0; i < prefixes.length; i++) {
            String filename = prefixes[i] + mid + (i == 2 ? ".m4a" : ".mp3");
            try {
                String u = qqVkey(filename, mid);
                if (u.length() > 0) return prefUrl(u);
            } catch (Exception e) {
                // 换下一档
            }
        }
        throw new Exception("QQ 音乐该曲目不可用（可能需要绿钻或数字专辑）");
    }

    private static String qqVkey(String filename, String mid) throws Exception {
        JSONObject body = new JSONObject();
        JSONObject req0 = new JSONObject();
        req0.put("module", "vkey.GetVkeyServer");
        req0.put("method", "CgiGetVkey");
        JSONObject param = new JSONObject();
        param.put("filename", new JSONArray().put(filename));
        param.put("guid", "10000");
        param.put("songmid", new JSONArray().put(mid));
        param.put("songtype", new JSONArray().put(0));
        param.put("uin", "0");
        param.put("loginflag", 1);
        param.put("platform", "20");
        req0.put("param", param);
        body.put("req_0", req0);
        JSONObject comm = new JSONObject();
        comm.put("uin", 0);
        comm.put("format", "json");
        comm.put("ct", 24);
        comm.put("cv", 0);
        body.put("comm", comm);

        JSONObject root = new JSONObject(Http.postFastJson(QQ_MUSICU, body.toString(), UA_REF_QQ, 8000));
        JSONObject data = root.optJSONObject("req_0");
        JSONObject d = data == null ? null : data.optJSONObject("data");
        JSONArray info = d == null ? null : d.optJSONArray("midurlinfo");
        if (info == null || info.length() == 0) return "";
        JSONObject first = info.optJSONObject(0);
        String purl = first == null ? "" : first.optString("purl", "");
        if (purl.length() == 0) return "";
        if (first.optInt("fee", 0) == 1 && first.optInt("pay", 0) == 0) return "";
        JSONArray sip = d.optJSONArray("sip");
        String base = "https://aqqmusic.tc.qq.com/";
        if (sip != null) {
            for (int i = 0; i < sip.length(); i++) {
                String b = sip.optString(i, "");
                if (b.startsWith("http")) {
                    base = b;
                    break;
                }
            }
        }
        return base + purl;
    }

    // ===================== 汽水 =====================

    public static Song resolveSoda(String input) throws Exception {
        String text = input == null ? "" : input.trim();
        String id = "";
        Matcher m = Pattern.compile("(?:track_id=|/track/)(\\d{10,})").matcher(text);
        if (m.find()) id = m.group(1);
        else if (text.matches("\\d{10,}")) id = text;
        else if (text.startsWith("http")) {
            String html = Http.getFastWithReferer(text, UA_REF_SODA, 8000);
            Matcher m2 = Pattern.compile("(?:track_id=|/track/)(\\d{10,})").matcher(html);
            if (m2.find()) id = m2.group(1);
        }
        if (id.length() == 0) throw new Exception("没能从链接里识别出汽水曲目 ID");
        return sodaTrack(id);
    }

    private static JSONObject seoTrack(String id) throws Exception {
        String url = SODA_SEO + "?track_id=" + enc(id) + "&device_platform=web";
        JSONObject root = new JSONObject(Http.getFastWithReferer(url, UA_REF_SODA, 8000));
        JSONObject seo = root.optJSONObject("seo_track");
        JSONObject track = seo == null ? null : seo.optJSONObject("track");
        if (track == null || track.optString("id", "").length() == 0) {
            throw new Exception("未找到该汽水音乐曲目");
        }
        return root;
    }

    private static Song sodaTrack(String id) throws Exception {
        JSONObject root = seoTrack(id);
        JSONObject t = root.optJSONObject("seo_track").optJSONObject("track");
        Song s = new Song();
        s.source = "soda";
        s.sid = id;
        s.id = stableId("soda", id);
        s.name = clean(t.optString("name", "汽水音乐曲目"));
        JSONArray artists = t.optJSONArray("artists");
        if (artists != null) s.artist = joinNames(artists);
        JSONObject album = t.optJSONObject("album");
        if (album != null) {
            s.album = clean(album.optString("name", ""));
            JSONObject cover = album.optJSONObject("url_cover");
            if (cover != null) {
                JSONArray urls = cover.optJSONArray("urls");
                if (urls != null && urls.length() > 0) {
                    String c = urls.optString(0, "");
                    String uri = cover.optString("uri", "");
                    if (c.length() > 0 && uri.length() > 0 && !c.contains(uri)) c += uri;
                    if (c.length() > 0 && !c.contains("~")) c += "~c5_300x300.jpg";
                    s.picUrl = c;
                }
            }
        }
        long dur = t.optLong("duration", 0);
        if (dur > 0 && dur < 1000) dur *= 1000; // 秒
        s.durationMs = dur;
        return s;
    }

    private static String playSoda(String id) throws Exception {
        JSONObject root = seoTrack(id);
        JSONObject player = root.optJSONObject("track_player");
        String infoUrl = player == null ? "" : player.optString("url_player_info", "");
        if (infoUrl.length() == 0) throw new Exception("汽水没有返回播放信息");
        JSONObject info = new JSONObject(Http.getFastWithReferer(infoUrl, UA_REF_SODA, 8000));
        JSONObject result = info.optJSONObject("Result");
        JSONObject data = result == null ? null : result.optJSONObject("Data");
        JSONArray list = data == null ? null : data.optJSONArray("PlayInfoList");
        if (list == null || list.length() == 0) throw new Exception("汽水没有返回试听流");
        JSONObject best = null;
        long bestSize = -1;
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            String u = firstNonEmpty(o.optString("MainPlayUrl"), o.optString("BackupPlayUrl"));
            if (u.length() == 0) continue;
            long size = o.optLong("Size", 0);
            if (size > bestSize) {
                bestSize = size;
                best = o;
            }
        }
        if (best == null) throw new Exception("汽水没有返回试听流");
        long duration = root.optJSONObject("seo_track") == null ? 0
                : root.optJSONObject("seo_track").optJSONObject("track") == null ? 0
                : root.optJSONObject("seo_track").optJSONObject("track").optLong("duration", 0);
        if (duration > 0 && duration < 1000) duration *= 1000;
        if (duration > 60000 && bestSize > 0 && bestSize < duration / 1000 * 8000) {
            throw new Exception("汽水只返回试听片段");
        }
        return prefUrl(firstNonEmpty(best.optString("MainPlayUrl"), best.optString("BackupPlayUrl")));
    }

    // ===================== 歌词 =====================

    /** 返回 {lrc, tlyric}，取不到返回空数组 */
    public static String[] lyric(Song song) {
        String[] empty = {"", ""};
        if (song == null) return empty;
        try {
            if (hasCustom()) {
                String[] c = customLyric(song);
                if (c[0].length() > 0) return c;
            }
            if ("netease".equals(song.source)) {
                JSONObject root = new JSONObject(Http.getOfficialFast(
                        OFFICIAL + "/api/song/lyric?id=" + song.playId() + "&lv=-1&kv=-1&tv=-1", 8000));
                return new String[]{root.optJSONObject("lrc") == null ? "" : root.optJSONObject("lrc").optString("lyric", ""),
                        root.optJSONObject("tlyric") == null ? "" : root.optJSONObject("tlyric").optString("lyric", "")};
            }
            if ("kugou".equals(song.source)) return kugouLyric(song.playId());
            if ("qq".equals(song.source)) return qqLyric(song.playId());
            if ("soda".equals(song.source)) return sodaLyric(song.playId());
        } catch (Throwable t) {
            // 歌词失败不影响播放
        }
        return empty;
    }

    private static String[] kugouLyric(String hash) throws Exception {
        String url = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=&duration=&hash="
                + enc(hash.toUpperCase());
        JSONObject root = new JSONObject(Http.getFastWithReferer(url, UA_REF_KUGOU, 8000));
        JSONArray candidates = root.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) return new String[]{"", ""};
        JSONObject c = candidates.optJSONObject(0);
        String dl = "https://lyrics.kugou.com/download?ver=1&client=pc&id=" + c.optString("id")
                + "&accesskey=" + enc(c.optString("accesskey", "")) + "&fmt=lrc&charset=utf8";
        JSONObject data = new JSONObject(Http.getFastWithReferer(dl, UA_REF_KUGOU, 8000));
        String content = data.optString("content", "");
        if (content.length() > 0 && !content.contains("[")) {
            content = new String(android.util.Base64.decode(content, android.util.Base64.DEFAULT), "UTF-8");
        }
        return new String[]{content, ""};
    }

    private static String[] qqLyric(String mid) throws Exception {
        String url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" + mid
                + "&format=json&nobase64=1&g_tk=5381";
        String text = Http.getFastWithReferer(url, UA_REF_QQ, 8000);
        int s = text.indexOf('{');
        int e = text.lastIndexOf('}');
        if (s < 0 || e <= s) return new String[]{"", ""};
        JSONObject root = new JSONObject(text.substring(s, e + 1));
        return new String[]{root.optString("lyric", ""), root.optString("trans", "")};
    }

    private static String[] sodaLyric(String id) throws Exception {
        JSONObject root = seoTrack(id);
        JSONObject lyric = root.optJSONObject("lyric");
        String raw = lyric == null ? "" : lyric.optString("content", "");
        return new String[]{convertSodaLyric(raw), ""};
    }

    private static String convertSodaLyric(String raw) {
        StringBuilder sb = new StringBuilder();
        String[] lines = raw.split("\n");
        Pattern p = Pattern.compile("^\\[(\\d+),(\\d+)\\](.*)$");
        for (int i = 0; i < lines.length; i++) {
            Matcher m = p.matcher(lines[i].trim());
            if (!m.find()) continue;
            long start = Long.parseLong(m.group(1));
            String text = TAG.matcher(m.group(3)).replaceAll("");
            int mm = (int) (start / 60000);
            int ss = (int) ((start % 60000) / 1000);
            int cs = (int) ((start % 1000) / 10);
            sb.append("[").append(pad(mm)).append(":").append(pad(ss)).append(".")
                    .append(pad(cs)).append("]").append(text).append("\n");
        }
        return sb.toString();
    }

    // ===================== 跨源匹配 =====================

    private static Song match(Song target) {
        if (target == null || target.name.length() == 0) return null;
        String primary = primaryArtist(target.artist);
        String q1 = (target.name + " " + primary).trim();
        // 只查酷我：它是目前最稳定的免费回退源；QQ/酷狗对 VIP 基本不给地址，
        // 串行查三家会让播放键停在“缓冲中”几十秒。
        Song best = matchKuwo(target, q1);
        if (best != null) return best;
        // 带歌手搜不到时，退回只搜歌名；酷我很多曲目歌手字段不完整
        if (primary.length() > 0) {
            best = matchKuwo(target, target.name);
            if (best != null) return best;
        }
        // 酷我没有结果时再让 QQ/酷狗兜底；VIP 曲仍可能拿到可播的普通版。
        best = matchOther(target, q1);
        if (best != null) return best;
        return primary.length() > 0 ? matchOther(target, target.name) : null;
    }

    private static Song matchOther(Song target, String kw) {
        if (kw == null || kw.length() == 0) return null;
        Song best = null;
        int bestScore = 0;
        int[] order = {srcOf("qq"), srcOf("kugou")};
        for (int i = 0; i < order.length; i++) {
            try {
                List<Song> list = searchSource(order[i], kw);
                for (int k = 0; k < list.size(); k++) {
                    Song c = list.get(k);
                    if (c.source.equals(target.source)) continue;
                    int score = score(target, c);
                    if (score > bestScore) {
                        bestScore = score;
                        best = c;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return bestScore >= 55 ? best : null;
    }

    private static Song matchKuwo(Song target, String kw) {
        if (kw == null || kw.length() == 0) return null;
        Song best = null;
        int bestScore = 0;
        try {
            List<Song> list = searchKuwo(kw, 1, 24);
            for (int k = 0; k < list.size(); k++) {
                Song c = list.get(k);
                if (c.source.equals(target.source)) continue;
                int score = score(target, c);
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
        } catch (Throwable ignored) {
        }
        return bestScore >= 55 ? best : null;
    }

    /** “王睿卓 / 加木” 只取第一位歌手，酷我按整串搜会明显降权。 */
    private static String primaryArtist(String artist) {
        if (artist == null) return "";
        String a = artist.split("[/、&]")[0];
        return a == null ? "" : a.trim();
    }

    private static int score(Song a, Song b) {
        String na = norm(a.name);
        String nb = norm(b.name);
        int s = 0;
        if (na.equals(nb)) s += 60;
        else if (na.length() > 0 && (nb.contains(na) || na.contains(nb))) s += 35;
        else return 0;

        String aa = norm(a.artist);
        String ab = norm(b.artist);
        if (aa.length() > 0 && ab.length() > 0) {
            if (aa.equals(ab) || ab.contains(aa) || aa.contains(ab)) s += 25;
            else s -= 15;
        }
        if (a.durationMs > 0 && b.durationMs > 0) {
            long diff = Math.abs(a.durationMs - b.durationMs);
            if (diff < 5000) s += 10;
            else if (diff > 120000) s -= 20;
        }
        if (SPAM.matcher(b.name).find() && !SPAM.matcher(a.name).find()) s -= 40;
        return s;
    }

    // ===================== 自填接口 =====================

    private static List<Song> customSearch(String kw, String source) throws Exception {
        String url = getCustomBase() + "/api/search?keyword=" + enc(kw) + "&source=" + source + "&limit=30";
        JSONObject root = new JSONObject(Http.getGateway(url));
        JSONObject data = root.optJSONObject("data");
        JSONArray songs = data == null ? null : data.optJSONArray("songs");
        List<Song> list = new ArrayList<Song>();
        if (songs == null) return list;
        for (int i = 0; i < songs.length(); i++) {
            JSONObject o = songs.optJSONObject(i);
            if (o == null) continue;
            String src = o.optString("source", "netease");
            String sid = o.optString("id", "");
            if (sid.length() == 0) continue;
            Song s = new Song();
            s.source = src;
            s.sid = sid;
            s.id = stableId(src, sid);
            s.name = clean(o.optString("name", ""));
            s.artist = clean(o.optString("artist", ""));
            s.album = clean(o.optString("album", ""));
            s.durationMs = o.optLong("duration", 0) * 1000;
            s.picUrl = Transport.mediaUrl(o.optString("cover", ""), true);
            if (s.name.length() > 0) list.add(s);
        }
        return list;
    }

    private static String customPlay(Song song, String quality) {
        try {
            String url = getCustomBase() + "/api/play?source=" + enc(song.source)
                    + "&id=" + enc(song.playId()) + "&name=" + enc(song.name)
                    + "&artist=" + enc(song.artist) + "&quality=" + quality;
            JSONObject root = new JSONObject(Http.getGateway(url));
            JSONObject data = root.optJSONObject("data");
            String u = data == null ? "" : data.optString("url", "");
            return Transport.mediaUrl(u, true);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String[] customLyric(Song song) {
        try {
            String url = getCustomBase() + "/api/lyric?source=" + enc(song.source)
                    + "&id=" + enc(song.playId());
            JSONObject root = new JSONObject(Http.getGateway(url));
            JSONObject data = root.optJSONObject("data");
            return new String[]{data == null ? "" : data.optString("lrc", ""),
                    data == null ? "" : data.optString("tlyric", "")};
        } catch (Throwable t) {
            return new String[]{"", ""};
        }
    }

    // ===================== 工具 =====================

    private static String levelName(int idx) {
        if (idx <= 0) return "exhigh";
        if (idx == 1) return "high";
        if (idx == 2) return "medium";
        return "low";
    }

    private static int srcOf(String id) {
        if ("netease".equals(id)) return SRC_NETEASE;
        if ("kugou".equals(id)) return SRC_KUGOU;
        if ("kuwo".equals(id)) return SRC_KUWO;
        if ("qq".equals(id)) return SRC_QQ;
        if ("soda".equals(id)) return SRC_SODA;
        return SRC_NETEASE;
    }

    private static List<Song> filterSpam(String kw, List<Song> list) {
        if (list == null) return new ArrayList<Song>();
        if (SPAM.matcher(kw).find()) return list;
        List<Song> out = new ArrayList<Song>();
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < list.size(); i++) {
            Song s = list.get(i);
            if (s == null || SPAM.matcher(s.name).find()) continue;
            String key = SongKey.identity(s);
            if (key.length() == 0 || seen.add(key)) out.add(s);
        }
        return out;
    }

    private static long stableId(String source, String sid) {
        long h = (source + ":" + sid).hashCode() & 0xffffffffL;
        return h == 0 ? 1 : h;
    }

    private static String joinNames(JSONArray arr) {
        List<String> names = new ArrayList<String>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    String n = o.optString("name", "");
                    if (n.length() > 0) names.add(n);
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(names.get(i));
        }
        return clean(sb.toString());
    }

    private static String clean(String s) {
        if (s == null) return "";
        String t = TAG.matcher(s).replaceAll("");
        t = t.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
        return t.trim();
    }

    /** 酷我接口里 \\u0026 / 反斜杠转义 */
    private static String unescape(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\\\+u([0-9a-fA-F]{4})", "\u0000$1");
        Matcher m = Pattern.compile("\u0000([0-9a-fA-F]{4})").matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(
                    String.valueOf((char) Integer.parseInt(m.group(1), 16))));
        }
        m.appendTail(sb);
        return sb.toString().replaceAll("\\\\+&", " & ").replaceAll("\\\\+", "")
                .replace("&nbsp;", " ").replace("&amp;", "&");
    }

    private static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase().replaceAll("[\\s\\p{Punct}，。·（）()、【】《》]", "");
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String firstNonEmpty(String... vals) {
        for (int i = 0; i < vals.length; i++) {
            if (vals[i] != null && vals[i].length() > 0) return vals[i];
        }
        return "";
    }

    private static String pad(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    private static String prefUrl(String u) {
        return Transport.mediaUrl(u, false);
    }

    /** 供搜索页展示「本机共 N 个官方音源」 */
    public static int sourceCount() {
        return 5;
    }
}
