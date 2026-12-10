package yumi.music;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;

/**
 * v263 在线升级（纯原生，无第三方库）。
 *
 * 更新清单（JSON）字段：
 *   versionCode  必填，整数，大于本机 BuildConfig.VERSION_CODE 才算新版本
 *   versionName  选填，展示用，如 "test_0.0.0.264"
 *   url          必填，APK 直链（https）
 *   size         选填，APK 字节数，用于校验下载完整性
 *   notes        选填，更新说明，\n 换行
 *   md5          选填，预留
 *
 * 清单地址可在「设置 → 关于 → 检测更新」长按修改（保存在 SharedPreferences），
 * 不填则走内置地址；v393 起并发请求所有候选清单，取 versionCode 最大的一份，
 * 不再“谁先成功就用谁”，避免备用旧清单把新版本盖掉。
 */
public class UpdateManager {

    /** 主清单：可变内容、固定地址（发版时整份覆盖写）
     *  v389：改用 json.extendsclass.com 的纯 JSON 端点；旧的
     *  extendsclass.com/api/json-storage 会被 CDN 缓存成“旧 JSON + 广告 HTML”，
     *  版本号永远停在旧值。 */
    public static final String DEFAULT_MANIFEST =
            "https://json.extendsclass.com/bin/aaabfcf";
    /** v393：备用清单改为主清单的另一个域名入口（同一个可写 bin，已验证 200）。
     *  旧 pages.dev 镜像停留在 v373，且 CDN 上的静态 JSON 不可覆盖；
     *  某些设备 json.extendsclass.com 被拦时会读到旧镜像，于是永远提示最新。
     *  这个入口和主清单内容始终一致，更新一次两边都生效。 */
    public static final String MIRROR_MANIFEST =
            "https://extendsclass.com/api/json-storage/bin/aaabfcf";

    private static final String PREF = "yumi_update";
    private static final String KEY_MANIFEST = "manifest_url";
    private static final String KEY_LAST_CHECK = "last_check";
    private static final String APK_NAME = "YUMI_MUSIC_update.apk";

    private static volatile boolean cancelFlag = false;

    /**
     * v353：当前版本的更新说明内置一份，离线/清单失败时「更新」页仍能显示。
     * 发版时同步修改这里与 update.json。
     */
    public static final String CURRENT_NOTES =
            "2.10.10：底栏合并分仓的液态玻璃选框——点按在手指位置亮起、长按可横移连续切换四栏，选中图标放大并带下划线；"
                    + "其余同 2.10.9（16 组音效拉开差异、播放页音效面板、搜索三标签、通知栏玻璃卡片）。";
    public static final String NOTES_2_10_9 =
            "2.10.9：16 组音效曲线整体拉开差异（低频/声场/齿音性格更明显），大播放页新增音效入口；"
                    + "设置页音效改两列网格并标注听感；搜索新增歌曲/歌手/用户三标签；"
                    + "通知栏改为液态玻璃卡片，Android 12+ 走系统背景模糊；加歌单弹窗加奶白雾面不再过度透明。";

    /** v393：可更新版本历史。检测更新时列出“比当前新”的全部版本，不再只跳最新版。 */
    public static class Release {
        public int versionCode;
        public String versionName;
        public String url;
        public long size;
        public String md5;
        public String notes;

        Release(int code, String name, String url, long size, String md5, String notes) {
            this.versionCode = code;
            this.versionName = name;
            this.url = url;
            this.size = size;
            this.md5 = md5;
            this.notes = notes;
        }
    }

