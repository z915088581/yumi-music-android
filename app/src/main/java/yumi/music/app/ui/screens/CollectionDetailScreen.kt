package yumi.music.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import yumi.music.app.design.rememberYumiBackdrop
import yumi.music.app.design.yumiBackdrop
import coil.compose.AsyncImage
import yumi.music.app.CollectionDetail
import yumi.music.app.data.PlaylistInfo
import yumi.music.app.design.LocalGlassBackdrop
import yumi.music.app.design.grainOverlay
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.playback.PlaybackProgress
import yumi.music.app.playback.PlaybackUiState
import kotlinx.coroutines.flow.StateFlow
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.EmptyState
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.MiniPlayer
import yumi.music.app.ui.components.ShareChoiceSheet
import yumi.music.app.ui.components.ShareContent
import yumi.music.app.ui.components.SongRow
import yumi.music.ShareUtil
import yumi.music.model.Song
import kotlinx.coroutines.launch

@Composable
fun CollectionDetailScreen(
    detail: CollectionDetail,
    player: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>? = null,
    favorites: List<Song>,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onLongPress: (Song) -> Unit,
    onRemove: ((Song) -> Unit)? = null,
    onOpenPlayer: () -> Unit = {},
    onToggle: () -> Unit = {},
    onNext: () -> Unit = {},
    onPrevious: () -> Unit = {},
    locateTick: Int = 0,
    locateEnabled: Boolean = true,
    onLocateMiss: () -> Unit = {},
    onMoveSong: (Int, Int) -> Unit = { _, _ -> },
    onSortSongs: (Int) -> Unit = {},
    onRemoveSongs: (List<Song>) -> Unit = {},
    onAddToPlaylist: (String, List<Song>) -> Unit = { _, _ -> },
    onAddFavorites: (List<Song>) -> Unit = {},
    playlists: List<PlaylistInfo> = emptyList(),
    onDownloadSongs: (List<Song>) -> Unit = {},
) {
    val c = yumiColors
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val detailBackdrop = rememberYumiBackdrop()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val currentSongIndex = remember(detail.songs, player.song?.id) {
        player.song?.let { now -> detail.songs.indexOfFirst { it.id == now.id } } ?: -1
    }
    var seenLocate by remember { mutableStateOf(locateTick) }
    LaunchedEffect(locateTick, locateEnabled) {
        if (locateTick != seenLocate) {
            seenLocate = locateTick
            if (!locateEnabled) return@LaunchedEffect
            if (currentSongIndex >= 0) {
                listState.animateScrollToItem((currentSongIndex + 2).coerceAtLeast(0))
            } else onLocateMiss()
        }
    }
    val localEditable = detail.localPlaylist != null
    var sortOpen by remember(detail.localPlaylist) { mutableStateOf(false) }
    var manage by remember(detail.localPlaylist) { mutableStateOf(false) }
    var reorder by remember(detail.localPlaylist) { mutableStateOf(false) }
    var selected by remember(detail.localPlaylist) { mutableStateOf<Set<String>>(emptySet()) }
    var pickSongs by remember { mutableStateOf<List<Song>?>(null) }
    fun songKey(s: Song): String = "${s.source}-${s.sid}-${s.id}"
    Box(Modifier.fillMaxSize().background(c.background)) {
        Box(
            Modifier
                .matchParentSize()
                .background(c.background)
                .yumiBackdrop(detailBackdrop),
        ) {
        if (detail.cover.isNotBlank()) {
            AsyncImage(
                model = detail.cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.colorMatrix(
                    ColorMatrix().apply { setToSaturation(1.4f) },
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.15f
                        scaleY = 1.15f
                        alpha = if (c.isDark) 0.74f else 0.62f
                    }
                    .blur(48.dp),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to c.background.copy(alpha = 0.18f),
                            0.4f to c.background.copy(alpha = 0.50f),
                            1f to c.background.copy(alpha = 0.86f),
                        ),
                    )
                    .grainOverlay(0.035f),
            )
        }
        }

        CompositionLocalProvider(LocalGlassBackdrop provides detailBackdrop) {
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = if (wide) 40.dp else 20.dp,
                end = if (wide) 40.dp else 20.dp,
                top = statusTop + if (wide) 24.dp else 10.dp,
                bottom = bottomPadding + 82.dp,
            ),
        ) {
            item {
                Box(
                    Modifier
                        .revealOnEnter(index = 0, initialScale = 0.9f)
                        .size(42.dp)
                        .yumiPanel(21.dp, solid = c.surface.copy(alpha = 0.7f))
                        .liquidClickable(
                            onClick = onBack,
                            pressedScale = 0.90f,
                            glow = 0.10f,
                            radius = 21.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = c.text,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
                if (wide) {
                    Row(Modifier.revealOnEnter(index = 1, offsetY = 18.dp, initialScale = 0.97f), verticalAlignment = Alignment.Bottom) {
                        CoverArt(
                            url = detail.cover,
                            seed = detail.title,
                            modifier = Modifier.size(220.dp),
                            shape = RoundedCornerShape(26.dp),
                        )
                        Spacer(Modifier.width(26.dp))
                        DetailHead(detail = detail, onPlay = onPlay, modifier = Modifier.weight(1f))
                    }
                } else {
                    Column(Modifier.revealOnEnter(index = 1, offsetY = 18.dp, initialScale = 0.97f)) {
                        CoverArt(
                            url = detail.cover,
                            seed = detail.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(232.dp),
                            shape = RoundedCornerShape(26.dp),
                        )
                        Spacer(Modifier.height(18.dp))
                        DetailHead(detail = detail, onPlay = onPlay)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (detail.loading) {
                item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp)
                    }
                }
            } else if (detail.songs.isEmpty()) {
                item {
                    EmptyState(
                        title = if (detail.error != null) "这张歌单暂时打不开" else "歌单还是空的",
                        subtitle = detail.error ?: "去搜索里收几首歌进来吧",
                        modifier = Modifier.revealOnEnter(index = 2, initialScale = 0.97f),
                    )
                }
            } else {
                item {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            .revealOnEnter(index = 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label("${detail.songs.size} 首曲目")
                    }
                }
                if (localEditable) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .yumiPanel(50.dp)
                                        .liquidClickable(onClick = { sortOpen = true }, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text("排序", style = MaterialTheme.typography.labelMedium, color = c.accent)
                                }
                                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                                    listOf(
                                        1 to "按歌名",
                                        2 to "按歌手",
                                        3 to "最新添加",
                                        4 to "最早添加",
                                    ).forEach { (mode, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = {
                                                sortOpen = false
                                                onSortSongs(mode)
                                            },
                                        )
                                    }
                                }
                            }
                            SortPill(
                                text = if (reorder) "排序中" else "调整顺序",
                                active = reorder,
                                onClick = {
                                    reorder = !reorder
                                    if (reorder) manage = false
                                },
                            )
                            Spacer(Modifier.weight(1f))
                            SortPill(
                                text = if (manage) "完成" else "批量管理",
                                active = manage,
                                onClick = {
                                    manage = !manage
                                    if (manage) reorder = false
                                    if (!manage) selected = emptySet()
                                },
                            )
                        }
                    }
                    if (manage) {
                        item {
                            val chosen = detail.songs.filter { songKey(it) in selected }
                            BatchActionBar(
                                total = detail.songs.size,
                                selectedCount = selected.size,
                                onSelectAll = {
                                    selected = if (selected.size == detail.songs.size) emptySet()
                                    else detail.songs.map { songKey(it) }.toSet()
                                },
                                actions = listOf(
                                    BatchAction("加入歌单", chosen.isNotEmpty()) { pickSongs = chosen },
                                    BatchAction("收藏所选", chosen.isNotEmpty()) {
                                        onAddFavorites(chosen)
                                        selected = emptySet()
                                    },
                                    BatchAction("下载", chosen.isNotEmpty()) { onDownloadSongs(chosen) },
                                    BatchAction("移出歌单", chosen.isNotEmpty()) {
                                        onRemoveSongs(chosen)
                                        selected = emptySet()
                                    },
                                ),
                            )
                        }
                    }
                }
                items(detail.songs, key = { "${it.source}-${it.sid}-${it.id}" }) { song ->
                    val removeAction: (() -> Unit)? = if (onRemove != null) {
                        { onRemove(song) }
                    } else null
                    val idx = detail.songs.indexOf(song)
                    SongRow(
                        song = song,
                        isCurrent = player.song?.id == song.id,
                        isPlaying = player.playing && player.song?.id == song.id,
                        isFavorite = favorites.any { it.id == song.id },
                        index = idx,
                        modifier = Modifier.animateItem().revealOnEnter(
                            index = idx.coerceAtMost(8),
                            offsetY = 10.dp,
                        ),
                        selected = songKey(song) in selected,
                        onToggleSelect = if (localEditable && manage) {
                            {
                                val k = songKey(song)
                                selected = if (k in selected) selected - k else selected + k
                            }
                        } else null,
                        onMoveUp = if (localEditable && reorder && !manage && idx > 0) ({ onMoveSong(idx, idx - 1) }) else null,
                        onMoveDown = if (localEditable && reorder && !manage && idx < detail.songs.lastIndex) ({ onMoveSong(idx, idx + 1) }) else null,
                        onTap = {
                            onPlay(detail.songs, if (idx >= 0) idx else 0)
                        },
                        onFavorite = { onToggleFavorite(song) },
                        onLongPress = if (removeAction != null) null else ({ onLongPress(song) }),
                        onRemove = removeAction,
                    )
                }
            }
        }

        MiniPlayer(
            state = player,
            progressFlow = progressFlow,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = if (wide) 40.dp else 20.dp, vertical = 8.dp),
            onOpen = onOpenPlayer,
            onToggle = onToggle,
            onNext = onNext,
            onPrevious = onPrevious,
            isFavorite = player.song?.let { now -> favorites.any { it.id == now.id } } == true,
            onFavorite = { player.song?.let(onToggleFavorite) },
        )
        pickSongs?.let { songs ->
            PlaylistPickDialog(
                playlists = playlists,
                songs = songs,
                onDismiss = { pickSongs = null },
                onPick = { name ->
                    onAddToPlaylist(name, songs)
                    pickSongs = null
                },
            )
        }
        }
        }
    }
}

