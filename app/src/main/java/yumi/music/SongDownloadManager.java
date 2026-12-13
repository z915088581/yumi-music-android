package yumi.music;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Environment;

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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import yumi.music.model.Song;

/**
 * 歌曲下载：把整首歌存成应用外部音乐目录里的真实 mp3，并登记到索引。
 *
 * 为什么不用 MediaStore 写入公共 Music：targetSdk 35 下直接写公共目录会被拦，
 * 走 MediaStore 又会把文件变成 content://，播放内核只认真实路径。
 * 这里落在 getExternalFilesDir(Music)/YUMI，无需任何存储权限、不会被“清理缓存”带走，
 * 完成后再用 MediaScanner 通知系统媒体库，文件管理器与其它播放器也能看到。
 *
 * 索引 index.json 记录 id/歌名/歌手/时长/封面，卸载重装外的场景都能直接还原“已下载”列表。
 */
public final class SongDownloadManager {

    private static final String SUB_DIR = "YUMI";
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
    private volatile Listener listener;
    private volatile String lastError;
    private boolean loaded = false;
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

    public String dirPath() {
        return dir().getAbsolutePath();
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
                long at = o.optLong("at", 0);
                s.addedAt = at;
                File file = new File(s.localPath);
                if (s.localPath.length() == 0 || !file.exists() || file.length() <= 0) continue;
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
            // 最新下载的排前面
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

    // ---------------------------------------------------------------- 查询

    /** 已下载的歌曲（按下载时间倒序），localPath 指向真实文件，可直接离线播放。 */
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
        Song hit = downloaded.get(keyOf(s));
        return hit != null && new File(hit.localPath).length() > 0;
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

    /** 最近一次失败原因；成功后清空。 */
    public String lastError() {
        return lastError;
    }

    public Set<String> failedSnapshot() {
        synchronized (failed) {
            return new LinkedHashSet<String>(failed);
        }
    }

    /** 总占用字节。 */
    public synchronized long totalBytes() {
        long sum = 0;
        for (Song s : downloaded.values()) {
            try { sum += new File(s.localPath).length(); } catch (Throwable ignored) { }
        }
        return sum;
    }

    // ---------------------------------------------------------------- 下载 / 删除

    public void download(final Song song) {
        if (song == null) return;
        final String key = keyOf(song);
        if (isDownloaded(song)) {
            notifyListener();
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
        File dir = dir();
        File part = new File(dir, idOf(song) + ".part");
        File target = new File(dir, idOf(song) + ".mp3");
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            conn = open(url, 0);
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                if (loc != null && loc.length() > 0) {
                    try { conn.disconnect(); } catch (Throwable ignored) { }
                    conn = open(loc, 0);
                    code = conn.getResponseCode();
                }
            }
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            long total = conn.getContentLengthLong();
            long expected = MusicService.expectedMinBytes(song);
            in = conn.getInputStream();
            out = new FileOutputStream(part);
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
            out.flush();
            out.close();
            out = null;
            if (part.length() < expected * 6 / 10) {
                // 明显偏小：多半是试听片段或坏链接，不当成完整歌曲
                throw new Exception("文件不完整（" + part.length() + " B）");
            }
            if (target.exists()) target.delete();
            if (!part.renameTo(target)) throw new Exception("写入失败");
            song.localPath = target.getAbsolutePath();
            song.addedAt = System.currentTimeMillis();
            synchronized (this) {
                downloaded.put(key, song);
                saveIndex();
            }
            progress.put(key, 1f);
            try {
                MediaScannerConnection.scanFile(app,
                        new String[]{target.getAbsolutePath()}, new String[]{"audio/mpeg"}, null);
            } catch (Throwable ignored) {
            }
            return true;
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
            try { if (conn != null) conn.disconnect(); } catch (Throwable ignored) { }
            if (part.exists() && !part.equals(new File(dir, idOf(song) + ".mp3"))) {
                // 失败残留的 .part 删掉，避免越攒越多
                if (!new File(dir, idOf(song) + ".mp3").exists()) part.delete();
            }
        }
    }

    private HttpURLConnection open(String url, int redirect) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(25000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        return c;
    }

    public void delete(final Song song) {
        if (song == null) return;
        final String key = keyOf(song);
        synchronized (this) {
            Song hit = downloaded.remove(key);
            if (hit != null) {
                try {
                    File f = new File(hit.localPath);
                    if (f.exists()) f.delete();
                    MediaScannerConnection.scanFile(app,
                            new String[]{hit.localPath}, null, null);
                } catch (Throwable ignored) {
                }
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
                try {
                    File f = new File(s.localPath);
                    if (f.exists()) f.delete();
                } catch (Throwable ignored) {
                }
            }
            downloaded.clear();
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
