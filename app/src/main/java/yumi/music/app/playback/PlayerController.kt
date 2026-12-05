package yumi.music.app.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import yumi.music.MusicService
import yumi.music.model.Song

data class PlaybackUiState(
    val connected: Boolean = false,
    val song: Song? = null,
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val bufferPercent: Int = 0,
    val mode: Int = MusicService.MODE_LIST,
    val sleepRemainingMs: Long = 0L,
    val speed: Float = 1f,
    val effectMode: Int = 0,
    val lyricWindow: Boolean = false,
) {
    val progress: Float
        get() {
            val total = if (durationMs > 0) durationMs.toLong() else (song?.durationMs ?: 0L)
            if (total <= 0) return 0f
            return (positionMs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * 播放层桥接：只负责绑定原有 MusicService、把它的 getter 收敛成 StateFlow，
 * 以及把 UI 意图翻译成 service 调用。播放内核、缓存、通知、媒体键均不重写。
 */
class PlayerController(context: Context) {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var service: MusicService? = null
    private var bound = false
    private var restored = false

    private var pendingQueue: List<Song>? = null
    private var pendingIndex: Int = 0
    private var pendingEffect: Int? = null
    private var pendingSpeed: Float? = null
    private var pendingLyricWindow: Boolean? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val ticker = object : Runnable {
        override fun run() {
            snapshot()
            main.postDelayed(this, 400L)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val local = binder as? MusicService.LocalBinder ?: return
            val svc = local.service
            service = svc
            bound = true
            runCatching { svc.setAppUiVisible(true) }
            runCatching { svc.hideFloatWindow() }
            runCatching { svc.hideFloatingWindow() }
            if (!restored) {
                restored = true
                runCatching { svc.restorePlaybackIfNeeded() }
            }
            val queue = pendingQueue
            if (queue != null) {
                pendingQueue = null
                playNow(queue, pendingIndex)
            }
            pendingEffect?.let {
                runCatching { svc.applyEffect(it) }
                pendingEffect = null
            }
            pendingSpeed?.let {
                runCatching { svc.setSpeed(it) }
                pendingSpeed = null
            }
            pendingLyricWindow?.let { on ->
                runCatching { if (on) svc.showLyricWindow() else svc.hideLyricWindow() }
                pendingLyricWindow = null
            }
            snapshot()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            _state.value = _state.value.copy(connected = false, playing = false)
        }
    }

    fun start() {
        if (bound) {
            main.removeCallbacks(ticker)
            main.post(ticker)
            return
        }
        val intent = Intent(app, MusicService::class.java)
        runCatching { app.startService(intent) }
        runCatching { app.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    fun stopBinding() {
        main.removeCallbacks(ticker)
        if (bound) {
            runCatching { app.unbindService(connection) }
            bound = false
            service = null
        }
        _state.value = _state.value.copy(connected = false, playing = false)
    }

    fun play(queue: List<Song>, index: Int) {
        // 必须拷贝：UI 的 queue 直接来自 service.getList()（同一个可变 List 引用），
        // 原样传回 setList 会先 clear 掉自己，再 addAll 一个已被清空的列表，队列瞬间归零。
        val safeQueue = queue.toList()
        if (safeQueue.isEmpty() || index !in safeQueue.indices) return
        val svc = service
        if (svc == null) {
            pendingQueue = safeQueue
            pendingIndex = index
            start()
            return
        }
        playNow(safeQueue, index)
    }

    private fun playNow(queue: List<Song>, index: Int) {
        val svc = service ?: return
        runCatching {
            svc.setList(ArrayList(queue))
            svc.playIndex(index, true)
        }
        snapshot()
    }

    fun toggle() {
        val svc = service ?: return
        runCatching { svc.togglePlay() }
        snapshot()
    }

    fun next() {
        runCatching { service?.next() }
        snapshot()
    }

    fun previous() {
        runCatching { service?.prev() }
        snapshot()
    }

    fun seekTo(ms: Int) {
        runCatching { service?.seekTo(ms.coerceAtLeast(0)) }
        snapshot()
    }

    fun cycleMode() {
        runCatching { service?.nextMode() }
        snapshot()
    }

    fun setQueue(queue: List<Song>) {
        val safeQueue = queue.toList()
        runCatching { service?.setList(ArrayList(safeQueue)) }
        snapshot()
    }

    fun setSleepTimer(minutes: Int) {
        runCatching { service?.setSleepTimerMinutes(minutes) }
        snapshot()
    }

    fun applyEffect(mode: Int) {
        val svc = service
        if (svc == null) pendingEffect = mode else runCatching { svc.applyEffect(mode) }
        snapshot()
    }

    fun setSpeed(value: Float) {
        val v = value.coerceIn(0.5f, 2f)
        val svc = service
        if (svc == null) pendingSpeed = v else runCatching { svc.setSpeed(v) }
        snapshot()
    }

    /** 开启/关闭桌面歌词悬浮窗；未绑定时等连接后执行。 */
    fun setLyricWindow(on: Boolean) {
        val svc = service
        if (svc == null) {
            pendingLyricWindow = on
        } else {
            runCatching { if (on) svc.showLyricWindow() else svc.hideLyricWindow() }
        }
        snapshot()
    }

    /** 播放歌单/收藏的「全部播放」 */
    fun playAll(songs: List<Song>, startIndex: Int = 0) {
        play(songs, startIndex.coerceIn(0, (songs.size - 1).coerceAtLeast(0)))
    }

    fun refresh() = snapshot()

    private fun snapshot() {
        val svc = service
        if (svc == null) {
            if (_state.value.connected) {
                _state.value = _state.value.copy(connected = false, playing = false)
            }
            return
        }
        val song = runCatching { svc.currentSong }.getOrNull()
        // service.getList() 返回内部可变队列的引用，这里必须快照，
        // 否则 UI 与 service 共用同一个 List，点歌回传时会把自己清空。
        val queue = runCatching { svc.list.toList() }.getOrDefault(emptyList())
        val duration = runCatching { svc.realDuration }.getOrDefault(0)
            .let { if (it > 0) it else (song?.durationMs ?: 0L).toInt() }
        _state.value = PlaybackUiState(
            connected = true,
            song = song,
            queue = queue,
            index = runCatching { svc.index }.getOrDefault(-1),
            playing = runCatching { svc.isPlaying }.getOrDefault(false),
            loading = runCatching { svc.isLoading }.getOrDefault(false),
            positionMs = runCatching { svc.position }.getOrDefault(0),
            durationMs = duration,
            bufferPercent = runCatching { svc.bufferPercent }.getOrDefault(0),
            mode = runCatching { svc.mode }.getOrDefault(MusicService.MODE_LIST),
            sleepRemainingMs = runCatching { svc.sleepRemainingMs }.getOrDefault(0L),
            speed = runCatching { svc.speed }.getOrDefault(1f),
            effectMode = runCatching { svc.effectMode }.getOrDefault(0),
            lyricWindow = runCatching { svc.isLyricWindowShown }.getOrDefault(false),
        )
    }
}
