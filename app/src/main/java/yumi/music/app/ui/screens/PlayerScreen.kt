package yumi.music.app.ui.screens

import android.os.Build

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import yumi.music.app.design.rememberYumiBackdrop
import yumi.music.app.design.yumiBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur as backdropBlur
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs
import yumi.music.MusicService
import yumi.music.ShareUtil
import yumi.music.app.design.grainOverlay
import yumi.music.app.design.LocalGlassBackdrop
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.LocalPlayerBackdrop
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.seedTint
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.playback.PlaybackProgress
import yumi.music.app.playback.PlaybackUiState
import yumi.music.app.ui.components.AnimatedPlayPauseIcon
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.EmptyState
import yumi.music.app.ui.components.FavoriteIconButton
import yumi.music.app.ui.components.PlayingBars
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.MiniPlayer
import yumi.music.app.ui.components.RoundIconButton
import yumi.music.app.ui.components.ShareChoiceSheet
import yumi.music.app.ui.components.ShareContent
import yumi.music.app.ui.components.YumiPill
import yumi.music.app.ui.components.formatTime
import yumi.music.model.Lyric
import yumi.music.model.Song
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    lyrics: List<Lyric>,
    isFavorite: Boolean,
    wide: Boolean,
    showQueue: Boolean,
    onClose: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Int) -> Unit,
    onCycleMode: () -> Unit,
    onToggleFavorite: () -> Unit,
    onQueueToggle: () -> Unit,
    onQueueClose: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    effectMode: Int = 0,
    onEffect: (Int) -> Unit = {},
    isDownloaded: Boolean = false,
    downloadProgress: Float = -1f,
    onDownload: () -> Unit = {},
    locateTick: Int = 0,
    locateEnabled: Boolean = true,
) {
    val c = yumiColors
    var shareTarget by remember { mutableStateOf<ShareContent?>(null) }
    var showEffects by remember { mutableStateOf(false) }
    var showFullLyrics by remember { mutableStateOf(false) }
    var pageDrag by remember { mutableFloatStateOf(0f) }
    var trackDir by remember { mutableIntStateOf(1) }
    val dragScope = rememberCoroutineScope()
    val song = state.song
    val pageTint = song?.let { seedTint(it.name + it.artist, c.isDark) } ?: c.accent
    val visible = remember { Animatable(0f) }
    // 横切歌曲不再给整页套 alpha+位移图层（会和播放页根图层叠加并搬动全部玻璃控件）：
    // 页面主体保持稳定，只让唱片/歌名按方向轻量入场，并叠一层通透扫光。
    val trackKey = song?.id
    val trackEnter = remember(trackKey) { Animatable(0f) }
    LaunchedEffect(trackKey) {
        if (trackKey == null) return@LaunchedEffect
        trackEnter.animateTo(1f, tween(210, easing = FastOutSlowInEasing))
    }
    val playerBackdrop = rememberYumiBackdrop()
    val ambientBackdrop = LocalPlayerBackdrop.current ?: LocalGlassBackdrop.current
    val dragThreshold = with(LocalDensity.current) { 118.dp.toPx() }
    val animatedNext: () -> Unit = { trackDir = 1; onNext() }
    val animatedPrevious: () -> Unit = { trackDir = -1; onPrevious() }
    BackHandler(enabled = showFullLyrics) { showFullLyrics = false }
    // 播放页本身就是一整块盖在应用上的毛玻璃：直接采样 Ambient 的虚化封面，重度模糊后铺满全屏
    val glassPane = LocalGlassEnabled.current &&
        ambientBackdrop != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    LaunchedEffect(Unit) {
        visible.animateTo(1f, tween(420))
    }
    var seenLocate by remember { mutableStateOf(locateTick) }
    LaunchedEffect(locateTick, locateEnabled) {
        if (locateTick != seenLocate) {
            seenLocate = locateTick
            if (!locateEnabled) return@LaunchedEffect
            if (!showQueue) onQueueToggle()
        }
    }

    CompositionLocalProvider(LocalGlassBackdrop provides playerBackdrop) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = visible.value * (1f - (pageDrag / 1800f).coerceIn(0f, 0.32f))
                translationY = pageDrag
            }
            .pointerInput(song?.id, showFullLyrics, wide, dragThreshold) {
                if (showFullLyrics) return@pointerInput
                var dragAllowed = false
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        // 只有封面/歌名/空白区下滑才退出；歌词列表留给滚动。
                        dragAllowed = offset.y < size.height * 0.62f &&
                            (!wide || offset.x < size.width * 0.48f)
                    },
                    onVerticalDrag = { change, amount ->
                        if (dragAllowed && (amount > 0f || pageDrag > 0f)) {
                            pageDrag = (pageDrag + amount).coerceAtLeast(0f)
                            change.consume()
                        }
                    },
                    onDragEnd = {
                        if (pageDrag > dragThreshold) {
                            dragScope.launch {
                                animate(pageDrag, size.height.toFloat(), animationSpec = tween(220)) { v, _ ->
                                    pageDrag = v
                                }
                                onClose()
                            }
                        } else {
                            dragScope.launch {
                                animate(pageDrag, 0f, animationSpec = tween(240)) { v, _ ->
                                    pageDrag = v
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        dragScope.launch {
                            animate(pageDrag, 0f, animationSpec = tween(200)) { v, _ ->
                                pageDrag = v
                            }
                        }
                    },
                )
            }
            .then(
                if (glassPane) {
                    Modifier.drawPlainBackdrop(
                        backdrop = ambientBackdrop!!,
                        shape = { RectangleShape },
                        effects = {
                            backdropBlur((if (c.isDark) 44f else 36f).dp.toPx())
                        },
                        exportedBackdrop = playerBackdrop,
                        onDrawBehind = {
                            // 兜底层：即使玻璃层没采到内容，也不会把主界面直接透出来
                            drawRect(
                                Brush.verticalGradient(
                                    listOf(
                                        pageTint.copy(alpha = 1f),
                                        c.background,
                                    ),
                                ),
                            )
                        },
                        onDrawSurface = {
                            // 磨砂的关键是这层奶白雾面：只模糊不加白，看上去仍是一张虚化照片
                            drawRect(Color.White.copy(alpha = if (c.isDark) 0.12f else 0.20f))
                            drawRect(
                                Brush.verticalGradient(
                                    listOf(
                                        c.background.copy(alpha = 0.08f),
                                        c.background.copy(alpha = 0.24f),
                                        c.background.copy(alpha = 0.54f),
                                    ),
                                ),
                            )
                            drawRect(
                                Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = if (c.isDark) 0.10f else 0.18f),
                                        Color.Transparent,
                                    ),
                                    center = Offset(size.width * 0.22f, size.height * 0.10f),
                                    radius = size.maxDimension * 0.55f,
                                ),
                            )
                        },
                    )
                } else {
                    Modifier.background(
                        Brush.verticalGradient(
                            listOf(
                                pageTint.copy(alpha = 0.78f),
                                c.background.copy(alpha = 0.92f),
                            ),
                        ),
                    )
                },
            ),
    ) {
        if (song == null) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyState(title = "还没有播放", subtitle = "从首页或搜索里挑一首歌吧")
                Text(
                    "返回",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .liquidClickable(
                            onClick = onClose,
                            pressedScale = 0.93f,
                            glow = 0.08f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
            return@Box
        }

        // 非整页玻璃时：本页封面虚化背景（面板折射这一层）
        if (!glassPane) {
        Box(
            Modifier
                .matchParentSize()
                .background(c.background)
                .yumiBackdrop(playerBackdrop),
        ) {
            // 旧系统的 blur 会被忽略，保留下面的渐变和色晕，避免未模糊封面遮挡歌词。
            if (playerBackdrop != null && song.picUrl.isNotBlank()) {
                AsyncImage(
                    model = song.picUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = ColorFilter.colorMatrix(
                        ColorMatrix().apply { setToSaturation(1.45f) },
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.18f
                            scaleY = 1.18f
                            alpha = if (c.isDark) 0.82f else 0.70f
                        }
                        .blur(46.dp),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to c.background.copy(alpha = 0.26f),
                            0.35f to c.background.copy(alpha = 0.52f),
                            1f to c.background.copy(alpha = 0.88f),
                        ),
                    )
                    .grainOverlay(0.04f),
            )
            val tint = seedTint(song.name + song.artist, c.isDark)
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            tint.copy(alpha = if (c.isDark) 0.30f else 0.22f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.86f, size.height * 0.10f),
                        radius = size.minDimension * 0.85f,
                    ),
                    radius = size.minDimension * 0.85f,
                    center = Offset(size.width * 0.86f, size.height * 0.10f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            c.ember.copy(alpha = if (c.isDark) 0.18f else 0.14f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.08f, size.height * 0.96f),
                        radius = size.minDimension * 0.8f,
                    ),
                    radius = size.minDimension * 0.8f,
                    center = Offset(size.width * 0.08f, size.height * 0.96f),
                )
            }
        }
        }

        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        ) {
            PlayerTopBar(
                source = song.sourceName(),
                mode = state.mode,
                onClose = onClose,
                onQueue = onQueueToggle,
                onCycleMode = onCycleMode,
                isDownloaded = isDownloaded,
                downloadProgress = downloadProgress,
                onDownload = onDownload,
                wide = wide,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val tight = maxHeight < 420.dp || (wide && maxWidth < 700.dp)
                val margin = when {
                    tight || maxWidth < 340.dp -> 12.dp
                    wide -> 32.dp
                    else -> 22.dp
                }
                // 横切歌曲过渡：页面主体与玻璃控件保持不动，避免整屏 alpha/平移图层在低端机掉帧；
                // 只让唱片和歌名按切歌方向轻量滑入淡入，再叠一层通透扫光提示切换。
                Box(Modifier.fillMaxSize().clipToBounds()) {
                    val album: @Composable (Modifier) -> Unit = { modifier ->
                        AlbumPane(
                            song = song,
                            playing = state.playing,
                            isFavorite = isFavorite,
                            onToggleFavorite = onToggleFavorite,
                            onShare = { shareTarget = ShareContent.SongItem(song) },
                            onOpenLyrics = { showFullLyrics = true },
                            onSwipeNext = animatedNext,
                            onSwipePrevious = animatedPrevious,
                            split = wide,
                            compact = tight,
                            enterProgress = { trackEnter.value },
                            enterDir = trackDir,
                            modifier = modifier,
                        )
                    }
                    Row(
                        Modifier.fillMaxSize()
                            .padding(horizontal = margin)
                            .padding(bottom = if (tight) 4.dp else 8.dp),
                    ) {
                        if (wide) {
                            key(song.id) {
                                album(Modifier.weight(if (tight) 0.4f else 0.44f).fillMaxHeight())
                            }
                            Spacer(Modifier.width(if (tight) 12.dp else 32.dp))
                        }
                        // 控制区先按实际高度测量，剩余空间才分给封面和歌词。
                        Column(Modifier.weight(if (tight) 0.6f else 0.56f).fillMaxHeight()) {
                            if (!wide) {
                                key(song.id) {
                                    album(Modifier.weight(if (tight) 3f else 1.8f).fillMaxWidth())
                                }
                            }
                            // 只重建歌词区，底部播放控制区保留原组合，减少切歌瞬间的重排开销。
                            key(song.id) {
                                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                                    if (maxHeight < 160.dp) {
                                        // 低矮窗口只显示当前一句；点歌名或唱片仍能打开完整歌词。
                                        NowLyricLine(
                                            lyrics = lyrics,
                                            progressFlow = progressFlow,
                                            modifier = Modifier.align(Alignment.Center),
                                            onClick = { showFullLyrics = true },
                                        )
                                    } else {
                                        LyricsPane(
                                            lyrics = lyrics,
                                            progressFlow = progressFlow,
                                            modifier = Modifier.fillMaxSize(),
                                            alignCenter = !wide,
                                            onSeekLine = { onSeek(it.toInt()) },
                                        )
                                    }
                                }
                            }
                            Transport(
                                state = state,
                                progressFlow = progressFlow,
                                onToggle = onToggle,
                                onNext = animatedNext,
                                onPrevious = animatedPrevious,
                                onSeek = onSeek,
                                onAddToPlaylist = { onAddToPlaylist(song) },
                                compact = !wide || tight,
                                effectMode = effectMode,
                                onEffectClick = { showEffects = true },
                            )
                        }
                    }
                    // 切歌瞬间的一层通透玻璃扫光：只在绘制阶段画一条渐变带，不建额外图层、不搬动页面。
                    Canvas(Modifier.matchParentSize()) {
                        val p = trackEnter.value.coerceIn(0f, 1f)
                        if (p >= 1f) return@Canvas
                        val dir = if (trackDir >= 0) 1 else -1
                        val w = size.width
                        val band = w * 0.46f
                        val travel = w + band
                        val left = if (dir > 0) -band + travel * p else w - travel * p
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.22f),
                                    pageTint.copy(alpha = 0.13f),
                                    Color.Transparent,
                                ),
                                startX = left,
                                endX = left + band,
                            ),
                            topLeft = Offset(left, 0f),
                            size = androidx.compose.ui.geometry.Size(band, size.height),
                        )
                    }
                }
            }
        }
    }
    }

    AnimatedVisibility(
        visible = showFullLyrics && song != null,
        enter = fadeIn(tween(180)) + slideInVertically(tween(260)) { it / 3 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 3 },
    ) {
        song?.let { s ->
            CompositionLocalProvider(LocalGlassBackdrop provides playerBackdrop) {
                FullLyricsOverlay(
                    song = s,
                    lyrics = lyrics,
                    state = state,
                    progressFlow = progressFlow,
                    durationMs = if (state.durationMs > 0) state.durationMs.toInt()
                    else s.durationMs.toInt(),
                    isFavorite = isFavorite,
                    onSeek = onSeek,
                    onToggle = onToggle,
                    onNext = animatedNext,
                    onPrevious = animatedPrevious,
                    onToggleFavorite = onToggleFavorite,
                    onClose = { showFullLyrics = false },
                )
            }
        }
    }

    shareTarget?.let {
        ShareChoiceSheet(target = it, onDismiss = { shareTarget = null })
    }

    if (showEffects) {
        EffectPickerSheet(
            effectMode = effectMode,
            onEffect = onEffect,
            onDismiss = { showEffects = false },
        )
    }

    if (showQueue) {
        ModalBottomSheet(
            onDismissRequest = onQueueClose,
            containerColor = if (LocalGlassEnabled.current) Color.Transparent else c.surface,
            contentColor = c.text,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            QueueSheet(
                queue = state.queue,
                currentIndex = state.index,
                locateTick = locateTick,
                onSelect = {
                    onPlayIndex(it)
                    onQueueClose()
                },
            )
        }
    }
}

