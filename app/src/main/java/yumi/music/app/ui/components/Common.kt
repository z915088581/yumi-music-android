package yumi.music.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import yumi.music.app.design.LocalAmbientMotionPaused
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.grainOverlay
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.liquidLongClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.model.Song
import kotlin.math.abs

/** 根据任意字符串生成稳定的双色封面占位，避免灰块。 */
fun artworkBrush(seed: String): Brush {
    val palette = listOf(
        Color(0xFF3A2A1C), Color(0xFF23301F), Color(0xFF1D2A33),
        Color(0xFF33202A), Color(0xFF2D2B18), Color(0xFF202833),
    )
    val second = listOf(
        Color(0xFF7A5230), Color(0xFF4C6A3D), Color(0xFF3B5C70),
        Color(0xFF6E3A4E), Color(0xFF6E642A), Color(0xFF3D526E),
    )
    val i = abs(seed.hashCode()) % palette.size
    return Brush.linearGradient(listOf(palette[i], second[i]))
}

@Composable
fun CoverArt(
    url: String?,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    showNote: Boolean = true,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(artworkBrush(seed))
            .grainOverlay(0.07f),
        contentAlignment = Alignment.Center,
    ) {
        if (showNote && url.isNullOrBlank()) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxSize(0.36f),
            )
        }
        if (!url.isNullOrBlank()) {
            val context = LocalContext.current
            AsyncImage(
                model = remember(url) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .crossfade(140)
                        .build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 底部压暗，让叠在封面上的文字可读
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.55f),
                        ),
                    )
                },
        )
    }
}

@Composable
fun PlayingBars(
    playing: Boolean,
    color: Color = yumiColors.accent,
    modifier: Modifier = Modifier,
) {
    // 暂停/被播放页盖住时不要创建无限动画，更不要每帧重组布局。
    if (!playing || LocalAmbientMotionPaused.current) {
        Box(
            modifier
                .size(11.5.dp, 14.dp)
                .drawBehind {
                    drawPlayingBars(color, 0.35f, 0.6f, 0.25f)
                },
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "bars")
    val a = transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "a",
    )
    val b = transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(360), RepeatMode.Reverse),
        label = "b",
    )
    val c = transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(480), RepeatMode.Reverse),
        label = "c",
    )
    Box(
        modifier
            .size(11.5.dp, 14.dp)
            .drawBehind {
                // 只在绘制阶段读取动画值，避免每帧重组与重新测量三根竖条。
                drawPlayingBars(color, a.value, b.value, c.value)
            },
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlayingBars(
    color: Color,
    a: Float,
    b: Float,
    c: Float,
) {
    val barWidth = 2.5.dp.toPx()
    val gap = 2.dp.toPx()
    val heights = floatArrayOf(a, b, c)
    for (i in 0..2) {
        val h = (size.height * heights[i]).coerceAtLeast(barWidth)
        drawRoundRect(
            color = color,
            topLeft = Offset(i * (barWidth + gap), size.height - h),
            size = Size(barWidth, h),
            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
        )
    }
}

@Composable
fun SectionHeader(
    kicker: String,
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = yumiColors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = kicker.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = c.accent,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = c.text,
            )
        }
        if (action != null && onAction != null) {
            Text(
                text = action,
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .liquidClickable(
                        onClick = onAction,
                        pressedScale = 0.92f,
                        glow = 0.07f,
                        radius = 50.dp,
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
fun YumiPill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = yumiColors
    val bg by animateColorAsState(
        if (selected) c.accent else Color.Transparent,
        label = "pillBg",
    )
    val fg by animateColorAsState(
        if (selected) c.accentInk else c.textDim,
        label = "pillFg",
    )
    val glass = LocalGlassEnabled.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .then(
                if (glass && !selected) {
                    Modifier.liquidGlass(c.isDark, 50.dp, 0.9f)
                } else {
                    Modifier.background(bg)
                },
            )
            .border(
                width = 1.dp,
                color = if (selected) Color.Transparent else c.hairline,
                shape = RoundedCornerShape(50),
            )
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.94f,
                glow = 0.10f,
                radius = 50.dp,
            )
            .padding(horizontal = 15.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
        )
    }
}

