package yumi.music;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import yumi.music.model.Song;
import yumi.music.store.FavoritesStore;
import yumi.music.store.PlaylistStore;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * v356 云账号：唯一 8 位数字 ID 登录，昵称允许重复。
 *
 * <p>账号快照落盘前用密码派生密钥做 AES-CBC + HMAC 校验；公开 JSON 桶里只有
 * 账号 ID、盐、密码哈希和密文，收藏/歌单/昵称不会裸露。密码只存 PBKDF2 加盐哈希，
 * 密钥由同一密码派生，服务端无法解密。</p>
 *
 * <p>同一 ID + 密码可在多台设备登录；每次登录把云端快照并入本机，再把本机并集回写，
 * 因此多设备之间可以逐步收敛。没有任何设备绑定或“唯一在线”限制。</p>
 */
public class CloudAccount {
    // v432：Extendsclass 在部分移动网络下直接返回 HTTP 404（FileNotFoundException），
    // 账号桶迁到 pandakit 的私有 JSONBin；bin 仍只放加密快照，key 仅用于读写该 bin。
    public static final String READ_URL = "https://jsonbin.pandakit.net/api/bins/Vgxg2HZVIFU?key=VQ08OggNIaOpxTesZgZ3JQ";
    public static final String WRITE_URL = READ_URL;
    /** Extendsclass 桶容量比 pandakit 大，作为头像等资料的主存储。 */
    public static final String READ_URL_ALT = "https://json.extendsclass.com/bin/edacbca";
    /** Extendsclass 旧镜像入口，仅保留读取兜底。 */
    public static final String READ_URL_ALT_OLD = "https://extendsclass.com/api/json-storage/bin/edacbca";
    private static boolean cloudHttpFallback = false;

    // v434：手机网络已经把 pandakit 的 Cloudflare 桶打成 404。账号快照改走
    // 已部署且音源/反馈一直在用的 Pages Worker：把加密 root 存进一条 MIYO 帖的
    // 1×1 透明 SVG 注释里。读帖/发帖和 MIYO 共用同一条链路，不新增服务器。
    /** 云账号桶走 YUMI 云服务（与车机 / 旧版共用同一 MIYO 备份帖，容量大于 100KB JSON 桶）。 */
    private static final String CLOUD_ACCOUNT_BASE = "https://splayer-music.pages.dev";
    public static final String MIYO_READ_URL = CLOUD_ACCOUNT_BASE + "/api/yumi/miyo";
    public static final String MIYO_WRITE_URL = CLOUD_ACCOUNT_BASE + "/api/yumi/miyo/post";
    public static final String MIYO_DELETE_URL = CLOUD_ACCOUNT_BASE + "/api/yumi/miyo/post/delete";
    public static final String MIYO_UID = "yumi_cloud";
    public static final String MIYO_IMAGE_PREFIX = "data:image/svg+xml;base64,";
    /** 最近一次拉取 feed 时看到的云备份帖数量：>1 说明其它设备留下的旧帖还在，写完后顺手清掉。 */
    private static volatile int lastMiyoFeedBackupCount = 0;
    private static final String GUARD_KEY_MIYO_POST = "miyo_post_id";

    /**
     * v387 账号防删护栏。
     *
     * 公开 JSON 桶没有回收站：一次 PUT {} 就能把整个账号目录抹掉。App 侧无法阻止
     * 外部写入，但可以做到“绝不亲手写空、读到空就自愈”：每次成功写入前把完整根
     * 落到本机 SharedPreferences + files + 外置 YUMI 目录；如果云端 accounts 为空，
     * 自动用最近一次非空备份回填，而不是继续把空根当成新世界。
     */
    private static final String GUARD_PREFS = "yumi_cloud_guard";
    private static final String GUARD_KEY_LAST_ROOT = "last_good_root";
    private static final String GUARD_FILE = "cloud_root_backup.json";
    private static Context guardContext;

    public static final String OK = "ok";
    public static final String NO_ACCOUNT = "no_account";
    public static final String BAD_PASSWORD = "bad_password";
    public static final String EXISTS = "exists";
    public static final String NETWORK = "network";
    public static final String CORRUPT = "corrupt";
    public static final String PHONE_TAKEN = "phone_taken";
    public static final String INVALID_PHONE = "invalid_phone";
    public static final String DEVICE_UNKNOWN = "device_unknown";

    public static class Result {
        public String status = NETWORK;
        public String message = "";
        public JSONObject account;
        public String id = "";
        public String nick = "";
        public String phoneMask = "";
        public boolean deviceOk = false;
        public boolean isOk() { return OK.equals(status); }
    }

    /** 写入过程中另一台设备更新了同一账号：放弃本次写入并从云端重新合并，避免静默覆盖丢更新。 */
    private static final class CloudConflictException extends Exception {
        CloudConflictException(String message) { super(message); }
    }

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private CloudAccount() {
    }

    /** v387：由 MainActivity / AccountCenterActivity 在启动时注入 ApplicationContext。 */
    public static void attach(Context ctx) {
        if (ctx == null) return;
        try { guardContext = ctx.getApplicationContext(); } catch (Throwable ignored) { }
    }

    private static boolean hasAccounts(JSONObject root) {
        if (root == null) return false;
        JSONObject a = root.optJSONObject("accounts");
        return a != null && a.length() > 0;
    }