    public static final Release[] RELEASES = {
            new Release(394, "test_0.0.0.394", "https://aka.doubaocdn.com/s/SH1zcS5uQU",
                    27858946L, "8c99127504521f88d60e1c7470088e8a", "v394：回滚版本，恢复稳定启动与播放。"),
            new Release(393, "test_0.0.0.393", "https://aka.doubaocdn.com/s/8dpFKFP64U",
                    27823267L, "55114a7e4392835af2b0da1ece048ed3",
                    "v393：一键全检新增 UI 审美审计；MAC 整套主题；VIP 曲目明确提示；检测更新并发取最高版本。"),
            new Release(392, "test_0.0.0.392", "https://aka.doubaocdn.com/s/qP6qBraB7L",
                    27622418L, "7eb6ff147c6cc09cbbdc92dfbb06582f",
                    "v392：合作歌手逐个可点；歌手名弱化为 12sp 文字；大播放页返回键改深色玻璃圆形箭头；官方跨源回退；收藏按时间倒序。"),
            new Release(391, "test_0.0.0.391", "https://aka.doubaocdn.com/s/sU7BFMcTsN",
                    27619063L, "c48b3e9c1dea57fbe9688483d40273e6",
                    "v391：会员歌直连兜底、403 坏链自动换源；大播放页返回键高对比；所有歌曲列表加定位按钮；歌单收藏换五角星。"),
            new Release(390, "test_0.0.0.390", "https://aka.doubaocdn.com/s/losTuMo26a",
                    27613490L, "c6f3135972d601a56cbcdb9e9382c629",
                    "v390：修复大播放页主题唱片不转；静态圆盘固定静止；旋转类封面自动开启动态，方封面自动关闭。"),
            new Release(389, "test_0.0.0.389", "https://aka.doubaocdn.com/s/8vLKGocbVq",
                    27613201L, "75d288f27d168aba871bf05c3f001f1e",
                    "v389：修复高配动态唱片停转；导入歌单取消 60 首上限；导入歌曲走官方音源。"),
    };

    /** 把内置版本条目转成下载器可用的 Info。 */
    public static Info infoOf(Release r) {
        Info i = new Info();
        i.versionCode = r.versionCode;
        i.versionName = r.versionName;
        i.url = r.url;
        i.size = r.size;
        i.notes = r.notes;
        i.source = "内置版本历史";
        return i;
    }

