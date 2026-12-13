package yumi.music;

import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaCodec.BufferInfo;
import android.media.MediaFormat;

import java.io.RandomAccessFile;
import java.nio.ByteBuffer;

/** 自研 MP3 播放内核：HTTP 下载 + MediaCodec 解码 + AudioTrack 输出。
 *  不依赖 MediaPlayer，绕开安卓 4.2 stagefright 播 http 流的 30 秒假结束问题。
 *  边下边播：下载达到缓冲阈值即出声；文件完整后时长/进度/seek 全部准确。 */
public class Mp3Player {

    public interface Listener {
        void onPrepared();
        void onCompletion();
        void onError();
    }

    private Listener listener;
    private volatile boolean prepared = false;
    private volatile boolean completed = false;
    private volatile boolean error = false;
    private volatile boolean stopped = false;

    // ---- 源与时长 ----
    private String url;                 // 网络地址（本地文件时为空）
    private java.io.File cacheFile;     // 播放来源（网络歌=下载目标，本地歌=本地文件）
    private volatile int totalBytes = 0;
    /** 歌曲元数据里的总时长：边下边播时 totalBytes 还没拿到，用它做 seek 换算兜底 */
    private volatile int durationHintMs = 0;
    private volatile long downloadedBytes = 0;
    private volatile boolean downloadDone = false;
    private Thread downloadThread;
    private volatile boolean downloadFailed = false;
    /** 顺序单线程下载模式（车机 SDK<21）；此模式下 seek 可向服务器请求任意偏移续传 */
    private volatile boolean singleMode = false;
    private volatile long dataStart = 0;        // 当前连续可读段的起点
    private volatile long pendingRestart = -1;  // seek 请求的续传偏移
    private volatile boolean abortDownload = false;
    // v234：seek 是否跳过了还没下载的区间（跳了就会在缓存文件里留空洞，不能标完成）
    private volatile boolean seekGap = false;
    // v236：启动时从半截文件续传的长度。这种续传 [0, resumeKeep) 是完整有效的，
    // 不能把 dataStart 设成 resumeKeep（否则从头读会被判成"落在空洞之前"永远读不到帧）
    private volatile long resumeKeep = 0;
    private volatile java.net.HttpURLConnection activeConn = null;

    // ---- 媒体参数（首帧解析） ----
    private int sampleRate = 44100;
    private int channels = 2;
    private int bitrate = 320;          // kbps
    private int firstFramePos = 0;      // 音频数据起始偏移（跳过 ID3）
    private int durationMs = 0;
    private int bytesPerSec = 8000 * bitrate / 8; // 字节/秒（近似，用于进度/seek）

    // ---- 解码播放 ----
    private MediaCodec codec;
    private AudioTrack track;
    private int trackRate = 44100;        // AudioTrack 实际使用的采样率（可能与源不同）
    private ByteBuffer[] inputBuffers;
    private ByteBuffer[] outputBuffers;
    private Thread decodeThread;
    private volatile boolean decodeRunning = false;
    private volatile boolean paused = false;
    private volatile boolean seekPending = false;
    private volatile int seekTargetMs = 0;
    private volatile int positionMs = 0;
    private int seekBaseMs = 0;          // seek 基准：进度 = 基准 + 已写 PCM 折算
    private long pcmWritten = 0;         // 已写入 AudioTrack 的 PCM 字节
    /** v230：解码线程的起始文件偏移。播完再拖 / 重建解码时若仍用 firstFramePos，
     *  就会出现"进度条在目标位置、声音从头播"的错位，所以起始偏移必须显式传下去。 */
    private volatile long decodeStartByte = -1;
    private final Object lock = new Object();

    // ---- 音效（均衡器）----
    private android.media.audiofx.Equalizer eq;
    private volatile int effectMode = 0;   // 0 关闭 / 1 流行 / 2 摇滚 / 3 古典 / 4 人声 / 5 爵士 / 6 电子 / 7 低音

    /** 缓冲阈值：下载达到该字节数即开始播放（约 1.6 秒音频，快速出声） */
    // v235：首播缓冲从 64KB 降到 24KB（128kbps 约 1.5 秒音频），点歌更快出声。
    // 本来就是边下边播，不是整首下完再播；这里只把"第一声"的等待再压缩一点。
    private static final int MIN_START_BYTES = 24 * 1024;

    // ---- 分段并发下载 ----
    private static final int SEG_COUNT = 4;
    private final Object segLock = new Object();
    private boolean[] segDone;
    private int segSize = 0;
    private int doneSegs = 0;
    private volatile int nextPrefixSeg = 0;