@Composable
private fun FullLyricsOverlay(
    song: Song,
    lyrics: List<Lyric>,
    state: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    durationMs: Int,
    isFavorite: Boolean,
    onSeek: (Int) -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleFavorite: () -> Unit,
    onClose: () -> Unit,
) {
    val c = yumiColors
    val tint = seedTint(song.name + song.artist, c.isDark)
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        tint.copy(alpha = if (c.isDark) 0.20f else 0.14f),
                        c.background.copy(alpha = 0.42f),
                        c.background.copy(alpha = 0.66f),
                    ),
                ),
            )
            .grainOverlay(0.04f),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(horizontal = 22.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "收起歌词",
                    tint = c.text,
                    onClick = onClose,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "全歌词",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textDim,
                    )
                    Text(
                        text = song.name.ifBlank { "未知曲目" },
                        style = MaterialTheme.typography.titleMedium,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = song.sourceName(),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.accent,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "滑动歌词跳转 · 轻点某句也可",
                style = MaterialTheme.typography.labelSmall,
                color = c.textFaint,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            LyricsPane(
                lyrics = lyrics,
                progressFlow = progressFlow,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                alignCenter = true,
                onSeekLine = { onSeek(it.toInt()) },
                seekOnScroll = true,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProgressPositionText(
                    progressFlow = progressFlow,
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textDim,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatTime(durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textDim,
                )
            }
            MiniPlayer(
                state = state,
                progressFlow = progressFlow,
                modifier = Modifier.fillMaxWidth(),
                onOpen = onClose,
                onToggle = onToggle,
                onNext = onNext,
                onPrevious = onPrevious,
                isFavorite = isFavorite,
                onFavorite = onToggleFavorite,
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun PlayerTopBar(
    source: String,
    mode: Int,
    onClose: () -> Unit,
    onQueue: () -> Unit,
    onCycleMode: () -> Unit,
    isDownloaded: Boolean = false,
    downloadProgress: Float = -1f,
    onDownload: () -> Unit = {},
    wide: Boolean,
) {
    val c = yumiColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (wide) 30.dp else 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "收起",
            onClick = onClose,
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "NOW PLAYING",
                style = MaterialTheme.typography.labelSmall,
                color = c.textFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "官方音源 · $source",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
        }
        val modeIcon = when (mode) {
            MusicService.MODE_SINGLE -> Icons.Rounded.RepeatOne
            MusicService.MODE_SHUFFLE -> Icons.Rounded.Shuffle
            else -> Icons.Rounded.Repeat
        }
        RoundIconButton(
            icon = modeIcon,
            contentDescription = "播放模式",
            tint = if (mode == MusicService.MODE_LIST) c.textFaint else c.accent,
            onClick = onCycleMode,
        )
        RoundIconButton(
            icon = Icons.Rounded.QueueMusic,
            contentDescription = "播放队列",
            tint = c.textDim,
            onClick = onQueue,
        )
        // 下载放右上角最外侧：不跟播放控制挤在一行
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            when {
                downloadProgress in 0f..0.999f -> {
                    CircularProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.size(26.dp),
                        color = c.accent,
                        trackColor = c.hairline,
                        strokeWidth = 2.5.dp,
                    )
                    Text(
                        text = "${(downloadProgress * 100).toInt()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textDim,
                        fontSize = 9.sp,
                    )
                }
                else -> RoundIconButton(
                    icon = if (isDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.FileDownload,
                    contentDescription = if (isDownloaded) "已下载" else "下载",
                    size = 40.dp,
                    tint = if (isDownloaded) c.sage else c.textDim,
                    onClick = onDownload,
                )
            }
        }
    }
}

