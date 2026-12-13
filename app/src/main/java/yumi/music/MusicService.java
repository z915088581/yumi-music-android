package yumi.music;
import yumi.music.model.*;
import yumi.music.store.FavoritesStore;
import yumi.music.store.PlaybackStateStore;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.session.PlaybackState;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.graphics.drawable.Icon;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

/** 音乐播放服务：自研 MP3 播放内核（下载+MediaCodec+AudioTrack）
 *  绕开安卓 4.2 MediaPlayer 播 http 流 30 秒假结束问题；即点即播，边下边播 */
public class MusicService extends Service {
    /** v385：同一个方向盘键可能同时走 Activity 和 MediaSession，去重避免一按双切。 */
    private static long lastMediaKeyAt = 0L;
    public static boolean claimMediaKey() {
        long now = System.currentTimeMillis();
        if (now - lastMediaKeyAt < 280L) return false;
        lastMediaKeyAt = now;
        return true;
    }

    public static final String CMD_TOGGLE = "yumi.cmd.TOGGLE";
    public static final String CMD_NEXT = "yumi.cmd.NEXT";
    public static final String CMD_PREV = "yumi.cmd.PREV";
    public static final String CMD_FAVORITE = "yumi.cmd.FAVORITE";
    public static final String CMD_OPEN_QUEUE = "yumi.cmd.OPEN_QUEUE";
    /** 只刷新通知外观（切换通知栏样式后调用）。 */
    public static final String CMD_REFRESH_NOTIF = "yumi.cmd.REFRESH_NOTIF";

    // 播放模式
    public static final int MODE_LIST = 0;     // 列表循环
    public static final int MODE_SINGLE = 1;   // 单曲循环
    public static final int MODE_SHUFFLE = 2;  // 随机播放

    private SysPlayer player;
    private final List<Song> playlist = new ArrayList<Song>();
    private int currentIndex = -1;
    private boolean loading = false;
    // v237 播放看门狗
    private boolean watchdogStarted = false;
    private int dogLastPos = -1;
    private long dogLastAt = 0;
    /** 缓冲/加载期间用户拖了进度：先存起来，onReady 后再 seek，别让这一下白拖 */
    private int pendingSeekMs = -1;
    private int mode = MODE_LIST;
    private PlaybackStateStore playbackState;
    private boolean restoringPlayback = false;
    private int restoreSeekMs = -1;
    private boolean restorePaused = false;
    private int restoreDisplayPos = -1;
    private boolean currentStartPaused = false;
    private long lastPlaybackSaveAt = 0L;

    private AudioManager audioManager;
    /** v302 手机状态栏插件（系统通知栏媒体条） */
    private boolean fgStarted = false;
    /** v385：App 界面在前台时不再显示顶部媒体条，避免和底部播放栏重复 */
    private boolean appUiVisible = false;
    /** v386：Activity 还没绑定 Service 时也先压住富媒体条，避免启动瞬间顶部闪一条 */
    private static volatile boolean processUiVisible = false;
    /** v385：Android 5+ 的 MediaSession，保证回桌面后方向盘媒体键仍然有效 */
    private Object mediaSession;
    private Object mediaSessionCallback;
    private String lastNotifKey = "";
    private String notifCoverUrl = "";
    private android.graphics.Bitmap notifCoverBitmap;
    private static final int PI_IMMUTABLE = 0x04000000;
    // v163 嘟嘟桌面插件 / 方向盘按键：安卓4.4 生态的标准协议是 RemoteControlClient
    private android.media.RemoteControlClient remoteControl;
    private boolean hasAudioFocus = false;
    private AudioManager.OnAudioFocusChangeListener focusListener;

    private final Handler mHandler = new Handler();
    private final IBinder binder = new LocalBinder();
    /** v403：自动缓存定时任务；只在播放服务存活期间运行。 */
    private final Runnable autoCacheTick = new Runnable() {
        @Override public void run() {
            if (!autoCacheOn) return;
            try { autoCacheBatch(); } catch (Throwable t) { }
            mHandler.postDelayed(this, Math.max(1, autoCacheMin) * 60_000L);
        }
    };
    /** v407：音乐自动清理缓存定时任务；无论自动缓存开关是否开启都运行。 */
    private final Runnable cachePruneTick = new Runnable() {
        @Override public void run() {
            pruneCache(MusicService.this, cacheKeepMin);
            mHandler.postDelayed(this, 30 * 60_000L);
        }
    };

    /** 重排音乐自动清理任务；设置变更后调用。 */
    public void refreshCachePruneSchedule() {
        try { mHandler.removeCallbacks(cachePruneTick); } catch (Throwable t) { }
        mHandler.postDelayed(cachePruneTick, 60_000L);
    }

    /** v403：重排自动缓存任务；设置变更或歌单切换后调用。 */
    public void refreshAutoCacheSchedule() {
        try { mHandler.removeCallbacks(autoCacheTick); } catch (Throwable t) { }
        if (autoCacheOn) mHandler.postDelayed(autoCacheTick, 5_000L);
    }
    /** 当前尝试音质档位（0=exhigh 1=high 2=medium 3=low），播放失败自动降档 */
    private int retryLevel = 0;
    /** 短试听/坏链强制直连解锁兜底标记（每首歌最多一次，防死循环） */
    private boolean forcedDirect = false;
    /** v393：首点取链为空时自动补一次直连，避免用户必须切两次歌才成功。 */
    private int autoRetryCount = 0;

    /** 预缓存下一首完整文件开关（设置面板控制） */
    public static boolean precache = false;
    /** 边听边存开关（设置面板控制） */
    public static boolean saveOnPlay = false;
    /** v403：自动缓存开关 / 间隔分钟 / 每次缓存首数（设置面板控制） */
    public static boolean autoCacheOn = false;
    public static int autoCacheMin = 30;
    public static int autoCacheCount = 5;
    /** 音乐完整缓存保留分钟数；默认 30 天。 */
    public static int cacheKeepMin = 43200;
    /** URL 缓存：id → 播放地址（网易云链约 20 分钟过期，10 分钟 TTL 防用旧链） */
    public static final java.util.HashMap<Long, String> urlCache =
            new java.util.HashMap<Long, String>();
    public static final java.util.HashMap<Long, Long> urlCacheTime =
            new java.util.HashMap<Long, Long>();
    private static final long URL_TTL = 10 * 60 * 1000L;
    /** v404：全 App 同一时间只允许一个完整文件下载，避免预缓存和自动缓存同时抓同一首。 */
    private static final Object DOWNLOAD_LOCK = new Object();

    public static String urlCacheGet(long id) {
        Long t = urlCacheTime.get(id);
        if (t == null) return null;
        if (System.currentTimeMillis() - t.longValue() > URL_TTL) {
            urlCache.remove(id);
            urlCacheTime.remove(id);
            return null;
        }
        return urlCache.get(id);
    }

    public static void urlCachePut(long id, String u) {
        if (u == null || u.length() == 0) return;
        urlCache.put(id, u);
        urlCacheTime.put(id, System.currentTimeMillis());
    }

    public class LocalBinder extends Binder {
        public MusicService getService() {
            return MusicService.this;
        }
    }

    /** 音效模式应用：0关闭 1流行 2摇滚 3古典 4人声（仅记录，播放下次生效由播放器档位决定） */
    private int effectMode = 0;
    public void applyEffect(int n) {
        effectMode = n;
        try { if (player != null) player.setEffect(n); } catch (Throwable t) { }
        android.util.Log.i("YumiMusic", "effect=" + n);
    }
    public int getEffectMode() {
        return effectMode;
    }

    /** 悬浮窗用主题色：与主界面 SkinStore 的 accent 保持一致 */
    private int themeAccent() {
        try {
            return new yumi.music.store.SkinStore(this).getAccent();
        } catch (Throwable t) {
            return 0xFF2FC6C6;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // v421：后台服务先启动时也要能进入崩溃恢复页。
        CrashHandler.install(this);
        try { YLog.init(this); } catch (Throwable t) { }
        player = new SysPlayer(this);
        playbackState = new PlaybackStateStore(this);
        try {
            yumi.music.store.SkinStore ss = new yumi.music.store.SkinStore(this);
            effectMode = ss.getEffect();
            autoCacheOn = ss.isAutoCacheOn();
            autoCacheMin = ss.getAutoCacheMin();
            autoCacheCount = ss.getAutoCacheCount();
            cacheKeepMin = ss.getCacheKeepMin();
        } catch (Throwable t) { }
        try { player.setEffect(effectMode); } catch (Throwable t) { }
        player.setListener(new SysPlayer.Listener() {
            public void onPrepared() {
                mHandler.post(new Runnable() {
                    public void run() {
                        onReady();
                    }
                });
            }

            public void onCompletion() {
                mHandler.post(new Runnable() {
                    public void run() {
                        onSongEnd();
                    }
                });
            }

            public void onError() {
                mHandler.post(new Runnable() {
                    public void run() {
                        onPlayError();
                    }
                });
            }
        });
        startAsForeground();
        registerMediaButtons();
        startWatchdog();
        refreshAutoCacheSchedule();
        pruneCache(this, cacheKeepMin);
        refreshCachePruneSchedule();
    }

    /**
     * v237：播放看门狗。位置连续 8 秒不动（不是用户暂停、也不是在加载）就强制自救——
     * 兜住 AudioTrack 掉到 PAUSED 后 track.write 永久阻塞、解码器死掉等任何死锁。
     * 每 4 秒检查一次，代价可忽略。
     */
    private void startWatchdog() {
        if (watchdogStarted) return;
        watchdogStarted = true;
        mHandler.postDelayed(new Runnable() {
            public void run() {
                try {
                    if (player != null && !loading
                            && !player.isPausedFlag() && !player.isStoppedFlag()) {
                        int p = player.getCurrentPosition();
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (p == dogLastPos) {
                            if (dogLastAt == 0) {
                                dogLastAt = now;
                            } else if (now - dogLastAt >= 8000) {
                                dogLastAt = 0;
                                player.forceRecover();
                            }
                        } else {
                            dogLastAt = 0;
                        }
                        dogLastPos = p;
                    }
                } catch (Throwable t) {
                }
                if (watchdogStarted) mHandler.postDelayed(this, 4000);
            }
        }, 4000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String a = intent.getAction();
            if (CMD_TOGGLE.equals(a)) {
                togglePlay();
            } else if (CMD_NEXT.equals(a)) {
                next();
            } else if (CMD_PREV.equals(a)) {
                prev();
            } else if (CMD_FAVORITE.equals(a)) {
                toggleFavoriteFromNotification();
            } else if (CMD_OPEN_QUEUE.equals(a)) {
                try {
                    openAppPendingIntent().send();
                } catch (Throwable ignored) { }
            } else if (CMD_REFRESH_NOTIF.equals(a)) {
                updateStatusNotification(true);
            }
        }
        return START_STICKY;
    }

    private void toggleFavoriteFromNotification() {
        try {
            Song s = getCurrentSong();
            if (s == null) return;
            FavoritesStore fs = favStore;
            if (fs == null) {
                fs = new FavoritesStore(this);
                favStore = fs;
            }
            if (fs.isFav(s.id)) fs.remove(s.id); else fs.add(s);
            updateStatusNotification(true);
        } catch (Throwable ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void registerMediaButtons() {
        try {
            audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
            ComponentName cn = new ComponentName(getPackageName(),
                    MediaButtonReceiver.class.getName());
            if (android.os.Build.VERSION.SDK_INT < 21) {
                audioManager.registerMediaButtonEventReceiver(cn);
            }

            // RemoteControlClient：安卓4.4 车机桌面（含嘟嘟"通用音乐"协议）通过它读取
            // 当前歌曲信息与播放状态；同时它是方向盘媒体键的标准路由目标
            Intent mediaIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
            mediaIntent.setComponent(cn);
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, mediaIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT);
            remoteControl = new android.media.RemoteControlClient(pi);
            remoteControl.setPlaybackState(android.media.RemoteControlClient.PLAYSTATE_STOPPED);
            audioManager.registerRemoteControlClient(remoteControl);

            focusListener = new AudioManager.OnAudioFocusChangeListener() {
                public void onAudioFocusChange(int focusChange) {
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                        hasAudioFocus = false;
                        try { if (player != null && player.isPlaying()) { player.pause(); publishState(2); updateFloatUI(); } } catch (Throwable t) {}
                    } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        hasAudioFocus = false;
                        try { if (player != null && player.isPlaying()) { player.pause(); publishState(2); updateFloatUI(); } } catch (Throwable t) {}
                    } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                        hasAudioFocus = true;
                        // 车机曾把媒体流压到 0 时，重获焦点后恢复输出音量
                        try { if (player != null) player.restoreVolume(); } catch (Throwable t) {}
                    }
                }
            };
            audioManager.requestAudioFocus(focusListener,
                    AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            hasAudioFocus = true;
            if (android.os.Build.VERSION.SDK_INT >= 21) setupMediaSession();
            mHandler.removeCallbacks(mediaRebind);
            mHandler.postDelayed(mediaRebind, 15000);
        } catch (Throwable e) {
        }
    }

