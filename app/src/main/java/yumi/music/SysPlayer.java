package yumi.music;

import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v240：播放内核换成系统 MediaPlayer，只播本地缓存文件。
 *
 * 为什么换：之前手写 MediaCodec + AudioTrack 的那套，在车机 ROM 上会出现
 *  · seek 后解码器不出帧，位置定格
 *  · AudioTrack 掉到 PAUSED 后 write() 永久阻塞
 *  · seek 落点算错，读不到帧就被当成"播完"，直接切下一曲
 * 改参数、加看门狗都只能绕着走，改不干净。
 *
 * MediaPlayer 播本地文件的 seek 是系统实现，拖动必然落在目标位置；
 * 代价是首次播放要先把整首缓存完（约 2~5 秒），缓存过的歌秒开。
 * 安卓 4.2 上 MediaPlayer 播本地 MP3 是标准能力，不存在 30 秒假结束的问题
 * （那个坑只发生在播 http 流的时候，这里不再播流）。
 */
public class SysPlayer {

    public interface Listener {
        void onPrepared();
        void onCompletion();
        void onError();
    }

    private Listener listener;
    private MediaPlayer mp;
    private android.media.audiofx.Equalizer eq;
    private final Handler main = new Handler(Looper.getMainLooper());

    private File file;
    private String url;
    private volatile boolean prepared, completed, error, stopped, paused;
    private volatile boolean downloadDone = true;
    private volatile long downloadedBytes = 0;
    private volatile int totalBytes = 0;
    private volatile int positionMs = 0;
    private int durationHintMs = 0;
    private int effectMode = 0;
    /** 播放倍速：0.5–2.0，默认 1.0 */
    private float speed = 1f;
    private Thread dlThread;
    private volatile int token = 0;
    private int seekAfterPrepared = -1;
    /** v359：恢复上次播放时先定位到进度，但不上来自动出声。 */
    private volatile boolean startPaused = false;

    public void setListener(Listener l) { listener = l; }

    /** 兼容旧接口：新内核按整首缓存，不再按字节判断试听 */
    public void setExpectedBytes(long b) { }

    public void setDurationHint(int ms) { if (ms > 0) durationHintMs = ms; }

    public void setEffect(int n) {
        effectMode = n;
        applyEffect();
    }

    /** 设置倍速；暂停时先记住，恢复播放后生效。 */
    public void setSpeed(float s) {
        if (s < 0.5f) s = 0.5f;
        if (s > 2f) s = 2f;
        speed = s;
        applySpeed();
    }

    public float getSpeed() {
        return speed;
    }

    private void applySpeed() {
        if (mp == null || !prepared) return;
        try {
            if (!mp.isPlaying()) return;
            mp.setPlaybackParams(new android.media.PlaybackParams().setSpeed(speed));
        } catch (Throwable ig) {
        }
    }

    public void setSource(String url, File cacheFile) {
        this.url = url;
        this.file = cacheFile;
        try {
            if (cacheFile != null) {
                File parent = cacheFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
            }
        } catch (Throwable ig) {
        }
        this.token++;
        this.prepared = false;
        this.completed = false;
        this.error = false;
        this.paused = false;
        this.stopped = false;
        this.positionMs = 0;
        this.seekAfterPrepared = -1;
        this.startPaused = false;
        this.downloadDone = (url == null || url.length() == 0);
        releaseMp();
    }

    public void prepareAsync() {
        if (file == null) { fail(); return; }
        if (url == null || url.length() == 0) {
            if (!file.exists() || file.length() <= 0) { fail(); return; }
            openFile();
            return;
        }
        java.io.File ok = new java.io.File(file.getAbsolutePath() + ".ok");
        if (ok.exists() && file.exists() && file.length() > 102400) {
            openFile();
            return;
        }
        dlThread = new Thread(new Runnable() {
            public void run() { downloadAll(); }
        });
        dlThread.start();
    }

    // ---------- 播放 ----------