    public Mp3Player() {
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /** 音效档位：0 关闭 / 1 流行 / 2 摇滚 / 3 古典 / 4 人声 / 5 爵士 / 6 电子 / 7 低音 */
    public void setEffect(int n) {
        if (n < 0 || n > 7) n = 0;
        effectMode = n;
        applyEffectToTrack();
    }

    /** 把当前档位挂到 AudioTrack 的 session 上；车机没有 Equalizer 时静默忽略，绝不影响出声 */
    private void applyEffectToTrack() {
        try {
            if (eq != null) {
                try { eq.setEnabled(false); } catch (Throwable ig) {}
                try { eq.release(); } catch (Throwable ig) {}
                eq = null;
            }
            if (track == null || effectMode == 0) return;
            int session = 0;
            try { session = track.getAudioSessionId(); } catch (Throwable ig) {}
            eq = new android.media.audiofx.Equalizer(0, session);
            short bands = eq.getNumberOfBands();
            short[] range = eq.getBandLevelRange();
            float[] centers = new float[bands];
            for (short b = 0; b < bands; b++) {
                try { centers[b] = eq.getCenterFreq(b) / 1000f; } catch (Throwable ig) { centers[b] = 0; }
            }
            for (short b = 0; b < bands; b++) {
                float f = centers[b];
                float db = eqGain(effectMode, f);
                if (db < range[0] / 100f) db = range[0] / 100f;
                if (db > range[1] / 100f) db = range[1] / 100f;
                try { eq.setBandLevel(b, (short) (db * 100)); } catch (Throwable ig) {}
            }
            eq.setEnabled(true);
        } catch (Throwable t) {
            eq = null;
        }
    }

    /** 各档位在频率 f(Hz) 上的目标增益（dB） */
    private static float eqGain(int mode, float f) {
        switch (mode) {
            case 1: return (f >= 250 && f < 3000) ? 3f : 1f;              // 流行：抬中频
            case 2: return (f < 250) ? 4f : (f >= 2000 ? 2.5f : 0f);      // 摇滚：低频 + 高频
            case 3: return (f >= 250 && f < 1500) ? 3f : 1.5f;            // 古典：厚中低
            case 4: return (f >= 1000 && f < 5000) ? 4f : 0f;             // 人声：突出 1–4k
            case 5: return (f < 250 || (f >= 2000 && f < 8000)) ? 2.5f : 1f; // 爵士：温和两端
            case 6: return (f < 250) ? 4.5f : (f >= 4000 ? 3f : 0.5f);    // 电子：重低频 + 亮高频
            case 7: return (f < 300) ? 6f : 0f;                            // 低音
            default: return 0f;
        }
    }

    // ---------- 对外控制 ----------

    /** 设置播放源：url 网络地址 + cacheFile 下载/播放文件；本地文件 url 为空 */
    /** 预期完整文件最小字节数（按歌曲时长算；30 秒试听文件不达标 → 不写缓存标记） */
    private long expectedBytes = 200000;

    public void setExpectedBytes(long b) {
        expectedBytes = b > 200000 ? b : 200000;
    }

    public void setSource(String url, java.io.File cacheFile) {
        this.url = url;
        this.cacheFile = cacheFile;
    }

    /** 异步准备：本地文件直接解析准备；网络文件启动下载，达到缓冲阈值回调 onPrepared */
    public void prepareAsync() {
        stopped = false;
        completed = false;
        error = false;
        prepared = false;
        positionMs = 0;
        seekBaseMs = 0;
        pcmWritten = 0;
        dataStart = 0;          // 换歌必须清掉上一首的续传段起点，否则本地歌会被判成"未下载"读不出声
        pendingRestart = -1;
        abortDownload = false;
        if (url == null || url.length() == 0) {
            // 本地文件：直接解析并准备
            try {
                parseLocal();
                startDecode();
                prepared = true;
                if (listener != null) listener.onPrepared();
            } catch (Exception e) {
                fail();
            }
        } else {
            startDownload();
        }
    }

    /** 启动下载：大文件分段并发（Range 4 段），小文件单线程；边下边更新前缀进度 */
    private void startDownload() {
        downloadDone = false;
        downloadFailed = false;
        segSize = 0;
        doneSegs = 0;
        nextPrefixSeg = 0;
        downloadedBytes = 0;
        seekGap = false;   // v234：换歌/重开下载时清掉上一首的留洞标记
        try {
            java.io.File dir = cacheFile.getParentFile();
            if (dir != null) dir.mkdirs();
            java.io.File ok = new java.io.File(cacheFile.getAbsolutePath() + ".ok");
            ok.delete();
            // v235：没下完的半截文件不再删掉从头来。原来 cacheFile.delete() 让"关一次 App
            // 回来播同一首"必须从 0 重新下载，用户感知就是"老在加载"。
            // 现在按现有长度直接续传，缺多少补多少。
            long keep = cacheFile.exists() ? cacheFile.length() : 0;
            if (keep > MIN_START_BYTES) {
                pendingRestart = keep;
                resumeKeep = keep;
            } else {
                cacheFile.delete();
                pendingRestart = -1;
                resumeKeep = 0;
            }
        } catch (Exception e) {
        }
        // v163 安卓4.4 车机适配：跳过一次 HEAD 探测。
        // 车机上新建 TLS 连接本身要 3-8 秒，HEAD 等于白白多等一轮握手；
        // 且 4 条并发分段连接会分摊车机 WiFi 带宽、拖慢首帧，反而更晚出声。
        // 单连接顺序下载完全够用（128kbps 歌曲仅需 16KB/s，而车机带宽通常 >500KB/s）。
        boolean legacy = android.os.Build.VERSION.SDK_INT < 21;
        int total = 0;
        if (!legacy) {
            try {
                java.net.HttpURLConnection h = (java.net.HttpURLConnection)
                        new java.net.URL(url).openConnection();
                h.setRequestMethod("HEAD");
                h.setConnectTimeout(10000);
                h.setReadTimeout(10000);
                h.setInstanceFollowRedirects(true);
                h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 4.2; YumiMusic)");
                applyPlayHeaders(h, url);
                total = h.getContentLength();
                h.disconnect();
            } catch (Exception e) {
            }
        }
        // v229：并发分段下载无法在 seek 时按目标偏移续传——拖到未下载区会先空等 4 秒，
        // 再被退到「已下载末尾 -96KB」，实车表现就是"卡一下又弹回原处"。
        // 统一走顺序单线程 + restartDownloadAt：seek 命中未下载区立刻从目标字节续传，
        // 首播速度不变（本来就是一条连接顺序拉流），换来每次拖动都落到目标。
        singleMode = true;
        totalBytes = total > 0 ? total : 0;
        downloadThread = new Thread(new Runnable() {
            public void run() {
                downloadSingle();
            }
        });
        downloadThread.start();
    }

    /** 部分 CDN 只认来源页；Range 请求也必须是 identity 编码，避免被压缩成整段。 */
    private static void applyPlayHeaders(java.net.HttpURLConnection conn, String url) {
        if (conn == null || url == null) return;
        String u = url.toLowerCase();
        conn.setRequestProperty("Accept", "*/*");
        conn.setRequestProperty("Accept-Encoding", "identity");
        if (u.contains("kuwo.cn")) {
            conn.setRequestProperty("Referer", "http://www.kuwo.cn/");
        } else if (u.contains("music.126.net") || u.contains("163.com")) {
            conn.setRequestProperty("Referer", "https://music.163.com/");
        } else if (u.contains("kugou.com")) {
            conn.setRequestProperty("Referer", "http://m.kugou.com/");
        } else if (u.contains("qq.com")) {
            conn.setRequestProperty("Referer", "https://y.qq.com/");
        }
    }

