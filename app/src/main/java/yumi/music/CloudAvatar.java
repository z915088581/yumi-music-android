package yumi.music;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 云头像通道：复用 YUMI 云备份 (yumi-cloud) 的云账号资料接口，把头像单独存到
 * 它的服务端数据库，不再依赖写入很慢、经常 503 的 JSON 桶。
 *
 * <p>YUMI MUSIC 的 8 位云账号在云备份服务端映射为 {@code ymusic_<ID>}，密码由
 * 「账号 ID + 原密码」派生（服务端看不到原密码）。两台设备只要用同一云账号登录，
 * 就能得到同一份头像；头像修改后本地立即生效，后台再同步到云备份服务端。</p>
 */
public final class CloudAvatar {
    private static final String BASE = "https://yumi-cloud.pages.dev";
    private static final String PREFS = "yumi_cloud_avatar";
    private static final String TOKEN = "token_";
    private static final String CRED = "cred_";
    private static final String SYNCED = "synced_avatar_";
    private static final int CONNECT_MS = 15000;
    private static final int READ_MS = 25000;
    private static final int MAX_AVATAR_CHARS = 700 * 1024;

    public static class Result {
        public boolean ok;
        /** true 表示云备份服务端存在这个映射账号（可以读取头像）。 */
        public boolean exists;
        public String avatar = "";
        public String nick = "";
        public int code;
        public String message = "";
    }

    private CloudAvatar() { }

    private static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String syncedAvatar(Context ctx, String uid) {
        return sp(ctx).getString(SYNCED + uid, "");
    }

    public static boolean hasSynced(Context ctx, String uid) {
        return sp(ctx).contains(SYNCED + uid);
    }

    public static void setSyncedAvatar(Context ctx, String uid, String avatar) {
        sp(ctx).edit().putString(SYNCED + uid, avatar == null ? "" : avatar).apply();
    }

    private static String username(String uid) {
        return "ymusic_" + uid;
    }

    private static String derivedPwd(String uid, String pwd) {
        return sha256Hex("yumi-music-avatar-v1|" + uid + "|" + pwd);
    }