    private void openFile() {
        final int my = token;
        try {
            releaseMp();
            mp = new MediaPlayer();
            mp.setAudioStreamType(android.media.AudioManager.STREAM_MUSIC);
            mp.setDataSource(file.getAbsolutePath());
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer m) {
                    if (my != token) return;
                    prepared = true;
                    paused = startPaused;
                    completed = false;
                    positionMs = 0;
                    applyEffect();
                    try {
                        m.setVolume(1.0f, 1.0f);
                        if (!startPaused) {
                            m.start();
                            applySpeed();
                        }
                    } catch (Throwable ig) {}
                    if (seekAfterPrepared >= 0) {
                        try { m.seekTo(seekAfterPrepared); positionMs = seekAfterPrepared; } catch (Throwable ig) {}
                        seekAfterPrepared = -1;
                    }
                    YLog.log("SysPlayer 就绪：dur=" + safeDuration() + " file=" + file.getName());
                    if (listener != null) listener.onPrepared();
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) {
                    if (my != token) return;
                    completed = true;
                    if (listener != null) listener.onCompletion();
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer m, int what, int extra) {
                    YLog.log("SysPlayer 播放错误 what=" + what + " extra=" + extra);
                    if (my == token) fail();
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Throwable t) {
            YLog.log("SysPlayer 打开失败: " + t);
            fail();
        }
    }

    // ---------- 下载（整首） ----------

