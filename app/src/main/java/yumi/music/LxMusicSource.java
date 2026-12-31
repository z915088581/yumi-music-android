package yumi.music;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import yumi.music.model.Song;

/**
 * 洛雪音乐源（https://lx-ms.pages.dev/）内置取链适配。
 *
 * 对应目录中推荐的「仓库音源整合」v1.0.0
 * （https://lx-ms.pages.dev/src/allinone/latest.js）：
 * 搜索仍由 App 自己的五源完成；当官方直链拿不到（VIP/版权受限/接口失效）时，
 * 按歌曲所属平台向洛雪音源里的可用上游并发取链，谁先给出可播放的 HTTPS 地址就用谁。
 *
 * 覆盖平台：网易云（qjqq）、酷我（酷我手机签名接口 / 星海聚合）、
 * 酷狗（星海聚合）、QQ 音乐（cyapi / 玉凤 / vkeys）。
 * 所有上游都失败时静默返回空串，不影响原有的跨源回退逻辑。
 */
public final class LxMusicSource {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36";
    private static final String KUWO_SOURCE =
            "kwplayerhd_ar_1.1.4.5_tianbao_T1A_qirui.apk";
    private static final String XINGHAI_PRIMARY = "https://yy.kxwa.top/lx/api/";
    private static final String XINGHAI_BACKUP = "https://yy.zddyr.top/lx/api/";
    private static final String CYAPI_KEY =
            "1ffdf5733f5d538760e63d7e46ba17438d9f7b9dfc18c51be1109386fd74c3a1";
    private static final String YUAFENG_KEY =
            "3ff23523e47465224a3f48579acf41f241540ce04b6cc0b94164f37a5b6299d5";

    private static final Object XH_LOCK = new Object();
    private static volatile String xhDeviceId = "";
    private static volatile String xhToken = "";
    private static volatile long xhTokenExpire = 0L;

    private LxMusicSource() {
    }

