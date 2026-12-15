package yumi.music.app

import androidx.activity.compose.BackHandler
import kotlin.math.roundToInt
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import kotlinx.coroutines.launch
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.GlassStyle
import yumi.music.app.design.LegacyDock
import yumi.music.app.design.LocalLegacyDock
import yumi.music.app.design.LocalGlassBackdrop
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.LocalGlassStyle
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
import yumi.music.app.design.rememberLegacyDock
import yumi.music.app.design.rememberYumiBackdrop
import yumi.music.app.design.yumiBackdrop

private data class TabItem(val tab: Tab, val label: String, val icon: ImageVector)

// 设置不再占底栏，入口移到「我的」右上角；中间放最常用的搜索。
private val tabItems = listOf(
    TabItem(Tab.Listen, "聆听", Icons.Rounded.Radio),
    TabItem(Tab.Search, "搜索", Icons.Rounded.Search),
    TabItem(Tab.Library, "我的", Icons.Rounded.Person),
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun YumiApp(vm: YumiViewModel, layout: WindowLayout) {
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

    Box(Modifier.fillMaxSize()) {
        val wide = layout.useRail
        val contentInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
        val compactBottom = 10.dp
        val wideBottom = 18.dp
        val contentBottom = if (wide) wideBottom else compactBottom
        val density = LocalDensity.current
        // 键盘弹出时隐藏迷你播放器和底栏，否则它们会盖住搜索结果最后几首。
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        val stateHolder = rememberSaveableStateHolder()

        val showChrome = !imeVisible && tab != Tab.Studio
        val clearDock = showChrome && !wide && LocalGlassEnabled.current &&
            LocalGlassStyle.current == GlassStyle.Clear
        val legacyDock = rememberLegacyDock(
            enabled = clearDock,
            routeKey = tab,
            paused = showPlayer || detail != null || showQueue || actionSong != null || shareTarget != null,
        )
        AmbientBackdrop(
            ambientModifier = legacyDock?.ambient ?: Modifier,
            modifier = Modifier.fillMaxSize(),
            coverSeed = player.song?.let { "${it.name}${it.artist}" },
            coverUrl = player.song?.picUrl,
        ) {
            // 播放页毛玻璃采样的是“打开播放页那一刻的主界面”，不是只有封面背景
            val contentBackdrop = rememberYumiBackdrop()
            Box(
                Modifier
                    .fillMaxSize()
                    .yumiBackdrop(contentBackdrop),
            ) {
            // 横竖屏共用一个内容节点；只增减导航，保留搜索焦点、表单和滚动位置。
            Row(Modifier.fillMaxSize().windowInsetsPadding(contentInsets)) {
                if (wide) {
                    SideRail(
                        selected = tab,
                        onSelect = vm::selectTab,
                        compact = layout.compactRail,
                    )
                }
                val ambient = LocalGlassBackdrop.current
                // 只给底栏录制滚动内容；播放器使用的外层 contentBackdrop 包含底栏本身，不能回采。
                val routeBackdrop = if (clearDock && ambient != null) {
                    rememberYumiBackdrop()
                } else null
                val dockBackdrop = if (routeBackdrop != null && ambient != null) {
                    rememberCombinedBackdrop(ambient, routeBackdrop)
                } else ambient
                Scaffold(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .imePadding()
                        .then(if (wide || tab == Tab.Studio) Modifier.navigationBarsPadding() else Modifier),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        if (showChrome) {
                            Column {
                                MiniPlayer(
                                    state = player,
                                    modifier = if (wide) {
                                        Modifier.padding(horizontal = 24.dp).padding(bottom = 14.dp)
                                    } else Modifier.padding(horizontal = 12.dp),
                                    onOpen = vm::openPlayer,
                                    onToggle = vm::togglePlay,
                                    onNext = vm::next,
                                    onPrevious = vm::previous,
                                    isFavorite = library.isFavorite(player.song),
                                    onFavorite = { player.song?.let(vm::toggleFavorite) },
                                )
                                if (!wide) {
                                    CompositionLocalProvider(LocalGlassBackdrop provides dockBackdrop) {
                                        BottomBar(tab, vm::selectTab, legacyDock)
                                    }
                                }
                            }
                        }
                    },
                ) { barPadding ->
                    // 实测高度含迷你播放器、字体缩放和系统导航栏。浮动时只给列表尾部留白，
                    // 其他模式仍从视口扣除底栏高度，不改变宽屏、普通主题或静态回退的布局。
                    val floating = routeBackdrop != null || legacyDock != null
                    val overlap = if (floating) barPadding.calculateBottomPadding() else 0.dp
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(if (!floating) Modifier.padding(barPadding) else Modifier)
                            .yumiBackdrop(routeBackdrop)
                            .then(legacyDock?.route ?: Modifier),
                    ) {
                        CompositionLocalProvider(LocalLegacyDock provides legacyDock) {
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
                                    wide = wide,
                                    bottomPadding = contentBottom + overlap,
                                    onLongPress = { actionSong = it },
                                    onOpenSettings = { vm.selectTab(Tab.Studio) },
                                )
                            }
                        }
                    }
                }
            }

            // 歌单详情：覆盖主界面，但保留迷你播放器在底部之外
            AnimatedVisibility(
                visible = detail != null,
                modifier = Modifier.windowInsetsPadding(contentInsets),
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
                    wide = layout.splitPlayer,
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
    when (tab) {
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

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, legacyDock: LegacyDock?) {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val selectedIndex = tabItems.indexOfFirst { it.tab == selected }.coerceAtLeast(0)

    // The selection is always present. Only direct manipulation moves it between slots;
    // taps and keyboard actions update immediately, without a second timed highlight.
    var dragSlot by remember { mutableStateOf<Float?>(null) }
    val dockHeight = maxOf(56.dp, 36.dp + with(LocalDensity.current) { 16.sp.toDp() })
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val inset = 4.dp
        val dockWidth = (maxWidth * 0.84f).coerceIn(240.dp, 600.dp).coerceAtMost(maxWidth)
        val slotWidth = (dockWidth - inset * 2).coerceAtLeast(0.dp) / tabItems.size
        val clearSurface = if (glass) yumi.music.app.design.clearDockSurface(c.isDark, dockHeight / 2, legacyDock) else null
        // 底栏的填充在三种页面里必须一模一样：通透玻璃原来几乎不填充，换到背景平一点的页面
        // （搜索、我的）就跟没做玻璃一样。这里统一加一层可读的填充，再把透度压下来。
        val rim = Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (c.isDark) 0.34f else 0.82f),
                Color.White.copy(alpha = if (c.isDark) 0.06f else 0.20f),
                c.text.copy(alpha = 0.16f),
            ),
        )
        val capsule = when {
            clearSurface != null -> {
                // 通透样式：折射照旧，但底压到 8 成以上。以前 6 成太透，
                // 换到搜索/我的这种平背景页面就跟没开玻璃一样，只剩一层灰。
                val fill = Brush.verticalGradient(
                    listOf(
                        c.raised.copy(alpha = if (c.isDark) 0.86f else 0.92f),
                        c.background.copy(alpha = if (c.isDark) 0.74f else 0.84f),
                        c.accent.copy(alpha = if (c.isDark) 0.18f else 0.10f),
                    ),
                )
                clearSurface
                    .background(fill, CircleShape)
                    .border(1.dp, rim, CircleShape)
            }
            glass -> Modifier
                .shadow(6.dp, CircleShape, clip = false)
                .liquidGlass(c.isDark, dockHeight / 2, strength = 1f)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            c.raised.copy(alpha = if (c.isDark) 0.86f else 0.92f),
                            c.background.copy(alpha = if (c.isDark) 0.78f else 0.84f),
                            c.accent.copy(alpha = if (c.isDark) 0.12f else 0.07f),
                        ),
                    ),
                    CircleShape,
                )
                .border(1.dp, rim, CircleShape)
            else -> Modifier.background(c.raised, CircleShape)
        }
        Box(
            Modifier
                .width(dockWidth)
                .height(dockHeight)
                .then(capsule)
                .padding(inset),
        ) {
            // 胶囊自己的高光：没有花哨背景的页面（搜索、我的）也要看得出是玻璃，
            // 顶部一道白高光 + 底部一点强调色，跟折射叠在一起才像一块材质。
            if (clearSurface != null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = if (c.isDark) 0.16f else 0.36f),
                                0.42f to Color.Transparent,
                                1f to c.accent.copy(alpha = if (c.isDark) 0.10f else 0.06f),
                            ),
                        ),
                )
            }
            // Only the outer capsule samples the backdrop. Tint and a fine rim give
            // the inner lens depth without blurring the icons or adding another pass.
            val lens = if (clearSurface != null) {
                Modifier
                    .background(c.accent.copy(alpha = if (c.isDark) 0.12f else 0.08f), CircleShape)
                    .border(1.dp, c.accent.copy(alpha = if (c.isDark) 0.38f else 0.30f), CircleShape)
            } else if (glass) {
                Modifier
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (c.isDark) 0.14f else 0.46f),
                                c.accent.copy(alpha = 0.13f),
                                c.accent.copy(alpha = 0.20f),
                            ),
                        ),
                        CircleShape,
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (c.isDark) 0.35f else 0.90f),
                                c.accent.copy(alpha = 0.24f),
                            ),
                        ),
                        CircleShape,
                    )
            } else {
                Modifier.background(c.accent.copy(alpha = 0.16f), CircleShape)
            }
            Box(
                Modifier
                    .offset {
                        val slot = dragSlot ?: selectedIndex.toFloat()
                        IntOffset((slotWidth.toPx() * slot).roundToInt(), 0)
                    }
                    .width(slotWidth)
                    .fillMaxHeight()
                    .then(lens),
            )
            // Limit contrast treatment to the glyph outlines, not three pale clouds over the lens.
            val outline = if (c.isDark) Color.Black else Color.White
            val labelShadow = if (clearSurface != null) {
                Shadow(outline.copy(alpha = 0.86f), Offset.Zero, with(LocalDensity.current) { 1.4.dp.toPx() })
            } else null
            Row(
                Modifier
                    .fillMaxSize()
                    .selectableGroup()
                    .pointerInput(slotWidth, rtl) {
                        var lastIndex = -1
                        fun track(x: Float) {
                            val fraction = x / size.width.coerceAtLeast(1)
                            val position = (if (rtl) 1f - fraction else fraction) * tabItems.size
                            dragSlot = (position - 0.5f).coerceIn(0f, tabItems.lastIndex.toFloat())
                            val next = position.toInt().coerceIn(0, tabItems.lastIndex)
                            if (next != lastIndex) {
                                lastIndex = next
                                currentOnSelect(tabItems[next].tab)
                            }
                        }
                        try {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { offset ->
                                    lastIndex = tabItems.indexOfFirst { it.tab == currentSelected }
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    track(offset.x)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    track(change.position.x)
                                },
                                onDragEnd = { dragSlot = null },
                                onDragCancel = { dragSlot = null },
                            )
                        } finally {
                            // Resizing the window cancels this detector even mid-drag.
                            dragSlot = null
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabItems.forEach { item ->
                    val active = selected == item.tab
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    val focused by source.collectIsFocusedAsState()
                    val tint = when {
                        clearSurface == null -> if (active) c.accent else c.text.copy(alpha = 0.78f)
                        active -> androidx.compose.ui.graphics.lerp(c.accent, c.text, 0.45f)
                        else -> c.text
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(if (focused) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                            .then(if (pressed) Modifier.background(c.accent.copy(alpha = 0.09f), CircleShape) else Modifier)
                            .selectable(
                                selected = active,
                                role = Role.Tab,
                                interactionSource = source,
                                indication = null,
                                onClick = { onSelect(item.tab) },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (clearSurface != null) {
                            ClearDockIcon(item.icon, tint, outline)
                        } else {
                            Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                letterSpacing = 0.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                shadow = labelShadow,
                            ),
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClearDockIcon(icon: ImageVector, tint: Color, outline: Color) {
    val painter = rememberVectorPainter(icon)
    Box(Modifier.size(22.dp).drawWithCache {
        val edge = 0.75.dp.toPx()
        val halo = ColorFilter.tint(outline.copy(alpha = 0.70f))
        val foreground = ColorFilter.tint(tint)
        onDrawBehind {
            for (i in 0..3) {
                val x = if (i == 0) -edge else if (i == 1) edge else 0f
                val y = if (i == 2) -edge else if (i == 3) edge else 0f
                translate(x, y) { with(painter) { draw(size, colorFilter = halo) } }
            }
            with(painter) { draw(size, colorFilter = foreground) }
        }
    })
}

@Composable
private fun SideRail(selected: Tab, onSelect: (Tab) -> Unit, compact: Boolean) {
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
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = if (compact) 4.dp else 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (compact) Arrangement.Center else Arrangement.Top,
    ) {
        if (!compact) {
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
        }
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
                    .padding(vertical = if (compact) 8.dp else 12.dp),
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
