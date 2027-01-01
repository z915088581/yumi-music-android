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
    // 同一次按键可能同时从 Activity、广播和 MediaSession 到达。不能吞掉紧随 PLAY 的 PAUSE。
    private static long lastKeyDown = -1;
    private static int lastKeyCode = -1;
    private static int lastKeyDevice = -1;

    public static synchronized boolean claimMediaKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() != 0) return false;
        if (event.getDownTime() > 0 && event.getDeviceId() == lastKeyDevice
                && (event.getDownTime() < lastKeyDown || (event.getDownTime() == lastKeyDown
                && event.getKeyCode() == lastKeyCode))) return false;
        lastKeyDown = event.getDownTime();
        lastKeyCode = event.getKeyCode();
        lastKeyDevice = event.getDeviceId();
        return true;
    }

    public static final String CMD_PLAY = "yumi.cmd.PLAY";
    public static final String CMD_PAUSE = "yumi.cmd.PAUSE";
    public static final String CMD_STOP = "yumi.cmd.STOP";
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
    private final LatestRequest playRequests = new LatestRequest();
    private final List<Song> playlist = new ArrayList<Song>();
    private int currentIndex = -1;
    private boolean loading = false;
    // v237 播放看门狗
    private boolean watchdogStarted = false;
    private int dogLastPos = -1;
    private long dogLastAt = 0;
    private final PlaybackControl control = new PlaybackControl();
    private boolean localSource;
    private int mode = MODE_LIST;
    private PlaybackStateStore playbackState;
    private boolean restoringPlayback = false;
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
    /** 切歌/就绪/封面到达会连续触发多次状态刷新；合并成一次延迟重建，避开切歌手势和过渡帧。 */
    private boolean pendingNotifForce = false;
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
    private PlaybackPlan playbackPlan;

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

    public static synchronized String urlCacheGet(long id) {
        Long t = urlCacheTime.get(id);
        if (t == null) return null;
        if (System.currentTimeMillis() - t.longValue() > URL_TTL) {
            urlCacheRemove(id);
            return null;
        }
        return urlCache.get(id);
    }

    public static synchronized void urlCachePut(long id, String u) {
        if (u == null || u.length() == 0) return;
        urlCache.put(id, u);
        urlCacheTime.put(id, System.currentTimeMillis());
    }

    private static synchronized void urlCacheRemove(long id) {
        urlCache.remove(id);
        urlCacheTime.remove(id);
    }

    public static synchronized void clearUrlCache() {
        urlCache.clear();
        urlCacheTime.clear();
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
                    if (player != null && !loading && control.wantsPlay() && hasAudioFocus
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

    public static String commandForKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY: return CMD_PLAY;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: return CMD_PAUSE;
            case KeyEvent.KEYCODE_MEDIA_STOP: return CMD_STOP;
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return CMD_TOGGLE;
            case KeyEvent.KEYCODE_MEDIA_NEXT: return CMD_NEXT;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: return CMD_PREV;
            default: return null;
        }
    }

    public boolean handlePlaybackCommand(String command) {
        if (CMD_PLAY.equals(command)) resumePlayback();
        else if (CMD_PAUSE.equals(command)) pausePlayback();
        else if (CMD_STOP.equals(command)) stopPlayback();
        else if (CMD_TOGGLE.equals(command)) togglePlay();
        else if (CMD_NEXT.equals(command)) next();
        else if (CMD_PREV.equals(command)) prev();
        else return false;
        return true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String a = intent.getAction();
            if (CMD_FAVORITE.equals(a)) {
                toggleFavoriteFromNotification();
            } else if (CMD_OPEN_QUEUE.equals(a)) {
                try {
                    openAppPendingIntent().send();
                } catch (Throwable ignored) { }
            } else if (CMD_REFRESH_NOTIF.equals(a)) {
                updateStatusNotification(true);
            } else {
                handlePlaybackCommand(a);
            }
            // 通知栏按钮点完立即重绘，不等下一次 2 秒 tick；
            // 系统媒体条也同步一次 PlaybackState，播放/暂停图标不会滞后。
            if (!CMD_REFRESH_NOTIF.equals(a)) {
                updateStatusNotification(true);
                updateMediaSessionPlayback();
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
            if (fs.isFav(s)) fs.remove(s); else fs.add(s);
            updateStatusNotification(true);
        } catch (Throwable ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void registerMediaButtons() {
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        // 一些车机桌面仍读取旧接口。其注册失败不能连带取消音频焦点和媒体会话。
        if (audioManager != null && remoteControl == null) {
            try {
                Intent mediaIntent = new Intent(Intent.ACTION_MEDIA_BUTTON)
                        .setClass(this, MediaButtonReceiver.class);
                // 系统需填充 EXTRA_KEY_EVENT。仅这个显式广播允许可变。
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (android.os.Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pi = PendingIntent.getBroadcast(this, 0, mediaIntent, flags);
                android.media.RemoteControlClient client = new android.media.RemoteControlClient(pi);
                client.setPlaybackState(android.media.RemoteControlClient.PLAYSTATE_STOPPED);
                audioManager.registerRemoteControlClient(client);
                remoteControl = client;
            } catch (RuntimeException e) {
                YLog.log("RemoteControlClient: " + e);
            }
        }
        if (focusListener == null) {
            focusListener = new AudioManager.OnAudioFocusChangeListener() {
                public void onAudioFocusChange(int focusChange) {
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                            || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        hasAudioFocus = false;
                        pausePlayback();
                    } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        // Android 7 没有系统自动压低音量；导航播报期间由播放器处理。
                        if (player != null) player.duckVolume();
                    } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                        hasAudioFocus = true;
                        // 车机曾把媒体流压到 0 时，重获焦点后恢复输出音量
                        try { if (player != null) player.restoreVolume(); } catch (Throwable t) {}
                    }
                }
            };
        }
        // 仅准备实际出声时申请焦点；打开应用或恢复暂停状态不应打断其他音源。
        setupMediaSession();
        mHandler.removeCallbacks(mediaRebind);
        mHandler.postDelayed(mediaRebind, 15000);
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

            int st = control.isStopped() ? PlaybackState.STATE_STOPPED
                    : !control.wantsPlay() ? PlaybackState.STATE_PAUSED
                    : loading ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PLAYING;
            PlaybackState.Builder pb = new PlaybackState.Builder();
            pb.setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_SEEK_TO);
            pb.setState(st, getPosition(), st == PlaybackState.STATE_PLAYING ? 1.0f : 0.0f);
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
                // 显式绑定主线程，避免二次 post 到迟到的 READY 后面。
                @Override public void onPlay() { resumePlayback(); }
                @Override public void onPause() { pausePlayback(); }
                @Override public void onStop() { stopPlayback(); }
                @Override public void onSkipToNext() { next(); }
                @Override public void onSkipToPrevious() { prev(); }
                @Override public void onSeekTo(long ms) {
                    seekTo((int) Math.max(0L, Math.min(ms, Integer.MAX_VALUE)));
                }
                @Override public boolean onMediaButtonEvent(Intent intent) {
                    KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                    String command = key == null ? null : commandForKey(key.getKeyCode());
                    if (command == null) return super.onMediaButtonEvent(intent);
                    if (claimMediaKey(key)) handlePlaybackCommand(command);
                    return true;
                }
            };
            ms.setCallback(cb, mHandler);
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
        // 通知与 MediaSession 统一由紧随其后的 publishState 合并刷新，
        // 这里只同步车机 RemoteControlClient 的歌曲元数据，避免一次切歌重建两三遍通知。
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
    }

    /** 上报播放状态（0停止 1播放 2暂停）给车机桌面 */
    @SuppressWarnings("deprecation")
    private void publishState(int state) {
        scheduleStatusNotification(120L, false);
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
    }

    private void cancelPlaybackRequest() {
        playRequests.cancel();
        Song previous = getCurrentSong();
        if (previous != null) previous.loading = false;
        loading = false;
        try { player.reset(); } catch (Exception ignored) {}
    }

    private void preparePlayer(final LatestRequest.Ticket request, boolean bypassCache) {
        // 内核本身会过滤过期事件，二次投递到服务主线程时也要用原请求复核。
        player.setListener(new SysPlayer.Listener() {
            public void onPrepared() {
                mHandler.post(request.guard(MusicService.this::onReady));
            }

            public void onCompletion() {
                mHandler.post(request.guard(MusicService.this::onSongEnd));
            }

            public void onError() {
                mHandler.post(request.guard(MusicService.this::onPlayError));
            }
        });
        player.prepareAsync(bypassCache);
    }

    public void setList(List<Song> list) {
        if (list == null) return;
        // 先拷贝再清空：调用方可能把 getList() 返回的内部队列原样传回来，
        // 直接 clear 会把入参也清空，导致后续 playIndex 越界、界面变成「还没有播放」。
        ArrayList<Song> copy = new ArrayList<>(list);
        cancelPlaybackRequest();
        control.stop(-1);
        restoringPlayback = false;
        // Compose 队列点歌会传回同一批 Song 的浅拷贝，仅真正换队列时清空失败标记。
        if (!playlist.equals(copy)) {
            for (Song song : copy) if (song != null) song.failed = false;
        }
        playlist.clear();
        playlist.addAll(copy);
        currentIndex = -1;
        if (autoCacheOn) refreshAutoCacheSchedule();
    }

    public List<Song> getList() {
        return playlist;
    }

    /** fresh=false 保留恢复或停止时的进度及播放意图。 */
    public void playIndex(final int index, final boolean fresh) {
        if (index < 0 || index >= playlist.size()) return;
        cancelPlaybackRequest();
        if (fresh) {
            restoringPlayback = false;
            control.select(true, -1);
        }
        currentIndex = index;
        final Song song = playlist.get(index);
        PlaybackPlan plan = PlaybackPlan.start(Api.getQualityPref(), song.failed);
        if (song.failed) PlaybackPlan.setFailed(playlist, song, false);
        // 切歌即同步到车机桌面，不必等解码就绪。
        loadSong(song, plan);
        publishNow(song);
        publishState(0);
        if (!restoringPlayback) savePlaybackState();
    }

    /** 同一首的重试不重置播放意图和待恢复进度。 */
    private void loadSong(final Song song, final PlaybackPlan plan) {
        final LatestRequest.Ticket request = playRequests.begin();
        playbackPlan = plan;
        loading = true;
        song.loading = true;
        new Thread(() -> {
            String url;
            try {
                url = SongDownloadManager.get(MusicService.this).resolveLocalPath(song);
            } catch (RuntimeException e) {
                url = "";
            }
            final boolean local = url != null && !url.isEmpty();
            if (url == null || url.isEmpty()) {
                url = plan.bypassCache ? null : urlCacheGet(song.id);
                if (url == null || url.isEmpty()) {
                    try {
                        url = Api.getPlayUrl(song, plan.level);
                    } catch (Exception ignored) {
                        url = "";
                    }
                }
            }
            final String resolved = url;
            mHandler.post(request.guard(() -> {
                localSource = local;
                if (resolved == null || resolved.isEmpty()) {
                    // 首次取链为空时稍后补取一次，切歌则丢弃旧任务。
                    if (!plan.retried) mHandler.postDelayed(request.guard(this::onPlayError), 800);
                    else onPlayError();
                    return;
                }
                song.loading = false;
                try {
                    player.reset();
                    if (resolved.startsWith("http")) {
                        urlCachePut(song.id, resolved);
                        player.setSource(resolved, cacheFile(song));
                        player.setDurationHint((int) song.durationMs);
                    } else if (resolved.startsWith("content://")) {
                        player.setSourceUri(android.net.Uri.parse(resolved));
                    } else {
                        player.setSource(null, new java.io.File(resolved));
                    }
                    player.setStartPaused(!control.wantsPlay());
                    preparePlayer(request, plan.bypassCache);
                } catch (Exception ignored) {
                    onPlayError();
                }
            }));
        }).start();
    }

    /** 播放就绪：开始播放 + 边听边存 + 预缓存 */
    private void onReady() {
        // 准备就绪不代表整首播放成功；只有切换歌曲才重置重试次数。
        loading = false;
        Song s = getCurrentSong();
        if (s != null) s.loading = false;
        // 先定位再起播，避免恢复进度时短暂播出开头。迟到的就绪回调必须服从最近一次操作。
        int seek = control.takePosition();
        if (seek > 0) player.seekTo(seek);
        boolean start = control.allowStart(this::requestFocusIfNeeded);
        if (start) player.start();
        else player.pause();
        restoringPlayback = false;
        if (s != null) {
            publishNow(s);
            publishState(start ? 1 : 2);
            if (!localSource && saveOnPlay && !TrackEnd.tooShort(s.durationMs, player.getDuration())) saveToLocal(s);
            if (precache) precacheNext();
        }
        savePlaybackState();
    }

    /** 播放前补请音频焦点（首次注册失败或曾被其他 App 抢走后重取） */
    @SuppressWarnings("deprecation")
    private boolean requestFocusIfNeeded() {
        if (hasAudioFocus) return true;
        try {
            if (audioManager == null)
                audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (audioManager == null || focusListener == null) return false;
            int r = audioManager.requestAudioFocus(focusListener,
                    AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            hasAudioFocus = (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
            if (hasAudioFocus && player != null) player.restoreVolume();
        } catch (RuntimeException e) {
            YLog.log("Audio focus: " + e);
        }
        return hasAudioFocus;
    }

    private void onSongEnd() {
        loading = false;
        Song s = getCurrentSong();
        if (s == null || player == null || !control.wantsPlay()) return;
        TrackEnd action = TrackEnd.decide(s.durationMs, player.getCurrentPosition(), localSource,
                playbackPlan.retried, mode == MODE_SINGLE);
        if (action == TrackEnd.RETRY) {
            onPlayError();
            return;
        }
        if (action == TrackEnd.REPEAT) {
            // 单曲循环：重新拿回焦点再起播，避免被其他音源静音后循环无声
            try {
                player.seekTo(0);
                if (control.allowStart(this::requestFocusIfNeeded)) player.start();
                else player.pause();
                publishTransportState();
            } catch (RuntimeException e) {
                YLog.log("TrackEnd repeat: " + e);
            }
            return;
        }
        if (action == TrackEnd.FAILED) {
            invalidateStream(s);
            PlaybackPlan.setFailed(playlist, s, true);
        }
        // 正常结束和失败跳转必须遵守相同的排除规则；手动 next() 不受限制。
        int next = mode == MODE_SINGLE ? -1
                : PlaybackPlan.next(playlist, currentIndex, mode == MODE_SHUFFLE);
        if (next >= 0) playIndex(next, true);
        else stopPlayback();
    }

    private void invalidateStream(Song song) {
        AudioTransfer.invalidate(cacheFile(song));
        urlCacheRemove(song.id);
    }

    private void onPlayError() {
        Song song = getCurrentSong();
        if (song == null) return;
        if (!localSource) {
            invalidateStream(song);
            PlaybackPlan retry = playbackPlan.retry();
            if (retry != null) {
                // 真正的播放中断保留位置和暂停状态；准备期保留原 seek，提前结束则重新播放。
                if (!loading && !player.isCompleted()) {
                    control.seek(player.getCurrentPosition());
                }
                cancelPlaybackRequest();
                loadSong(song, retry);
                publishState(0);
                return;
            }
        }
        PlaybackPlan.setFailed(playlist, song, true);
        stopPlayback();
    }

    /** 供播放器按钮判断“本次准备完成会不会播”；实际输出仍由 isPlaying() 报告。 */
    public boolean isPlayRequested() {
        return control.wantsPlay();
    }

    public void togglePlay() {
        if (control.wantsPlay()) pausePlayback();
        else resumePlayback();
    }

    public void resumePlayback() {
        if (currentIndex < 0) {
            if (!playlist.isEmpty()) {
                playIndex(0, true);
                return;
            }
            if (!restorePlaybackIfNeeded()) return;
        }
        if (control.wantsPlay()) return;
        boolean restart = control.isStopped();
        control.play();
        if (restart) {
            playIndex(currentIndex, false);
            return;
        }
        if (loading) {
            player.setStartPaused(false);
        } else if (player.isCompleted()) {
            playIndex(currentIndex, true);
            return;
        } else if (control.allowStart(this::requestFocusIfNeeded)) {
            player.start();
        } else {
            player.pause();
        }
        publishTransportState();
    }

    public void pausePlayback() {
        if (!control.wantsPlay()) return;
        control.pause();
        if (loading) player.setStartPaused(true);
        if (player.isPrepared()) player.pause();
        publishTransportState();
    }

    public void stopPlayback() {
        if (control.isStopped()) return;
        control.stop(getPosition());
        cancelPlaybackRequest();
        try {
            if (hasAudioFocus && audioManager != null && focusListener != null) {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (RuntimeException e) {
            YLog.log("Audio focus: " + e);
        }
        hasAudioFocus = false;
        publishTransportState();
    }

    private void publishTransportState() {
        restoringPlayback = false;
        publishState(control.isStopped() ? 0 : (control.wantsPlay() && !loading ? 1 : 2));
        savePlaybackState();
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
        cancelPlaybackRequest();
        control.stop(-1);
        restoringPlayback = false;
        playlist.clear();
        currentIndex = -1;
        if (playbackState != null) playbackState.clear();
        publishState(0);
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
        if (loading || control.isStopped()) control.seek(ms);
        else player.seekTo(ms);
        updateMediaSessionPlayback();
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
        if (control.pendingPosition() >= 0) return control.pendingPosition();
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
        return "loading=" + loading + " pendingSeek=" + control.pendingPosition()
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

    /** 完整文件缓存路径（应用缓存目录，清除缓存时一并清理） */
    private java.io.File cacheFile(Song s) {
        return new java.io.File(getCacheDir(), "yumi_cache/" + s.id + ".mp3");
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
        if (playlist.size() < 2) return;
        final Song ns = playlist.get((currentIndex + 1) % playlist.size());
        Runnable task = prefetchTask(ns);
        if (task != null) new Thread(task).start();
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
        final Runnable[] tasks = new Runnable[count];
        for (int i = 0; i < count; i++) {
            tasks[i] = prefetchTask(playlist.get((start + i) % size));
        }
        new Thread(new Runnable() {
            public void run() {
                pruneCache(MusicService.this, cacheKeepMin);
                for (Runnable task : tasks) {
                    if (task != null) task.run();
                }
            }
        }).start();
    }

    /** 先登记预取，再异步取链接；排队、取链接或下载期间都可能被前台播放撤销。 */
    private Runnable prefetchTask(Song song) {
        if (song == null || song.failed || (song.localPath != null && !song.localPath.isEmpty())) return null;
        java.io.File file = cacheFile(song);
        AudioTransfer.Prefetch ticket = AudioTransfer.beginPrefetch(file);
        return ticket == null ? null : () -> prefetch(song, file, ticket);
    }

    private void prefetch(Song song, java.io.File file, AudioTransfer.Prefetch ticket) {
        try (ticket) {
            if (!ticket.active() || AudioTransfer.cached(file)) return;
            String cachedUrl = urlCacheGet(song.id);
            String url = cachedUrl != null ? cachedUrl : Api.getPlayUrl(song, Api.getQualityPref());
            if (url == null || url.isEmpty()) return;
            synchronized (DOWNLOAD_LOCK) {
                if (!ticket.active()) return;
                AudioTransfer.fetch(url, file, 30000, 120000, (got, total) -> {
                    if (!ticket.active()) throw new java.io.InterruptedIOException("预取被取消");
                }, part -> {
                    AudioVerifier.verify(this, part.getAbsolutePath(), song.durationMs);
                    synchronized (MusicService.class) {
                        // 只有当前任务能同时发布文件和链接，不覆盖前台已换好的新链接。
                        if (ticket.publish(part) && urlCacheGet(song.id) == null) urlCachePut(song.id, url);
                    }
                });
            }
        } catch (Exception ignored) { }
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
                Notification.Builder b = notificationBuilder();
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

    /**
     * 后台只做低频进度存盘，不再每秒重建通知。
     * 系统媒体卡的播放进度由 MediaSession 的 PlaybackState 自行外推；
     * 通知只在歌曲、播放/暂停、收藏、封面载入等真实状态变化时刷新，
     * 避免每秒向 NotificationManager 提交整份 MediaStyle 通知（含大图与背景模糊）
     * 造成整机周期性掉帧。
     */
    private final Runnable statusTick = new Runnable() {
        public void run() {
            try {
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
            androidx.core.content.ContextCompat.startForegroundService(c, i);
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

    @SuppressWarnings("deprecation")
    private Notification.Builder notificationBuilder() {
        // 24/25 没有通知渠道，普通通知和前台服务兜底必须使用相同的分流。
        if (android.os.Build.VERSION.SDK_INT < 26) return new Notification.Builder(this);
        return OreoNotifications.builder(this);
    }

    @android.annotation.TargetApi(26)
    private static final class OreoNotifications {
        private static final String CHANNEL_ID = "yumi_music";

        private static volatile boolean channelReady = false;

        static Notification.Builder builder(Context context) {
            if (!channelReady) {
                android.app.NotificationManager manager =
                        (android.app.NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager != null) {
                    manager.createNotificationChannel(new android.app.NotificationChannel(
                            CHANNEL_ID, "YUMI MUSIC", android.app.NotificationManager.IMPORTANCE_LOW));
                }
                channelReady = true;
            }
            return new Notification.Builder(context, CHANNEL_ID);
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
        Notification.Builder b = notificationBuilder();
        if (rich) {
            // 通知 RemoteViews 有 Binder 事务大小限制，封面不能按 192dp 塞大图。
            int coverSize = (int) (64 * getResources().getDisplayMetrics().density);
            String coverUrl = s == null || s.picUrl == null ? "" : s.picUrl;
            // 系统原生媒体条的大图来自 MediaSession artwork，不是 Builder.largeIcon；
            // 每次构建都确保当前封面已载入，通知才不会只剩一个空白音符图标。
            loadNotificationCover(coverUrl, ac, coverSize);
            android.graphics.Bitmap cover = notifCoverBitmap;
            if (cover == null) cover = IconFactory.defaultCover(ac, coverSize);
            String lyric = currentLyricLine();
            Notification.Action prev = mediaAction(IconFactory.PREV, "上一曲", 101, CMD_PREV);
            Notification.Action toggle = mediaAction(
                    isPlayRequested() ? IconFactory.PAUSE : IconFactory.PLAY,
                    isPlayRequested() ? "暂停" : "播放", 102, CMD_TOGGLE);
            Notification.Action next = mediaAction(IconFactory.NEXT, "下一曲", 103, CMD_NEXT);
            boolean faved = favStore != null && s != null && favStore.isFav(s);
            Notification.Action fav = mediaAction(faved ? IconFactory.HEART : IconFactory.HEART_OUTLINE,
                    faved ? "取消收藏" : "收藏", 104, CMD_FAVORITE);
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
                    // 前三个必须固定为上一首/播放/下一首，部分 ROM 会忽略
                    // setShowActionsInCompactView，直接拿前三颗，顺序错了就会点串。
                    .addAction(prev)
                    .addAction(toggle)
                    .addAction(next)
                    .addAction(fav);
            if (lyric.length() > 0) b.setSubText(lyric);
            // 收起态只留中间的播放/暂停；部分 ROM 忽略这个设置时，
            // 因为前三颗已经是上一首/播放/下一首，点击顺序也不会串。
            Notification.MediaStyle style = new Notification.MediaStyle()
                    .setShowActionsInCompactView(0, 1, 2, 3);
            if (mediaSession instanceof MediaSession) {
                try {
                    style.setMediaSession(((MediaSession) mediaSession).getSessionToken());
                } catch (Throwable ignored) { }
            }
            b.setStyle(style);
            // 2.10.33：不再挂自定义 RemoteViews。
            // 系统对 MediaStyle 通知有自己的大卡模板（封面 + 标题 + 进度 + 媒体键），
            // 和我们塞进去的自定义布局是两套东西；自定义布局只能拿到折叠高度，
            // 每次动它还可能整条通知解析失败把进程带走。交给系统模板后，
            // 通知栏里就是和汽水音乐、网易云一样的大媒体卡，并且能跟随播放状态显示进度。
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

    private PendingIntent servicePendingIntent(int request, String action) {
        Intent i = new Intent(this, MusicService.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            return PendingIntent.getForegroundService(this, request, i, flags);
        }
        return PendingIntent.getService(this, request, i, flags);
    }

    /** 通知栏 MediaStyle 的上一曲/播放暂停/下一曲动作。 */
    private Notification.Action mediaAction(int iconType, String title, int request, String action) {
        int size = (int) (24 * getResources().getDisplayMetrics().density);
        Icon icon = Icon.createWithBitmap(IconFactory.notificationIcon(iconType, 0xFFFFFFFF, size));
        return new Notification.Action.Builder(icon, title, servicePendingIntent(request, action))
                .build();
    }

    private PendingIntent openAppPendingIntent() {
        Intent i = new Intent(this, yumi.music.app.YumiActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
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
        // 命中内存缓存时直接同步缩放，不走 CoverCache.load 的回调，
        // 否则会在 buildStatusNotification 内部递归再重建一遍通知。
        android.graphics.Bitmap hit = CoverCache.get(url);
        if (hit != null) {
            try {
                android.graphics.Bitmap scaled = scaleCover(hit, size);
                if (scaled != null) {
                    notifCoverBitmap = scaled;
                    return;
                }
            } catch (Throwable ignored) { }
        }
        notifCoverBitmap = IconFactory.defaultCover(ac, size);
        CoverCache.load(url, new CoverCache.Callback() {
            public void onResult(android.graphics.Bitmap bmp) {
                if (bmp == null || !url.equals(notifCoverUrl)) return;
                try {
                    notifCoverBitmap = scaleCover(bmp, size);
                    // 等切歌过渡结束后再刷新通知封面和系统媒体卡，避免和解码/动画同帧抢主线程。
                    scheduleStatusNotification(180L, true);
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

    private final Runnable notifRefreshRunnable = new Runnable() {
        @Override public void run() {
            boolean force = pendingNotifForce;
            pendingNotifForce = false;
            if (!fgStarted) return;
            updateStatusNotification(force);
            try { updateMediaSessionPlayback(); } catch (Throwable ignored) { }
        }
    };

    private void scheduleStatusNotification(long delayMs, boolean force) {
        if (force) pendingNotifForce = true;
        try {
            mHandler.removeCallbacks(notifRefreshRunnable);
            mHandler.postDelayed(notifRefreshRunnable, delayMs);
        } catch (Throwable ignored) {
            pendingNotifForce = false;
        }
    }

    private void updateStatusNotification(boolean force) {
        if (!fgStarted) return;
        try {
            Song s = getCurrentSong();
            // 不要把播放秒数和歌词行放进刷新键：它们会让整份媒体通知每秒重建。
            // 进度交由 MediaSession 外推，歌词仅在真实状态变化触发的刷新里顺带更新。
            String key = (s == null ? "-" : String.valueOf(s.id)) + "|"
                    + isPlayRequested() + "|" + (loading ? "L" : "R")
                    + "|" + statusBarPluginOn() + "|" + notifStyle() + "|" + appUiVisible
                    + "|" + (s != null && favStore != null && favStore.isFav(s));
            if (!force && key.equals(lastNotifKey)) return;
            lastNotifKey = key;
            Notification n = buildStatusNotification();
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(1, n);
        } catch (Throwable t) {
        }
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
            int pos = getPosition();
            playbackState.save(playlist, currentIndex, Math.max(0, pos),
                    control.wantsPlay(), mode, sync);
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
        control.select(st.playing, Math.max(0, st.position));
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
        watchdogStarted = false;
        cancelPlaybackRequest();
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
            if (player != null) player.release();
        } catch (Exception e) {}
        super.onDestroy();
    }


    /** 收藏数据桥（新版前端注入） */
    public static FavoritesStore favStore = null;

    /** 通知栏歌词桥（可为空） */
    public static java.util.List<Lyric> floatLyrics = null;
}