    /** 官方直链失败后调用；返回可播放的 HTTPS 地址，失败返回空串。 */
    static String resolve(Song song, String quality) {
        if (song == null || song.source == null) return "";
        final String q = qualityOf(quality);
        final String src = song.source;
        try {
            if ("netease".equals(src)) {
                return resolveNetease(song, q);
            }
            if ("kuwo".equals(src)) {
                return firstUrl(
                        () -> resolveKuwoMobile(song, q),
                        () -> resolveXinghai(song, q)
                );
            }
            if ("qq".equals(src)) {
                return firstUrl(
                        () -> resolveCyapi(song),
                        () -> resolveYuafeng(song, q),
                        () -> resolveVkeys(song, q)
                );
            }
            if ("kugou".equals(src)) {
                return resolveXinghai(song, q);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String qualityOf(String quality) {
        if ("medium".equals(quality) || "low".equals(quality)) return "128k";
        return "320k";
    }

    // ---------------------------------------------------------------- 网易云

    private static String resolveNetease(Song song, String quality) {
        String id = song.playId();
        if (id.length() == 0) return "";
        try {
            String level = "128k".equals(quality) ? "standard" : "exhigh";
            String form = "url=" + enc(id) + "&level=" + enc(level) + "&type=json";
            String body = postForm("https://metings.qjqq.cn/Song_V1", form,
                    "https://music.163.com/", 4200);
            JSONObject root = new JSONObject(body);
            JSONObject data = root.optJSONObject("data");
            String url = data == null ? "" : data.optString("url", "");
            if (url.length() == 0) url = root.optString("url", "");
            return clean(url);
        } catch (Throwable ignored) {
            return "";
        }
    }

    // ---------------------------------------------------------------- 酷我

    private static String resolveKuwoMobile(Song song, String quality) {
        String rid = song.playId().replace("MUSIC_", "");
        if (rid.length() == 0) return "";
        String br = "320k".equals(quality) ? "320kmp3" : "128kmp3";
        String query = "f=web&user=0&source=" + enc(KUWO_SOURCE)
                + "&type=convert_url_with_sign&rid=" + enc(rid) + "&br=" + enc(br);
        String[] hosts = {
                "https://nmobi.kuwo.cn/mobi.s?" + query,
                "https://mobi.kuwo.cn/mobi.s?" + query
        };
        for (String url : hosts) {
            try {
                String body = getString(url, "https://www.kuwo.cn/",
                        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36", 3600);
                JSONObject root = new JSONObject(body);
                if (root.has("code") && root.optInt("code", 0) != 200) continue;
                JSONObject data = root.optJSONObject("data");
                String u = data == null ? root.optString("url", "")
                        : data.optString("url", data.optString("surl", ""));
                String out = clean(u);
                if (out.length() > 0) return out;
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    // ---------------------------------------------------------------- QQ

    private static String resolveCyapi(Song song) {
        String mid = song.playId();
        if (mid.length() == 0) return "";
        try {
            String url = "https://cyapi.top/API/qq_music.php?apikey=" + CYAPI_KEY
                    + "&type=json&mid=" + enc(mid);
            JSONObject root = new JSONObject(getString(url, "https://y.qq.com/", UA, 4200));
            String u = root.optString("url", "");
            if (u.length() == 0) {
                JSONObject data = root.optJSONObject("data");
                if (data != null) u = data.optString("url", data.optString("music", ""));
            }
            return clean(u);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String resolveYuafeng(Song song, String quality) {
        String mid = song.playId();
        if (mid.length() == 0) return "";
        try {
            String level = "320k".equals(quality) ? "HQ" : "标准";
            String url = "https://api-v2.yuafeng.cn/API/qqmusic.php?type=" + enc(level)
                    + "&mid=" + enc(mid) + "&apikey=" + YUAFENG_KEY;
            JSONObject root = new JSONObject(getString(url, "https://y.qq.com/", UA, 4200));
            JSONObject data = root.optJSONObject("data");
            String u = "";
            if (data != null) {
                u = data.optString("music", "");
                if (u.length() == 0) u = data.optString("url", "");
            }
            if (u.length() == 0) u = root.optString("music", root.optString("url", ""));
            return clean(u);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String resolveVkeys(Song song, String quality) {
        String mid = song.playId();
        if (mid.length() == 0) return "";
        String q = "320k".equals(quality) ? "8" : "6";
        String[] urls = {
                "https://api.vkeys.cn/v2/music/tencent/geturl?mid=" + enc(mid) + "&quality=" + q,
                "https://api.vkeys.cn/music/tencent/song/link?mid=" + enc(mid) + "&quality=" + q
        };
        for (String url : urls) {
            try {
                JSONObject root = new JSONObject(getString(url, "https://y.qq.com/", UA, 4000));
                Object data = root.opt("data");
                String u = "";
                if (data instanceof JSONObject) {
                    u = ((JSONObject) data).optString("url", "");
                } else if (data instanceof String) {
                    u = (String) data;
                }
                if (u.length() == 0) u = root.optString("url", "");
                String out = clean(u);
                if (out.length() > 0) return out;
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    // ---------------------------------------------------------------- 星海聚合

    /**
     * 星海聚合接口：一次覆盖酷我 / 酷狗，与仓库音源整合里的 xinghai-api 同协议。
     * 令牌由服务端签发（5 分钟有效），本地缓存 4 分钟；过期或鉴权失败会刷新一次。
     */
    private static String resolveXinghai(Song song, String quality) {
        String source = song.source;
        String q = quality;
        StringBuilder query = new StringBuilder();
        if ("kuwo".equals(source)) {
            String rid = song.playId().replace("MUSIC_", "");
            if (rid.length() == 0) return "";
            query.append("source=kw&name=").append(enc(song.name))
                    .append("&singer=").append(enc(song.artist))
                    .append("&songmid=").append(enc(rid))
                    .append("&interval=").append(enc(String.valueOf(song.durationMs / 1000)))
                    .append("&albumName=").append(enc(song.album))
                    .append("&quality=").append(enc(q));
        } else if ("kugou".equals(source)) {
            String hash = song.playId();
            if (hash.length() == 0) return "";
            query.append("source=kg&quality=").append(enc(q))
                    .append("&songmid=").append(enc(hash))
                    .append("&albumId=&mainHash=").append(enc(hash))
                    .append("&hash=").append(enc(hash));
        } else if ("netease".equals(source)) {
            String id = song.playId();
            if (id.length() == 0) return "";
            query.append("source=netease&songmid=").append(enc(id))
                    .append("&quality=").append(enc(q));
        } else {
            return "";
        }
        String[] bases = {XINGHAI_PRIMARY, XINGHAI_BACKUP};
        for (String base : bases) {
            String url = base + "?" + query;
            try {
                JSONObject root = new JSONObject(getString(url, null, "lx-music", 4500,
                        "X-Client", "LX-Music-Mobile"));
                int code = root.optInt("code", 0);
                String u = root.optString("url", "");
                if (u.length() == 0) {
                    JSONObject data = root.optJSONObject("data");
                    if (data != null) u = data.optString("url", "");
                }
                if (code != 200 || u.length() == 0) {
                    // 未带令牌或令牌过期：取新令牌重试一次
                    String token = xinghaiToken(false);
                    if (token.length() == 0) continue;
                    root = new JSONObject(getString(url, null, UA, 4500,
                            "X-Token", token, "X-Client", "LX-Music-Mobile"));
                    code = root.optInt("code", 0);
                    JSONObject data = root.optJSONObject("data");
                    u = root.optString("url", data != null ? data.optString("url", "") : "");
                    if (code != 200 || u.length() == 0) {
                        // 令牌失效再强制刷新一次
                        token = xinghaiToken(true);
                        if (token.length() > 0 && !token.equals(xhToken)) {
                            root = new JSONObject(getString(url, null, UA, 4500,
                                    "X-Token", token, "X-Client", "LX-Music-Mobile"));
                            code = root.optInt("code", 0);
                            data = root.optJSONObject("data");
                            u = root.optString("url", data != null ? data.optString("url", "") : "");
                        }
                    }
                }
                if (code == 200) {
                    String out = clean(u);
                    if (out.length() > 0) return out;
                }
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    private static String xinghaiToken(boolean force) {
        synchronized (XH_LOCK) {
            long now = System.currentTimeMillis();
            if (!force && xhToken.length() > 0 && now < xhTokenExpire) return xhToken;
            if (xhDeviceId.length() == 0) {
                xhDeviceId = "lx-agg-" + Long.toString(now, 36)
                        + Integer.toString((int) (Math.random() * 1679616), 36);
            }
            try {
                String url = XINGHAI_PRIMARY + "token.php?device_id=" + enc(xhDeviceId);
                String body = getString(url, null, "lx-music", 3200,
                        "X-Client", "LX-Music-Mobile");
                JSONObject root = new JSONObject(body);
                JSONObject data = root.optJSONObject("data");
                String token = data == null ? "" : data.optString("token", "");
                int expires = data == null ? 240 : data.optInt("expires_in", 240);
                if (token.length() > 0) {
                    xhToken = token;
                    xhTokenExpire = now + Math.max(60, expires - 30) * 1000L;
                    return token;
                }
            } catch (Throwable ignored) {
            }
            return "";
        }
    }

    // ---------------------------------------------------------------- 并发取首个结果

    private interface UrlCall {
        String run() throws Exception;
    }

    private static String firstUrl(UrlCall... calls) {
        if (calls == null || calls.length == 0) return "";
        if (calls.length == 1) {
            try {
                return safeUrl(calls[0].run());
            } catch (Throwable ignored) {
                return "";
            }
        }
        ExecutorService pool = Executors.newFixedThreadPool(calls.length);
        ExecutorCompletionService<String> ecs = new ExecutorCompletionService<String>(pool);
        try {
            for (final UrlCall call : calls) {
                ecs.submit(() -> {
                    try {
                        return safeUrl(call.run());
                    } catch (Throwable ignored) {
                        return "";
                    }
                });
            }
            long deadline = System.currentTimeMillis() + 6500L;
            for (int i = 0; i < calls.length; i++) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) break;
                Future<String> f = ecs.poll(left, TimeUnit.MILLISECONDS);
                if (f == null) break;
                String u = f.get();
                if (u != null && u.length() > 0) return u;
            }
        } catch (Throwable ignored) {
        } finally {
            pool.shutdownNow();
        }
        return "";
    }

    private static String safeUrl(String raw) {
        return clean(raw);
    }

    /** 仅接受可走 HTTPS 的地址（播放器 Transport 只允许 HTTPS）。 */
    private static String clean(String raw) {
        if (raw == null) return "";
        String u = raw.trim();
        if (u.startsWith("//")) u = "https:" + u;
        String lower = u.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return "";
        try {
            return Transport.mediaUrl(u, false);
        } catch (Throwable ignored) {
            return "";
        }
    }

    // ---------------------------------------------------------------- HTTP

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String getString(String url, String referer, String userAgent, int timeoutMs,
                                    String... extraHeaders) throws Exception {
        final String[][] headers = new String[extraHeaders.length / 2][2];
        for (int i = 0; i + 1 < extraHeaders.length; i += 2) {
            headers[i / 2][0] = extraHeaders[i];
            headers[i / 2][1] = extraHeaders[i + 1];
        }
        HttpURLConnection conn = Transport.get(url, false, (c, original) -> {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", userAgent == null ? UA : userAgent);
            c.setRequestProperty("Accept", "application/json");
            if (referer != null && !referer.isEmpty() && original) {
                c.setRequestProperty("Referer", referer);
            }
            for (String[] h : headers) {
                if (h[0] != null && h[1] != null) c.setRequestProperty(h[0], h[1]);
            }
        });
        try {
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new Exception("HTTP " + status);
            return readAll(conn.getInputStream());
        } finally {
            conn.disconnect();
        }
    }

    private static String postForm(String url, String formBody, String referer, int timeoutMs)
            throws Exception {
        HttpURLConnection conn = Transport.openHttps(new URL(url));
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setUseCaches(false);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "application/json");
            if (referer != null && !referer.isEmpty()) {
                conn.setRequestProperty("Referer", referer);
            }
            byte[] data = formBody.getBytes("UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(data);
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new Exception("HTTP " + status);
            return readAll(conn.getInputStream());
        } finally {
            conn.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        try (InputStream in = is) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        }
    }
}