@Composable
private fun DetailHead(
    detail: CollectionDetail,
    onPlay: (List<Song>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    var shareTarget by remember { mutableStateOf<ShareContent?>(null) }
    Column(modifier) {
        Label(
            detail.label.ifBlank {
                if (detail.localPlaylist != null) "My Playlist" else "Netease Playlist"
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = detail.title,
            style = MaterialTheme.typography.displaySmall,
            color = c.text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (detail.subtitle.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = detail.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textDim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(c.accent)
                    .liquidClickable(
                        onClick = { onPlay(detail.songs, 0) },
                        enabled = detail.songs.isNotEmpty(),
                        pressedScale = 0.92f,
                        glow = 0.12f,
                        radius = 50.dp,
                    )
                    .padding(horizontal = 18.dp, vertical = 11.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = c.accentInk,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "播放全部",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accentInk,
                    )
                }
            }
            if (detail.songs.isNotEmpty()) {
                Box(
                    Modifier
                        .yumiPanel(50.dp, solid = c.surface.copy(alpha = 0.7f))
                        .liquidClickable(
                            onClick = {
                                val start = (0 until detail.songs.size).random()
                                onPlay(detail.songs, start)
                            },
                            pressedScale = 0.92f,
                            glow = 0.08f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) {
                    Text(
                        "随机一首",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.text,
                    )
                }
                Box(
                    Modifier
                        .yumiPanel(50.dp, solid = c.surface.copy(alpha = 0.7f))
                        .liquidClickable(
                            onClick = {
                                shareTarget = ShareContent.PlaylistItem(detail.title, detail.songs)
                            },
                            pressedScale = 0.92f,
                            glow = 0.08f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "分享",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.text,
                        )
                    }
                }
            }
        }
            shareTarget?.let {
                ShareChoiceSheet(target = it, onDismiss = { shareTarget = null })
            }
    }
}