    private void downloadAll() {
        final int my = token;
        boolean ok = false;
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            File tmp = new File(file.getAbsolutePath() + ".part");
            try { if (tmp.exists()) tmp.delete(); } catch (Throwable ig) {}
            // v267：yumi_cache 目录没人建过（清缓存/新装后必现），FileOutputStream 直接抛
            // FileNotFoundException，所有歌都下载失败、表现就是「点了不播」。
            File parent = tmp.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 4.2; YumiMusic)");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            int len = conn.getContentLength();
            if (len > 0) totalBytes = len;
            in = conn.getInputStream();
            out = new FileOutputStream(tmp);
            byte[] buf = new byte[16384];
            int n;
            long got = 0;
            while ((n = in.read(buf)) > 0) {
                if (stopped || my != token) { out.flush(); throw new Exception("被取消"); }
                out.write(buf, 0, n);
                got += n;
                downloadedBytes = got;
            }
            out.close(); out = null;
            in.close(); in = null;
            if (got <= 0) throw new Exception("空文件");
            if (file.exists()) file.delete();
            if (!tmp.renameTo(file)) throw new Exception("改名失败");
            FileOutputStream of = new FileOutputStream(new File(file.getAbsolutePath() + ".ok"));
            of.write(1);
            of.close();
            ok = true;
            YLog.log("SysPlayer 整首缓存完成 " + got + " 字节");
        } catch (Throwable t) {
            YLog.log("SysPlayer 下载失败: " + t);
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ig) {}
            try { if (in != null) in.close(); } catch (Throwable ig) {}
            try { if (conn != null) conn.disconnect(); } catch (Throwable ig) {}
            downloadDone = true;
        }
        if (my != token || stopped) return;
        if (!ok) { fail(); return; }
        downloadedBytes = file.length();
        totalBytes = (int) Math.min(file.length(), 0x7FFFFFFF);
        main.post(new Runnable() {
            public void run() { if (my == token && !stopped) openFile(); }
        });
    }

    // ---------- 控制 ----------

    public void start() {
        paused = false;
        try {
            if (mp != null) {
                mp.setVolume(1.0f, 1.0f);
                if (!mp.isPlaying() && prepared && !completed) {
                    mp.start();
                    applySpeed();
                }
            }
        } catch (Throwable ig) {}
    }

    public void restoreVolume() {
        try { if (mp != null) mp.setVolume(1.0f, 1.0f); } catch (Throwable ig) {}
    }

    /** 恢复播放状态用：prepared 后保持暂停，不自动 start。 */
    public void setStartPaused(boolean value) { startPaused = value; }

    public void pause() {
        paused = true;
        try { if (mp != null && mp.isPlaying()) mp.pause(); } catch (Throwable ig) {}
    }

    /** 拖动进度：系统 MediaPlayer 的 seek 是异步的，不会阻塞主线程 */
    public void seekTo(int ms) {
        if (ms < 0) ms = 0;
        int dur = getDuration();
        if (dur > 2000 && ms > dur - 1500) ms = dur - 1500;
        positionMs = ms;
        completed = false;
        if (mp != null && prepared) {
            try { mp.seekTo(ms); } catch (Throwable ig) {}
        } else {
            seekAfterPrepared = ms;
        }
    }

    public int getCurrentPosition() {
        try {
            if (mp != null && prepared) {
                int p = mp.getCurrentPosition();
                positionMs = p;
                return p;
            }
        } catch (Throwable ig) {}
        return positionMs;
    }

    public int getDuration() {
        try {
            if (mp != null && prepared) {
                int d = mp.getDuration();
                if (d > 0) return d;
            }
        } catch (Throwable ig) {}
        return durationHintMs > 0 ? durationHintMs : 0;
    }

    public boolean isPlaying() {
        try {
            return prepared && !paused && !completed && !error && !stopped
                    && mp != null && mp.isPlaying();
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean isPrepared() { return prepared; }
    public boolean isCompleted() { return completed; }
    public boolean isPausedFlag() { return paused; }
    public boolean isStoppedFlag() { return stopped; }
    public boolean isDownloadDone() { return downloadDone; }
    public long getDownloadedBytes() { return downloadedBytes; }
    public int getTotalBytes() { return totalBytes; }

    /** 看门狗兜底：位置卡住时重新定位并继续 */
    public void forceRecover() {
        completed = false;
        paused = false;
        try {
            if (mp != null && prepared) {
                int p = Math.max(0, mp.getCurrentPosition());
                YLog.log("SysPlayer 看门狗自救 pos=" + p);
                mp.seekTo(p);
                if (!mp.isPlaying()) mp.start();
            }
        } catch (Throwable ig) {}
    }

    public String diag() {
        return "内核=MediaPlayer prep=" + prepared + " pos=" + getCurrentPosition()
                + " dur=" + getDuration() + " pause=" + paused + " done=" + completed
                + " err=" + error + " stop=" + stopped
                + " dl=" + downloadedBytes + "/" + totalBytes;
    }

    public void stop() {
        stopped = true;
        try { if (mp != null) mp.stop(); } catch (Throwable ig) {}
    }

    public void reset() {
        token++;
        stopped = true;
        releaseMp();
        prepared = false; completed = false; error = false; paused = false;
        positionMs = 0; seekAfterPrepared = -1; startPaused = false;
        downloadDone = true; downloadedBytes = 0; totalBytes = 0;
        stopped = false;
    }

    public void release() {
        stopped = true;
        token++;
        releaseMp();
    }

    // ---------- 内部 ----------

    private void releaseMp() {
        try {
            if (eq != null) { try { eq.setEnabled(false); } catch (Throwable ig) {} eq.release(); eq = null; }
        } catch (Throwable ig) {}
        try {
            if (mp != null) { try { mp.reset(); } catch (Throwable ig) {} mp.release(); }
        } catch (Throwable ig) {}
        mp = null;
    }

    private void applyEffect() {
        try {
            if (eq != null) { try { eq.setEnabled(false); } catch (Throwable ig) {} eq.release(); eq = null; }
            if (mp == null || effectMode == 0) return;
            eq = new android.media.audiofx.Equalizer(0, mp.getAudioSessionId());
            short bands = eq.getNumberOfBands();
            short[] range = eq.getBandLevelRange();
            for (short b = 0; b < bands; b++) {
                float f = 0;
                try { f = eq.getCenterFreq(b) / 1000f; } catch (Throwable ig) {}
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

    private static float eqGain(int mode, float f) {
        switch (mode) {
            case 1: return (f >= 250 && f < 3000) ? 3f : 1f;
            case 2: return (f < 250) ? 4f : (f >= 2000 ? 2.5f : 0f);
            case 3: return (f >= 250 && f < 1500) ? 3f : 1.5f;
            case 4: return (f >= 1000 && f < 5000) ? 4f : 0f;
            case 5: return (f < 250 || (f >= 2000 && f < 8000)) ? 2.5f : 1f;
            case 6: return (f < 250) ? 4.5f : (f >= 4000 ? 3f : 0.5f);
            case 7: return (f < 300) ? 6f : 0f;
            default: return 0f;
        }
    }

    private int safeDuration() {
        try { if (mp != null) return mp.getDuration(); } catch (Throwable t) {}
        return 0;
    }

    private void fail() {
        error = true;
        prepared = false;
        if (listener != null) listener.onError();
    }
}
