package yumi.music;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;

/** 使用平台 HTTPS，避免业务调用覆盖系统的证书或主机名校验。 */
public class Http {
    /** Legacy callers retain platform trust and must not follow a transport downgrade. */
    static void applyTls(HttpURLConnection connection) throws java.io.IOException {
        Transport.checked(connection.getURL(), false);
        connection.setInstanceFollowRedirects(false);
    }


    private static final String UA = "Mozilla/5.0 (Linux; Android 4.2; YumiMusic) AppleWebKit/537.36 Chrome/130 Mobile";

    /** 仅供用户自填的音乐网关使用，云端与官方 API 不经过此入口。 */
    static String getGateway(String urlStr) throws Exception {
        return requestOnce(urlStr, "GET", null, false, null, 15000, 25000, true);
    }

    public static String getString(String urlStr) throws Exception {
        return request(urlStr, "GET", null, false, null);
    }

    /** v387：带 Referer 的 GET（QQ 音乐歌单接口需要 y.qq.com 来源头）。 */
    public static String getWithReferer(String urlStr, String referer) throws Exception {
        return request(urlStr, "GET", null, false, referer);
    }

    /** 官方接口 GET（带 music.163.com 来源头，绕过风控） */
    public static String getOfficial(String urlStr) throws Exception {
        return request(urlStr, "GET", null, true, null);
    }

    /** 官方接口 POST（表单体，网易云音源/搜索用） */
    public static String postOfficial(String urlStr, String formBody) throws Exception {
        return request(urlStr, "POST", formBody, true, null);
    }

