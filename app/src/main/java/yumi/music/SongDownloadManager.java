package yumi.music;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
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
 * 歌曲下载：整首存成真实音频文件，支持两种目录并可随时切换。
 *
 * APP：getExternalFilesDir(Music)/YUMI，免权限、真实路径，但 Android 11+ 文件管理器里
 *      藏在 Android/data 下，普通用户不好找。
 * PUBLIC：写进系统媒体库 Music/YUMI，文件管理器、电脑 MTP 都能直接看到；
 *      落盘走 MediaStore，不需要存储权限，代价是拿到的是 content:// URI，
 *      所以播放内核额外支持 Uri 播放（SysPlayer.setSourceUri）。
 *
 * 索引 index.json 记录每首歌的实际位置（绝对路径或 content URI），
 * 切换目录时会把已有下载逐首迁移过去，旧位置删除。
 */
public final class SongDownloadManager {

    public static final int MODE_APP = 0;
    public static final int MODE_PUBLIC = 1;

    private static final String SUB_DIR = "YUMI";
    private static final String INDEX_NAME = "index.json";
    private static final String PREF = "yumi_modern";
    private static final String KEY_MODE = "download_dir_mode";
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
    private volatile Listener listener;
    private volatile String lastError;
    private volatile String lastNotice;
    private volatile boolean migrating;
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

    // ---------------------------------------------------------------- 目录设置

    private SharedPreferences prefs() {
        return app.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public int getMode() {
        return prefs().getInt(KEY_MODE, MODE_APP);
    }

    /** 切换目录；已有下载会在后台排队迁移。 */
    public boolean setMode(final int mode) {
        final int old = getMode();
        if (mode == old) return true;
        prefs().edit().putInt(KEY_MODE, mode).apply();
        final List<Song> songs = list();
        if (!songs.isEmpty()) {
            migrating = true;
            lastNotice = "正在把 " + songs.size() + " 首下载迁移到"
                    + (mode == MODE_PUBLIC ? "系统音乐库" : "应用音乐目录") + "…";
            notifyNow();
            pool.execute(new Runnable() {
                public void run() {
                    int done = 0;
                    for (Song s : songs) {
                        try {
                            if (migrateOne(s, mode)) done++;
                        } catch (Throwable t) {
                            lastError = s.name + "：迁移失败 " + t.getMessage();
                        }
                    }
                    migrating = false;
                    lastNotice = "已迁移 " + done + " 首到"
                            + (mode == MODE_PUBLIC ? "系统音乐库 Music/YUMI" : "应用音乐目录");
                    notifyNow();
                }
            });
        }
        notifyNow();
        return true;
    }

    public boolean isMigrating() {
        return migrating;
    }

    /** 给界面展示的目录说明。 */
    public String dirPath() {
        if (getMode() == MODE_PUBLIC) return "系统音乐库 · Music/YUMI";
        return dir().getAbsolutePath();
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
                if (!exists(s.localPath)) continue;
                downloaded.put(keyOf(s), s);
            }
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

    private InputStream openRead(String path) throws Exception {
        if (isContent(path)) {
            InputStream in = cr().openInputStream(Uri.parse(path));
            if (in == null) throw new Exception("打不开已下载文件");
            return in;
        }
        return new FileInputStream(path);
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

    /** 最近一次提示（迁移开始/完成），由 UI 做去重。 */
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
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            long total = conn.getContentLengthLong();
            long expected = MusicService.expectedMinBytes(song);
            in = conn.getInputStream();
            String location;
            if (getMode() == MODE_PUBLIC) {
                location = writeToPublic(song, key, in, total, expected);
            } else {
                location = writeToApp(song, key, in, total, expected);
            }
            song.localPath = location;
            song.addedAt = System.currentTimeMillis();
            synchronized (this) {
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

    private String writeToApp(Song song, String key, InputStream in,
                              long total, long expected) throws Exception {
        File dir = dir();
        File part = new File(dir, idOf(song) + ".part");
        File target = new File(dir, fileName(song));
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(part);
            copy(in, out, key, total, expected);
            out.flush();
            out.close();
            out = null;
            if (part.length() < expected * 6 / 10) {
                long got = part.length();
                part.delete();
                throw new Exception("文件不完整（" + got + " B）");
            }
            if (target.exists()) target.delete();
            if (!part.renameTo(target)) throw new Exception("写入失败");
            try {
                MediaScannerConnection.scanFile(app,
                        new String[]{target.getAbsolutePath()}, new String[]{"audio/mpeg"}, null);
            } catch (Throwable ignored) {
            }
            return target.getAbsolutePath();
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
            if (part.exists()) part.delete();
        }
    }

    private String writeToPublic(Song song, String key, InputStream in,
                                 long total, long expected) throws Exception {
        Uri uri = null;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(song));
            v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_MUSIC + "/" + SUB_DIR);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            v.put(MediaStore.Audio.Media.TITLE, song.name);
            v.put(MediaStore.Audio.Media.ARTIST, song.artist);
            v.put(MediaStore.Audio.Media.ALBUM, song.album);
            v.put(MediaStore.Audio.Media.DURATION, song.durationMs);
            v.put(MediaStore.Audio.Media.IS_MUSIC, 1);
            uri = cr().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("媒体库拒绝写入");

            java.io.OutputStream out = cr().openOutputStream(uri, "w");
            if (out == null) throw new Exception("打不开媒体库文件");
            long written;
            try {
                written = copy(in, out, key, total, expected);
                out.flush();
            } finally {
                try { out.close(); } catch (Throwable ignored) { }
            }
            if (written < expected * 6 / 10) {
                throw new Exception("文件不完整（" + written + " B）");
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr().update(uri, done, null, null);
            return uri.toString();
        } catch (Throwable t) {
            if (uri != null) {
                try { cr().delete(uri, null, null); } catch (Throwable ignored) { }
            }
            if (t instanceof Exception) throw (Exception) t;
            throw new Exception(t.getMessage());
        }
    }

    /** 写流并上报进度，返回写入字节数。 */
    private long copy(InputStream in, java.io.OutputStream out,
                      String key, long total, long expected) throws Exception {
        byte[] buf = new byte[16384];
        long read = 0;
        int n;
        long lastTick = 0L;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            read += n;
            long now = System.currentTimeMillis();
            if (now - lastTick > 240) {
                lastTick = now;
                float p;
                if (total > 0) {
                    p = Math.min(0.99f, (float) read / (float) total);
                } else {
                    p = Math.min(0.99f, (float) read / (float) Math.max(expected, 1L));
                }
                progress.put(key, p);
                notifyListener();
            }
        }
        return read;
    }

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(25000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        return c;
    }

    /** 把一首歌搬到现在选中的目录；成功后更新索引并删旧文件。 */
    private boolean migrateOne(Song song, int mode) throws Exception {
        String oldPath = song.localPath;
        if (oldPath == null || oldPath.length() == 0 || !exists(oldPath)) return false;
        long size = sizeOf(oldPath);
        InputStream in = openRead(oldPath);
        String newPath;
        try {
            if (mode == MODE_PUBLIC) {
                newPath = writeToPublic(song, keyOf(song), in, size, size);
            } else {
                newPath = writeToApp(song, keyOf(song), in, size, size);
            }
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

    /** 关键状态（开始、成功、失败、删除、迁移）必须立刻通知，不能被节流吞掉。 */
    private void notifyNow() {
        lastNotify = System.currentTimeMillis();
        Listener l = listener;
        if (l != null) {
            try { l.onChanged(); } catch (Throwable ignored) { }
        }
    }
}