    /** 分段下载线程：Range 下载一段，写文件对应偏移；段完成后推进前缀进度 */
    private void downloadSeg(final int seg) {
        long start = (long) seg * segSize;
        long end = (seg == SEG_COUNT - 1) ? totalBytes - 1 : (long) (seg + 1) * segSize - 1;
        boolean ok = false;
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 4.2; YumiMusic)");
            applyPlayHeaders(conn, url);
            conn.setRequestProperty("Range", "bytes=" + start + "-" + end);
            java.io.InputStream in = conn.getInputStream();
            RandomAccessFile raf = new RandomAccessFile(cacheFile, "rw");
            raf.seek(start);
            byte[] buf = new byte[16384];
            int n;
            long written = 0;
            while ((n = in.read(buf)) > 0) {
                raf.write(buf, 0, n);
                written += n;
                // 前缀连续进度：仅当本段是当前应贡献前缀的段才更新
                if (seg == nextPrefixSeg) {
                    downloadedBytes = (long) seg * segSize + written;
                    if (!prepared && downloadedBytes >= MIN_START_BYTES) {
                        firePreparedFromDownload();
                    }
                }
            }
            raf.close();
            in.close();
            ok = true;
        } catch (Exception e) {
        }
        synchronized (segLock) {
            if (ok) {
                segDone[seg] = true;
                // 推进前缀：本段完成则看下一段是否也已完成
                while (nextPrefixSeg < SEG_COUNT && segDone[nextPrefixSeg]) {
                    nextPrefixSeg++;
                    downloadedBytes = (long) nextPrefixSeg * segSize;
                    if (!prepared && downloadedBytes >= MIN_START_BYTES) {
                        firePreparedFromDownload();
                    }
                }
            }
            doneSegs++;
            if (doneSegs == SEG_COUNT) {
                finishDownload(ok && cacheReady());
            }
        }
    }

    /** 单线程下载（小文件或无 Content-Length）；支持 seek 时从任意偏移续传 */
    private void downloadSingle() {
        long base = 0;
        int retry = 0;
        boolean everRestarted = false;
        boolean ok = false;
        while (!stopped) {
            long rq = pendingRestart;
            if (rq >= 0) {
                pendingRestart = -1;
                base = rq;
                everRestarted = true;
            }
            abortDownload = false;
            java.net.HttpURLConnection conn = null;
            java.io.RandomAccessFile out = null;
            try {
                conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(20000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android 4.2; YumiMusic)");
                applyPlayHeaders(conn, url);
                if (base > 0) conn.setRequestProperty("Range", "bytes=" + base + "-");
                activeConn = conn;
                int code = conn.getResponseCode();
                int total = conn.getContentLength();
                if (total > 0) {
                    long abs = (code == 206) ? base + total : total;
                    if (totalBytes <= 0 || totalBytes < abs) totalBytes = (int) Math.min(abs, 0x7FFFFFFF);
                }
                // v230：安卓 4.x（SDK<21）不做 HEAD，prepare 阶段 totalBytes=0 → durationMs=0
                // → 进度条 max 只有 1，拖哪都回起点。下载响应一拿到 Content-Length 立刻重算时长。
                recalcDuration();
                java.io.InputStream in = conn.getInputStream();
                if (base > 0 && code != 206) {
                    // 服务器忽略 Range 返回整首：先丢掉前面 base 字节，保证写入偏移不错位
                    long drop = base;
                    byte[] skipBuf = new byte[16384];
                    while (drop > 0 && !stopped && !abortDownload) {
                        int r = in.read(skipBuf, 0, (int) Math.min(skipBuf.length, drop));
                        if (r < 0) break;
                        drop -= r;
                    }
                    if (drop > 0) { try { in.close(); } catch (Exception e) {} continue; }
                }
                out = new java.io.RandomAccessFile(cacheFile, "rw");
                out.seek(base);
                // v236：启动时从半截文件续传，[0, base) 的数据是有效的，dataStart 必须保持 0；
                // 只有 seek 到未下载区才真会留洞。v235 把 dataStart 直接设成 base，
                // 解码线程从 0 读时被 readOneFrame 判成"落在空洞之前"永远返回 -1，
                // 表现就是播放停在某一秒、进度条一直不动。
                dataStart = resumeKeep > 0 ? 0 : base;
                downloadedBytes = base;
                resumeKeep = 0;
                byte[] buf = new byte[16384];
                int n;
                long got = 0;
                while (!abortDownload && !stopped && (n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    got += n;
                    downloadedBytes = base + got;
                    if (!prepared && got >= MIN_START_BYTES) firePreparedFromDownload();
                }
                try { out.close(); } catch (Exception e) {}
                out = null;
                try { in.close(); } catch (Exception e) {}
                if (stopped) break;
                if (abortDownload) continue;   // 被 seek 打断 → 下一轮从新偏移续传
                ok = true;
                break;
            } catch (Exception e) {
                try { if (out != null) out.close(); } catch (Exception ig) {}
                out = null;
                if (stopped) break;
                if (abortDownload) continue;
                YLog.log("单线程下载中断: " + e + " 已收=" + downloadedBytes);
                if (!prepared && downloadedBytes > 0) firePreparedFromDownload();
                if (retry++ < 2 && downloadedBytes > 0) {
                    pendingRestart = downloadedBytes;   // 从断点续传，别把已经下好的部分浪费掉
                    continue;
                }
                break;
            } finally {
                activeConn = null;
                try { if (conn != null) conn.disconnect(); } catch (Throwable ig) {}
            }
        }
        if (stopped) return;
        // v238：ok 只代表"响应体读完了"，不代表读到了文件尾。seek 越界时服务器返回 206
        // 空体，ok 同样是 true、downloadedBytes 只等于起点，旧逻辑会把它当成"下载完成"
        // → 解码线程读不到帧就判 EOS → 自动下一曲。只有从 0 完整下到 EOF 才算完整。
        boolean complete = (base == 0 && ok) || downloadedBytes >= expectedBytes;
        synchronized (segLock) {
            downloadDone = true;
            downloadFailed = !complete;
        }
        if (everRestarted && seekGap) {
            // 只有"拖到还没下载的地方"才会在文件中间留空洞，这种情况不能写缓存完成标记；
            // v234 之前只要 seek 过一次就一律不写，导致拖过进度条的歌下次播放一定要重新
            // 从头下载——用户看到的"按了缓存还是在加载"就是它。
            return;
        }
        if (complete) {
            try {
                java.io.File okf = new java.io.File(cacheFile.getAbsolutePath() + ".ok");
                java.io.FileOutputStream os = new java.io.FileOutputStream(okf);
                os.write(1);
                os.close();
            } catch (Exception e) {
            }
        } else {
            try { cacheFile.delete(); } catch (Exception e) {}
        }
    }

    /** seek 目标超出已下载区：向服务器请求从 off 开始的续传，位置保持在目标 */
    private void restartDownloadAt(long off) {
        if (off > downloadedBytes) seekGap = true;   // v234：越过了未下载区，文件会留洞
        pendingRestart = off;
        dataStart = off;
        downloadedBytes = off;
        downloadDone = false;
        downloadFailed = false;
        abortDownload = true;
        try {
            java.net.HttpURLConnection c = activeConn;
            if (c != null) c.disconnect();
        } catch (Throwable t) {
        }
        Thread td = downloadThread;
        if (td == null || !td.isAlive()) {
            downloadThread = new Thread(new Runnable() {
                public void run() {
                    downloadSingle();
                }
            });
            downloadThread.start();
        }
    }

    /** 下载收尾：写完成标记或清理半截文件 */
    private void finishDownload(boolean ok) {
        synchronized (segLock) {
            downloadDone = true;
            downloadFailed = !ok;
        }
        if (ok) {
            try {
                java.io.File okf = new java.io.File(cacheFile.getAbsolutePath() + ".ok");
                java.io.FileOutputStream os = new java.io.FileOutputStream(okf);
                os.write(1);
                os.close();
            } catch (Exception e) {
            }
        } else {
            try { cacheFile.delete(); } catch (Exception e) {}
        }
    }

    private boolean cacheReady() {
        try {
            return cacheFile != null && cacheFile.length() >= expectedBytes;
        } catch (Exception e) {
            return false;
        }
    }

    /** 下载到缓冲阈值：切到解码线程开始播放（此时文件还在增长，解码线程按需等待） */
    private void firePreparedFromDownload() {
        synchronized (segLock) {
            if (prepared) return;
            prepared = true;
        }
        try {
            parseLocal();
            startDecode();
            if (listener != null) listener.onPrepared();
        } catch (Exception e) {
            fail();
        }
    }

    /** 解析本地文件：同步首帧，得到采样率/比特率/音频起始偏移 */
    private void parseLocal() throws Exception {
        RandomAccessFile raf = new RandomAccessFile(cacheFile, "r");
        long len = raf.length();
        // 本地文件模式：总长即文件长；下载模式：总长已由 Content-Length 提供
        if (url == null || url.length() == 0) {
            // v234：本地完整文件直接当"下载已完成"。之前 downloadDone 还是 false、
            // singleMode 还是 false，doSeek 会掉进并发分段那个"最多等 4 秒"的等待分支，
            // 已缓存的歌拖到尾巴附近就是明显的顿住。
            downloadDone = true;
            downloadFailed = false;
            downloadedBytes = Math.max(0, len);
            singleMode = true;
            if (len > 0) totalBytes = (int) Math.min(len, 0x7FFFFFFF);
        }
        byte[] hdr = new byte[4];
        long pos = 0;
        boolean found = false;
        while (pos + 4 <= len) {
            raf.seek(pos);
            raf.readFully(hdr);
            if ((hdr[0] & 0xFF) == 0xFF && (hdr[1] & 0xE0) == 0xE0) {
                found = true;
                break;
            }
            pos++;
            if (pos > 2000000) break; // 最多跳过 2MB（ID3/垃圾）
        }
        if (!found) throw new Exception("no mp3 frame");
        firstFramePos = (int) pos;
        int brIdx = (hdr[2] >> 4) & 0x0F;
        int srIdx = (hdr[2] >> 2) & 0x03;
        int chanMode = (hdr[3] >> 6) & 0x03;
        int[] BR = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0};
        bitrate = BR[brIdx];
        if (bitrate <= 0) bitrate = 128;
        int[] SR = {44100, 48000, 32000, 22050};
        sampleRate = SR[srIdx];
        if (srIdx == 3) sampleRate = 22050;
        channels = (chanMode == 3) ? 1 : 2;
        bytesPerSec = 8000 * bitrate / 8;
        // 时长优先用歌曲元数据：边下边播时 totalBytes 只是"已下载长度"，
        // 按它估算会把整首歌当成 4 秒，进度条 max 跟着变小 → 点哪都回起点
        if (durationHintMs > 0) {
            durationMs = durationHintMs;
        } else if (totalBytes > firstFramePos && bitrate > 0) {
            durationMs = (int) ((totalBytes - firstFramePos) * 8L / bitrate);
        }
        // v230：新歌从首个音频帧开始；随后下载拿到 Content-Length 会再补算时长
        decodeStartByte = -1;
        recalcDuration();
        raf.close();
    }

    /** 启动解码线程 + AudioTrack */
    private void startDecode() throws Exception {
        if (!createTrack()) {
            YLog.log("AudioTrack 创建失败：所有采样率/缓冲区组合均无法初始化");
            throw new Exception("AudioTrack 初始化失败");
        }

        MediaFormat fmt = MediaFormat.createAudioFormat("audio/mpeg", sampleRate, channels);
        fmt.setInteger(MediaFormat.KEY_IS_ADTS, 0);
        try {
            codec = MediaCodec.createDecoderByType("audio/mpeg");
        } catch (Throwable t) {
            YLog.log("MediaCodec 创建失败（车机无 mp3 解码器）：" + t);
            throw new Exception("MediaCodec 不可用");
        }
        codec.configure(fmt, null, null, 0);
        codec.start();
        try { inputBuffers = codec.getInputBuffers(); } catch (Exception e) { inputBuffers = null; }
        try { outputBuffers = codec.getOutputBuffers(); } catch (Exception e) { outputBuffers = null; }
        YLog.log("解码启动：rate=" + trackRate
                + " ch=" + channels + " srcRate=" + sampleRate);

        track.play();
        decodeRunning = true;
        decodeThread = new Thread(new Runnable() {
            public void run() {
                decodeLoop();
            }
        });
        decodeThread.start();
    }

    /**
     * 创建 AudioTrack（v163 加固）：安卓4.4 车机上 STREAM_MUSIC 构造常因
     * 采样率/缓冲区不被硬件接受而返回 STATE_UNINITIALIZED，此时 write() 会静默
     * 返回错误——表现正是"进度条在走但没声音"。这里逐档降级并校验初始化状态。
     */
    private boolean createTrack() {
        int chOut = (channels == 1)
                ? android.media.AudioFormat.CHANNEL_OUT_MONO
                : android.media.AudioFormat.CHANNEL_OUT_STEREO;
        int[] rates = {sampleRate, 44100, 48000};
        for (int i = 0; i < rates.length; i++) {
            int rate = rates[i];
            if (rate <= 0) continue;
            for (int pass = 0; pass < 2; pass++) {
                try {
                    int minBuf = android.media.AudioTrack.getMinBufferSize(rate, chOut,
                            android.media.AudioFormat.ENCODING_PCM_16BIT);
                    if (minBuf <= 0) minBuf = 65536;
                    int bufSize = (pass == 0) ? Math.max(minBuf * 2, 65536)
                                              : Math.max(minBuf * 4, 131072);
                    android.media.AudioTrack t = new android.media.AudioTrack(
                            android.media.AudioManager.STREAM_MUSIC,
                            rate, chOut, android.media.AudioFormat.ENCODING_PCM_16BIT,
                            bufSize, android.media.AudioTrack.MODE_STREAM);
                    if (t.getState() == android.media.AudioTrack.STATE_INITIALIZED) {
                        track = t;
                        trackRate = rate;
                        try { t.setStereoVolume(1.0f, 1.0f); } catch (Throwable ig) {}
                        applyEffectToTrack();
                        return true;
                    }
                    try { t.release(); } catch (Throwable ig) {}
                } catch (Throwable ignore) {
                }
            }
        }
        return false;
    }

    /** 解码主循环：帧对齐读取 → 喂解码器 → PCM 写 AudioTrack */
    private void decodeLoop() {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(cacheFile, "r");
            // v230：起始偏移由 seek / 重建流程决定，不再无条件从首个音频帧开始
            long st = decodeStartByte > 0 ? decodeStartByte : firstFramePos;
            raf.seek(st);
            YLog.log("decodeLoop 起始字节=" + st + " seekBase=" + seekBaseMs + "ms");
            long frameUs = 1152L * 1000000L / sampleRate; // 每帧时长
            long ptsUs = 0;
            byte[] frameBuf = new byte[2048];
            BufferInfo info = new BufferInfo();
            boolean eosSent = false;
            int frameIdx = 0;
            long stallStart = 0;   // v236：等下载的起始时刻，用于卡死检测
            int falseEndRetry = 0; // v238：把"读不到帧"误判成播完的次数

            while (decodeRunning && !stopped) {
                if (paused) {
                    try { Thread.sleep(30); } catch (Exception e) {}
                    continue;
                }
                if (seekPending) {
                    doSeek(raf, frameUs);
                    ptsUs = seekTargetMs * 1000L;
                    frameIdx = 0;
                    seekPending = false;
                    continue;
                }
                // 读一帧（帧对齐）
                int frLen = readOneFrame(raf, frameBuf);
                if (frLen <= 0) {
                    // 文件尾部：若还在下载则等，否则结束
                    if (!downloadDone) {
                        // v236：等下载加看门狗。之前网络 read 卡住时这里是无限 sleep(30)，
                        // 实车表现就是播放停在同一秒、进度条一直不动（readTimeout 还是 120 秒）。
                        // 连续 6 秒没有新数据就从当前位置重连续传。
                        if (stallStart == 0) stallStart = System.currentTimeMillis();
                        if (System.currentTimeMillis() - stallStart > 6000) {
                            stallStart = 0;
                            long pos = raf.getFilePointer();
                            YLog.log("等下载 6s 无进展，重连续传 pos=" + pos);
                            restartDownloadAt(Math.max(firstFramePos, pos - 8192));
                            try { Thread.sleep(150); } catch (Exception e) {}
                            continue;
                        }
                        try { Thread.sleep(30); } catch (Exception e) {}
                        continue;
                    }
                    // v238：downloadDone 也可能是"假完成"——seek 越界时续传请求返回空体，
                    // 或源站忽略 Range 只给了一小段，downloadSingle 照样会把 downloadDone
                    // 置 true。这种情况下读不到帧绝对不能当 EOS，否则拖一下进度条就会
                    // 走 onCompletion → 自动切下一首（实车"一拖进度条就下一曲"就是它）。
                    // 只要还没播到接近结尾，就回退一段重新对齐、重连续播，最多 3 次。
                    int durRef2 = durationHintMs > 0 ? durationHintMs : durationMs;
                    if (durRef2 > 0 && positionMs >= durRef2 - 3000) {
                        break;   // 确实播到结尾了，正常交棒
                    }
                    falseEndRetry++;
                    if (falseEndRetry > 3) {
                        YLog.log("连续读不到帧且未到结尾，停止续播 pos=" + positionMs + "/" + durRef2);
                        break;
                    }
                    long p = raf.getFilePointer();
                    long a = downloadedBytes > 0 ? downloadedBytes : raf.length();
                    long back = Math.max(dataStart, p - 65536);
                    if (back + 4096 >= a) back = Math.max(dataStart, a - 98304);
                    if (back < dataStart || back >= p) back = Math.max(dataStart, p - 8192);
                    if (back < dataStart) back = dataStart;
                    YLog.log("读帧失败但未到结尾 pos=" + positionMs + "/" + durRef2
                            + " byte=" + p + " avail=" + a + " → 回退续播 " + back
                            + " 第" + falseEndRetry + "次");
                    restartDownloadAt(back);
                    decodeStartByte = back;
                    seekBaseMs = positionMs;
                    pcmWritten = 0;
                    try { raf.seek(back); } catch (Throwable ig) {}
                    try { Thread.sleep(400); } catch (Exception ig) {}
                    continue;
                }
                stallStart = 0;
                falseEndRetry = 0;
                // 喂输入
                int inIdx;
                // v233：seek 响应优先。4000ms 太长，拖动后要等满一整拍才回到 doSeek，
                // 实车感知就是"松手卡住几秒"；1200ms 配合上面的 seekPending break 足够跟手。
                long timeout = 1200;
                while ((inIdx = codec.dequeueInputBuffer(timeout)) < 0 && decodeRunning && !stopped) {
                    drainOutput(info);
                    // v229：拖动进度条时立刻跳出等待去处理 seek，不再等满超时
                    if (seekPending) break;
                    if (paused) break;
                }
                if (inIdx < 0) continue;
                ByteBuffer ib = null;
                try {
                    if (inputBuffers != null && inIdx < inputBuffers.length) {
                        ib = inputBuffers[inIdx];
                    }
                } catch (Exception e) { }
                if (ib == null) {
                    continue;
                }
                ib.clear();
                ib.put(frameBuf, 0, frLen);
                codec.queueInputBuffer(inIdx, 0, frLen, ptsUs, 0);
                ptsUs += frameUs;
                frameIdx++;
                drainOutput(info);
            }
            // 结束：发 EOS，排空输出
            if (decodeRunning && !stopped && !eosSent) {
                eosSent = true;
                try {
                    int inIdx = codec.dequeueInputBuffer(50000);
                    if (inIdx >= 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, ptsUs,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    }
                } catch (Exception e) {
                }
                drainUntilEos(info);
            }
        } catch (Throwable t) {
            // v163：改用 Throwable 兜底——车机内存紧张时解码会抛 OutOfMemoryError，
            // 属于 Error 层，catch(Exception) 抓不到，会直接把进程带崩（表现为闪退）
            YLog.log("decodeLoop 异常: " + t);
            if (!stopped) {
                fail();
                return;
            }
        } finally {
            try { if (raf != null) raf.close(); } catch (Exception e) {}
        }
        if (!stopped && !error) {
            // 等 AudioTrack 播完
            // v236：加 3 秒上限。AudioTrack 的 playState 播空之后仍然是 PLAYSTATE_PLAYING，
            // 原来这个 while 会一直转下去 → 解码线程永远退不出来，completed / onCompletion
            // 都不触发，界面就停在最后一秒"一直不动"。
            try {
                long wt = System.currentTimeMillis();
                while (track.getPlayState() == android.media.AudioTrack.PLAYSTATE_PLAYING
                        && !paused && !stopped
                        && System.currentTimeMillis() - wt < 3000) {
                    Thread.sleep(50);
                }
            } catch (Exception e) {
            }
            if (!stopped) {
                completed = true;
                if (listener != null) listener.onCompletion();
            }
        }
    }

    /** 读取一帧（帧对齐，返回帧长；EOF/未下载到 返回 -1）
     *  可用字节数 = 下载前缀进度（分段并发时避免读到空洞） */
    private int readOneFrame(RandomAccessFile raf, byte[] buf) throws Exception {
        long pos = raf.getFilePointer();
        if (pos < dataStart) return -1;   // 落在续传空洞之前，等下载追上
        long avail = downloadedBytes > 0 ? downloadedBytes : raf.length();
        int skipped = 0;
        while (true) {
            if (pos + 4 > avail) return -1;
            raf.seek(pos);
            int b0 = raf.read();
            if (b0 != 0xFF) { pos++; continue; }
            int b1 = raf.read();
            if ((b1 & 0xE0) != 0xE0) { pos++; continue; }
            int b2 = raf.read();
            int b3 = raf.read();
            int brIdx = (b2 >> 4) & 0x0F;
            int srIdx = (b2 >> 2) & 0x03;
            int pad = (b2 >> 1) & 0x01;
            int[] BR = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0};
            int[] SR = {44100, 48000, 32000, 22050};
            int br = BR[brIdx];
            int sr = SR[srIdx];
            if (srIdx == 3) sr = 22050;
            if (br <= 0 || sr <= 0) { pos++; continue; }
            // MPEG1 Layer3：帧长 = 144 * bitrate / sampleRate + padding
            int frameLen = 144 * br * 1000 / sr + pad;
            if (frameLen < 24) { pos++; continue; }
            if (pos + frameLen > avail) return -1;
            buf = ensureSize(buf, frameLen);
            raf.seek(pos);
            raf.readFully(buf, 0, frameLen);
            raf.seek(pos + frameLen);
            return frameLen;
        }
    }

    private byte[] ensureSize(byte[] b, int n) {
        if (b.length >= n) return b;
        return new byte[n];
    }

    /**
     * 取输出 buffer（v163）：安卓4.4 MediaCodec 会随时返回 INFO_OUTPUT_BUFFERS_CHANGED，
     * 必须重新取 outputBuffers，否则旧数组长度不匹配 → 越界异常（正是"偶尔闪退"主因）。
     */
    private ByteBuffer takeOutputBuffer(int outIdx) {
        try {
            if (outputBuffers == null || outIdx >= outputBuffers.length) {
                outputBuffers = codec.getOutputBuffers();
            }
            if (outputBuffers != null && outIdx >= 0 && outIdx < outputBuffers.length) {
                return outputBuffers[outIdx];
            }
        } catch (Exception e) {
        }
        return null;
    }

    /**
     * v237：确保 AudioTrack 处于 PLAYING。车机上因为一次失败的 pause()/play()，
     * track 会永久停在 PAUSED，此时 write() 直接阻塞、positionMs 不再前进。
     * 每次写 PCM 之前都校一次状态，让它能自己爬起来。
     */
    private void ensurePlaying() {
        try {
            if (track == null || paused || stopped) return;
            int st = track.getPlayState();
            if (st != android.media.AudioTrack.PLAYSTATE_PLAYING) {
                YLog.log("AudioTrack 状态=" + st + "，主动 play()");
                track.play();
            }
        } catch (Throwable t) {
            YLog.log("AudioTrack play 失败: " + t);
        }
    }

    /** 排空解码输出到 AudioTrack */
    private void drainOutput(BufferInfo info) {
        if (codec == null || track == null) return;
        try {
            int outIdx;
            while ((outIdx = codec.dequeueOutputBuffer(info, 0)) >= 0) {
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0) {
                    ByteBuffer ob = takeOutputBuffer(outIdx);
                    if (ob != null) {
                        try {
                            ob.position(info.offset);
                            ob.limit(info.offset + info.size);
                        } catch (Exception bounds) { }
                        byte[] pcm = new byte[info.size];
                        ob.get(pcm);
                        if (!paused && !stopped) {
                            // v237：写之前先把 track 拉回 PLAYING。原来这里用
                            // getPlayState()==PLAYING 当前置条件，一旦 track 掉到 PAUSED 就
                            // 既不写也不恢复，声音和位置同时停住，再也没有机会自己起来。
                            ensurePlaying();
                            int w = track.write(pcm, 0, info.size);
                            if (w > 0) {
                                pcmWritten += w;
                                positionMs = seekBaseMs + (int) (pcmWritten * 1000L
                                        / (trackRate * channels * 2));
                            } else {
                                YLog.log("track.write 返回 " + w + "，重置播放状态");
                                try { track.flush(); } catch (Throwable ig) {}
                                ensurePlaying();
                            }
                        }
                    }
                }
                codec.releaseOutputBuffer(outIdx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
            }
            // v163 INFO 处理：-3 buffer 变更 / -2 格式变更 / -1 稍后再试
            if (outIdx == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                try { outputBuffers = codec.getOutputBuffers(); } catch (Exception e) { }
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                try {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey("sample-rate"))
                        trackRate = of.getInteger("sample-rate");
                } catch (Exception e) { }
            }
        } catch (Exception e) {
        }
    }

    private void drainUntilEos(BufferInfo info) {
        try {
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline && !stopped) {
                if (paused) {
                    try { Thread.sleep(30); } catch (Exception e) {}
                    continue;
                }
                int outIdx = codec.dequeueOutputBuffer(info, 20000);
                if (outIdx == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    try { outputBuffers = codec.getOutputBuffers(); } catch (Exception e) { }
                    continue;
                }
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    try {
                        MediaFormat of = codec.getOutputFormat();
                        if (of.containsKey("sample-rate"))
                            trackRate = of.getInteger("sample-rate");
                    } catch (Exception e) { }
                    continue;
                }
                if (outIdx >= 0) {
                    if (info.size > 0) {
                        ByteBuffer ob = takeOutputBuffer(outIdx);
                        if (ob != null) {
                            try {
                                ob.position(info.offset);
                                ob.limit(info.offset + info.size);
                            } catch (Exception bounds) { }
                            byte[] pcm = new byte[info.size];
                            ob.get(pcm);
                            // v237：同 drainOutput，写前先确保 track 在 PLAYING
                            ensurePlaying();
                            int w = track.write(pcm, 0, info.size);
                            if (w > 0) {
                                pcmWritten += w;
                                positionMs = seekBaseMs + (int) (pcmWritten * 1000L
                                        / (trackRate * channels * 2));
                            }
                        }
                    }
                    boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(outIdx, false);
                    if (eos) return;
                } else {
                    return;
                }
            }
        } catch (Exception e) {
        }
    }

    /** 跳转：重建解码器状态 + 从目标字节处继续（目标超出已下载/文件尾时回退，避免拖到尾巴变哑） */
    private void doSeek(RandomAccessFile raf, long frameUs) throws Exception {
        int target = seekTargetMs;
        // v238：不再用 durationMs 钳制目标。durationMs 是"解码估算"，VBR/截断时经常算小
        // （例如真实 2:00 被估成 56 秒），拿它钳制会让"拖到中段"直接落到文件尾，播两秒
        // 就 EOF → onCompletion → 自动下一曲。优先用歌曲元数据 durationHintMs，且只保证
        // 不越过末尾 1.5 秒（留余量，避免一拖就播完）。
        int durLimit = durationHintMs > 0 ? durationHintMs : durationMs;
        if (durLimit > 2000 && target > durLimit - 1500) target = durLimit - 1500;
        if (target < 0) target = 0;
        long fileLen = raf.length();
        long avail = downloadedBytes > 0 ? downloadedBytes : fileLen;
        // 用 Content-Length（totalBytes）按时长比例换算，而不是首帧比特率：
        // VBR 或头解析异常时 bitrate 可能失真，旧算法会把任意位置算成 0 → 拖动回起点
        long dataLen = (long) (totalBytes > firstFramePos ? totalBytes : Math.max(1, fileLen))
                - firstFramePos;
        if (dataLen < 1) dataLen = Math.max(1L, fileLen - firstFramePos);
        // 时长来源优先级：歌曲元数据 hint → 解码估算 → 比特率。三者都失效就不动位置，
        // 绝不能让 byteOff 算成 0 把歌曲拉回开头
        int durRef = durationHintMs > 0 ? durationHintMs : durationMs;
        long byRatio = durRef > 0 ? (long) ((double) target / durRef * dataLen) : -1L;
        long byBitrate = bytesPerSec > 0 ? (long) target * bytesPerSec / 1000L : -1L;
        long byteOff = Math.max(byRatio, byBitrate);
        if (byteOff < 0) {
            YLog.log("seek 放弃：无时长参考 target=" + target);
            return;
        }
        long want = firstFramePos + Math.max(0, byteOff);
        // v238：把目标钳在"确实有帧可读"的区间内。totalBytes 来自 Content-Length，个别源站
        // 报的长度比实际文件大（VBR 截断/估算值），按时长比例换算会落到文件尾之外：续传请求
        // 返回空体 → downloadDone 被置 true → 解码线程读一帧失败就判定"播完"→ onCompletion
        // → 自动下一曲。用户看到的"一拖进度条就切歌"就是这条链路。
        long limit = totalBytes > 0 ? Math.min((long) totalBytes, avail) : avail;
        if (limit > 0 && want > limit - 65536) {
            long clamped = Math.max(firstFramePos, limit - 65536);
            if (clamped < want) {
                YLog.log("seek 目标超尾，钳制 " + want + " → " + clamped + " limit=" + limit);
                want = clamped;
                if (durRef > 0) {
                    target = (int) ((want - firstFramePos) * (double) durRef / Math.max(1L, dataLen));
                } else if (bytesPerSec > 0) {
                    target = (int) ((want - firstFramePos) * 1000L / Math.max(1, bytesPerSec));
                } else {
                    target = 0;
                }
                if (target < 0) target = 0;
                if (durRef > 0 && target > durRef - 400) target = Math.max(0, durRef - 400);
            }
        }

        if (singleMode) {
            // 顺序单线程下载：目标不在当前连续段内就直接请求该偏移的续传。
            // 旧实现等 4 秒后把目标退到已下载末尾，下载不足 96KB 时等于退回起点。
            if (want < dataStart || want + 2048 > avail) {
                long from = Math.max(firstFramePos, want);
                YLog.log("seek 续传：from=" + from + " avail=" + avail);
                restartDownloadAt(from);
                want = from;
            }
        } else {
            // 分段并发模式：先等下载追上来（最多 4 秒），等不到再退到已下载末尾保证有声
            int waited = 0;
            while (want + 4096 > avail && !downloadDone && decodeRunning && !stopped && waited < 4000) {
                Thread.sleep(50);
                waited += 50;
                avail = downloadedBytes > 0 ? downloadedBytes : raf.length();
            }
            if (want + 2048 > avail) {
                want = Math.max(firstFramePos, avail - 98304);
                if (durRef > 0) {
                    target = (int) ((want - firstFramePos) * (double) durRef / Math.max(1L, dataLen));
                } else if (bytesPerSec > 0) {
                    target = (int) ((want - firstFramePos) * 1000L / Math.max(1, bytesPerSec));
                } else {
                    target = 0;
                }
                if (target < 0) target = 0;
            }
        }

        // v230：Android 4.x 车机上 codec.flush() 之后继续喂帧，解码器输出经常错乱——
        // 进度条跳到目标，声音却还在旧位置，或者干脆没声。seek 一律重建解码器：
        // 旧 codec 直接 release，用同一份 sampleRate/channels 新建，代价约 100ms，
        // 换来每次拖动都真的落在目标上。
        try {
            // v239：seek = 整条播放链重启，不是只换 codec。
            // 车机上 AudioTrack 一旦进入"缓冲区满 / write 阻塞"的状态，单独重建 MediaCodec
            // 根本救不回来——表现就是拖完进度条没声、位置不动、然后被当成播完切下一曲。
            // 这里连 AudioTrack 与 Equalizer 一起释放，下面再 startDecode() 建全新一套。
            releaseCodecAndTrack();
            YLog.log("seek 重启播放链 target=" + target + " byte=" + want);
        } catch (Throwable t) {
            YLog.log("seek 重启播放链失败: " + t);
            fail();
            return;
        }
        // v239：AudioTrack 已在上面整体释放，下面统一重建，这里只交接位置状态
        pcmWritten = 0;
        seekBaseMs = target;
        positionMs = target;
        seekTargetMs = target;
        decodeStartByte = want;
        try { raf.seek(want); } catch (Throwable ig) {}
        // 重开一套 AudioTrack + MediaCodec。失败就上报回调，绝不静默停在原地。
        try {
            startDecode();
            YLog.log("seek 完成，已重建 AudioTrack 与 MediaCodec");
        } catch (Throwable t) {
            YLog.log("seek 后 startDecode 失败: " + t);
            fail();
        }
    }

    /**
     * 按毫秒换算文件字节偏移（供「播完后再拖」的重启解码使用，换算规则与 doSeek 保持一致：
     * 元数据时长优先，其次按平均码率；目标超出已下载区时退到已下载末尾前 96KB，保证有声音）
     */
    private long byteForMs(int target, long fileLen) {
        long avail = downloadedBytes > 0 ? downloadedBytes : fileLen;
        long dataLen = (long) (totalBytes > firstFramePos ? totalBytes : Math.max(1, fileLen))
                - firstFramePos;
        if (dataLen < 1) dataLen = Math.max(1L, fileLen - firstFramePos);
        int durRef = durationHintMs > 0 ? durationHintMs : durationMs;
        long byRatio = durRef > 0 ? (long) ((double) target / durRef * dataLen) : -1L;
        long byBitrate = bytesPerSec > 0 ? (long) target * bytesPerSec / 1000L : -1L;
        long byteOff = Math.max(byRatio, byBitrate);
        if (byteOff < 0) byteOff = 0;
        long want = firstFramePos + Math.max(0, byteOff);
        if (avail > 0 && want + 2048 > avail) {
            want = Math.max(firstFramePos, avail - 98304);
        }
        return want;
    }

    // ---------- 控制 ----------

    public void start() {
        paused = false;
        try {
            if (track != null) {
                // 车机可能曾把媒体流音量压到 0，恢复播放时强制回到满音量
                try { track.setStereoVolume(1.0f, 1.0f); } catch (Throwable ig) {}
                if (track.getPlayState() != android.media.AudioTrack.PLAYSTATE_PLAYING) {
                    track.play();
                }
            }
        } catch (Throwable e) {
        }
    }

    /** 重获音频焦点后恢复输出音量并继续播（车机把媒体流 duck 到 0 时用） */
    public void restoreVolume() {
        try {
            if (track == null) return;
            track.setStereoVolume(1.0f, 1.0f);
            if (track.getPlayState() != android.media.AudioTrack.PLAYSTATE_PLAYING
                    && prepared && !paused && !stopped) {
                track.play();
            }
        } catch (Throwable t) {
        }
    }

    public void pause() {
        paused = true;
        try {
            if (track != null) track.pause();
        } catch (Exception e) {
        }
    }

    /**
     * v230：重算总时长。安卓 4.x 车机（SDK&lt;21）不发 HEAD，prepare 阶段 totalBytes=0，
     * durationMs 一直是 0，进度条 max 只有 1——用户拖到任何位置都等于"回起点"。
     * 下载响应一拿到 Content-Length 就立刻补算；有元数据时长时优先信元数据。
     */
    private void recalcDuration() {
        if (durationHintMs > 0) {
            durationMs = durationHintMs;
            return;
        }
        long total = totalBytes > firstFramePos ? totalBytes
                : (downloadedBytes > firstFramePos ? downloadedBytes : 0);
        if (total > firstFramePos && bitrate > 0) {
            int d = (int) ((total - firstFramePos) * 8L / bitrate);
            if (d > 0) durationMs = d;
        }
    }

    /** v230：播放链路快照（设置→诊断→诊断日志 置顶显示，实车排查"拖不动/点了不跳"用） */
    public String diag() {
        return "dur=" + durationMs + " hint=" + durationHintMs
                + " total=" + totalBytes + " dl=" + downloadedBytes
                + " dStart=" + dataStart + " br=" + bitrate
                + " pos=" + positionMs + " base=" + seekBaseMs
                + " seekPend=" + seekPending + " seekTgt=" + seekTargetMs
                + " codec=" + (codec != null) + " prep=" + prepared
                + " paused=" + paused + " done=" + completed
                + " err=" + error + " stop=" + stopped;
    }

    /** 由播放服务塞入歌曲元数据时长（毫秒），解决流式播放时 durationMs 算不出来的问题 */
    public void setDurationHint(int ms) {
        if (ms <= 0) return;
        durationHintMs = ms;
        // v229：元数据时长比「文件大小 ÷ 首帧码率」可信得多（VBR 时后者能差三成），
        // 拿到就立刻替换，否则进度条 max 与真实时长不符，拖到 60% 实际只跳到 40%
        durationMs = ms;
    }

    public void seekTo(int ms) {
        if (stopped || error) return;
        if (ms < 0) ms = 0;
        // 进度条 max 偶尔大于真实时长（VBR 估算偏差），拖到尾巴会被当成 EOS 直接静音
        if (durationMs > 0 && ms > durationMs - 400) ms = Math.max(0, durationMs - 400);
        if (completed) {
            // 播完后再拖进度：原来的解码线程已退出，必须重新起一条，否则"拖完就没声"
            completed = false;
            paused = false;
            seekBaseMs = ms;
            positionMs = ms;
            seekTargetMs = ms;
            seekPending = true;
            try {
                long startByte = firstFramePos;
                try {
                    java.io.RandomAccessFile rf = new java.io.RandomAccessFile(cacheFile, "r");
                    startByte = byteForMs(ms, rf.length());
                    rf.close();
                } catch (Throwable ig) {
                }
                if (startByte + 2048 > downloadedBytes) {
                    restartDownloadAt(startByte);
                }
                decodeStartByte = startByte;
                releaseCodecAndTrack();
                startDecode();
            } catch (Throwable t) {
                YLog.log("seek 重启失败: " + t);
                fail();
            }
            return;
        }
        seekTargetMs = ms;
        positionMs = ms;   // 立刻生效：拖动后进度条不再被心跳写回旧位置
        seekPending = true;
        // v230：不在 UI 线程动 AudioTrack——decodeLoop 正阻塞在 track.write()，
        // 这里再 pause/flush 会和它抢同一把锁，实车表现就是"松手后卡住、没动静"。
        // 清空输出缓冲统一放到解码线程的 doSeek 里做。
        YLog.log("seek 请求 " + ms + "ms（下一拍重建解码器）");
    }

    /** 释放解码器与 AudioTrack（seek 重启/异常恢复用），不动停止标志 */
    private void releaseCodecAndTrack() {
        decodeRunning = false;
        try { if (eq != null) { eq.release(); } } catch (Throwable ig) {}
        eq = null;
        try {
            if (codec != null) {
                try { codec.stop(); } catch (Exception e) {}
                try { codec.release(); } catch (Exception e) {}
            }
        } catch (Exception e) {}
        codec = null;
        try {
            if (track != null) {
                try { track.pause(); } catch (Exception e) {}
                try { track.flush(); } catch (Exception e) {}
                try { track.release(); } catch (Exception e) {}
            }
        } catch (Exception e) {}
        track = null;
        inputBuffers = null;
        outputBuffers = null;
    }

    public int getCurrentPosition() {
        return positionMs;
    }

    public boolean isPausedFlag() {
        return paused;
    }

    public boolean isStoppedFlag() {
        return stopped;
    }

    /**
     * v237：看门狗自救。位置停滞时先修 AudioTrack 状态（从主线程 play() 能解除解码线程
     * 在 write() 上的阻塞），再让解码线程从当前位置重建解码器继续。不赌具体卡在哪一环。
     */
    public void forceRecover() {
        if (stopped) return;
        try {
            YLog.log("看门狗自救 pos=" + positionMs + " paused=" + paused
                    + " completed=" + completed + " run=" + decodeRunning
                    + " track=" + (track == null ? -1 : track.getPlayState()));
            completed = false;
            paused = false;
            ensurePlaying();
            long startByte = firstFramePos;
            try {
                java.io.RandomAccessFile rf = new java.io.RandomAccessFile(cacheFile, "r");
                startByte = byteForMs(positionMs, rf.length());
                rf.close();
            } catch (Throwable ig) {
            }
            if (startByte + 2048 > downloadedBytes) {
                restartDownloadAt(startByte);
            }
            decodeStartByte = startByte;
            seekTargetMs = positionMs;
            seekPending = true;
            if (!decodeRunning) {
                // 解码线程已经退场：先把旧的 codec/track 释放掉再整条重起，避免叠加泄漏
                releaseCodecAndTrack();
                startDecode();
            }
        } catch (Throwable t) {
            YLog.log("看门狗自救失败: " + t);
        }
    }

    public int getDuration() {
        return durationMs;
    }

    public boolean isPlaying() {
        return prepared && !paused && !completed && !error && !stopped
                && track != null
                && track.getPlayState() == android.media.AudioTrack.PLAYSTATE_PLAYING;
    }

    public boolean isPrepared() {
        return prepared;
    }

    public boolean isCompleted() {
        return completed;
    }

    public int getDownloadedBytes() {
        return (int) downloadedBytes;
    }

    public int getTotalBytes() {
        return totalBytes;
    }

    public boolean isDownloadDone() {
        return downloadDone;
    }

    private void fail() {
        if (error) return;
        error = true;
        if (listener != null) listener.onError();
    }

    public void stop() {
        stopped = true;
        paused = false;
        decodeRunning = false;
    }

    public void reset() {
        stop();
        try {
            if (track != null) {
                try { track.stop(); } catch (Exception e) {}
                try { track.release(); } catch (Exception e) {}
            }
        } catch (Exception e) {
        }
        try {
            if (codec != null) {
                try { codec.stop(); } catch (Exception e) {}
                try { codec.release(); } catch (Exception e) {}
            }
        } catch (Exception e) {
        }
        try { if (eq != null) { eq.release(); } } catch (Throwable ig) {}
        eq = null;
        track = null;
        codec = null;
        prepared = false;
        completed = false;
        error = false;
        dataStart = 0;
        pendingRestart = -1;
        abortDownload = false;
    }

    public void release() {
        reset();
        downloadThread = null;
        decodeThread = null;
    }
}
