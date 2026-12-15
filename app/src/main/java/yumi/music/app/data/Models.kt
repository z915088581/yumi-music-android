package yumi.music.app.data

/** 我的歌单摘要（本地歌单，只存名称与歌曲）。 */
data class PlaylistInfo(
    val name: String,
    val count: Int,
    val cover: String,
)

/** 首页一次加载的内容。 */
data class HomeFeed(
    val playlists: List<yumi.music.model.CatalogItem> = emptyList(),
    val songs: List<yumi.music.model.Song> = emptyList(),
)

/** 音源选项。 */
data class SourceOption(val index: Int, val label: String, val id: String)

/** 回收站里的已删除歌单。 */
data class TrashPlaylistInfo(
    val id: String,
    val name: String,
    val count: Int,
    val cover: String,
    val deletedAt: Long,
)

/** 回收站里的已删除歌曲（含原来所在歌单）。 */
data class TrashSongInfo(
    val id: String,
    val playlist: String,
    val song: yumi.music.model.Song,
    val deletedAt: Long,
)
