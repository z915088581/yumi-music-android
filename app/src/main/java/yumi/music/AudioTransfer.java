package yumi.music;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 手动下载、播放和预缓存共用传输校验。曲长与码率都不是文件大小。 */
final class AudioTransfer {
    private static final Pattern RANGE = Pattern.compile("bytes 0-([0-9]+)/([0-9]+)", Pattern.CASE_INSENSITIVE);

    private AudioTransfer() {}

    interface Progress {
        void update(long written, long total) throws IOException;
    }

    interface Publish {
        void accept(File part) throws IOException;
    }

    static long length(HttpURLConnection conn) throws IOException {
        int code = conn.getResponseCode();
        if (code != 200 && code != 206) throw new IOException("HTTP " + code);
        String type = conn.getContentType();
        if (type != null) {
            type = type.toLowerCase(Locale.ROOT);
            // 有些音源只声明 application/octet-stream，不能要求一定是 audio/*。
            if (type.startsWith("text/") || type.contains("json") || type.contains("xml")
                    || type.contains("mpegurl")) throw new IOException("服务器未返回音频");
        }
        long length = conn.getContentLengthLong();
        String range = conn.getHeaderField("Content-Range");
        if (code == 206 || range != null) {
            Matcher m = RANGE.matcher(range == null ? "" : range.trim());
            if (!m.matches()) throw new IOException("无法确认音频范围");
            try {
                long total = Long.parseLong(m.group(2));
                if (total <= 0 || Long.parseLong(m.group(1)) != total - 1
                        || (length >= 0 && length != total)) {
                    throw new IOException("服务器只返回了部分音频");
                }
                length = total;
            } catch (NumberFormatException e) {
                throw new IOException("无效的音频范围", e);
            }
        }
        return length;
    }

    static void copy(InputStream in, OutputStream out, long total, Progress progress) throws IOException {
        byte[] buffer = new byte[16384];
        long written = 0;
        boolean checkingPrefix = true;
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (n == 0) continue;
            // 错误页可能伪装成 octet-stream，且 BOM、空白和正文可能分多次读到。
            for (int i = 0; checkingPrefix && i < n; i++) {
                int b = buffer[i] & 0xff;
                long pos = written + i;
                if ((pos == 0 && b == 0xef) || (pos == 1 && b == 0xbb) || (pos == 2 && b == 0xbf)
                        || b == ' ' || b == '\t' || b == '\r' || b == '\n') continue;
                if (b == '<' || b == '{' || b == '[') throw new IOException("服务器未返回音频");
                checkingPrefix = false;
            }
            out.write(buffer, 0, n);
            written += n;
            if (progress != null) progress.update(written, total);
        }
        // 分块传输时没有 Content-Length；正常读到 EOF 才能成功。
        if (written == 0 || (total >= 0 && written != total)) {
            throw new IOException("文件不完整（" + written + (total >= 0 ? "/" + total : "") + " B）");
        }
    }

    static boolean cached(File file) {
        return file.isFile() && file.length() > 0 && marker(file).isFile();
    }

    private static File marker(File file) {
        return new File(file.getPath() + ".ok");
    }

    // 只记录进行中的预取。播放失败或前台下载发布后，先前同一文件的预取不得恢复旧缓存。
    private static final HashMap<File, Prefetch> prefetches = new HashMap<>();

    static synchronized Prefetch beginPrefetch(File file) {
        if (prefetches.containsKey(file)) return null;
        Prefetch ticket = new Prefetch(file);
        prefetches.put(file, ticket);
        return ticket;
    }

    static final class Prefetch implements AutoCloseable {
        private final File target;

        private Prefetch(File target) { this.target = target; }

        boolean active() {
            synchronized (AudioTransfer.class) {
                return prefetches.get(target) == this;
            }
        }

        boolean publish(File part) throws IOException {
            synchronized (AudioTransfer.class) {
                if (!active() || cached(target)) return false;
                AudioTransfer.publish(part, target);
                return true;
            }
        }

        @Override public void close() {
            synchronized (AudioTransfer.class) {
                if (active()) prefetches.remove(target);
            }
        }
    }

    static synchronized void invalidate(File file) {
        prefetches.remove(file);
        marker(file).delete();
    }

    static synchronized void publish(File part, File file) throws IOException {
        prefetches.remove(file);
        File ok = marker(file);
        if (ok.exists() && !ok.delete()) throw new IOException("无法更新缓存标记");
        if (!part.renameTo(file)) throw new IOException("无法保存缓存");
        if (!ok.createNewFile()) throw new IOException("无法标记缓存");
    }

    /** 各个任务只写自己的临时文件。取消/失败时不能删除或覆盖其他任务已发布的缓存。 */
    static void fetch(String url, File target, int connectTimeout, int readTimeout,
                      Progress progress, Publish publish) throws IOException {
        File dir = target.getParentFile();
        if (dir != null && !dir.isDirectory()) dir.mkdirs();
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        File part = null;
        try {
            conn.setConnectTimeout(connectTimeout);
            conn.setReadTimeout(readTimeout);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 4.2; YumiMusic)");
            conn.setRequestProperty("Accept-Encoding", "identity");
            long total = length(conn);
            part = File.createTempFile("yumi-", ".part", dir);
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                copy(in, out, total, progress);
            }
            publish.accept(part);
        } finally {
            if (part != null) part.delete();
            conn.disconnect();
        }
    }
}
