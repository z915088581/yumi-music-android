package yumi.music;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;

import com.bubblewater.audiofx.integration.Media3FxProcessor;

import java.io.File;
import java.io.InterruptedIOException;
import java.io.InputStream;

/**
 * 播放内核：media3 / ExoPlayer，只播本地缓存文件。
 *
 * 换到 media3 的原因：bwaudiofx 的完整 DSP（动态响度、谐波修复、声场、软限幅）
 * 需要拿到解码后的 PCM，MediaPlayer 无法注入；ExoPlayer 的 AudioProcessor 链可以。
 *
 * 仍然保留「先整首缓存再播」的策略：避免车机弱网下边下边播卡顿，
 * 缓存过的歌秒开；seek 由 ExoPlayer 负责，不再手写解码线程。
 */
@UnstableApi
public class SysPlayer {

    public interface Listener {
        void onPrepared();
        void onCompletion();
        void onError();
    }

    private final Context appContext;
    private Listener listener;
    private ExoPlayer player;
    private Media3FxProcessor fxProcessor;
    private final Handler main = new Handler(Looper.getMainLooper());

    private File file;
    private Uri fileUri;
    private String url;
    private volatile boolean prepared, completed, error, stopped, paused;
    private volatile boolean downloadDone = true;
    private volatile long downloadedBytes = 0;
    private volatile int totalBytes = 0;
    private volatile int positionMs = 0;
    private int durationHintMs = 0;
    private int effectMode = 0;
    private boolean ducked;
    private Thread dlThread;
    private volatile int token = 0;
    private int seekAfterPrepared = -1;
    /** v359：恢复上次播放时先定位到进度，但不上来自动出声。 */
    private volatile boolean startPaused = false;

    public SysPlayer(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public void setListener(Listener l) { listener = l; }

    public void setDurationHint(int ms) { if (ms > 0) durationHintMs = ms; }

    /** 切换 bwaudiofx 预设；播放中即时生效（内部 50 ms 交叉淡入）。 */
    public void setEffect(int n) {
        effectMode = EffectPresets.clamp(n);
        try {
            if (fxProcessor != null) fxProcessor.setPreset(EffectPresets.id(effectMode));
        } catch (Throwable ig) {
        }
    }

    public void setSource(String url, File cacheFile) {
        this.url = url;
        this.file = cacheFile;
        this.fileUri = null;
        try {
            if (cacheFile != null) {
                File parent = cacheFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
            }
        } catch (Throwable ig) {
        }
        resetSourceState();
    }

    /**
     * 直接播放 content:// 文件（下载到系统音乐库 Music/YUMI 的歌就是这种）。
     * MediaStore 给的是 Uri，拿不到稳定绝对路径，必须走解析器读。
     */
    public void setSourceUri(Uri uri) {
        this.url = null;
        this.file = null;
        this.fileUri = uri;
        resetSourceState();
    }

    private synchronized void invalidateRequest() {
        token++;
        if (dlThread != null) dlThread.interrupt();
        dlThread = null;
    }

    private void resetSourceState() {
        invalidateRequest();
        durationHintMs = 0;
        downloadedBytes = 0;
        totalBytes = 0;
        this.prepared = false;
        this.completed = false;
        this.error = false;
        this.paused = false;
        this.stopped = false;
        this.positionMs = 0;
        this.seekAfterPrepared = -1;
        this.startPaused = false;
        this.downloadDone = (url == null || url.length() == 0);
        releasePlayer();
    }

    public void prepareAsync() {
        prepareAsync(false);
    }

    void prepareAsync(boolean refresh) {
        if (fileUri != null) {
            if (!uriExists(fileUri)) { fail(); return; }
            openFile();
            return;
        }
        if (file == null) { fail(); return; }
        if (url == null || url.length() == 0) {
            if (!file.exists() || file.length() <= 0) { fail(); return; }
            openFile();
            return;
        }
        if (!refresh && AudioTransfer.cached(file)) {
            downloadDone = true;
            openFile();
            return;
        }
        // 在调度前捕获来源。旧线程晚启动时不能读到新歌的 token、链接或缓存路径。
        final int my = token;
        final File target = file;
        final String source = url;
        dlThread = new Thread(() -> downloadAll(my, target, source));
        dlThread.start();
    }

    // ---------- 播放 ----------

    private void openFile() {
        final int my = token;
        try {
            releasePlayer();
            fxProcessor = new Media3FxProcessor();
            fxProcessor.setPreset(EffectPresets.id(effectMode));

            DefaultRenderersFactory renderers = new DefaultRenderersFactory(appContext) {
                @Override
                protected AudioSink buildAudioSink(Context context,
                                                   boolean enableFloatOutput,
                                                   boolean enableAudioTrackPlaybackParams) {
                    return new DefaultAudioSink.Builder(context)
                            .setAudioProcessors(new AudioProcessor[]{fxProcessor})
                            // DSP 只处理 16-bit PCM，保持整型输出
                            .setEnableFloatOutput(false)
                            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                            .build();
                }
            };

            player = new ExoPlayer.Builder(appContext, renderers).build();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), false);
            player.setVolume(ducked ? 0.2f : 1f);
            player.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int state) {
                    if (my != token) return;
                    if (state == Player.STATE_READY && !prepared) {
                        prepared = true;
                        completed = false;
                        paused = startPaused;
                        if (seekAfterPrepared >= 0) {
                            try {
                                player.seekTo(seekAfterPrepared);
                                positionMs = seekAfterPrepared;
                            } catch (Throwable ig) {}
                            seekAfterPrepared = -1;
                        }
                        YLog.log("SysPlayer 就绪：dur=" + safeDuration()
                                + " effect=" + EffectPresets.name(effectMode)
                                + " file=" + (fileUri != null
                                    ? fileUri.getLastPathSegment() : file.getName()));
                        if (listener != null) listener.onPrepared();
                    } else if (state == Player.STATE_ENDED) {
                        completed = true;
                        paused = true;
                        if (listener != null) listener.onCompletion();
                    }
                }

