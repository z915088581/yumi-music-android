package yumi.music.app

import androidx.activity.compose.BackHandler
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.LocalPlayerBackdrop
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.seedTint
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.MiniPlayer
import yumi.music.app.ui.components.ShareChoiceSheet
import yumi.music.app.ui.components.ShareContent
import yumi.music.app.ui.components.YumiPill
import yumi.music.app.ui.screens.CollectionDetailScreen
import yumi.music.app.ui.screens.HomeScreen
import yumi.music.app.ui.screens.MineScreen
import yumi.music.app.ui.screens.PlayerScreen
import yumi.music.app.ui.screens.SearchScreen
import yumi.music.app.ui.screens.StudioScreen
import yumi.music.ShareUtil
import yumi.music.model.Song
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

private data class TabItem(val tab: Tab, val label: String, val icon: ImageVector)

// 设置不再占底栏，入口移到「我的」右上角；中间放最常用的搜索。
private val tabItems = listOf(
    TabItem(Tab.Listen, "聆听", Icons.Rounded.Radio),
    TabItem(Tab.Search, "搜索", Icons.Rounded.Search),
    TabItem(Tab.Library, "我的", Icons.Rounded.Person),
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun YumiApp(vm: YumiViewModel) {
    val c = yumiColors
    val tab by vm.tab.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val accountState by vm.account.collectAsStateWithLifecycle()
    val importState by vm.importPlaylist.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()
    val player by vm.player.state.collectAsStateWithLifecycle()
    val showPlayer by vm.showPlayer.collectAsStateWithLifecycle()
    val showQueue by vm.showQueue.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val dark by vm.darkTheme.collectAsStateWithLifecycle()
    val glass by vm.glassTheme.collectAsStateWithLifecycle()
    val glassStyle by vm.glassStyle.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var actionSong by remember { mutableStateOf<Song?>(null) }
    var shareTarget by remember { mutableStateOf<ShareContent?>(null) }

    LaunchedEffect(Unit) {
        vm.messages.collect { text ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(text)
            }
        }
    }

    BackHandler(enabled = showPlayer) { vm.closePlayer() }
    BackHandler(enabled = !showPlayer && detail != null) { vm.closeDetail() }
    BackHandler(enabled = !showPlayer && detail == null && tab == Tab.Studio) {
        vm.selectTab(Tab.Library)
    }
    BackHandler(enabled = !showPlayer && detail == null
            && tab != Tab.Listen && tab != Tab.Studio) {
        vm.selectTab(Tab.Listen)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp || (maxWidth >= 700.dp && maxWidth > maxHeight)
        val compactBottom = 10.dp
        val wideBottom = 18.dp
        val contentBottom = if (wide) wideBottom else compactBottom
        val density = LocalDensity.current
        // 键盘弹出时隐藏迷你播放器和底栏，否则它们会盖住搜索结果最后几首。
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        val stateHolder = rememberSaveableStateHolder()

        AmbientBackdrop(
            Modifier.fillMaxSize(),
            coverSeed = player.song?.let { "${it.name}${it.artist}" },
            coverUrl = player.song?.picUrl,
        ) {
            // 播放页毛玻璃采样的是“打开播放页那一刻的主界面”，不是只有封面背景
            val contentBackdrop = rememberLayerBackdrop()
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(contentBackdrop),
            ) {
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    SideRail(
                        selected = tab,
                        onSelect = vm::selectTab,
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .statusBarsPadding(),
                    ) {
                        Box(Modifier.weight(1f)) {
                            stateHolder.SaveableStateProvider(tab) {
                                AppContent(
                                    vm = vm,
                                    tab = tab,
                                    home = home,
                                    search = search,
                                    library = library,
                                    downloads = downloads,
                                    account = accountState,
                                    importState = importState,
                                    player = player,
                                    dark = dark,
                                    glass = glass,
                                    glassStyle = glassStyle,
                                    wide = true,
                                    bottomPadding = contentBottom,
                                    onLongPress = { actionSong = it },
                                    onOpenSettings = { vm.selectTab(Tab.Studio) },
                                )
                            }
                        }
                        if (!imeVisible && tab != Tab.Studio) {
                            MiniPlayer(
                                state = player,
                                modifier = Modifier
                                    .padding(horizontal = 24.dp)
                                    .padding(bottom = 14.dp),
                                onOpen = vm::openPlayer,
                                onToggle = vm::togglePlay,
                                onNext = vm::next,
                                onPrevious = vm::previous,
                                isFavorite = library.isFavorite(player.song),
                                onFavorite = { player.song?.let(vm::toggleFavorite) },
                            )
                        }
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                ) {
                    Box(Modifier.weight(1f)) {
                        stateHolder.SaveableStateProvider(tab) {
                            AppContent(
                                vm = vm,
                                tab = tab,
                                home = home,
                                search = search,
                                library = library,
                                downloads = downloads,
                                account = accountState,
                                importState = importState,
                                player = player,
                                dark = dark,
                                glass = glass,
                                glassStyle = glassStyle,
                                wide = false,
                                bottomPadding = contentBottom,
                                onLongPress = { actionSong = it },
                                onOpenSettings = { vm.selectTab(Tab.Studio) },
                            )
                        }
                    }
                    if (!imeVisible && tab != Tab.Studio) {
                        MiniPlayer(
                            state = player,
                            modifier = Modifier.padding(horizontal = 12.dp),
                            onOpen = vm::openPlayer,
                            onToggle = vm::togglePlay,
                            onNext = vm::next,
                            onPrevious = vm::previous,
                            isFavorite = library.isFavorite(player.song),
                            onFavorite = { player.song?.let(vm::toggleFavorite) },
                        )
                        BottomBar(
                            selected = tab,
                            onSelect = vm::selectTab,
                        )
                    }
                }
            }

            // 歌单详情：覆盖主界面，但保留迷你播放器在底部之外
            AnimatedVisibility(
                visible = detail != null,
                modifier = Modifier.statusBarsPadding(),
                enter = slideInHorizontally(tween(320)) { it / 4 } + fadeIn(tween(240)),
                exit = slideOutHorizontally(tween(260)) { it / 4 } + fadeOut(tween(200)),
            ) {
                val d = detail
                if (d != null) {
                    CollectionDetailScreen(
                        detail = d,
                        player = player,
                        favorites = library.favorites,
                        wide = wide,
                        bottomPadding = if (wide) 80.dp else 96.dp,
                        onBack = vm::closeDetail,
                        onPlay = { list, index -> vm.playFrom(list, index) },
                        onToggleFavorite = vm::toggleFavorite,
                        onLongPress = { actionSong = it },
                        onRemove = if (d.localPlaylist != null) {
                            { song -> d.localPlaylist?.let { vm.removeFromPlaylist(it, song) } }
                        } else null,
                        onOpenPlayer = vm::openPlayer,
                        onToggle = vm::togglePlay,
                        onNext = vm::next,
                        onPrevious = vm::previous,
                    )
                }
            }
            }

            // 全屏播放页
            AnimatedVisibility(
                visible = showPlayer,
                enter = slideInVertically(tween(380)) { it / 3 } + fadeIn(tween(260)),
                exit = slideOutVertically(tween(300)) { it / 3 } + fadeOut(tween(200)),
            ) {
                CompositionLocalProvider(LocalPlayerBackdrop provides contentBackdrop) {
                PlayerScreen(
                    state = player,
                    lyrics = lyrics,
                    isFavorite = library.isFavorite(player.song),
                    wide = wide,
                    showQueue = showQueue,
                    onClose = vm::closePlayer,
                    onToggle = vm::togglePlay,
                    onNext = vm::next,
                    onPrevious = vm::previous,
                    onSeek = vm::seekTo,
                    onCycleMode = vm::cycleMode,
                    onToggleFavorite = {
                        player.song?.let { vm.toggleFavorite(it) }
                    },
                    onQueueToggle = { vm.toggleQueue() },
                    onQueueClose = { vm.toggleQueue(false) },
                    onPlayIndex = { index -> vm.playFrom(player.queue, index) },
                    onAddToPlaylist = { actionSong = it },
                    effectMode = player.effectMode,
                    onEffect = vm::setEffect,
                    isDownloaded = downloads.isDownloaded(player.song),
                    downloadProgress = downloads.progressOf(player.song),
                    onDownload = { player.song?.let { vm.downloadSong(it) } },
                )
                }
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (showPlayer) 24.dp else if (wide) 110.dp else 158.dp)
                    .padding(horizontal = 20.dp),
            ) { data ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(c.text)
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) {
                    Text(
                        text = data.visuals.message,
                        style = MaterialTheme.typography.labelLarge,
                        color = c.background,
                    )
                }
            }
        }
    }

    actionSong?.let { song ->
        SongActionSheet(
            song = song,
            playlists = library.playlists.map { it.name },
            isFavorite = library.isFavorite(song),
            isDownloaded = downloads.isDownloaded(song),
            downloadProgress = downloads.progressOf(song),
            downloadFailed = downloads.isFailed(song),
            onDownload = { vm.downloadSong(song) },
            onDeleteDownload = {
                vm.deleteDownload(song)
                actionSong = null
            },
            onDismiss = { actionSong = null },
            onShare = {
                actionSong = null
                shareTarget = ShareContent.SongItem(song)
            },
            onToggleFavorite = {
                vm.toggleFavorite(song)
                actionSong = null
            },
            onAddToPlaylist = { name ->
                vm.addToPlaylist(name, song)
                actionSong = null
            },
            onCreatePlaylist = { name ->
                vm.createPlaylist(name)
                vm.addToPlaylist(name, song)
                actionSong = null
            },
        )
    }

    shareTarget?.let {
        ShareChoiceSheet(target = it, onDismiss = { shareTarget = null })
    }
}

