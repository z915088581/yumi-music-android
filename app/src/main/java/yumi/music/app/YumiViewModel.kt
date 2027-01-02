package yumi.music.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import yumi.music.Api
import yumi.music.CloudAccount
import yumi.music.CloudAvatar
import yumi.music.CloudSession
import yumi.music.EffectPresets
import yumi.music.LatestRequest
import yumi.music.YLog
import yumi.music.MiyoDirectory
import yumi.music.MiyoSocialStore
import yumi.music.PlaylistImporter
import yumi.music.SongDownloadManager
import yumi.music.app.data.HomeFeed
import yumi.music.app.data.MusicRepository
import yumi.music.app.design.GlassStyle
import yumi.music.app.design.ThemeAccent
import yumi.music.app.design.themeAccentById
import yumi.music.app.data.PlaylistInfo
import yumi.music.app.data.TrashPlaylistInfo
import yumi.music.app.data.TrashSongInfo
import yumi.music.app.data.uid
import yumi.music.app.playback.PlayerController
import yumi.music.app.playback.PlaybackUiState
import yumi.music.model.ArtistItem
import yumi.music.model.CatalogItem
import yumi.music.model.Lyric
import yumi.music.model.MiyoUser
import yumi.music.model.Song
import yumi.music.store.LibraryScope
import yumi.music.store.PlaylistStore
import java.security.MessageDigest

/** 旧版资料里 avatar_<id> 可能是 int（资源下标），读成 String 会抛 ClassCastException。 */
private fun SharedPreferences.text(key: String): String =
    runCatching { getString(key, "") }.getOrNull().orEmpty()

enum class Tab { Listen, Search, Library, Studio }

data class HomeUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val feed: HomeFeed = HomeFeed(),
    val recent: List<Song> = emptyList(),
    val error: String? = null,
    val updatedAt: Long = 0L,
)

data class SearchUiState(
    val query: String = "",
    val sourceIndex: Int = 0,
    val results: List<Song> = emptyList(),
    /** 搜索结果里的歌手聚合（按名字去重，取首张封面） */
    val artists: List<ArtistItem> = emptyList(),
    /** 站内用户（MIYO 名片） */
    val users: List<MiyoUser> = emptyList(),
    val history: List<String> = emptyList(),
    val loading: Boolean = false,
    val searched: Boolean = false,
    val error: String? = null,
)

data class AccountUiState(
    val id: String = "",
    val nick: String = "",
    val phone: String = "",
    val avatar: String = "",
    val bio: String = "",
    val loggedIn: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
)

data class ImportPlaylistUiState(
    val busy: Boolean = false,
    val done: Boolean = false,
    val name: String = "",
    val count: Int = 0,
    val message: String? = null,
)

data class LibraryUiState(
    val favorites: List<Song> = emptyList(),
    val favoritesSort: Int = 0,
    val playlists: List<PlaylistInfo> = emptyList(),
    val recent: List<Song> = emptyList(),
    val trashCount: Int = 0,
) {
    fun isFavorite(song: Song?): Boolean =
        song != null && favorites.any { it.id == song.id }
}

data class TrashUiState(
    val playlists: List<TrashPlaylistInfo> = emptyList(),
    val songs: List<TrashSongInfo> = emptyList(),
) {
    val isEmpty: Boolean get() = playlists.isEmpty() && songs.isEmpty()
}

data class DownloadUiState(
    val songs: List<Song> = emptyList(),
    val progress: Map<String, Float> = emptyMap(),
    val failed: Set<String> = emptySet(),
    val dir: String = "",
    val totalBytes: Long = 0L,
) {
    fun isDownloaded(song: Song?): Boolean {
        if (song == null) return false
        return songs.any { it.source == song.source && it.playId() == song.playId() }
    }

    fun progressOf(song: Song?): Float {
        if (song == null) return -1f
        return progress["${song.source}:${song.playId()}"] ?: -1f
    }

    fun isFailed(song: Song?): Boolean {
        if (song == null) return false
        return failed.contains("${song.source}:${song.playId()}")
    }
}

data class CollectionDetail(
    val title: String,
    val label: String = "",
    val subtitle: String = "",
    val cover: String = "",
    val songs: List<Song> = emptyList(),
    val loading: Boolean = false,
    val localPlaylist: String? = null,
    val error: String? = null,
)

class YumiViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("yumi_modern", Context.MODE_PRIVATE)
    val repository = MusicRepository(app)
    val player = PlayerController(app)

    private val _tab = MutableStateFlow(Tab.Listen)
    val tab: StateFlow<Tab> = _tab.asStateFlow()

    private val _home = MutableStateFlow(HomeUiState(recent = repository.recentSongs()))
    val home: StateFlow<HomeUiState> = _home.asStateFlow()

    private val _search = MutableStateFlow(
        SearchUiState(sourceIndex = repository.sourceIndex, history = repository.searchHistory())
    )
    val search: StateFlow<SearchUiState> = _search.asStateFlow()

    private val _library = MutableStateFlow(LibraryUiState())
    val library: StateFlow<LibraryUiState> = _library.asStateFlow()

    private val downloadManager = SongDownloadManager.get(app)
    private val downloadActions = Mutex()
    private val downloadListener = SongDownloadManager.Listener {
        viewModelScope.launch(Dispatchers.Main) { refreshDownloads() }
    }
    private var downloadRefresh: Job? = null
    private var lastDownloadError: String? = null
    private var lastDownloadNotice: String? = null
    private val _downloads = MutableStateFlow(DownloadUiState())
    val downloads: StateFlow<DownloadUiState> = _downloads.asStateFlow()

    private val _account = MutableStateFlow(AccountUiState())
    val account: StateFlow<AccountUiState> = _account.asStateFlow()
    private var cloudSessionPwd = ""
    private val accountRequests = LatestRequest()
    private var libraryGeneration = 0L

    private val _importPlaylist = MutableStateFlow(ImportPlaylistUiState())
    val importPlaylist: StateFlow<ImportPlaylistUiState> = _importPlaylist.asStateFlow()

    private val detailRequests = LatestRequest()
    private val _detail = MutableStateFlow<CollectionDetail?>(null)
    val detail: StateFlow<CollectionDetail?> = _detail.asStateFlow()

    private val _showPlayer = MutableStateFlow(false)
    val showPlayer: StateFlow<Boolean> = _showPlayer.asStateFlow()

    private val _showQueue = MutableStateFlow(false)
    val showQueue: StateFlow<Boolean> = _showQueue.asStateFlow()

    private val _lyrics = MutableStateFlow<List<Lyric>>(emptyList())
    val lyrics: StateFlow<List<Lyric>> = _lyrics.asStateFlow()

    private val _darkTheme = MutableStateFlow(false)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _glassTheme = MutableStateFlow(true)
    val glassTheme: StateFlow<Boolean> = _glassTheme.asStateFlow()

    private val _glassStyle = MutableStateFlow(GlassStyle.Clear)
    val glassStyle: StateFlow<GlassStyle> = _glassStyle.asStateFlow()

    private val _themeAccent = MutableStateFlow(themeAccentById(prefs.getString("theme_accent", "moss")))
    val themeAccent: StateFlow<ThemeAccent> = _themeAccent.asStateFlow()

    private val _dockStyle = MutableStateFlow(DockStyle.fromId(prefs.getString("dock_style", "")))
    val dockStyle: StateFlow<DockStyle> = _dockStyle.asStateFlow()

    private val _showDockPicker = MutableStateFlow(false)
    val showDockPicker: StateFlow<Boolean> = _showDockPicker.asStateFlow()

    private val _locateTick = MutableStateFlow(0)
    val locateTick: StateFlow<Int> = _locateTick.asStateFlow()

    private val _showTrash = MutableStateFlow(false)
    val showTrash: StateFlow<Boolean> = _showTrash.asStateFlow()

    private val _trash = MutableStateFlow(TrashUiState())
    val trash: StateFlow<TrashUiState> = _trash.asStateFlow()

    private val _showGuide = MutableStateFlow(false)
    val showGuide: StateFlow<Boolean> = _showGuide.asStateFlow()

    private val _guideActions = MutableStateFlow<Set<String>>(emptySet())
    val guideActions: StateFlow<Set<String>> = _guideActions.asStateFlow()
    private var cloudSyncJob: Job? = null
    /** 云快照拉取/推送共用一把锁，避免前台轮询和上传同时改同一份快照。 */
    private val cloudOpMutex = Mutex()
    private var lastCloudSyncWarnAt = 0L
    private var lastCloudPullWarnAt = 0L
    private var lastCloudPwdWarnAt = 0L
    private var lastCloudPullRequestAt = 0L
    private var cloudBurstUntil = 0L
    /** 本机有尚未成功上传的改动：失败后由自动循环按退避重试，不依赖用户再次操作。 */
    private var cloudDirtyNeedsPush = false
    private var cloudPushRetryAt = 0L
    private var cloudPushBackoffMs = 2500L
    private var cloudPullFailCount = 0
    private var cloudPullBackoffUntil = 0L
    private var nextCloudPollAt = 0L
    private var homeAutoRefreshJob: Job? = null
    private var lastHomeRefreshAt = 0L
    @Volatile private var appInForeground = false
    private var cloudAutoJob: Job? = null
    private var cloudPullJob: Job? = null
    private var cloudAvatarJob: Job? = null
    private var pendingManualSync = false

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var searchJob: Job? = null
    private val socialReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == MiyoSocialStore.ACTION_SOCIAL_CHANGED) {
                scheduleCloudSync(300L)
            }
        }
    }
    private var socialReceiverRegistered = false
    private var searchSeq: Int = 0
    private var lyricJob: Job? = null
    private var lastRecordedKey: String? = null

    init {
        CloudAccount.attach(app)
        cloudSessionPwd = CloudSession.load(app)
        downloadManager.setListener(downloadListener)
        runCatching {
            val filter = IntentFilter(MiyoSocialStore.ACTION_SOCIAL_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(socialReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                app.registerReceiver(socialReceiver, filter)
            }
            socialReceiverRegistered = true
        }
        refreshDownloads()
        _account.value = readAccountState()
        _showGuide.value = prefs.getString("guide_seen", "") != appVersionName()
        player.start()
        refreshHome(initial = true)
        ensureHomeAutoRefresh()
        refreshLibrary()
        // v444：云同步默认自动——应用启动即启动自动拉取循环并立刻拉一次最新云端数据，
        // 不再依赖用户点击「立即同步」或等待 Activity 生命周期回调。
        cloudBurstUntil = System.currentTimeMillis() + 60_000L
        ensureCloudAutoLoop()
        pullCloudIfPossible()
        viewModelScope.launch {
            player.state
                .map { it.song?.uid() }
                .distinctUntilChanged()
                .collect { key ->
                    val song = player.state.value.song
                    if (song != null && key != null) {
                        if (key != lastRecordedKey) {
                            lastRecordedKey = key
                            repository.recordRecent(song)
                            _home.value = _home.value.copy(recent = repository.recentSongs())
                            _library.value = _library.value.copy(recent = repository.recentSongs())
                        }
                        loadLyrics(song)
                    }
                }
        }
    }

    // ---------------- 导航 ----------------

    fun selectTab(next: Tab) {
        _tab.value = next
        if (next == Tab.Listen) {
            val stale = System.currentTimeMillis() - lastHomeRefreshAt >= HOME_REFRESH_INTERVAL_MS
            if (stale && !_home.value.loading && !_home.value.refreshing) refreshHome()
        }
        if (next == Tab.Library) {
            refreshLibrary()
            if (!_account.value.busy) _account.value = readAccountState().copy(message = _account.value.message)
            cloudBurstUntil = System.currentTimeMillis() + 30_000L
            pullCloudIfPossible()
        }
    }

    fun clearAccountMessage() {
        if (_account.value.message != null) {
            _account.value = _account.value.copy(message = null)
        }
    }

    fun clearImportPlaylist() {
        if (!_importPlaylist.value.busy) {
            _importPlaylist.value = ImportPlaylistUiState()
        }
    }

    // ---------------- 底栏样式 / 定位 / 回收站 / 引导 ----------------

    fun setDockStyle(style: DockStyle) {
        _dockStyle.value = style
        prefs.edit().putString("dock_style", style.id).apply()
        _showDockPicker.value = false
        noteGuideAction("dock")
        _messages.tryEmit("底栏样式已切换为「${style.label}」")
    }

    fun noteGuideAction(action: String) {
        if (_guideActions.value.contains(action)) return
        _guideActions.value = _guideActions.value + action
    }

    fun openDockPicker() { _showDockPicker.value = true }
    fun closeDockPicker() { _showDockPicker.value = false }

    fun locateCurrent() { _locateTick.value = _locateTick.value + 1 }

    fun openTrash() {
        refreshTrash()
        // 回收站改为「我的」页内联标签，不再跳转整页/覆盖层
        _showTrash.value = false
        // 打开回收站先拉一次云端快照并合并，保证另一台设备的删除/找回记录能看到
        cloudBurstUntil = System.currentTimeMillis() + 30_000L
        pullCloudIfPossible()
    }

    fun closeTrash() { _showTrash.value = false }

    fun refreshTrash() {
        _trash.value = TrashUiState(
            playlists = repository.trashPlaylists(),
            songs = repository.trashSongs(),
        )
    }

    fun restoreTrashPlaylist(id: String) {
        val name = repository.restoreTrashPlaylist(id)
        refreshLibrary()
        refreshTrash()
        if (name.isNotBlank()) {
            _messages.tryEmit("已找回歌单「$name」")
            scheduleCloudSync()
        } else {
            _messages.tryEmit("找回失败，原歌单可能已存在")
        }
    }

    fun restoreTrashSong(id: String) {
        val msg = repository.restoreTrashSong(id)
        refreshLibrary()
        refreshTrash()
        if (msg != null) {
            _messages.tryEmit(msg)
            scheduleCloudSync()
        }
    }

    fun purgeTrashItem(id: String) {
        repository.purgeTrash(id)
        refreshLibrary()
        refreshTrash()
        scheduleCloudSync()
        _messages.tryEmit("已彻底删除")
    }

    fun emptyTrash() {
        repository.emptyTrash()
        refreshLibrary()
        refreshTrash()
        scheduleCloudSync()
        _messages.tryEmit("回收站已清空")
    }

    fun finishGuide() {
        prefs.edit().putString("guide_seen", appVersionName()).apply()
        _guideActions.value = emptySet()
        _showGuide.value = false
    }

    private fun appVersionName(): String = runCatching {
        val app = getApplication<Application>()
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    // ---------------- 云端多端同步 ----------------

    /** Activity 在前台/后台时通知 ViewModel；自动同步默认常开，后台降为低频拉取。 */
    fun setAppForeground(visible: Boolean) {
        val wasForeground = appInForeground
        appInForeground = visible
        if (visible) {
            cloudBurstUntil = System.currentTimeMillis() + 60_000L
            if (!wasForeground) {
                // 后台循环可能正睡在 30 秒间隔里：回到前台立即重启为 2 秒高频轮询。
                cloudAutoJob?.cancel()
                cloudAutoJob = null
            }
        }
        ensureCloudAutoLoop()
    }

    /** 回到前台或进入「我的」时立刻拉一次云端，并短时提高自动拉取频率。 */
    fun refreshCloudOnResume() {
        cloudBurstUntil = System.currentTimeMillis() + 60_000L
        ensureCloudAutoLoop()
        pullCloudIfPossible()
    }

    /**
     * 恢复旧版那种“本机改动上传 + 云端改动自动拉取”的双向同步：
     * 前台时定时只读拉云端，合并到本机；本机有云端没有的内容时自动补推。
     */
    private fun ensureCloudAutoLoop() {
        if (cloudAutoJob?.isActive == true) return
        cloudAutoJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                if (!_account.value.loggedIn || _account.value.id.isBlank()) continue
                if (cloudSessionPwd.isBlank()) {
                    warnCloudSessionInvalid(false)
                    continue
                }
                val now = System.currentTimeMillis()
                // 本机改动上传失败后自动退避重试，即使云端拉取也在失败（弱网/限流）也能补推。
                if (cloudDirtyNeedsPush && now >= cloudPushRetryAt &&
                    cloudSyncJob?.isActive != true && !cloudOpMutex.isLocked) {
                    scheduleCloudSync(0L)
                    continue
                }
                if (cloudOpMutex.isLocked || now < nextCloudPollAt) continue
                val interval = maxOf(cloudPollDelayMs(), cloudPullBackoffUntil - now)
                nextCloudPollAt = now + interval.coerceAtLeast(1_000L)
                performCloudPull(manual = false)
            }
        }
    }

    private fun cloudPollDelayMs(): Long {
        if (!appInForeground) return 30_000L
        return if (System.currentTimeMillis() < cloudBurstUntil) 2_000L else 6_000L
    }

    private fun warnCloudSessionInvalid(manual: Boolean) {
        val now = System.currentTimeMillis()
        if (!manual && now - lastCloudPwdWarnAt < 60_000L) return
        lastCloudPwdWarnAt = now
        _messages.tryEmit(
            if (manual) "云同步会话已失效，请退出云账号后重新登录"
            else "云同步未启用：登录会话已失效，请退出云账号后重新登录",
        )
    }

    /** 手动同步入口：立即拉取云端并补传本机新增内容。 */
    fun forceCloudSync() {
        val acct = _account.value
        if (!acct.loggedIn || acct.id.isBlank()) {
            _messages.tryEmit("请先登录云账号")
            return
        }
        if (cloudSessionPwd.isBlank()) {
            warnCloudSessionInvalid(true)
            return
        }
        cloudBurstUntil = System.currentTimeMillis() + 60_000L
        if (cloudPullJob?.isActive == true || cloudOpMutex.isLocked) {
            // 当前有拉取或推送在进行：不丢弃这次点击，当前操作结束后立刻再完整同步一次。
            pendingManualSync = true
            _messages.tryEmit("正在同步，当前完成后立即刷新…")
            return
        }
        cloudPullJob = viewModelScope.launch { performCloudPull(manual = true) }
    }

    private fun drainPendingManualSync() {
        if (!pendingManualSync) return
        pendingManualSync = false
        val acct = _account.value
        if (!acct.loggedIn || acct.id.isBlank() || cloudSessionPwd.isBlank()) return
        cloudBurstUntil = System.currentTimeMillis() + 60_000L
        viewModelScope.launch {
            delay(80L)
            cloudPullJob = viewModelScope.launch { performCloudPull(manual = true, waitForLock = true) }
        }
    }

    private fun pullCloudIfPossible() {
        val acct = _account.value
        val id = acct.id
        if (!acct.loggedIn || id.isBlank()) return
        // 头像走 YUMI 云备份的独立云资料通道，不等待主快照，也不依赖会话密码。
        syncCloudAvatar(id)
        if (cloudSessionPwd.isBlank()) {
            warnCloudSessionInvalid(false)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastCloudPullRequestAt < 900L) return
        lastCloudPullRequestAt = now
        if (cloudPullJob?.isActive == true) return
        cloudPullJob = viewModelScope.launch { performCloudPull(manual = false) }
    }

    private suspend fun performCloudPull(manual: Boolean, waitForLock: Boolean = false): Boolean {
        val acct = _account.value
        val id = acct.id
        if (!acct.loggedIn || id.isBlank()) return false
        val pwd = cloudSessionPwd
        if (pwd.isBlank()) {
            warnCloudSessionInvalid(manual)
            return false
        }
        if (waitForLock) {
            cloudOpMutex.lock()
        } else if (!cloudOpMutex.tryLock()) {
            if (manual) _messages.tryEmit("正在同步，请稍候…")
            return false
        }
        try {
            if (manual) _messages.tryEmit("正在同步云端数据…")
            val ctx = getApplication<Application>()
            // 拉取用只读 pull：不再走 login，避免登录设备绑定把整份旧 root 回写云端。
            val result = withContext(Dispatchers.IO) {
                runCatching { CloudAccount.pull(id, pwd) }.getOrNull()
            }
            if (!_account.value.loggedIn || _account.value.id != id) return false
            if (result == null || !result.isOk || result.account == null) {
                val now = System.currentTimeMillis()
                cloudPullFailCount++
                val shift = (cloudPullFailCount - 1).coerceIn(0, 4)
                val backoff = minOf(30_000L, 2_000L shl shift)
                cloudPullBackoffUntil = now + backoff
                if (manual || (result != null && now - lastCloudPullWarnAt > 20_000L)) {
                    lastCloudPullWarnAt = now
                    val msg = when (result?.status) {
                        CloudAccount.BAD_PASSWORD -> "拉取云端失败：密码校验未通过，请重新登录"
                        CloudAccount.NO_ACCOUNT -> "拉取云端失败：云端找不到这个账号"
                        else -> "拉取云端失败：云服务连接异常，稍后会自动重试"
                    }
                    _messages.tryEmit(msg)
                }
                return false
            }
            cloudPullFailCount = 0
            cloudPullBackoffUntil = 0L
            val generation = libraryGeneration
            val local = withContext(Dispatchers.IO) { ScopedLibraryData.read(ctx, id) }
            val merged = withContext(Dispatchers.IO) {
                CloudAccount.mergeSnapshots(local, result.account)
            }
            if (!_account.value.loggedIn || _account.value.id != id) return false
            if (generation != libraryGeneration) return false
            val changed = libraryContentChanged(local, merged)
            val needPushProfile = listOf("nick", "avatar", "phone", "bio", "region", "prefs").any {
                merged.optString(it, "") != result.account.optString(it, "")
            }
            // 本机有云端没有的收藏/歌单/最近播放（例如此前推送失败、或云端被旧快照覆盖）时，
            // 拉取合并后自动补推一次，把云端修复成最新并集，不能只合并到本机就结束。
            val needPushLibrary = !CloudAccount.sameFavContent(merged, result.account) ||
                !CloudAccount.sameRecentContent(merged, result.account) ||
                !CloudAccount.samePlaylistContent(merged, result.account)
            if (changed) {
                withContext(Dispatchers.IO) { ScopedLibraryData.apply(ctx, id, merged) }
                refreshLibrary()
                refreshTrash()
                if (_account.value.id == id) {
                    _account.value = readAccountState().copy(message = _account.value.message)
                }
            }
            if (manual) _messages.tryEmit(
                if (needPushProfile || needPushLibrary) "云端已合并，正在补传本机新增内容"
                else "云端同步完成",
            )
            // 上次云端写入失败（如头像上传时存储节点不可用）或云端快照落后时，拉到新入口后自动补推。
            if (needPushProfile || needPushLibrary) scheduleCloudSync(150L)
            return true
        } finally {
            cloudOpMutex.unlock()
            drainPendingManualSync()
        }
    }

    private fun libraryContentChanged(local: JSONObject, merged: JSONObject): Boolean {
        if (!CloudAccount.sameFavContent(local, merged) ||
            !CloudAccount.sameRecentContent(local, merged) ||
            !CloudAccount.samePlaylistContent(local, merged)) return true
        val keys = listOf("nick", "avatar", "phone", "bio", "region", "prefs", "trash", "social", "plCovers")
        return keys.any { local.optString(it, "") != merged.optString(it, "") }
    }

    /**
     * 头像专用云通道（YUMI 云备份的云头像）：独立于慢速 JSON 快照桶。
     * 登录后或回到前台时执行：云端有更新的头像就落到本机；本机有未上传的新头像就补传。
     */
    private fun syncCloudAvatar(id: String) {
        if (id.length != 8) return
        val generation = libraryGeneration
        cloudAvatarJob?.cancel()
        cloudAvatarJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            val snap = withContext(Dispatchers.IO) { runCatching { ScopedLibraryData.read(ctx, id) }.getOrNull() }
                ?: return@launch
            val localAvatar = snap.optString("avatar", "").trim()
            val synced = withContext(Dispatchers.IO) { CloudAvatar.syncedAvatar(ctx, id) }
            val hasSynced = withContext(Dispatchers.IO) { CloudAvatar.hasSynced(ctx, id) }
            val pulled = withContext(Dispatchers.IO) {
                runCatching { CloudAvatar.pull(ctx, id) }.getOrNull()
            }
            if (generation != libraryGeneration) return@launch
            val remote = pulled?.avatar?.trim().orEmpty()
            val exists = pulled != null && pulled.ok && pulled.exists
            when {
                !exists -> {
                    // 云端映射账号还没建立：首次升级后把本机头像上传建立云端头像。
                    if (localAvatar.isNotEmpty()) {
                        pushCloudAvatar(ctx, id, snap.optString("nick", ""), localAvatar)
                    } else {
                        withContext(Dispatchers.IO) { CloudAvatar.setSyncedAvatar(ctx, id, "") }
                    }
                }
                // 本机头像改过但还没上传成功：保留本机新头像并补传，避免被旧云头像覆盖。
                hasSynced && localAvatar != synced -> {
                    pushCloudAvatar(ctx, id, snap.optString("nick", ""), localAvatar)
                }
                remote.isNotEmpty() && remote != localAvatar -> {
                    applyCloudAvatar(ctx, id, snap, remote)
                }
                remote.isEmpty() && hasSynced && synced.isNotEmpty() && localAvatar == synced -> {
                    // 另一端把头像清空了。
                    applyCloudAvatar(ctx, id, snap, "")
                }
                remote.isEmpty() && localAvatar.isNotEmpty() -> {
                    // 云端还没有头像：把本机头像上传。
                    pushCloudAvatar(ctx, id, snap.optString("nick", ""), localAvatar)
                }
                else -> {
                    withContext(Dispatchers.IO) { CloudAvatar.setSyncedAvatar(ctx, id, remote) }
                }
            }
        }
    }

    private suspend fun applyCloudAvatar(
        ctx: Application,
        id: String,
        snap: JSONObject,
        avatar: String,
    ) {
        val changed = withContext(Dispatchers.IO) {
            val current = runCatching { ScopedLibraryData.read(ctx, id).optString("avatar", "") }.getOrDefault("")
            if (current == avatar) {
                CloudAvatar.setSyncedAvatar(ctx, id, avatar)
                false
            } else {
                LibraryScope.saveProfile(
                    ctx,
                    id,
                    snap.optString("nick", ""),
                    avatar,
                    snap.optString("bio", ""),
                    snap.optString("phone", ""),
                )
                CloudAvatar.setSyncedAvatar(ctx, id, avatar)
                true
            }
        }
        if (changed && _account.value.id == id) {
            _account.value = readAccountState().copy(message = _account.value.message)
        }
    }

    private suspend fun pushCloudAvatar(
        ctx: Application,
        id: String,
        nick: String,
        avatar: String,
    ): Boolean {
        val value = avatar.trim()
        val r = withContext(Dispatchers.IO) {
            runCatching { CloudAvatar.push(ctx, id, nick, value) }.getOrNull()
        }
        if (r != null && r.ok) {
            withContext(Dispatchers.IO) { CloudAvatar.setSyncedAvatar(ctx, id, value) }
            return true
        }
        return false
    }

    /**
     * 本机改动后延迟合并推送：收藏、歌单、导入歌单、回收站全部走同一套云快照。
     * 推送前 CloudAccount.push 会先与云端并集，不会覆盖另一台设备的新改动。
     */
    private fun scheduleCloudSync(delayMs: Long = 250L) {
        val acct = _account.value
        if (!acct.loggedIn || acct.id.isBlank()) return
        if (cloudSessionPwd.isBlank()) {
            warnCloudSessionInvalid(false)
            return
        }
        val id = acct.id
        val pwd = cloudSessionPwd
        val generation = libraryGeneration
        cloudDirtyNeedsPush = true
        cloudPushRetryAt = System.currentTimeMillis() + maxOf(delayMs, 1_500L)
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch {
            delay(delayMs)
            val ctx = getApplication<Application>()
            val preSnap = withContext(Dispatchers.IO) {
                runCatching { ScopedLibraryData.read(ctx, id) }.getOrNull()
            } ?: return@launch
            // 头像上传失败后，后续同步时自动补传（包含清空头像）。
            val localAvatar = preSnap.optString("avatar", "").trim()
            val hasSynced = withContext(Dispatchers.IO) { CloudAvatar.hasSynced(ctx, id) }
            val synced = withContext(Dispatchers.IO) { CloudAvatar.syncedAvatar(ctx, id) }
            if (hasSynced && localAvatar != synced) {
                launch { pushCloudAvatar(ctx, id, preSnap.optString("nick", ""), localAvatar) }
            }
            val result = withContext(Dispatchers.IO) {
                // 与前台自动拉取共用一把锁，避免拉取和上传同时改同一份云端快照；
                // 推送前重新读一次本机快照，保证刚发生的收藏/歌单改动也被带上。
                cloudOpMutex.withLock {
                    val snapshot = runCatching { ScopedLibraryData.read(ctx, id) }.getOrNull()
                        ?: return@withLock null
                    runCatching { CloudAccount.push(id, pwd, snapshot, true, true, true) }.getOrNull()
                }
            }
            if (generation != libraryGeneration) return@launch
            if (result != null && result.isOk && result.account != null) {
                cloudDirtyNeedsPush = false
                cloudPushRetryAt = 0L
                cloudPushBackoffMs = 2500L
                if (_account.value.loggedIn && _account.value.id == id) {
                    withContext(Dispatchers.IO) { ScopedLibraryData.apply(ctx, id, result.account) }
                    refreshLibrary()
                    refreshTrash()
                    if (_account.value.id == id) {
                        _account.value = readAccountState().copy(message = _account.value.message)
                    }
                }
            } else {
                val now = System.currentTimeMillis()
                cloudPushRetryAt = now + cloudPushBackoffMs
                cloudPushBackoffMs = minOf(30_000L, cloudPushBackoffMs * 2)
                if (result == null) {
                    YLog.log("cloud push exception, retry in " + (cloudPushRetryAt - now) + "ms")
                } else if (now - lastCloudSyncWarnAt > 20000L) {
                    lastCloudSyncWarnAt = now
                    val msg = when (result.status) {
                        CloudAccount.BAD_PASSWORD -> "云同步失败：账号密码校验未通过，请重新登录"
                        CloudAccount.NO_ACCOUNT -> "云同步失败：云端找不到这个账号"
                        else -> "收藏同步失败：云端暂时不可用，稍后会自动重试"
                    }
                    _messages.tryEmit(msg)
                }
            }
            drainPendingManualSync()
        }
    }

    /**
     * 从网易云 / QQ / 酷我链接或「歌名 - 歌手」文本清单导入歌单。
     * PlaylistImporter 内部不设曲目上限，批量落库也只写一次 SharedPreferences。
     */
    fun importPlaylistFrom(input: String) {
        if (_importPlaylist.value.busy) return
        val raw = input.trim()
        if (raw.isEmpty()) {
            _importPlaylist.value = ImportPlaylistUiState(message = "先粘贴歌单链接或歌曲清单")
            return
        }
        // Capture the store, not a mutable repository that may be rebound during network I/O.
        val importGeneration = libraryGeneration
        val target = PlaylistStore(getApplication<Application>())
        _importPlaylist.value = ImportPlaylistUiState(
            busy = true,
            message = "正在解析并匹配曲目，歌单越大耗时越长…",
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { PlaylistImporter.importFrom(raw) }.getOrElse {
                    PlaylistImporter.Result().also { r ->
                        r.ok = false
                        r.message = "导入失败：${it.message ?: it.javaClass.simpleName}"
                    }
                }
            }
            if (importGeneration != libraryGeneration) return@launch
            if (!result.ok || result.songs.isEmpty()) {
                _importPlaylist.value = ImportPlaylistUiState(
                    message = result.message.ifBlank { "没有解析到可播放歌曲" },
                )
                return@launch
            }
            val created = withContext(Dispatchers.IO) {
                val base = result.name.trim().ifBlank { "导入歌单" }
                val names = runCatching { target.names().toSet() }
                    .getOrDefault(emptySet())
                var name = base
                var n = 2
                while (name in names && n < 30) {
                    name = "$base · $n"
                    n++
                }
                if (name in names) name = "$base · ${System.currentTimeMillis() % 10000}"
                val ok = target.add(name)
                val added = if (ok) target.addSongs(name, result.songs) else 0
                Triple(if (ok) name else "", added, result.songs.size)
            }
            if (importGeneration != libraryGeneration) return@launch
            val (name, added, matched) = created
            refreshLibrary()
            if (name.isBlank()) {
                _importPlaylist.value = ImportPlaylistUiState(message = "歌单创建失败，请重试")
                return@launch
            }
            val detail = if (added < matched) {
                "已导入 $added 首，跳过 ${matched - added} 首重复曲目"
            } else {
                "已导入 $added 首"
            }
            _importPlaylist.value = ImportPlaylistUiState(
                done = true,
                name = name,
                count = added,
                message = "「$name」$detail"
                    + (result.message.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
            )
            _messages.tryEmit("歌单「$name」已导入 · $added 首")
            scheduleCloudSync()
        }
    }

    private fun saveLocalProfile(
        id: String,
        nick: String,
        avatar: String,
        bio: String,
        phone: String,
    ) {
        LibraryScope.saveProfile(getApplication<Application>(), id, nick, avatar, bio, phone)
    }

    private fun readAccountState(): AccountUiState {
        val ctx = getApplication<Application>()
        val sp = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
        val id = LibraryScope.active(ctx)
        if (id.isEmpty()) return AccountUiState()
        val acct = ctx.getSharedPreferences("yumi_acct_$id", Context.MODE_PRIVATE)
        val nick = sp.text("nick_$id")
            .ifBlank { sp.text("nick") }
            .ifBlank { acct.text("nick") }
            .ifBlank { id }
        val phone = acct.text("phone")
        val avatar = sp.text("avatar_$id").ifBlank { acct.text("avatar") }
        val bio = acct.text("bio")
        return AccountUiState(
            id = id,
            nick = nick,
            phone = phone,
            avatar = avatar,
            bio = bio,
            loggedIn = true,
        )
    }

    /** 登录 v437 同一个云账号：账号桶与旧版完全一致，登后把云端快照并回本机。 */
    fun loginCloud(identifier: String, password: String) {
        if (_account.value.busy) return
        val raw = identifier.trim()
        if (raw.length != 8 && raw.length != 11) {
            _account.value = _account.value.copy(message = "请输入 8 位云账号 ID 或 11 位手机号")
            return
        }
        if (password.isBlank()) {
            _account.value = _account.value.copy(message = "请输入密码")
            return
        }
        val request = accountRequests.begin()
        _account.value = _account.value.copy(busy = true, message = null)
        val pwd = password
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                runCatching { CloudAccount.login(ctx, raw, pwd) }.getOrElse {
                    CloudAccount.Result().also { r ->
                        r.status = CloudAccount.NETWORK
                        r.message = it.message ?: "云服务连接失败"
                    }
                }
            }
            if (!request.isCurrent) return@launch
            if (!result.isOk) {
                _account.value = _account.value.copy(
                    busy = false,
                    message = result.message.ifBlank { "登录失败，请稍后再试" },
                )
                return@launch
            }
            if (!commitCloudSession(ctx, result, pwd, request)) return@launch
            _account.value = readAccountState().copy(message = result.message)
            scheduleCloudSync(1200L)
            _messages.tryEmit("登录成功 · ${result.nick.ifBlank { result.id }}")
        }
    }

    /** 注册云账号，成功后直接登录并显示 8 位 ID。 */
    fun registerCloud(nick: String, password: String) {
        if (_account.value.busy) return
        val n = nick.trim()
        if (n.isEmpty()) {
            _account.value = _account.value.copy(message = "请输入昵称")
            return
        }
        if (password.length < 6) {
            _account.value = _account.value.copy(message = "密码至少 6 位")
            return
        }
        val request = accountRequests.begin()
        _account.value = _account.value.copy(busy = true, message = null)
        val pwd = password
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            // Registration starts with an empty library. Guest content stays on this device.
            val local = JSONObject()
            val result = withContext(Dispatchers.IO) {
                runCatching { CloudAccount.register(ctx, n, pwd, local) }.getOrElse {
                    CloudAccount.Result().also { r ->
                        r.status = CloudAccount.NETWORK
                        r.message = it.message ?: "云服务连接失败"
                    }
                }
            }
            if (!request.isCurrent) return@launch
            if (!result.isOk) {
                _account.value = _account.value.copy(
                    busy = false,
                    message = result.message.ifBlank { "注册失败，请稍后再试" },
                )
                return@launch
            }
            if (!commitCloudSession(ctx, result, pwd, request)) return@launch
            _account.value = readAccountState().copy(message = result.message)
            scheduleCloudSync(1200L)
            _messages.tryEmit("云账号已创建 · ID ${result.id}")
        }
    }

    /** 修改昵称/头像/手机号/密码；oldPwd 必填，newPwd 为空表示只改资料。 */
    fun updateCloudProfile(
        nick: String,
        avatar: String,
        bio: String,
        phone: String,
        oldPwd: String,
        newPwd: String,
        confirmPwd: String,
    ) {
        if (_account.value.busy) return
        val id = _account.value.id
        if (!_account.value.loggedIn || id.isBlank()) {
            _account.value = _account.value.copy(message = "请先登录云账号")
            return
        }
        val n = nick.trim()
        if (n.isEmpty()) {
            _account.value = _account.value.copy(message = "昵称不能为空")
            return
        }
        val pwdForDecrypt = oldPwd.ifBlank { cloudSessionPwd }
        val wantsPwdChange = newPwd.isNotBlank()
        if (wantsPwdChange && pwdForDecrypt.isBlank()) {
            _account.value = _account.value.copy(message = "修改密码需要先填当前密码")
            return
        }
        if (wantsPwdChange) {
            if (newPwd.length < 6) {
                _account.value = _account.value.copy(message = "新密码至少 6 位")
                return
            }
            if (newPwd != confirmPwd) {
                _account.value = _account.value.copy(message = "两次输入的新密码不一致")
                return
            }
        }
        val p = phone.trim()
        if (p.isNotEmpty() && p.length != 11) {
            _account.value = _account.value.copy(message = "手机号应为 11 位")
            return
        }
        val request = accountRequests.begin()
        val newPwdOrEmpty = newPwd.trim()
        val avatarValue = avatar.trim()
        val bioValue = bio.trim()

        // 只改昵称/头像/简介/手机号：先落本机并立即结束等待，云端同步放到后台完成。
        if (!wantsPwdChange) {
            saveLocalProfile(id, n, avatarValue, bioValue, p)
            _account.value = readAccountState().copy(
                busy = false,
                message = if (pwdForDecrypt.isBlank()) "个人资料已保存" else "已保存，正在同步到云端",
            )
            _messages.tryEmit("个人资料已保存")
            if (pwdForDecrypt.isBlank()) return
            // 头像走 YUMI 云备份的云资料通道：改动后立即上传，不等慢速 JSON 桶。
            viewModelScope.launch {
                val ctx = getApplication<Application>()
                val avatarSynced = pushCloudAvatar(ctx, id, n, avatarValue)
                if (avatarSynced && request.isCurrent && _account.value.id == id && !_account.value.busy) {
                    _account.value = readAccountState().copy(message = "头像已同步到云端")
                }
            }
            viewModelScope.launch {
                val ctx = getApplication<Application>()
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        CloudAccount.updateProfile(
                            id,
                            pwdForDecrypt,
                            "",
                            n,
                            avatarValue,
                            p,
                            bioValue,
                        )
                    }.getOrElse {
                        CloudAccount.Result().also { r ->
                            r.status = CloudAccount.NETWORK
                            r.message = it.message ?: "云服务连接失败"
                        }
                    }
                }
                if (!request.isCurrent) return@launch
                if (result.isOk) {
                    cloudSessionPwd = pwdForDecrypt
                    CloudSession.save(ctx, pwdForDecrypt)
                    ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).edit()
                        .putString("pwd", sha256(pwdForDecrypt)).apply()
                    if (_account.value.id == id) {
                        _account.value = readAccountState().copy(
                            message = if (_account.value.busy) _account.value.message else "个人资料已同步",
                        )
                    }
                } else if (_account.value.id == id) {
                    val failed = result.status == CloudAccount.BAD_PASSWORD
                    val avatarSynced = ctx.getSharedPreferences("yumi_cloud_avatar", Context.MODE_PRIVATE)
                        .getString("synced_avatar_$id", null) == avatarValue
                    _account.value = readAccountState().copy(
                        message = if (failed) "当前密码不正确，资料已保存到本机"
                        else if (avatarSynced) "个人资料已保存，头像已同步到云端"
                        else "已保存到本机，云端同步稍后自动重试",
                    )
                    // 云端暂不可用时延迟补推，不阻塞资料保存。
                    scheduleCloudSync(3000L)
                }
            }
            return
        }

        // 改密码必须等云端确认成功，避免旧密码已失效但本机以为改成功。
        _account.value = _account.value.copy(busy = true, message = null)
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    CloudAccount.updateProfile(
                        id,
                        pwdForDecrypt,
                        newPwdOrEmpty,
                        n,
                        avatarValue,
                        p,
                        bioValue,
                    )
                }.getOrElse {
                    CloudAccount.Result().also { r ->
                        r.status = CloudAccount.NETWORK
                        r.message = it.message ?: "云服务连接失败"
                    }
                }
            }
            if (!request.isCurrent) return@launch
            if (!result.isOk) {
                _account.value = readAccountState().copy(
                    busy = false,
                    message = "修改密码失败：" + result.message.ifBlank { "请稍后重试" },
                )
                return@launch
            }
            val pwd = newPwdOrEmpty.ifEmpty { pwdForDecrypt }
            cloudSessionPwd = pwd
            CloudSession.save(ctx, pwd)
            saveLocalProfile(id, n, avatarValue, bioValue, result.account?.optString("phone") ?: p)
            ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).edit()
                .putString("pwd", sha256(pwd)).apply()
            _account.value = readAccountState().copy(message = "资料与密码已更新")
            _messages.tryEmit("资料与密码已更新")
            // 密码变化后映射账号的派生密码也会变化，后台用新密码重设云头像通道并同步头像。
            viewModelScope.launch { pushCloudAvatar(ctx, id, n, avatarValue) }
        }
    }

    /** 登录过的设备找回账号：用本机快照重加密，旧密码立刻失效，收藏/歌单不丢。 */
    @Suppress("UNUSED_PARAMETER")
    fun recoverCloud(idRaw: String, newPwd: String, confirmPwd: String) {
        _account.value = _account.value.copy(
            busy = false, message = "为保护云端歌单，暂不支持从本地快照重置密码",
        )
    }

    private suspend fun commitCloudSession(
        ctx: Application,
        result: CloudAccount.Result,
        pwd: String,
        request: LatestRequest.Ticket,
    ): Boolean {
        val id = result.id
        val remote = result.account
        if (!id.matches(Regex("[0-9]{8}")) || remote == null || remote.optString("id") != id) {
            _account.value = _account.value.copy(busy = false, message = "账号快照不匹配，已停止合并")
            return false
        }
        // Only merge this account’s local library; don't automatically write it back to the server.
        val merged = withContext(Dispatchers.IO) {
            CloudAccount.mergeSnapshots(ScopedLibraryData.read(ctx, id), remote)
        }
        if (!request.isCurrent) return false
        ScopedLibraryData.apply(ctx, id, merged)
        val nick = result.nick.ifBlank { id }
        val profileTs = merged.optLong("profileUpdated", remote.optLong("updated", 0L))
        ctx.getSharedPreferences("yumi_acct_$id", Context.MODE_PRIVATE).edit()
            .putString("nick", nick)
            .putString("avatar", merged.optString("avatar"))
            .putString("phone", merged.optString("phone"))
            .putString("bio", merged.optString("bio"))
            .putLong("profile_updated", profileTs)
            .putString("profile_times", merged.optString("profileTimes", ""))
            .apply()
        LibraryScope.editSession(ctx)
            .putString("user", id)
            .putString("cloud_user", id)
            .putBoolean("logged_in", true)
            .putString("nick", nick)
            .putString("nick_$id", nick)
            .putString("avatar_$id", merged.optString("avatar"))
            .putLong("profile_updated_$id", profileTs)
            .putString("profile_times_$id", merged.optString("profileTimes", ""))
            .remove("phone").remove("bio")
            .putString("pwd", sha256(pwd))
            .apply()
        cloudSessionPwd = pwd
        CloudSession.save(ctx, pwd)
        switchLibrary()
        // 登录完成立即从 YUMI 云备份云头像通道拉取头像（不依赖慢速快照桶）。
        syncCloudAvatar(id)
        scheduleCloudSync(1500L)
        return true
    }

    private fun switchLibrary() {
        libraryGeneration++
        repository.rebindLibrary()
        searchJob?.cancel()
        searchSeq++
        _search.value = SearchUiState(sourceIndex = repository.sourceIndex, history = repository.searchHistory())
        _importPlaylist.value = ImportPlaylistUiState()
        closeDetail()
        refreshLibrary()
        _home.value = _home.value.copy(recent = repository.recentSongs())
    }

    private fun sha256(value: String): String {
        return runCatching {
            val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            bytes.joinToString("") { String.format("%02x", it) }
        }.getOrDefault(value)
    }

    fun logoutCloud() {
        accountRequests.cancel()
        cloudSessionPwd = ""
        cloudSyncJob?.cancel()
        cloudPullJob?.cancel()
        cloudAvatarJob?.cancel()
        val ctx = getApplication<Application>()
        LibraryScope.logout(ctx)
        switchLibrary()
        _account.value = AccountUiState()
        _messages.tryEmit("已退出登录，已切回本机访客音乐库")
    }

    fun openPlayer() {
        _showPlayer.value = true
    }

    fun closePlayer() {
        _showPlayer.value = false
    }

    fun toggleQueue(show: Boolean = !_showQueue.value) {
        _showQueue.value = show
    }

    fun openDetail(detail: CollectionDetail) {
        detailRequests.cancel()
        _detail.value = detail
    }

    /** 从搜索结果的歌手分组进入歌手页：复用详情页，只换头图、标题和曲目。 */
    fun openArtist(name: String, songs: List<Song>, cover: String) {
        if (name.isBlank() || songs.isEmpty()) return
        openDetail(CollectionDetail(
            title = name,
            label = "Artist",
            subtitle = "歌手 · ${songs.size} 首",
            cover = cover,
            songs = songs,
        ))
    }

    fun openLocalPlaylist(name: String) {
        val songs = repository.playlistSongs(name)
        openDetail(CollectionDetail(
            title = name,
            subtitle = "我的歌单",
            cover = songs.firstOrNull()?.picUrl.orEmpty(),
            songs = songs,
            localPlaylist = name,
        ))
    }

    fun openRemotePlaylist(item: CatalogItem) {
        val request = detailRequests.begin()
        val pending = CollectionDetail(
            title = item.name ?: "歌单",
            subtitle = item.desc ?: "",
            cover = item.picUrl ?: "",
            loading = true,
        )
        _detail.value = pending
        viewModelScope.launch {
            val songs = repository.loadPlaylistSongs(item.id)
            if (!request.isCurrent) return@launch
            _detail.value = pending.copy(
                songs = songs,
                loading = false,
                error = if (songs.isEmpty()) "这个歌单暂时无法加载" else null,
            )
        }
    }

    fun closeDetail() {
        detailRequests.cancel()
        _detail.value = null
    }

    // ---------------- 首页 ----------------

    fun refreshHome(initial: Boolean = false) {
        // 初始状态 loading=true，首次加载必须放行；只有真正进行中的刷新才跳过。
        if (initial) {
            if (_home.value.refreshing) return
        } else if (_home.value.loading || _home.value.refreshing) return
        val current = _home.value
        lastHomeRefreshAt = System.currentTimeMillis()
        _home.value = if (initial) current.copy(loading = true, error = null)
        else current.copy(refreshing = true, error = null)
        viewModelScope.launch {
            val feed = runCatching { repository.loadHome() }
            feed.onSuccess {
                _home.value = _home.value.copy(
                    loading = false,
                    refreshing = false,
                    feed = it,
                    recent = repository.recentSongs(),
                    error = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }.onFailure {
                _home.value = _home.value.copy(
                    loading = false,
                    refreshing = false,
                    recent = repository.recentSongs(),
                    error = "网络没有回应，稍后再试一次",
                )
            }
        }
    }

    /** 聆听页每 5 分钟自动拉取最新热歌与热门歌单，不再只加载一次。 */
    private fun ensureHomeAutoRefresh() {
        if (homeAutoRefreshJob?.isActive == true) return
        homeAutoRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(60_000L)
                if (!appInForeground) continue
                if (_tab.value != Tab.Listen) continue
                if (System.currentTimeMillis() - lastHomeRefreshAt < HOME_REFRESH_INTERVAL_MS) continue
                if (_home.value.loading || _home.value.refreshing) continue
                refreshHome()
            }
        }
    }

    // ---------------- 搜索 ----------------

    fun onQueryChange(value: String) {
        _search.value = _search.value.copy(query = value, error = null)
        scheduleSearch()
    }

    fun submitSearch() {
        val kw = _search.value.query.trim()
        if (kw.isEmpty()) return
        repository.addSearchHistory(kw)
        _search.value = _search.value.copy(history = repository.searchHistory())
        runSearch(kw)
    }

    fun tapHistory(keyword: String) {
        _search.value = _search.value.copy(query = keyword)
        submitSearch()
    }

    fun clearHistory() {
        repository.clearSearchHistory()
        _search.value = _search.value.copy(history = emptyList())
    }

    fun selectSource(index: Int) {
        repository.sourceIndex = index
        _search.value = _search.value.copy(sourceIndex = index)
        val kw = _search.value.query.trim()
        if (kw.isNotEmpty()) runSearch(kw)
    }

    private fun scheduleSearch() {
        searchJob?.cancel()
        searchSeq++
        val kw = _search.value.query.trim()
        if (kw.isEmpty()) {
            _search.value = _search.value.copy(results = emptyList(), searched = false, loading = false)
            return
        }
        searchJob = viewModelScope.launch {
            delay(420)
            runSearch(kw)
        }
    }

    private fun runSearch(keyword: String) {
        searchJob?.cancel()
        _search.value = _search.value.copy(
            loading = true,
            error = null,
            artists = emptyList(),
            users = emptyList(),
        )
        val seq = ++searchSeq
        searchJob = viewModelScope.launch {
            // 歌手 / 用户两条线并行拉，任一条失败都不影响歌曲结果
            val extra = async(Dispatchers.IO) {
                val artists = runCatching { Api.searchArtists(keyword) }.getOrDefault(emptyList())
                val users = runCatching {
                    MiyoDirectory.search(getApplication(), _account.value.id, keyword)
                }.getOrDefault(emptyList())
                artists to users
            }
            runCatching { repository.search(keyword) }
                .onSuccess { songs ->
                    if (seq != searchSeq || _search.value.query.trim() != keyword) return@onSuccess
                    val (artists, users) = runCatching { extra.await() }
                        .getOrDefault(emptyList<ArtistItem>() to emptyList<MiyoUser>())
                    _search.value = _search.value.copy(
                        loading = false,
                        searched = true,
                        results = songs,
                        artists = artists.ifEmpty { aggregateArtists(songs) },
                        users = users,
                        error = null,
                    )
                }
                .onFailure { cause ->
                    // 输入新关键词会取消上一次搜索，取消异常不是“搜索错误”。
                    // 旧任务失败时若查询已变，也不能把新搜索覆盖成错误页。
                    if (cause is kotlinx.coroutines.CancellationException) return@onFailure
                    if (seq != searchSeq || _search.value.query.trim() != keyword) return@onFailure
                    _search.value = _search.value.copy(
                        loading = false,
                        searched = true,
                        results = emptyList(),
                        artists = emptyList(),
                        users = emptyList(),
                        error = "搜索失败，检查网络或换个关键词",
                    )
                }
        }
    }

    /** 接口没给到歌手时，用结果里的 artist 字段兜底聚合，保证标签页不空。 */
    private fun aggregateArtists(songs: List<Song>): List<ArtistItem> {
        val map = LinkedHashMap<String, MutableList<Song>>()
        songs.forEach { song ->
            val name = song.artist.substringBefore('/').substringBefore('、').trim()
            if (name.isEmpty()) return@forEach
            map.getOrPut(name) { mutableListOf() }.add(song)
        }
        return map.map { (name, list) ->
            ArtistItem(0L, name, list.first().picUrl, 0, list.size)
        }
    }

    // ---------------- 下载 ----------------

    // 读取、复核、删除均涉及文件或 MediaStore，不能在主线程逐首查询。
    private fun refreshDownloads() {
        downloadRefresh?.cancel()
        downloadRefresh = viewModelScope.launch {
            _downloads.value = withContext(Dispatchers.IO) {
                DownloadUiState(
                    songs = downloadManager.list(),
                    progress = downloadManager.progressSnapshot(),
                    failed = downloadManager.failedSnapshot(),
                    dir = downloadManager.dirPath(),
                    totalBytes = downloadManager.totalBytes(),
                )
            }
            val err = downloadManager.lastError()
            if (err != null && err != lastDownloadError) _messages.tryEmit("下载失败 · $err")
            lastDownloadError = err
            val notice = downloadManager.lastNotice()
            if (notice != null && notice != lastDownloadNotice) _messages.tryEmit(notice)
            lastDownloadNotice = notice
        }
    }

    // 保持点击顺序：批量入队后点清空，不应在清空完成后才入队剩余歌曲。
    private suspend fun <T> changeDownloads(action: () -> T): T = downloadActions.withLock {
        withContext(Dispatchers.IO) { action() }
    }

    fun downloadSong(song: Song) = downloadSongs(listOf(song))

    fun downloadSongs(list: List<Song>) {
        if (list.isEmpty()) return
        val songs = list.toList()
        viewModelScope.launch {
            val results = changeDownloads {
                songs.map { downloadManager.download(it) }
            }
            val added = results.count { it == SongDownloadManager.Result.QUEUED }
            when {
                added > 0 -> _messages.tryEmit("已加入下载 · $added 首")
                SongDownloadManager.Result.ERROR in results -> lastDownloadError = null
                SongDownloadManager.Result.ACTIVE in results -> _messages.tryEmit("正在下载中")
                else -> _messages.tryEmit("已下载过了")
            }
            refreshDownloads()
        }
    }

    fun deleteDownload(song: Song) {
        viewModelScope.launch {
            val error = changeDownloads { downloadManager.delete(song) }
            refreshDownloads()
            _messages.tryEmit(error ?: "已删除下载 · ${song.name}")
        }
    }

    fun clearDownloads() {
        viewModelScope.launch {
            val error = changeDownloads { downloadManager.deleteAll() }
            refreshDownloads()
            _messages.tryEmit(error ?: "已清空下载")
        }
    }

    // ---------------- 收藏 / 歌单 ----------------

    fun refreshLibrary() {
        _library.value = LibraryUiState(
            favorites = repository.favorites(),
            favoritesSort = repository.favoritesSortMode(),
            playlists = repository.playlists(),
            recent = repository.recentSongs(),
            trashCount = repository.trashCount(),
        )
        refreshTrash()
    }

    fun toggleFavorite(song: Song) {
        val added = repository.toggleFavorite(song)
        refreshLibrary()
        scheduleCloudSync()
        _messages.tryEmit(if (added) "已收藏 · ${song.name}" else "已取消收藏")
    }

    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        if (repository.createPlaylist(trimmed)) {
            refreshLibrary()
            scheduleCloudSync()
            _messages.tryEmit("歌单「$trimmed」已创建")
        } else {
            _messages.tryEmit("歌单已存在")
        }
    }

    fun addToPlaylist(playlist: String, song: Song) {
        val ok = repository.addToPlaylist(playlist, song)
        refreshLibrary()
        if (ok) scheduleCloudSync()
        _messages.tryEmit(if (ok) "已加入「$playlist」" else "「$playlist」里已经有这首歌")
    }

    fun setFavoritesSort(mode: Int) {
        repository.setFavoritesSort(mode)
        refreshLibrary()
        _messages.tryEmit(
            when (mode) {
                1 -> "收藏排序：最早收藏"
                2 -> "收藏排序：手动排序"
                3 -> "收藏排序：按歌名"
                4 -> "收藏排序：按歌手"
                else -> "收藏排序：最新收藏"
            }
        )
    }

    fun moveFavorite(from: Int, to: Int) {
        repository.moveFavorite(from, to)
        refreshLibrary()
        scheduleCloudSync()
    }

    fun removeFavorites(songs: List<Song>) {
        if (songs.isEmpty()) return
        repository.removeFavorites(songs)
        refreshLibrary()
        scheduleCloudSync()
        _messages.tryEmit("已取消收藏 ${songs.size} 首")
    }

    fun addFavorites(songs: List<Song>) {
        if (songs.isEmpty()) return
        val added = repository.addFavorites(songs)
        refreshLibrary()
        if (added > 0) scheduleCloudSync()
        _messages.tryEmit(if (added > 0) "已收藏 $added 首" else "选中的歌曲都已经在收藏里")
    }

    fun addSongsToPlaylist(name: String, songs: List<Song>) {
        if (name.isBlank() || songs.isEmpty()) return
        val added = repository.addSongsToPlaylist(name, songs)
        refreshLibrary()
        if (added > 0) scheduleCloudSync()
        _messages.tryEmit(
            if (added > 0) "已加入「$name」$added 首" else "「$name」里已经有这些歌了"
        )
    }

    fun movePlaylistSong(playlist: String, from: Int, to: Int) {
        repository.movePlaylistSong(playlist, from, to)
        refreshLibrary()
        _detail.value = _detail.value?.let {
            if (it.localPlaylist == playlist) it.copy(songs = repository.playlistSongs(playlist)) else it
        }
        scheduleCloudSync()
    }

    fun sortPlaylistSongs(playlist: String, mode: Int) {
        if (!repository.sortPlaylistSongs(playlist, mode)) return
        refreshLibrary()
        _detail.value = _detail.value?.let {
            if (it.localPlaylist == playlist) it.copy(songs = repository.playlistSongs(playlist)) else it
        }
        scheduleCloudSync()
        _messages.tryEmit(
            "歌单排序：" + when (mode) {
                1 -> "按歌名"
                2 -> "按歌手"
                3 -> "最新添加"
                4 -> "最早添加"
                else -> "已重排"
            }
        )
    }

    fun removeSongsFromPlaylist(playlist: String, songs: List<Song>) {
        if (songs.isEmpty()) return
        repository.removeSongsFromPlaylist(playlist, songs)
        refreshLibrary()
        _detail.value = _detail.value?.let {
            if (it.localPlaylist == playlist) it.copy(songs = repository.playlistSongs(playlist)) else it
        }
        scheduleCloudSync()
        _messages.tryEmit("已移入回收站 ${songs.size} 首")
    }

    fun removeFromPlaylist(playlist: String, song: Song) {
        repository.removeFromPlaylist(playlist, song)
        refreshLibrary()
        scheduleCloudSync()
        _detail.value = _detail.value?.let {
            if (it.localPlaylist == playlist) {
                it.copy(songs = repository.playlistSongs(playlist))
            } else it
        }
        _messages.tryEmit("已移入回收站 · ${song.name}")
    }

    fun removePlaylist(name: String) {
        repository.removePlaylist(name)
        refreshLibrary()
        scheduleCloudSync()
        closeDetail()
        _messages.tryEmit("歌单「$name」已移入回收站")
    }

    // ---------------- 播放 ----------------

    fun playFrom(list: List<Song>, index: Int) {
        if (list.isEmpty()) return
        val clicked = list.getOrNull(index.coerceIn(0, list.size - 1))
        // 队列按「规范化歌名 + 歌手」跨源去重；点击重复项时仍定位到保留下来的同一首。
        val unique = yumi.music.model.SongKey.dedupe(list)
        if (unique.isEmpty()) return
        val safeIndex = yumi.music.model.SongKey.indexAfterDedupe(
            unique, clicked, index.coerceIn(0, list.size - 1)
        ).coerceIn(0, unique.size - 1)
        // 播放队列可能直接引用 service 内部 List，传出去前先脱离，避免 setList 自清空。
        player.play(unique, safeIndex)
    }

    fun playSong(list: List<Song>, song: Song) {
        var index = list.indexOfFirst { it.uid() == song.uid() }
        if (index < 0) index = list.indexOfFirst { yumi.music.model.SongKey.same(it, song) }
        playFrom(list, if (index >= 0) index else 0)
    }

    fun togglePlay() = player.toggle()

    fun next() = player.next()

    fun previous() = player.previous()

    fun seekTo(ms: Int) = player.seekTo(ms)

    fun cycleMode() = player.cycleMode()

    fun clearRecent() {
        repository.clearRecent()
        refreshLibrary()
        scheduleCloudSync()
        _home.value = _home.value.copy(recent = emptyList())
        _messages.tryEmit("最近播放已清空")
    }

    // ---------------- 音质 / 主题 ----------------

    fun setQuality(index: Int) {
        repository.qualityIndex = index
        _messages.tryEmit("默认音质：${repository.qualityLabels[index]}")
    }

    fun setSource(index: Int) {
        selectSource(index)
        _messages.tryEmit("音源：${repository.sourceLabel(index)}")
    }

    fun setEffect(index: Int) {
        val safe = EffectPresets.clamp(index)
        player.setEffect(safe)
        _messages.tryEmit("音效：${EffectPresets.name(safe)}")
    }

    fun toggleTheme() {
        val next = !_darkTheme.value
        _darkTheme.value = next
        prefs.edit().putBoolean("dark", next).apply()
    }

    fun toggleGlass() {
        val next = !_glassTheme.value
        _glassTheme.value = next
        repository.glassEnabled = next
        _messages.tryEmit(if (next) "液态玻璃：已开启" else "液态玻璃：已关闭")
    }

    fun setGlassStyle(style: GlassStyle) {
        if (_glassStyle.value == style) return
        _glassStyle.value = style
        prefs.edit().putInt("glass_style", if (style == GlassStyle.Frosted) 0 else 1).apply()
        _messages.tryEmit("玻璃质感：${style.label}")
    }

    fun setThemeAccent(id: String) {
        val next = themeAccentById(id)
        noteGuideAction("accent")
        if (_themeAccent.value.id == next.id) return
        _themeAccent.value = next
        prefs.edit().putString("theme_accent", next.id).apply()
        _messages.tryEmit("主题色：${next.label}")
    }

    /** 点击 MIYO「在听 · 歌名」时按歌名/歌手搜索并直接播放第一首。 */
    fun playByText(raw: String) {
        val query = raw.trim()
            .removePrefix("在听 · ")
            .removePrefix("在听·")
            .trim()
        if (query.isBlank()) return
        viewModelScope.launch {
            val songs = withContext(Dispatchers.IO) {
                runCatching { repository.search(query) }.getOrDefault(emptyList())
            }
            if (songs.isNotEmpty()) {
                selectTab(Tab.Listen)
                player.play(songs.take(50), 0)
                _messages.tryEmit("正在播放：${songs.first().name}")
            } else {
                _tab.value = Tab.Search
                _search.value = _search.value.copy(query = query)
                submitSearch()
                _messages.tryEmit("没找到「$query」，已在搜索页查找")
            }
        }
    }

    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    private fun loadLyrics(song: Song) {
        lyricJob?.cancel()
        _lyrics.value = emptyList()
        lyricJob = viewModelScope.launch {
            _lyrics.value = repository.loadLyrics(song)
        }
    }

    override fun onCleared() {
        if (socialReceiverRegistered) runCatching { getApplication<Application>().unregisterReceiver(socialReceiver) }
        downloadManager.clearListener(downloadListener)
        player.stopBinding()
        super.onCleared()
    }
}

private const val HOME_REFRESH_INTERVAL_MS = 5 * 60 * 1000L