                @Override public void onPlayerError(PlaybackException e) {
                    YLog.log("SysPlayer 播放错误: " + e);
                    if (my == token) fail();
                }
            });
            player.setMediaItem(MediaItem.fromUri(fileUri != null ? fileUri : Uri.fromFile(file)));
            // MusicService.onReady() 拿到焦点后再启动，避免在 Android 7 上抢先出声。
            player.setPlayWhenReady(false);
            player.prepare();
        } catch (Throwable t) {
            YLog.log("SysPlayer 打开失败: " + t);
            fail();
        }
    }

    private boolean uriExists(Uri uri) {
        try {
            Cursor c = appContext.getContentResolver()
                    .query(uri, new String[]{OpenableColumns.SIZE}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0) > 0;
                } finally {
                    c.close();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            InputStream in = appContext.getContentResolver().openInputStream(uri);
            if (in != null) {
                try { return true; } finally { in.close(); }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // ---------- 下载（整首） ----------

    private void downloadAll(int my, File target, String source) {
        if (my != token || stopped) return;
        try {
            AudioTransfer.fetch(source, target, 15000, 30000, (got, total) -> {
                synchronized (SysPlayer.this) {
                    if (my != token || stopped) throw new InterruptedIOException("被取消");
                    downloadedBytes = got;
                    totalBytes = (int) Math.max(0, Math.min(total, Integer.MAX_VALUE));
                }
            }, part -> {
                synchronized (SysPlayer.this) {
                    if (my != token || stopped) throw new InterruptedIOException("被取消");
                    AudioTransfer.publish(part, target);
                }
            });
        } catch (Exception e) {
            if (my != token || stopped) return;
            YLog.log("SysPlayer 下载失败: " + e);
            main.post(() -> {
                if (my != token || stopped) return;
                downloadDone = true;
                fail();
            });
            return;
        }
        main.post(() -> {
            if (my != token || stopped) return;
            downloadDone = true;
            totalBytes = (int) Math.min(downloadedBytes, Integer.MAX_VALUE);
            openFile();
        });
    }

    // ---------- 控制 ----------

    public void start() {
        paused = false;
        try {
            if (player != null) {
                player.setVolume(ducked ? 0.2f : 1f);
                player.setPlayWhenReady(true);
                if (prepared && !completed) player.play();
            }
        } catch (Throwable ig) {}
    }

    public void duckVolume() {
        ducked = true;
        try { if (player != null) player.setVolume(0.2f); } catch (RuntimeException ignored) {}
    }

    public void restoreVolume() {
        ducked = false;
        try { if (player != null) player.setVolume(1f); } catch (Throwable ig) {}
    }

    /** 恢复播放状态用：prepared 后保持暂停，不自动 start。 */
    public void setStartPaused(boolean value) { startPaused = value; }

    public void pause() {
        paused = true;
        try { if (player != null) player.pause(); } catch (Throwable ig) {}
    }

    /** 拖动进度：ExoPlayer 的 seek 是异步的，不会阻塞主线程 */
    public void seekTo(int ms) {
        if (ms < 0) ms = 0;
        int dur = getDuration();
        if (dur > 2000 && ms > dur - 1500) ms = dur - 1500;
        positionMs = ms;
        completed = false;
        if (player != null && prepared) {
            try { player.seekTo(ms); } catch (Throwable ig) {}
        } else {
            seekAfterPrepared = ms;
        }
    }

    public int getCurrentPosition() {
        try {
            if (player != null && prepared) {
                int p = (int) Math.max(0, player.getCurrentPosition());
                positionMs = p;
                return p;
            }
        } catch (Throwable ig) {}
        return positionMs;
    }

    public int getDuration() {
        try {
            if (player != null && prepared) {
                long d = player.getDuration();
                if (d != C.TIME_UNSET && d > 0) return (int) d;
            }
        } catch (Throwable ig) {}
        return durationHintMs > 0 ? durationHintMs : 0;
    }

    public boolean isPlaying() {
        try {
            return prepared && !paused && !completed && !error && !stopped
                    && player != null && player.isPlaying();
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
            if (player != null && prepared) {
                int p = getCurrentPosition();
                YLog.log("SysPlayer 看门狗自救 pos=" + p);
                player.seekTo(p);
                player.setPlayWhenReady(true);
                player.play();
            }
        } catch (Throwable ig) {}
    }

    public String diag() {
        return "内核=media3 prep=" + prepared + " pos=" + getCurrentPosition()
                + " dur=" + getDuration() + " pause=" + paused + " done=" + completed
                + " err=" + error + " stop=" + stopped
                + " effect=" + EffectPresets.name(effectMode)
                + " dl=" + downloadedBytes + "/" + totalBytes;
    }

    public void stop() {
        stopped = true;
        invalidateRequest();
        try { if (player != null) player.stop(); } catch (Throwable ig) {}
    }

    public void reset() {
        invalidateRequest();
        stopped = true;
        releasePlayer();
        prepared = false; completed = false; error = false; paused = false;
        positionMs = 0; seekAfterPrepared = -1; startPaused = false;
        downloadDone = true; downloadedBytes = 0; totalBytes = 0;
        stopped = false;
    }

    public void release() {
        stopped = true;
        invalidateRequest();
        releasePlayer();
    }

    // ---------- 内部 ----------

    private void releasePlayer() {
        try {
            if (player != null) {
                player.setPlayWhenReady(false);
                player.release();
            }
        } catch (Throwable ig) {}
        player = null;
        fxProcessor = null;
    }

    private int safeDuration() {
        try {
            if (player != null) {
                long d = player.getDuration();
                if (d != C.TIME_UNSET && d > 0) return (int) d;
            }
        } catch (Throwable t) {}
        return 0;
    }

    private void fail() {
        error = true;
        prepared = false;
        if (listener != null) listener.onError();
    }
}
