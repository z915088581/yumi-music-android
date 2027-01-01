package yumi.music.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import yumi.music.app.design.LiquidSheen
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.seedTint
import yumi.music.app.design.yumiColors
import yumi.music.app.playback.PlaybackProgress
import yumi.music.app.playback.PlaybackUiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 悬浮迷你播放器：半透明玻璃；播放进度以播放/暂停按钮外圈圆环呈现。
 * 点击卡片进入全屏播放；左右滑动切歌（左滑下一曲、右滑上一曲）；
 * 卡片上只保留播放/暂停一个按钮，不再显示滑动手势文字。
 */
@Composable
fun MiniPlayer(
    state: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>? = null,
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
        enter = slideInVertically(spring(dampingRatio = 0.82f, stiffness = 360f)) { it } +
            fadeIn(tween(220)) + androidx.compose.animation.scaleIn(
                spring(dampingRatio = 0.78f, stiffness = 420f), initialScale = 0.94f,
            ),
        exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(160)),
        modifier = modifier,
    ) {
        val song = state.song ?: return@AnimatedVisibility
        val glass = LocalGlassEnabled.current
        val tint = seedTint(song.name + song.artist, c.isDark)
        val swipeNext by rememberUpdatedState(onNext)
        val swipePrevious by rememberUpdatedState(onPrevious)
        val swipeThreshold = with(LocalDensity.current) { 52.dp.toPx() }
        var swipeTotal by remember { mutableFloatStateOf(0f) }
        val swipeScope = rememberCoroutineScope()
        fun springBack() {
            swipeScope.launch {
                animate(swipeTotal, 0f, animationSpec = spring(dampingRatio = 0.66f, stiffness = 460f)) { v, _ ->
                    swipeTotal = v
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = swipeTotal
                    alpha = (1f - kotlin.math.abs(swipeTotal) / 520f).coerceIn(0.55f, 1f)
                    rotationZ = (swipeTotal / 42f).coerceIn(-4f, 4f)
                }
                .pointerInput(song.id) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeTotal = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            swipeTotal += dragAmount
                            change.consume()
                        },
                        onDragEnd = {
                            when {
                                swipeTotal <= -swipeThreshold -> swipeNext()
                                swipeTotal >= swipeThreshold && swipePrevious != null -> swipePrevious?.invoke()
                            }
                            springBack()
                        },
                        onDragCancel = { springBack() },
                    )
                }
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
                    AnimatedContent(
                        targetState = song,
                        contentKey = { "${it.source}-${it.id}" },
                        transitionSpec = {
                            ContentTransform(
                                targetContentEnter = fadeIn(tween(120)) + slideInHorizontally(tween(150)) { it / 10 },
                                initialContentExit = fadeOut(tween(80)) + slideOutHorizontally(tween(100)) { -it / 12 },
                                sizeTransform = null,
                            )
                        },
                        label = "mini-song",
                    ) { current ->
                        Column {
                            Text(
                                text = current.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AnimatedVisibility(
                                    visible = state.loading,
                                    enter = fadeIn(tween(160)),
                                    exit = fadeOut(tween(140)),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "缓冲中",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.accent,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                }
                                Text(
                                    text = current.artist.ifBlank { "未知歌手" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                MiniPlayRing(
                    playing = state.playing,
                    progressFlow = progressFlow,
                    onToggle = onToggle,
                )
            }
        }
    }
}

@Composable
private fun MiniPlayRing(
    playing: Boolean,
    progressFlow: StateFlow<PlaybackProgress>?,
    onToggle: () -> Unit,
) {
    val c = yumiColors
    // 只让这枚小按钮订阅 400ms 进度，播放中不再带着迷你播放器整行重组。
    val progressState = progressFlow?.collectAsStateWithLifecycle()
    val target = progressState?.value?.progress?.coerceIn(0f, 1f) ?: 0f
    val progressAnim by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(420),
        label = "miniProgress",
    )
    Box(
        Modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = c.hairline.copy(alpha = 0.75f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke),
            )
            val p = progressAnim.coerceIn(0f, 1f)
            if (p > 0f) {
                drawArc(
                    color = c.accent,
                    startAngle = -90f,
                    sweepAngle = 360f * p,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(c.accent)
                .liquidClickable(
                    onClick = onToggle,
                    pressedScale = 0.92f,
                    glow = 0.08f,
                    radius = 50.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedPlayPauseIcon(
                playing = playing,
                tint = c.accentInk,
                size = 20.dp,
            )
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
