package yumi.music.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import yumi.music.Api
import yumi.music.MusicService
import yumi.music.SourceHub
import yumi.music.model.CatalogItem
import yumi.music.model.Lyric
import yumi.music.model.Song
import yumi.music.store.FavoritesStore
import yumi.music.store.PlaylistStore
import yumi.music.store.RecentlyStore
import yumi.music.store.SearchHistory
import yumi.music.store.SkinStore
import yumi.music.store.TrashStore
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/**
 * 前端 ↔ 后端唯一入口。
 *
 * 网络、音源、播放、持久化仍然完全复用原有 SourceHub / Api / store 层，
 * 这里只做 Android 线程调度、数据类型收敛和少量 UI 需要的聚合，
 * 不复制任何取流 / 解灰 / 歌词逻辑。
 */
class MusicRepository(context: Context) {

    private val app = context.applicationContext
    private var favorites = FavoritesStore(app)
    private var playlists = PlaylistStore(app)
    private var recent = RecentlyStore(app)
    private var searchHistory = SearchHistory(app)
    private var trash = TrashStore(app)
    private val skin = SkinStore(app)
    private val lock = Any()

    init {
        // 2.10.16 起取消“音源优先级”，旧版本保存的单源偏好必须强制归零，
        // 否则删掉设置卡后用户仍会被锁在某个源里，无法回到全源聚合。
        skin.srcPref = SourceHub.SRC_AUTO
        Api.setSrcPref(SourceHub.SRC_AUTO)
        Api.setQualityPref(skin.quality)
        // 让系统通知栏的收藏按钮也走同一份收藏数据
        MusicService.favStore = favorites
    }

    // All stores, including the service's notification action, must change owner together.
    fun rebindLibrary() = synchronized(lock) {
        favorites = FavoritesStore(app)
        playlists = PlaylistStore(app)
        recent = RecentlyStore(app)
        searchHistory = SearchHistory(app)
        trash = TrashStore(app)
        MusicService.favStore = favorites
    }

    // ---------------- 首页 / 发现 ----------------

    suspend fun loadHome(limit: Int = 12): HomeFeed = withContext(Dispatchers.IO) {
        // 聆听页不再固定热歌榜 + 同一批热门歌单：按 5 分钟时间片轮换官方榜单与分类歌单，
        // 每次刷新都会重新拉网络并重新组合，避免看起来像写死的静态内容。
        val slot = System.currentTimeMillis() / 300_000L
        val chartIds = longArrayOf(3778678L, 19723756L, 3779629L, 2884035L)
        val chartId = chartIds[(slot % chartIds.size).toInt()]
        val categories = arrayOf(
            "华语", "流行", "摇滚", "民谣", "电子", "说唱",
            "轻音乐", "影视原声", "爵士", "古典", "乡村", "R&B",
        )
        val catA = categories[(slot % categories.size).toInt()]
        val catB = categories[((slot + 5) % categories.size).toInt()]
        coroutineScope {
            val songsJob = async {
                runCatching { Api.getPlaylistDetail(chartId) }
                    .getOrElse { runCatching { Api.getToplistSongs() }.getOrDefault(emptyList()) }
            }
            val catAJob = async { runCatching { Api.getPlaylistByCat(catA, limit) }.getOrDefault(emptyList()) }
            val catBJob = async { runCatching { Api.getPlaylistByCat(catB, limit) }.getOrDefault(emptyList()) }
            val hotJob = async { runCatching { Api.getHotPlaylists(limit * 2) }.getOrDefault(emptyList()) }
            val songs = songsJob.await()
            val merged = LinkedHashMap<Long, CatalogItem>()
            (catAJob.await() + catBJob.await() + hotJob.await()).forEach { item ->
                if (item.id != 0L) merged.putIfAbsent(item.id, item)
            }
            val seed = (slot and 0x7fffffffL).toInt()
            val lists = merged.values.toList().shuffled(Random(seed)).take(limit)
            HomeFeed(playlists = lists, songs = songs)
        }
    }

    suspend fun loadPlaylistSongs(id: Long): List<Song> = withContext(Dispatchers.IO) {
        runCatching { Api.getPlaylistDetail(id) }.getOrDefault(emptyList())
    }

    suspend fun search(keyword: String): List<Song> = withContext(Dispatchers.IO) {
        Api.search(keyword)
    }