/** 播放/暂停图标：放大淡入 + 轻微旋转替换，不再硬切。 */
@Composable
fun AnimatedPlayPauseIcon(
    playing: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    AnimatedContent(
        targetState = playing,
        modifier = modifier,
        transitionSpec = {
            ContentTransform(
                targetContentEnter = fadeIn(tween(130)) + scaleIn(tween(170), initialScale = 0.62f),
                initialContentExit = fadeOut(tween(90)) + scaleOut(tween(120), targetScale = 0.68f),
                sizeTransform = null,
            )
        },
        label = "play-pause-icon",
    ) { isPlaying ->
        Icon(
            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (isPlaying) "暂停" else "播放",
            tint = tint,
            modifier = Modifier.size(size),
        )
    }
}

/** 收藏按钮：颜色渐变 + 点击时爱心弹出再回弹。 */
@Composable
fun FavoriteIconButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    activeTint: Color = yumiColors.ember,
    inactiveTint: Color = yumiColors.textFaint,
) {
    val tint by animateColorAsState(
        targetValue = if (isFavorite) activeTint else inactiveTint,
        animationSpec = tween(220),
        label = "favorite-tint",
    )
    val pop = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(isFavorite) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        pop.snapTo(1f)
        pop.animateTo(1.34f, tween(90, easing = FastOutSlowInEasing))
        pop.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 520f))
    }
    Box(modifier.graphicsLayer {
        scaleX = pop.value
        scaleY = pop.value
    }) {
        RoundIconButton(
            icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (isFavorite) "取消收藏" else "收藏",
            size = size,
            tint = tint,
            onClick = onClick,
        )
    }
}