@Composable
private fun Vinyl(
    song: Song,
    playing: Boolean,
    size: androidx.compose.ui.unit.Dp,
    onCoverClick: (() -> Unit)? = null,
    onSwipeNext: () -> Unit = {},
    onSwipePrevious: () -> Unit = {},
    enterProgress: () -> Float = { 1f },
    enterDir: Int = 1,
) {
    val c = yumiColors
    val tint = seedTint(song.name + song.artist, c.isDark)
    val swipeNext by rememberUpdatedState(onSwipeNext)
    val swipePrevious by rememberUpdatedState(onSwipePrevious)
    val swipeThreshold = with(LocalDensity.current) { 56.dp.toPx() }
    var angle by remember { mutableFloatStateOf(0f) }
    var swipeTotal by remember { mutableFloatStateOf(0f) }
    val vinylScope = rememberCoroutineScope()
    val coverScale by animateFloatAsState(
        targetValue = if (playing) 1f else 0.93f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 320f),
        label = "vinylPlayScale",
    )
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = (now - last) / 1_000_000_000f
                last = now
                angle = (angle + dt * 26f) % 360f
            }
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                // 切歌入场叠在唱片已有图层上，只动小块唱片，不为整页新建透明图层。
                val e = enterProgress().coerceIn(0f, 1f)
                translationX = swipeTotal + enterDir * this.size.width * 0.34f * (1f - e)
                rotationZ = (swipeTotal / 46f).coerceIn(-6f, 6f) + enterDir * 9f * (1f - e)
                alpha = 0.35f + 0.65f * e
            }
            .pointerInput(song.id) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeTotal = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        swipeTotal += dragAmount
                        change.consume()
                    },
                    onDragEnd = {
                        val switched = when {
                            swipeTotal <= -swipeThreshold -> { swipeNext(); true }
                            swipeTotal >= swipeThreshold -> { swipePrevious(); true }
                            else -> false
                        }
                        if (switched) {
                            // 歌曲切换会立即替换当前页面；不再额外启动回弹动画和旧唱片争抢帧率。
                            swipeTotal = 0f
                        } else {
                            vinylScope.launch {
                                animate(swipeTotal, 0f, animationSpec = spring(dampingRatio = 0.66f, stiffness = 460f)) { v, _ ->
                                    swipeTotal = v
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        vinylScope.launch {
                            animate(swipeTotal, 0f, animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f)) { v, _ ->
                                swipeTotal = v
                            }
                        }
                    },
                )
            }
            .then(
                if (onCoverClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onCoverClick,
                    )
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 唱片本体：深色黑胶，不再跟随主题变成一块白盘
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension * 0.5f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF4A423A),
                        Color(0xFF1A1714),
                        Color(0xFF0B0A09),
                    ),
                    center = center,
                    radius = r,
                ),
                radius = r,
            )
            // 封面主色从盘心渗出来
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tint.copy(alpha = 0.20f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = r * 0.95f,
                ),
                radius = r * 0.95f,
            )
            val ringColor = Color.White.copy(alpha = 0.05f)
            var ring = r * 0.94f
            while (ring > r * 0.62f) {
                drawCircle(ringColor, radius = ring, style = Stroke(1f))
                ring -= 7.dp.toPx()
            }
            // 上缘冷光、下缘暖光，唱片边缘有厚度
            drawCircle(
                brush = Brush.sweepGradient(
                    listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.22f),
                        Color.Transparent,
                        Color(0xFFFFC9A0).copy(alpha = 0.12f),
                        Color.Transparent,
                    ),
                ),
                radius = r - 1.dp.toPx(),
                style = Stroke(1.5.dp.toPx()),
            )
        }

        // 封面外面套一圈玻璃，像真正嵌在玻璃唱片里
        Box(
            Modifier
                .size(size * 0.72f)
                .graphicsLayer {
                    scaleX = coverScale
                    scaleY = coverScale
                }
                .shadow(24.dp, CircleShape, clip = false)
                .liquidGlass(c.isDark, size * 0.36f, 1f, tint)
                .padding(4.dp),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = angle }
                    .clip(CircleShape),
            ) {
                CoverArt(
                    url = song.picUrl,
                    seed = song.name + song.artist,
                    modifier = Modifier.fillMaxSize(),
                    shape = CircleShape,
                    showNote = true,
                )
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0C0B0A)),
                )
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.45f)),
                )
            }
        }
    }
}

