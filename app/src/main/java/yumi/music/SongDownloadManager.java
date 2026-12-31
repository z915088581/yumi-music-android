package yumi.music;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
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
import yumi.music.model.SongKey;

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
    // 每次入队使用独立快照作为凭证。删除后立即重新下载，同一个 key 也不会复用旧任务。
    private final Map<String, Song> active = new LinkedHashMap<>();
    private final Map<String, Float> progress =
            Collections.synchronizedMap(new LinkedHashMap<String, Float>());
    private final Set<String> failed = Collections.synchronizedSet(new LinkedHashSet<String>());
    // 记录与可读状态分开；媒体库暂时离线时，仍保留原始 JSON，不能在下次保存时漏写。
    private final Map<String, JSONObject> records = new LinkedHashMap<>();
    private final Map<String, Song> downloaded = new LinkedHashMap<>();
    private final Map<String, Long> sizes = new LinkedHashMap<>();
    private File index;
    private final Object listenerLock = new Object();
    private volatile Listener listener;
    private volatile String lastError;
    private volatile String lastNotice;
    private boolean loaded = false;
    private long lastNotify = 0L;

    private SongDownloadManager(Context c) {
        this.app = c;
    }

    public void setListener(Listener l) {
        synchronized (listenerLock) { listener = l; }
    }

    public void clearListener(Listener old) {
        synchronized (listenerLock) {
            if (listener == old) listener = null;
        }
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

    private static Song songFrom(JSONObject o) {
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
        return s;
    }

    private static JSONObject recordFor(Song s) throws Exception {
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
        return o;
    }

    /** 只在解析完整个索引后才允许写回；失败时下次操作可以重新读取。调用者持有 this 锁。 */
    private boolean loadIndex() {
        if (loaded) return true;
        try {
            File file = new File(dir(), INDEX_NAME);
            if (!file.getParentFile().isDirectory()) throw new IOException("下载目录不可用");
            Map<String, JSONObject> parsed = new LinkedHashMap<>();
            if (file.exists()) {
                JSONTokener parser = new JSONTokener(DownloadIndex.read(file));
                Object root = parser.nextValue();
                if (!(root instanceof JSONObject) || parser.nextClean() != 0) throw new IOException();
                JSONArray items = ((JSONObject) root).getJSONArray("items");
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.getJSONObject(i);
                    Song song = songFrom(item);
                    if ((!item.has("id") && song.sid.isEmpty())
                            || (!song.localPath.startsWith("/") && !isContent(song.localPath))
                            || parsed.put(keyOf(song), item) != null) throw new IOException();
                }
            }
            index = file;
            records.clear();
            records.putAll(parsed);
            for (String key : records.keySet()) checkPath(key, false);
            if (downloaded.size() < records.size()) lastNotice = "部分下载暂时不可读，已保留原文件记录";
            loaded = true;
            return true;
        } catch (Exception e) {
            lastError = "下载索引无法读取，已保留原文件，未覆盖记录";
            return false;
        }
    }

    private void saveIndex() throws IOException {
        if (!loaded) throw new IOException("未读取下载索引");
        try {
            JSONArray items = new JSONArray();
            for (JSONObject entry : records.values()) items.put(entry);
            JSONObject root = new JSONObject();
            root.put("items", items);
            DownloadIndex.write(index, root.toString());
        } catch (Exception e) {
            throw new IOException("无法保存下载索引，请检查存储空间", e);
        }
    }

    // >0 可读；0 已丢失；-1 暂时无法判断，不能用新文件覆盖旧记录。
    private long checkPath(String key) {
        return checkPath(key, true);
    }

    private long checkPath(String key, boolean verifyRead) {
        JSONObject row = records.get(key);
        if (row == null) return 0;
        Song song = songFrom(row);
        long size = sizeOf(song.localPath, verifyRead);
        if (size > 0) {
            sizes.put(key, size);
            downloaded.put(key, song);
        } else {
            sizes.remove(key);
            downloaded.remove(key);
        }
        return size;
    }

    /** 播放工作线程按稳定键重新查找。下载页或历史队列中的旧副本不再决定实际播放路径。 */
    synchronized String resolveLocalPath(Song song) {
        String path = song.localPath == null ? "" : song.localPath;
        if ("local".equals(song.source)) return path;
        String key = keyOf(song);
        boolean indexed = loadIndex() && records.containsKey(key);
        if (!path.isEmpty()) {
            // 只为本应用的下载回退取流，绝不把独立导入的 U 盘文件或文档 URI 当成线上曲目。
            boolean managed = (indexed && path.equals(records.get(key).optString("path", "")))
                    || path.startsWith("content://media/external/audio/media/")
                    || path.startsWith("content://media/external_primary/audio/media/")
                    || (index != null && index.getParentFile().equals(new File(path).getParentFile()));
            if (!managed) return path;
        }
        if (indexed) {
            if (checkPath(key) > 0) return downloaded.get(key).localPath;
            notifyNow();
            return "";
        }
        String same = sameDownloadedKey(song);
        if (same != null) return downloaded.get(same).localPath;
        return !path.isEmpty() && sizeOf(path, true) > 0 ? path : "";
    }

    // ---------------------------------------------------------------- 路径工具

    private ContentResolver cr() {
        return app.getContentResolver();
    }

    private static boolean isContent(String p) {
        return p != null && p.startsWith("content://");
    }

    private long sizeOf(String path, boolean verifyRead) {
        try {
            if (!isContent(path)) {
                File f = new File(path);
                if (!f.exists()) return 0;
                return f.isFile() && f.canRead() ? f.length() : -1;
            }
            Uri uri = Uri.parse(path);
            long size = 0;
            try (Cursor c = cr().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) size = c.getLong(0);
            }
            // 启动统计不逐条打开文件。播放或重新下载前，不能仅凭媒体库残留的 SIZE 判定可读。
            if (!verifyRead && size > 0) return size;
            try (InputStream in = cr().openInputStream(uri)) {
                return in == null ? -1 : (in.read() == -1 ? 0 : Math.max(1L, size));
            }
        } catch (FileNotFoundException gone) {
            return 0;
        } catch (Exception unavailable) {
            return -1;
        }
    }

    private boolean deletePath(String path) {
        try {
            if (isContent(path)) {
                return cr().delete(Uri.parse(path), null, null) > 0;
            }
            File f = new File(path);
            if (!f.delete()) return false;
            try {
                MediaScannerConnection.scanFile(app, new String[]{path}, null, null);
            } catch (RuntimeException ignored) { }
            return true;
        } catch (Exception ignored) {
            return false;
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
        return SongKey.dedupe(out);
    }

    /** 不同音源的同名同歌手曲目复用同一份下载，避免下载页和队列里出现两首一样的歌。 */
    private String sameDownloadedKey(Song s) {
        if (s == null) return null;
        for (String k : new ArrayList<String>(downloaded.keySet())) {
            Song other = downloaded.get(k);
            if (other != null && checkPath(k) > 0 && SongKey.same(other, s)) return k;
        }
        return null;
    }

    public synchronized boolean isDownloaded(Song s) {
        if (!loadIndex()) return false;
        if (checkPath(keyOf(s)) > 0) return true;
        return sameDownloadedKey(s) != null;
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

    /** 首次校验时一并记录大小，进度刷新不重复遍历媒体库。 */
    public synchronized long totalBytes() {
        loadIndex();
        long total = 0;
        for (Long size : sizes.values()) total += size;
        return total;
    }

    // ---------------------------------------------------------------- 下载 / 删除

    public enum Result { QUEUED, EXISTS, ACTIVE, ERROR }

    public synchronized Result download(final Song source) {
        if (source == null || !loadIndex()) return Result.ERROR;
        final String key = keyOf(source);
        if (active.containsKey(key)) return Result.ACTIVE;
        long size = checkPath(key);
        if (size > 0) return Result.EXISTS;
        if (sameDownloadedKey(source) != null) return Result.EXISTS;
        if (size < 0) {
            lastError = source.name + "：原下载暂时无法访问，请检查存储后重试";
            return Result.ERROR;
        }
        // 不把下载路径写进播放队列、最近播放或收藏中共用的 Song。
        final Song task;
        try {
            task = songFrom(recordFor(source));
            task.forceUnlock = source.forceUnlock;
            task.localPath = "";
        } catch (Exception e) {
            lastError = "无法读取歌曲信息";
            return Result.ERROR;
        }
        active.put(key, task);
        failed.remove(key);
        progress.put(key, 0f);
        notifyNow();
        pool.execute(() -> {
            String error = null;
            try {
                doDownload(task, key);
            } catch (Exception e) {
                error = e.getMessage() == null ? "下载失败" : e.getMessage();
            }
            synchronized (SongDownloadManager.this) {
                if (active.get(key) != task) return;
                active.remove(key);
                progress.remove(key);
                if (error != null) failed.add(key);
                lastError = error == null ? null : task.name + "：" + error;
            }
            notifyNow();
        });
        return Result.QUEUED;
    }

    private synchronized void requireActive(String key, Song task) throws InterruptedIOException {
        if (active.get(key) != task) throw new InterruptedIOException("下载已取消");
    }

    private void doDownload(Song task, String key) throws Exception {
        requireActive(key, task);
        String url = Api.getPlayUrl(task, Api.getQualityPref());
        if (url == null || url.length() == 0) throw new Exception("取不到播放地址");
        requireActive(key, task);
        HttpURLConnection conn = open(url);
        try {
            long total = AudioTransfer.length(conn);
            try (InputStream in = conn.getInputStream()) {
                task.localPath = writeToPublic(task, key, in, total);
            }
            task.addedAt = System.currentTimeMillis();
            synchronized (this) {
                requireActive(key, task);
                long size = sizeOf(task.localPath, false);
                if (size <= 0) throw new IOException("保存的音频无法读取");
                JSONObject previous = records.put(key, recordFor(task));
                try {
                    saveIndex();
                } catch (IOException error) {
                    if (previous == null) records.remove(key);
                    else records.put(key, previous);
                    throw error;
                }
                downloaded.put(key, task);
                sizes.put(key, size);
            }
        } catch (Exception error) {
            // 文件已落盘，但删除/清空先完成，或者索引提交失败，不能留下无主副本。
            if (!task.localPath.isEmpty() && !deletePath(task.localPath)) {
                throw new IOException(error.getMessage() + "（临时文件清理失败）", error);
            }
            throw error;
        } finally {
            conn.disconnect();
        }
    }

    private String writeAppFile(Song song, String key, InputStream in,
                                long total) throws Exception {
        File dir = dir();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("无法创建应用音乐目录");
        File file = uniqueFile(dir, fileName(song));
        try {
            try (FileOutputStream out = new FileOutputStream(file)) {
                copy(in, out, key, song, total);
            }
            AudioVerifier.verify(app, file.getAbsolutePath(), song.durationMs);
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
                copy(in, out, key, song, total);
            }
            AudioVerifier.verify(app, uri.toString(), song.durationMs);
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

    private void copy(InputStream in, java.io.OutputStream out, String key, Song task, long total) throws Exception {
        AudioTransfer.copy(in, out, total, new AudioTransfer.Progress() {
            private long lastTick;
            @Override public void update(long written, long length) throws IOException {
                synchronized (SongDownloadManager.this) {
                    requireActive(key, task);
                    long now = System.currentTimeMillis();
                    if (length <= 0 || now - lastTick <= 240) return;
                    lastTick = now;
                    progress.put(key, Math.min(0.99f, (float) written / length));
                }
                notifyListener();
            }
        });
    }

    private HttpURLConnection open(String url) throws Exception {
        return Transport.get(url, true, (c, original) -> {
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
        });
    }

    /** 返回 null 表示成功；失败时保留仍存在的记录，让用户可以重试。 */
    public synchronized String delete(Song song) {
        if (!loadIndex()) return lastError;
        String key = keyOf(song);
        active.remove(key);
        progress.remove(key);
        failed.remove(key);
        return deleteEntries(Collections.singleton(key));
    }

    public synchronized String deleteAll() {
        if (!loadIndex()) return lastError;
        active.clear();
        progress.clear();
        failed.clear();
        return deleteEntries(new ArrayList<>(records.keySet()));
    }

    private String deleteEntries(Iterable<String> keys) {
        int failures = 0;
        boolean changed = false;
        for (String key : keys) {
            JSONObject row = records.get(key);
            if (row == null) continue;
            long size = checkPath(key);
            if (size < 0 || (size > 0 && !deletePath(row.optString("path", "")))) {
                failures++;
                continue;
            }
            records.remove(key);
            sizes.remove(key);
            downloaded.remove(key);
            changed = true;
        }
        try {
            if (changed) saveIndex();
            return failures == 0 ? null : "有 " + failures + " 首未能删除，已保留记录";
        } catch (IOException e) {
            return e.getMessage();
        } finally {
            notifyNow();
        }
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