@Composable
private fun AppContent(
    vm: YumiViewModel,
    tab: Tab,
    home: HomeUiState,
    search: SearchUiState,
    library: LibraryUiState,
    downloads: DownloadUiState,
    account: AccountUiState,
    importState: yumi.music.app.ImportPlaylistUiState,
    player: yumi.music.app.playback.PlaybackUiState,
    dark: Boolean,
    glass: Boolean,
    glassStyle: yumi.music.app.design.GlassStyle,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onLongPress: (Song) -> Unit,
    onOpenSettings: () -> Unit,
) {
    AnimatedContent(
        targetState = tab,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 18 }) togetherWith
                (fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 18 })
        },
        label = "tab",
    ) { current ->
        when (current) {
            Tab.Listen -> HomeScreen(
                home = home,
                player = player,
                favorites = library.favorites,
                wide = wide,
                bottomPadding = bottomPadding,
                onSelectTab = vm::selectTab,
                onOpenPlayer = vm::openPlayer,
                onPlaySongs = { list, index -> vm.playFrom(list, index) },
                onToggleFavorite = vm::toggleFavorite,
                onOpenPlaylist = vm::openRemotePlaylist,
                onRefresh = { vm.refreshHome() },
            )
            Tab.Search -> SearchScreen(
                state = search,
                player = player,
                favorites = library.favorites,
                wide = wide,
                bottomPadding = bottomPadding,
                onQueryChange = vm::onQueryChange,
                onSubmit = vm::submitSearch,
                onTapHistory = vm::tapHistory,
                onClearHistory = vm::clearHistory,
                onPlay = { list, index -> vm.playFrom(list, index) },
                onOpenArtist = vm::openArtist,
                onToggleFavorite = vm::toggleFavorite,
                onLongPress = onLongPress,
            )
            Tab.Library -> MineScreen(
                state = library,
                downloads = downloads,
                player = player,
                account = account,
                importState = importState,
                wide = wide,
                bottomPadding = bottomPadding,
                onPlay = { list, index -> vm.playFrom(list, index) },
                onToggleFavorite = vm::toggleFavorite,
                onLongPress = onLongPress,
                onOpenPlaylist = vm::openLocalPlaylist,
                onCreatePlaylist = vm::createPlaylist,
                onDeletePlaylist = vm::removePlaylist,
                onClearRecent = vm::clearRecent,
                onLogin = vm::loginCloud,
                onRegister = vm::registerCloud,
                onLogout = vm::logoutCloud,
                onClearAccountMessage = vm::clearAccountMessage,
                onUpdateProfile = vm::updateCloudProfile,
                onRecover = vm::recoverCloud,
                onImportPlaylist = vm::importPlaylistFrom,
                onClearImport = vm::clearImportPlaylist,
                onDeleteDownload = vm::deleteDownload,
                onClearDownloads = vm::clearDownloads,
                onDownloadSongs = vm::downloadSongs,
                onOpenSettings = onOpenSettings,
            )
            Tab.Studio -> StudioScreen(
                qualityLabels = vm.repository.qualityLabels,
                qualityIndex = vm.repository.qualityIndex,
                wide = wide,
                bottomPadding = bottomPadding,
                onQuality = vm::setQuality,
                onEffect = vm::setEffect,
                onBack = { vm.selectTab(Tab.Library) },
            )
        }
    }
}

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = yumiColors
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var barWidth by remember { mutableStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var previewIndex by remember {
        mutableStateOf(tabItems.indexOfFirst { it.tab == selected }.coerceAtLeast(0))
    }
    var dragX by remember { mutableStateOf(0f) }

    LaunchedEffect(selected) {
        if (!dragging) {
            previewIndex = tabItems.indexOfFirst { it.tab == selected }.coerceAtLeast(0)
        }
    }

    // 各 tab 等宽排满整条底栏；拖动时按手指 x 找最近的一栏。
    val tabWidthPx = (barWidth / tabItems.size.toFloat()).coerceAtLeast(1f)
    fun centerFor(index: Int): Float = tabWidthPx * (index + 0.5f)
    fun indexAt(x: Float): Int = (x / tabWidthPx).toInt()
        .coerceIn(0, tabItems.lastIndex)

    val selectedTabIndex = tabItems.indexOfFirst { it.tab == selected }.coerceAtLeast(0)
    val currentSelected by rememberUpdatedState(selected)
    val pillAnim = remember { Animatable(0f) }
    var pillReady by remember { mutableStateOf(false) }
    var tapPillVisible by remember { mutableStateOf(false) }
    var tapPillX by remember { mutableStateOf(0f) }
    var tapPulse by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(tapPulse) {
        if (tapPulse > 0) {
            delay(320)
            tapPillVisible = false
        }
    }

    LaunchedEffect(barWidth, selectedTabIndex, dragging, tapPillVisible) {
        if (barWidth <= 0f) return@LaunchedEffect
        if (!pillReady) {
            pillAnim.snapTo(centerFor(selectedTabIndex))
            pillReady = true
            return@LaunchedEffect
        }
        if (!dragging && !tapPillVisible) {
            pillAnim.animateTo(
                targetValue = centerFor(selectedTabIndex),
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 620f),
            )
        }
    }

    val pillWidthPx = with(density) { 84.dp.toPx() }
    val pillTopPx = with(density) { 4.dp.toPx() }

    val handleTabSelect: (Tab, Float) -> Unit = { tab, clickX ->
        onSelect(tab)
        val half = pillWidthPx / 2f
        val right = (barWidth - half).coerceAtLeast(half)
        tapPillX = clickX.coerceIn(half, right)
        tapPillVisible = true
        tapPulse += 1
    }

    val pillCenter = when {
        dragging -> dragX
        tapPillVisible -> tapPillX
        else -> pillAnim.value
    }

    val gestureModifier = Modifier
        .onSizeChanged { barWidth = it.width }
        .pointerInput(barWidth) {
            detectDragGesturesAfterLongPress(
                onDragStart = { offset ->
                    val start = indexAt(offset.x)
                    previewIndex = start
                    dragX = offset.x.coerceIn(centerFor(0), centerFor(tabItems.lastIndex))
                    tapPillVisible = false
                    dragging = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val startTab = tabItems.getOrNull(start)?.tab
                    if (startTab != null && startTab != currentSelected) onSelect(startTab)
                },
                onDrag = { change, _ ->
                    change.consume()
                    dragX = change.position.x.coerceIn(centerFor(0), centerFor(tabItems.lastIndex))
                    val next = indexAt(change.position.x)
                    if (next != previewIndex) {
                        previewIndex = next
                        tabItems.getOrNull(next)?.tab?.let { target ->
                            if (target != currentSelected) onSelect(target)
                        }
                    }
                },
                onDragEnd = {
                    tapPillVisible = false
                    scope.launch {
                        pillAnim.snapTo(dragX)
                        dragging = false
                    }
                },
                onDragCancel = {
                    tapPillVisible = false
                    scope.launch {
                        pillAnim.snapTo(dragX)
                        dragging = false
                        previewIndex = tabItems.indexOfFirst { it.tab == currentSelected }.coerceAtLeast(0)
                        dragX = centerFor(previewIndex)
                    }
                },
            )
        }

    if (LocalGlassEnabled.current) {
        // 玻璃模式：底栏浮起来变成一颗胶囊，点按/长按都有液态玻璃选框
        Box(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .liquidGlass(c.isDark, 22.dp, 1f, c.accent.copy(alpha = 0.55f)),
            ) {
                NavSelectionPill(
                    visible = pillReady && (dragging || tapPillVisible),
                    centerX = pillCenter,
                    widthPx = pillWidthPx,
                    topPx = pillTopPx,
                    height = 48.dp,
                )
                BottomNavRow(
                    selected = selected,
                    onSelect = handleTabSelect,
                    modifier = Modifier.fillMaxSize().then(gestureModifier),
                )
            }
        }
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.background.copy(alpha = 0.96f))
            .navigationBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        Box(Modifier.fillMaxWidth().height(60.dp)) {
            NavSelectionPill(
                visible = pillReady && (dragging || tapPillVisible),
                centerX = pillCenter,
                widthPx = pillWidthPx,
                topPx = pillTopPx,
                height = 52.dp,
            )
            BottomNavRow(
                selected = selected,
                onSelect = handleTabSelect,
                modifier = Modifier.fillMaxSize().then(gestureModifier),
            )
        }
    }
}