@Composable
private fun AlbumPane(
    song: Song,
    playing: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onOpenLyrics: () -> Unit,
    onSwipeNext: () -> Unit = {},
    onSwipePrevious: () -> Unit = {},
    enterProgress: () -> Float = { 1f },
    enterDir: Int = 1,
    split: Boolean,
    compact: Boolean,
    modifier: Modifier,
) {
    val c = yumiColors
    Column(
        modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 先留出歌名和操作按钮。唱片按剩余的宽、高取小边，不强制最小直径。
        BoxWithConstraints(
            Modifier.weight(1f, fill = false).fillMaxWidth()
                .padding(bottom = if (compact) 6.dp else 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val side = if (split) minOf(maxWidth, maxHeight, 350.dp)
                       else minOf(maxWidth * 0.68f, maxHeight, 300.dp)
            if (side >= 48.dp) {
                Vinyl(
                    song = song,
                    playing = playing,
                    size = side,
                    onCoverClick = onOpenLyrics,
                    onSwipeNext = onSwipeNext,
                    onSwipePrevious = onSwipePrevious,
                    enterProgress = enterProgress,
                    enterDir = enterDir,
                )
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 44.dp)
                    .graphicsLayer {
                        val e = enterProgress().coerceIn(0f, 1f)
                        translationX = enterDir * 26.dp.toPx() * (1f - e)
                        alpha = 0.3f + 0.7f * e
                    }
                    .liquidClickable(
                        onClick = onOpenLyrics,
                        pressedScale = 0.985f,
                        glow = 0.04f,
                        radius = 22.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = song.name.ifBlank { "未知曲目" },
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    color = c.text,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = song.artist.ifBlank { "未知歌手" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            FavoriteIconButton(
                isFavorite = isFavorite,
                modifier = Modifier.align(Alignment.CenterStart),
                onClick = onToggleFavorite,
            )
            RoundIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = "分享歌曲",
                modifier = Modifier.align(Alignment.CenterEnd),
                tint = c.textDim,
                onClick = onShare,
            )
        }
    }
}

@Composable
private fun LyricsPane(
    lyrics: List<Lyric>,
    progressFlow: StateFlow<PlaybackProgress>,
    modifier: Modifier = Modifier,
    alignCenter: Boolean,
    onSeekLine: ((Long) -> Unit)? = null,
    seekOnScroll: Boolean = false,
) {
    val c = yumiColors
    if (lyrics.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "纯音乐，请欣赏",
                style = MaterialTheme.typography.headlineSmall,
                color = c.textFaint,
            )
        }
        return
    }
    // 进度 400ms 更新一次，但只在当前歌词行真正变化时才重组歌词列表。
    val progressState by progressFlow.collectAsStateWithLifecycle()
    val active by remember(lyrics) {
        derivedStateOf {
            val pos = progressState.positionMs
            lyrics.indexOfLast { it.time <= pos }.coerceAtLeast(0)
        }
    }
    val listState = rememberLazyListState()
    val userScrolling = remember { mutableStateOf(false) }
    val scrollConnection = remember(seekOnScroll) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (seekOnScroll && source == NestedScrollSource.UserInput && abs(available.y) > 1f) {
                    userScrolling.value = true
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    LaunchedEffect(active) {
        if (lyrics.isNotEmpty() && !userScrolling.value) {
            listState.animateScrollToItem((active - 2).coerceIn(0, (lyrics.size - 1).coerceAtLeast(0)))
        }
    }
    LaunchedEffect(seekOnScroll, onSeekLine, lyrics) {
        if (!seekOnScroll || onSeekLine == null) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && userScrolling.value) {
                userScrolling.value = false
                val info = listState.layoutInfo
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                val line = info.visibleItemsInfo.minByOrNull {
                    abs(it.offset + it.size / 2 - center)
                }
                if (line != null && line.index in lyrics.indices) {
                    onSeekLine(lyrics[line.index].time)
                }
            }
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.nestedScroll(scrollConnection),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 40.dp),
    ) {
        itemsIndexed(lyrics) { index, line ->
            val isActive = index == active
            // 只用颜色过渡表现当前行，不再为每行歌词各建一个缩放图层，长歌词滑动更稳。
            val lineColor by animateColorAsState(
                if (isActive) c.accent else c.textDim.copy(alpha = 0.55f),
                tween(200),
                label = "lyricColor",
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (onSeekLine != null) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSeekLine(line.time) }
                        } else Modifier,
                    )
                    .padding(vertical = 7.dp),
                horizontalAlignment = if (alignCenter) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                Text(
                    text = line.text.ifBlank { "· · ·" },
                    style = if (isActive) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    color = lineColor,
                    textAlign = if (alignCenter) TextAlign.Center else TextAlign.Start,
                )
                AnimatedVisibility(
                    visible = isActive && line.trans.isNotBlank(),
                    enter = fadeIn(tween(200)) + androidx.compose.animation.expandVertically(tween(220)),
                    exit = fadeOut(tween(120)) + androidx.compose.animation.shrinkVertically(tween(160)),
                ) {
                    Column(horizontalAlignment = if (alignCenter) Alignment.CenterHorizontally else Alignment.Start) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = line.trans,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                            textAlign = if (alignCenter) TextAlign.Center else TextAlign.Start,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Transport(
    state: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Int) -> Unit,
    onAddToPlaylist: () -> Unit,
    compact: Boolean = false,
    effectMode: Int = 0,
    onEffectClick: () -> Unit = {},
) {
    val c = yumiColors
    val duration = if (state.durationMs > 0) state.durationMs
    else (state.song?.durationMs ?: 0L).toInt()

    val glass = LocalGlassEnabled.current
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (glass) {
                    Modifier
                        .yumiPanel(
                            radius = 26.dp,
                            tint = seedTint(state.song?.let { it.name + it.artist }, c.isDark),
                        )
                        .padding(
                            horizontal = if (compact) 8.dp else 16.dp,
                            vertical = if (compact) 6.dp else 12.dp,
                        )
                } else {
                    Modifier
                },
            )
            .padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SeekProgressSection(
            progressFlow = progressFlow,
            durationMs = duration,
            onSeek = onSeek,
        )
        Spacer(Modifier.height(if (compact) 2.dp else 8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(
                icon = Icons.Rounded.AddCircle,
                contentDescription = "加入歌单",
                tint = c.textDim,
                onClick = onAddToPlaylist,
            )
            RoundIconButton(
                icon = Icons.Rounded.SkipPrevious,
                contentDescription = "上一首",
                size = 48.dp,
                tint = c.text,
                onClick = onPrevious,
            )
            Box(
                Modifier
                    .size(if (compact) 62.dp else 74.dp)
                    .clip(CircleShape)
                    .background(c.accent)
                    .liquidClickable(
                        onClick = onToggle,
                        pressedScale = 0.90f,
                        glow = 0.18f,
                        radius = if (compact) 31.dp else 37.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedPlayPauseIcon(
                    playing = state.playing,
                    tint = c.accentInk,
                    size = if (compact) 32.dp else 38.dp,
                )
            }
            RoundIconButton(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "下一首",
                size = 48.dp,
                tint = c.text,
                onClick = onNext,
            )
            RoundIconButton(
                icon = Icons.Rounded.GraphicEq,
                contentDescription = "音效",
                tint = if (effectMode == 0) c.textDim else c.accent,
                onClick = onEffectClick,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun EffectPickerSheet(
    effectMode: Int,
    onEffect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    val names = yumi.music.EffectPresets.NAMES
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = if (glass) Color.Transparent else c.surface,
        contentColor = c.text,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (glass) {
                        Modifier
                            .liquidGlass(c.isDark, 30.dp, 1.1f, c.accent.copy(alpha = 0.9f))
                            .background(
                                if (c.isDark) c.surface.copy(alpha = 0.46f)
                                else Color.White.copy(alpha = 0.58f),
                            )
                    } else {
                        Modifier
                    },
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("音效", style = MaterialTheme.typography.headlineSmall, color = c.text)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "16 组调音曲线，选中立即生效",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
                Icon(
                    Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                names.forEachIndexed { index, name ->
                    YumiPill(
                        text = name,
                        selected = index == effectMode,
                        onClick = { onEffect(index) },
                        modifier = Modifier.revealOnEnter(index = index.coerceAtMost(8), offsetY = 8.dp, delayStepMs = 26L, initialScale = 0.94f),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueSheet(
    queue: List<Song>,
    currentIndex: Int,
    locateTick: Int = 0,
    onSelect: (Int) -> Unit,
) {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(locateTick) {
        if (locateTick > 0 && currentIndex >= 0) {
            listState.animateScrollToItem(currentIndex)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (glass) {
                    Modifier
                        .yumiPanel(28.dp)
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                } else {
                    Modifier.padding(horizontal = 20.dp)
                },
            ),
    ) {
        Label("Queue · 播放队列")
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "接下来",
                style = MaterialTheme.typography.headlineMedium,
                color = c.text,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (currentIndex >= 0) "${currentIndex + 1} / ${queue.size}" else "${queue.size} 首",
                style = MaterialTheme.typography.labelMedium,
                color = c.textFaint,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (queue.isEmpty()) {
            Text(
                "队列是空的",
                style = MaterialTheme.typography.bodyMedium,
                color = c.textFaint,
                modifier = Modifier.padding(vertical = 20.dp),
            )
        } else {
            Box(Modifier.fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
            ) {
                itemsIndexed(queue) { index, song ->
                    val active = index == currentIndex
                    val rowBg by animateColorAsState(
                        if (active) c.accent.copy(alpha = 0.10f) else Color.Transparent,
                        tween(200),
                        label = "queueRowBg",
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .revealOnEnter(index = index, offsetY = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(rowBg)
                            .liquidClickable(
                                onClick = { onSelect(index) },
                                pressedScale = 0.985f,
                                glow = 0.05f,
                                radius = 14.dp,
                            )
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = (index + 1).toString().padStart(2, '0'),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) c.accent else c.textFaint,
                            modifier = Modifier.width(28.dp),
                        )
                        CoverArt(
                            url = song.picUrl,
                            seed = song.name + song.artist,
                            modifier = Modifier.size(40.dp),
                            shape = RoundedCornerShape(10.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                song.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (active) c.accent else c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                song.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textDim,
                                maxLines = 1,
                            )
                        }
                        if (active) {
                            PlayingBars(playing = true, color = c.accent, modifier = Modifier.padding(end = 8.dp))
                        }
                        Text(
                            song.durationText(),
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textFaint,
                        )
                    }
                }
            }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}


@Composable
private fun ProgressPositionText(
    progressFlow: StateFlow<PlaybackProgress>,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
) {
    val progressState by progressFlow.collectAsStateWithLifecycle()
    Text(
        text = formatTime(progressState.positionMs),
        style = style,
        color = color,
    )
}

@Composable
private fun NowLyricLine(
    lyrics: List<Lyric>,
    progressFlow: StateFlow<PlaybackProgress>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = yumiColors
    val progressState by progressFlow.collectAsStateWithLifecycle()
    val line by remember(lyrics) {
        derivedStateOf {
            val pos = progressState.positionMs
            lyrics.lastOrNull { it.time <= pos } ?: lyrics.firstOrNull()
        }
    }
    Text(
        text = line?.text?.ifBlank { "· · ·" } ?: "纯音乐，请欣赏",
        style = MaterialTheme.typography.titleMedium,
        color = if (line == null) c.textFaint else c.accent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.liquidClickable(
            onClick = onClick,
            pressedScale = 0.97f,
            glow = 0.04f,
            radius = 12.dp,
        ),
    )
}

@Composable
private fun SeekProgressSection(
    progressFlow: StateFlow<PlaybackProgress>,
    durationMs: Int,
    onSeek: (Int) -> Unit,
) {
    val c = yumiColors
    val progressState by progressFlow.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val total = if (durationMs > 0) durationMs else progressState.durationMs
    val progress = if (dragging) dragValue else progressState.progress
    val shownPosition = if (dragging) (dragValue * total).toInt() else progressState.positionMs
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = progress,
            onValueChange = {
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                dragging = false
                onSeek((dragValue * total).toInt())
            },
            colors = SliderDefaults.colors(
                thumbColor = c.accent,
                activeTrackColor = c.accent,
                inactiveTrackColor = c.hairline,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        ) {
            Text(
                text = formatTime(shownPosition),
                style = MaterialTheme.typography.labelMedium,
                color = c.textDim,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = formatTime(total),
                style = MaterialTheme.typography.labelMedium,
                color = c.textFaint,
            )
        }
    }
}