    suspend fun loadLyrics(song: Song): List<Lyric> = withContext(Dispatchers.IO) {
        runCatching { Api.getLyricLines(song) }.getOrDefault(emptyList())
    }

    // ---------------- 收藏 ----------------

    fun favorites(): List<Song> = synchronized(lock) {
        runCatching { favorites.getAll() }.getOrDefault(emptyList())
    }

    fun isFavorite(song: Song): Boolean = synchronized(lock) {
        runCatching { favorites.isFav(song) }.getOrDefault(false)
    }

    /** @return 操作后是否已收藏 */
    fun toggleFavorite(song: Song): Boolean = synchronized(lock) {
        val now = runCatching {
            if (favorites.isFav(song)) {
                favorites.remove(song)
                false
            } else {
                favorites.add(song)
                true
            }
        }.getOrDefault(false)
        now
    }

    fun favoritesSortMode(): Int =
        synchronized(lock) { runCatching { favorites.getSortMode() }.getOrDefault(0) }

    fun sortPlaylistSongs(name: String, mode: Int): Boolean {
        synchronized(lock) { return runCatching { playlists.sortSongs(name, mode) }.getOrDefault(false) }
    }

    fun setFavoritesSort(mode: Int) {
        synchronized(lock) { runCatching { favorites.setSortMode(mode) } }
    }

    fun moveFavorite(from: Int, to: Int) {
        synchronized(lock) { runCatching { favorites.move(from, to) } }
    }

    fun removeFavorites(songs: List<Song>) {
        synchronized(lock) { runCatching { favorites.removeMany(songs) } }
    }

    fun addFavorites(songs: List<Song>): Int {
        synchronized(lock) {
            var added = 0
            songs.forEach { song ->
                runCatching {
                    if (!favorites.isFav(song)) {
                        favorites.add(song)
                        added++
                    }
                }
            }
            return added
        }
    }

    // ---------------- 最近播放 ----------------

    fun recentSongs(): List<Song> = runCatching { recent.getAll() }.getOrDefault(emptyList())

    fun recordRecent(song: Song) {
        runCatching { recent.record(song) }
    }

    fun clearRecent() {
        runCatching { recent.clear() }
    }

    // ---------------- 我的歌单 ----------------