    private static String sha256Hex(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(text.hashCode());
        }
    }

    private static final class Resp {
        int code;
        JSONObject json;
    }

    private static Resp request(String method, String path, JSONObject body, String token)
            throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection c = null;
            try {
                URL u = new URL(BASE + path);
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(CONNECT_MS);
                c.setReadTimeout(READ_MS);
                c.setRequestMethod(method);
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", "YumiMusic/2.10.48");
                c.setRequestProperty("Accept", "application/json");
                c.setRequestProperty("Connection", "close");
                if (token != null && token.length() > 0) {
                    c.setRequestProperty("Authorization", "Bearer " + token);
                }
                if (body != null) {
                    byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    c.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream out = c.getOutputStream()) {
                        out.write(bytes);
                        out.flush();
                    }
                }
                int code = c.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
                String raw = "";
                if (is != null) {
                    try (BufferedInputStream in = new BufferedInputStream(is)) {
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                        raw = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                    }
                }
                Resp r = new Resp();
                r.code = code;
                r.json = parseObject(raw);
                if (code >= 500 && attempt == 0) {
                    sleepQuiet(700);
                    continue;
                }
                return r;
            } catch (Exception e) {
                last = e;
                if (attempt == 0) sleepQuiet(700);
            } finally {
                if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
            }
        }
        throw last != null ? last : new Exception("cloud avatar request failed");
    }

    private static JSONObject parseObject(String raw) {
        if (raw == null) return new JSONObject();
        String s = raw.trim();
        if (!s.startsWith("{")) return new JSONObject();
        try { return new JSONObject(s); } catch (Throwable ignored) { return new JSONObject(); }
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    private static JSONObject userOf(Resp r) {
        if (r == null || r.code < 200 || r.code >= 300 || r.json == null) return null;
        if (!r.json.optBoolean("ok", true)) return null;
        JSONObject u = r.json.optJSONObject("user");
        return u != null ? u : new JSONObject();
    }

    private static void saveToken(Context ctx, String uid, String derived, String token) {
        sp(ctx).edit()
                .putString(TOKEN + uid, token == null ? "" : token)
                .putString(CRED + uid, sha256Hex(derived))
                .apply();
    }

    private static void clearToken(Context ctx, String uid) {
        sp(ctx).edit().remove(TOKEN + uid).remove(CRED + uid).apply();
    }

    /** 返回已登录的 token；账号不存在且 create=false 时返回 null。 */
    private static String ensureToken(Context ctx, String uid, String pwd, String nick,
                                      boolean create, boolean verifyCached, Result out) throws Exception {
        String derived = derivedPwd(uid, pwd);
        SharedPreferences p = sp(ctx);
        String cached = p.getString(TOKEN + uid, "");
        String cachedCred = p.getString(CRED + uid, "");
        if (cached.length() > 0 && sha256Hex(derived).equals(cachedCred)) {
            if (!verifyCached) return cached;
            // 先验证缓存的 token 是否仍有效。
            Resp check = request("GET", "/api/profile", null, cached);
            if (check.code == 200 && check.json != null && check.json.optBoolean("ok", true)) {
                if (out != null) {
                    JSONObject u = check.json.optJSONObject("user");
                    if (u != null) {
                        out.ok = true; out.exists = true;
                        out.avatar = u.optString("avatar", "");
                        out.nick = u.optString("nickname", "");
                    }
                }
                return cached;
            }
            if (check.code != 401) {
                if (out != null) { out.code = check.code; out.message = "cloud avatar http " + check.code; }
                return null;
            }
            clearToken(ctx, uid);
        }

        String user = username(uid);
        JSONObject loginBody = new JSONObject().put("username", user).put("password", derived);
        Resp login = request("POST", "/api/auth/login", loginBody, "");
        String token = tokenOf(login);
        if (token != null) {
            saveToken(ctx, uid, derived, token);
            fillFrom(login, out);
            return token;
        }

        // 账号不存在或密码已变化（用户改了 YUMI MUSIC 密码）：先尝试找回/重设映射账号密码。
        JSONObject recoverBody = new JSONObject()
                .put("username", user)
                .put("recovery", "yumi-music")
                .put("newPassword", derived);
        Resp recover = request("POST", "/api/auth/recover", recoverBody, "");
        token = tokenOf(recover);
        if (token != null) {
            saveToken(ctx, uid, derived, token);
            fillFrom(recover, out);
            return token;
        }

        boolean missing = recover.code == 404
                || (login.json != null && "账号不存在".equals(login.json.optString("error", "")))
                || (recover.json != null && "账号不存在".equals(recover.json.optString("error", "")));
        if (!missing) {
            if (out != null) {
                out.code = login.code;
                out.message = login.json != null ? login.json.optString("error", "") : "";
            }
            return null;
        }
        if (!create) {
            if (out != null) { out.exists = false; out.code = 404; out.message = "no cloud avatar account"; }
            return null;
        }

        String safeNick = nick == null ? "" : nick.trim();
        if (safeNick.length() == 0) safeNick = uid;
        if (safeNick.length() > 24) safeNick = safeNick.substring(0, 24);
        JSONObject regBody = new JSONObject()
                .put("username", user)
                .put("password", derived)
                .put("nickname", safeNick);
        Resp reg = request("POST", "/api/auth/register", regBody, "");
        token = tokenOf(reg);
        if (token != null) {
            saveToken(ctx, uid, derived, token);
            fillFrom(reg, out);
            return token;
        }
        // 并发注册撞车：再登录一次。
        if (reg.code == 409) {
            Resp again = request("POST", "/api/auth/login", loginBody, "");
            token = tokenOf(again);
            if (token != null) {
                saveToken(ctx, uid, derived, token);
                fillFrom(again, out);
                return token;
            }
        }
        if (out != null) {
            out.code = reg.code;
            out.message = reg.json != null ? reg.json.optString("error", "") : "";
        }
        return null;
    }

    private static String tokenOf(Resp r) {
        if (r == null || r.code < 200 || r.code >= 300 || r.json == null) return null;
        if (!r.json.optBoolean("ok", true)) return null;
        String t = r.json.optString("token", "");
        return t.length() > 0 ? t : null;
    }

    private static void fillFrom(Resp r, Result out) {
        if (out == null) return;
        JSONObject u = r != null && r.json != null ? r.json.optJSONObject("user") : null;
        if (u != null) {
            out.ok = true;
            out.exists = true;
            out.avatar = u.optString("avatar", "");
            out.nick = u.optString("nickname", "");
        }
    }

    /** 只读取云端头像，不创建映射账号；账号不存在时 exists=false。 */
    public static Result pull(Context ctx, String uid, String pwd) {
        Result out = new Result();
        if (ctx == null || uid == null || !uid.matches("\\d{8}") || pwd == null || pwd.length() == 0) {
            return out;
        }
        try {
            String token = ensureToken(ctx, uid, pwd, "", false, true, out);
            if (token == null) return out;
            if (out.ok && out.exists) {
                // 缓存 token 的 GET 已带回 user；没有的话再读一次。
                if (!out.avatar.isEmpty() || !out.nick.isEmpty()) return out;
            }
            Resp r = request("GET", "/api/profile", null, token);
            JSONObject u = userOf(r);
            if (u != null) {
                out.ok = true;
                out.exists = true;
                out.avatar = u.optString("avatar", "");
                out.nick = u.optString("nickname", "");
            } else if (r.code == 401) {
                clearToken(ctx, uid);
                out.message = "unauthorized";
            } else {
                out.code = r.code;
                out.message = r.json != null ? r.json.optString("error", "") : "";
            }
        } catch (Exception e) {
            out.message = e.getClass().getSimpleName();
        }
        return out;
    }

    /** 把头像写入云备份服务端；账号不存在会自动创建。 */
    public static Result push(Context ctx, String uid, String pwd, String nick, String avatar) {
        Result out = new Result();
        if (ctx == null || uid == null || !uid.matches("\\d{8}") || pwd == null || pwd.length() == 0) {
            return out;
        }
        String av = avatar == null ? "" : avatar.trim();
        if (av.length() > 0) {
            boolean valid = av.matches("^data:image/(png|jpe?g|webp);base64,[A-Za-z0-9+/=\\s]+$");
            if (!valid || av.length() > MAX_AVATAR_CHARS) {
                out.message = "invalid avatar";
                return out;
            }
        }
        try {
            String token = ensureToken(ctx, uid, pwd, nick, true, false, out);
            if (token == null) return out;
            String safeNick = nick == null ? "" : nick.trim();
            if (safeNick.length() == 0) safeNick = uid;
            if (safeNick.length() > 24) safeNick = safeNick.substring(0, 24);
            JSONObject body = new JSONObject()
                    .put("nickname", safeNick)
                    .put("avatar", av);
            Resp r = request("POST", "/api/profile", body, token);
            if (r.code == 401) {
                clearToken(ctx, uid);
                token = ensureToken(ctx, uid, pwd, nick, true, false, null);
                if (token != null) r = request("POST", "/api/profile", body, token);
            }
            JSONObject u = userOf(r);
            if (u != null) {
                out.ok = true;
                out.exists = true;
                out.avatar = u.optString("avatar", "");
                out.nick = u.optString("nickname", "");
            } else {
                out.code = r.code;
                out.message = r.json != null ? r.json.optString("error", "") : "";
            }
        } catch (Exception e) {
            out.message = e.getClass().getSimpleName();
        }
        return out;
    }
}