    /** v385：把当前歌曲和播放状态同步给 MediaSession，系统才会把媒体键路由过来。 */
    private void updateMediaSessionPlayback() {
        if (mediaSession == null) return;
        try {
            Song song = getCurrentSong();
            MediaMetadata.Builder mb = new MediaMetadata.Builder();
            if (song != null) {
                mb.putString(MediaMetadata.METADATA_KEY_TITLE,
                        song.name == null ? "" : song.name);
                mb.putString(MediaMetadata.METADATA_KEY_ARTIST,
                        song.artist == null ? "" : song.artist);
                mb.putString(MediaMetadata.METADATA_KEY_ALBUM,
                        song.album == null ? "" : song.album);
                if (song.durationMs > 0) {
                    mb.putLong(MediaMetadata.METADATA_KEY_DURATION, song.durationMs);
                }
                if (notifCoverBitmap != null) {
                    mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, notifCoverBitmap);
                    mb.putBitmap(MediaMetadata.METADATA_KEY_ART, notifCoverBitmap);
                }
                String line = currentLyricLine();
                if (line.length() > 0) {
                    mb.putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, line);
                }
                mb.putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                        song.name == null ? "" : song.name);
                mb.putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                        song.artist == null ? "" : song.artist);
            }
            mediaSession.getClass().getMethod("setMetadata", MediaMetadata.class)
                    .invoke(mediaSession, mb.build());

            int st = isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
            PlaybackState.Builder pb = new PlaybackState.Builder();
            pb.setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_SEEK_TO);
            try {
                PlaybackState.CustomAction queueAction = new PlaybackState.CustomAction.Builder(
                        "yumi.queue", "播放队列", R.drawable.ic_stat_queue).build();
                PlaybackState.CustomAction favAction = new PlaybackState.CustomAction.Builder(
                        "yumi.fav", "收藏", R.drawable.ic_stat_heart).build();
                pb.addCustomAction(queueAction);
                pb.addCustomAction(favAction);
            } catch (Throwable ignored) { }
            pb.setState(st, getPosition(), isPlaying() ? 1.0f : 0.0f);
            mediaSession.getClass().getMethod("setPlaybackState", PlaybackState.class)
                    .invoke(mediaSession, pb.build());
        } catch (Throwable ignored) { }
    }

    /** v385：Android 5+ 用 MediaSession 接管媒体键，回桌面/后台也能切歌。 */
    private void setupMediaSession() {
        if (android.os.Build.VERSION.SDK_INT < 21) return;
        if (mediaSession != null) {
            try {
                boolean active = new yumi.music.store.SkinStore(this).isCtrlOn();
                mediaSession.getClass().getMethod("setActive", boolean.class)
                        .invoke(mediaSession, Boolean.valueOf(active));
            } catch (Throwable ignored) { }
            return;
        }
        try {
            MediaSession ms = new MediaSession(this, "YUMI MUSIC");
            MediaSession.Callback cb = new MediaSession.Callback() {
                @Override public void onPlay() {
                    if (!claimMediaKey()) return;
                    mHandler.post(new Runnable() { public void run() {
                        if (!isPlaying()) togglePlay();
                    }});
                }
                @Override public void onPause() {
                    if (!claimMediaKey()) return;
                    mHandler.post(new Runnable() { public void run() {
                        if (isPlaying()) togglePlay();
                    }});
                }
                @Override public void onStop() {
                    if (!claimMediaKey()) return;
                    mHandler.post(new Runnable() { public void run() {
                        if (isPlaying()) togglePlay();
                    }});
                }
                @Override public void onSkipToNext() {
                    if (!claimMediaKey()) return;
                    mHandler.post(new Runnable() { public void run() { next(); }});
                }
                @Override public void onSkipToPrevious() {
                    if (!claimMediaKey()) return;
                    mHandler.post(new Runnable() { public void run() { prev(); }});
                }
                @Override public void onCustomAction(String action, android.os.Bundle extras) {
                    if ("yumi.fav".equals(action)) {
                        mHandler.post(new Runnable() { public void run() {
                            toggleFavoriteFromNotification();
                        }});
                    } else if ("yumi.queue".equals(action)) {
                        try {
                            openAppPendingIntent().send();
                        } catch (Throwable ignored) { }
                    }
                }
            };
            ms.setCallback(cb);
            ms.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            boolean active = new yumi.music.store.SkinStore(this).isCtrlOn();
            ms.setActive(active);
            mediaSession = ms;
            mediaSessionCallback = cb;
            updateMediaSessionPlayback();
        } catch (Throwable t) {
            YLog.log("MediaSession: " + t);
            mediaSession = null;
            mediaSessionCallback = null;
        }
    }

    /** 上报当前歌曲给车机桌面（嘟嘟桌面"通用音乐"插件据此显示） */
    @SuppressWarnings("deprecation")
    private void publishNow(Song s) {
        if (s != null) updateStatusNotification(false);
        if (mediaSession != null) updateMediaSessionPlayback();
        if (s == null || remoteControl == null) return;
        try {
            android.media.RemoteControlClient.MetadataEditor ed =
                    remoteControl.editMetadata(true);
            ed.putString(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE, s.name);
            ed.putString(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST,
                    s.artist == null ? "" : s.artist);
            ed.putString(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM,
                    s.album == null ? "" : s.album);
            if (s.durationMs > 0) {
                ed.putLong(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION,
                        s.durationMs);
            }
            ed.apply();
        } catch (Throwable t) {
        }
        updateStatusNotification(false);
    }

    /** 上报播放状态（0停止 1播放 2暂停）给车机桌面 */
    @SuppressWarnings("deprecation")
    private void publishState(int state) {
        updateStatusNotification(false);
        if (mediaSession != null) updateMediaSessionPlayback();
        if (remoteControl == null) return;
        try {
            int st;
            if (state == 1) st = android.media.RemoteControlClient.PLAYSTATE_PLAYING;
            else if (state == 2) st = android.media.RemoteControlClient.PLAYSTATE_PAUSED;
            else st = android.media.RemoteControlClient.PLAYSTATE_STOPPED;
            long pos = 0;
            try { if (player != null) pos = player.getCurrentPosition(); } catch (Throwable t) {}
            // 一参数版本在安卓4.4 可用（带位置/速度的版本在部分低版本 SDK 骨架中缺失）
            remoteControl.setPlaybackState(st);
        } catch (Throwable t) {
        }
        updateStatusNotification(false);
    }

    public void setList(List<Song> list) {
        if (list == null) return;
        // 先拷贝再清空：调用方可能把 getList() 返回的内部队列原样传回来，
        // 直接 clear 会把入参也清空，导致后续 playIndex 越界、界面变成「还没有播放」。
        ArrayList<Song> copy = new ArrayList<>(list);
        playlist.clear();
        playlist.addAll(copy);
        currentIndex = -1;
        if (autoCacheOn) refreshAutoCacheSchedule();
    }

    public List<Song> getList() {
        return playlist;
    }

    /** 播放指定下标（异步取地址 + 缓冲）；fresh=true 表示用户主动播放（音质从超清开始）
     *  自研内核：网络歌边下边播（缓冲 1-2 秒出声），缓存完整则直接播本地，无 30 秒限制 */
    public void playIndex(final int index, final boolean fresh) {
        if (index < 0 || index >= playlist.size()) return;
        currentIndex = index;
        int startSeek = restoreSeekMs;
        boolean startPaused = restorePaused;
        restoreSeekMs = -1;
        restorePaused = false;
        currentStartPaused = startPaused;
        pendingSeekMs = startSeek > 0 ? startSeek : -1;
        final Song song = playlist.get(index);
        // 切歌即同步到车机桌面（嘟嘟插件），不必等解码就绪
        publishNow(song);
        publishState(0);
        forcedDirect = false;
        if (fresh) {
            retryLevel = Api.getQualityPref();
            autoRetryCount = 0;
        }
        loading = true;
        song.failed = false;
        song.loading = true;
        if (fresh) retryLevel = Api.getQualityPref();
        try { player.reset(); } catch (Exception e) {}
        if (!restoringPlayback) savePlaybackState();

        new Thread(new Runnable() {
            public void run() {
                String url = song.localPath;
                if (url == null || url.length() == 0) {
                    url = urlCacheGet(song.id);
                    if (url == null || url.length() == 0) {
                        // 按 Song.source 走对应官方接口；失败时 SourceHub 会跨源匹配
                        try {
                            url = Api.getPlayUrl(song, retryLevel);
                        } catch (Exception e) {
                            url = "";
                        }
                    }
                }
                final String furl = url;
                mHandler.post(new Runnable() {
                    public void run() {
                        song.loading = false;
                        if (currentIndex != index) return;
                        if (furl == null || furl.length() == 0) {
                            // v393：第一次全链为空时不再直接把歌标失败。自动补一次直连，
                            // 800ms 后重试；用户不用再手动切走再切回来。
                            if (autoRetryCount < 1) {
                                autoRetryCount++;
                                song.loading = true;
                                loading = true;
                                mHandler.postDelayed(new Runnable() {
                                    public void run() {
                                        if (currentIndex == index) {
                                            forcedDirect = true;
                                            playIndexDirect(index, retryLevel);
                                        }
                                    }
                                }, 800);
                                return;
                            }
                            loading = false;
                            song.failed = true;
                            clearRestoreState();
                            return;
                        }
                        urlCachePut(song.id, furl);
                        try {
                            player.reset();
                            if (furl.startsWith("http")) {
                                // 缓存完整 → 播本地；否则边下边播
                                java.io.File cf = cacheFile(song);
                                java.io.File ok = cacheOkFile(song);
                                // v234：缓存命中只看 .ok 标记 + 文件非空。
                                // 原来用 cf.length() >= expectedMinBytes(song) 判断，而那个值是
                                // 按 20KB/s（160kbps）估的，128kbps 的歌长度永远"不够" → 缓存早就完整的
                                // 歌每次播放都重新下载，拖动进度条自然像在"加载缓存"。
                                if (ok.exists() && cf.exists() && cf.length() > 102400) {
                                    player.setSource(null, cf);
                                    player.setDurationHint((int) song.durationMs);
                                } else {
                                    player.setSource(furl, cf);
                                    player.setExpectedBytes(expectedMinBytes(song));
                                    player.setDurationHint((int) song.durationMs);
                                }
                            } else if (furl.startsWith("content://")) {
                                // 下载到系统音乐库的歌：MediaStore 只给 content URI
                                player.setSourceUri(android.net.Uri.parse(furl));
                            } else {
                                player.setSource(null, new java.io.File(furl));
                            }
                            player.setStartPaused(currentStartPaused);
                            loading = true;
                            player.prepareAsync();
                        } catch (Exception e) {
                            loading = false;
                            song.failed = true;
                            clearRestoreState();
                        }
                    }
                });
            }
        }).start();
    }

    /** 播放就绪：开始播放 + 边听边存 + 预缓存 */
    private void onReady() {
        forcedDirect = false;
        loading = false;
        Song s = getCurrentSong();
        if (s != null) s.loading = false;
        // v163 车机桌面协议：播放前确保音频焦点在握，否则车机其他音源会把我们静音
        requestFocusIfNeeded();
        boolean startPaused = currentStartPaused;
        if (!startPaused) player.start();
        if (pendingSeekMs > 0) {
            int ps = pendingSeekMs;
            pendingSeekMs = -1;
            try { player.seekTo(ps); } catch (Exception e) {}
        }
        if (startPaused) {
            try { player.pause(); } catch (Exception e) {}
        }
        clearRestoreState();
        if (s != null) {
            publishNow(s);
            publishState(startPaused ? 2 : 1);
            if (saveOnPlay) saveToLocal(s);
            if (precache) precacheNext();
        }
        updateFloatUI();
        savePlaybackState();
    }

    /** 播放前补请音频焦点（首次注册失败或曾被其他 App 抢走后重取） */
    @SuppressWarnings("deprecation")
    private void requestFocusIfNeeded() {
        if (hasAudioFocus) return;
        try {
            if (audioManager == null)
                audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (audioManager == null || focusListener == null) return;
            int r = audioManager.requestAudioFocus(focusListener,
                    AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            hasAudioFocus = (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        } catch (Throwable t) {
        }
    }

    /** 歌曲结束：短试听(<60s)强制直连解锁重播一次；单曲循环重播；否则下一首 */
    private void onSongEnd() {
        loading = false;
        Song s = getCurrentSong();
        // 只有"整首本来就短/播到 45 秒前就 EOF"才算试听链，避免用户拖到前段后正常播完被误判成试听从头重播
        boolean shortPlay = s != null && player != null
                && player.getCurrentPosition() < 45000
                && s.durationMs > 60000
                && (s.localPath == null || s.localPath.length() == 0);
        if (shortPlay && !forcedDirect && s != null) {
            forcedDirect = true;
            urlCache.remove(s.id);
            playIndexDirect(currentIndex, retryLevel);
            return;
        }
        forcedDirect = false;
        if (mode == MODE_SINGLE && currentIndex >= 0) {
            try {
                player.seekTo(0);
                player.start();
                return;
            } catch (Exception e) {
            }
        }
        next();
    }

    /** 播放错误：先强制直连解锁一次，再自动降一档音质重试 */
    private void onPlayError() {
        loading = false;
        Song s = getCurrentSong();
        if (s != null) s.loading = false;
        if (s != null && !forcedDirect && currentIndex >= 0
                && (s.localPath == null || s.localPath.length() == 0)) {
            forcedDirect = true;
            urlCache.remove(s.id);
            playIndexDirect(currentIndex, retryLevel);
            return;
        }
        if (retryLevel < 3) {
            retryLevel++;
            playIndex(currentIndex, false);
            return;
        }
        if (s != null) s.failed = true;
        clearRestoreState();
        try { player.reset(); } catch (Exception e) {}
    }

    /** 强制重新取流（官方接口偶发超时后重试） */
    private void playIndexDirect(final int index, final int lv) {
        if (index < 0 || index >= playlist.size()) return;
        final Song song = playlist.get(index);
        loading = true;
        song.failed = false;
        song.loading = true;
        try { player.reset(); } catch (Exception e) {}
        new Thread(new Runnable() {
            public void run() {
                String url = "";
                try {
                    url = Api.getPlayUrl(song, lv);
                } catch (Exception e) {
                    url = "";
                }
                final String furl = url;
                mHandler.post(new Runnable() {
                    public void run() {
                        song.loading = false;
                        if (currentIndex != index) return;
                        if (furl == null || furl.length() == 0) {
                            // v392：直连+多源都空时才降档再试，而不是直接把歌曲标失败。
                            if (lv < 3) {
                                retryLevel = lv + 1;
                                playIndex(index, false);
                            } else {
                                loading = false;
                                song.failed = true;
                                clearRestoreState();
                            }
                            return;
                        }
                        urlCachePut(song.id, furl);
                        try {
                            player.reset();
                            java.io.File cf = cacheFile(song);
                            java.io.File ok = cacheOkFile(song);
                            // v234：同上，只认 .ok 标记 + 非空文件，不再用估算字节数卡缓存命中
                            if (ok.exists() && cf.exists() && cf.length() > 102400) {
                                player.setSource(null, cf);
                            } else {
                                player.setSource(furl, cf);
                                player.setExpectedBytes(expectedMinBytes(song));
                            }
                            player.setDurationHint((int) song.durationMs);
                            player.setStartPaused(currentStartPaused);
                            loading = true;
                            player.prepareAsync();
                        } catch (Exception e) {
                            loading = false;
                            song.failed = true;
                            clearRestoreState();
                        }
                    }
                });
            }
        }).start();
    }

    public void togglePlay() {
        if (currentIndex < 0) {
            if (playlist.size() > 0) playIndex(0, true);
            return;
        }
        if (loading) return;
        try {
            if (player.isPlaying()) {
                player.pause();
                publishState(2);
            } else {
                requestFocusIfNeeded();
                player.start();
                publishState(1);
            }
        } catch (Exception e) {}
        savePlaybackState();
        updateFloatUI();
    }

    public void next() {
        if (playlist.size() == 0) return;
        int i;
        if (mode == MODE_SHUFFLE) {
            if (playlist.size() == 1) {
                i = 0;
            } else {
                do {
                    i = (int) (Math.random() * playlist.size());
                } while (i == currentIndex);
            }
        } else {
            i = currentIndex + 1;
            if (i >= playlist.size()) i = 0;
        }
        playIndex(i, true);
    }

    /** 切换播放模式：列表循环 -> 单曲循环 -> 随机 -> 列表循环 */
    public void nextMode() {
        mode = (mode + 1) % 3;
        savePlaybackState();
    }

    public int getMode() {
        return mode;
    }

    public String getModeText() {
        switch (mode) {
            case MODE_SINGLE: return "单曲";
            case MODE_SHUFFLE: return "随机";
            default: return "循环";
        }
    }

    /** 清空播放列表 */
    public void clearList() {
        playlist.clear();
        currentIndex = -1;
        if (playbackState != null) playbackState.clear();
        try { player.reset(); } catch (Exception e) {}
    }

    public void prev() {
        if (playlist.size() == 0) return;
        try {
            if (currentIndex >= 0 && player.getCurrentPosition() > 3000) {
                player.seekTo(0);
                savePlaybackState();
                return;
            }
        } catch (Exception e) {}
        int i = currentIndex - 1;
        if (i < 0) i = playlist.size() - 1;
        playIndex(i, true);
    }

    public void seekTo(int ms) {
        if (player == null) return;
        if (loading) { pendingSeekMs = ms; savePlaybackState(); return; }
        try { player.seekTo(ms); } catch (Exception e) {}
        savePlaybackState();
    }

    public Song getCurrentSong() {
        if (currentIndex < 0 || currentIndex >= playlist.size()) return null;
        return playlist.get(currentIndex);
    }

    public int getIndex() {
        return currentIndex;
    }

    public boolean isLoading() {
        return loading;
    }

    /** v265：首播整首缓存期间给 UI 一个真实进度，避免用户以为"点了没反应" */
    public int getBufferPercent() {
        try {
            if (player == null) return -1;
            long d = player.getDownloadedBytes();
            int t = player.getTotalBytes();
            if (t <= 0 || d <= 0) return -1;
            int p = (int) (d * 100L / t);
            return p > 100 ? 100 : p;
        } catch (Throwable t) {
            return -1;
        }
    }

    public int getPosition() {
        if (restoringPlayback && restoreDisplayPos >= 0) return restoreDisplayPos;
        try {
            return player != null ? player.getCurrentPosition() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public int getDuration() {
        try {
            return player != null ? player.getDuration() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** 真实时长：播放器报告值 > 接口元数据 */
    /** v230：播放服务侧快照，配合 Mp3Player.diag() 定位 seek 为何不生效 */
    public String diag() {
        String p;
        try {
            p = player != null ? player.diag() : "player=null";
        } catch (Throwable t) {
            p = "diag 失败 " + t;
        }
        return "loading=" + loading + " pendingSeek=" + pendingSeekMs
                + " pos=" + getPosition() + " realDur=" + getRealDuration()
                + "\n" + p;
    }

    public int getRealDuration() {
        // v229：优先信歌曲元数据时长。解码侧是「文件大小 ÷ 首帧码率」估算，VBR 或还没下完时
        // 能差三成——进度条 max 一旦错，拖到 60% 实际只落到 40%，看着就是"进度条不准"
        Song s = getCurrentSong();
        if (s != null && s.durationMs > 0) return (int) s.durationMs;
        int d = getDuration();
        if (d > 0) return d;
        return 0;
    }

    public boolean isPlaying() {
        try {
            return player != null && player.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    /** 按歌曲时长算"完整文件"最小字节数：160kbps 下限 +100KB 余量。
     *  网易云 30 秒试听（约 461KB）必不达标 → 判定不完整 → 重新取完整链 */
    public static long expectedMinBytes(Song s) {
        long ms = s != null ? s.durationMs : 0;
        if (ms <= 0) return 600000;
        return (ms / 1000) * 20000 + 100000;
    }

    /** 完整文件缓存路径（应用缓存目录，清除缓存时一并清理） */
    private java.io.File cacheFile(Song s) {
        return new java.io.File(getCacheDir(), "yumi_cache/" + s.id + ".mp3");
    }

    /** 下载完成标记 */
    private java.io.File cacheOkFile(Song s) {
        return new java.io.File(getCacheDir(), "yumi_cache/" + s.id + ".mp3.ok");
    }

    /** 边听边存：把当前歌的完整缓存复制到内部音乐库（yumi_save + 索引） */
    private void saveToLocal(final Song s) {
        final java.io.File cf = cacheFile(s);
        if (!cf.exists()) return;
        new Thread(new Runnable() {
            public void run() {
                try {
                    java.io.File dir = new java.io.File(getFilesDir(), "yumi_save");
                    java.io.File f = new java.io.File(dir, s.id + ".mp3");
                    if (f.exists()) return;
                    dir.mkdirs();
                    java.io.FileInputStream in = new java.io.FileInputStream(cf);
                    java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.close();
                    in.close();
                    java.io.File idx = new java.io.File(dir, "index.txt");
                    java.io.FileOutputStream io = new java.io.FileOutputStream(idx, true);
                    io.write((s.id + "|" + s.name + "|" + s.artist + "|"
                            + f.getAbsolutePath() + "\n").getBytes("UTF-8"));
                    io.close();
                } catch (Exception e) {
                }
            }
        }).start();
    }

    /** 预缓存：后台下载下一首完整文件，切歌时秒开 */
    private void precacheNext() {
        new Thread(new Runnable() {
            public void run() {
                try {
                    if (playlist.size() == 0) return;
                    int i = currentIndex + 1;
                    if (i >= playlist.size()) i = 0;
                    final Song ns = playlist.get(i);
                    if (ns.localPath != null && ns.localPath.length() > 0) return;
                    if (urlCacheGet(ns.id) != null) return;
                    String u = Api.getPlayUrl(ns, Api.getQualityPref());
                    if (u == null || u.length() == 0) return;
                    urlCachePut(ns.id, u);
                    final java.io.File cf = cacheFile(ns);
                    final java.io.File ok = cacheOkFile(ns);
                    if (ok.exists() && cf.exists()
                            && cf.length() >= expectedMinBytes(ns)) return;
                    downloadFile(u, cf, ok, expectedMinBytes(ns));
                } catch (Exception e) {
                }
            }
        }).start();
    }

    /** v407：启动/定时清理超过保留时间的音乐完整缓存；0=关闭自动清理；只动 yumi_cache，不碰 yumi_save。 */
    public static void pruneCache(Context c, int keepMin) {
        if (c == null || keepMin <= 0) return;
        final java.io.File dir = new java.io.File(c.getCacheDir(), "yumi_cache");
        final long cutoff = System.currentTimeMillis() - Math.max(1, keepMin) * 60_000L;
        new Thread(new Runnable() {
            public void run() {
                java.io.File[] fs = dir.listFiles();
                if (fs == null) return;
                for (java.io.File f : fs) {
                    if (f != null && f.isFile() && f.lastModified() < cutoff) f.delete();
                }
            }
        }).start();
    }

    /** v406：手动清空音乐完整缓存；保留边听边存的 yumi_save。 */
    public static void clearMusicCache(Context c) {
        if (c == null) return;
        deleteCacheTree(new java.io.File(c.getCacheDir(), "yumi_cache"));
    }

    /** v407：清理全删；完整缓存 + 边听边存本地音乐一起删除。 */
    public static void clearAllCache(Context c) {
        if (c == null) return;
        deleteCacheTree(new java.io.File(c.getCacheDir(), "yumi_cache"));
        deleteCacheTree(new java.io.File(c.getFilesDir(), "yumi_save"));
    }

    private static void deleteCacheTree(java.io.File d) {
        if (d == null || !d.exists()) return;
        if (d.isDirectory()) {
            java.io.File[] fs = d.listFiles();
            if (fs != null) for (java.io.File f : fs) deleteCacheTree(f);
        }
        d.delete();
    }

    /** v403：自动缓存一批。取当前歌单后面的 N 首，逐首检查 .ok 标记后下载完整文件。
     *  只在播放服务存活期间运行；写的是 yumi_cache，和“边听边存”的 yumi_save 分开。 */
    private void autoCacheBatch() {
        final int size = playlist.size();
        if (size == 0) return;
        final int start = currentIndex >= 0 ? currentIndex + 1 : 0;
        final int count = Math.max(1, Math.min(autoCacheCount, size));
        final Song[] targets = new Song[count];
        for (int i = 0; i < count; i++) {
            Song s = playlist.get((start + i) % size);
            targets[i] = s;
        }
        new Thread(new Runnable() {
            public void run() {
                pruneCache(MusicService.this, cacheKeepMin);
                for (Song s : targets) {
                    if (s == null) continue;
                    try {
                        if (s.localPath != null && s.localPath.length() > 0) continue;
                        java.io.File cf = cacheFile(s);
                        java.io.File ok = cacheOkFile(s);
                        if (ok.exists() && cf.exists()
                                && cf.length() >= expectedMinBytes(s)) continue;
                        String u = urlCacheGet(s.id);
                        if (u == null || u.length() == 0) {
                            u = Api.getPlayUrl(s, Api.getQualityPref());
                            if (u == null || u.length() == 0) continue;
                            urlCachePut(s.id, u);
                        }
                        downloadFileSync(u, cf, ok, expectedMinBytes(s));
                    } catch (Throwable t) {
                    }
                }
            }
        }).start();
    }

    /** 下载完整文件到缓存（带 .ok 标记）；expected 为完整文件最小字节数 */
    private void downloadFile(final String url, final java.io.File f,
                              final java.io.File ok, final long expected) {
        new Thread(new Runnable() {
            public void run() {
                downloadFileSync(url, f, ok, expected);
            }
        }).start();
    }

    /** 同步下载；自动缓存按顺序逐首调用，并和预缓存共用一把下载锁。 */
    private void downloadFileSync(String url, java.io.File f,
                                  java.io.File ok, long expected) {
        synchronized (DOWNLOAD_LOCK) {
            if (ok.exists() && f.exists() && f.length() >= expected) return;
            try {
                java.io.File dir = f.getParentFile();
                if (dir != null) dir.mkdirs();
                f.delete();
                ok.delete();
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                        new java.net.URL(url).openConnection();
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(120000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android 4.2; YumiMusic)");
                java.io.InputStream in = conn.getInputStream();
                java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
                if (f.length() >= expected) {
                    java.io.FileOutputStream os = new java.io.FileOutputStream(ok);
                    os.write(1);
                    os.close();
                } else {
                    f.delete();
                }
            } catch (Exception e) {
                f.delete();
            }
        }
    }

    /** 方向盘/媒体键控制开关（设置面板控制） */
    public void setCtrl(boolean on) {
        try {
            if (on) {
                registerMediaButtons();
                if (android.os.Build.VERSION.SDK_INT >= 21) setupMediaSession();
                if (mediaSession != null) {
                    mediaSession.getClass().getMethod("setActive", boolean.class)
                            .invoke(mediaSession, Boolean.valueOf(!appUiVisible));
                }
            } else {
                if (android.os.Build.VERSION.SDK_INT < 21 && audioManager != null) {
                    audioManager.unregisterMediaButtonEventReceiver(
                            new ComponentName(getPackageName(),
                                    MediaButtonReceiver.class.getName()));
                }
                if (mediaSession != null) {
                    mediaSession.getClass().getMethod("setActive", boolean.class)
                            .invoke(mediaSession, Boolean.FALSE);
                }
                if (remoteControl != null && audioManager != null) {
                    try { audioManager.unregisterRemoteControlClient(remoteControl); } catch (Throwable ignored) { }
                    remoteControl = null;
                }
            }
        } catch (Exception e) {
        }
    }

    /** v385：主界面可见时通知条只保留静默前台通知；回到桌面才显示完整媒体条。 */
    public static void setProcessUiVisible(boolean visible) {
        processUiVisible = visible;
    }

    public void setAppUiVisible(boolean visible) {
        processUiVisible = visible;
        if (appUiVisible == visible) return;
        appUiVisible = visible;
        if (mediaSession != null) {
            try {
                boolean on = new yumi.music.store.SkinStore(this).isCtrlOn();
                mediaSession.getClass().getMethod("setActive", boolean.class)
                        .invoke(mediaSession, Boolean.valueOf(on));
            } catch (Throwable ignored) { }
        }
        refreshStatusBar();
    }

    /** v385：方向盘媒体键在后台也能用；每 15 秒重新抢一次媒体键接收权。 */
    private final Runnable mediaRebind = new Runnable() {
        public void run() {
            try {
                if (new yumi.music.store.SkinStore(MusicService.this).isCtrlOn()) {
                    if (audioManager == null) audioManager =
                            (AudioManager) getSystemService(AUDIO_SERVICE);
                    if (android.os.Build.VERSION.SDK_INT < 21 && audioManager != null) {
                        audioManager.registerMediaButtonEventReceiver(new ComponentName(
                                getPackageName(), MediaButtonReceiver.class.getName()));
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 21) setupMediaSession();
                    if (mediaSession != null) {
                        mediaSession.getClass().getMethod("setActive", boolean.class)
                                .invoke(mediaSession, Boolean.TRUE);
                    }
                }
            } catch (Throwable ignored) { }
            mHandler.postDelayed(this, 15000);
        }
    };

    private void startAsForeground() {
        try {
            Notification n = buildStatusNotification();
            startForeground(1, n);
            fgStarted = true;
            lastNotifKey = "";
            mHandler.removeCallbacks(statusTick);
            mHandler.postDelayed(statusTick, 1500);
        } catch (Throwable t) {
            YLog.log("startForeground: " + t);
            try {
                Notification.Builder b = new Notification.Builder(this);
                ensureNotificationChannel(b);
                startForeground(1, b.setSmallIcon(R.drawable.ic_stat_blank)
                        .setContentTitle(" ")
                        .setContentText(" ")
                        .setOngoing(true)
                        .setOnlyAlertOnce(true)
                        .build());
                fgStarted = true;
            } catch (Throwable t2) {
            }
        }
    }

    /** 状态栏插件总开关：关掉后保留最小前台通知，避免服务被系统回收 */
    public void applyStatusBarSetting() {
        lastNotifKey = "";
        notifCoverBitmap = null;
        notifCoverUrl = "";
        updateStatusNotification(true);
    }

    /** 主题色变化时，状态栏通知和迷你悬浮窗都立即重刷 */
    public void refreshStatusBar() {
        lastNotifKey = "";
        notifCoverBitmap = null;
        updateStatusNotification(true);
    }

    private final Runnable statusTick = new Runnable() {
        public void run() {
            try {
                updateStatusNotification(false);
                if (!restoringPlayback
                        && System.currentTimeMillis() - lastPlaybackSaveAt >= 6000L) {
                    savePlaybackState();
                }
            } catch (Throwable t) {
            }
            if (fgStarted) mHandler.postDelayed(this, 2000);
        }
    };

    /** 切换样式后从 Activity 触发一次重建；服务没起来时启动服务即可。 */
    public static void refreshNotification(Context c) {
        try {
            Intent i = new Intent(c, MusicService.class);
            i.setAction(CMD_REFRESH_NOTIF);
            c.startService(i);
        } catch (Throwable ignored) {
        }
    }

    private int notifStyle() {
        try {
            return new yumi.music.store.SkinStore(this).getNotifStyle();
        } catch (Throwable t) {
            return 0;
        }
    }

    private boolean statusBarPluginOn() {
        try {
            return new yumi.music.store.SkinStore(this).isStatusBarPlugin();
        } catch (Throwable t) {
            return true;
        }
    }

    private void ensureNotificationChannel(Notification.Builder b) {
        ensureNotificationChannel(b, "yumi_music", 2);
    }

    private void ensureNotificationChannel(Notification.Builder b, String channelId, int importance) {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        try {
            Class<?> chCls = Class.forName("android.app.NotificationChannel");
            java.lang.reflect.Constructor<?> ctor =
                    chCls.getConstructor(String.class, CharSequence.class, int.class);
            Object ch = ctor.newInstance(channelId, "YUMI MUSIC", Integer.valueOf(importance));
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                java.lang.reflect.Method m = android.app.NotificationManager.class.getMethod(
                        "createNotificationChannel", chCls);
                m.invoke(nm, ch);
            }
            Notification.Builder.class.getMethod("setChannelId", String.class)
                    .invoke(b, channelId);
        } catch (Throwable t) {
        }
    }

    private Notification buildStatusNotification() {
        // 状态栏插件开启且有歌曲时始终显示完整媒体条，前台/后台都能操作；
        // 关掉插件或没有歌曲时只保留一条静默的前台通知。
        int ac = themeAccent();
        Song s = getCurrentSong();
        boolean rich = statusBarPluginOn() && (s != null || isPlaying());
        String title = s == null ? "YUMI MUSIC" : (s.name == null ? "YUMI MUSIC" : s.name);
        String artist = s == null ? "车载音乐运行中"
                : (s.artist == null ? "" : s.artist);
        Notification.Builder b = new Notification.Builder(this);
        if (rich) {
            ensureNotificationChannel(b);
            int coverSize = (int) (192 * getResources().getDisplayMetrics().density);
            String coverUrl = s == null || s.picUrl == null ? "" : s.picUrl;
            // 系统原生媒体条的大图来自 MediaSession artwork，不是 Builder.largeIcon；
            // 每次构建都确保当前封面已载入，通知才不会只剩一个空白音符图标。
            loadNotificationCover(coverUrl, ac, coverSize);
            android.graphics.Bitmap cover = notifCoverBitmap;
            if (cover == null) cover = IconFactory.defaultCover(ac, coverSize);
            String lyric = currentLyricLine();
            Notification.Action prev = mediaAction(IconFactory.PREV, "上一曲", 101, CMD_PREV);
            Notification.Action toggle = mediaAction(
                    isPlaying() ? IconFactory.PAUSE : IconFactory.PLAY,
                    isPlaying() ? "暂停" : "播放", 102, CMD_TOGGLE);
            Notification.Action next = mediaAction(IconFactory.NEXT, "下一曲", 103, CMD_NEXT);
            Notification.Action queue = mediaAction(IconFactory.PLAYLIST, "播放队列", 105, CMD_OPEN_QUEUE);
            Notification.Action fav = mediaAction(IconFactory.HEART_OUTLINE, "收藏", 104, CMD_FAVORITE);
            b.setSmallIcon(R.drawable.ic_stat_music)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setPriority(Notification.PRIORITY_LOW)
                    .setCategory(Notification.CATEGORY_TRANSPORT)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setColor(ac)
                    .setContentIntent(openAppPendingIntent())
                    .setLargeIcon(cover)
                    .setTicker(title + (artist.length() > 0 ? " · " + artist : ""))
                    .setContentTitle(title)
                    .setContentText(artist)
                    .addAction(queue)
                    .addAction(prev)
                    .addAction(toggle)
                    .addAction(next)
                    .addAction(fav);
            if (lyric.length() > 0) b.setSubText(lyric);
            // 收起态只保留中间的播放/暂停，避免三颗按钮挤在左侧显得偏斜；
            // 展开后由系统媒体条显示上一首/播放/下一首，左右对称。
            Notification.MediaStyle style = new Notification.MediaStyle()
                    .setShowActionsInCompactView(2);
            if (mediaSession instanceof MediaSession) {
                try {
                    style.setMediaSession(((MediaSession) mediaSession).getSessionToken());
                } catch (Throwable ignored) { }
            }
            b.setStyle(style);
            // 收起/展开都挂同一张全宽大卡：封面、进度、五键控制，
            // 样式对标系统里的汽水音乐媒体条，不再只显示三颗按钮。
            android.widget.RemoteViews hero =
                    buildStatusRemoteViews(ac, s, title, artist, 3, true);
            b.setCustomContentView(hero);
            b.setCustomBigContentView(hero);
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                try {
                    java.lang.reflect.Method m = Notification.Builder.class
                            .getMethod("setBackgroundBlurRadius", int.class);
                    m.invoke(b, 140);
                } catch (Throwable ignored) { }
            }
        } else {
            // 静默前台通知：透明图标、无文字、无声音，只用于保住 Service 不被系统回收。
            // 与媒体条共用同一通知渠道，避免同一个前台通知 id 切换渠道时旧通知残留。
            ensureNotificationChannel(b);
            b.setSmallIcon(R.drawable.ic_stat_blank)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setPriority(Notification.PRIORITY_MIN)
                    .setContentIntent(openAppPendingIntent())
                    .setContentTitle(" ")
                    .setContentText(" ");
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                try { b.setVisibility(Notification.VISIBILITY_SECRET); } catch (Throwable ignored) { }
            }
            try { b.setSound(null); } catch (Throwable ignored) { }
        }
        return b.build();
    }

    private android.widget.RemoteViews buildStatusRemoteViews(int ac, Song s,
                                                              String title, String artist,
                                                              int style, boolean expanded) {
        int layout = style == 3 ? R.layout.notification_status_hero
                : style == 1 ? R.layout.notification_status_vinyl
                : style == 2 ? R.layout.notification_status_min
                : expanded ? R.layout.notification_status_expanded
                : R.layout.notification_status_bar;
        android.widget.RemoteViews rv = new android.widget.RemoteViews(getPackageName(), layout);
        boolean night = isNightMode();
        boolean lightText = style == 1 || style == 3 || night;
        int titleColor = lightText ? 0xF2FFFFFF : 0xF2111620;
        int artistColor = lightText ? 0xB3FFFFFF : 0x8A111620;
        int iconColor = lightText ? 0xCCFFFFFF : readableOnLight(ac);
        rv.setTextColor(R.id.nsTitle, titleColor);
        rv.setTextColor(R.id.nsArtist, artistColor);
        rv.setTextViewText(R.id.nsTitle, title);
        rv.setTextViewText(R.id.nsArtist, artist);
        String lyric = currentLyricLine();
        if (style != 3) {
            rv.setTextViewText(R.id.nsLyric, lyric);
            rv.setViewVisibility(R.id.nsLyric,
                    (style != 2 && lyric.length() > 0)
                            ? android.view.View.VISIBLE : android.view.View.GONE);
        }
        try {
            rv.setTextColor(R.id.nsLyric, lightText ? 0x99FFFFFF : readableOnLight(ac));
        } catch (Throwable t) {
        }
        int coverDp = style == 3 ? 64 : (style == 1 ? 56 : (expanded ? 64 : 48));
        int coverSize = (int) (coverDp * getResources().getDisplayMetrics().density);
        String url = s == null || s.picUrl == null ? "" : s.picUrl;
        loadNotificationCover(url, ac, coverSize);
        android.graphics.Bitmap cb = notifCoverBitmap;
        if (cb == null) cb = IconFactory.defaultCover(ac, coverSize);
        rv.setImageViewBitmap(R.id.nsCover, cb);
        if (style == 3) {
            rv.setImageViewBitmap(R.id.nsBg, cb);
        }
        int prevDp = style == 3 ? 30 : (style == 1 ? 34 : (expanded ? 36 : 32));
        int playDp = style == 3 ? 40 : (style == 1 ? 40 : (expanded ? 44 : 40));
        int prevSize = (int) (prevDp * getResources().getDisplayMetrics().density);
        int playSize = (int) (playDp * getResources().getDisplayMetrics().density);
        rv.setImageViewBitmap(R.id.nsPrev,
                IconFactory.iconGhost(IconFactory.PREV, iconColor, prevSize));
        rv.setImageViewBitmap(R.id.nsNext,
                IconFactory.iconGhost(IconFactory.NEXT, iconColor, prevSize));
        rv.setImageViewBitmap(R.id.nsPlay,
                IconFactory.iconRound(isPlaying() ? IconFactory.PAUSE : IconFactory.PLAY,
                        ac, playSize));
        rv.setOnClickPendingIntent(R.id.nsPrev, servicePendingIntent(101, CMD_PREV));
        rv.setOnClickPendingIntent(R.id.nsPlay, servicePendingIntent(102, CMD_TOGGLE));
        rv.setOnClickPendingIntent(R.id.nsNext, servicePendingIntent(103, CMD_NEXT));
        rv.setOnClickPendingIntent(R.id.nsRoot, openAppPendingIntent());
        if (style == 3) {
            int qSize = (int) (30 * getResources().getDisplayMetrics().density);
            rv.setImageViewBitmap(R.id.nsQueue,
                    IconFactory.iconGhost(IconFactory.PLAYLIST, 0xCCFFFFFF, qSize));
            boolean fav = s != null && favStore != null && favStore.isFav(s.id);
            rv.setImageViewBitmap(R.id.nsFav,
                    IconFactory.iconGhost(fav ? IconFactory.HEART : IconFactory.HEART_OUTLINE,
                            0xCCFFFFFF, qSize));
            rv.setOnClickPendingIntent(R.id.nsQueue, openAppPendingIntent());
            rv.setOnClickPendingIntent(R.id.nsFav,
                    servicePendingIntent(104, CMD_FAVORITE));
            int duration = getDuration();
            int position = Math.max(0, getPosition());
            rv.setTextViewText(R.id.nsElapsed, formatNotificationTime(position));
            rv.setTextViewText(R.id.nsDuration, formatNotificationTime(duration));
        }
        if (style == 0 || style == 3) {
            int duration = getDuration();
            if (duration > 0) {
                int progress = (int) Math.min(1000L,
                        Math.max(0L, (long) getPosition() * 1000L / duration));
                rv.setViewVisibility(R.id.nsProgress, android.view.View.VISIBLE);
                rv.setProgressBar(R.id.nsProgress, 1000, progress, false);
            } else {
                rv.setViewVisibility(R.id.nsProgress, android.view.View.GONE);
            }
        }
        return rv;
    }

    private String formatNotificationTime(int ms) {
        int total = Math.max(0, ms / 1000);
        return String.format(java.util.Locale.US, "%02d:%02d",
                total / 60, total % 60);
    }

    private boolean isNightMode() {
        try {
            int mode = getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 把强调色压到在浅色玻璃上仍然清晰可读的亮度。 */
    private static int readableOnLight(int color) {
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        double lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
        if (lum <= 0.52) return color;
        double k = 0.52 / lum;
        r = (int) (r * k); g = (int) (g * k); b = (int) (b * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private PendingIntent servicePendingIntent(int request, String action) {
        Intent i = new Intent(this, MusicService.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 31) flags |= PI_IMMUTABLE;
        return PendingIntent.getService(this, request, i, flags);
    }

    /** 通知栏 MediaStyle 的上一曲/播放暂停/下一曲动作。 */
    private Notification.Action mediaAction(int iconType, String title, int request, String action) {
        int size = (int) (24 * getResources().getDisplayMetrics().density);
        Icon icon = Icon.createWithBitmap(IconFactory.icon(iconType, 0xFFFFFFFF, size));
        return new Notification.Action.Builder(icon, title, servicePendingIntent(request, action))
                .build();
    }

    private PendingIntent openAppPendingIntent() {
        Intent i = new Intent(this, yumi.music.app.YumiActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 31) flags |= PI_IMMUTABLE;
        return PendingIntent.getActivity(this, 100, i, flags);
    }

    /** 通知栏封面：缩到通知高度，避免 RemoteViews 传输大图触发 TransactionTooLarge */
    private void loadNotificationCover(final String url, final int ac, final int size) {
        if (url == null || url.length() == 0) {
            notifCoverUrl = "";
            notifCoverBitmap = IconFactory.defaultCover(ac, size);
            return;
        }
        if (url.equals(notifCoverUrl) && notifCoverBitmap != null
                && notifCoverBitmap.getWidth() == size) {
            return;
        }
        notifCoverUrl = url;
        notifCoverBitmap = IconFactory.defaultCover(ac, size);
        CoverCache.load(url, new CoverCache.Callback() {
            public void onResult(android.graphics.Bitmap bmp) {
                if (bmp == null || !url.equals(notifCoverUrl)) return;
                try {
                    notifCoverBitmap = scaleCover(bmp, size);
                    updateMediaSessionPlayback();
                    updateStatusNotification(true);
                } catch (Throwable t) {
                }
            }
        });
    }

    private android.graphics.Bitmap scaleCover(android.graphics.Bitmap src, int size) {
        if (src == null || size <= 0) return null;
        int w = src.getWidth(), h = src.getHeight();
        int side = Math.min(w, h);
        int sx = (w - side) / 2, sy = (h - side) / 2;
        android.graphics.Bitmap crop = android.graphics.Bitmap.createBitmap(
                src, sx, sy, side, side);
        android.graphics.Bitmap out = android.graphics.Bitmap.createScaledBitmap(
                crop, size, size, true);
        if (crop != src) crop.recycle();
        return CoverCache.rounded(out, size * 0.18f);
    }

    private String currentLyricLine() {
        String line = "";
        try {
            java.util.List<Lyric> list = floatLyrics;
            if (list != null && list.size() > 0) {
                long pos = getPosition();
                for (int i = 0; i < list.size(); i++) {
                    Lyric ly = list.get(i);
                    if (ly != null && ly.time <= pos
                            && ly.text != null && ly.text.trim().length() > 0) {
                        line = ly.text.trim();
                    }
                }
            }
        } catch (Throwable t) {
        }
        return line;
    }

    private void updateStatusNotification(boolean force) {
        if (!fgStarted) return;
        try {
            Song s = getCurrentSong();
            int pos = getPosition();
            String key = (s == null ? "-" : String.valueOf(s.id)) + "|"
                    + isPlaying() + "|" + (pos / 2000) + "|" + currentLyricLine()
                    + "|" + statusBarPluginOn() + "|" + notifStyle() + "|" + appUiVisible
                    + "|" + (s != null && favStore != null && favStore.isFav(s.id));
            if (!force && key.equals(lastNotifKey)) return;
            lastNotifKey = key;
            Notification n = buildStatusNotification();
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(1, n);
        } catch (Throwable t) {
        }
    }

    /** 恢复失败时解除“恢复中”，避免进度一直停在旧值、后续也不再落盘。 */
    private void clearRestoreState() {
        restoringPlayback = false;
        restoreDisplayPos = -1;
        currentStartPaused = false;
    }

    /** 把当前歌曲、队列、进度、播放状态写入本地，退出/进程回收后可恢复。 */
    public void savePlaybackState() {
        savePlaybackState(false);
    }

    /** 退出/进程即将回收时同步写盘，避免异步 apply 丢失。 */
    public void savePlaybackStateSync() {
        savePlaybackState(true);
    }

    private void savePlaybackState(boolean sync) {
        if (playbackState == null || playlist.isEmpty() || currentIndex < 0) return;
        if (restoringPlayback) return;
        try {
            int pos = (loading && pendingSeekMs >= 0) ? pendingSeekMs : getPosition();
            playbackState.save(playlist, currentIndex, Math.max(0, pos),
                    isPlaying(), mode, sync);
            lastPlaybackSaveAt = System.currentTimeMillis();
        } catch (Throwable t) {
        }
    }

    /** 本次启动如果服务没有播放队列，就从本地恢复上次歌曲、队列与进度。 */
    public boolean restorePlaybackIfNeeded() {
        if (playbackState == null) return false;
        if (!playlist.isEmpty() && currentIndex >= 0) return false;
        PlaybackStateStore.State st = playbackState.load();
        if (st == null || st.songs.isEmpty() || st.index < 0) return false;
        playlist.clear();
        playlist.addAll(st.songs);
        mode = st.mode;
        restoringPlayback = true;
        restoreSeekMs = Math.max(0, st.position);
        restorePaused = !st.playing;
        restoreDisplayPos = Math.max(0, st.position);
        currentStartPaused = restorePaused;
        YLog.log("恢复上次播放: index=" + st.index + " pos=" + st.position
                + " playing=" + st.playing + " queue=" + st.songs.size());
        playIndex(st.index, false);
        return true;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        savePlaybackStateSync();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        savePlaybackStateSync();
        try {
            if (audioManager != null) {
                ComponentName cn = new ComponentName(getPackageName(),
                        MediaButtonReceiver.class.getName());
                if (android.os.Build.VERSION.SDK_INT < 21) {
                    audioManager.unregisterMediaButtonEventReceiver(cn);
                }
                try {
                    if (remoteControl != null) {
                        audioManager.unregisterRemoteControlClient(remoteControl);
                        remoteControl = null;
                    }
                } catch (Throwable t) {
                }
                try {
                    if (focusListener != null) {
                        audioManager.abandonAudioFocus(focusListener);
                        focusListener = null;
                    }
                } catch (Throwable t) {
                }
            }
        } catch (Exception e) {}
        fgStarted = false;
        try { mHandler.removeCallbacks(statusTick); } catch (Throwable t) {}
        try { mHandler.removeCallbacks(mediaRebind); } catch (Throwable t) {}
        try { mHandler.removeCallbacks(autoCacheTick); } catch (Throwable t) {}
        try { mHandler.removeCallbacks(cachePruneTick); } catch (Throwable t) {}
        try {
            if (mediaSession != null) {
                mediaSession.getClass().getMethod("setActive", boolean.class)
                        .invoke(mediaSession, Boolean.FALSE);
                mediaSession.getClass().getMethod("release").invoke(mediaSession);
                mediaSession = null;
            }
        } catch (Throwable t) {}
        try { stopForeground(true); } catch (Throwable t) {}
        try {
            hideFloatWindow();
        } catch (Exception e) {}
        try {
            if (player != null) player.release();
        } catch (Exception e) {}
        super.onDestroy();
    }

    // ================= 桌面悬浮窗 =================

    /** 收藏数据桥（MainActivity onCreate 注入） */
    public static FavoritesStore favStore = null;

    /** 歌词桥（MainActivity 歌词加载成功后注入） */
    public static java.util.List<Lyric> floatLyrics = null;

    /** 悬浮窗歌词/播放状态定时刷新 */
    private final Runnable floatTick = new Runnable() {
        public void run() {
            if (!floatShown || floatView == null) return;
            if (floatRich) {
                try {
                    if (floatingPanel != null) floatingPanel.tick();
                } catch (Throwable t) {
                }
                mHandler.postDelayed(this, 600);
                return;
            }
            try {
                android.widget.ImageView play =
                        (android.widget.ImageView) floatView.findViewById(R.id.floatPlay);
                if (play != null) {
                    play.setImageBitmap(IconFactory.icon(
                            isPlaying() ? IconFactory.PAUSE : IconFactory.PLAY,
                            0xFFFFFFFF, fh(play)));
                }
                // v134 顶部细进度条：按播放进度更新宽度
                android.view.View prog = floatView.findViewById(R.id.floatProg);
                if (prog != null) {
                    Song cs = getCurrentSong();
                    if (cs != null && cs.durationMs > 0) {
                        android.view.View track = floatView.findViewById(R.id.floatProgTrack);
                        int baseW = track != null && track.getWidth() > 0
                                ? track.getWidth()
                                : (floatCard != null && floatCard.getWidth() > 0
                                        ? floatCard.getWidth() - (int) fdp(24) : (int) fdp(276));
                        int maxW = Math.max(60, baseW);
                        int w = (int) (maxW * ((float) getPosition() / cs.durationMs));
                        android.view.ViewGroup.LayoutParams plp = prog.getLayoutParams();
                        if (plp != null && plp.width != w) {
                            plp.width = w;
                            prog.setLayoutParams(plp);
                        }
                    }
                }
                updateFloatLyric();
            } catch (Exception e) {
            }
            mHandler.postDelayed(this, 600);
        }
    };

    /** 浮动窗口专用：取当前播放时间对应的歌词行 */
    private void updateFloatLyric() {
        if (!floatRich || floatView == null) return;
        android.widget.TextView lyric =
                (android.widget.TextView) floatView.findViewById(R.id.floatLyric);
        if (lyric == null) return;
        String line = "";
        try {
            java.util.List<Lyric> list = floatLyrics;
            if (list != null && list.size() > 0) {
                long pos = getPosition();
                for (int i = 0; i < list.size(); i++) {
                    Lyric ly = list.get(i);
                    if (ly == null) continue;
                    if (ly.time <= pos && ly.text != null && ly.text.trim().length() > 0) {
                        line = ly.text.trim();
                    }
                }
            }
        } catch (Throwable t) {
        }
        lyric.setText(line);
    }

    private android.view.WindowManager fwm;
    private android.view.View floatView;
    private android.view.View floatCard;
    private android.view.WindowManager.LayoutParams floatLp;
    private boolean floatShown = false;
    private float downX, downY;
    private int downLpX, downLpY;
    private long lastTapTime = 0;
    private boolean floatMini = false;
    // v277：悬浮窗整体缩放 50%–100%，双指也能捏合；透明度 10%–100%
    private boolean floatResizing = false;
    private boolean floatSuppressDrag = false;
    private int floatDownSpan = 1;
    private float floatStartScale = 1f;
    private float floatScale = 1f;
    private float floatAlpha = 1f;
    private boolean floatRich = false;
    /** v280：浮动窗口是完整主界面，不是 300dp 小卡 */
    private FloatingMainPanel floatingPanel;
    private int floatDesignW;
    private int floatDesignH;
    // v282：最大化/还原状态
    private boolean floatMaximized = false;
    private float floatRestoreScale = 1f;
    private int floatRestoreX, floatRestoreY;

    /** 桌面悬浮窗（迷你播放条） */
    public void showFloatWindow() {
        showOverlay(false);
    }

    /** 浮动窗口（完整主界面，独立于桌面迷你悬浮窗） */
    public void showFloatingWindow() {
        showOverlay(true);
    }

    private void showOverlay(boolean rich) {
        if (rich) {
            if (floatShown && floatRich && floatView != null) {
                updateFloatUI();
                return;
            }
            showFullMainWindow();
            return;
        }
        // 已经在显示同一类窗口时不再 remove/add：部分车机会因此整窗闪一下（看起来像亮度跳变）。
        if (floatShown && !floatRich && floatView != null) {
            updateFloatUI();
            return;
        }
        if (floatShown) hideFloatWindow();
        floatRich = false;
        // 安卓 6.0+ 悬浮窗是特殊权限，未授权直接不显示（避免崩溃）
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            try {
                // compileSdk 17 无此 API，反射调用（避免编译失败且运行时兼容新系统）
                java.lang.reflect.Method m = android.provider.Settings.class.getMethod(
                        "canDrawOverlays", android.content.Context.class);
                Object ok = m.invoke(null, this);
                if (ok == null || !((Boolean) ok).booleanValue()) return;
            } catch (Throwable t) {
            }
        }
        try {
            fwm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            android.view.LayoutInflater li =
                    (android.view.LayoutInflater) getSystemService(LAYOUT_INFLATER_SERVICE);
            floatView = li.inflate(rich ? R.layout.floating_window : R.layout.float_window, null);
            floatCard = floatView.findViewById(R.id.floatCard);
            int ac = themeAccent();
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{0xFF1B232E, 0xFF151C25});
            bg.setCornerRadius(20 * getResources().getDisplayMetrics().density);
            // v229：描边原来写死 #2FC6C6，换主题后悬浮窗仍是青绿
            bg.setStroke((int) fdp(1), 0x26FFFFFF);
            if (floatCard != null) floatCard.setBackgroundDrawable(bg);
            android.view.View ring = floatView.findViewById(R.id.floatCoverRing);
            if (ring != null) ring.setBackgroundColor(0x00000000);
            // v229：播放键底 bg_play_btn 是写死的青色渐变，按当前主题色重建
            android.view.View fp = floatView.findViewById(R.id.floatPlay);
            if (fp != null) {
                android.graphics.drawable.GradientDrawable pg =
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                                new int[]{IconFactory.brighten(ac, 0.72f), ac});
                pg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                fp.setBackgroundDrawable(pg);
            }
            // 安卓 8.0+ 悬浮窗必须用 TYPE_APPLICATION_OVERLAY（常量 API26，编译目标17 用反射读）
            int wmType = android.view.WindowManager.LayoutParams.TYPE_PHONE;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                try {
                    java.lang.reflect.Field f =
                            android.view.WindowManager.LayoutParams.class.getField(
                                    "TYPE_APPLICATION_OVERLAY");
                    wmType = f.getInt(null);
                } catch (Throwable t) {
                }
            }
            yumi.music.store.SkinStore st = new yumi.music.store.SkinStore(this);
            // 桌面悬浮窗沿用 v276 的宽度记忆（220–420dp），不跟随浮动窗口的尺寸滑块
            floatScale = st.getFloatWidth() / 300f;
            floatAlpha = 1f;
            int baseW = (int) fdp(300);
            int baseH = measureFloatBaseHeight(baseW);
            floatLp = new android.view.WindowManager.LayoutParams(
                    Math.max(1, (int) (baseW * floatScale)),
                    Math.max(1, (int) (baseH * floatScale)),
                    wmType,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    android.graphics.PixelFormat.TRANSLUCENT);
            floatLp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
            floatLp.windowAnimations = 0;
            // v277：初始位置贴右上，尺寸按设置页的 50%–100% 缩放
            int sw = getResources().getDisplayMetrics().widthPixels;
            floatLp.x = Math.max((int) fdp(8), sw - floatLp.width - (int) fdp(12));
            floatLp.y = (int) fdp(80);
            if (floatCard != null) {
                floatCard.setPivotX(0);
                floatCard.setPivotY(0);
                floatCard.setScaleX(floatScale);
                floatCard.setScaleY(floatScale);
            }
            floatView.setAlpha(floatAlpha);
            setFloatCompact(false);
            bindFloatControls();
            // 拖动（限制在屏幕内，避免拖出边界后找不回来）
            floatView.setOnTouchListener(new android.view.View.OnTouchListener() {
                public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                    int action = e.getActionMasked();
                    if (action == android.view.MotionEvent.ACTION_DOWN) {
                        downX = e.getRawX();
                        downY = e.getRawY();
                        downLpX = floatLp.x;
                        downLpY = floatLp.y;
                        floatResizing = false;
                        floatSuppressDrag = false;
                        return true;
                    }
                    if (action == android.view.MotionEvent.ACTION_POINTER_DOWN
                            && e.getPointerCount() >= 2) {
                        floatDownSpan = Math.max(1, floatSpan(e));
                        floatStartScale = floatScale;
                        floatResizing = true;
                        return true;
                    }
                    if (action == android.view.MotionEvent.ACTION_MOVE) {
                        if (floatResizing && e.getPointerCount() >= 2) {
                            int span = Math.max(1, floatSpan(e));
                            float want = floatStartScale * ((float) span / floatDownSpan);
                            if (want < 220f / 300f) want = 220f / 300f;
                            if (want > 420f / 300f) want = 420f / 300f;
                            if (Math.abs(want - floatScale) >= 0.01f) {
                                applyFloatScale(want);
                            }
                            return true;
                        }
                        if (floatSuppressDrag) return true;
                        int sw = getResources().getDisplayMetrics().widthPixels;
                        int sh = getResources().getDisplayMetrics().heightPixels;
                        int vw = floatView.getWidth() > 0 ? floatView.getWidth() : floatLp.width;
                        int vh = floatView.getHeight() > 0 ? floatView.getHeight() : (int) fdp(120);
                        int nx = downLpX + (int) (e.getRawX() - downX);
                        int ny = downLpY + (int) (e.getRawY() - downY);
                        floatLp.x = Math.max(0, Math.min(nx, sw - vw));
                        floatLp.y = Math.max(0, Math.min(ny, sh - vh));
                        try {
                            fwm.updateViewLayout(floatView, floatLp);
                        } catch (Exception ex) {
                        }
                        return true;
                    }
                    if (action == android.view.MotionEvent.ACTION_POINTER_UP) {
                        if (floatResizing) {
                            floatResizing = false;
                            floatSuppressDrag = true;
                            saveFloatScale();
                        }
                        return true;
                    }
                    if (action == android.view.MotionEvent.ACTION_UP
                            || action == android.view.MotionEvent.ACTION_CANCEL) {
                        floatResizing = false;
                        floatSuppressDrag = false;
                        saveFloatScale();
                        return true;
                    }
                    return false;
                }
            });
            fwm.addView(floatView, floatLp);
            floatShown = true;
            showResizeHint("双指捏合可调整悬浮窗大小");
            updateFloatUI();
            mHandler.removeCallbacks(floatTick);
            mHandler.postDelayed(floatTick, 600);
        } catch (Exception e) {
        }
    }

    /** v280：浮动窗口 = 完整主界面 */
    private void showFullMainWindow() {
        if (floatShown && floatRich && floatView != null) {
            updateFloatUI();
            return;
        }
        if (floatShown) hideFloatWindow();
        floatRich = true;
        floatMaximized = false;
        if (!canDrawOverlay()) {
            floatRich = false;
            return;
        }
        try {
            fwm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            floatingPanel = new FloatingMainPanel(this, this, new FloatingMainPanel.Callback() {
                public void onClose() {
                    hideFloatWindow();
                }

                public void onMaximize() {
                    toggleFloatingMaximize();
                }

                public void onOpenApp(String page) {
                    hideFloatWindow();
                    try {
                        Intent i = new Intent(MusicService.this, yumi.music.app.YumiActivity.class);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        if (page != null) i.putExtra("yumi_page", page);
                        startActivity(i);
                    } catch (Exception e) {
                    }
                }
            });
            floatView = floatingPanel.getRoot();
            floatCard = floatingPanel.getCard();

            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            if (floatingPanel.isPhoneMode()) {
                floatDesignW = dm.widthPixels;
                floatDesignH = dm.heightPixels - statusBarHeight() - navBarHeight();
                if (floatDesignH < (int) fdp(480)) floatDesignH = dm.heightPixels;
            } else {
                // 车机界面默认 16:9；横屏直接用屏幕尺寸，竖屏时也给出完整的横向主界面
                floatDesignW = dm.widthPixels;
                if (dm.widthPixels >= dm.heightPixels) {
                    floatDesignH = dm.heightPixels;
                } else {
                    floatDesignH = (int) (floatDesignW * 9f / 16f);
                    int minH = (int) fdp(420);
                    if (floatDesignH < minH) floatDesignH = minH;
                }
            }
            yumi.music.store.SkinStore st = new yumi.music.store.SkinStore(this);
            floatScale = st.getFloatScale() / 100f;
            floatAlpha = st.getFloatAlpha() / 100f;
            if (floatScale < 0.5f) floatScale = 0.5f;
            if (floatScale > 1f) floatScale = 1f;
            if (floatAlpha < 0.1f) floatAlpha = 0.1f;
            if (floatAlpha > 1f) floatAlpha = 1f;

            // v285：floatDesignH 现在包含顶部独立工具栏；主内容由 FloatingMainPanel 自己让出 48dp
            int toolbarPx = (int) fdp(FloatingMainPanel.TOOLBAR_TOTAL_DP);
            if (floatDesignH < toolbarPx + (int) fdp(240)) {
                floatDesignH = toolbarPx + (int) fdp(240);
            }
            floatingPanel.setPanelSize(floatDesignW, floatDesignH);
            floatCard = floatingPanel.getCard();

            int wmType = android.view.WindowManager.LayoutParams.TYPE_PHONE;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                try {
                    java.lang.reflect.Field f =
                            android.view.WindowManager.LayoutParams.class.getField(
                                    "TYPE_APPLICATION_OVERLAY");
                    wmType = f.getInt(null);
                } catch (Throwable t) {
                }
            }
            int winW = Math.max(1, (int) (floatDesignW * floatScale));
            int winH = Math.max(1, (int) (floatDesignH * floatScale));
            floatLp = new android.view.WindowManager.LayoutParams(
                    winW, winH, wmType,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    android.graphics.PixelFormat.TRANSLUCENT);
            floatLp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
            floatLp.windowAnimations = 0;
            // 完整主界面里有搜索框：窗口必须可获焦，否则输入法弹不出来
            floatLp.softInputMode = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
            int sw = dm.widthPixels;
            int sh = dm.heightPixels;
            floatLp.x = Math.max(0, (sw - winW) / 2);
            floatLp.y = Math.max(0, (sh - winH) / 2);
            if (floatingPanel.isPhoneMode() && floatScale >= 0.999f) {
                // 100% 时铺满状态栏与系统导航栏之间，避免上下留黑边
                floatLp.x = 0;
                floatLp.y = statusBarHeight();
            }
            floatingPanel.setScale(floatScale);
            floatingPanel.setAlpha(floatAlpha);
            floatView.setAlpha(floatAlpha);
            installFullDrag(floatingPanel.getDragHandle());
            installBorderHandles();
            fwm.addView(floatView, floatLp);
            floatShown = true;
            showResizeHint("浮动窗口已显示：拖顶部独立工具栏移动，拖四边/四角缩放");
            floatingPanel.tick();
            mHandler.removeCallbacks(floatTick);
            mHandler.postDelayed(floatTick, 600);
        } catch (Throwable e) {
            YLog.log("showFullMainWindow: " + e);
            try {
                if (floatingPanel != null) floatingPanel.release();
            } catch (Throwable t) {
            }
            floatingPanel = null;
            floatView = null;
            floatCard = null;
            floatRich = false;
        }
    }

    private boolean canDrawOverlay() {
        if (android.os.Build.VERSION.SDK_INT < 23) return true;
        try {
            java.lang.reflect.Method m = android.provider.Settings.class.getMethod(
                    "canDrawOverlays", android.content.Context.class);
            Object ok = m.invoke(null, this);
            return ok != null && ((Boolean) ok).booleanValue();
        } catch (Throwable t) {
            return true;
        }
    }

    private int statusBarHeight() {
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            return id > 0 ? getResources().getDimensionPixelSize(id) : (int) fdp(24);
        } catch (Throwable t) {
            return (int) fdp(24);
        }
    }

    private int navBarHeight() {
        try {
            int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void showResizeHint(String text) {
        try {
            android.content.SharedPreferences hint =
                    getSharedPreferences("yumi_skin", MODE_PRIVATE);
            if (!hint.getBoolean("float_full_hint", false)) {
                android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show();
                hint.edit().putBoolean("float_full_hint", true).apply();
            }
        } catch (Throwable t) {
        }
    }

    /** 完整主界面只允许从顶部品牌处拖动，避免抢走列表滚动 / 按钮点击 */
    private void installFullDrag(android.view.View handle) {
        if (handle == null) return;
        handle.setOnTouchListener(new android.view.View.OnTouchListener() {
            public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                if (floatLp == null) return false;
                int action = e.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    downX = e.getRawX();
                    downY = e.getRawY();
                    downLpX = floatLp.x;
                    downLpY = floatLp.y;
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    int sw = getResources().getDisplayMetrics().widthPixels;
                    int sh = getResources().getDisplayMetrics().heightPixels;
                    int vw = floatLp.width;
                    int vh = floatLp.height;
                    int nx = downLpX + (int) (e.getRawX() - downX);
                    int ny = downLpY + (int) (e.getRawY() - downY);
                    floatLp.x = Math.max(0, Math.min(nx, Math.max(0, sw - vw)));
                    floatLp.y = Math.max(0, Math.min(ny, Math.max(0, sh - vh)));
                    try {
                        fwm.updateViewLayout(floatView, floatLp);
                    } catch (Throwable t) {
                    }
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_UP
                        || action == android.view.MotionEvent.ACTION_CANCEL) {
                    return true;
                }
                return false;
            }
        });
    }

    /** v282：四边 + 四角缩放把手；v285 顶部工具栏独立后补齐四个角 */
    private void installBorderHandles() {
        if (!(floatView instanceof android.widget.FrameLayout)) return;
        android.widget.FrameLayout root = (android.widget.FrameLayout) floatView;
        if (root.findViewWithTag("yumi_resize_handle") != null) return;
        int edge = (int) fdp(10);
        int len = (int) fdp(46);
        int corner = (int) fdp(22);
        int toolbar = (int) (fdp(FloatingMainPanel.TOOLBAR_TOTAL_DP) * floatScale);
        // 四边
        addResizeHandle(root, android.view.Gravity.LEFT | android.view.Gravity.CENTER_VERTICAL,
                edge, len, -1, 0, edge, 0);
        addResizeHandle(root, android.view.Gravity.RIGHT | android.view.Gravity.CENTER_VERTICAL,
                edge, len, 1, 0, edge, 0);
        addResizeHandle(root, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL,
                len, edge, 0, -1, edge, toolbar);
        addResizeHandle(root, android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL,
                len, edge, 0, 1, edge, 0);
        // 四个角：顶角不再让位给最大化/关闭，工具栏独立后可直接抓
        addResizeHandle(root, android.view.Gravity.LEFT | android.view.Gravity.TOP,
                corner, corner, -1, -1, corner, toolbar);
        addResizeHandle(root, android.view.Gravity.RIGHT | android.view.Gravity.TOP,
                corner, corner, 1, -1, corner, toolbar);
        addResizeHandle(root, android.view.Gravity.LEFT | android.view.Gravity.BOTTOM,
                corner, corner, -1, 1, corner, 0);
        addResizeHandle(root, android.view.Gravity.RIGHT | android.view.Gravity.BOTTOM,
                corner, corner, 1, 1, corner, 0);
    }

    private void addResizeHandle(android.widget.FrameLayout root, int gravity,
                                 int w, int h, final int dirX, final int dirY,
                                 int margin, int extraTop) {
        android.view.View handle = new android.view.View(this);
        handle.setTag("yumi_resize_handle");
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor((themeAccent() & 0xFFFFFF) | 0x55000000);
        bg.setCornerRadius(fdp(4));
        handle.setBackgroundDrawable(bg);
        handle.setAlpha(0.72f);
        android.widget.FrameLayout.LayoutParams lp =
                new android.widget.FrameLayout.LayoutParams(w, h);
        lp.gravity = gravity;
        int left = 0, top = 0, right = 0, bottom = 0;
        if ((gravity & android.view.Gravity.LEFT) != 0) left = margin;
        if ((gravity & android.view.Gravity.RIGHT) != 0) right = margin;
        if ((gravity & android.view.Gravity.TOP) != 0) top = margin + extraTop;
        if ((gravity & android.view.Gravity.BOTTOM) != 0) bottom = margin;
        lp.setMargins(left, top, right, bottom);
        root.addView(handle, lp);
        installEdgeResize(handle, dirX, dirY);
    }

    private void installEdgeResize(android.view.View handle,
                                   final int dirX, final int dirY) {
        handle.setOnTouchListener(new android.view.View.OnTouchListener() {
            private float startScale;
            private int startX, startY, startW, startH;
            private float downRawX, downRawY;

            public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                if (floatLp == null) return false;
                int action = e.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    startScale = floatScale;
                    startX = floatLp.x;
                    startY = floatLp.y;
                    startW = floatLp.width;
                    startH = floatLp.height;
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    floatResizing = true;
                    if (floatMaximized) {
                        floatMaximized = false;
                        if (floatingPanel != null) floatingPanel.setMaximized(false);
                    }
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    if (!floatResizing) return true;
                    float dw = floatDesignW > 0 ? floatDesignW
                            : getResources().getDisplayMetrics().widthPixels;
                    float dh = floatDesignH > 0 ? floatDesignH
                            : getResources().getDisplayMetrics().heightPixels;
                    float delta = 0f;
                    int axes = 0;
                    if (dirX != 0) {
                        delta += (e.getRawX() - downRawX) * dirX / Math.max(1f, dw);
                        axes++;
                    }
                    if (dirY != 0) {
                        delta += (e.getRawY() - downRawY) * dirY / Math.max(1f, dh);
                        axes++;
                    }
                    if (axes > 1) delta /= axes;
                    float ns = startScale + delta;
                    if (ns < 0.5f) ns = 0.5f;
                    if (ns > 1f) ns = 1f;
                    int nw = Math.max(1, (int) (floatDesignW * ns));
                    int nh = Math.max(1, (int) (floatDesignH * ns));
                    int nx = startX;
                    int ny = startY;
                    if (dirX < 0) nx = startX + startW - nw;
                    else if (dirX == 0) nx = startX + (startW - nw) / 2;
                    if (dirY < 0) ny = startY + startH - nh;
                    else if (dirY == 0) ny = startY + (startH - nh) / 2;
                    applyWindowFrame(ns, nx, ny);
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_UP
                        || action == android.view.MotionEvent.ACTION_CANCEL) {
                    if (floatResizing) {
                        floatResizing = false;
                        saveFloatScale();
                    }
                    return true;
                }
                return false;
            }
        });
    }

    /** v281：完整主界面右侧缩放把手；横向拖动 0.5–1.0 连续改变窗口尺寸 */
    private void installFullResize(android.view.View grip) {
        if (grip == null) return;
        try {
            if (grip instanceof android.widget.TextView) {
                android.widget.TextView tv = (android.widget.TextView) grip;
                tv.setTextColor((themeAccent() & 0xFFFFFF) | 0xCC000000);
                tv.setTextSize(16);
                tv.setGravity(android.view.Gravity.CENTER);
            }
            grip.setBackgroundDrawable(floatPillBg(themeAccent()));
            grip.setAlpha(0.9f);
        } catch (Throwable t) {
        }
        grip.setOnTouchListener(new android.view.View.OnTouchListener() {
            private float startScale;
            private float downRawX;
            private float downRawY;

            public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                if (floatLp == null) return false;
                int action = e.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    startScale = floatScale;
                    floatResizing = true;
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    if (!floatResizing) return true;
                    float dw = floatDesignW > 0 ? floatDesignW
                            : getResources().getDisplayMetrics().widthPixels;
                    float dh = floatDesignH > 0 ? floatDesignH
                            : getResources().getDisplayMetrics().heightPixels;
                    float dx = e.getRawX() - downRawX;
                    float dy = e.getRawY() - downRawY;
                    float delta = dx / Math.max(1f, dw) * 0.92f
                            + dy / Math.max(1f, dh) * 0.55f;
                    applyFloatScale(startScale + delta);
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_UP
                        || action == android.view.MotionEvent.ACTION_CANCEL) {
                    if (floatResizing) {
                        floatResizing = false;
                        saveFloatScale();
                    }
                    return true;
                }
                return false;
            }
        });
    }

    /** 隐藏悬浮窗（回到 App 自动调用） */
    public void hideFloatWindow() {
        mHandler.removeCallbacks(floatTick);
        if (floatingPanel != null) {
            try {
                floatingPanel.release();
            } catch (Throwable t) {
            }
            floatingPanel = null;
        }
        if (!floatShown) {
            floatView = null;
            floatCard = null;
            floatRich = false;
            floatDesignW = 0;
            floatDesignH = 0;
            return;
        }
        try {
            if (fwm != null && floatView != null) fwm.removeView(floatView);
        } catch (Exception e) {
        }
        floatView = null;
        floatCard = null;
        floatRich = false;
        floatDesignW = 0;
        floatDesignH = 0;
        floatShown = false;
    }

    /** 浮动窗口与桌面悬浮窗共用一层 overlay，这里提供语义化别名 */
    public void hideFloatingWindow() {
        hideFloatWindow();
    }

    public boolean isFloatShown() {
        return floatShown;
    }

    /**
     * v298：一键全检的系统悬浮窗检查。悬浮窗是 WindowManager 独立窗口，
     * Activity 的 decorView 扫不到，这里直接扫 floatView，检查尺寸/透明度/文字透明/旧主题色。
     * 未授权或未显示时返回提醒，不硬判异常。
     */
    public UiDisplayAudit.Result auditFloatingWindow() {
        UiDisplayAudit.Result r = new UiDisplayAudit.Result();
        android.view.View root = floatView;
        if (root == null) {
            r.warnings++;
            r.issues.add("[提醒] 悬浮窗未显示（可能未授权悬浮窗权限或未开启）");
            r.summary = "悬浮窗：未显示 / 1 项提醒";
            return r;
        }
        int[] count = new int[]{0};
        scanFloatView(root, count, r, themeAccent());
        if (r.issues.size() > 24) {
            while (r.issues.size() > 24) r.issues.remove(r.issues.size() - 1);
            r.issues.add("……（悬浮窗问题过多，只显示前 24 条）");
        }
        r.summary = "悬浮窗：控件 " + count[0] + " 个，" + r.errors
                + " 项异常 / " + r.warnings + " 项提醒";
        return r;
    }

    private void scanFloatView(android.view.View v, int[] count,
                               UiDisplayAudit.Result r, int accent) {
        if (v == null || v.getVisibility() != android.view.View.VISIBLE) return;
        if (count[0] >= 300) return;
        count[0]++;
        if (v.getAlpha() < 0.05f) {
            r.errors++;
            r.issues.add("[异常] 悬浮窗控件完全透明：" + floatId(v));
            return;
        }
        int w = v.getWidth(), h = v.getHeight();
        if ((w <= 0 || h <= 0) && (v.isClickable()
                || v instanceof android.widget.TextView)) {
            r.errors++;
            r.issues.add("[异常] 悬浮窗控件尺寸为 0：" + floatId(v));
        }
        if (v instanceof android.widget.TextView) {
            android.widget.TextView t = (android.widget.TextView) v;
            CharSequence text = t.getText();
            if (text != null && text.toString().trim().length() > 0) {
                int color = t.getCurrentTextColor();
                if (android.graphics.Color.alpha(color) == 0) {
                    r.errors++;
                    r.issues.add("[异常] 悬浮窗文字完全透明：" + floatId(v));
                } else if (color == 0xFF2EC6C6 || color == 0xFF2FC6C6
                        || color == 0xFF22C6C6) {
                    r.errors++;
                    r.issues.add("[异常] 悬浮窗文字仍是旧主题色："
                            + floatId(v) + "（当前 " + String.format("#%06X", accent & 0xFFFFFF) + "）");
                }
            }
        }
        if (v instanceof android.widget.ImageView) {
            android.widget.ImageView iv = (android.widget.ImageView) v;
            if (iv.isClickable() && iv.getDrawable() == null && w > 0 && h > 0) {
                r.warnings++;
                r.issues.add("[提醒] 悬浮窗图片按钮没有图：" + floatId(v));
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                scanFloatView(g.getChildAt(i), count, r, accent);
            }
        }
    }

    private String floatId(android.view.View v) {
        try {
            int id = v.getId();
            if (id != 0) return getResources().getResourceEntryName(id);
        } catch (Throwable ignored) { }
        return v.getClass().getSimpleName();
    }

    /** 双击切换：完整条 ↔ 迷你条 */
    private void toggleFloatSize() {
        if (floatView == null || floatRich) return;
        floatMini = !floatMini;
        android.view.View info = floatView.findViewById(R.id.floatInfo);
        android.view.View fav = floatView.findViewById(R.id.floatFav);
        android.view.View prev = floatView.findViewById(R.id.floatPrev);
        android.view.View next = floatView.findViewById(R.id.floatNext);
        android.view.View mode = floatView.findViewById(R.id.floatMode);
        int v = floatMini ? android.view.View.GONE : android.view.View.VISIBLE;
        if (info != null) info.setVisibility(v);
        if (fav != null) fav.setVisibility(v);
        if (prev != null) prev.setVisibility(v);
        if (next != null) next.setVisibility(v);
        if (mode != null) mode.setVisibility(v);
    }

    /** 两指间距（px），用于捏合缩放悬浮窗 */
    private int floatSpan(android.view.MotionEvent e) {
        if (e.getPointerCount() < 2) return 1;
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (int) Math.sqrt(dx * dx + dy * dy);
    }

    /** 按未缩放设计稿测量内容高度，并把子布局固定成这个高度，避免父窗口缩小后把内容再压扁 */
    private int measureFloatBaseHeight(int baseW) {
        if (floatRich && floatDesignH > 0) return floatDesignH;
        if (floatCard == null) return (int) fdp(124);
        int h = (int) fdp(124);
        try {
            floatCard.measure(android.view.View.MeasureSpec.makeMeasureSpec(
                            baseW, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(
                            0, android.view.View.MeasureSpec.UNSPECIFIED));
            if (floatCard.getMeasuredHeight() > 0) h = floatCard.getMeasuredHeight();
            android.view.ViewGroup.LayoutParams lp = floatCard.getLayoutParams();
            if (lp != null) {
                lp.width = baseW;
                lp.height = h;
                floatCard.setLayoutParams(lp);
            }
        } catch (Throwable t) {
        }
        return h;
    }

    /** v282：把完整浮动窗口设成指定尺寸并定位（不写偏好，供拖动/最大化共用） */
    private void applyWindowFrame(float scale, int x, int y) {
        if (floatView == null || floatCard == null || floatLp == null) return;
        if (scale < 0.5f) scale = 0.5f;
        if (scale > 1f) scale = 1f;
        floatScale = scale;
        if (floatDesignW <= 0) floatDesignW = getResources().getDisplayMetrics().widthPixels;
        if (floatDesignH <= 0) floatDesignH = getResources().getDisplayMetrics().heightPixels;
        if (floatingPanel != null) floatingPanel.setScale(scale);
        else {
            floatCard.setPivotX(0);
            floatCard.setPivotY(0);
            floatCard.setScaleX(scale);
            floatCard.setScaleY(scale);
        }
        floatLp.width = Math.max(1, (int) (floatDesignW * scale));
        floatLp.height = Math.max(1, (int) (floatDesignH * scale));
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        floatLp.x = Math.max(0, Math.min(x, Math.max(0, sw - floatLp.width)));
        floatLp.y = Math.max(0, Math.min(y, Math.max(0, sh - floatLp.height)));
        try {
            fwm.updateViewLayout(floatView, floatLp);
        } catch (Throwable t) {
        }
    }

    /** v282：最大化 / 还原完整浮动窗口 */
    private void toggleFloatingMaximize() {
        if (floatLp == null || !floatRich) return;
        if (!floatMaximized) {
            floatRestoreScale = floatScale;
            floatRestoreX = floatLp.x;
            floatRestoreY = floatLp.y;
            floatMaximized = true;
            int x = floatingPanel != null && floatingPanel.isPhoneMode() ? 0 : 0;
            int y = floatingPanel != null && floatingPanel.isPhoneMode() ? statusBarHeight() : 0;
            applyWindowFrame(1f, x, y);
            if (floatingPanel != null) floatingPanel.setMaximized(true);
        } else {
            floatMaximized = false;
            applyWindowFrame(floatRestoreScale, floatRestoreX, floatRestoreY);
            if (floatingPanel != null) floatingPanel.setMaximized(false);
        }
    }

    /** 浮动窗口 50%–100%；桌面悬浮窗保留 220–420dp 宽度记忆 */
    private void applyFloatScale(float scale) {
        if (floatView == null || floatCard == null || floatLp == null) return;
        if (floatRich) {
            if (scale < 0.5f) scale = 0.5f;
            if (scale > 1f) scale = 1f;
            // 手动拖设置滑块/旧把手时，退出最大化状态
            if (floatMaximized) {
                floatMaximized = false;
                if (floatingPanel != null) floatingPanel.setMaximized(false);
            }
            int x = floatLp.x;
            int y = floatLp.y;
            if (floatingPanel != null && floatingPanel.isPhoneMode() && scale >= 0.999f) {
                x = 0;
                y = statusBarHeight();
            }
            applyWindowFrame(scale, x, y);
            return;
        }
        float min = floatRich ? 0.5f : (220f / 300f);
        float max = floatRich ? 1f : (420f / 300f);
        if (scale < min) scale = min;
        if (scale > max) scale = max;
        floatScale = scale;
        setFloatCompact(floatRich && scale < 0.68f);
        floatCard.setPivotX(0);
        floatCard.setPivotY(0);
        floatCard.setScaleX(scale);
        floatCard.setScaleY(scale);
        int baseW = (int) fdp(300);
        int baseH = measureFloatBaseHeight(baseW);
        floatLp.width = Math.max(1, (int) (baseW * scale));
        floatLp.height = Math.max(1, (int) (baseH * scale));
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        floatLp.x = Math.max(0, Math.min(floatLp.x, sw - floatLp.width));
        floatLp.y = Math.max(0, Math.min(floatLp.y, sh - floatLp.height));
        try {
            fwm.updateViewLayout(floatView, floatLp);
        } catch (Throwable t) {
        }
    }

    /** 小窗低于 68% 时切成精简条：保留封面/关闭/上一曲/播放/下一曲，避免按钮挤成一团 */
    private void setFloatCompact(boolean compact) {
        if (floatRich) return;
        if (floatView == null) return;
        floatMini = compact;
        int hidden = compact ? android.view.View.GONE : android.view.View.VISIBLE;
        android.view.View info = floatView.findViewById(R.id.floatInfo);
        android.view.View fav = floatView.findViewById(R.id.floatFav);
        android.view.View mode = floatView.findViewById(R.id.floatMode);
        if (info != null) info.setVisibility(hidden);
        if (fav != null) fav.setVisibility(hidden);
        if (mode != null) mode.setVisibility(hidden);
    }

    /** 设置页拖动尺寸条后立即生效 */
    public void applyFloatSettings() {
        try {
            // 设置页的透明度和尺寸滑块只作用于“浮动窗口”，不改变桌面悬浮窗
            if (!floatRich) return;
            yumi.music.store.SkinStore st = new yumi.music.store.SkinStore(this);
            floatAlpha = st.getFloatAlpha() / 100f;
            floatScale = st.getFloatScale() / 100f;
            if (floatAlpha < 0.1f) floatAlpha = 0.1f;
            if (floatAlpha > 1f) floatAlpha = 1f;
            if (floatView != null) {
                floatView.setAlpha(floatAlpha);
                if (floatingPanel != null) floatingPanel.setAlpha(floatAlpha);
                applyFloatScale(floatScale);
                updateFloatUI();
            }
        } catch (Throwable t) {
        }
    }

    /** 分别记住浮动窗口百分比 / 桌面悬浮窗宽度 */
    private void saveFloatScale() {
        try {
            yumi.music.store.SkinStore st = new yumi.music.store.SkinStore(this);
            if (floatRich) {
                st.setFloatScale(Math.round(floatScale * 100));
            } else {
                st.setFloatWidth(Math.round(floatScale * 300));
            }
        } catch (Throwable t) {
        }
    }

    private float fdp(int dp) {
        return dp * getResources().getDisplayMetrics().density;
    }

    /** 控件实际高度（px），图标按此生成保证视觉统一 */
    private int fh(android.view.View v) {
        android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height > 0) return lp.height;
        return (int) fdp(36);
    }

    /** 悬浮窗圆形按压底：主题色低透明填充 + 细描边 */
    private android.graphics.drawable.GradientDrawable floatCircleBg(int accent) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor((accent & 0xFFFFFF) | 0x26000000);
        g.setStroke((int) Math.max(1, fdp(1)), (accent & 0xFFFFFF) | 0x99000000);
        return g;
    }

    /** 小号辅助键：更低透明度，避免和主控制键抢视觉 */
    private android.graphics.drawable.GradientDrawable floatGhostBg(int accent) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor((accent & 0xFFFFFF) | 0x12000000);
        g.setStroke((int) Math.max(1, fdp(1)), (accent & 0xFFFFFF) | 0x55000000);
        return g;
    }

    /** 悬浮窗模式键胶囊底 */
    private android.graphics.drawable.GradientDrawable floatPillBg(int accent) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(fdp(16));
        g.setColor((accent & 0xFFFFFF) | 0x12000000);
        g.setStroke(1, (accent & 0xFFFFFF) | 0x33000000);
        return g;
    }

    /**
     * v302：换主题/重开悬浮窗时，迷你条的所有图标和进度条一起按当前 accent 重刷。
     * 旧版只刷播放键，上一曲/下一曲会停在旧主题色的灰色图标。
     */
    public void refreshFloatTheme() {
        if (!floatShown || floatView == null) return;
        if (floatRich) {
            try {
                if (floatingPanel != null) floatingPanel.refreshAccent();
            } catch (Throwable t) {
            }
            return;
        }
        try {
            int ac = themeAccent();
            if (floatCard != null) {
                android.graphics.drawable.GradientDrawable bg =
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                                new int[]{0xFF1B232E, 0xFF151C25});
                bg.setCornerRadius(20 * getResources().getDisplayMetrics().density);
                bg.setStroke((int) fdp(1), 0x26FFFFFF);
                floatCard.setBackgroundDrawable(bg);
            }
            android.view.View fp = floatView.findViewById(R.id.floatPlay);
            if (fp != null) {
                android.graphics.drawable.GradientDrawable pg =
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                                new int[]{IconFactory.brighten(ac, 0.72f), ac});
                pg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                fp.setBackgroundDrawable(pg);
            }
            android.view.View prog = floatView.findViewById(R.id.floatProg);
            if (prog != null) prog.setBackgroundDrawable(floatProgBg(ac));
            android.view.View ring = floatView.findViewById(R.id.floatCoverRing);
            if (ring != null) ring.setBackgroundColor(0x00000000);
            android.widget.ImageView fav = (android.widget.ImageView) floatView.findViewById(R.id.floatFav);
            android.widget.ImageView prev = (android.widget.ImageView) floatView.findViewById(R.id.floatPrev);
            android.widget.ImageView play = (android.widget.ImageView) floatView.findViewById(R.id.floatPlay);
            android.widget.ImageView next = (android.widget.ImageView) floatView.findViewById(R.id.floatNext);
            android.widget.ImageView mode = (android.widget.ImageView) floatView.findViewById(R.id.floatMode);
            android.widget.ImageView close = (android.widget.ImageView) floatView.findViewById(R.id.floatClose);
            if (fav != null) {
                fav.setBackgroundColor(0x00000000);
                boolean f = false;
                Song cs = getCurrentSong();
                if (cs != null && favStore != null) f = favStore.isFav(cs.id);
                fav.setImageBitmap(IconFactory.heart(
                        f ? ac : (0x66000000 | (ac & 0xFFFFFF)), fh(fav), f));
            }
            if (prev != null) {
                prev.setBackgroundColor(0x00000000);
                prev.setImageBitmap(IconFactory.icon(IconFactory.PREV, ac, fh(prev)));
            }
            if (next != null) {
                next.setBackgroundColor(0x00000000);
                next.setImageBitmap(IconFactory.icon(IconFactory.NEXT, ac, fh(next)));
            }
            if (play != null) {
                play.setImageBitmap(IconFactory.icon(
                        isPlaying() ? IconFactory.PAUSE : IconFactory.PLAY, 0xFFFFFFFF, fh(play)));
            }
            if (mode != null) {
                mode.setBackgroundColor(0x00000000);
                int mIcon = getMode() == MODE_SHUFFLE ? IconFactory.SHUFFLE
                        : (getMode() == MODE_SINGLE ? IconFactory.REPEAT_ONE : IconFactory.ORDER);
                mode.setImageBitmap(IconFactory.icon(mIcon, ac, fh(mode)));
            }
            if (close != null) {
                close.setBackgroundColor(0x00000000);
                close.setImageBitmap(IconFactory.icon(IconFactory.CLOSE, 0xE6FFFFFF, fh(close)));
            }
            updateFloatUI();
        } catch (Throwable t) {
        }
    }

    private android.graphics.drawable.GradientDrawable floatProgBg(int ac) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{IconFactory.brighten(ac, 0.9f), ac});
        g.setCornerRadius(fdp(2));
        return g;
    }

    private void bindFloatControls() {
        if (floatView == null || floatRich) return;
        final android.widget.ImageView cover =
                (android.widget.ImageView) floatView.findViewById(R.id.floatCover);
        final android.widget.ImageView fav =
                (android.widget.ImageView) floatView.findViewById(R.id.floatFav);
        final android.widget.ImageView prev =
                (android.widget.ImageView) floatView.findViewById(R.id.floatPrev);
        final android.widget.ImageView play =
                (android.widget.ImageView) floatView.findViewById(R.id.floatPlay);
        final android.widget.ImageView next =
                (android.widget.ImageView) floatView.findViewById(R.id.floatNext);
        final android.widget.ImageView mode =
                (android.widget.ImageView) floatView.findViewById(R.id.floatMode);
        final android.widget.ImageView close =
                (android.widget.ImageView) floatView.findViewById(R.id.floatClose);
        final android.widget.ImageView search =
                (android.widget.ImageView) floatView.findViewById(R.id.floatSearch);
        // v308：辅助键不再套圆圈，只保留图标；播放键仍是实心主题圆
        fav.setBackgroundColor(0x00000000);
        prev.setBackgroundColor(0x00000000);
        next.setBackgroundColor(0x00000000);
        mode.setBackgroundColor(0x00000000);
        close.setBackgroundColor(0x00000000);
        if (search != null) search.setBackgroundColor(0x00000000);
        android.view.View prog = floatView.findViewById(R.id.floatProg);
        if (prog != null) prog.setBackgroundDrawable(floatProgBg(themeAccent()));
        // 生成尺寸 = 控件实际高度，统一视觉占比
        fav.setImageBitmap(IconFactory.heart(themeAccent(), fh(fav), false));
        prev.setImageBitmap(IconFactory.icon(IconFactory.PREV, themeAccent(), fh(prev)));
        next.setImageBitmap(IconFactory.icon(IconFactory.NEXT, themeAccent(), fh(next)));
        play.setImageBitmap(IconFactory.icon(IconFactory.PLAY, 0xFFFFFFFF, fh(play)));
        mode.setImageBitmap(IconFactory.icon(IconFactory.ORDER, themeAccent(), fh(mode)));
        close.setImageBitmap(IconFactory.icon(IconFactory.CLOSE, 0xE6FFFFFF, fh(close)));
        if (search != null) {
            search.setImageBitmap(IconFactory.icon(IconFactory.SEARCH,
                    IconFactory.brighten(themeAccent(), 0.78f), fh(search)));
        }

        fav.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                Song s = getCurrentSong();
                if (s != null && favStore != null) {
                    if (favStore.isFav(s.id)) favStore.remove(s.id);
                    else favStore.add(s);
                    updateFloatUI();
                }
            }
        });
        prev.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                prev();
            }
        });
        next.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                next();
            }
        });
        play.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                togglePlay();
            }
        });
        close.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                hideFloatWindow();
            }
        });
        mode.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                nextMode();
                updateFloatUI();
            }
        });
        // 点封面/信息区 → 回 App（并隐藏悬浮窗）
        android.view.View.OnClickListener back = new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                hideFloatWindow();
                try {
                    Intent i = new Intent(MusicService.this, yumi.music.app.YumiActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                }
            }
        };
        cover.setOnClickListener(back);
        android.view.View info = floatView.findViewById(R.id.floatInfo);
        if (info != null) info.setOnClickListener(back);
        if (search != null) search.setOnClickListener(back);
    }

    /** 刷新悬浮窗：封面/歌名/歌手/爱心/播放状态/模式 */
    public void updateFloatUI() {
        if (!floatShown || floatView == null) return;
        if (floatRich) {
            try {
                if (floatingPanel != null) floatingPanel.tick();
            } catch (Throwable t) {
            }
            return;
        }
        try {
            final Song s = getCurrentSong();
            android.widget.TextView title =
                    (android.widget.TextView) floatView.findViewById(R.id.floatTitle);
            android.widget.TextView artist =
                    (android.widget.TextView) floatView.findViewById(R.id.floatArtist);
            android.widget.TextView brand =
                    (android.widget.TextView) floatView.findViewById(R.id.floatBrand);
            if (title != null) title.setText(s != null ? s.name : "YUMI MUSIC");
            if (artist != null) artist.setText(s != null ? (s.artist != null ? s.artist : "") : "横屏车载音乐");
            if (brand != null) brand.setTextColor(IconFactory.brighten(themeAccent(), 0.78f));
            updateFloatLyric();
            if (s != null && s.picUrl != null && s.picUrl.length() > 0) {
                final android.widget.ImageView cover =
                        (android.widget.ImageView) floatView.findViewById(R.id.floatCover);
                CoverCache.load(s.picUrl, new CoverCache.Callback() {
                    public void onResult(final android.graphics.Bitmap bmp) {
                        mHandler.post(new Runnable() {
                            public void run() {
                                if (floatShown && cover != null && bmp != null) {
                                    cover.setImageBitmap(CoverCache.rounded(bmp, fdp(14)));
                                }
                            }
                        });
                    }
                });
            } else {
                final android.widget.ImageView cover =
                        (android.widget.ImageView) floatView.findViewById(R.id.floatCover);
                if (cover != null) {
                    final int accent = themeAccent();
                    final int sz = (int) fdp(56);
                    mHandler.post(new Runnable() {
                        public void run() {
                            if (floatShown && cover != null) {
                                cover.setImageBitmap(CoverCache.rounded(
                                        yumi.music.IconFactory.defaultCover(accent, sz), fdp(14)));
                            }
                        }
                    });
                }
            }
            android.widget.ImageView fav =
                    (android.widget.ImageView) floatView.findViewById(R.id.floatFav);
            boolean f = s != null && favStore != null && favStore.isFav(s.id);
            if (fav != null) {
                int ta = themeAccent();
                fav.setImageBitmap(IconFactory.heart(
                        f ? ta : (0x66000000 | (ta & 0xFFFFFF)), fh(fav), f));
            }
            android.widget.ImageView play =
                    (android.widget.ImageView) floatView.findViewById(R.id.floatPlay);
            if (play != null) {
                play.setImageBitmap(IconFactory.icon(
                        isPlaying() ? IconFactory.PAUSE : IconFactory.PLAY,
                        0xFFFFFFFF, fh(play)));
            }
            android.widget.ImageView mode =
                    (android.widget.ImageView) floatView.findViewById(R.id.floatMode);
            if (mode != null) {
                int mIcon = getMode() == MODE_SHUFFLE ? IconFactory.SHUFFLE
                        : (getMode() == MODE_SINGLE ? IconFactory.REPEAT_ONE : IconFactory.ORDER);
                mode.setImageBitmap(IconFactory.icon(mIcon, themeAccent(), fh(mode)));
            }
            updateStatusNotification(false);
        } catch (Exception e) {
        }
    }
}