    /**
     * v421：为了允许历史版本覆盖安装，所有安装包的 versionCode 统一固定为 999999。
     * 版本新旧改按 versionName 末尾的构建号判断（test_0.0.0.421 -> 421）。
     */
    public static int buildNo(String versionName) {
        if (versionName == null) return 0;
        try {
            int end = versionName.length();
            int start = end;
            while (start > 0 && Character.isDigit(versionName.charAt(start - 1))) start--;
            if (start >= end) return 0;
            return Integer.parseInt(versionName.substring(start, end));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 新版本判断：优先按 versionName 构建号，取不到再退回 versionCode。 */
    public static boolean isNewer(Info info, String currentVersionName) {
        if (info == null) return false;
        int n = buildNo(info.versionName);
        if (n > 0) return n > buildNo(currentVersionName);
        return info.versionCode > BuildConfig.VERSION_CODE;
    }

    public static boolean isNewer(Release r, String currentVersionName) {
        if (r == null) return false;
        int n = buildNo(r.versionName);
        if (n > 0) return n > buildNo(currentVersionName);
        return r.versionCode > BuildConfig.VERSION_CODE;
    }

    /** 当前版本展示用，不再直接显示被固定的 versionCode。 */
    public static String currentLabel() {
        int n = buildNo(BuildConfig.VERSION_NAME);
        if (n > 0) return "v" + n;
        return "v" + BuildConfig.VERSION_CODE;
    }

    public static class Info {
        public int versionCode;
        public String versionName = "";
        public String url = "";
        public String notes = "";
        public long size = -1;
        public String source = "";
    }

    public interface CheckCallback {
        /** info 非空=拿到清单；error 非空=全部地址都失败（已整理成可读原因） */
        void onResult(Info info, String error);
    }

    public interface DownloadCallback {
        void onProgress(int percent, long done, long total);

        void onDone(File apk);

        void onError(String message);
    }

    // ---------------------------------------------------------------- 清单地址

    public static String customManifest(Context c) {
        try {
            String u = c.getSharedPreferences(PREF, 0).getString(KEY_MANIFEST, "");
            return (u == null) ? "" : u.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    public static void setCustomManifest(Context c, String url) {
        try {
            c.getSharedPreferences(PREF, 0).edit()
                    .putString(KEY_MANIFEST, (url == null) ? "" : url.trim()).commit();
        } catch (Throwable t) {
        }
    }

    public static void markChecked(Context c) {
        try {
            c.getSharedPreferences(PREF, 0).edit()
                    .putLong(KEY_LAST_CHECK, System.currentTimeMillis()).commit();
        } catch (Throwable t) {
        }
    }

    public static long lastCheck(Context c) {
        try {
            return c.getSharedPreferences(PREF, 0).getLong(KEY_LAST_CHECK, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String[] candidates(Context c) {
        ArrayList<String> list = new ArrayList<String>();
        String custom = customManifest(c);
        if (custom.length() > 0) list.add(custom);
        if (list.indexOf(DEFAULT_MANIFEST) < 0) list.add(DEFAULT_MANIFEST);
        if (list.indexOf(MIRROR_MANIFEST) < 0) list.add(MIRROR_MANIFEST);
        return list.toArray(new String[list.size()]);
    }

    // ------------------------------------------------------------------ 检查

    /** v393：后台并发请求所有清单，取 versionCode 最大的那份。
     *  旧逻辑“第一个成功就返回”，主清单超时、备用清单又停在旧版时，
     *  部分设备会一直提示当前已是最新。这里不再依赖顺序，也不会拿旧清单覆盖新清单。 */
    public static void check(final Context ctx, final CheckCallback cb) {
        new Thread(new Runnable() {
            public void run() {
                final String[] urls = candidates(ctx);
                final java.util.concurrent.ArrayBlockingQueue<Info> q =
                        new java.util.concurrent.ArrayBlockingQueue<Info>(urls.length + 1);
                final java.util.List<String> errors =
                        java.util.Collections.synchronizedList(new ArrayList<String>());
                final java.util.concurrent.CountDownLatch done =
                        new java.util.concurrent.CountDownLatch(urls.length);
                for (int i = 0; i < urls.length; i++) {
                    final String u = urls[i];
                    new Thread(new Runnable() {
                        public void run() {
                            try {
                                String raw = fetch(u, 4500, 6500);
                                Info info = parse(raw);
                                info.source = u;
                                q.offer(info);
                            } catch (Throwable t) {
                                errors.add(host(u) + "：" + reason(t));
                            } finally {
                                done.countDown();
                            }
                        }
                    }, "yumi-update-" + i).start();
                }
                try {
                    done.await(10000, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (Throwable ignored) { }
                Info best = null;
                while (true) {
                    Info x = q.poll();
                    if (x == null) break;
                    if (best == null) {
                        best = x;
                        continue;
                    }
                    int nb = buildNo(x.versionName);
                    int bb = buildNo(best.versionName);
                    if (nb > 0 && bb > 0) {
                        if (nb > bb) best = x;
                    } else if (x.versionCode > best.versionCode) {
                        best = x;
                    }
                }
                if (best != null) {
                    cb.onResult(best, null);
                    return;
                }
                StringBuilder log = new StringBuilder();
                for (int i = 0; i < errors.size(); i++) {
                    if (log.length() > 0) log.append("\n");
                    log.append(errors.get(i));
                }
                cb.onResult(null, log.toString());
            }
        }, "yumi-update-check").start();
    }

    public static Info parse(String raw) throws Exception {
        if (raw == null) throw new Exception("清单为空");
        // 部分免费清单托管会在 JSON 前后塞广告 HTML（里面也有花括号），
        // 所以逐个完整对象试解析，只认带 versionCode + APK 地址的那个。
        int from = 0;
        String last = null;
        while (from < raw.length()) {
            String json = extractFirstObject(raw, from);
            if (json == null) break;
            try {
                JSONObject o = new JSONObject(json);
                Info info = new Info();
                info.versionCode = o.optInt("versionCode", o.optInt("version_code", 0));
                info.versionName = o.optString("versionName", o.optString("version_name", ""));
                info.url = o.optString("url", o.optString("apkUrl", ""));
                if (info.versionCode > 0 && info.url.length() > 0) {
                    info.notes = o.optString("notes", o.optString("changelog", ""));
                    info.size = o.optLong("size", o.optLong("apkSize", -1));
                    return info;
                }
                last = "清单缺少 versionCode 或 APK 下载地址";
            } catch (Throwable t) {
                last = t.getMessage();
            }
            from = raw.indexOf(json, from) + json.length();
        }
        throw new Exception(last == null ? "返回的不是 JSON" : last);
    }

    /** 从混合文本的 from 位置起截出第一个完整 {...}（字符串里的括号不计数） */
    private static String extractFirstObject(String s, int from) {
        int start = s.indexOf('{', from);
        if (start < 0) return null;
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (c == '"') {
                    inStr = false;
                }
            } else {
                if (c == '"') {
                    inStr = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) return s.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    /** GET 文本（带超时、手动跟随跳转、TLS1.2 兼容老车机） */
    private static String fetch(String urlStr, int connectMs, int readMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = open(cacheBust(urlStr), connectMs, readMs);
            if (conn.getResponseCode() != 200) {
                throw new Exception("服务器返回 HTTP " + conn.getResponseCode());
            }
            InputStream is = conn.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            is.close();
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 打开一个 GET 连接（不自动跳转，自己跟）。
     * 关键：Android 4.2 里 HttpURLConnection 自动跟随跨域跳转时不会沿用我们设置的
     * TLS1.2 SocketFactory，直链 302 到现代 CDN 会握手失败；手动跟跳转可以每跳都重新 applyTls。
     */
    private static HttpURLConnection open(String urlStr, int connectMs, int readMs)
            throws Exception {
        String cur = urlStr;
        for (int hop = 0; hop < 4; hop++) {
            URL url = new URL(cur);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestMethod("GET");
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android) YUMI-MUSIC/" + BuildConfig.VERSION_CODE);
            conn.setRequestProperty("Accept", "application/json,text/plain,*/*");
            conn.setRequestProperty("Cache-Control", "no-cache");
            Http.applyTls(conn);
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.length() == 0) throw new Exception("跳转缺少 Location");
                cur = new URL(url, loc).toString();
                continue;
            }
            return conn;
        }
        throw new Exception("跳转次数过多");
    }

    private static String cacheBust(String u) {
        String t = "t=" + System.currentTimeMillis();
        if (u.indexOf('?') >= 0) return u + "&" + t;
        return u + "?" + t;
    }

    private static String host(String u) {
        try {
            String h = new URL(u).getHost();
            return h == null ? u : h;
        } catch (Throwable t) {
            return u;
        }
    }

    /** 把异常翻译成用户能看懂的一句话 */
    public static String reason(Throwable t) {
        if (t == null) return "未知错误";
        String m = t.getMessage();
        String cls = t.getClass().getSimpleName();
        if (t instanceof java.net.SocketTimeoutException
                || (m != null && m.toLowerCase().indexOf("timed out") >= 0)) {
            return "连接超时，检查网络后重试";
        }
        if (t instanceof java.net.UnknownHostException) return "域名解析失败，检查网络";
        if (t instanceof java.net.ConnectException) return "无法连接服务器";
        if (t instanceof java.io.IOException && m != null && m.indexOf("HTTP") >= 0) return m;
        if (m != null && m.length() > 0 && m.length() < 80) return m;
        return cls;
    }

    // ------------------------------------------------------------------ 下载

    public static File apkFile(Context ctx) {
        // v264：改存应用私有目录。安装一律走 ApkProvider 的 content://，
        // 不再依赖公共 Downloads（Android 10+ 分区存储下公共目录写入/读取都不稳）。
        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) dir = ctx.getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, APK_NAME);
    }

    public static void cancel() {
        cancelFlag = true;
    }

    public static void download(final Context ctx, final Info info, final DownloadCallback cb) {
        cancelFlag = false;
        new Thread(new Runnable() {
            public void run() {
                File out = apkFile(ctx);
                HttpURLConnection conn = null;
                InputStream is = null;
                FileOutputStream fos = null;
                try {
                    if (out.exists() && !out.delete()) {
                        // 删不掉就换个名字写，避免写进旧包
                        out = new File(out.getParentFile(), "YUMI_MUSIC_update_tmp.apk");
                    }
                    conn = open(info.url, 20000, 30000);
                    int code = conn.getResponseCode();
                    if (code != 200) throw new Exception("下载失败，服务器返回 HTTP " + code);
                    long total = info.size > 0 ? info.size : conn.getContentLength();
                    is = conn.getInputStream();
                    File p = out.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    fos = new FileOutputStream(out);
                    byte[] buf = new byte[8192];
                    long done = 0;
                    int n;
                    int last = -1;
                    while ((n = is.read(buf)) != -1) {
                        if (cancelFlag) throw new Exception("已取消下载");
                        fos.write(buf, 0, n);
                        done += n;
                        int pct = (total > 0) ? (int) (done * 100 / total) : -1;
                        if (pct != last) {
                            last = pct;
                            cb.onProgress(pct, done, total);
                        }
                    }
                    fos.flush();
                    fos.close();
                    fos = null;
                    if (total > 0 && done < total - 2048) {
                        throw new Exception("下载不完整 " + done + "/" + total);
                    }
                    if (out.length() <= 0) throw new Exception("下载到 0 字节");
                    out.setReadable(true, false);
                    if (!cancelFlag) cb.onDone(out);
                } catch (Throwable t) {
                    if (fos != null) {
                        try {
                            fos.close();
                        } catch (Throwable ig) {
                        }
                    }
                    if (out.exists() && out.length() > 0 && !cancelFlag) {
                        // 半截包留着没用，直接删，避免下次误装
                        out.delete();
                    }
                    cb.onError(reason(t));
                } finally {
                    try {
                        if (is != null) is.close();
                    } catch (Throwable ig) {
                    }
                    if (conn != null) conn.disconnect();
                }
            }
        }, "yumi-update-download").start();
    }

    // ------------------------------------------------------------------ 安装

    /** Android 8+ 需要「安装未知应用」授权，其它版本直接允许 */
    public static boolean canInstall(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return true;
        int opMode = -1;
        try {
            Class<?> cls = Class.forName("android.app.AppOpsManager");
            java.lang.reflect.Field f = cls.getField("OP_REQUEST_INSTALL_PACKAGES");
            int op = f.getInt(null);
            Object ops = ctx.getSystemService("appops");
            java.lang.reflect.Method m = cls.getMethod("checkOpNoThrow",
                    int.class, int.class, String.class);
            Object r = m.invoke(ops, Integer.valueOf(op),
                    Integer.valueOf(android.os.Process.myUid()), ctx.getPackageName());
            if (r instanceof Integer) opMode = ((Integer) r).intValue();
        } catch (Throwable t) {
            opMode = -1;
        }
        if (opMode == 0) return true;                    // MODE_ALLOWED
        if (opMode == 1 || opMode == 2) return false;    // MODE_IGNORED / MODE_ERRORED
        try {
            PackageManager pm = ctx.getPackageManager();
            java.lang.reflect.Method m = pm.getClass().getMethod("canRequestPackageInstalls");
            Object r = m.invoke(pm);
            return (r instanceof Boolean) && ((Boolean) r).booleanValue();
        } catch (Throwable t) {
            return true;
        }
    }

    public static void openInstallSettings(Activity a) {
        try {
            Intent i = new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES");
            i.setData(Uri.parse("package:" + a.getPackageName()));
            a.startActivity(i);
        } catch (Throwable t) {
            try {
                a.startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES"));
            } catch (Throwable t2) {
                try {
                    a.startActivity(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS));
                } catch (Throwable t3) {
                }
            }
        }
    }

    /** 装前校验：包名必须一致、签名必须与当前版本一致，避免装上被替换的包 */
    public static String verifyApk(Context ctx, File apk) {
        try {
            if (apk == null || !apk.exists() || apk.length() <= 0) return "安装包不存在或为空";
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    PackageManager.GET_SIGNATURES);
            if (pi == null) return "安装包解析失败，文件可能已损坏";
            if (!ctx.getPackageName().equals(pi.packageName)) {
                return "安装包包名不匹配（" + pi.packageName + "）";
            }
            try {
                PackageInfo self = pm.getPackageInfo(ctx.getPackageName(),
                        PackageManager.GET_SIGNATURES);
                if (self != null && self.signatures != null && self.signatures.length > 0
                        && pi.signatures != null && pi.signatures.length > 0) {
                    String a = self.signatures[0].toCharsString();
                    String b = pi.signatures[0].toCharsString();
                    if (a != null && b != null && !a.equals(b)) {
                        return "安装包签名与当前版本不一致，已阻止安装";
                    }
                }
            } catch (Throwable ig) {
            }
            return null;
        } catch (Throwable t) {
            return "安装包校验失败：" + reason(t);
        }
    }

    /**
     * 调起系统安装器。返回 null 表示已成功拉起；否则返回可读原因。
     *
     * v266 加固：
     *  1) ClipData 也带上同一个 URI —— 部分 ROM 只认 ClipData 里的授权；
     *  2) 对每个能响应安装 Intent 的安装器包显式 grantUriPermission；
     *  3) 先查有没有安装器，避免 ActivityNotFoundException 时静默无反应。
     */
    public static String install(Activity a, File apk) {
        if (apk == null || !apk.exists() || apk.length() <= 0) return "安装包不存在";
        // Android 4.2 / 5.x / 6.x 的系统安装器不认 content://，必须用公共存储里的 file://。
        // 这是老车机上「下载完了但点安装没反应」的主因。
        if (Build.VERSION.SDK_INT < 24) return installLegacy(a, apk);

        Uri uri = ApkProvider.uriFor(apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        try {
            i.setClipData(android.content.ClipData.newRawUri("", uri));
        } catch (Throwable ig) {
        }
        try {
            java.util.List<android.content.pm.ResolveInfo> list =
                    a.getPackageManager().queryIntentActivities(i, 0);
            // v274：Android 11+ 包可见性会过滤 query 结果，list 为空不代表没有安装器。
            // 有结果就逐个授权；为空也照样 startActivity，让系统自己路由。
            if (list != null) {
                for (int k = 0; k < list.size(); k++) {
                    try {
                        String pkg = list.get(k).activityInfo.packageName;
                        a.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Throwable ig) {
                    }
                }
            }
        } catch (Throwable ig) {
        }
        String err = launchInstaller(a, i);
        if (err == null) return null;
        // 少数 ROM 只认 ACTION_INSTALL_PACKAGE，补一次兜底
        Intent legacy = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        legacy.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        legacy.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        legacy.setDataAndType(uri, "application/vnd.android.package-archive");
        try {
            legacy.setClipData(android.content.ClipData.newRawUri("", uri));
        } catch (Throwable ig) {
        }
        String err2 = launchInstaller(a, legacy);
        if (err2 == null) return null;
        return err + " / " + err2;
    }

    /**
     * 老系统安装：先把 APK 复制到公共「下载」目录，再用 file:// 调安装器。
     * Android 4.2 的 PackageInstaller 只接受真实文件路径，content:// 会被判为无法读取；
     * 同时把文件设为全局可读，避免安装器以另一个 UID 打不开。
     */
    private static String installLegacy(Activity a, File apk) {
        File use = apk;
        String pub = copyToDownloads(a, apk, "YUMI_MUSIC_update.apk");
        if (pub != null) {
            use = new File(pub);
        } else {
            // 公共下载目录写不进去时，至少让安装器能读应用外部目录里的包
            try {
                use.setReadable(true, false);
            } catch (Throwable ig) {
            }
            String path = use.getAbsolutePath();
            String internal = a.getFilesDir() == null ? "" : a.getFilesDir().getAbsolutePath();
            if (internal.length() > 0 && path.startsWith(internal)) {
                return "安装包在应用私有目录，系统安装器无法读取；请检查存储权限";
            }
        }
        Uri uri = Uri.fromFile(use);
        // 老系统优先用语义明确的 ACTION_INSTALL_PACKAGE（Android 4.2 的系统安装器支持）；
        // 个别 ROM 只注册 ACTION_VIEW，再兜底。
        Intent install = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        install.setDataAndType(uri, "application/vnd.android.package-archive");
        String err1 = launchInstaller(a, install);
        if (err1 == null) return null;

        Intent view = new Intent(Intent.ACTION_VIEW);
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        view.setDataAndType(uri, "application/vnd.android.package-archive");
        String err2 = launchInstaller(a, view);
        if (err2 == null) return null;

        return "无法调起安装器：" + err1 + " / " + err2;
    }

    private static String launchInstaller(Activity a, Intent i) {
        try {
            java.util.List<android.content.pm.ResolveInfo> list =
                    a.getPackageManager().queryIntentActivities(i, 0);
            if (list == null || list.isEmpty()) return "没有响应安装的应用";
        } catch (Throwable ig) {
        }
        try {
            a.startActivity(i);
            return null;
        } catch (Throwable t) {
            return reason(t);
        }
    }

    /**
     * 兜底：把下好的安装包复制到系统「下载」目录，安装器调不起来时
     * 用户可以用自带的文件管理器点开安装。
     * 返回落盘路径；失败返回 null。
     */
    public static String copyToDownloads(Context ctx, File src, String fileName) {
        java.io.FileOutputStream fos = null;
        java.io.InputStream in = null;
        try {
            if (src == null || !src.exists() || src.length() <= 0) return null;
            File dir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) return null;
            if (!dir.exists() && !dir.mkdirs()) return null;
            File dst = new File(dir, fileName);
            in = new java.io.FileInputStream(src);
            fos = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) fos.write(buf, 0, n);
            fos.flush();
            fos.close();
            fos = null;
            in.close();
            in = null;
            dst.setReadable(true, false);
            return dst.getAbsolutePath();
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (fos != null) fos.close(); } catch (Throwable ig) { }
            try { if (in != null) in.close(); } catch (Throwable ig) { }
        }
    }

    /** 版本号展示：test_0.0.0.263 → v263 */
    public static String shortVersion(String name) {
        if (name == null) return "";
        int i = name.length();
        while (i > 0 && Character.isDigit(name.charAt(i - 1))) i--;
        String num = name.substring(i);
        if (num.length() > 0) return "v" + num;
        return "v" + name;
    }

    /** 字节数 → 21.6 MB */
    public static String sizeText(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return String.format("%.1f MB", bytes / 1048576.0);
    }
}
