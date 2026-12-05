package yumi.music.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import yumi.music.CloudAccount
import yumi.music.MusicService
import yumi.music.PlaylistImporter
import yumi.music.app.data.HomeFeed
import yumi.music.app.data.MusicRepository
import yumi.music.app.design.GlassStyle
import yumi.music.app.data.PlaylistInfo
import yumi.music.app.data.uid
import yumi.music.app.playback.PlayerController
import yumi.music.app.playback.PlaybackUiState
import yumi.music.model.CatalogItem
import yumi.music.model.Lyric
import yumi.music.model.Song
import yumi.music.store.FavoritesStore
import yumi.music.store.PlaylistStore
import yumi.music.store.SkinStore
import java.io.File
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
)

data class SearchUiState(
    val query: String = "",
    val sourceIndex: Int = 0,
    val results: List<Song> = emptyList(),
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
    val playlists: List<PlaylistInfo> = emptyList(),
    val recent: List<Song> = emptyList(),
) {
    fun isFavorite(song: Song?): Boolean =
        song != null && favorites.any { it.id == song.id }
}

data class CollectionDetail(
    val title: String,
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

    private val _account = MutableStateFlow(AccountUiState())
    val account: StateFlow<AccountUiState> = _account.asStateFlow()
    private var cloudSessionPwd = ""

    private val _importPlaylist = MutableStateFlow(ImportPlaylistUiState())
    val importPlaylist: StateFlow<ImportPlaylistUiState> = _importPlaylist.asStateFlow()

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

    private val skin = SkinStore(app)
    private val wallpaperFile = File(app.filesDir, "custom_wallpaper.jpg")

    private val _accentColor = MutableStateFlow(
        prefs.getInt("accent_color", DEFAULT_ACCENT),
    )
    val accentColor: StateFlow<Int> = _accentColor.asStateFlow()

    private val _wallpaperPath = MutableStateFlow(
        if (wallpaperFile.exists()) wallpaperFile.absolutePath else "",
    )
    val wallpaperPath: StateFlow<String> = _wallpaperPath.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var searchJob: Job? = null
    private var lyricJob: Job? = null
    private var lastRecordedKey: String? = null

    init {
        CloudAccount.attach(app)
        _account.value = readAccountState()
        player.start()
        player.applyEffect(skin.effect)
        player.setSpeed(prefs.getFloat("playback_speed", 1f))
        refreshHome(initial = true)
        refreshLibrary()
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
        if (next == Tab.Library) {
            refreshLibrary()
            _account.value = readAccountState().copy(message = _account.value.message)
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
            if (!result.ok || result.songs.isEmpty()) {
                _importPlaylist.value = ImportPlaylistUiState(
                    message = result.message.ifBlank { "没有解析到可播放歌曲" },
                )
                return@launch
            }
            val created = withContext(Dispatchers.IO) {
                val base = result.name.trim().ifBlank { "导入歌单" }
                val names = runCatching { repository.playlists().map { it.name }.toSet() }
                    .getOrDefault(emptySet())
                var name = base
                var n = 2
                while (name in names && n < 30) {
                    name = "$base · $n"
                    n++
                }
                if (name in names) name = "$base · ${System.currentTimeMillis() % 10000}"
                val ok = repository.createPlaylist(name)
                val added = if (ok) repository.addSongsToPlaylist(name, result.songs) else 0
                Triple(if (ok) name else "", added, result.songs.size)
            }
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
        }
    }

    private fun readAccountState(): AccountUiState {
        val ctx = getApplication<Application>()
        val sp = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
        val id = sp.text("user").ifBlank { sp.text("cloud_user") }
        if (!sp.getBoolean("logged_in", false) || !id.matches(Regex("\\d{8}"))) {
            return AccountUiState()
        }
        val acct = ctx.getSharedPreferences("yumi_acct_$id", Context.MODE_PRIVATE)
        val nick = sp.text("nick_$id")
            .ifBlank { sp.text("nick") }
            .ifBlank { acct.text("nick") }
            .ifBlank { id }
        val phone = sp.text("phone").ifBlank { acct.text("phone") }
        val avatar = sp.text("avatar_$id").ifBlank { acct.text("avatar") }
        return AccountUiState(
            id = id,
            nick = nick,
            phone = phone,
            avatar = avatar,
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
            if (!result.isOk) {
                _account.value = _account.value.copy(
                    busy = false,
                    message = result.message.ifBlank { "登录失败，请稍后再试" },
                )
                return@launch
            }
            withContext(Dispatchers.IO) { commitCloudSession(ctx, result, pwd) }
            refreshLibrary()
            _account.value = readAccountState().copy(message = result.message)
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
        _account.value = _account.value.copy(busy = true, message = null)
        val pwd = password
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val local = withContext(Dispatchers.IO) { CloudAccount.localSnapshot(ctx, "") }
            val result = withContext(Dispatchers.IO) {
                runCatching { CloudAccount.register(ctx, n, pwd, local) }.getOrElse {
                    CloudAccount.Result().also { r ->
                        r.status = CloudAccount.NETWORK
                        r.message = it.message ?: "云服务连接失败"
                    }
                }
            }
            if (!result.isOk) {
                _account.value = _account.value.copy(
                    busy = false,
                    message = result.message.ifBlank { "注册失败，请稍后再试" },
                )
                return@launch
            }
            withContext(Dispatchers.IO) { commitCloudSession(ctx, result, pwd) }
            refreshLibrary()
            _account.value = readAccountState().copy(message = result.message)
            _messages.tryEmit("云账号已创建 · ID ${result.id}")
        }
    }

    private fun commitCloudSession(ctx: Application, result: CloudAccount.Result, pwd: String) {
        val local = CloudAccount.localSnapshot(ctx, result.id)
        val merged = CloudAccount.mergeSnapshots(local, result.account ?: JSONObject())
        applyCloudSnapshot(ctx, result.id, result.nick.ifBlank { result.id }, merged, pwd)
        cloudSessionPwd = pwd
        // 登录只负责把云端快照落地；本机独有的增量放到后台回写，不让登录按钮多等一次整桶上传。
        val needPush = !CloudAccount.sameFavContent(local, merged)
            || !CloudAccount.sameRecentContent(local, merged)
            || CloudAccount.playlistSignature(local) != CloudAccount.playlistSignature(merged)
        if (needPush) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { CloudAccount.push(result.id, pwd, merged) }
            }
        }
    }

    private fun applyCloudSnapshot(
        ctx: Application,
        id: String,
        nick: String,
        snapshot: JSONObject,
        pwd: String,
    ) {
        val fav = snapshot.optString("fav", "")
        val recent = snapshot.optString("recent", "")
        ctx.getSharedPreferences("yumi_favs", Context.MODE_PRIVATE).edit()
            .putString("list", fav).apply()
        FavoritesStore(ctx).setDeletedJson(snapshot.optString("favDeleted", "[]"))
        ctx.getSharedPreferences("yumi_recent", Context.MODE_PRIVATE).edit()
            .putString("list", recent).apply()
        // 先落歌单删除墓碑，再应用云端歌单，避免已删除的歌单被并集带回来。
        PlaylistStore(ctx).setDeletedString(snapshot.optString("plDeleted", ""))
        CloudAccount.applyPlaylistPayload(
            ctx,
            snapshot.optString("playlists", ""),
            snapshot.optString("plData", ""),
            snapshot.optString("plCovers", ""),
        )
        ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).edit()
            .putString("user", id)
            .putString("cloud_user", id)
            .putBoolean("logged_in", true)
            .putString("nick", nick)
            .putString("nick_$id", nick)
            .putString("pwd", sha256(pwd))
            .apply()
        ctx.getSharedPreferences("yumi_acct_$id", Context.MODE_PRIVATE).edit()
            .putString("nick", nick)
            .putString("fav", fav)
            .putString("recent", recent)
            .putString("playlists", snapshot.optString("playlists", ""))
            .putString("avatar", snapshot.optString("avatar", ""))
            .putString("phone", snapshot.optString("phone", ""))
            .apply()
    }

    private fun sha256(value: String): String {
        return runCatching {
            val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            bytes.joinToString("") { String.format("%02x", it) }
        }.getOrDefault(value)
    }

    fun logoutCloud() {
        cloudSessionPwd = ""
        val ctx = getApplication<Application>()
        ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).edit()
            .remove("user")
            .remove("cloud_user")
            .remove("logged_in")
            .remove("nick")
            .remove("pwd")
            .remove("pwd_enc")
            .remove("pwd_enc2")
            .apply()
        _account.value = AccountUiState()
        _messages.tryEmit("已退出登录，本机收藏仍然保留")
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
        _detail.value = detail
    }

    fun openLocalPlaylist(name: String) {
        _detail.value = CollectionDetail(
            title = name,
            subtitle = "我的歌单",
            cover = repository.playlistSongs(name).firstOrNull()?.picUrl.orEmpty(),
            songs = repository.playlistSongs(name),
            localPlaylist = name,
        )
    }

    fun openRemotePlaylist(item: CatalogItem) {
        _detail.value = CollectionDetail(
            title = item.name ?: "歌单",
            subtitle = item.desc ?: "",
            cover = item.picUrl ?: "",
            loading = true,
        )
        viewModelScope.launch {
            val songs = repository.loadPlaylistSongs(item.id)
            _detail.value = _detail.value?.copy(
                songs = songs,
                loading = false,
                error = if (songs.isEmpty()) "这个歌单暂时无法加载" else null,
            )
        }
    }

    fun closeDetail() {
        _detail.value = null
    }

    // ---------------- 首页 ----------------

    fun refreshHome(initial: Boolean = false) {
        val current = _home.value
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
        _search.value = _search.value.copy(loading = true, error = null)
        searchJob = viewModelScope.launch {
            runCatching { repository.search(keyword) }
                .onSuccess { songs ->
                    if (_search.value.query.trim() != keyword) return@onSuccess
                    _search.value = _search.value.copy(
                        loading = false,
                        searched = true,
                        results = songs,
                        error = null,
                    )
                }
                .onFailure {
                    _search.value = _search.value.copy(
                        loading = false,
                        searched = true,
                        results = emptyList(),
                        error = "搜索失败，检查网络或换个关键词",
                    )
                }
        }
    }

    // ---------------- 收藏 / 歌单 ----------------

    fun refreshLibrary() {
        _library.value = LibraryUiState(
            favorites = repository.favorites(),
            playlists = repository.playlists(),
            recent = repository.recentSongs(),
        )
    }

    fun toggleFavorite(song: Song) {
        val added = repository.toggleFavorite(song)
        refreshLibrary()
        _messages.tryEmit(if (added) "已收藏 · ${song.name}" else "已取消收藏")
    }

    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        if (repository.createPlaylist(trimmed)) {
            refreshLibrary()
            _messages.tryEmit("歌单「$trimmed」已创建")
        } else {
            _messages.tryEmit("歌单已存在")
        }
    }

    fun addToPlaylist(playlist: String, song: Song) {
        val ok = repository.addToPlaylist(playlist, song)
        refreshLibrary()
        _messages.tryEmit(if (ok) "已加入「$playlist」" else "「$playlist」里已经有这首歌")
    }

    fun removeFromPlaylist(playlist: String, song: Song) {
        repository.removeFromPlaylist(playlist, song)
        refreshLibrary()
        _detail.value = _detail.value?.let {
            if (it.localPlaylist == playlist) {
                it.copy(songs = repository.playlistSongs(playlist))
            } else it
        }
    }

    fun removePlaylist(name: String) {
        repository.removePlaylist(name)
        refreshLibrary()
        _detail.value = null
        _messages.tryEmit("已删除歌单「$name」")
    }

    // ---------------- 播放 ----------------

    fun playFrom(list: List<Song>, index: Int) {
        if (list.isEmpty()) return
        // 播放队列可能直接引用 service 内部 List，传出去前先脱离，避免 setList 自清空。
        player.play(list.toList(), index.coerceIn(0, list.size - 1))
    }

    fun playSong(list: List<Song>, song: Song) {
        val index = list.indexOfFirst { it.uid() == song.uid() }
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

    // ---------------- 音频效果 / 睡眠 / 桌面歌词 ----------------

    fun setEffect(mode: Int) {
        skin.setEffect(mode)
        player.applyEffect(mode)
        _messages.tryEmit("音效：${EFFECT_LABELS.getOrElse(mode) { "关闭" }}")
    }

    fun setSpeed(value: Float) {
        prefs.edit().putFloat("playback_speed", value).apply()
        player.setSpeed(value)
    }

    fun setSleepTimer(minutes: Int) {
        player.setSleepTimer(minutes)
        if (minutes <= 0) _messages.tryEmit("睡眠定时已关闭")
        else _messages.tryEmit("睡眠定时：${minutes} 分钟后暂停")
    }

    fun setLyricWindow(on: Boolean) {
        player.setLyricWindow(on)
    }

    // ---------------- 主题 / 壁纸 ----------------

    fun setAccentColor(color: Int) {
        _accentColor.value = color
        prefs.edit().putInt("accent_color", color).apply()
        skin.setAccent(color)
    }

    fun setWallpaper(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val input = ctx.contentResolver.openInputStream(uri) ?: return@runCatching false
                    input.use { src ->
                        wallpaperFile.outputStream().use { out -> src.copyTo(out) }
                    }
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                _wallpaperPath.value = wallpaperFile.absolutePath
                _messages.tryEmit("自定义壁纸已应用")
            } else {
                _messages.tryEmit("壁纸读取失败，请换一张图片")
            }
        }
    }

    fun clearWallpaper() {
        runCatching { if (wallpaperFile.exists()) wallpaperFile.delete() }
        _wallpaperPath.value = ""
        _messages.tryEmit("已恢复默认氛围背景")
    }

    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    private fun loadLyrics(song: Song) {
        lyricJob?.cancel()
        _lyrics.value = emptyList()
        MusicService.floatLyrics = null
        lyricJob = viewModelScope.launch {
            val list = repository.loadLyrics(song)
            _lyrics.value = list
            MusicService.floatLyrics = list
        }
    }

    override fun onCleared() {
        player.stopBinding()
        super.onCleared()
    }
}

private val DEFAULT_ACCENT = 0xFF0A84FF.toInt()

private val EFFECT_LABELS = listOf(
    "关闭", "流行", "摇滚", "古典", "人声", "爵士", "电子", "低音",
)
