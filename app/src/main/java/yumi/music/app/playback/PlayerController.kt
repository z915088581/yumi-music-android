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
import yumi.music.model.SongKey

data class PlaybackUiState(
    val connected: Boolean = false,
    val song: Song? = null,
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val durationMs: Int = 0,
    val mode: Int = MusicService.MODE_LIST,
    val effectMode: Int = 0,
)

/**
 * 播放进度单独高频更新。只让迷你播放器进度环、歌词与进度条这几个小区域订阅，
 * 不再用 400ms 的进度刷新带着整棵界面树重组。
 */
data class PlaybackProgress(
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val bufferPercent: Int = 0,
) {
    val progress: Float
        get() {
            if (durationMs <= 0) return 0f
            return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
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
    private var binding = false
    private var restored = false

    private var pendingQueue: List<Song>? = null
    private var pendingIndex: Int = 0
    private val pendingCommands = mutableListOf<(MusicService) -> Unit>()
    private var pendingEffect: Int? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()
    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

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
            binding = false
            bound = true
            runCatching { svc.setAppUiVisible(true) }
            pendingEffect?.let { index ->
                pendingEffect = null
                runCatching { svc.applyEffect(index) }
            }
            if (!restored) {
                restored = true
                runCatching { svc.restorePlaybackIfNeeded() }
            }
            val queue = pendingQueue
            if (queue != null) {
                pendingQueue = null
                playNow(queue, pendingIndex)
            }
            // 绑定完成前的按键须按顺序应用在所选曲目上，不能让迟到的恢复播放覆盖暂停/停止。
            pendingCommands.forEach { command -> runCatching { command(svc) } }
            pendingCommands.clear()
            snapshot()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            val current = _state.value
            if (current.connected || current.playing) {
                _state.value = current.copy(connected = false, playing = false)
            }
            if (_progress.value != PlaybackProgress()) _progress.value = PlaybackProgress()
        }
    }

    fun start() {
        if (bound || binding) {
            main.removeCallbacks(ticker)
            main.post(ticker)
            return
        }
        val intent = Intent(app, MusicService::class.java)
        // Android 7.x 走 startService；8.0 及以上由前台服务立即发布通知。
        runCatching { androidx.core.content.ContextCompat.startForegroundService(app, intent) }
        binding = runCatching { app.bindService(intent, connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    fun stopBinding() {
        main.removeCallbacks(ticker)
        pendingCommands.clear()
        pendingQueue = null
        if (bound || binding) {
            runCatching { app.unbindService(connection) }
            binding = false
            bound = false
            service = null
        }
        val current = _state.value
        if (current.connected || current.playing) {
            _state.value = current.copy(connected = false, playing = false)
        }
        if (_progress.value != PlaybackProgress()) _progress.value = PlaybackProgress()
    }

    fun play(queue: List<Song>, index: Int) {
        // 必须拷贝：UI 的 queue 直接来自 service.getList()（同一个可变 List 引用），
        // 原样传回 setList 会先 clear 掉自己，再 addAll 一个已被清空的列表，队列瞬间归零。
        if (queue.isEmpty() || index !in queue.indices) return
        val clicked = queue[index]
        val safeQueue = SongKey.dedupe(queue.toList())
        if (safeQueue.isEmpty()) return
        val safeIndex = SongKey.indexAfterDedupe(safeQueue, clicked, index)
        val svc = service
        if (svc == null) {
            pendingCommands.clear() // 新选歌覆盖前一首尚未执行的指令
            pendingQueue = safeQueue
            pendingIndex = safeIndex
            start()
            return
        }
        playNow(safeQueue, safeIndex)
    }

    private fun playNow(queue: List<Song>, index: Int) {
        val svc = service ?: return
        runCatching {
            svc.setList(ArrayList(queue))
            svc.playIndex(index, true)
        }
        snapshot()
    }

    private fun control(command: (MusicService) -> Unit) {
        val svc = service
        if (svc == null) {
            pendingCommands.add(command)
            start()
            return
        }
        runCatching { command(svc) }
        snapshot()
    }

    fun toggle() = control { it.togglePlay() }
    fun resumePlayback() = control { it.resumePlayback() }
    fun pausePlayback() = control { it.pausePlayback() }
    fun stopPlayback() = control { it.stopPlayback() }
    fun next() = control { it.next() }
    fun previous() = control { it.prev() }
    fun seekTo(ms: Int) = control { it.seekTo(ms.coerceAtLeast(0)) }

    fun cycleMode() {
        runCatching { service?.nextMode() }
        snapshot()
    }

    /** 切换音效预设：服务未连接时先记下，连上后补应用。 */
    fun setEffect(index: Int) {
        // 先落盘，再交给服务；服务未连接/被杀后下一次启动仍会恢复同一档音效。
        val safe = yumi.music.EffectPresets.clamp(index)
        runCatching { yumi.music.store.SkinStore(app).setEffect(safe) }
        val svc = service
        if (svc == null) {
            pendingEffect = safe
            return
        }
        runCatching { svc.applyEffect(safe) }
        snapshot()
    }

    fun setQueue(queue: List<Song>) {
        val safeQueue = SongKey.dedupe(queue.toList())
        runCatching { service?.setList(ArrayList(safeQueue)) }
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
            val current = _state.value
            if (current.connected || current.playing) {
                _state.value = current.copy(connected = false, playing = false)
            }
            if (_progress.value != PlaybackProgress()) _progress.value = PlaybackProgress()
            return
        }
        val song = runCatching { svc.currentSong }.getOrNull()
        // service.getList() 返回内部可变队列的引用，这里必须快照，否则 UI 与 service
        // 共用同一个 List，点歌回传时会把自己清空。内容没变时复用上一份列表，避免每 400ms 都分配。
        val current = _state.value
        val rawQueue = runCatching { svc.list }.getOrNull()
        val queue = when {
            rawQueue == null -> current.queue
            current.queue.size == rawQueue.size && current.queue == rawQueue -> current.queue
            else -> rawQueue.toList()
        }
        val duration = runCatching { svc.realDuration }.getOrDefault(0)
            .let { if (it > 0) it else (song?.durationMs ?: 0L).toInt() }
        val next = PlaybackUiState(
            connected = true,
            song = song,
            queue = queue,
            index = runCatching { svc.index }.getOrDefault(-1),
            playing = runCatching { svc.isPlayRequested }.getOrDefault(false),
            loading = runCatching { svc.isLoading }.getOrDefault(false),
            durationMs = duration,
            mode = runCatching { svc.mode }.getOrDefault(MusicService.MODE_LIST),
            effectMode = runCatching { svc.effectMode }.getOrDefault(0),
        )
        // 进度不进入全局状态，否则播放中每 400ms 都会触发主界面、当前标签页和列表一起重组。
        if (next != current) _state.value = next
        val nextProgress = PlaybackProgress(
            positionMs = runCatching { svc.position }.getOrDefault(0),
            durationMs = duration,
            bufferPercent = runCatching { svc.bufferPercent }.getOrDefault(0),
        )
        if (nextProgress != _progress.value) _progress.value = nextProgress
    }
}
