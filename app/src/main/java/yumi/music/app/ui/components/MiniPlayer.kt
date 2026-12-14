package yumi.music.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import yumi.music.app.design.LiquidSheen
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.seedTint
import yumi.music.app.design.yumiColors
import yumi.music.app.playback.PlaybackUiState

/**
 * 悬浮迷你播放器：半透明玻璃 + 顶部 1px 进度线。
 * 点击封面区域进入全屏播放；右侧只保留播放/下一首，避免车机误触。
 */
@Composable
fun MiniPlayer(
    state: PlaybackUiState,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
) {
    val c = yumiColors
    AnimatedVisibility(
        visible = state.song != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier,
    ) {
        val song = state.song ?: return@AnimatedVisibility
        val glass = LocalGlassEnabled.current
        val tint = seedTint(song.name + song.artist, c.isDark)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (glass) {
                        Modifier.liquidGlass(c.isDark, 22.dp, 1f, tint)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(c.surface.copy(alpha = 0.94f))
                            .border(1.dp, c.hairline, RoundedCornerShape(22.dp))
                    },
                ),
        ) {
            if (glass) {
                LiquidSheen(Modifier.matchParentSize(), 22.dp)
            }
            // 顶部进度
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(state.progress)
                        .height(2.dp)
                        .background(c.accent),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidClickable(
                        onClick = onOpen,
                        pressedScale = 0.99f,
                        glow = 0.06f,
                        radius = 22.dp,
                    )
                    .padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(
                    url = song.picUrl,
                    seed = song.name + song.artist,
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(12.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = song.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.loading) {
                            Text(
                                text = "缓冲中",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.accent,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = song.artist.ifBlank { "未知歌手" },
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onPrevious != null) {
                    RoundIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一首",
                        size = 34.dp,
                        tint = c.textDim,
                        onClick = onPrevious,
                    )
                }
                RoundIconButton(
                    icon = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.playing) "暂停" else "播放",
                    size = 38.dp,
                    tint = c.accentInk,
                    background = c.accent,
                    onClick = onToggle,
                )
                RoundIconButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "下一首",
                    size = 34.dp,
                    tint = c.textDim,
                    onClick = onNext,
                )
                if (onFavorite != null) {
                    RoundIconButton(
                        icon = if (isFavorite) Icons.Rounded.Favorite
                        else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isFavorite) "取消收藏" else "收藏",
                        size = 34.dp,
                        tint = if (isFavorite) c.ember else c.textDim,
                        onClick = onFavorite,
                    )
                }
            }
        }
    }
}

@Composable
fun ProgressHairline(progress: Float, modifier: Modifier = Modifier) {
    val c = yumiColors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(c.hairline),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(2.dp)
                .background(c.accent),
        )
    }
}

@Composable
fun TinyDot(color: Color, size: Int = 5) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color),
    )
}
