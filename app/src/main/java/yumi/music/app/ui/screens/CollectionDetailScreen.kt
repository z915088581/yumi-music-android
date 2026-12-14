package yumi.music.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import coil.compose.AsyncImage
import yumi.music.app.CollectionDetail
import yumi.music.app.design.LocalGlassBackdrop
import yumi.music.app.design.grainOverlay
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.playback.PlaybackUiState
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
) {
    val c = yumiColors
    val detailBackdrop = rememberLayerBackdrop()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val currentSongIndex = remember(detail.songs, player.song?.id) {
        player.song?.let { now -> detail.songs.indexOfFirst { it.id == now.id } } ?: -1
    }
    Box(Modifier.fillMaxSize().background(c.background)) {
        Box(
            Modifier
                .matchParentSize()
                .background(c.background)
                .layerBackdrop(detailBackdrop),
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
                top = if (wide) 24.dp else 10.dp,
                bottom = bottomPadding + 82.dp,
            ),
        ) {
            item {
                Box(
                    Modifier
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
                    Row(verticalAlignment = Alignment.Bottom) {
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
                    Column {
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
                    )
                }
            } else {
                item {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label("${detail.songs.size} 首曲目")
                        Spacer(Modifier.weight(1f))
                        if (onRemove != null) {
                            Text(
                                "长按可移除",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textFaint,
                            )
                        }
                    }
                }
                items(detail.songs, key = { "${it.source}-${it.sid}-${it.id}" }) { song ->
                    val removeAction: (() -> Unit)? = if (onRemove != null) {
                        { onRemove(song) }
                    } else null
                    SongRow(
                        song = song,
                        isCurrent = player.song?.id == song.id,
                        isPlaying = player.playing && player.song?.id == song.id,
                        isFavorite = favorites.any { it.id == song.id },
                        index = detail.songs.indexOf(song),
                        modifier = Modifier.animateItem(),
                        onTap = {
                            val i = detail.songs.indexOf(song)
                            onPlay(detail.songs, if (i >= 0) i else 0)
                        },
                        onFavorite = { onToggleFavorite(song) },
                        onLongPress = removeAction ?: { onLongPress(song) },
                    )
                }
            }
        }

        if (currentSongIndex >= 0) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(
                        end = if (wide) 40.dp else 20.dp,
                        bottom = bottomPadding + 78.dp,
                    ),
            ) {
                Box(
                    Modifier
                        .yumiPanel(50.dp, solid = c.surface.copy(alpha = 0.82f))
                        .liquidClickable(
                            onClick = {
                                scope.launch {
                                    listState.animateScrollToItem(currentSongIndex + 2)
                                }
                            },
                            pressedScale = 0.92f,
                            glow = 0.08f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.MyLocation,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "定位当前",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.text,
                        )
                    }
                }
            }
        }

        MiniPlayer(
            state = player,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = if (wide) 40.dp else 20.dp, vertical = 8.dp),
            onOpen = onOpenPlayer,
            onToggle = onToggle,
            onNext = onNext,
        )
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