@Composable
fun RoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    tint: Color = Color.Unspecified,
    background: Color = Color.Transparent,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.93f,
                glow = 0.12f,
                radius = size / 2,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (tint == Color.Unspecified) c.text else tint,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    index: Int? = null,
    onTap: () -> Unit,
    onFavorite: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    showSourceBadge: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val c = yumiColors
    val titleColor by animateColorAsState(
        if (isCurrent) c.accent else c.text,
        label = "songTitle",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (onToggleSelect != null) {
                    Modifier.liquidClickable(
                        onClick = onToggleSelect,
                        pressedScale = 0.985f,
                        glow = 0.04f,
                        radius = 16.dp,
                    )
                } else {
                    Modifier.liquidLongClickable(
                        onClick = onTap,
                        onLongClick = onLongPress ?: {},
                        pressedScale = 0.985f,
                        glow = 0.05f,
                        radius = 16.dp,
                    )
                },
            )
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(24.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (onToggleSelect != null) {
                val checkBg by animateColorAsState(
                    if (selected) c.accent else Color.Transparent,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
                    label = "songCheckBg",
                )
                val checkBorder by animateColorAsState(
                    if (selected) c.accent else c.hairline,
                    animationSpec = tween(180),
                    label = "songCheckBorder",
                )
                val checkScale by animateFloatAsState(
                    if (selected) 1f else 0f,
                    animationSpec = spring(dampingRatio = 0.48f, stiffness = 620f),
                    label = "songCheckScale",
                )
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(checkBg)
                        .border(1.4.dp, checkBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = if (selected) "已选中" else "未选中",
                        tint = c.accentInk,
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer {
                                scaleX = checkScale
                                scaleY = checkScale
                                alpha = checkScale.coerceIn(0f, 1f)
                            },
                    )
                }
            } else if (isCurrent) {
                PlayingBars(playing = isPlaying)
            } else if (index != null) {
                Text(
                    text = (index + 1).toString().padStart(2, '0'),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textFaint,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        CoverArt(
            url = song.picUrl,
            seed = song.name + song.artist,
            modifier = Modifier.size(44.dp),
            shape = RoundedCornerShape(11.dp),
            showNote = true,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = song.name.ifBlank { "未知曲目" },
                style = MaterialTheme.typography.titleSmall,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = song.artist.ifBlank { "未知歌手" },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showSourceBadge && song.sourceName().isNotEmpty()) {
                    Spacer(Modifier.width(7.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(c.accent.copy(alpha = 0.10f))
                            .border(
                                0.5.dp,
                                c.accent.copy(alpha = 0.30f),
                                RoundedCornerShape(5.dp),
                            )
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = song.sourceName(),
                            style = MaterialTheme.typography.labelSmall,
                            color = c.accent,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                } else if (song.sourceName().isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = song.sourceName(),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textFaint,
                        fontSize = 8.5.sp,
                    )
                }
            }
        }
        if (onMoveUp != null || onMoveDown != null) {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                RoundIconButton(
                    icon = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "上移",
                    size = 26.dp,
                    tint = if (onMoveUp != null) c.accent else c.textFaint.copy(alpha = 0.35f),
                    onClick = onMoveUp ?: {},
                )
                RoundIconButton(
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "下移",
                    size = 26.dp,
                    tint = if (onMoveDown != null) c.accent else c.textFaint.copy(alpha = 0.35f),
                    onClick = onMoveDown ?: {},
                )
            }
        } else if (onToggleSelect == null) {
            Text(
                text = song.durationText(),
                style = MaterialTheme.typography.labelMedium,
                color = c.textFaint,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            if (onFavorite != null) {
                FavoriteIconButton(
                    isFavorite = isFavorite,
                    size = 34.dp,
                    onClick = onFavorite,
                )
            }
            if (onRemove != null) {
                RoundIconButton(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = "从歌单移除",
                    size = 32.dp,
                    tint = c.ember,
                    onClick = onRemove,
                )
            }
        }
    }
}

/**
 * 悬浮定位：固定贴在列表右下角，比行内图标更稳，滚动时一直可点。
 * 只在当前播放歌曲确实位于这张列表里时出现。
 */
@Composable
fun LocateFab(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.72f, stiffness = 520f), initialScale = 0.82f),
        exit = fadeOut(tween(120)) + scaleOut(tween(150), targetScale = 0.86f),
    ) {
        Box(
            Modifier
                .size(46.dp)
                .yumiPanel(23.dp, solid = c.surface.copy(alpha = 0.88f))
                .border(0.6.dp, c.hairline, CircleShape)
                .liquidClickable(
                    onClick = onClick,
                    pressedScale = 0.90f,
                    glow = 0.10f,
                    radius = 23.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.MyLocation,
                contentDescription = "定位当前歌曲",
                tint = c.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = yumiColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "◌",
            style = MaterialTheme.typography.displaySmall,
            color = c.accent,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = c.text,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = c.textDim,
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            YumiPill(text = action, selected = true, onClick = onAction)
        }
    }
}

@Composable
fun Label(text: String, color: Color = yumiColors.textFaint, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = modifier,
    )
}

fun formatTime(ms: Int): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val m = total / 60
    val s = total % 60
    return "$m:${s.toString().padStart(2, '0')}"
}

/** 叠在封面上的细线框，强调「唱片内页」的印刷感。 */
fun Modifier.insetHairline(color: Color, inset: Dp = 8.dp): Modifier = this.drawWithContent {
    drawContent()
    val stroke = 1.dp.toPx()
    drawRect(
        color = color,
        topLeft = Offset(inset.toPx(), inset.toPx()),
        size = androidx.compose.ui.geometry.Size(
            size.width - inset.toPx() * 2,
            size.height - inset.toPx() * 2,
        ),
        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
    )
}