@Composable
private fun BottomNavRow(
    selected: Tab,
    onSelect: (Tab, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabItems.forEach { item ->
            TabEntry(
                item = item,
                active = selected == item.tab,
                modifier = Modifier.weight(1f),
                onClickAt = { x -> onSelect(item.tab, x) },
            )
        }
    }
}

@Composable
private fun NavSelectionPill(
    visible: Boolean,
    centerX: Float,
    widthPx: Float,
    topPx: Float,
    height: androidx.compose.ui.unit.Dp,
) {
    val c = yumiColors
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(100)) + scaleIn(tween(160), initialScale = 0.82f),
        exit = fadeOut(tween(90)) + scaleOut(tween(120), targetScale = 0.9f),
        modifier = Modifier.offset {
            IntOffset((centerX - widthPx / 2f).roundToInt(), topPx.roundToInt())
        },
    ) {
        Box(
            Modifier
                .size(84.dp, height)
                .liquidGlass(c.isDark, 24.dp, 1.2f, Color.Transparent),
        )
    }
}

@Composable
private fun TabEntry(
    item: TabItem,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClickAt: (Float) -> Unit,
) {
    val c = yumiColors
    val interaction = remember { MutableInteractionSource() }
    var tabLeftPx by remember { mutableStateOf(0f) }
    var tabWidthPx by remember { mutableStateOf(0f) }
    var downX by remember { mutableStateOf(Float.NaN) }
    val tint = androidx.compose.animation.animateColorAsState(
        targetValue = if (active) c.accent else c.textFaint,
        animationSpec = tween(220),
        label = "tabTint",
    ).value
    val iconSize by animateDpAsState(
        targetValue = if (active) 27.dp else 19.dp,
        animationSpec = tween(220),
        label = "tabIconSize",
    )
    val labelSize by animateFloatAsState(
        targetValue = if (active) 13f else 11f,
        animationSpec = tween(220),
        label = "tabLabelSize",
    )
    val underlineWidth by animateDpAsState(
        targetValue = if (active) 26.dp else 16.dp,
        animationSpec = tween(220),
        label = "tabUnderlineWidth",
    )
    val underlineHeight by animateDpAsState(
        targetValue = if (active) 3.dp else 2.dp,
        animationSpec = tween(220),
        label = "tabUnderlineHeight",
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            .onGloballyPositioned { coords ->
                tabLeftPx = coords.positionInParent().x
                tabWidthPx = coords.size.width.toFloat()
            }
            // 记录按下位置但不消费事件，让 clickable 继续负责点击。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { change ->
                            if (change.pressed && !change.previousPressed) {
                                downX = change.position.x
                            }
                        }
                    }
                }
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    val localX = if (!downX.isNaN() && downX in 0f..tabWidthPx) {
                        downX
                    } else {
                        tabWidthPx / 2f
                    }
                    onClickAt(tabLeftPx + localX)
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            item.icon,
            contentDescription = item.label,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            item.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = labelSize.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = tint,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .width(underlineWidth)
                .height(underlineHeight)
                .clip(RoundedCornerShape(50))
                .background(if (active) c.accent else Color.Transparent),
        )
    }
}