    /** 最近一次包含真实账号的完整 root；SharedPreferences 为主，文件为辅。 */
    private static JSONObject loadLocalBackup() {
        Context ctx = guardContext;
        if (ctx == null) return null;
        String raw = null;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE);
            raw = sp.getString(GUARD_KEY_LAST_ROOT, null);
        } catch (Throwable ignored) { }
        JSONObject obj = parseRoot(raw);
        if (hasAccounts(obj)) return obj;
        for (File f : backupFiles(ctx)) {
            try {
                if (!f.isFile() || f.length() <= 0) continue;
                FileInputStream in = new FileInputStream(f);
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                in.close();
                obj = parseRoot(new String(bos.toByteArray(), "UTF-8"));
                if (hasAccounts(obj)) return obj;
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static JSONObject parseRoot(String raw) {
        if (raw == null || raw.length() == 0) return null;
        try { return extractObject(raw); } catch (Throwable ignored) { return null; }
    }

    private static File[] backupFiles(Context ctx) {
        File app = new File(ctx.getFilesDir(), GUARD_FILE);
        File ext = null;
        try {
            File base = Environment.getExternalStorageDirectory();
            if (base != null) ext = new File(new File(base, "YUMI"), GUARD_FILE);
        } catch (Throwable ignored) { }
        return ext == null ? new File[]{app} : new File[]{app, ext};
    }

    /** v428：账号桶只保留 accounts/phones/deviceCodes，剥离历史误写的主题目录字段。 */
    private static void stripAccountExtras(JSONObject root) {
        if (root == null) return;
        root.remove("items");
        root.remove("name");
        root.remove("updated");
        root.remove("_cachetest");
        // 头像已完整存进加密快照，公开根对象不再重复保存明文副本。
        JSONObject all = root.optJSONObject("accounts");
        if (all != null) {
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                JSONObject a = all.optJSONObject(it.next());
                if (a != null) a.remove("avatarPub");
            }
        }
    }

    /** 只保存“有账号”的 root；账号被清空的坏状态永远不能覆盖好备份。 */
    private static volatile String lastSavedBackupRaw = null;

    private static void saveLocalBackup(JSONObject root) {
        Context ctx = guardContext;
        if (ctx == null || !hasAccounts(root)) return;
        // v428：账号桶只存账号/手机号映射/设备码；主题目录已独立到 daebeac，
        // 旧版本错误把 items/name/updated 写进账号桶，导致 root 接近免费桶上限、同步 PUT 失败。
        stripAccountExtras(root);
        String raw = root.toString();
        // v443：轮询每 2 秒都会走到这里；内容没变时不再同步 commit + 写文件，避免无谓 I/O 拖慢拉取。
        if (raw.equals(lastSavedBackupRaw)) return;
        lastSavedBackupRaw = raw;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE);
            sp.edit().putString(GUARD_KEY_LAST_ROOT, raw).commit();
        } catch (Throwable ignored) { }
        for (File f : backupFiles(ctx)) {
            File tmp = null;
            FileOutputStream out = null;
            try {
                File parent = f.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                tmp = new File(f.getPath() + ".tmp");
                out = new FileOutputStream(tmp);
                out.write(raw.getBytes("UTF-8"));
                out.flush();
                out.close();
                out = null;
                if (!tmp.renameTo(f)) {
                    // 某些车机外置路径不支持 rename；直接覆盖写一次。
                    FileOutputStream direct = new FileOutputStream(f);
                    direct.write(raw.getBytes("UTF-8"));
                    direct.flush();
                    direct.close();
                }
            } catch (Throwable ignored) {
            } finally {
                try { if (out != null) out.close(); } catch (Throwable ignored) { }
                try { if (tmp != null && tmp.exists()) tmp.delete(); } catch (Throwable ignored) { }
            }
        }
    }

    /** 把 backup 里 root[dstKey] 缺失的子键补进 root；两边都有则保留 root 当前值。 */
    private static void mergeMissing(JSONObject root, JSONObject backup, String key) {
        JSONObject dst = root.optJSONObject(key);
        JSONObject src = backup.optJSONObject(key);
        if (src == null) return;
        if (dst == null) {
            try { root.put(key, new JSONObject(src.toString())); } catch (Exception ignored) { }
            return;
        }
        Iterator<String> keys = src.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (!dst.has(k)) {
                try { dst.put(k, src.opt(k)); } catch (Exception ignored) { }
            }
        }
    }

    /**
     * 写前护栏：accounts 为空时先用本地备份恢复；备份也空则拒绝写入。
     * 这是 v387 最关键的一条——register/login/push 任何路径都不可能把空账号表发上去。
     */
    private static JSONObject guardRootForWrite(JSONObject root) throws Exception {
        stripAccountExtras(root);
        if (hasAccounts(root)) {
            // v442：只有云端账号表疑似被截断（少于 3 个且本机备份明显更多）时才从本机好备份回填。
            // 不能无条件把本机备份里所有缺失账号都补回去：本机备份可能保留着早已从云端删除的历史账号，
            // 其中大账号会把整份 root 撑到分片阈值以上，导致每次同步都被迫多帖上传并失败。
            JSONObject dst = root.optJSONObject("accounts");
            int dstCount = dst == null ? 0 : dst.length();
            // 正常云端账号表直接以云端为准；只有少到疑似被截断（<3 个）才解析本机备份回填，
            // 避免每次拉取/推送都读取并解析 120KB 本机备份，也避免复活已删除的历史账号。
            if (dstCount < 3) {
                JSONObject backup = loadLocalBackup();
                if (hasAccounts(backup)) {
                    JSONObject src = backup.optJSONObject("accounts");
                    int srcCount = src == null ? 0 : src.length();
                    int restored = 0;
                    if (dst != null && src != null && srcCount > dstCount) {
                        Iterator<String> keys = src.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            if (!dst.has(k)) {
                                dst.put(k, src.opt(k));
                                restored++;
                            }
                        }
                    }
                    if (restored > 0) {
                        root.put("accounts", dst);
                        YLog.log("cloud guard: 写回前补回 " + restored + " 个丢失账号");
                    }
                    mergeMissing(root, backup, "phones");
                    mergeMissing(root, backup, "deviceCodes");
                }
            }
            stripAccountExtras(root);
            return root;
        }
        JSONObject backup = loadLocalBackup();
        if (!hasAccounts(backup)) {
            throw new Exception("已阻止空账号表写入（本地也没有可用备份）");
        }
        JSONObject merged = new JSONObject(root == null ? "{}" : root.toString());
        JSONObject accounts = backup.optJSONObject("accounts");
        if (accounts == null) accounts = new JSONObject();
        merged.put("accounts", accounts);
        if (!merged.has("phones") && backup.has("phones"))
            merged.put("phones", backup.opt("phones"));
        if (!merged.has("deviceCodes") && backup.has("deviceCodes"))
            merged.put("deviceCodes", backup.opt("deviceCodes"));
        stripAccountExtras(merged);
        YLog.log("cloud guard: 空账号表已用本地备份恢复（"
                + accounts.length() + " 个账号）");
        return merged;
    }

    /** 给已带 query 的 URL 追加缓存时间，避免 404 后又被 CDN 缓存。 */
    private static String withTs(String url) {
        return url + (url.indexOf('?') >= 0 ? "&t=" : "?t=") + System.currentTimeMillis();
    }

    /** v434：从 Pages Worker 的 MIYO 帖里解码加密账号 root。 */
    private static JSONObject readViaMiyo() throws Exception {
        return readViaMiyo(0);
    }

    private static JSONObject readViaMiyo(int timeoutMs) throws Exception {
        int budget = timeoutMs > 0 ? timeoutMs : 30000;
        String raw = Http.getStringFastGzip(withTs(MIYO_READ_URL), budget);
        JSONObject feedRoot = new JSONObject(raw);
        JSONArray feed = feedRoot.optJSONArray("feed");
        if (feed == null) throw new Exception("miyo feed missing");
        // v439：每条备份帖都可能只有部分账号是最新（两台设备并发上传、旧设备重建）。
        // 不能只挑“整帖时间最新”或“某个账号 updated 最大”的整份 root；改为逐账号取全部备份帖里
        // updated 最新的条目，再合并 phones/deviceCodes，避免另一台设备用旧快照遮住某个账号的新数据。
        JSONObject mergedAccounts = new JSONObject();
        int backupPostCount = 0;
        List<JSONObject> roots = new ArrayList<JSONObject>();
        List<MiyoDecodedRoot> decoded = new ArrayList<MiyoDecodedRoot>();
        Map<String, MiyoChunkGroup> chunkGroups = new LinkedHashMap<String, MiyoChunkGroup>();
        JSONObject newestShell = null;
        long newestPostTs = -1L;
        Exception last = null;
        for (int i = 0; i < feed.length(); i++) {
            JSONObject post = feed.optJSONObject(i);
            if (post == null || !MIYO_UID.equals(post.optString("uid", ""))) continue;
            String image = post.optString("image", "");
            if (!image.startsWith(MIYO_IMAGE_PREFIX)) continue;
            backupPostCount++;
            JSONObject envelope = decodeMiyoEnvelope(post);
            if (envelope == null) {
                last = new Exception("miyo root bad json");
                continue;
            }
            long postTs = post.optLong("ts", 0L);
            if (isMiyoChunkEnvelope(envelope)) {
                collectMiyoChunk(chunkGroups, envelope, postTs);
                continue;
            }
            if (!hasAccounts(envelope)) {
                last = new Exception("miyo root bad json");
                continue;
            }
            decoded.add(new MiyoDecodedRoot(envelope, postTs));
        }
        // v440：解除 MIYO 单条备份帖 1.2M 字符的桶上限。
        // 超大账号 root 会拆成多条分片帖上传，这里把同一 gid 的完整分片按序拼回 root。
        // 不完整的分组（上传中途失败）直接忽略，旧的有效快照仍然可用。
        for (MiyoChunkGroup g : chunkGroups.values()) {
            JSONObject root = assembleMiyoChunkGroup(g);
            if (root != null) decoded.add(new MiyoDecodedRoot(root, g.ts));
        }
        for (MiyoDecodedRoot item : decoded) {
            JSONObject root = item.root;
            roots.add(root);
            if (item.ts > newestPostTs) {
                newestPostTs = item.ts;
                newestShell = root;
            }
            JSONObject all = accounts(root);
            Iterator<String> keys = all.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                JSONObject entry = all.optJSONObject(k);
                if (entry == null) continue;
                JSONObject existing = mergedAccounts.optJSONObject(k);
                if (existing == null || newerAccountEntry(entry, existing)) {
                    try { mergedAccounts.put(k, new JSONObject(entry.toString())); }
                    catch (Exception ignored) { }
                }
            }
        }
        if (mergedAccounts.length() == 0) {
            throw last != null ? last : new Exception("miyo 云备份帖不存在");
        }
        lastMiyoFeedBackupCount = backupPostCount;
        JSONObject out;
        try {
            out = newestShell == null ? new JSONObject() : new JSONObject(newestShell.toString());
        } catch (Exception e) {
            out = new JSONObject();
        }
        out.put("accounts", mergedAccounts);
        for (JSONObject root : roots) {
            mergeMissing(out, root, "phones");
            mergeMissing(out, root, "deviceCodes");
        }
        return hasAccounts(out) ? out : prepareRoot(out, null);
    }

    /** 同账号在多个备份帖里都有条目：updated 新者胜；updated 相同时取密文 payload 更长者。 */
    private static boolean newerAccountEntry(JSONObject candidate, JSONObject current) {
        long cu = candidate == null ? 0L : candidate.optLong("updated", 0L);
        long ou = current == null ? 0L : current.optLong("updated", 0L);
        if (cu != ou) return cu > ou;
        int cl = candidate == null ? 0 : candidate.optString("payload", "").length();
        int ol = current == null ? 0 : current.optString("payload", "").length();
        if (cl != ol) return cl > ol;
        // 最后以密文内容变化作为兜底，保证不会因为相同时间戳漏掉新写入。
        String cs = candidate == null ? "" : candidate.optString("payload", "");
        String os = current == null ? "" : current.optString("payload", "");
        return cs.length() > 0 && !cs.equals(os);
    }

    private static String miyoPostId() {
        Context ctx = guardContext;
        if (ctx == null) return null;
        try {
            return ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .getString(GUARD_KEY_MIYO_POST, null);
        } catch (Throwable ignored) { return null; }
    }

    /** 本机上一次写入的整组备份帖 ID；旧版本只有 miyo_post_id，升级后平滑回退。 */
    private static List<String> miyoPostIds() {
        List<String> out = new ArrayList<String>();
        Context ctx = guardContext;
        if (ctx == null) return out;
        try {
            String raw = ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .getString("miyo_group_ids", "");
            if (raw != null && raw.length() > 0) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String id = arr.optString(i, "");
                    if (id.length() > 0 && !out.contains(id)) out.add(id);
                }
            }
            if (out.isEmpty()) {
                String one = miyoPostId();
                if (one != null && one.length() > 0) out.add(one);
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static void saveMiyoGroup(String gid, List<String> ids) {
        Context ctx = guardContext;
        if (ctx == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (String id : ids) if (id != null && id.length() > 0) arr.put(id);
            SharedPreferences.Editor ed = ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .edit().putString("miyo_group_gid", gid == null ? "" : gid)
                    .putString("miyo_group_ids", arr.toString());
            if (arr.length() > 0) ed.putString(GUARD_KEY_MIYO_POST, arr.optString(0, ""));
            ed.commit();
        } catch (Throwable ignored) { }
    }

    private static void deleteOldMiyoPost(String oldId) {
        if (oldId == null || oldId.length() == 0) return;
        try {
            JSONObject body = new JSONObject();
            body.put("uid", MIYO_UID);
            body.put("id", oldId);
            Http.postJson(MIYO_DELETE_URL, body.toString());
        } catch (Throwable ignored) { }
    }

    /** MIYO 服务端会把超过 1,200,000 字符的 image 截断，截断后的备份帖无法解码。 */
    private static final int MIYO_IMAGE_SAFE_MAX = 1150000;
    /** 单个分片最多放 35 万个 root-base64 字符；二次编码后约 62 万字符，移动网络上传更稳。 */
    private static final int MIYO_CHUNK_DATA_MAX = 350000;
    private static final int MIYO_CHUNK_MAX_COUNT = 4096;

    private static boolean isMiyoChunkEnvelope(JSONObject env) {
        return env != null && env.optInt("__yumi_chunk", 0) == 1;
    }

    private static String miyoLegacyImage(String payload) {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"><!--"
                + payload + "--></svg>";
        return MIYO_IMAGE_PREFIX
                + Base64.encodeToString(svg.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Base64.NO_WRAP);
    }

    private static String miyoEnvelopeImage(JSONObject envelope) throws Exception {
        String b64 = Base64.encodeToString(envelope.toString().getBytes("UTF-8"), Base64.NO_WRAP);
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"><!--"
                + b64 + "--></svg>";
        return MIYO_IMAGE_PREFIX
                + Base64.encodeToString(svg.getBytes("UTF-8"), Base64.NO_WRAP);
    }

    private static String postMiyoImage(String data, String text, boolean large) throws Exception {
        JSONObject body = new JSONObject();
        body.put("uid", MIYO_UID);
        body.put("nick", "YUMI 云同步");
        body.put("text", text);
        body.put("image", data);
        body.put("emoji", "");
        String json = body.toString();
        String resp = large ? Http.postJsonLong(MIYO_WRITE_URL, json, 60000)
                : Http.postJson(MIYO_WRITE_URL, json);
        String newId = "";
        try {
            JSONObject post = new JSONObject(resp).optJSONObject("post");
            if (post != null) {
                newId = post.optString("id", "");
                String savedImage = post.optString("image", "");
                if (savedImage.length() > 0 && savedImage.length() != data.length()) {
                    // 服务端已截断：删掉这条损坏备份并失败，让上层保留旧快照，避免下次读到残帖。
                    deleteOldMiyoPost(newId);
                    throw new Exception("miyo backup truncated: " + savedImage.length());
                }
            }
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().startsWith("miyo backup truncated")) throw e;
        }
        return newId;
    }

    /**
     * v440：解除单条 MIYO 备份帖 1.2M 字符的账号桶限制。
     *
     * <p>小快照仍写成旧格式单帖（与车机/旧版兼容）；超过安全上限时，把 root 的 base64
     * 拆成多个 600K 分片，逐片发成同一 gid 的备份帖，并记录分片数、总长与 SHA-256。
     * 读取端按 gid 拼回完整 root 后再参与逐账号合并；上传中途失败时旧快照不会被删，残缺分组会被忽略。</p>
     */
    private static void writeViaMiyo(JSONObject root) throws Exception {
        String payload = Base64.encodeToString(root.toString().getBytes("UTF-8"), Base64.NO_WRAP);
        List<String> prevIds = miyoPostIds();
        String gid = "";
        List<String> newIds = new ArrayList<String>();
        boolean chunked = false;
        String singleData = miyoLegacyImage(payload);
        if (singleData.length() <= MIYO_IMAGE_SAFE_MAX) {
            String newId = postMiyoImage(singleData, "系统云备份，请勿删除", false);
            if (newId != null && newId.length() > 0) {
                gid = newId;
                newIds.add(newId);
            }
        } else {
            chunked = true;
            gid = System.currentTimeMillis() + "-" + randomHex(4);
            int total = (payload.length() + MIYO_CHUNK_DATA_MAX - 1) / MIYO_CHUNK_DATA_MAX;
            if (total > MIYO_CHUNK_MAX_COUNT) {
                throw new Exception("miyo backup too large: " + payload.length());
            }
            String hash = sha256Hex(payload);
            try {
                for (int idx = 0; idx < total; idx++) {
                    int from = idx * MIYO_CHUNK_DATA_MAX;
                    int to = Math.min(payload.length(), from + MIYO_CHUNK_DATA_MAX);
                    JSONObject env = new JSONObject();
                    env.put("__yumi_chunk", 1);
                    env.put("gid", gid);
                    env.put("i", idx);
                    env.put("n", total);
                    env.put("len", payload.length());
                    env.put("h", hash);
                    env.put("d", payload.substring(from, to));
                    String data = miyoEnvelopeImage(env);
                    if (data.length() > MIYO_IMAGE_SAFE_MAX) {
                        throw new Exception("miyo chunk too large: " + data.length());
                    }
                    String id = "";
                    Exception lastErr = null;
                    for (int attempt = 0; attempt < 2; attempt++) {
                        try {
                            id = postMiyoImage(data, "系统云备份，请勿删除 · " + (idx + 1) + "/" + total, true);
                            if (id != null && id.length() > 0) { lastErr = null; break; }
                            lastErr = new Exception("miyo chunk empty response");
                        } catch (Exception e) {
                            lastErr = e;
                            // 服务端明确判定截断时重试无意义，直接失败。
                            if (e.getMessage() != null && e.getMessage().startsWith("miyo backup truncated")) break;
                        }
                        try { Thread.sleep(700L); } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    if (id == null || id.length() == 0) {
                        throw lastErr != null ? lastErr : new Exception("miyo chunk upload failed: " + idx);
                    }
                    newIds.add(id);
                }
                if (newIds.size() != total) {
                    throw new Exception("miyo chunk incomplete: " + newIds.size() + "/" + total);
                }
            } catch (Exception uploadErr) {
                // 上传中途失败：删掉本次已经发出的残片，避免它们留在 1.6MB 的云端 feed 里拖慢所有设备同步。
                for (String partialId : newIds) deleteOldMiyoPost(partialId);
                throw uploadErr;
            }
        }
        if (gid.length() > 0) {
            saveMiyoGroup(gid, newIds);
            // 新快照（或全部分片）已经完整发出，才删本机上一组旧帖。
            for (String oldId : prevIds) {
                if (!newIds.contains(oldId)) deleteOldMiyoPost(oldId);
            }
        }
        // 升级后首次成功上传扫一遍旧帖；大快照分片上传后立即清理旧分组，避免每次轮询都下载多组大分片。
        if (chunked || lastMiyoFeedBackupCount > 1 || !miyoSwept() || miyoCleanupDue()) {
            if (gid.length() > 0) deleteOldMiyoPosts(gid);
            markMiyoSwept();
            markMiyoCleanup();
        }
    }

    private static boolean miyoSwept() {
        Context ctx = guardContext;
        if (ctx == null) return true;
        try {
            return ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .getBoolean("miyo_swept_v437", false);
        } catch (Throwable t) { return true; }
    }

    private static void markMiyoSwept() {
        Context ctx = guardContext;
        if (ctx == null) return;
        try {
            ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean("miyo_swept_v437", true).apply();
        } catch (Throwable ignored) { }
    }

    private static boolean miyoCleanupDue() {
        Context ctx = guardContext;
        if (ctx == null) return false;
        try {
            long last = ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .getLong("miyo_cleanup_at", 0L);
            return System.currentTimeMillis() - last > 6L * 60L * 60L * 1000L;
        } catch (Throwable t) { return false; }
    }

    private static void markMiyoCleanup() {
        Context ctx = guardContext;
        if (ctx == null) return;
        try {
            ctx.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .edit().putLong("miyo_cleanup_at", System.currentTimeMillis()).apply();
        } catch (Throwable ignored) { }
    }

    /** 解码一条云备份帖的最外层 JSON（普通 root 或分片信封）。 */
    private static JSONObject decodeMiyoEnvelope(JSONObject post) {
        try {
            if (post == null || !MIYO_UID.equals(post.optString("uid", ""))) return null;
            String image = post.optString("image", "");
            if (!image.startsWith(MIYO_IMAGE_PREFIX)) return null;
            String svgB64 = image.substring(MIYO_IMAGE_PREFIX.length());
            String svg = new String(Base64.decode(svgB64, Base64.NO_WRAP), "UTF-8");
            int start = svg.indexOf("<!--");
            int end = svg.indexOf("-->", start + 4);
            if (start < 0 || end < 0) return null;
            String payload = svg.substring(start + 4, end)
                    .replace("\n", "").replace("\r", "").trim();
            return extractObject(new String(
                    Base64.decode(payload, Base64.NO_WRAP), "UTF-8"));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 解码一条完整云备份帖；损坏/截断/分片/不含账号表时返回 null。 */
    private static JSONObject decodeMiyoAccountPost(JSONObject post) {
        JSONObject root = decodeMiyoEnvelope(post);
        return (root != null && !isMiyoChunkEnvelope(root) && hasAccounts(root)) ? root : null;
    }

    private static final class MiyoDecodedRoot {
        final JSONObject root;
        final long ts;
        MiyoDecodedRoot(JSONObject root, long ts) { this.root = root; this.ts = ts; }
    }

    private static final class MiyoChunkGroup {
        int total;
        String[] parts;
        int len;
        String hash = "";
        long ts = 0L;
        boolean bad = false;
    }

    private static void collectMiyoChunk(Map<String, MiyoChunkGroup> groups,
                                         JSONObject env, long postTs) {
        try {
            String gid = env.optString("gid", "");
            int idx = env.optInt("i", -1);
            int total = env.optInt("n", 0);
            String part = env.optString("d", "");
            if (gid.length() == 0 || idx < 0 || total <= 0 || total > MIYO_CHUNK_MAX_COUNT
                    || idx >= total || part.length() == 0) return;
            MiyoChunkGroup g = groups.get(gid);
            if (g == null) {
                g = new MiyoChunkGroup();
                g.total = total;
                g.parts = new String[total];
                groups.put(gid, g);
            }
            if (g.total != total) {
                g.bad = true;
                return;
            }
            if (g.parts[idx] == null) g.parts[idx] = part;
            if (postTs > g.ts) g.ts = postTs;
            int len = env.optInt("len", 0);
            if (len > g.len) g.len = len;
            String h = env.optString("h", "");
            if (h.length() > 0 && g.hash.length() == 0) g.hash = h;
        } catch (Throwable ignored) { }
    }

    private static JSONObject assembleMiyoChunkGroup(MiyoChunkGroup g) {
        if (g == null || g.bad || g.total <= 0 || g.parts == null) return null;
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < g.total; i++) {
                String p = g.parts[i];
                if (p == null) return null;
                sb.append(p);
            }
            if (g.len > 0 && sb.length() != g.len) return null;
            String payload = sb.toString();
            if (g.hash.length() > 0 && !g.hash.equalsIgnoreCase(sha256Hex(payload))) return null;
            JSONObject root = extractObject(new String(
                    Base64.decode(payload, Base64.NO_WRAP), "UTF-8"));
            return (root != null && !isMiyoChunkEnvelope(root) && hasAccounts(root)) ? root : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final class MiyoCleanGroup {
        String key = "";
        String gid = "";
        final List<String> ids = new ArrayList<String>();
        long ts = 0L;
        int total = 0;
        final HashSet<Integer> seen = new HashSet<Integer>();
        boolean complete = false;
        boolean invalid = false;
        boolean isChunk = false;
    }

    private static boolean groupMatchesKeep(MiyoCleanGroup g, String keepGid, String keepPostId) {
        if (g == null) return false;
        if (keepGid != null && keepGid.length() > 0) {
            if (g.isChunk && keepGid.equals(g.gid)) return true;
            if (!g.isChunk && g.ids.contains(keepGid)) return true;
        }
        return keepPostId != null && keepPostId.length() > 0 && g.ids.contains(keepPostId);
    }

    /** 清理损坏备份与多余旧分组：保留当前分组 + 1 组最新的完整旧快照，其余整组删除，分片不会被拆散。 */
    private static void deleteOldMiyoPosts(String keepGid) {
        if (keepGid == null || keepGid.length() == 0) return;
        try {
            String raw = Http.getStringFastGzip(withTs(MIYO_READ_URL), 25000);
            JSONArray feed = new JSONObject(raw).optJSONArray("feed");
            if (feed == null) return;
            Map<String, MiyoCleanGroup> groups = new LinkedHashMap<String, MiyoCleanGroup>();
            String keepPostId = miyoPostId();
            long now = System.currentTimeMillis();
            for (int i = 0; i < feed.length(); i++) {
                JSONObject post = feed.optJSONObject(i);
                if (post == null || !MIYO_UID.equals(post.optString("uid", ""))) continue;
                String id = post.optString("id", "");
                if (id.length() == 0) continue;
                long ts = post.optLong("ts", 0L);
                JSONObject env = decodeMiyoEnvelope(post);
                if (isMiyoChunkEnvelope(env)) {
                    String gid = env.optString("gid", "");
                    int idx = env.optInt("i", -1);
                    int total = env.optInt("n", 0);
                    if (gid.length() == 0 || idx < 0 || total <= 0 || total > MIYO_CHUNK_MAX_COUNT) {
                        continue;
                    }
                    String key = "g:" + gid;
                    MiyoCleanGroup g = groups.get(key);
                    if (g == null) {
                        g = new MiyoCleanGroup();
                        g.key = key;
                        g.gid = gid;
                        g.isChunk = true;
                        g.total = total;
                        groups.put(key, g);
                    }
                    if (g.total != total) g.invalid = true;
                    if (!g.ids.contains(id)) g.ids.add(id);
                    g.seen.add(idx);
                    if (ts > g.ts) g.ts = ts;
                } else if (env != null && hasAccounts(env)) {
                    String key = "s:" + id;
                    MiyoCleanGroup g = new MiyoCleanGroup();
                    g.key = key;
                    g.ids.add(id);
                    g.ts = ts;
                    g.complete = true;
                    groups.put(key, g);
                } else {
                    // 损坏/截断的旧帖：单独成组，直接清理。
                    String key = "x:" + id;
                    MiyoCleanGroup g = new MiyoCleanGroup();
                    g.key = key;
                    g.ids.add(id);
                    g.ts = ts;
                    g.invalid = true;
                    groups.put(key, g);
                }
            }
            for (MiyoCleanGroup g : groups.values()) {
                if (g.isChunk && !g.invalid && g.total > 0) {
                    g.complete = g.seen.size() == g.total;
                    for (int j = 0; j < g.total; j++) {
                        if (!g.seen.contains(j)) { g.complete = false; break; }
                    }
                }
            }
            List<MiyoCleanGroup> list = new ArrayList<MiyoCleanGroup>(groups.values());
            Collections.sort(list, new Comparator<MiyoCleanGroup>() {
                public int compare(MiyoCleanGroup a, MiyoCleanGroup b) {
                    return Long.compare(b.ts, a.ts);
                }
            });
            boolean keepIsChunk = false;
            long keepTs = -1L;
            for (MiyoCleanGroup g : list) {
                if (groupMatchesKeep(g, keepGid, keepPostId)) {
                    if (g.isChunk) keepIsChunk = true;
                    if (g.ts > keepTs) keepTs = g.ts;
                }
            }
            for (MiyoCleanGroup g : list) {
                if (groupMatchesKeep(g, keepGid, keepPostId)) continue;
                if (g.complete && !g.invalid) {
                    // 另一台设备并发写入且比本次更新：保留它的整组快照，避免清理时把刚写入的新数据删掉。
                    if (g.ts > keepTs) continue;
                    // v443：不再额外保留一份旧整帖，失败回退交给本机备份；云端只留最新一份，
                    // feed 从两份备份约 440KB 降到单份约 230KB，所有设备每次轮询都更快。
                } else if (!g.invalid && !g.complete && now - g.ts < 10L * 60L * 1000L) {
                    // 另一台设备可能正在分批上传，先给 10 分钟宽限。
                    continue;
                }
                for (String id : g.ids) deleteOldMiyoPost(id);
            }
        } catch (Throwable ignored) { }
    }

    /** 读取云端唯一有效主桶（MIYO 云备份帖），按账号数据时间选最新快照；失败直接报错，不退回过期旧桶。 */
    private static JSONObject readRoot() throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                JSONObject m = readViaMiyo(attempt == 0 ? 30000 : 36000);
                if (m != null && hasAccounts(m)) return prepareRoot(m, null);
            } catch (Exception e) {
                last = e;
                YLog.log("cloud miyo read failed(" + (attempt + 1) + "/2): " + e.getClass().getSimpleName());
            }
            if (attempt == 0) {
                try { Thread.sleep(500L); } catch (InterruptedException ignored) { }
            }
        }
        return prepareRoot(null, last);
    }

    private static long rootUpdated(JSONObject root) {
        long ts = 0L;
        try {
            JSONObject all = accounts(root);
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                JSONObject a = all.optJSONObject(it.next());
                if (a != null) ts = Math.max(ts, a.optLong("updated", 0L));
            }
        } catch (Throwable ignored) { }
        return ts;
    }

    /**
     * 登录/注册前台用：并行竞速几个入口，谁先返回一个非空账号表就用谁。
     * 旧版串行兜底在弱网下要等 4 个超时叠满（30 秒+），这里总预算 8 秒。
     */
    private static JSONObject readRootFast() throws Exception {
        return readRoot();
    }

    /** 云桶响应慢且偶发 503：GET 放宽超时并重试，避免读不到最新桶就退回旧镜像。 */
    private static String cloudGet(String url, int timeoutMs) throws Exception {
        Exception last = null;
        for (int i = 0; i < 2; i++) {
            try {
                return Http.getStringFast(withTs(url), timeoutMs);
            } catch (Exception e) {
                last = e;
                if (i == 0) {
                    try { Thread.sleep(400L); } catch (InterruptedException ignored) { }
                }
            }
        }
        throw last != null ? last : new Exception("cloud get failed");
    }

    /** 大快照 PUT 在云桶侧可能耗时 20~40 秒，放宽读取超时避免成功写入被客户端提前掐断。 */
    private static void cloudPut(String url, String body) throws Exception {
        Exception last = null;
        for (int i = 0; i < 3; i++) {
            try {
                Http.putJsonLong(url, body, 90000);
                return;
            } catch (Exception e) {
                last = e;
                if (i < 2) {
                    try { Thread.sleep(500L * (i + 1)); } catch (InterruptedException ignored) { }
                }
            }
        }
        throw last != null ? last : new Exception("cloud put failed");
    }

    private static JSONObject readRootParallel() throws Exception {
        List<java.util.concurrent.Callable<JSONObject>> tasks = new ArrayList<>();
        if (MIYO_READ_URL.startsWith("http")) {
            tasks.add(() -> readViaMiyo(20000));
        }
        tasks.add(() -> parseCloudRoot(cloudGet(READ_URL, 20000),
                "jsonbin"));
        tasks.add(() -> parseCloudRoot(cloudGet(READ_URL_ALT, 25000),
                "extendsclass"));
        tasks.add(() -> parseCloudRoot(cloudGet(READ_URL_ALT_OLD, 25000),
                "extendsclass-old"));
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(Math.max(1, tasks.size()));
        try {
            List<java.util.concurrent.Future<JSONObject>> futures = new ArrayList<>();
            for (java.util.concurrent.Callable<JSONObject> t : tasks) futures.add(pool.submit(t));
            JSONObject best = null;
            long bestTs = Long.MIN_VALUE;
            int bestCount = -1;
            Exception lastError = null;
            List<JSONObject> roots = new ArrayList<>();
            for (java.util.concurrent.Future<JSONObject> f : futures) {
                try {
                    JSONObject r = f.get(35, java.util.concurrent.TimeUnit.SECONDS);
                    if (r != null && hasAccounts(r)) {
                        roots.add(r);
                        long ts = rootUpdated(r);
                        int count = accounts(r).length();
                        if (best == null || ts > bestTs || (ts == bestTs && count > bestCount)) {
                            best = r;
                            bestTs = ts;
                            bestCount = count;
                        }
                    }
                } catch (Exception e) {
                    lastError = e;
                }
            }
            if (best == null || !hasAccounts(best)) {
                throw lastError != null ? lastError : new Exception("cloud root empty");
            }
            // 多个桶版本不一致时，只补齐最新桶中缺失的账号/映射，不覆盖已有账号内容。
            JSONObject dstAccounts = accounts(best);
            for (JSONObject other : roots) {
                if (other == best) continue;
                JSONObject srcAccounts = accounts(other);
                Iterator<String> keys = srcAccounts.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    if (!dstAccounts.has(k)) dstAccounts.put(k, srcAccounts.opt(k));
                }
                mergeMissing(best, other, "phones");
                mergeMissing(best, other, "deviceCodes");
            }
            best.put("accounts", dstAccounts);
            return best;
        } finally {
            pool.shutdownNow();
        }
    }

    private static JSONObject parseCloudRoot(String raw, String source) throws Exception {
        JSONObject root = extractObject(raw);
        if (root == null) throw new Exception(source + " bad json root");
        if (!hasAccounts(root)) throw new Exception(source + " empty account root");
        return root;
    }

    /** 读取结果收口：缺失账号用上一次好备份补齐；读取失败直接上报，绝不用本机旧备份反向覆盖云端。 */
    private static JSONObject prepareRoot(JSONObject root, Exception httpError) throws Exception {
        if (root == null) throw httpError != null ? httpError : new Exception("cloud read failed");
        if (hasAccounts(root)) {
            // v387：只有在账号表疑似被截断（<3 个）时才先回填再落备份；
            // 正常轮询直接以云端为准，避免每次都解析本机备份并重复写盘。
            stripAccountExtras(root);
            int count = accounts(root).length();
            if (count < 3) {
                try {
                    root = guardRootForWrite(root);
                } catch (Throwable t) {
                    YLog.log("cloud guard read merge skipped: " + t.getClass().getSimpleName());
                }
                stripAccountExtras(root);
            }
            saveLocalBackup(root);
            return root;
        }

        // v387：云端读到空账号表（被外部 PUT {} 或误写）时，先用本机最近一次
        // 非空备份回填云端；回填失败也把备份返回给业务层，至少还能登录/找回。
        JSONObject backup = loadLocalBackup();
        if (hasAccounts(backup)) {
            JSONObject repaired = guardRootForWrite(root);
            try {
                writeRoot(repaired);
                YLog.log("cloud guard: 云端空账号表已自动回填 " + backup.optJSONObject("accounts").length() + " 个账号");
            } catch (Exception e) {
                YLog.log("cloud guard: 自动回填失败 " + e.getClass().getSimpleName());
            }
            return repaired;
        }
        return root;
    }

    /** 写回云端；优先 HTTPS JSON，失败再切 API，HTTP 只作最后兜底。云快照本身已用密码派生的 AES 加密。 */
    /**
     * 写 MIYO 前必须成功读到云端最新快照，并补齐缺失账号/用更新时间更新的账号，避免用旧根覆盖云端。
     *
     * <p>v441：protectUid 非空时表示本次 push 的目标账号。该账号的条目绝不在这里被另一台设备的
     * 云端条目替换：如果云端同账号比本次刚封好的条目更新，说明读取与写入之间另一台设备刚推过，
     * 返回 true 让调用方重新读取云端、重新合并本地与远端后再写，而不是静默丢本次改动。</p>
     */
    private static boolean mergeLatestMiyoAccounts(JSONObject root, String protectUid) throws Exception {
        JSONObject latest = readViaMiyo(32000);
        if (latest == null || !hasAccounts(latest)) throw new Exception("cloud latest unavailable");
        JSONObject dst = accounts(root);
        JSONObject src = accounts(latest);
        String protectKey = null;
        if (protectUid != null && protectUid.trim().length() > 0) {
            try { protectKey = key(protectUid); } catch (Throwable ignored) { }
        }
        boolean conflict = false;
        int added = 0;
        int refreshed = 0;
        Iterator<String> keys = src.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            JSONObject sa = src.optJSONObject(k);
            JSONObject da = dst.optJSONObject(k);
            if (protectKey != null && protectKey.equals(k)) {
                if (sa != null && da != null) {
                    long su = sa.optLong("updated", 0L);
                    long du = da.optLong("updated", 0L);
                    String sp = sa.optString("payload", "");
                    String dp = da.optString("payload", "");
                    if (su > du || (su == du && !sp.equals(dp))) conflict = true;
                }
                continue;
            }
            if (da == null && sa != null) {
                dst.put(k, new JSONObject(sa.toString()));
                added++;
            } else if (da != null && sa != null && sa.optLong("updated", 0L) > da.optLong("updated", 0L)) {
                dst.put(k, new JSONObject(sa.toString()));
                refreshed++;
            }
        }
        mergeMissing(root, latest, "phones");
        mergeMissing(root, latest, "deviceCodes");
        root.put("accounts", dst);
        if (added > 0 || refreshed > 0) {
            YLog.log("cloud merge: 写入前补齐 " + added + " 个账号，更新 " + refreshed + " 个较新账号");
        }
        return conflict;
    }

    private static void writeRoot(JSONObject root) throws Exception {
        writeRoot(root, null, true);
    }

    /**
     * v443：push 的快速写回路径。push 开头已经读过完整云端快照并与本机并集，
     * 这里不再重复拉一次整份 feed（约 1.3 秒）做二次合并，直接把刚封好的 root 写入。
     * 极少数两台设备同一瞬间推送的覆盖由前台每 2~6 秒自动拉取、发现云端落后自动补推修复。
     */
    private static void writeRootFast(JSONObject root) throws Exception {
        JSONObject safe = guardRootForWrite(root);
        if (!MIYO_WRITE_URL.startsWith("http")) throw new Exception("cloud write endpoint missing");
        writeViaMiyo(safe);
        saveLocalBackup(safe);
    }

    private static void writeRoot(JSONObject root, String protectUid, boolean force) throws Exception {
        JSONObject safe = guardRootForWrite(root);
        boolean conflict = mergeLatestMiyoAccounts(safe, protectUid);
        if (conflict && !force) {
            throw new CloudConflictException("另一台设备刚刚同步了该账号，正在重新合并");
        }
        if (conflict) {
            YLog.log("cloud conflict: 多次重试后仍并发更新，已写入包含本机改动的并集快照");
        }
        saveLocalBackup(safe);
        if (!MIYO_WRITE_URL.startsWith("http")) throw new Exception("cloud write endpoint missing");
        // 只写 MIYO 主桶：旧 JSON 桶已经停更，写过去会造成“本机以为成功、其它设备永远读不到”的分裂状态。
        writeViaMiyo(safe);
        saveLocalBackup(safe);
    }

    private static JSONObject extractObject(String raw) {
        if (raw == null) return null;
        int start = raw.indexOf('{');
        if (start < 0) return null;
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
                    if (depth == 0) {
                        try { return new JSONObject(raw.substring(start, i + 1)); }
                        catch (Exception e) { return null; }
                    }
                }
            }
        }
        return null;
    }

    private static JSONObject accounts(JSONObject root) {
        JSONObject a = root.optJSONObject("accounts");
        if (a == null) {
            a = new JSONObject();
            try { root.put("accounts", a); } catch (Exception e) { }
        }
        return a;
    }

    /** ID 统一去空格；账号 key 仍用哈希，桶里不直接暴露“哪个 ID 一定存在”。 */
    private static String key(String id) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(("yumi-account-id:" + id.trim()).getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b & 0xFF));
        return sb.toString();
    }

    /** 生成唯一的 8 位数字 ID；昵称不参与唯一性判断，重名完全允许。 */
    private static String newId(JSONObject all) throws Exception {
        SecureRandom rnd = new SecureRandom();
        for (int i = 0; i < 200; i++) {
            int n = 10000000 + rnd.nextInt(90000000);
            String id = String.valueOf(n);
            if (!all.has(key(id))) return id;
        }
        // 极端冲突兜底：用时间戳后 8 位，再查一次
        String id = String.valueOf(System.currentTimeMillis());
        id = id.substring(Math.max(0, id.length() - 8));
        while (all.has(key(id))) {
            id = String.valueOf(Long.parseLong(id) + 1);
            if (id.length() > 8) id = id.substring(id.length() - 8);
        }
        return id;
    }

    /** 48 字节：前 32 字节 AES-256，后 16 字节 HMAC。 */
    private static byte[] derive(String pwd, String saltB64) throws Exception {
        byte[] salt = Base64.decode(saltB64, Base64.NO_WRAP);
        PBEKeySpec spec = new PBEKeySpec(pwd.toCharArray(), salt, 4096, 384);
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
        return f.generateSecret(spec).getEncoded();
    }

    private static String hash(String pwd, String saltB64) throws Exception {
        byte[] salt = Base64.decode(saltB64, Base64.NO_WRAP);
        PBEKeySpec spec = new PBEKeySpec(pwd.toCharArray(), salt, 4096, 160);
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
        byte[] out = f.generateSecret(spec).getEncoded();
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    private static String newSalt() {
        byte[] s = new byte[16];
        new SecureRandom().nextBytes(s);
        return Base64.encodeToString(s, Base64.NO_WRAP);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static final int SEAL_ZIP_THRESHOLD = 60000;

    private static byte[] gzipBytes(byte[] raw) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(raw);
        }
        return bos.toByteArray();
    }

    private static byte[] gunzipBytes(byte[] zip) throws Exception {
        try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(zip))) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = gz.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    /** 加密快照；返回值里的字段会替换账号中的明文快照。 */
    private static void seal(JSONObject account, JSONObject snapshot,
                             String pwd, String salt) throws Exception {
        byte[] key = derive(pwd, salt);
        byte[] iv = new byte[16];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(key, 0, 32, "AES"), new IvParameterSpec(iv));
        // v440：快照接近单帖上限时先 gzip 再加密；新客户端会按 zip 标记解压，旧客户端读未压缩小快照不受影响。
        byte[] plainBytes = snapshot.toString().getBytes("UTF-8");
        boolean zipped = plainBytes.length > SEAL_ZIP_THRESHOLD;
        if (zipped) plainBytes = gzipBytes(plainBytes);
        byte[] cipherText = cipher.doFinal(plainBytes);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, 32, 16, "HmacSHA256"));
        byte[] sig = mac.doFinal(concat(iv, cipherText));
        account.put("enc", 1);
        if (zipped) account.put("zip", 1); else account.remove("zip");
        account.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
        account.put("payload", Base64.encodeToString(cipherText, Base64.NO_WRAP));
        account.put("sig", Base64.encodeToString(sig, Base64.NO_WRAP));
        // 新格式不保留明文收藏/歌单/昵称
        account.remove("fav");
        account.remove("playlists");
        account.remove("nick");
        account.remove("avatar");
    }

    /** 解密并校验 HMAC；旧版明文账号直接返回原对象。 */
    private static JSONObject open(JSONObject account, String pwd) throws Exception {
        if (account == null) return null;
        if (account.optInt("enc", 0) != 1) return account;
        String salt = account.optString("salt", "");
        byte[] key = derive(pwd, salt);
        byte[] iv = Base64.decode(account.optString("iv", ""), Base64.NO_WRAP);
        byte[] cipherText = Base64.decode(account.optString("payload", ""), Base64.NO_WRAP);
        byte[] expected = Base64.decode(account.optString("sig", ""), Base64.NO_WRAP);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, 32, 16, "HmacSHA256"));
        byte[] actual = mac.doFinal(concat(iv, cipherText));
        if (!MessageDigest.isEqual(expected, actual)) return null;
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(key, 0, 32, "AES"), new IvParameterSpec(iv));
        byte[] plain = cipher.doFinal(cipherText);
        if (account.optInt("zip", 0) == 1) plain = gunzipBytes(plain);
        return new JSONObject(new String(plain, "UTF-8"));
    }

    /** 在 accounts 里按 id 字段兜底查找，兼容 key 规则调整过的数据。 */
    private static JSONObject findAccount(JSONObject all, String id) throws Exception {
        JSONObject a = all.optJSONObject(key(id));
        if (a != null) return a;
        Iterator<String> it = all.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject x = all.optJSONObject(k);
            if (x != null && id.equals(x.optString("id", ""))) return x;
        }
        return null;
    }

    /** 设备指纹只用于“登录过的设备可找回”，不参与密码派生；ANDROID_ID 取不到时用本机随机值。 */
    public static String deviceKey(Context ctx) {
        try {
            String aid = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (aid == null || aid.length() == 0 || "9774d56d682e549c".equals(aid)) {
                SharedPreferences sp = ctx.getSharedPreferences("yumi_device", Context.MODE_PRIVATE);
                aid = sp.getString("id", "");
                if (aid.length() == 0) {
                    aid = randomHex(16);
                    sp.edit().putString("id", aid).apply();
                }
            }
            return sha256Hex("yumi-device:" + aid + "|" + ctx.getPackageName());
        } catch (Throwable t) {
            return "";
        }
    }

    /** v358：本机识别码。由设备指纹派生 8 位无歧义字母数字，和账号 ID 完全分开。 */
    public static String deviceRecoveryCode(Context ctx) {
        String dk = deviceKey(ctx);
        if (dk == null || dk.length() == 0) return "";
        try {
            String h = sha256Hex("yumi-recover:" + dk);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                int v = Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
                sb.append(CODE_ALPHABET.charAt(v % CODE_ALPHABET.length()));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    public static String normalizeDeviceCode(String raw) {
        if (raw == null) return "";
        String s = raw.toUpperCase(java.util.Locale.US)
                .replace("-", "").replace(" ", "").trim();
        return s.matches("[ABCDEFGHJKLMNPQRSTUVWXYZ2-9]{8}") ? s : "";
    }

    public static String formatDeviceCode(String code) {
        String n = normalizeDeviceCode(code);
        if (n.length() != 8) return code == null ? "" : code;
        return n.substring(0, 4) + "-" + n.substring(4);
    }

    private static void bindDeviceCode(JSONObject root, String code, String dk, String uid) throws Exception {
        String c = normalizeDeviceCode(code);
        if (c.length() == 0 || dk == null || dk.length() == 0 || uid == null || uid.length() == 0) return;
        JSONObject map = root.optJSONObject("deviceCodes");
        if (map == null) map = new JSONObject();
        JSONObject e = map.optJSONObject(c);
        if (e == null) e = new JSONObject();
        String owner = e.optString("key", "");
        if (owner.length() > 0 && !owner.equals(dk)) return; // 识别码碰撞，绝不串设备
        e.put("key", dk);
        e.put("account", uid);
        JSONArray old = e.optJSONArray("accounts");
        JSONArray out = new JSONArray();
        out.put(uid);
        if (old != null) {
            for (int i = 0; i < old.length(); i++) {
                String x = old.optString(i, "");
                if (x.length() > 0 && !x.equals(uid)) out.put(x);
                if (out.length() >= 8) break;
            }
        }
        e.put("accounts", out);
        e.put("updated", System.currentTimeMillis());
        map.put(c, e);
        root.put("deviceCodes", map);
    }

    /** 当前设备登录后，把本机识别码和账号 ID 绑定到公开桶，供“识别码找回 ID”。 */
    public static Result bindCurrentDeviceCode(Context ctx) {
        Result r = new Result();
        try {
            String uid = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
                    .getString("user", "");
            if (!uid.matches("\\d{8}")) {
                r.status = NO_ACCOUNT;
                r.message = "本机还没有登录云账号";
                return r;
            }
            JSONObject root = readRoot();
            JSONObject all = accounts(root);
            JSONObject a = findAccount(all, uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                r.message = "云账号不存在";
                return r;
            }
            String dk = deviceKey(ctx);
            bindDeviceCode(root, deviceRecoveryCode(ctx), dk, uid);
            touchDevice(a, dk);
            all.put(key(uid), a);
            root.put("accounts", all);
            writeRoot(root);
            r.status = OK;
            r.id = uid;
            r.deviceOk = true;
            r.message = "识别码已绑定本机账号";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    /** v358：根据本机/任一设备的识别码查找它登录过的账号 ID，不要求输入密码。 */
    public static Result findAccountByDeviceCode(Context ctx, String rawCode) {
        Result r = new Result();
        try {
            String code = normalizeDeviceCode(rawCode);
            if (code.length() == 0) {
                r.status = NO_ACCOUNT;
                r.message = "识别码格式不对，应为 8 位字母数字";
                return r;
            }
            // 如果输入的就是本机识别码，先确保当前登录账号已经绑定，旧账号也能被查到。
            if (code.equals(deviceRecoveryCode(ctx))) {
                try { bindCurrentDeviceCode(ctx); } catch (Throwable ignored) { }
            }
            JSONObject root = readRoot();
            JSONObject map = root.optJSONObject("deviceCodes");
            JSONObject e = map == null ? null : map.optJSONObject(code);
            if (e == null) {
                r.status = NO_ACCOUNT;
                r.message = "这个识别码还没有关联账号，请先用该设备登录一次";
                return r;
            }
            String uid = e.optString("account", "");
            if (uid.length() != 8) {
                JSONArray list = e.optJSONArray("accounts");
                uid = list == null || list.length() == 0 ? "" : list.optString(0, "");
            }
            JSONObject a = findAccount(accounts(root), uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                r.message = "识别码对应的云账号不存在";
                return r;
            }
            String dk = deviceKey(ctx);
            r.status = OK;
            r.id = uid;
            r.nick = a.optString("nickPub", "");
            r.phoneMask = a.optString("phoneMask", "");
            r.deviceOk = (dk.length() > 0 && dk.equals(e.optString("key", "")))
                    || deviceKnown(ctx, a, uid);
            r.message = r.deviceOk
                    ? "已找到账号，本机登录过该账号，可以找回"
                    : "已找到账号，但本机没有登录过，不能找回";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    private static String randomHex(int bytes) {
        try {
            byte[] b = new byte[bytes];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x & 0xFF));
            return sb.toString();
        } catch (Throwable t) {
            return String.valueOf(System.currentTimeMillis());
        }
    }

    private static String sha256Hex(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(text.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b & 0xFF));
        return sb.toString();
    }

    /** 登录/注册成功时把本机指纹写进账号；同一个账号最多保留 24 台设备。 */
    private static void touchDevice(JSONObject a, String dk) throws Exception {
        if (dk == null || dk.length() == 0) return;
        JSONArray old = a.optJSONArray("devices");
        JSONArray out = new JSONArray();
        if (old != null) {
            for (int i = 0; i < old.length(); i++) {
                String x = old.optString(i, "");
                if (x.length() > 0 && !x.equals(dk)) out.put(x);
                if (out.length() >= 23) break;
            }
        }
        out.put(dk);
        a.put("devices", out);
    }

    private static boolean deviceAllowed(JSONObject a, String dk) {
        if (dk == null || dk.length() == 0) return false;
        JSONArray ds = a == null ? null : a.optJSONArray("devices");
        if (ds == null) return false;
        for (int i = 0; i < ds.length(); i++) {
            if (dk.equals(ds.optString(i, ""))) return true;
        }
        return false;
    }

    /** v357：旧账号没有 devices 字段时，本机保留的 user 记录同样算“登录过”。 */
    private static boolean deviceKnown(Context ctx, JSONObject a, String uid) {
        if (deviceAllowed(a, deviceKey(ctx))) return true;
        try {
            SharedPreferences sp = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
            return uid.equals(sp.getString("user", ""));
        } catch (Throwable t) {
            return false;
        }
    }

    /** 手机号只存规范化数字；查询索引用 SHA-256，不在公开桶里放明文号码。 */
    public static String normalizePhone(String raw) {
        if (raw == null) return "";
        String p = raw.replace(" ", "").replace("-", "").trim();
        if (p.startsWith("+86")) p = p.substring(3);
        if (p.startsWith("86") && p.length() == 13) p = p.substring(2);
        return p.matches("\\d{11}") ? p : "";
    }

    private static String phoneKey(String phone) throws Exception {
        return sha256Hex("yumi-phone:" + phone);
    }

    public static String maskPhone(String phone) {
        String p = normalizePhone(phone);
        if (p.length() != 11) return "";
        return p.substring(0, 3) + "****" + p.substring(7);
    }

    private static String findPhoneAccountId(JSONObject root, String phone) throws Exception {
        JSONObject phones = root.optJSONObject("phones");
        if (phones == null) return "";
        return phones.optString(phoneKey(normalizePhone(phone)), "");
    }

    /** 本机快照：收藏 / 歌单（名称、歌曲、封面）/ 最近播放 / 昵称头像。 */
    public static JSONObject localSnapshot(Context ctx, String user) {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences fav = ctx.getSharedPreferences("yumi_favs", Context.MODE_PRIVATE);
            SharedPreferences rec = ctx.getSharedPreferences("yumi_recent", Context.MODE_PRIVATE);
            SharedPreferences acct = ctx.getSharedPreferences("yumi_acct_" + user, Context.MODE_PRIVATE);
            o.put("fav", fav.getString("list", ""));
            o.put("recent", rec.getString("list", ""));
            o.put("favDeleted", new FavoritesStore(ctx).deletedJson());

            PlaylistStore ps = new PlaylistStore(ctx);
            List<String> names = ps.names();
            StringBuilder sb = new StringBuilder();
            JSONObject plData = new JSONObject();
            JSONObject plCovers = new JSONObject();
            for (String name : names) {
                if (name == null || name.length() == 0) continue;
                if (sb.length() > 0) sb.append('\u0001');
                sb.append(name);
                JSONArray songs = songsToJson(ps.songsOf(name));
                plData.put(name, songs);
                String cover = ps.coverOf(name);
                if (cover != null && cover.length() > 0) plCovers.put(name, cover);
            }
            o.put("playlists", sb.toString());
            o.put("plData", plData.toString());
            o.put("plCovers", plCovers.toString());
            o.put("plDeleted", ps.deletedString());
            o.put("plDeletedAt", ps.deletedAtJson());
            o.put("plAddedAt", ps.addedAtJson());
            o.put("plSongsDeleted", ps.songsDeletedJson());
            o.put("trash", new yumi.music.store.TrashStore(ctx, user == null ? "" : user).exportJson());

            o.put("nick", acct.getString("nick", user));
            o.put("avatar", acct.getString("avatar", ""));
            o.put("phone", acct.getString("phone", ""));
            o.put("bio", acct.getString("bio", ""));
            o.put("region", acct.getString("region", ""));
            o.put("prefs", acct.getString("prefs", ""));
            // 资料修改时间单独记录，避免 updated=now 让旧头像/etc 在拉取合并时压过云端新值。
            o.put("profileUpdated", acct.getLong("profile_updated", 0L));
            o.put("profileTimes", acct.getString("profile_times", ""));
            o.put("plDeleted", new PlaylistStore(ctx).deletedString());
            o.put("updated", System.currentTimeMillis());
        } catch (Exception e) {
        }
        return o;
    }

    /**
     * v357：找回专用快照。当前登录的就是该账号时用本机全局收藏；否则读该账号上次
     * 落盘的 yumi_acct_<id>，避免把另一个账号的收藏写进被找回账号。
     */
    public static JSONObject accountSnapshot(Context ctx, String user) {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences account = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE);
            String current = account.getString("user", "");
            SharedPreferences acct = ctx.getSharedPreferences("yumi_acct_" + user, Context.MODE_PRIVATE);
            String fav;
            String pl;
            String recent;
            if (user != null && user.equals(current)) {
                // 当前账号直接用完整本机快照，包含歌单歌曲/封面，找回密码不会丢歌单内容。
                JSONObject full = localSnapshot(ctx, user);
                if (full.length() > 0) {
                    full.put("nick", acct.getString("nick", user));
                    return full;
                }
                fav = ctx.getSharedPreferences("yumi_favs", Context.MODE_PRIVATE).getString("list", "");
                pl = new PlaylistStore(ctx).namesString();
                recent = ctx.getSharedPreferences("yumi_recent", Context.MODE_PRIVATE).getString("list", "");
            } else {
                if (!acct.contains("nick") && !acct.contains("fav")
                        && !acct.contains("playlists") && !acct.contains("phone")
                        && !acct.contains("avatar")) {
                    return new JSONObject();
                }
                fav = acct.getString("fav", "");
                pl = acct.getString("playlists", "");
                recent = acct.getString("recent", "");
            }
            o.put("fav", fav);
            o.put("playlists", pl);
            o.put("recent", recent);
            o.put("plData", "{}");
            o.put("plCovers", "{}");
            o.put("nick", acct.getString("nick", ""));
            o.put("avatar", acct.getString("avatar", ""));
            o.put("phone", acct.getString("phone", ""));
            o.put("profileUpdated", acct.getLong("profile_updated", 0L));
            o.put("updated", System.currentTimeMillis());
        } catch (Exception e) {
        }
        return o;
    }

    /** 歌单三件套的签名：名称 + 歌曲 + 封面，任何一项变化都算本机改动。 */
    public static String playlistSignature(String names, String data, String covers) {
        return normalizeText(names) + "\u0002" + normalizePlData(data) + "\u0002"
                + normalizePlCovers(covers);
    }

    public static String playlistSignature(JSONObject o) {
        if (o == null) return playlistSignature("", "", "");
        return playlistSignature(o.optString("playlists", ""),
                o.optString("plData", ""), o.optString("plCovers", ""));
    }

    private static String normalizeText(String s) {
        return s == null ? "" : s;
    }

    private static String normalizePlData(String s) {
        return s == null || s.trim().length() == 0 ? "{}" : s;
    }

    private static String normalizePlCovers(String s) {
        return s == null || s.trim().length() == 0 ? "{}" : s;
    }

    private static JSONArray songsToJson(List<Song> list) {
        JSONArray arr = new JSONArray();
        if (list == null) return arr;
        try {
            for (Song s : list) {
                if (s == null) continue;
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("source", s.source == null || s.source.length() == 0 ? "netease" : s.source);
                o.put("sid", s.sid == null ? "" : s.sid);
                o.put("name", s.name == null ? "" : s.name);
                o.put("artist", s.artist == null ? "" : s.artist);
                o.put("album", s.album == null ? "" : s.album);
                o.put("picUrl", s.picUrl == null ? "" : s.picUrl);
                o.put("dt", s.durationMs);
                o.put("vip", s.vip);
                o.put("local", s.localPath == null ? "" : s.localPath);
                o.put("force", s.forceUnlock);
                arr.put(o);
            }
        } catch (Exception e) {
        }
        return arr;
    }

    private static JSONObject parseObject(String raw) {
        if (raw == null || raw.trim().length() == 0) return new JSONObject();
        try {
            JSONObject o = new JSONObject(raw);
            return o == null ? new JSONObject() : o;
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    private static JSONArray parseArray(String raw) {
        if (raw == null || raw.trim().length() == 0) return new JSONArray();
        try {
            JSONArray a = new JSONArray(raw);
            return a == null ? new JSONArray() : a;
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    /**
     * v373：登录/首次升级时把本机和云端做一次并集迁移。
     * 之后使用严格的“本机改动优先 / 云端改动拉取”策略，删除也能同步。
     */
    public static JSONObject mergeSnapshots(JSONObject local, JSONObject remote) {
        JSONObject out = new JSONObject();
        JSONObject l = local == null ? new JSONObject() : local;
        JSONObject r = remote == null ? new JSONObject() : remote;
        try {
            Iterator<String> it = r.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, r.opt(k));
            }
            String deleted = mergeDeletedJson(l.optString("favDeleted", "[]"),
                    r.optString("favDeleted", "[]"));
            String fav = mergeFavJson(l.optString("fav", ""),
                    r.optString("fav", ""), deleted);
            deleted = pruneDeletedJson(deleted, fav);
            out.put("favDeleted", deleted);
            out.put("fav", fav);
            // 云端最近播放顺序优先，本机独有的旧记录追加在后面。
            out.put("recent", mergeRecentJson(r.optString("recent", ""),
                    l.optString("recent", "")));
            String plDeleted = mergeDeletedNames(l.optString("plDeleted", ""),
                    r.optString("plDeleted", ""));
            JSONObject addedMap = mergeTimeMaps(l.optString("plAddedAt", "{}"),
                    r.optString("plAddedAt", "{}"));
            JSONObject deletedMap = mergeTimeMaps(l.optString("plDeletedAt", "{}"),
                    r.optString("plDeletedAt", "{}"));
            // 旧版本墓碑没有时间：记为很早以前，让此后新建/找回的歌单可以覆盖它。
            for (String gone : splitNames(plDeleted)) {
                if (!deletedMap.has(gone)) {
                    try { deletedMap.put(gone, 1L); } catch (Throwable ignored) { }
                }
            }
            String candidateNames = mergeNames(l.optString("playlists", ""),
                    r.optString("playlists", ""));
            List<String> activeNames = new ArrayList<String>();
            List<String> deletedNames = new ArrayList<String>();
            for (String n : splitNames(candidateNames)) {
                long addAt = addedMap.optLong(n, 0L);
                long delAt = deletedMap.optLong(n, 0L);
                if (delAt > 0 && addAt <= delAt) deletedNames.add(n);
                else activeNames.add(n);
            }
            String names = joinNames(activeNames);
            String deletedOut = joinNames(deletedNames);
            JSONObject plData = mergePlaylistData(l.optString("plData", ""),
                    r.optString("plData", ""), names);
            JSONObject songDeleted = mergeSongDeleted(l.optString("plSongsDeleted", "{}"),
                    r.optString("plSongsDeleted", "{}"));
            plData = filterDeletedSongs(plData, songDeleted);
            JSONObject plCovers = mergePlaylistCovers(l.optString("plCovers", ""),
                    r.optString("plCovers", ""), names);
            out.put("playlists", names);
            out.put("plData", plData.toString());
            out.put("plCovers", plCovers.toString());
            out.put("plDeleted", deletedOut);
            out.put("plDeletedAt", deletedMap.toString());
            out.put("plAddedAt", addedMap.toString());
            out.put("plSongsDeleted", songDeleted.toString());
            out.put("trash", yumi.music.store.TrashStore.merge(
                    l.optString("trash", ""), r.optString("trash", "")));
            // 2.10.39：MIYO 好友名片、隐私状态与好友私信全部并入加密云快照，按消息内容去重合并。
            String social = yumi.music.MiyoSocialStore.mergeSnapshots(
                    l.optString("social", ""), r.optString("social", ""));
            if (social.length() > 0) out.put("social", social);

            long lp = l.optLong("profileUpdated", 0L);
            long rp = r.optLong("profileUpdated", r.optLong("updated", 0L));
            JSONObject lt = profileTimes(l);
            JSONObject rt = profileTimes(r);
            JSONObject mt = new JSONObject();
            String[] profileKeys = {"nick", "avatar", "phone", "bio", "region", "prefs"};
            for (String key : profileKeys) {
                long lfield = lt.has(key) ? lt.optLong(key, 0L) : lp;
                long rfield = rt.has(key) ? rt.optLong(key, 0L) : rp;
                String lv = l.optString(key, "");
                String rv = r.optString(key, "");
                String pick;
                if (lfield <= 0L && rfield <= 0L) {
                    pick = rv.length() > 0 ? rv : lv;
                } else if (lfield > 0L && lfield >= rfield) {
                    pick = lv;
                } else {
                    pick = rv;
                }
                out.put(key, pick);
                mt.put(key, Math.max(lfield, rfield));
            }
            out.put("profileTimes", mt.toString());
            out.put("profileUpdated", Math.max(lp, rp));
            out.put("updated", System.currentTimeMillis());
        } catch (Throwable t) {
        }
        return out;
    }

    private static JSONObject profileTimes(JSONObject snapshot) {
        JSONObject t = new JSONObject();
        try {
            String raw = snapshot == null ? "" : snapshot.optString("profileTimes", "");
            if (raw.length() > 0) t = new JSONObject(raw);
        } catch (Throwable ignored) { }
        return t;
    }

    private static JSONObject ensureProfileTimes(JSONObject snapshot, long fallback) {
        JSONObject t = profileTimes(snapshot);
        String[] keys = {"nick", "avatar", "phone", "bio", "region", "prefs"};
        for (String key : keys) {
            if (!t.has(key)) {
                try { t.put(key, fallback); } catch (Throwable ignored) { }
            }
        }
        return t;
    }

    private static String mergeDeletedNames(String local, String remote) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<String>();
        String[] srcs = {local, remote};
        for (String raw : srcs) {
            if (raw == null || raw.length() == 0) continue;
            for (String x : raw.split("\u0001")) if (x != null && x.trim().length() > 0) set.add(x.trim());
        }
        StringBuilder sb = new StringBuilder();
        for (String x : set) {
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(x);
        }
        return sb.toString();
    }

    private static String filterDeletedNames(String names, String deleted) {
        List<String> gone = splitNames(deleted);
        String out = names == null ? "" : names;
        for (String n : gone) {
            if (n.length() == 0) continue;
            out = ("\u0001" + out + "\u0001").replace("\u0001" + n + "\u0001", "\u0001");
            if (out.startsWith("\u0001")) out = out.substring(1);
            if (out.endsWith("\u0001")) out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private static JSONObject mergeTimeMaps(String a, String b) {
        JSONObject out = new JSONObject();
        String[] srcs = {a, b};
        for (String raw : srcs) {
            try {
                JSONObject o = new JSONObject(raw == null || raw.trim().length() == 0 ? "{}" : raw);
                Iterator<String> it = o.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    long v = o.optLong(k, 0L);
                    if (v > out.optLong(k, 0L)) out.put(k, v);
                }
            } catch (Throwable ignored) { }
        }
        return out;
    }

    private static String joinNames(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String x : list) {
            if (x == null || x.length() == 0) continue;
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(x);
        }
        return sb.toString();
    }

    /** 歌单内歌曲墓碑：同名歌单下按歌曲 key 取最晚的删除时间。 */
    private static JSONObject mergeSongDeleted(String a, String b) {
        JSONObject out = new JSONObject();
        String[] srcs = {a, b};
        for (String raw : srcs) {
            try {
                JSONObject map = new JSONObject(raw == null || raw.trim().length() == 0 ? "{}" : raw);
                Iterator<String> names = map.keys();
                while (names.hasNext()) {
                    String playlist = names.next();
                    JSONArray arr = map.optJSONArray(playlist);
                    if (arr == null) continue;
                    JSONObject target = out.optJSONObject(playlist);
                    if (target == null) { target = new JSONObject(); out.put(playlist, target); }
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String k = songKey(o);
                        long at = o.optLong("at", 0L);
                        if (at > target.optLong(k, 0L)) target.put(k, at);
                    }
                }
            } catch (Throwable ignored) { }
        }
        return out;
    }

    private static JSONObject filterDeletedSongs(JSONObject data, JSONObject deleted) {
        JSONObject out = new JSONObject();
        if (data == null) return out;
        try {
            Iterator<String> names = data.keys();
            while (names.hasNext()) {
                String playlist = names.next();
                JSONArray arr = data.optJSONArray(playlist);
                if (arr == null) continue;
                JSONObject tomb = deleted == null ? null : deleted.optJSONObject(playlist);
                JSONArray kept = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    long deadAt = tomb == null ? 0L : tomb.optLong(songKey(o), 0L);
                    // 重新加入的歌曲带更新的 at，晚于删除时间就保留。
                    if (deadAt > 0L && o.optLong("at", 0L) <= deadAt) continue;
                    kept.put(o);
                }
                out.put(playlist, kept);
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static JSONObject mergePlaylistData(String localRaw, String remoteRaw, String names) {
        JSONObject out = new JSONObject();
        JSONObject local = parseObject(localRaw);
        JSONObject remote = parseObject(remoteRaw);
        List<String> list = splitNames(names);
        for (String name : list) {
            JSONArray arr = new JSONArray();
            HashSet<String> ids = new HashSet<String>();
            // 兼容 2.10.61~2.10.86 旧版快照里被二次编码成字符串的 plData 歌曲数组。
            JSONArray la = playlistSongArray(local, name);
            JSONArray ra = playlistSongArray(remote, name);
            appendSongs(arr, ids, la);
            appendSongs(arr, ids, ra);
            try { out.put(name, arr); } catch (Exception e) { }
        }
        return out;
    }

    /** 读取歌单歌曲数组；兼容旧版把数组写成 JSON 字符串的快照。 */
    private static JSONArray playlistSongArray(JSONObject root, String name) {
        if (root == null || name == null) return null;
        JSONArray direct = root.optJSONArray(name);
        if (direct != null) return direct;
        Object raw = root.opt(name);
        if (raw instanceof String) {
            String s = ((String) raw).trim();
            if (s.startsWith("[")) {
                try { return new JSONArray(s); } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    private static void appendSongs(JSONArray out, HashSet<String> ids, JSONArray src) {
        if (src == null) return;
        for (int i = 0; i < src.length(); i++) {
            JSONObject o = src.optJSONObject(i);
            if (o == null) continue;
            long id = o.optLong("id");
            String key = id != 0 ? ("i" + id) : ("n" + o.optString("name", "")
                    + "|" + o.optString("artist", ""));
            if (ids.contains(key)) continue;
            ids.add(key);
            out.put(o);
        }
    }

    private static JSONObject mergePlaylistCovers(String localRaw, String remoteRaw,
                                                  String names) {
        JSONObject out = new JSONObject();
        JSONObject local = parseObject(localRaw);
        JSONObject remote = parseObject(remoteRaw);
        for (String name : splitNames(names)) {
            String lv = local.optString(name, "");
            String rv = remote.optString(name, "");
            String v = lv.length() > 0 ? lv : rv;
            if (v.length() > 0) {
                try { out.put(name, v); } catch (Exception e) { }
            }
        }
        return out;
    }

    private static List<String> splitNames(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.length() == 0) return out;
        String[] arr = raw.split("\u0001");
        for (String s : arr) {
            if (s != null && s.length() > 0) out.add(s);
        }
        return out;
    }

    /**
     * 把云端的歌单三件套完整落到本机：名称、歌曲、封面。
     * 旧数据没有 plData 时只替换名称，避免把本机歌单歌曲误清空。
     */
    public static void applyPlaylistPayload(Context ctx, String names, String dataRaw,
                                            String coversRaw) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences("yumi_playlists", Context.MODE_PRIVATE);
            PlaylistStore ps = new PlaylistStore(ctx);
            List<String> keep = splitNames(names);
            List<String> gone = ps.deleted();
            for (int i = keep.size() - 1; i >= 0; i--) {
                if (gone.contains(keep.get(i))) keep.remove(i);
            }
            StringBuilder kb = new StringBuilder();
            for (String n : keep) {
                if (kb.length() > 0) kb.append('\u0001');
                kb.append(n);
            }
            names = kb.toString();
            HashSet<String> keys = new HashSet<String>(keep);
            SharedPreferences.Editor ed = sp.edit();
            Map<String, ?> all = sp.getAll();
            for (String key : all.keySet()) {
                if ("names".equals(key)) continue;
                if (key.startsWith("songs_")) {
                    String n = key.substring("songs_".length());
                    if (!keys.contains(n)) ed.remove(key);
                } else if (key.startsWith("cover_")) {
                    String n = key.substring("cover_".length());
                    if (!keys.contains(n)) ed.remove(key);
                }
            }
            ed.putString("names", names == null ? "" : names);

            boolean hasData = dataRaw != null && dataRaw.trim().length() > 0
                    && dataRaw.trim().length() > 2;
            if (hasData) {
                JSONObject data = parseObject(dataRaw);
                for (String name : keep) {
                    JSONArray arr = data.optJSONArray(name);
                    ed.putString("songs_" + name, arr == null ? "" : arr.toString());
                }
            }

            boolean hasCovers = coversRaw != null && coversRaw.trim().length() > 0
                    && coversRaw.trim().length() > 2;
            if (hasCovers) {
                JSONObject covers = parseObject(coversRaw);
                for (String name : keep) {
                    String cover = covers.optString(name, "");
                    if (cover.length() > 0) ed.putString("cover_" + name, cover);
                    else ed.remove("cover_" + name);
                }
            }
            ed.apply();
        } catch (Throwable t) {
        }
    }

    /**
     * 创建云账号：只校验昵称非空，不校验昵称重复；ID 由服务器端随机生成并保证唯一。
     * 成功后 Result.id 即用户今后登录用的 8 位 ID。
     */
    public static Result register(Context ctx, String nick, String pwd, JSONObject snapshot) {
        Result r = new Result();
        try {
            String n = nick == null ? "" : nick.trim();
            if (n.length() == 0) {
                r.status = NETWORK;
                r.message = "请输入昵称";
                return r;
            }
            JSONObject root = readRoot();
            JSONObject all = accounts(root);
            String id = newId(all);
            String salt = newSalt();
            JSONObject a = new JSONObject();
            a.put("id", id);
            a.put("salt", salt);
            a.put("pwd", hash(pwd, salt));
            a.put("created", System.currentTimeMillis());
            a.put("updated", System.currentTimeMillis());
            a.put("nickPub", n);
            touchDevice(a, deviceKey(ctx));
            JSONObject snap = snapshot != null ? snapshot : new JSONObject();
            snap.put("id", id);
            snap.put("nick", n);
            snap.put("updated", System.currentTimeMillis());
            seal(a, snap, pwd, salt);
            all.put(key(id), a);
            bindDeviceCode(root, deviceRecoveryCode(ctx), deviceKey(ctx), id);
            root.put("accounts", all);
            writeRoot(root);
            r.status = OK;
            r.id = id;
            r.nick = n;
            r.account = snap;
            r.message = "云账号已创建，ID " + id;
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    /** 用 8 位 ID + 密码登录，返回解密后的云端快照；不覆盖本地，由调用方合并。 */
    public static Result login(Context ctx, String idOrPhone, String pwd) {
        Result r = new Result();
        try {
            String raw = idOrPhone == null ? "" : idOrPhone.trim();
            JSONObject root = readRoot();
            JSONObject all = accounts(root);
            String uid;
            boolean byPhone = raw.matches("\\d{11}");
            if (byPhone) {
                uid = findPhoneAccountId(root, raw);
                if (uid.length() == 0) {
                    r.status = NO_ACCOUNT;
                    r.message = "该手机号还没有绑定云账号";
                    return r;
                }
            } else {
                if (!raw.matches("\\d{8}")) {
                    r.status = NO_ACCOUNT;
                    r.message = "请输入 8 位云账号 ID 或 11 位手机号";
                    return r;
                }
                uid = raw;
            }
            JSONObject a = findAccount(all, uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                r.message = "云账号不存在";
                return r;
            }
            String salt = a.optString("salt", "");
            String saved = a.optString("pwd", "");
            if (salt.length() == 0 || saved.length() == 0
                    || !saved.equals(hash(pwd, salt))) {
                r.status = BAD_PASSWORD;
                r.message = "账号或密码不正确";
                return r;
            }
            JSONObject data = open(a, pwd);
            if (data == null) {
                r.status = CORRUPT;
                r.message = "云端数据校验失败，已阻止覆盖本机";
                return r;
            }
            data.put("id", uid);
            String nick = data.optString("nick", "");
            if (nick.length() == 0) nick = a.optString("nickPub", uid);
            data.put("nick", nick);
            // 登录是只读操作：以前未绑定设备会在这里把整份 root 回写云端，
            // 若读到的快照不是最新就会把旧快照复制成新帖，反而遮住其它设备刚同步的数据。
            // 设备找回功能已停用，不再在登录时写云。
            r.status = OK;
            r.id = uid;
            r.nick = nick;
            r.account = data;
            r.deviceOk = true;
            r.message = "登录成功";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    /**
     * v372：只读拉取，不写设备指纹、不碰云端 root。
     * 用于前台每 10 秒的跨设备增量同步；鉴权、解密和 login 完全一致。
     */
    public static Result pull(String idOrPhone, String pwd) {
        Result r = new Result();
        try {
            String raw = idOrPhone == null ? "" : idOrPhone.trim();
            JSONObject root = readRoot();
            JSONObject all = accounts(root);
            String uid;
            boolean byPhone = raw.matches("\\d{11}");
            if (byPhone) {
                uid = findPhoneAccountId(root, raw);
                if (uid.length() == 0) {
                    r.status = NO_ACCOUNT;
                    r.message = "该手机号还没有绑定云账号";
                    return r;
                }
            } else {
                if (!raw.matches("\\d{8}")) {
                    r.status = NO_ACCOUNT;
                    r.message = "请输入 8 位云账号 ID 或 11 位手机号";
                    return r;
                }
                uid = raw;
            }
            JSONObject a = findAccount(all, uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                r.message = "云账号不存在";
                return r;
            }
            String salt = a.optString("salt", "");
            String saved = a.optString("pwd", "");
            if (salt.length() == 0 || saved.length() == 0
                    || !saved.equals(hash(pwd, salt))) {
                r.status = BAD_PASSWORD;
                r.message = "账号或密码不正确";
                return r;
            }
            JSONObject data = open(a, pwd);
            if (data == null) {
                r.status = CORRUPT;
                r.message = "云端数据校验失败，已阻止覆盖本机";
                return r;
            }
            data.put("id", uid);
            String nick = data.optString("nick", "");
            if (nick.length() == 0) nick = a.optString("nickPub", uid);
            data.put("nick", nick);
            r.status = OK;
            r.id = uid;
            r.nick = nick;
            r.account = data;
            r.message = "已拉取云端快照";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    /** 查找可找回账号：只允许登录过该账号的设备；返回公开昵称/手机号掩码，不返回密文。 */
    public static Result inspectRecoverable(Context ctx, String id) {
        Result r = new Result();
        try {
            String uid = id == null ? "" : id.trim();
            if (!uid.matches("\\d{8}")) {
                r.status = NO_ACCOUNT;
                r.message = "识别码必须是 8 位数字";
                return r;
            }
            JSONObject root = readRoot();
            JSONObject a = findAccount(accounts(root), uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                r.message = "没有找到这个云账号";
                return r;
            }
            r.status = OK;
            r.id = uid;
            r.nick = a.optString("nickPub", "");
            r.phoneMask = a.optString("phoneMask", "");
            r.deviceOk = deviceKnown(ctx, a, uid);
            r.message = r.deviceOk ? "本机登录过该账号，可以找回" : "本机没有该账号的登录记录";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    /** 登录过的设备重置密码：用本机快照重新加密，旧密码随即失效，账号数据不丢。 */
    public static Result recover(Context ctx, String id, String newPwd, JSONObject snapshot) {
        Result r = new Result();
        try {
            String uid = id == null ? "" : id.trim();
            if (!uid.matches("\\d{8}")) {
                r.status = NO_ACCOUNT;
                r.message = "识别码必须是 8 位数字";
                return r;
            }
            if (newPwd == null || newPwd.length() < 4) {
                r.status = BAD_PASSWORD;
                r.message = "新密码至少 4 位";
                return r;
            }
            JSONObject root = readRoot();
            JSONObject all = accounts(root);
            JSONObject a = findAccount(all, uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                r.message = "没有找到这个云账号";
                return r;
            }
            if (!deviceKnown(ctx, a, uid)) {
                r.status = DEVICE_UNKNOWN;
                r.message = "这台设备没有登录过该账号，不能找回";
                return r;
            }
            if (snapshot == null || snapshot.length() == 0) {
                r.status = CORRUPT;
                r.message = "本机没有该账号的本地快照，暂不能找回";
                return r;
            }
            JSONObject data = snapshot;
            String nick = data.optString("nick", "");
            if (nick.length() == 0) nick = a.optString("nickPub", uid);
            data.put("id", uid);
            data.put("nick", nick);
            a.put("nickPub", nick);
            data.put("updated", System.currentTimeMillis());
            String salt = newSalt();
            a.put("salt", salt);
            a.put("pwd", hash(newPwd, salt));
            a.put("updated", System.currentTimeMillis());
            seal(a, data, newPwd, salt);
            bindDeviceCode(root, deviceRecoveryCode(ctx), deviceKey(ctx), uid);
            all.put(key(uid), a);
            root.put("accounts", all);
            writeRoot(root);
            r.status = OK;
            r.id = uid;
            r.nick = nick;
            r.account = data;
            r.deviceOk = true;
            r.message = "密码已重置，账号已找回";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    /** 收藏数组按歌曲 id 并集去重；坏数据时保留较新的本机串。 */
    private static String songKey(JSONObject o) {
        long id = o.optLong("id");
        if (id != 0) {
            String src = o.optString("source", "");
            if (src.length() == 0) src = "netease";
            // 不同音源的数字 id 会撞车（网易云 / QQ / 酷我各有各的编号），必须把音源带上，
            // 否则云端合并会把另一平台的同编号收藏当成重复项覆盖掉。
            return "i" + src + ":" + id;
        }
        return "n" + yumi.music.model.SongKey.norm(o.optString("name", ""))
                + "|" + yumi.music.model.SongKey.norm(o.optString("artist", ""));
    }

    /**
     * v441：收藏用跨音源身份键。同一首歌在网易云 / QQ / 酷我收藏时严格 key 不同，
     * 但本机展示会用 SongKey.same 去重成一首；如果云端合并与删除墓碑仍按严格 key，
     * 一端取消收藏后另一端音源的重复记录会复活。收藏合并、墓碑与内容比较统一使用跨源键。
     */
    private static String favKey(JSONObject o) {
        if (o == null) return "";
        try {
            yumi.music.model.Song s = new yumi.music.model.Song();
            s.id = o.optLong("id");
            s.source = o.optString("source", "netease");
            s.sid = o.optString("sid", "");
            s.name = o.optString("name", "");
            s.artist = o.optString("artist", "");
            String identity = yumi.music.model.SongKey.identity(s);
            if (identity.length() > 0) return "x" + identity;
        } catch (Throwable ignored) { }
        return songKey(o);
    }

    private static java.util.HashSet<String> favKeysOf(String raw) {
        java.util.HashSet<String> out = new java.util.HashSet<String>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw == null || raw.length() == 0 ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(favKey(o));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static String mergeFavJson(String local, String remote, String deleted) {
        try {
            Map<String, Long> delAt = timesOf(deleted);
            LinkedHashMap<String, JSONObject> merged = new LinkedHashMap<String, JSONObject>();
            HashSet<String> localKeys = new HashSet<String>();
            try {
                JSONArray la = new JSONArray(local == null || local.length() == 0 ? "[]" : local);
                for (int i = 0; i < la.length(); i++) {
                    JSONObject lo = la.optJSONObject(i);
                    if (lo != null) localKeys.add(favKey(lo));
                }
            } catch (Throwable ignored) { }
            long syntheticBase = System.currentTimeMillis();
            String[] srcs = {local, remote};
            for (int si = 0; si < srcs.length; si++) {
                String raw = srcs[si];
                if (raw == null || raw.length() == 0) continue;
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String key = favKey(o);
                    // v392：云端有、本机没有、又没时间戳的记录，视为刚同步过来的新收藏，
                    // 给一个置顶时间；不再按“本机在前、云端追加”落到列表底部。
                    if (si == 1 && !localKeys.contains(key) && o.optLong("at", 0) == 0) {
                        try { o.put("at", syntheticBase - i); } catch (Throwable ignored) { }
                    }
                    JSONObject old = merged.get(key);
                    // 同一首歌两端都有时保留收藏时间较新的记录；跨音源重复收藏在这里合并成一条。
                    if (old == null) {
                        merged.put(key, o);
                    } else if (o.optLong("at", 0) > old.optLong("at", 0)) {
                        merged.put(key, o);
                    } else if (o.optLong("at", 0) == old.optLong("at", 0)
                            && "netease".equals(o.optString("source", ""))
                            && !"netease".equals(old.optString("source", ""))) {
                        // 同时间戳优先保留网易云条目，和本机默认播放源的记录保持一致。
                        merged.put(key, o);
                    }
                }
            }
            // v392：按收藏时间倒序，最新收藏必须在最上面。
            // 之前并集按“本机在前、云端追加”，手机端同步后新歌会被塞到列表底部。
            List<JSONObject> ordered = new ArrayList<JSONObject>(merged.values());
            Collections.sort(ordered, new Comparator<JSONObject>() {
                public int compare(JSONObject a, JSONObject b) {
                    long ta = a == null ? 0 : a.optLong("at", 0);
                    long tb = b == null ? 0 : b.optLong("at", 0);
                    if (tb > ta) return 1;
                    if (tb < ta) return -1;
                    return 0;
                }
            });
            JSONArray out = new JSONArray();
            for (JSONObject o : ordered) {
                if (o == null) continue;
                String key = favKey(o);
                Long deadAt = delAt.get(key);
                if (deadAt == null) deadAt = delAt.get(songKey(o));
                // 删除时间不早于收藏时间：删除优先；重新收藏更晚：允许复活。
                if (deadAt != null && o.optLong("at", 0) <= deadAt.longValue()) continue;
                out.put(o);
            }
            return out.toString();
        } catch (Throwable t) {
            return local != null && local.length() > 0 ? local : (remote == null ? "" : remote);
        }
    }

    private static String mergeDeletedJson(String local, String remote) {
        try {
            LinkedHashMap<String, JSONObject> merged = new LinkedHashMap<String, JSONObject>();
            String[] srcs = {local, remote};
            for (String raw : srcs) {
                if (raw == null || raw.length() == 0) continue;
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String key = favKey(o);
                    JSONObject old = merged.get(key);
                    // 同 key 的墓碑保留删除时间更晚的一条；跨音源重复墓碑合并成一条。
                    if (old == null || o.optLong("at", 0) >= old.optLong("at", 0)) {
                        merged.put(key, o);
                    }
                }
            }
            JSONArray out = new JSONArray();
            for (JSONObject o : merged.values()) out.put(o);
            return out.toString();
        } catch (Throwable t) {
            return local != null && local.length() > 0 ? local : (remote == null ? "[]" : remote);
        }
    }

    private static java.util.HashSet<String> keysOf(String raw) {
        java.util.HashSet<String> out = new java.util.HashSet<String>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw == null || raw.length() == 0 ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(songKey(o));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static String pruneDeletedJson(String deleted, String fav) {
        try {
            Map<String, Long> favAt = timesOf(fav);
            JSONArray arr = new JSONArray(deleted == null || deleted.length() == 0 ? "[]" : deleted);
            JSONArray out = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Long favTime = favAt.get(favKey(o));
                if (favTime == null) favTime = favAt.get(songKey(o));
                // 收藏时间晚于删除时间，说明用户重新收藏了，撤掉墓碑。
                if (favTime != null && favTime.longValue() > o.optLong("at", 0)) continue;
                out.put(o);
            }
            return out.toString();
        } catch (Throwable t) {
            return deleted == null || deleted.length() == 0 ? "[]" : deleted;
        }
    }

    private static Map<String, Long> timesOf(String raw) {
        Map<String, Long> out = new LinkedHashMap<String, Long>();
        try {
            JSONArray arr = new JSONArray(raw == null || raw.length() == 0 ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long at = o.optLong("at", 0);
                // 同时登记严格 key 与跨源 key：兼容旧版本写入的墓碑记录。
                String[] keys = {favKey(o), songKey(o)};
                for (String key : keys) {
                    Long old = out.get(key);
                    if (old == null || at > old.longValue()) out.put(key, at);
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    public static boolean sameFavContent(JSONObject a, JSONObject b) {
        if (a == null || b == null) return a == b;
        return favKeysOf(a.optString("fav", "")).equals(favKeysOf(b.optString("fav", "")))
                && favKeysOf(a.optString("favDeleted", "[]")).equals(favKeysOf(b.optString("favDeleted", "[]")));
    }

    public static boolean sameRecentContent(JSONObject a, JSONObject b) {
        if (a == null || b == null) return a == b;
        return keysOf(a.optString("recent", "")).equals(keysOf(b.optString("recent", "")));
    }

    private static String sortedKeysOf(String raw) {
        java.util.TreeSet<String> sorted = new java.util.TreeSet<String>(keysOf(raw));
        return sorted.toString();
    }

    /** 歌单名、每个歌单内歌曲集合（按跨源身份）一致时返回 true。 */
    public static boolean samePlaylistContent(JSONObject a, JSONObject b) {
        if (a == null || b == null) return a == b;
        try {
            java.util.TreeSet<String> an = new java.util.TreeSet<String>(splitNames(a.optString("playlists", "")));
            java.util.TreeSet<String> bn = new java.util.TreeSet<String>(splitNames(b.optString("playlists", "")));
            if (!an.equals(bn)) return false;
            JSONObject ad = parseObject(a.optString("plData", "{}"));
            JSONObject bd = parseObject(b.optString("plData", "{}"));
            for (String n : an) {
                JSONArray aa = playlistSongArray(ad, n);
                JSONArray ba = playlistSongArray(bd, n);
                String ak = sortedKeysOf(aa == null ? "[]" : aa.toString());
                String bk = sortedKeysOf(ba == null ? "[]" : ba.toString());
                if (!ak.equals(bk)) return false;
            }
            return true;
        } catch (Throwable t) {
            return a.toString().equals(b.toString());
        }
    }

    /** 最近播放按歌曲 id 并集去重，按播放时间倒序，最多 50 首。 */
    public static String mergeRecentJson(String local, String remote) {
        try {
            LinkedHashMap<String, JSONObject> merged = new LinkedHashMap<String, JSONObject>();
            String[] srcs = {local, remote};
            for (String raw : srcs) {
                if (raw == null || raw.length() == 0) continue;
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String key = songKey(o);
                    JSONObject old = merged.get(key);
                    if (old == null || o.optLong("at", 0) > old.optLong("at", 0)) {
                        merged.put(key, o);
                    }
                }
            }
            List<JSONObject> list = new ArrayList<JSONObject>(merged.values());
            Collections.sort(list, new Comparator<JSONObject>() {
                public int compare(JSONObject a, JSONObject b) {
                    long x = a.optLong("at", 0);
                    long y = b.optLong("at", 0);
                    return x == y ? 0 : (x > y ? -1 : 1);
                }
            });
            JSONArray out = new JSONArray();
            for (int i = 0; i < list.size() && i < 50; i++) out.put(list.get(i));
            return out.toString();
        } catch (Throwable t) {
            return local != null && local.length() > 0 ? local : (remote == null ? "" : remote);
        }
    }

    /** 歌单名以 \u0001 分隔，并集去重。 */
    private static String mergeNames(String local, String remote) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<String>();
        String[] srcs = {local, remote};
        for (String raw : srcs) {
            if (raw == null || raw.length() == 0) continue;
            for (String x : raw.split("\u0001")) if (x != null && x.length() > 0) set.add(x);
        }
        StringBuilder sb = new StringBuilder();
        for (String x : set) {
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(x);
        }
        return sb.toString();
    }

    /** 回写云端前先读当前云端并集，避免另一台设备的收藏被这次覆盖掉。 */
    private static JSONObject mergeForPush(JSONObject local, JSONObject remote) throws Exception {
        JSONObject out = new JSONObject();
        if (remote != null) {
            Iterator<String> it = remote.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, remote.opt(k));
            }
        }
        if (local != null) {
            Iterator<String> it = local.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, local.opt(k));
            }
        }
        return mergeSnapshots(local, remote);
    }

    /** 兼容旧调用：三类内容都视为本机最新。 */
    public static Result push(String id, String pwd, JSONObject snapshot) {
        return push(id, pwd, snapshot, true, true, true);
    }

    /**
     * v373：按类别增量推送。只有本机真正改过的类别才覆盖云端；
     * 其他类别保留云端最新内容，避免两台设备互相用旧快照覆盖。
     */
    public static Result push(String id, String pwd, JSONObject snapshot,
                              boolean dirtyFav, boolean dirtyRecent, boolean dirtyPlaylist) {
        Result r = new Result();
        String uid = id == null ? "" : id.trim();
        final int maxAttempts = 3;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            r = new Result();
            try {
                JSONObject root = readRoot();
                JSONObject all = accounts(root);
                JSONObject a = findAccount(all, uid);
                if (a == null) {
                    r.status = NO_ACCOUNT;
                    return r;
                }
                String salt = a.optString("salt", "");
                if (!a.optString("pwd", "").equals(hash(pwd, salt))) {
                    r.status = BAD_PASSWORD;
                    return r;
                }
                JSONObject remote = open(a, pwd);
                if (remote == null) {
                    r.status = CORRUPT;
                    r.message = "云端数据校验失败，已阻止覆盖";
                    return r;
                }
                JSONObject local = snapshot == null ? new JSONObject() : snapshot;
                JSONObject data = new JSONObject();
                Iterator<String> it = remote.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    data.put(k, remote.opt(k));
                }

                JSONObject merged = mergeSnapshots(local, data);
                if (dirtyFav || !data.has("fav")) {
                    // v374：推送也先与云端并集，绝不用本机列表覆盖另一台设备新增的收藏。
                    data.put("fav", merged.optString("fav", ""));
                    data.put("favDeleted", merged.optString("favDeleted", "[]"));
                } else if (!data.has("favDeleted")) {
                    data.put("favDeleted", local.optString("favDeleted", "[]"));
                }
                if (dirtyRecent || !data.has("recent")) {
                    // 最近播放：本地刚播的放最前，再接云端已有记录。
                    data.put("recent", mergeRecentJson(local.optString("recent", ""),
                            data.optString("recent", "")));
                }
                if (dirtyPlaylist || !data.has("playlists")) {
                    data.put("playlists", merged.optString("playlists", ""));
                    data.put("plData", merged.optString("plData", "{}"));
                    data.put("plCovers", merged.optString("plCovers", "{}"));
                    data.put("plDeleted", merged.optString("plDeleted", ""));
                    data.put("plDeletedAt", merged.optString("plDeletedAt", "{}"));
                    data.put("plAddedAt", merged.optString("plAddedAt", "{}"));
                    data.put("plSongsDeleted", merged.optString("plSongsDeleted", "{}"));
                }
                // 回收站与云端始终做并集：一端删除/找回，另一端打开回收站或同步后都能看到一致结果。
                data.put("trash", merged.optString("trash", local.optString("trash", "")));
                if (merged.has("social")) data.put("social", merged.optString("social", ""));

                // 资料按 profileUpdated 合并：本机刚改的昵称/头像/简介/手机号能推到云端，
                // 旧设备的旧资料不会反向覆盖新资料。
                String mergedNick = merged.optString("nick", data.optString("nick", ""));
                String mergedAvatar = merged.optString("avatar", data.optString("avatar", ""));
                String mergedPhone = merged.optString("phone", data.optString("phone", ""));
                data.put("nick", mergedNick);
                data.put("avatar", mergedAvatar);
                data.put("phone", mergedPhone);
                data.put("bio", merged.optString("bio", data.optString("bio", "")));
                data.put("profileUpdated", merged.optLong("profileUpdated", 0L));
                data.put("profileTimes", merged.optString("profileTimes", ""));
                if (mergedNick.length() > 0) a.put("nickPub", mergedNick);

                long now = System.currentTimeMillis();
                data.put("id", uid);
                data.put("updated", now);
                seal(a, data, pwd, salt);
                a.put("updated", now);
                all.put(key(uid), a);
                root.put("accounts", all);
                // 单次读取 + 单次写回：省掉写前第二次整份 feed 拉取，本机改动更快出现在云端。
                writeRootFast(root);
                r.status = OK;
                r.id = uid;
                r.account = data;
                r.message = "已加密同步到云端";
                return r;
            } catch (CloudConflictException ce) {
                r.status = NETWORK;
                r.message = "另一台设备刚刚同步，正在重新合并";
                YLog.log("cloud push conflict: 第 " + (attempt + 1) + " 次尝试遇到并发更新");
                if (attempt < maxAttempts - 1) {
                    try { Thread.sleep(220L + attempt * 260L); }
                    catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        r.message = "同步被中断，请重试";
                        return r;
                    }
                }
            } catch (Exception e) {
                r.status = NETWORK;
                r.message = e.getClass().getSimpleName()
                        + (e.getMessage() == null || e.getMessage().length() == 0
                        ? "" : " · " + e.getMessage());
                return r;
            }
        }
        r.status = NETWORK;
        if (r.message == null || r.message.length() == 0) {
            r.message = "多设备同时同步冲突，请稍后重试";
        }
        return r;
    }

    /**
     * v436：公开主页快照。只放用户主动公开的昵称/签名/地区/偏好和歌单摘要，
     * 不读加密账号内容，也不需要密码；私密歌单不会写进这个对象。
     */
    public static Result publishShowcase(String id, String pwd, JSONObject showcase) {
        Result r = new Result();
        try {
            String uid = id == null ? "" : id.trim();
            if (!uid.matches("\\d{8}")) {
                r.status = NO_ACCOUNT;
                r.message = "需要 8 位云账号 ID";
                return r;
            }
            JSONObject root = readRoot();
            JSONObject all = accounts(root);
            JSONObject a = findAccount(all, uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                r.message = "云账号不存在";
                return r;
            }
            String salt = a.optString("salt", "");
            if (!a.optString("pwd", "").equals(hash(pwd, salt))) {
                r.status = BAD_PASSWORD;
                r.message = "账号或密码不正确";
                return r;
            }
            JSONObject safe = showcase == null ? new JSONObject() : showcase;
            String nick = safe.optString("nick", "");
            if (nick.length() > 0) a.put("nickPub", nick);
            a.put("showcase", new JSONObject(safe.toString()));
            a.put("updated", System.currentTimeMillis());
            all.put(key(uid), a);
            root.put("accounts", all);
            writeRoot(root);
            r.status = OK;
            r.id = uid;
            r.account = safe;
            r.message = "公开主页已发布";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }

    /** 读取公开主页快照；调用方只拿展示字段，拿不到加密账号内容。 */
    public static JSONObject readShowcase(String id) {
        try {
            String uid = id == null ? "" : id.trim();
            if (!uid.matches("\\d{8}")) return null;
            JSONObject root = readRoot();
            JSONObject a = findAccount(accounts(root), uid);
            if (a == null) return null;
            JSONObject s = a.optJSONObject("showcase");
            if (s == null) return null;
            return new JSONObject(s.toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /** 兼容旧调用：不修改个人简介。 */
    /**
     * 账号桶里本来就存了注册时的公开昵称；搜索用户时直接读这份目录，
     * 不再只依赖 MIYO bootstrap。这样所有注册过的云账号都能被搜到。
     */
    public static List<JSONObject> publicProfiles(String keyword, int limit) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        String q = keyword == null ? "" : keyword.trim().toLowerCase();
        if (q.length() == 0) return out;
        try {
            JSONObject root = readRootFast();
            JSONObject all = accounts(root);
            java.util.Iterator<String> keys = all.keys();
            while (keys.hasNext() && out.size() < Math.max(1, limit)) {
                String k = keys.next();
                JSONObject a = all.optJSONObject(k);
                if (a == null) continue;
                String id = a.optString("id", k);
                String nick = a.optString("nickPub", "");
                String bio = a.optString("bioPub", "");
                if (id.length() == 0) continue;
                if (!id.toLowerCase().contains(q) && !nick.toLowerCase().contains(q)
                        && !bio.toLowerCase().contains(q)) continue;
                JSONObject o = new JSONObject();
                o.put("id", id);
                o.put("nick", nick.length() == 0 ? id : nick);
                o.put("bio", bio);
                o.put("seed", false);
                out.add(o);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static Result updateProfile(String id, String oldPwd, String newPwd,
                                       String nick, String avatar, String rawPhone) {
        return updateProfile(id, oldPwd, newPwd, nick, avatar, rawPhone, null);
    }

    /** 修改资料/密码时同步云端；oldPwd 为当前密码，newPwd 为空表示不改密码。 */
    public static Result updateProfile(String id, String oldPwd, String newPwd,
                                       String nick, String avatar, String rawPhone,
                                       String bio) {
        Result r = new Result();
        try {
            String uid = id == null ? "" : id.trim();
            JSONObject root = readRoot();
            JSONObject all = accounts(root);
            JSONObject a = findAccount(all, uid);
            if (a == null) {
                r.status = NO_ACCOUNT;
                return r;
            }
            String salt = a.optString("salt", "");
            if (salt.length() == 0
                    || !a.optString("pwd", "").equals(hash(oldPwd, salt))) {
                r.status = BAD_PASSWORD;
                return r;
            }
            JSONObject data = open(a, oldPwd);
            if (data == null) {
                r.status = CORRUPT;
                r.message = "云端数据校验失败";
                return r;
            }
            long oldProfileUpdated = data.optLong("profileUpdated", 0L);
            long profileNow = System.currentTimeMillis();
            JSONObject profileTimes = ensureProfileTimes(data, oldProfileUpdated);
            if (nick != null) {
                if (!nick.equals(data.optString("nick", ""))) profileTimes.put("nick", profileNow);
                data.put("nick", nick);
                a.put("nickPub", nick);
            }
            if (avatar != null) {
                if (!avatar.equals(data.optString("avatar", ""))) profileTimes.put("avatar", profileNow);
                data.put("avatar", avatar);
            }
            if (bio != null) {
                if (!bio.equals(data.optString("bio", ""))) profileTimes.put("bio", profileNow);
                data.put("bio", bio);
                a.put("bioPub", bio);
            }
            // v357：绑定手机号后可用手机号登录；公开桶只存号码哈希和掩码。
            // rawPhone 为 null 表示不改手机号，空字符串表示解绑清空。
            if (rawPhone != null) {
                String oldPhone = data.optString("phone", "");
                String rawPhoneTrim = rawPhone.trim();
                String phone = rawPhoneTrim.length() == 0 ? "" : normalizePhone(rawPhoneTrim);
                if (rawPhoneTrim.length() > 0 && phone.length() == 0) {
                    r.status = INVALID_PHONE;
                    r.message = "请输入 11 位手机号";
                    return r;
                }
                JSONObject phones = root.optJSONObject("phones");
                if (phones == null) phones = new JSONObject();
                String oldKey = a.optString("phoneHash", "");
                if (phone.length() == 0) {
                    if (oldKey.length() > 0 && uid.equals(phones.optString(oldKey, ""))) {
                        phones.remove(oldKey);
                    }
                    a.remove("phoneHash");
                    a.remove("phoneMask");
                    root.put("phones", phones);
                    if (!oldPhone.isEmpty()) profileTimes.put("phone", profileNow);
                    data.put("phone", "");
                } else {
                    String pkey = phoneKey(phone);
                    String owner = phones.optString(pkey, "");
                    if (owner.length() > 0 && !owner.equals(uid)) {
                        r.status = PHONE_TAKEN;
                        r.message = "这个手机号已绑定其他云账号";
                        return r;
                    }
                    if (oldKey.length() > 0 && !oldKey.equals(pkey)
                            && uid.equals(phones.optString(oldKey, ""))) {
                        phones.remove(oldKey);
                    }
                    phones.put(pkey, uid);
                    a.put("phoneHash", pkey);
                    a.put("phoneMask", maskPhone(phone));
                    root.put("phones", phones);
                    if (!phone.equals(oldPhone)) profileTimes.put("phone", profileNow);
                    data.put("phone", phone);
                }
            }
            data.put("profileTimes", profileTimes.toString());
            data.put("id", uid);
            data.put("profileUpdated", profileNow);
            data.put("updated", System.currentTimeMillis());
            if (newPwd != null && newPwd.length() > 0) {
                String newSalt = newSalt();
                a.put("salt", newSalt);
                a.put("pwd", hash(newPwd, newSalt));
                seal(a, data, newPwd, newSalt);
            } else {
                seal(a, data, oldPwd, salt);
            }
            a.put("updated", System.currentTimeMillis());
            all.put(key(uid), a);
            root.put("accounts", all);
            writeRoot(root);
            r.status = OK;
            r.id = uid;
            r.nick = nick == null ? data.optString("nick", "") : nick;
            r.account = data;
            r.message = "云端资料已加密更新";
        } catch (Exception e) {
            r.status = NETWORK;
            r.message = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().length() == 0
                    ? "" : " · " + e.getMessage());
        }
        return r;
    }
}
