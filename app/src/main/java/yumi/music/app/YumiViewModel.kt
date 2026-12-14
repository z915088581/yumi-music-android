package yumi.music.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import yumi.music.Api
import yumi.music.CloudAccount
import yumi.music.EffectPresets
import yumi.music.LatestRequest
import yumi.music.MiyoDirectory
import yumi.music.PlaylistImporter
import yumi.music.SongDownloadManager
import yumi.music.app.data.HomeFeed
import yumi.music.app.data.MusicRepository
import yumi.music.app.design.GlassStyle
import yumi.music.app.data.PlaylistInfo
import yumi.music.app.data.uid
import yumi.music.app.playback.PlayerController
import yumi.music.app.playback.PlaybackUiState
import yumi.music.model.ArtistItem
import yumi.music.model.CatalogItem
import yumi.music.model.Lyric
import yumi.music.model.MiyoUser
import yumi.music.model.Song
import yumi.music.store.FavoritesStore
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
    val playlists: List<PlaylistInfo> = emptyList(),
    val recent: List<Song> = emptyList(),
) {
    fun isFavorite(song: Song?): Boolean =
        song != null && favorites.any { it.id == song.id }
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
    private val _downloads = MutableStateFlow(DownloadUiState())
    val downloads: StateFlow<DownloadUiState> = _downloads.asStateFlow()

    private val _account = MutableStateFlow(AccountUiState())
    val account: StateFlow<AccountUiState> = _account.asStateFlow()
    private var cloudSessionPwd = ""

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

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var searchJob: Job? = null
    private var searchSeq: Int = 0
    private var lyricJob: Job? = null
    private var lastRecordedKey: String? = null

    init {
        CloudAccount.attach(app)
        downloadManager.setListener {
            viewModelScope.launch(Dispatchers.Main) { refreshDownloads() }
        }
        refreshDownloads()
        _account.value = readAccountState()
        player.start()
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

    private fun saveLocalProfile(
        id: String,
        nick: String,
        avatar: String,
        bio: String,
        phone: String,
    ) {
        val ctx = getApplication<Application>()
        ctx.getSharedPreferences("yumi_acct_$id", Context.MODE_PRIVATE).edit()
            .putString("nick", nick)
            .putString("avatar", avatar)
            .putString("bio", bio)
            .putString("phone", phone)
            .apply()
        ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).edit()
            .putString("nick", nick)
            .putString("nick_$id", nick)
            .putString("avatar_$id", avatar)
            .putString("bio", bio)
            .putString("phone", phone)
            .apply()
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
        _account.value = _account.value.copy(busy = true, message = null)
        val newPwdOrEmpty = newPwd.trim()
        val avatarValue = avatar.trim()
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            // 只改头像/昵称/简介/手机号时不再要求确认密码：没有会话密码就直接落本机。
            if (pwdForDecrypt.isBlank()) {
                withContext(Dispatchers.IO) {
                    saveLocalProfile(id, n, avatarValue, bio.trim(), p)
                }
                refreshLibrary()
                _account.value = readAccountState().copy(message = "个人资料已保存")
                _messages.tryEmit("个人资料已更新")
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    CloudAccount.updateProfile(
                        id,
                        pwdForDecrypt,
                        newPwdOrEmpty,
                        n,
                        avatarValue,
                        p.ifBlank { null },
                        bio.trim(),
                    )
                }.getOrElse {
                    CloudAccount.Result().also { r ->
                        r.status = CloudAccount.NETWORK
                        r.message = it.message ?: "云服务连接失败"
                    }
                }
            }
            if (!result.isOk) {
                // 云端桶满/网络失败时，至少把头像和资料落在本机，不能点了没反应。
                withContext(Dispatchers.IO) {
                    saveLocalProfile(id, n, avatarValue, bio.trim(), p)
                }
                _account.value = readAccountState().copy(
                    busy = false,
                    message = "资料已保存到本机；云端同步失败：" +
                        result.message.ifBlank { "请稍后重试" },
                )
                return@launch
            }
            val pwd = if (newPwdOrEmpty.isNotEmpty()) newPwdOrEmpty else pwdForDecrypt
            withContext(Dispatchers.IO) {
                applyCloudSnapshot(
                    ctx,
                    id,
                    n,
                    result.account ?: JSONObject(),
                    pwd,
                )
                cloudSessionPwd = pwd
                // 本地头像/简介/手机号也写进账号缓存，下一次冷启动不需要等云同步。
                val editor = ctx.getSharedPreferences("yumi_acct_$id", Context.MODE_PRIVATE).edit()
                    .putString("avatar", avatarValue)
                    .putString("bio", bio.trim())
                if (p.isNotEmpty()) editor.putString("phone", p)
                editor.apply()
                val session = ctx.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).edit()
                    .putString("nick", n)
                    .putString("nick_$id", n)
                    .putString("bio", bio.trim())
                if (avatarValue.isNotEmpty()) session.putString("avatar_$id", avatarValue)
                if (p.isNotEmpty()) session.putString("phone", p)
                session.apply()
            }
            refreshLibrary()
            _account.value = readAccountState().copy(message = "个人资料已更新")
            _messages.tryEmit(
                if (newPwdOrEmpty.isNotEmpty()) "资料与密码已更新" else "个人资料已更新",
            )
        }
    }

    /** 登录过的设备找回账号：用本机快照重加密，旧密码立刻失效，收藏/歌单不丢。 */
    fun recoverCloud(idRaw: String, newPwd: String, confirmPwd: String) {
        if (_account.value.busy) return
        val id = idRaw.trim()
        if (!id.matches(Regex("\\d{8}"))) {
            _account.value = _account.value.copy(message = "请输入 8 位云账号 ID")
            return
        }
        if (newPwd.length < 6) {
            _account.value = _account.value.copy(message = "新密码至少 6 位")
            return
        }
        if (newPwd != confirmPwd) {
            _account.value = _account.value.copy(message = "两次输入的新密码不一致")
            return
        }
        _account.value = _account.value.copy(busy = true, message = null)
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val snapshot = withContext(Dispatchers.IO) { CloudAccount.accountSnapshot(ctx, id) }
            if (snapshot.length() == 0) {
                _account.value = _account.value.copy(
                    busy = false,
                    message = "这台设备没有该账号的本地快照，无法找回",
                )
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching { CloudAccount.recover(ctx, id, newPwd, snapshot) }.getOrElse {
                    CloudAccount.Result().also { r ->
                        r.status = CloudAccount.NETWORK
                        r.message = it.message ?: "云服务连接失败"
                    }
                }
            }
            if (!result.isOk) {
                _account.value = _account.value.copy(
                    busy = false,
                    message = result.message.ifBlank { "找回失败，请确认本机登录过该账号" },
                )
                return@launch
            }
            withContext(Dispatchers.IO) {
                applyCloudSnapshot(
                    ctx,
                    id,
                    result.nick.ifBlank { id },
                    result.account ?: JSONObject(),
                    newPwd,
                )
                cloudSessionPwd = newPwd
            }
            refreshLibrary()
            _account.value = readAccountState().copy(message = "密码已重置，账号已找回")
            _messages.tryEmit("账号已找回 · ${result.nick.ifBlank { id }}")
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
            .putString("bio", snapshot.optString("bio", ""))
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

    private fun refreshDownloads() {
        val songs = downloadManager.list()
        val progress = downloadManager.progressSnapshot()
        val failed = downloadManager.failedSnapshot()
        _downloads.value = DownloadUiState(
            songs = songs,
            progress = progress,
            failed = failed,
            dir = downloadManager.dirPath(),
            totalBytes = downloadManager.totalBytes(),
        )
        val err = downloadManager.lastError()
        if (err != null && err != lastDownloadError) {
            lastDownloadError = err
            _messages.tryEmit("下载失败 · $err")
        }
        val notice = downloadManager.lastNotice()
        if (notice != null && notice != lastDownloadNotice) {
            lastDownloadNotice = notice
            _messages.tryEmit(notice)
        }
    }

    private var lastDownloadError: String? = null
    private var lastDownloadNotice: String? = null

    /** 单曲下载：失败会自动提示，成功后进入「我的 → 已下载」。 */
    fun downloadSong(song: Song) {
        if (downloadManager.isDownloaded(song)) {
            _messages.tryEmit("已经下载过了 · ${song.name}")
            return
        }
        downloadManager.download(song)
        refreshDownloads()
        _messages.tryEmit("开始下载 · ${song.name}")
    }

    /** 批量下载：已在下载/已完成的自动跳过。 */
    fun downloadSongs(list: List<Song>) {
        if (list.isEmpty()) return
        var added = 0
        list.forEach { song ->
            if (downloadManager.isDownloaded(song)) return@forEach
            if (downloadManager.progressOf(song) >= 0f) return@forEach
            downloadManager.download(song)
            added++
        }
        refreshDownloads()
        _messages.tryEmit(
            if (added == 0) "这些歌都已经下载过了" else "已加入下载 · $added 首"
        )
    }

    fun deleteDownload(song: Song) {
        downloadManager.delete(song)
        refreshDownloads()
        _messages.tryEmit("已删除下载 · ${song.name}")
    }

    fun clearDownloads() {
        downloadManager.deleteAll()
        refreshDownloads()
        _messages.tryEmit("已清空下载")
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
        closeDetail()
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
        player.stopBinding()
        super.onCleared()
    }
}