    fun playlists(): List<PlaylistInfo> = synchronized(lock) {
        runCatching {
            playlists.names().map { name ->
                val songs = playlists.songsOf(name)
                PlaylistInfo(
                    name = name,
                    count = songs.size,
                    cover = songs.firstOrNull()?.picUrl.orEmpty(),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun playlistSongs(name: String): List<Song> = synchronized(lock) {
        runCatching { playlists.songsOf(name) }.getOrDefault(emptyList())
    }

    fun createPlaylist(name: String): Boolean = synchronized(lock) {
        runCatching { playlists.add(name) }.getOrDefault(false)
    }

    fun removePlaylist(name: String) {
        synchronized(lock) {
            runCatching {
                // 软删除：整张歌单和曲目一起放进回收站，可找回或彻底删除。
                val songs = playlists.songsOf(name)
                val cover = playlists.coverOf(name)
                playlists.remove(name)
                trash.addPlaylist(name, cover, songs, System.currentTimeMillis())
            }
        }
    }

    fun addToPlaylist(name: String, song: Song): Boolean = synchronized(lock) {
        runCatching { playlists.addSong(name, song) }.getOrDefault(false)
    }

    /** 批量导入：返回真正新增的曲目数，不限制总曲目数量。 */
    fun addSongsToPlaylist(name: String, songs: List<Song>): Int = synchronized(lock) {
        runCatching { playlists.addSongs(name, songs) }.getOrDefault(0)
    }

    fun movePlaylistSong(name: String, from: Int, to: Int) {
        synchronized(lock) { runCatching { playlists.moveSong(name, from, to) } }
    }

    fun removeSongsFromPlaylist(name: String, songs: List<Song>) {
        synchronized(lock) {
            runCatching {
                val removed = playlists.removeSongs(name, songs)
                if (removed > 0) {
                    val now = System.currentTimeMillis()
                    songs.forEach { trash.addSong(name, it, now) }
                }
            }
        }
    }

    fun removeFromPlaylist(name: String, song: Song) {
        synchronized(lock) {
            runCatching {
                playlists.removeSong(name, song.id)
                trash.addSong(name, song, System.currentTimeMillis())
            }
        }
    }

    // ---------------- 回收站 ----------------

    fun trashPlaylists(): List<TrashPlaylistInfo> = synchronized(lock) {
        runCatching {
            trash.playlists().map { o ->
                val songs = o.optJSONArray("songs")
                TrashPlaylistInfo(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    count = songs?.length() ?: 0,
                    cover = o.optString("cover"),
                    deletedAt = o.optLong("deletedAt"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun trashSongs(): List<TrashSongInfo> = synchronized(lock) {
        runCatching {
            trash.songs().map { o ->
                TrashSongInfo(
                    id = o.optString("id"),
                    playlist = o.optString("playlist"),
                    song = TrashStore.songFromJson(o.optJSONObject("song")),
                    deletedAt = o.optLong("deletedAt"),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** @return 找回后的歌单名，失败为空串 */
    fun restoreTrashPlaylist(id: String): String = synchronized(lock) {
        runCatching {
            val rec = trash.takePlaylist(id) ?: return@synchronized ""
            val songs = ArrayList<Song>()
            val arr: JSONArray = rec.optJSONArray("songs") ?: JSONArray()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { songs.add(TrashStore.songFromJson(it)) }
            }
            playlists.restorePlaylist(
                rec.optString("name"),
                rec.optString("cover"),
                songs,
            )
        }.getOrDefault("")
    }

    /** @return 找回结果说明，失败为 null */
    fun restoreTrashSong(id: String): String? = synchronized(lock) {
        runCatching {
            // 原歌单已被删掉/改名时不要把记录从回收站里拿走，否则歌曲会直接丢失。
            val peek = trash.songRecord(id) ?: return@synchronized null
            val playlist = peek.optString("playlist")
            if (playlist.isBlank() || !playlists.names().contains(playlist)) {
                return@synchronized "原歌单「$playlist」已不存在，无法找回"
            }
            val rec = trash.takeSong(id) ?: return@synchronized null
            val song = TrashStore.songFromJson(rec.optJSONObject("song"))
            if (playlists.restoreSong(playlist, song)) "已找回「${song.name}」到「$playlist」"
            else "原歌单「$playlist」已不存在，无法找回"
        }.getOrNull()
    }

    fun purgeTrash(id: String) {
        synchronized(lock) { runCatching { trash.purge(id) } }
    }

    fun emptyTrash() {
        synchronized(lock) { runCatching { trash.purgeAll() } }
    }

    fun trashCount(): Int = synchronized(lock) {
        runCatching { trash.playlistCount() + trash.songCount() }.getOrDefault(0)
    }

    // ---------------- 搜索历史 ----------------

    fun searchHistory(): List<String> = runCatching { searchHistory.list() }.getOrDefault(emptyList())

    fun addSearchHistory(keyword: String) {
        runCatching { searchHistory.add(keyword) }
    }

    fun clearSearchHistory() {
        runCatching { searchHistory.clear() }
    }

    // ---------------- 音源 / 音质 ----------------

    val sources: List<SourceOption> = listOf(
        SourceOption(SourceHub.SRC_AUTO, "自动", "auto"),
        SourceOption(SourceHub.SRC_NETEASE, "网易云", "netease"),
        SourceOption(SourceHub.SRC_KUGOU, "酷狗", "kugou"),
        SourceOption(SourceHub.SRC_KUWO, "酷我", "kuwo"),
        SourceOption(SourceHub.SRC_QQ, "QQ 音乐", "qq"),
        SourceOption(SourceHub.SRC_SODA, "汽水", "soda"),
    )

    var sourceIndex: Int
        get() = SourceHub.SRC_AUTO
        set(value) {
            skin.srcPref = SourceHub.SRC_AUTO
            Api.setSrcPref(SourceHub.SRC_AUTO)
        }

    var qualityIndex: Int
        get() = skin.quality
        set(value) {
            skin.quality = value
            Api.setQualityPref(value)
        }

    val qualityLabels = listOf("超清", "高品", "中品", "低品")

    /** 液态玻璃主题开关：1.x 时期存在 SkinStore 的 glass_bg，这里沿用同一份配置。 */
    var glassEnabled: Boolean
        get() = skin.glassBg > 0
        set(value) {
            skin.setGlassBg(if (value) 1 else 0)
        }


    fun sourceLabel(index: Int): String =
        sources.firstOrNull { it.index == index }?.label ?: "自动"
}

fun Song.uid(): String = "${source}:${if (sid.isNullOrEmpty()) id else sid}"

fun Song.isPlayable(): Boolean = name.isNotBlank()