    /** 网易云 weapi 加密接口：带 os=pc Cookie 与正确来源头，用于普通 v6 被风控限 60 首时取完整歌单。 */
    public static String postOfficialWeapi(String urlStr, String formBody, int timeoutMs)
            throws Exception {
        Transport.Configure prepare = (c, original) -> {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestMethod("POST");
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", "https://music.163.com/");
            c.setRequestProperty("Origin", "https://music.163.com");
            c.setRequestProperty("Cookie", "os=pc; appver=2.9.7");
            c.setRequestProperty("Accept", "application/json, text/plain, */*");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.8,en;q=0.6");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        };
        HttpURLConnection conn = Transport.openHttps(new URL(urlStr));
        try {
            prepare.apply(conn, true);
            conn.setDoOutput(true);
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write(formBody.getBytes("UTF-8"));
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            InputStream raw = conn.getInputStream();
            String encoding = conn.getContentEncoding();
            InputStream is = raw;
            if (encoding != null && encoding.toLowerCase().contains("gzip")) {
                is = new GZIPInputStream(raw);
            }
            try (InputStream in = is) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    /** v393：播放取链专用的短超时单次 POST。官方接口在弱网/风控下会拖 25 秒×2，
     *  首点 VIP 歌不能等这么久；这里只给 4.5 秒连接 + 5.5 秒读取，失败立刻跨源回退。 */
    public static String postOfficialFast(String urlStr, String formBody, int timeoutMs)
            throws Exception {
        return requestOnce(urlStr, "POST", formBody, true, null, timeoutMs, timeoutMs + 1000);
    }

    /** v400：短超时官方 GET（多源搜索并发用，避免单源拖死整次搜索） */
    public static String getOfficialFast(String urlStr, int timeoutMs) throws Exception {
        return requestOnce(urlStr, "GET", null, true, null, timeoutMs, timeoutMs);
    }

    /** v400：短超时带来源头 GET（酷我/QQ/酷狗公开接口） */
    public static String getFastWithReferer(String urlStr, String referer, int timeoutMs)
            throws Exception {
        return requestOnce(urlStr, "GET", null, false, referer, timeoutMs, timeoutMs);
    }

    /** v400：短超时 JSON POST（QQ vkey） */
    public static String postFastJson(String urlStr, String body, String referer, int timeoutMs)
            throws Exception {
        return requestOnce(urlStr, "POST", body, false, referer, timeoutMs, timeoutMs);
    }

    /** v354：JSON PUT（云账号/主题目录写回） */
    public static String putJson(String urlStr, String jsonBody) throws Exception {
        return request(urlStr, "PUT", jsonBody, false, null);
    }

    /** 云账号大快照写入：节点响应可能超过 25 秒，单独放宽读取超时。 */
    public static String putJsonLong(String urlStr, String jsonBody, int readTimeoutMs)
            throws Exception {
        return requestOnce(urlStr, "PUT", jsonBody, false, null, 25000, readTimeoutMs);
    }

    /** v363：JSON POST（MIYO 资料/广场/好友/私信） */
    public static String postJson(String urlStr, String jsonBody) throws Exception {
        return request(urlStr, "POST", jsonBody, false, null);
    }

    /** v440：大分片备份帖 POST（单次上传，避免超时重试重复发帖；读取超时放宽到 60 秒）。 */
    public static String postJsonLong(String urlStr, String jsonBody, int readTimeoutMs)
            throws Exception {
        return requestOnce(urlStr, "POST", jsonBody, false, null, 20000, readTimeoutMs);
    }

    /** v391：短超时单次 GET。官方接口不能拖住播放线程，失败就快速换下一源。 */
    public static String getStringFast(String urlStr, int timeoutMs) throws Exception {
        return requestOnce(urlStr, "GET", null, false, null,
                timeoutMs, timeoutMs);
    }

    /** 云备份 feed 较大：请求 gzip 并解压，移动网络下可少传约三分之一体积。 */
    public static String getStringFastGzip(String urlStr, int timeoutMs) throws Exception {
        return requestOnce(urlStr, "GET", null, false, null,
                timeoutMs, timeoutMs, false, true);
    }

    /** 通用请求：失败自动重试一次（车机 WiFi 弱/首次握手慢时，重试能救回大半请求） */
    private static String request(String urlStr, String method, String body, boolean official)
            throws Exception {
        return request(urlStr, method, body, official, null);
    }

    private static String request(String urlStr, String method, String body, boolean official,
                                  String referer) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return requestOnce(urlStr, method, body, official, referer);
            } catch (Exception e) {
                last = e;
                // 地址可能包含查询词和临时参数，不写入日志。
                YLog.log("请求失败(" + (attempt + 1) + "/2) " + e.getClass().getSimpleName());
                if (attempt == 0) {
                    try { Thread.sleep(600); } catch (InterruptedException ig) { }
                }
            }
        }
        throw last != null ? last : new Exception("request failed");
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official)
            throws Exception {
        return requestOnce(urlStr, method, body, official, null);
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official,
                                      String referer) throws Exception {
        return requestOnce(urlStr, method, body, official, referer, 15000, 25000);
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official,
                                      String referer, int connectMs, int readMs) throws Exception {
        return requestOnce(urlStr, method, body, official, referer, connectMs, readMs, false, false);
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official,
                                      String referer, int connectMs, int readMs, boolean gateway)
            throws Exception {
        return requestOnce(urlStr, method, body, official, referer, connectMs, readMs, gateway, false);
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official,
                                      String referer, int connectMs, int readMs, boolean gateway,
                                      boolean gzip) throws Exception {
        Transport.Configure prepare = (c, original) -> {
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestMethod(method);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate");
            c.setRequestProperty("Pragma", "no-cache");
            if (gzip) c.setRequestProperty("Accept-Encoding", "gzip");
            if (original && referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
            if (original && official) {
                c.setRequestProperty("Referer", "https://music.163.com/");
                c.setRequestProperty("Accept", "application/json, text/plain, */*");
                c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.8,en;q=0.6");
                c.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            }
        };
        boolean read = "GET".equals(method);
        HttpURLConnection conn = read ? Transport.get(urlStr, gateway, prepare)
                : Transport.openHttps(new URL(urlStr));
        try {
            if (!read) prepare.apply(conn, true);
            if (("POST".equals(method) || "PUT".equals(method)) && body != null) {
                conn.setDoOutput(true);
                String ct = (body.trim().startsWith("{") || "PUT".equals(method))
                        ? "application/json; charset=utf-8"
                        : "application/x-www-form-urlencoded";
                conn.setRequestProperty("Content-Type", ct);
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write(body.getBytes("UTF-8"));
                }
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            String encoding = conn.getContentEncoding();
            InputStream raw = conn.getInputStream();
            InputStream is = raw;
            if (encoding != null && encoding.toLowerCase().contains("gzip")) {
                is = new GZIPInputStream(raw);
            }
            try (InputStream in = is) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 测速：连接并读取首个字节耗时（毫秒），失败返回 -1 */
    public static long pingMs(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            long t0 = System.currentTimeMillis();
            conn = Transport.get(urlStr, false, (c, original) -> {
                c.setConnectTimeout(timeoutMs);
                c.setReadTimeout(timeoutMs);
                c.setRequestProperty("User-Agent", UA);
            });
            InputStream is = conn.getInputStream();
            int b = is.read();
            is.close();
            return (b == -1) ? -1 : (System.currentTimeMillis() - t0);
        } catch (Exception e) {
            return -1;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static Bitmap getBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = Transport.get(Transport.mediaUrl(urlStr, true), true, (c, original) -> {
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", UA);
            });
            InputStream is = conn.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            is.close();
            byte[] data = bos.toByteArray();
            if (data.length == 0) return null;

            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            // v163 封面降采样；v274 从 320 提到 640：大播放页圆盘封面实际显示到 240dp，
            // 在 3x 屏上需要约 720px，320px 被放大后会明显发糊。
            int maxSide = Math.max(o.outWidth, o.outHeight);
            int sample = 1;
            while (maxSide > 0 && (maxSide / sample) > 640) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