@Composable
private fun SideRail(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = yumiColors
    Column(
        Modifier
            .width(if (LocalGlassEnabled.current) 104.dp else 96.dp)
            .fillMaxHeight()
            .then(
                if (LocalGlassEnabled.current) {
                    Modifier
                        .padding(vertical = 10.dp, horizontal = 8.dp)
                        .liquidGlass(c.isDark, 26.dp, 1f, c.accent.copy(alpha = 0.35f))
                } else {
                    Modifier.background(c.background.copy(alpha = 0.55f))
                },
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Y",
            style = MaterialTheme.typography.displaySmall,
            color = c.accent,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "MUSIC",
            style = MaterialTheme.typography.labelSmall,
            color = c.textFaint,
        )
        Spacer(Modifier.height(26.dp))
        tabItems.forEach { item ->
            val active = item.tab == selected
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (active) c.accent.copy(alpha = 0.12f) else Color.Transparent)
                    .liquidClickable(
                        onClick = { onSelect(item.tab) },
                        pressedScale = 0.95f,
                        glow = 0.08f,
                        radius = 18.dp,
                    )
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    item.icon,
                    contentDescription = item.label,
                    tint = if (active) c.accent else c.textFaint,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) c.accent else c.textFaint,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .size(1.dp)
                .background(c.hairline),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SongActionSheet(
    song: Song,
    playlists: List<String>,
    isFavorite: Boolean,
    isDownloaded: Boolean = false,
    downloadProgress: Float = -1f,
    downloadFailed: Boolean = false,
    onDownload: () -> Unit = {},
    onDeleteDownload: () -> Unit = {},
    onDismiss: () -> Unit,
    onShare: (Song) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onCreatePlaylist: (String) -> Unit,
) {
    val c = yumiColors
    var newName by remember { mutableStateOf("") }
    val glass = LocalGlassEnabled.current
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
                            .liquidGlass(c.isDark, 28.dp, 1f, seedTint(song.name + song.artist, c.isDark))
                            .background(
                                if (c.isDark) c.surface.copy(alpha = 0.46f)
                                else Color.White.copy(alpha = 0.58f),
                            )
                            .padding(top = 10.dp)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverArt(
                    url = song.picUrl,
                    seed = song.name + song.artist,
                    modifier = Modifier.size(58.dp),
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${song.artist} · ${song.sourceName()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
                YumiPill(
                    text = if (isFavorite) "已收藏" else "收藏",
                    selected = isFavorite,
                    onClick = onToggleFavorite,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .yumiPanel(14.dp)
                    .liquidClickable(
                        onClick = { onShare(song) },
                        pressedScale = 0.97f,
                        glow = 0.06f,
                        radius = 14.dp,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Share,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "分享这首歌曲",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.text,
                )
            }
            Spacer(Modifier.height(10.dp))
            val downloading = downloadProgress in 0f..0.999f
            Row(
                Modifier
                    .fillMaxWidth()
                    .yumiPanel(14.dp)
                    .liquidClickable(
                        onClick = { if (isDownloaded) onDeleteDownload() else if (!downloading) onDownload() },
                        pressedScale = 0.97f,
                        glow = 0.06f,
                        radius = 14.dp,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    when {
                        isDownloaded -> Icons.Rounded.CheckCircle
                        downloadFailed -> Icons.Rounded.Refresh
                        else -> Icons.Rounded.FileDownload
                    },
                    contentDescription = null,
                    tint = if (isDownloaded) c.sage else c.accent,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    when {
                        isDownloaded -> "已下载 · 点此删除文件"
                        downloading -> "下载中 ${(downloadProgress * 100).toInt()}%"
                        downloadFailed -> "下载失败 · 点此重试"
                        else -> "下载这首歌曲（离线可听）"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = c.text,
                )
                Spacer(Modifier.weight(1f))
                if (downloading) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier
                            .width(64.dp)
                            .height(4.dp),
                        color = c.accent,
                        trackColor = c.hairline,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("加入歌单", style = MaterialTheme.typography.labelLarge, color = c.textDim)
            Spacer(Modifier.height(10.dp))
            if (playlists.isEmpty()) {
                Text(
                    "还没有歌单，先建一个吧。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textFaint,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    playlists.forEach { name ->
                        YumiPill(text = name, selected = false, onClick = { onAddToPlaylist(name) })
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .yumiPanel(14.dp, solid = c.raised)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.foundation.text.BasicTextField(
                    value = newName,
                    onValueChange = { newName = it.take(24) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.text),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(c.accent),
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 10.dp),
                    decorationBox = { inner ->
                        Box {
                            if (newName.isEmpty()) {
                                Text(
                                    "新建歌单…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.textFaint,
                                )
                            }
                            inner()
                        }
                    },
                )
                Text(
                    "创建",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (newName.isBlank()) c.textFaint else c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .liquidClickable(
                            onClick = {
                                val name = newName.trim()
                                newName = ""
                                onCreatePlaylist(name)
                            },
                            enabled = newName.isNotBlank(),
                            pressedScale = 0.93f,
                            glow = 0.08f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}
