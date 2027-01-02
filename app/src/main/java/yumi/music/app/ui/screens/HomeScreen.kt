package yumi.music.app.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yumi.music.app.HomeUiState
import yumi.music.app.Tab
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.shimmer
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.playback.PlaybackUiState
import yumi.music.app.scan.ScanActivity
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.EmptyState
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.PlayingBars
import yumi.music.app.ui.components.SectionHeader
import yumi.music.app.ui.components.SongRow
import yumi.music.app.ui.components.AnimatedPlayPauseIcon
import yumi.music.model.CatalogItem
import yumi.music.model.Song
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun HomeScreen(
    home: HomeUiState,
    player: PlaybackUiState,
    favorites: List<Song>,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    locateTick: Int = 0,
    locateEnabled: Boolean = true,
    onLocateMiss: () -> Unit = {},
    onSelectTab: (Tab) -> Unit,
    onOpenPlayer: () -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onOpenPlaylist: (CatalogItem) -> Unit,
    onRefresh: () -> Unit,
) {
    val c = yumiColors
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val listState = rememberLazyListState()
    yumi.music.app.design.TrackLegacyDock(listState)
    val scope = rememberCoroutineScope()
    val topSongs = home.feed.songs
    val heroSong = player.song ?: home.recent.firstOrNull() ?: topSongs.firstOrNull()
    val heroLabel = when {
        player.song != null -> "正在播放"
        home.recent.isNotEmpty() -> "继续聆听"
        else -> "今日主推"
    }
    val greeting = remember { greetingText() }
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    val columns = if (wide) 4 else 2
    val playlistRows = (home.feed.playlists.size + columns - 1) / columns
    val recentOffset = 1 +
            (if (home.loading) 1 else if (topSongs.isNotEmpty()) 2 else 0) +
            (if (playlistRows > 0) 1 + playlistRows else 0) + 1
    val recentCurrent = player.song?.let { cur ->
        home.recent.indexOfFirst { it.id == cur.id }
    } ?: -1
    var seenLocate by remember { mutableStateOf(locateTick) }
    LaunchedEffect(locateTick, locateEnabled) {
        if (locateTick != seenLocate) {
            seenLocate = locateTick
            if (!locateEnabled) return@LaunchedEffect
            if (recentCurrent >= 0) {
                listState.animateScrollToItem((recentOffset + recentCurrent).coerceAtLeast(0))
            } else onLocateMiss()
        }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = if (wide) 36.dp else 18.dp,
            end = if (wide) 36.dp else 18.dp,
            top = statusTop + if (wide) 26.dp else 12.dp,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(if (wide) 26.dp else 20.dp),
    ) {
        item {
            AnimatedVisibility(
                visible = entered,
                enter = fadeIn(tween(600)) + slideInVertically(tween(600)) { it / 6 },
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("YUMI MUSIC · 余烬电台", color = c.accent, modifier = Modifier.weight(1f))
                        val context = LocalContext.current
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .yumiPanel(
                                        50.dp,
                                        tint = c.accent.copy(alpha = 0.16f),
                                        solid = c.accent.copy(alpha = 0.13f),
                                    )
                                    .border(1.dp, c.accent.copy(alpha = 0.32f), CircleShape)
                                    .liquidClickable(
                                        onClick = {
                                            context.startActivity(Intent(context, ScanActivity::class.java))
                                        },
                                        pressedScale = 0.92f,
                                        glow = 0.10f,
                                        radius = 50.dp,
                                    )
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.QrCodeScanner,
                                        contentDescription = null,
                                        tint = c.accent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("扫一扫", style = MaterialTheme.typography.labelMedium, color = c.accent)
                                }
                            }
                            Box(
                                Modifier
                                    .yumiPanel(50.dp, solid = c.surface)
                                    .liquidClickable(
                                        onClick = { onSelectTab(Tab.Search) },
                                        pressedScale = 0.92f,
                                        glow = 0.10f,
                                        radius = 24.dp,
                                    )
                                    .border(1.dp, c.hairline, CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = c.textDim,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("搜索", style = MaterialTheme.typography.labelMedium, color = c.textDim)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(if (wide) 14.dp else 10.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = greeting,
                                style = MaterialTheme.typography.labelMedium,
                                color = c.textFaint,
                            )
                            Text(
                                text = "把夜晚\n调成一首歌。",
                                style = if (wide) MaterialTheme.typography.displaySmall
                                else MaterialTheme.typography.headlineMedium,
                                color = c.text,
                            )
                        }
                        if (wide && heroSong != null) {
                            HeroCard(
                                song = heroSong,
                                label = heroLabel,
                                playing = player.playing && player.song?.id == heroSong.id,
                                onOpen = onOpenPlayer,
                                onPlay = {
                                    if (player.song?.id == heroSong.id) onOpenPlayer()
                                    else {
                                        val list = home.recent.ifEmpty { topSongs }
                                        val i = list.indexOfFirst { it.id == heroSong.id }
                                        onPlaySongs(list, if (i >= 0) i else 0)
                                    }
                                },
                                modifier = Modifier.width(300.dp),
                            )
                        }
                    }
                    if (!wide && heroSong != null) {
                        Spacer(Modifier.height(16.dp))
                        HeroCard(
                            song = heroSong,
                            label = heroLabel,
                            playing = player.playing && player.song?.id == heroSong.id,
                            onOpen = onOpenPlayer,
                            onPlay = {
                                if (player.song?.id == heroSong.id) onOpenPlayer()
                                else {
                                    val list = home.recent.ifEmpty { topSongs }
                                    val i = list.indexOfFirst { it.id == heroSong.id }
                                    onPlaySongs(list, if (i >= 0) i else 0)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        if (home.loading) {
            item { HomeSkeleton(wide, Modifier.revealOnEnter(index = 1)) }
        } else if (topSongs.isNotEmpty()) {
            item {
                SectionHeader(
                    kicker = "Chart",
                    title = "此刻热播",
                    action = "全部播放",
                    onAction = { onPlaySongs(topSongs, 0) },
                    modifier = Modifier.revealOnEnter(index = 1),
                )
            }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(topSongs.take(12), key = { _, it -> "${it.source}-${it.sid}-${it.id}" }) { index, song ->
                        val playing = player.song?.id == song.id && player.playing
                        SongCard(
                            song = song,
                            playing = playing,
                            width = if (wide) 168.dp else 130.dp,
                            onClick = {
                                val i = topSongs.indexOf(song)
                                onPlaySongs(topSongs, if (i >= 0) i else 0)
                            },
                            modifier = Modifier.revealOnEnter(index = index, offsetY = 12.dp, initialScale = 0.96f),
                        )
                    }
                }
            }
        }

        if (home.feed.playlists.isNotEmpty()) {
            item {
                SectionHeader(
                    kicker = "Playlists",
                    title = "编辑的手选",
                    action = "刷新",
                    onAction = onRefresh,
                    modifier = Modifier.revealOnEnter(index = 2),
                )
            }
            itemsIndexed(home.feed.playlists.chunked(columns)) { rowIndex, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth().revealOnEnter(
                        index = 3 + rowIndex,
                        offsetY = 14.dp,
                        initialScale = 0.97f,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    rowItems.forEach { item ->
                        PlaylistCard(
                            item = item,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenPlaylist(item) },
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        if (home.recent.isNotEmpty()) {
            item {
                SectionHeader(kicker = "History", title = "最近听过", modifier = Modifier.revealOnEnter(index = 3))
            }
            itemsIndexed(home.recent.take(6), key = { _, it -> "recent-${it.source}-${it.sid}-${it.id}" }) { index, song ->
                SongRow(
                    song = song,
                    modifier = Modifier.revealOnEnter(index = index, offsetY = 10.dp),
                    isCurrent = player.song?.id == song.id,
                    isPlaying = player.playing && player.song?.id == song.id,
                    isFavorite = favorites.any { it.id == song.id },
                    onTap = {
                        val list = home.recent
                        val i = list.indexOf(song)
                        onPlaySongs(list, if (i >= 0) i else 0)
                    },
                    onFavorite = { onToggleFavorite(song) },
                )
            }
        }

        if (home.error != null && topSongs.isEmpty() && home.feed.playlists.isEmpty()) {
            item {
                EmptyState(
                    title = "暂时没有连上电波",
                    subtitle = home.error,
                    action = "重试",
                    onAction = onRefresh,
                    modifier = Modifier.revealOnEnter(index = 2),
                )
            }
        }

        item {
            Column(Modifier.padding(top = 8.dp).revealOnEnter(index = 4)) {
                Text(
                    text = "YUMI 2.0 · Afterglow",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textFaint,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "五家官方音源 · 原车机播放内核",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textFaint,
                )
                if (home.updatedAt > 0L) {
                    Spacer(Modifier.height(2.dp))
                    val time = remember(home.updatedAt) {
                        java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(home.updatedAt))
                    }
                    Text(
                        text = "每 5 分钟自动刷新 · 最近更新 $time",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textFaint,
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun HeroCard(
    song: Song,
    label: String,
    playing: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Box(
        modifier = modifier
            .height(168.dp)
            .yumiPanel(24.dp)
            .liquidClickable(
                onClick = onOpen,
                pressedScale = 0.98f,
                glow = 0.09f,
                radius = 24.dp,
            ),
    ) {
        AnimatedContent(
            targetState = song,
            contentKey = { "${it.source}-${it.id}" },
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(170)) + scaleIn(tween(210), initialScale = 1.02f),
                    initialContentExit = fadeOut(tween(110)),
                    sizeTransform = null,
                )
            },
            modifier = Modifier.fillMaxSize(),
            label = "hero-cover",
        ) { current ->
            Box(Modifier.fillMaxSize()) {
                CoverArt(
                    url = current.picUrl,
                    seed = current.name + current.artist,
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(24.dp),
                    showNote = true,
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.05f),
                                0.55f to Color.Black.copy(alpha = 0.15f),
                                1f to Color.Black.copy(alpha = 0.82f),
                            ),
                        ),
                )
            }
        }
        AnimatedContent(
            targetState = song,
            contentKey = { "${it.source}-${it.id}" },
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(130)) + slideInHorizontally(tween(160)) { it / 14 },
                    initialContentExit = fadeOut(tween(90)) + slideOutHorizontally(tween(120)) { -it / 16 },
                    sizeTransform = null,
                )
            },
            modifier = Modifier.align(Alignment.BottomStart).padding(15.dp),
            label = "hero-text",
        ) { current ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (playing) {
                        PlayingBars(playing = true, color = c.accent)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.accent,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = current.name.ifBlank { "未知曲目" },
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${current.artist.ifBlank { "未知歌手" }} · ${current.sourceName()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
                .size(42.dp)
                .clip(CircleShape)
                .background(c.accent)
                .liquidClickable(
                    onClick = onPlay,
                    pressedScale = 0.90f,
                    glow = 0.16f,
                    radius = 21.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedPlayPauseIcon(
                playing = playing,
                tint = c.accentInk,
                size = 24.dp,
            )
        }
    }
}

@Composable
private fun SongCard(
    song: Song,
    playing: Boolean,
    width: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Column(
        modifier = modifier
            .width(width)
            .clip(RoundedCornerShape(18.dp))
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.97f,
                glow = 0.06f,
                radius = 18.dp,
            ),
    ) {
        Box {
            CoverArt(
                url = song.picUrl,
                seed = song.name + song.artist,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(width),
                shape = RoundedCornerShape(18.dp),
            )
            if (playing) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(c.accent)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    PlayingBars(playing = true, color = c.accentInk)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = song.name,
            style = MaterialTheme.typography.titleSmall,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = song.artist,
            style = MaterialTheme.typography.bodySmall,
            color = c.textDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaylistCard(
    item: CatalogItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.97f,
                glow = 0.06f,
                radius = 20.dp,
            ),
    ) {
        CoverArt(
            url = item.picUrl,
            seed = item.name ?: "playlist",
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = RoundedCornerShape(20.dp),
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.name ?: "歌单",
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Rounded.ArrowOutward,
                contentDescription = null,
                tint = c.textFaint,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = item.desc ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = c.textFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeSkeleton(wide: Boolean, modifier: Modifier = Modifier) {
    val c = yumiColors
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(if (wide) 4 else 2) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(150.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .yumiPanel(22.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            repeat(3) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .height(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .yumiPanel(16.dp, solid = c.surface),
                )
            }
        }
        // 整块骨架屏只跑一支流光动画，不再给每个占位卡片各开一条无限动画。
        Box(Modifier.matchParentSize().shimmer())
    }
}

private fun greetingText(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..10 -> "早安，今天想听什么？"
        in 11..17 -> "下午好，给耳朵放个假"
        in 18..22 -> "晚上好，夜还很长"
        else -> "凌晨了，音量调小一点"
    }
}
