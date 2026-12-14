package yumi.music;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import yumi.music.model.Song;

/**
 * Android 7–9：应用专属音乐目录（绝对路径）；Android 10+：MediaStore（content URI）。
 * 新下载不需要公共存储写入或所有文件访问权限；保留旧索引和文件，不在启动时搬移。
 */
public final class SongDownloadManager {

    public static final int MODE_APP = 0;
    public static final int MODE_PUBLIC = 1;

    private static final String SUB_DIR = "YUMI MUSIC";
    private static final String INDEX_NAME = "index.json";
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13; YumiMusic) AppleWebKit/537.36 Chrome/130 Mobile";

    private static volatile SongDownloadManager instance;

    public static SongDownloadManager get(Context c) {
        if (instance == null) {
            synchronized (SongDownloadManager.class) {
                if (instance == null) {
                    instance = new SongDownloadManager(c.getApplicationContext());
                }
            }
        }
        return instance;
    }

    /** 索引变化 / 进度变化时回调；可能在工作线程触发，UI 侧自行切主线程。 */
    public interface Listener {
        void onChanged();
    }

    private final Context app;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Set<String> active = Collections.synchronizedSet(new LinkedHashSet<String>());
    private final Map<String, Float> progress =
            Collections.synchronizedMap(new LinkedHashMap<String, Float>());
    private final Set<String> failed = Collections.synchronizedSet(new LinkedHashSet<String>());
    private final Map<String, Song> downloaded = new LinkedHashMap<String, Song>();
    // 旧版本的根目录文件可能暂时无法访问；写回索引时不丢弃原记录。
    private final Map<String, JSONObject> unavailable = new LinkedHashMap<String, JSONObject>();
    private volatile Listener listener;
    private volatile String lastError;
    private volatile String lastNotice;
    private boolean loaded = false;
    private long cachedTotal = -1L;
    private long lastNotify = 0L;

    private SongDownloadManager(Context c) {
        this.app = c;
        loadIndex();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /** 稳定键：音源 + 平台 ID，避免不同音源同数字 id 撞车。 */
    public static String keyOf(Song s) {
        if (s == null) return "";
        String src = s.source == null ? "" : s.source;
        return src + ":" + s.playId();
    }

    public static String idOf(Song s) {
        return keyOf(s).replace(':', '_').replace('/', '_');
    }

    // ---------------------------------------------------------------- 目录

    public int getMode() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? MODE_PUBLIC : MODE_APP;
    }

    public String dirPath() {
        return getMode() == MODE_PUBLIC
                ? "系统音乐库 Music/YUMI"
                : "应用专属音乐目录（卸载应用时会删除）";
    }

    // ---------------------------------------------------------------- 目录 / 索引

    private File dir() {
        File ext = null;
        try {
            ext = app.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        } catch (Throwable ignored) {
        }
        if (ext == null) ext = new File(app.getFilesDir(), "music");
        File d = new File(ext, SUB_DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private File indexFile() {
        return new File(dir(), INDEX_NAME);
    }

    private synchronized void loadIndex() {
        if (loaded) return;
        loaded = true;
        downloaded.clear();
        try {
            File f = indexFile();
            if (!f.exists()) return;
            String raw = readAll(f);
            JSONObject root = new JSONObject(raw);
            JSONArray items = root.optJSONArray("items");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o == null) continue;
                Song s = new Song();
                s.id = o.optLong("id", 0);
                s.source = o.optString("source", "netease");
                s.sid = o.optString("sid", "");
                s.name = o.optString("name", "");
                s.artist = o.optString("artist", "");
                s.album = o.optString("album", "");
                s.picUrl = o.optString("pic", "");
                s.durationMs = o.optLong("ms", 0);
                s.localPath = o.optString("path", "");
                s.addedAt = o.optLong("at", 0);
                if (!exists(s.localPath)) {
                    if (s.localPath.startsWith("/")) unavailable.put(keyOf(s), o);
                    continue;
                }
                downloaded.put(keyOf(s), s);
            }
            if (!unavailable.isEmpty()) lastNotice = "部分旧下载暂时不可读，已保留原文件记录";
        } catch (Throwable ignored) {
        }
    }

    private synchronized void saveIndex() {
        try {
            JSONObject root = new JSONObject();
            JSONArray items = new JSONArray();
            List<Song> all = new ArrayList<Song>(downloaded.values());
            Collections.sort(all, new java.util.Comparator<Song>() {
                public int compare(Song a, Song b) {
                    return Long.compare(b.addedAt, a.addedAt);
                }
            });
            for (Song s : all) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("source", s.source);
                o.put("sid", s.sid);
                o.put("name", s.name);
                o.put("artist", s.artist);
                o.put("album", s.album);
                o.put("pic", s.picUrl);
                o.put("ms", s.durationMs);
                o.put("path", s.localPath);
                o.put("at", s.addedAt);
                items.put(o);
            }
            for (JSONObject old : unavailable.values()) items.put(old);
            root.put("items", items);
            writeAll(indexFile(), root.toString());
        } catch (Throwable ignored) {
        }
    }

    private static String readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[(int) Math.min(f.length(), 1024 * 1024)];
            int n = in.read(buf);
            if (n <= 0) return "";
            return new String(buf, 0, n, "UTF-8");
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
    }

    private static void writeAll(File f, String text) throws Exception {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(text.getBytes("UTF-8"));
        } finally {
            try { out.close(); } catch (Throwable ignored) { }
        }
    }

    // ---------------------------------------------------------------- 路径工具

    private ContentResolver cr() {
        return app.getContentResolver();
    }

    private static boolean isContent(String p) {
        return p != null && p.startsWith("content://");
    }

    private boolean exists(String path) {
        return sizeOf(path) > 0;
    }

    private long sizeOf(String path) {
        if (path == null || path.length() == 0) return 0;
        if (isContent(path)) {
            try {
                Uri uri = Uri.parse(path);
                Cursor c = cr().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null);
                if (c != null) {
                    try {
                        if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
                    } finally {
                        c.close();
                    }
                }
                InputStream in = cr().openInputStream(uri);
                if (in != null) {
                    try { return 1L; } finally { in.close(); }
                }
            } catch (Throwable ignored) {
            }
            return 0;
        }
        try {
            File f = new File(path);
            return f.exists() ? f.length() : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void deletePath(String path) {
        if (path == null || path.length() == 0) return;
        try {
            if (isContent(path)) {
                cr().delete(Uri.parse(path), null, null);
            } else {
                File f = new File(path);
                if (f.exists()) f.delete();
                MediaScannerConnection.scanFile(app, new String[]{path}, null, null);
            }
        } catch (Throwable ignored) {
        }
    }

    private String fileName(Song s) {
        String raw = (s.name == null ? "" : s.name) + " - " + (s.artist == null ? "" : s.artist);
        raw = raw.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (raw.length() == 0) raw = idOf(s);
        if (raw.length() > 60) raw = raw.substring(0, 60);
        // 带上稳定 id，避免同名同歌手的两首不同版本互相覆盖
        return raw + " (" + idOf(s) + ").mp3";
    }

    // ---------------------------------------------------------------- 查询

    /** 已下载的歌曲（按下载时间倒序），localPath 指向真实文件或 content URI，可直接离线播放。 */
    public synchronized List<Song> list() {
        loadIndex();
        List<Song> out = new ArrayList<Song>(downloaded.values());
        Collections.sort(out, new java.util.Comparator<Song>() {
            public int compare(Song a, Song b) {
                return Long.compare(b.addedAt, a.addedAt);
            }
        });
        return out;
    }

    public synchronized boolean isDownloaded(Song s) {
        loadIndex();
        // 索引里的记录在写入时都校验过；这里不再查媒体库，避免播放页重组时走 IPC
        return downloaded.containsKey(keyOf(s));
    }

    /** 正在下载返回 0..1；未在下载返回 -1。 */
    public float progressOf(Song s) {
        Float p = progress.get(keyOf(s));
        if (p == null) return -1f;
        return p;
    }

    public Map<String, Float> progressSnapshot() {
        synchronized (progress) {
            return new LinkedHashMap<String, Float>(progress);
        }
    }

    public Set<String> failedSnapshot() {
        synchronized (failed) {
            return new LinkedHashSet<String>(failed);
        }
    }

    /** 最近一次失败原因；成功后清空。 */
    public String lastError() {
        return lastError;
    }

    /** 最近一次提示，由 UI 做去重。 */
    public String lastNotice() {
        return lastNotice;
    }

    /** 总占用字节（带缓存，避免进度刷新时反复查媒体库）。 */
    public synchronized long totalBytes() {
        if (cachedTotal >= 0) return cachedTotal;
        long sum = 0;
        for (Song s : downloaded.values()) sum += sizeOf(s.localPath);
        cachedTotal = sum;
        return sum;
    }

    // ---------------------------------------------------------------- 下载 / 删除

    public void download(final Song song) {
        if (song == null) return;
        final String key = keyOf(song);
        if (isDownloaded(song)) {
            notifyNow();
            return;
        }
        synchronized (active) {
            if (active.contains(key)) return;
            active.add(key);
        }
        failed.remove(key);
        progress.put(key, 0f);
        notifyNow();
        pool.execute(new Runnable() {
            public void run() {
                boolean ok = false;
                String err = null;
                try {
                    ok = doDownload(song, key);
                } catch (Throwable t) {
                    err = t.getMessage();
                } finally {
                    synchronized (active) {
                        active.remove(key);
                    }
                    progress.remove(key);
                    if (!ok) {
                        failed.add(key);
                        lastError = song.name + "：" + (err == null ? "下载失败" : err);
                    } else {
                        lastError = null;
                    }
                    notifyNow();
                }
            }
        });
    }

    private boolean doDownload(Song song, String key) throws Exception {
        String url = Api.getPlayUrl(song, Api.getQualityPref());
        if (url == null || url.length() == 0) throw new Exception("取不到播放地址");
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = open(url);
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                if (loc != null && loc.length() > 0) {
                    try { conn.disconnect(); } catch (Throwable ignored) { }
                    conn = open(loc);
                    code = conn.getResponseCode();
                }
            }
            long total = AudioTransfer.length(conn);
            in = conn.getInputStream();
            String location = writeToPublic(song, key, in, total);
            song.localPath = location;
            song.addedAt = System.currentTimeMillis();
            synchronized (this) {
                unavailable.remove(key);
                downloaded.put(key, song);
                cachedTotal = -1L;
                saveIndex();
            }
            progress.put(key, 1f);
            return true;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
            try { if (conn != null) conn.disconnect(); } catch (Throwable ignored) { }
        }
    }

    /** 首次下载提示一次所有文件权限；用户拒绝后不再反复弹设置页。 */
    private boolean askRootOnce() {
        try {
            SharedPreferences sp = app.getSharedPreferences("yumi_download", Context.MODE_PRIVATE);
            if (sp.getBoolean("root_asked", false)) return false;
            sp.edit().putBoolean("root_asked", true).apply();
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + app.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(i);
            lastError = "请开启「所有文件访问权限」，返回后再点下载；未授权会自动存到 Download/YUMI MUSIC";
            notifyNow();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 有 All Files Access 时的真实根目录写入，返回绝对路径供播放内核直接读。 */
    private String writeRootFile(Song song, String key, InputStream in,
                                 long total) throws Exception {
        File dir = new File(Environment.getExternalStorageDirectory(), SUB_DIR);
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建根目录 YUMI MUSIC");
        File file = uniqueRootFile(dir, fileName(song));
        try {
            try (FileOutputStream out = new FileOutputStream(file)) {
                copy(in, out, key, total);
            }
            verifyDuration(song, file.getAbsolutePath());
            MediaScannerConnection.scanFile(app,
                    new String[]{file.getAbsolutePath()},
                    new String[]{"audio/mpeg"}, null);
            return file.getAbsolutePath();
        } catch (Throwable t) {
            try { file.delete(); } catch (Throwable ignored) { }
            if (t instanceof Exception) throw (Exception) t;
            throw new Exception(t.getMessage());
        }
    }

    /** Android 7–9 走应用外部目录，不要求全盘写入权限。 */
    private String writeAppFile(Song song, String key, InputStream in,
                                long total) throws Exception {
        File dir = dir();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("无法创建应用音乐目录");
        File file = uniqueFile(dir, fileName(song));
        try {
            try (FileOutputStream out = new FileOutputStream(file)) {
                copy(in, out, key, total);
            }
            verifyDuration(song, file.getAbsolutePath());
            MediaScannerConnection.scanFile(app,
                    new String[]{file.getAbsolutePath()},
                    new String[]{"audio/mpeg"}, null);
            return file.getAbsolutePath();
        } catch (Throwable t) {
            try { file.delete(); } catch (Throwable ignored) { }
            if (t instanceof Exception) throw (Exception) t;
            throw new Exception(t.getMessage());
        }
    }

    private File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; i < 999; i++) {
            File n = new File(dir, base + " (" + i + ")" + ext);
            if (!n.exists()) return n;
        }
        return new File(dir, base + "-" + System.currentTimeMillis() + ext);
    }

    private String writeToPublic(Song song, String key, InputStream in,
                                 long total) throws Exception {
        // Android 7–9 还没有分区存储，MediaStore 不接受 RELATIVE_PATH，
        // 直接写应用外部目录，文件管理器仍能看到 Android/data/yumi.music/files/Music/YUMI。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return writeAppFile(song, key, in, total);
        }
        // 用户授予“所有文件访问权限”后，直接写 /storage/emulated/0/YUMI MUSIC，
        // 这才是真正的根目录；未授权则走 MediaStore，由系统决定可见目录。
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
            try {
                return writeRootFile(song, key, in, total);
            } catch (Throwable t) {
                // 已经读走了一部分输入流，不能再换目录重写；直接报错让用户重试。
                if (t instanceof Exception) throw (Exception) t;
                throw new Exception(t.getMessage());
            }
        }
        Uri uri = null;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(song));
            v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/YUMI");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            uri = cr().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("媒体库拒绝写入");

            try (java.io.OutputStream out = cr().openOutputStream(uri, "w")) {
                if (out == null) throw new Exception("打不开媒体库文件");
                copy(in, out, key, total);
            }
            verifyDuration(song, uri.toString());
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (cr().update(uri, done, null, null) != 1) throw new Exception("媒体库保存失败");
            return uri.toString();
        } catch (Throwable t) {
            if (uri != null) {
                try { cr().delete(uri, null, null); } catch (Throwable ignored) { }
            }
            if (t instanceof Exception) throw (Exception) t;
            throw new Exception(t.getMessage());
        }
    }

    /** 时长元数据可读时，拒绝明显的试听片段；无法读取时仍以传输结果为准。 */
    private void verifyDuration(Song song, String path) throws Exception {
        if (song.durationMs <= 60_000) return;
        long actual;
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            if (isContent(path)) metadata.setDataSource(app, Uri.parse(path));
            else metadata.setDataSource(path);
            actual = Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (RuntimeException ignored) {
            return;
        } finally {
            try { metadata.release(); } catch (Exception ignored) { }
        }
        if (actual > 0 && TrackEnd.tooShort(song.durationMs, actual)) {
            throw new Exception("文件不完整（仅 " + actual / 1000 + " 秒）");
        }
    }

    private void copy(InputStream in, java.io.OutputStream out, String key, long total) throws Exception {
        AudioTransfer.copy(in, out, total, new AudioTransfer.Progress() {
            private long lastTick;
            @Override public void update(long written, long length) {
                long now = System.currentTimeMillis();
                if (length <= 0 || now - lastTick <= 240) return;
                lastTick = now;
                progress.put(key, Math.min(0.99f, (float) written / length));
                notifyListener();
            }
        });
    }

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(25000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("Accept-Encoding", "identity");
        return c;
    }

    /** 把一首旧下载搬到系统音乐库；成功后更新索引并删旧文件。 */
    private boolean migrateOne(Song song) throws Exception {
        String oldPath = song.localPath;
        if (oldPath == null || oldPath.length() == 0 || !exists(oldPath)) return false;
        long size = sizeOf(oldPath);
        InputStream in = openRead(oldPath);
        String newPath;
        try {
            newPath = writeToPublic(song, keyOf(song), in, size);
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
        if (newPath == null) return false;
        song.localPath = newPath;
        synchronized (this) {
            downloaded.put(keyOf(song), song);
            cachedTotal = -1L;
            saveIndex();
        }
        // 新位置确认可读后再删旧文件
        if (exists(newPath)) {
            deletePath(oldPath);
            return true;
        }
        return false;
    }

    public void delete(final Song song) {
        if (song == null) return;
        final String key = keyOf(song);
        synchronized (this) {
            Song hit = downloaded.remove(key);
            if (hit != null) {
                deletePath(hit.localPath);
                cachedTotal = -1L;
                saveIndex();
            }
        }
        progress.remove(key);
        failed.remove(key);
        notifyNow();
    }

    public void deleteAll() {
        synchronized (this) {
            for (Song s : new ArrayList<Song>(downloaded.values())) {
                deletePath(s.localPath);
            }
            downloaded.clear();
            cachedTotal = -1L;
            saveIndex();
        }
        notifyNow();
    }

    private void notifyListener() {
        long now = System.currentTimeMillis();
        // 进度回调节流，避免每 16KB 就触发一次重组
        if (now - lastNotify < 180) return;
        notifyNow();
    }

    /** 关键状态（开始、成功、失败、删除）必须立刻通知，不能被节流吞掉。 */
    private void notifyNow() {
        lastNotify = System.currentTimeMillis();
        Listener l = listener;
        if (l != null) {
            try { l.onChanged(); } catch (Throwable ignored) { }
        }
    }
}
