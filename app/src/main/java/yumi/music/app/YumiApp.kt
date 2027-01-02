package yumi.music.app

import android.content.Intent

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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.GlassStyle
import yumi.music.app.design.LegacyDock
import yumi.music.app.design.LocalAmbientMotionPaused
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
import yumi.music.app.ui.components.GuideOverlay
import yumi.music.app.ui.components.LocateOrb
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
import yumi.music.app.ui.screens.TrashScreen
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
    val dockStyle by vm.dockStyle.collectAsStateWithLifecycle()
    val showDockPicker by vm.showDockPicker.collectAsStateWithLifecycle()
    val locateSignal by vm.locateTick.collectAsStateWithLifecycle()
    val showTrash by vm.showTrash.collectAsStateWithLifecycle()
    val trashState by vm.trash.collectAsStateWithLifecycle()
    val showGuide by vm.showGuide.collectAsStateWithLifecycle()
    val guideActions by vm.guideActions.collectAsStateWithLifecycle()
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

    BackHandler(enabled = showGuide) { vm.finishGuide() }
    BackHandler(enabled = showTrash) { vm.closeTrash() }
    BackHandler(enabled = showDockPicker) { vm.closeDockPicker() }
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
        // 全软件沉浸状态栏：内容从屏幕顶端铺起，各页把自己的顶部内容留到状态栏下方，
        // 滚动时列表可以真正滑到透明状态栏后面；只保留左右切口安全边距。
        val contentInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal)
        val compactBottom = 10.dp
        val wideBottom = 18.dp
        val contentBottom = if (wide) wideBottom else compactBottom
        val density = LocalDensity.current
        // 键盘弹出时隐藏迷你播放器和底栏，否则它们会盖住搜索结果最后几首。
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        val stateHolder = rememberSaveableStateHolder()

        val showChrome = !imeVisible && tab != Tab.Studio
        // 播放页打开时冻结主界面的全屏封面背景：切歌时不再在播放页背后加载并重算 25dp 整屏模糊，
        // 关闭播放页退场结束后再静默追上当前封面，避免横切切歌和关闭播放页时抢 GPU。
        var ambientCoverUrl by remember { mutableStateOf(player.song?.picUrl) }
        var ambientCoverSeed by remember {
            mutableStateOf(player.song?.let { "${it.name}${it.artist}" })
        }
        LaunchedEffect(showPlayer, player.song?.id) {
            val current = player.song
            val url = current?.picUrl
            val seed = current?.let { "${it.name}${it.artist}" }
            if (!showPlayer && (url != ambientCoverUrl || seed != ambientCoverSeed)) {
                delay(280L)
                ambientCoverUrl = url
                ambientCoverSeed = seed
            }
        }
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
            coverSeed = ambientCoverSeed,
            coverUrl = ambientCoverUrl,
        ) {
            // 播放页毛玻璃采样的是“打开播放页那一刻的主界面”，不是只有封面背景
            val contentBackdrop = rememberYumiBackdrop()
            Box(
                Modifier
                    .fillMaxSize()
                    .yumiBackdrop(contentBackdrop),
            ) {
            // 横竖屏共用一个内容节点；只增减导航，保留搜索焦点、表单和滚动位置。
            // 播放页盖住主界面时，暂停主界面的流光/动态条，让播放页采样的背景层保持静止，
            // 不再每帧重录整页并重算全屏模糊。
            CompositionLocalProvider(LocalAmbientMotionPaused provides showPlayer) {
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
                                // 底栏自带播放键（J/T）时，主页面不再重复悬浮播放条；
                                // 歌单详情和播放页有自己的底部播放器，不受这里影响。
                                if (wide || !dockStyle.hidesMiniPlayer) {
                                    MiniPlayer(
                                        state = player,
                                        progressFlow = vm.player.progress,
                                        modifier = if (wide) {
                                            Modifier.padding(horizontal = 24.dp).padding(bottom = 14.dp)
                                        } else Modifier.padding(horizontal = 12.dp),
                                        onOpen = vm::openPlayer,
                                        onToggle = { vm.togglePlay(); vm.noteGuideAction("mini") },
                                        onNext = { vm.next(); vm.noteGuideAction("mini") },
                                        onPrevious = { vm.previous(); vm.noteGuideAction("mini") },
                                        isFavorite = library.isFavorite(player.song),
                                        onFavorite = { player.song?.let(vm::toggleFavorite) },
                                    )
                                }
                                if (!wide) {
                                    CompositionLocalProvider(LocalGlassBackdrop provides dockBackdrop) {
                                        YumiDockBar(
                                            style = dockStyle,
                                            selected = tab,
                                            onSelect = vm::selectTab,
                                            legacyDock = legacyDock,
                                            playing = player.playing,
                                            onTogglePlay = { vm.togglePlay(); vm.noteGuideAction("mini") },
                                        )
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
                            AnimatedContent(
                                targetState = tab,
                                modifier = Modifier.fillMaxSize(),
                                contentKey = { it },
                                transitionSpec = {
                                    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                    // 整页切换不做缩放（整屏缩放需要额外大图层，低端机容易掉帧），只保留轻量淡入位移。
                                    ContentTransform(
                                        targetContentEnter = fadeIn(tween(120)) +
                                            slideInHorizontally(tween(150, easing = FastOutSlowInEasing)) { it * dir / 24 },
                                        initialContentExit = fadeOut(tween(80)) +
                                            slideOutHorizontally(tween(110, easing = FastOutLinearInEasing)) { -it * dir / 36 },
                                        sizeTransform = null,
                                    )
                                },
                                label = "tab-switch",
                            ) { currentTab ->
                                stateHolder.SaveableStateProvider(currentTab) {
                                    AppContent(
                                        vm = vm,
                                        tab = currentTab,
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
                                        trashOpen = showTrash,
                                        locateTick = locateSignal,
                                        locateEnabled = detail == null && !showPlayer && !showTrash,
                                        onLocateMiss = { vm.showMessage("当前列表没有正在播放的歌曲") },
                                        onLongPress = { actionSong = it },
                                        onOpenSettings = { vm.selectTab(Tab.Studio) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            // 歌单详情：覆盖主界面，但保留迷你播放器在底部之外
            AnimatedVisibility(
                visible = detail != null,
                modifier = Modifier.windowInsetsPadding(contentInsets),
                enter = slideInHorizontally(tween(190, easing = FastOutSlowInEasing)) { it / 6 } +
                    fadeIn(tween(130)),
                exit = slideOutHorizontally(tween(150, easing = FastOutLinearInEasing)) { it / 8 } +
                    fadeOut(tween(100)),
            ) {
                val d = detail
                if (d != null) {
                    CollectionDetailScreen(
                        detail = d,
                        player = player,
                        progressFlow = vm.player.progress,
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
                        locateTick = locateSignal,
                        locateEnabled = !showTrash && !showPlayer,
                        onLocateMiss = { vm.showMessage("当前歌单没有正在播放的歌曲") },
                        onMoveSong = { from, to -> d.localPlaylist?.let { vm.movePlaylistSong(it, from, to) } },
                        onSortSongs = { mode -> d.localPlaylist?.let { vm.sortPlaylistSongs(it, mode) } },
                        onRemoveSongs = { songs -> d.localPlaylist?.let { vm.removeSongsFromPlaylist(it, songs) } },
                        onAddToPlaylist = { name, songs -> vm.addSongsToPlaylist(name, songs) },
                        onAddFavorites = vm::addFavorites,
                        playlists = library.playlists,
                        onDownloadSongs = vm::downloadSongs,
                    )
                }
            }
            }

            // 全屏播放页
            AnimatedVisibility(
                visible = showPlayer,
                enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 6 } +
                    fadeIn(tween(140)),
                exit = slideOutVertically(tween(160, easing = FastOutLinearInEasing)) { it / 8 } +
                    fadeOut(tween(110)),
            ) {
                CompositionLocalProvider(LocalPlayerBackdrop provides contentBackdrop) {
                PlayerScreen(
                    state = player,
                    progressFlow = vm.player.progress,
                    lyrics = lyrics,
                    isFavorite = library.isFavorite(player.song),
                    wide = layout.splitPlayer,
                    showQueue = showQueue,
                    onClose = vm::closePlayer,
                    onToggle = vm::togglePlay,
                    onNext = { vm.next(); vm.noteGuideAction("player_swipe") },
                    onPrevious = { vm.previous(); vm.noteGuideAction("player_swipe") },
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
                    locateTick = locateSignal,
                    locateEnabled = showPlayer && !showTrash,
                )
                }
            }

            AnimatedVisibility(
                visible = showTrash,
                enter = slideInHorizontally(tween(180, easing = FastOutSlowInEasing)) { it / 6 } +
                    fadeIn(tween(120)),
                exit = slideOutHorizontally(tween(140, easing = FastOutLinearInEasing)) { it / 8 } +
                    fadeOut(tween(90)),
            ) {
                TrashScreen(
                    state = trashState,
                    wide = wide,
                    onBack = vm::closeTrash,
                    onRestorePlaylist = vm::restoreTrashPlaylist,
                    onRestoreSong = vm::restoreTrashSong,
                    onPurge = vm::purgeTrashItem,
                    onEmpty = vm::emptyTrash,
                )
            }

            // 歌曲定位按钮：搜索页、播放页和歌词页不显示；长按 1.5 秒打开底栏样式选择。
            val hideLocate = showPlayer || (tab == Tab.Search && detail == null && !showTrash)
            if (!imeVisible && !hideLocate && actionSong == null && shareTarget == null && !showDockPicker) {
                val locateBottom = when {
                    showPlayer && !showTrash -> 112.dp
                    showTrash -> 26.dp
                    detail != null -> 98.dp
                    tab == Tab.Studio -> 26.dp
                    wide -> 112.dp
                    dockStyle == DockStyle.NONE -> 92.dp
                    else -> 166.dp
                }
                LocateOrb(
                    onClick = {
                        vm.noteGuideAction("locate")
                        if (tab == Tab.Studio && detail == null && !showPlayer && !showTrash) {
                            vm.showMessage("正在播放：" + (player.song?.name ?: "暂无歌曲"))
                            vm.openPlayer()
                        } else if (showTrash) {
                            vm.showMessage("回收站里没有可定位的歌曲")
                        } else {
                            vm.locateCurrent()
                        }
                    },
                    onLongPress = {
                        vm.noteGuideAction("dock")
                        vm.openDockPicker()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(
                            end = if (wide) 36.dp else 18.dp,
                            bottom = locateBottom,
                        ),
                )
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

    if (showDockPicker) {
        DockPickerDialog(
            current = dockStyle,
            onSelect = vm::setDockStyle,
            onDismiss = vm::closeDockPicker,
        )
    }

    if (showGuide) {
        GuideOverlay(actions = guideActions, onFinish = vm::finishGuide)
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
    trashOpen: Boolean = false,
    locateTick: Int,
    locateEnabled: Boolean,
    onLocateMiss: () -> Unit,
    onLongPress: (Song) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val themeAccent by vm.themeAccent.collectAsStateWithLifecycle()
    when (tab) {
        Tab.Listen -> HomeScreen(
            home = home,
            player = player,
            favorites = library.favorites,
            wide = wide,
            bottomPadding = bottomPadding,
            locateTick = locateTick,
            locateEnabled = locateEnabled,
            onLocateMiss = onLocateMiss,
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
            myUid = account.id,
            myNick = account.nick,
            onMessage = vm::showMessage,
            favorites = library.favorites,
            wide = wide,
            bottomPadding = bottomPadding,
            locateTick = locateTick,
            locateEnabled = locateEnabled,
            onLocateMiss = onLocateMiss,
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
            trashOpen = trashOpen,
            locateTick = locateTick,
            locateEnabled = locateEnabled,
            onLocateMiss = onLocateMiss,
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
            onOpenTrash = vm::openTrash,
            onOpenMiyo = {
                vm.noteGuideAction("miyo")
                runCatching {
                    val intent = Intent(context, MiyoSquareActivity::class.java)
                    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            },
            onFavoritesSort = vm::setFavoritesSort,
            onFavoriteMove = vm::moveFavorite,
            onRemoveFavorites = vm::removeFavorites,
            onAddSongsToPlaylist = { name, songs -> vm.addSongsToPlaylist(name, songs) },
        )
        Tab.Studio -> StudioScreen(
            qualityLabels = vm.repository.qualityLabels,
            qualityIndex = vm.repository.qualityIndex,
            wide = wide,
            bottomPadding = bottomPadding,
            onQuality = vm::setQuality,
            onEffect = vm::setEffect,
            onBack = { vm.selectTab(Tab.Library) },
            themeAccentId = themeAccent.id,
            onThemeAccent = { id ->
                vm.setThemeAccent(id)
                vm.noteGuideAction("accent")
            },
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
    var dragSlot by remember { mutableStateOf<Float?>(null) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(top = 6.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val dockHeight = 64.dp
        val dockWidth = (maxWidth - 28.dp).coerceAtMost(520.dp)
        val slotWidth = dockWidth / tabItems.size
        val clearSurface = if (glass) {
            yumi.music.app.design.clearDockSurface(c.isDark, dockHeight / 2, legacyDock)
        } else null
        val shadowColor = Color.Black.copy(alpha = if (c.isDark) 0.55f else 0.16f)
        val rim = Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (c.isDark) 0.40f else 0.82f),
                Color.White.copy(alpha = if (c.isDark) 0.06f else 0.16f),
                c.text.copy(alpha = 0.10f),
            ),
        )
        // 一层统一的薄雾：折射交给玻璃，读字交给它。
        // 之前三个页面厚薄不一，是因为每处各写了一套底色，这里收敛成一份。
        val scrim = Brush.verticalGradient(
            listOf(
                c.raised.copy(alpha = if (c.isDark) 0.72f else 0.86f),
                c.surface.copy(alpha = if (c.isDark) 0.60f else 0.78f),
            ),
        )
        // 胶囊本体：先裁形，再折射，再压雾，最后细边收口。
        val capsule = Modifier
            .shadow(
                elevation = if (c.isDark) 22.dp else 16.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor,
            )
            .clip(CircleShape)
            .then(
                when {
                    clearSurface != null -> clearSurface
                    glass -> Modifier.liquidGlass(c.isDark, dockHeight / 2, strength = 1f)
                    else -> Modifier
                },
            )
            .background(scrim, CircleShape)
            // 走折射时折射层自己已经带了一道边，别再叠第二道。
            .then(if (clearSurface == null) Modifier.border(0.9.dp, rim, CircleShape) else Modifier)

        Box(
            Modifier
                .width(dockWidth)
                .height(dockHeight)
                .then(capsule),
        ) {
            // 上半圈一道很薄的高光，玻璃的厚度感全靠它，和背景有没有颜色无关。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(dockHeight / 2)
                    .clip(RoundedCornerShape(topStart = dockHeight / 2, topEnd = dockHeight / 2))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (c.isDark) 0.09f else 0.26f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )

            // 选中态：一块跟着手指走的玻璃药丸，用弹簧换位，不做定时高亮。
            val animated by animateFloatAsState(
                targetValue = dragSlot ?: selectedIndex.toFloat(),
                animationSpec = spring(dampingRatio = 0.80f, stiffness = 520f),
                label = "dockLens",
            )
            Box(
                Modifier
                    .offset(x = slotWidth * animated + 5.dp, y = 7.dp)
                    .width(slotWidth - 10.dp)
                    .height(dockHeight - 14.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                c.accent.copy(alpha = if (c.isDark) 0.40f else 0.24f),
                                c.accent.copy(alpha = if (c.isDark) 0.14f else 0.07f),
                            ),
                        ),
                    )
                    .border(
                        0.8.dp,
                        c.accent.copy(alpha = if (c.isDark) 0.54f else 0.32f),
                        RoundedCornerShape(50),
                    ),
            )
            Box(
                Modifier
                    .offset(x = slotWidth * animated + 5.dp, y = 7.dp)
                    .width(slotWidth - 10.dp)
                    .height((dockHeight - 14.dp) / 2)
                    .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (c.isDark) 0.10f else 0.30f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )

            val activeTint = c.accent
            val idleTint = c.text.copy(alpha = if (c.isDark) 0.62f else 0.52f)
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
                    val pressScale by animateFloatAsState(
                        targetValue = if (pressed) 0.90f else 1f,
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
                        label = "dockPress",
                    )
                    val activeScale by animateFloatAsState(
                        targetValue = if (active) 1.10f else 1f,
                        animationSpec = spring(dampingRatio = 0.52f, stiffness = 460f),
                        label = "dockIconActive",
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (active) activeTint else idleTint,
                        animationSpec = tween(200),
                        label = "dockIconTint",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (focused) {
                                    Modifier.border(2.dp, c.accent, RoundedCornerShape(50))
                                } else {
                                    Modifier
                                },
                            )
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
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            },
                        ) {
                            Icon(
                                item.icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier
                                    .size(21.dp)
                                    .graphicsLayer {
                                        scaleX = activeScale
                                        scaleY = activeScale
                                    },
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    letterSpacing = 0.2.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = iconTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SideRail(selected: Tab, onSelect: (Tab) -> Unit, compact: Boolean) {
    val c = yumiColors
    Column(
        Modifier
            .width(if (LocalGlassEnabled.current) 104.dp else 96.dp)
            .fillMaxHeight()
            .statusBarsPadding()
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
            val railBg by animateColorAsState(
                if (active) c.accent.copy(alpha = 0.14f) else Color.Transparent,
                tween(200),
                label = "railBg",
            )
            val railTint by animateColorAsState(
                if (active) c.accent else c.textFaint,
                tween(200),
                label = "railTint",
            )
            val railScale by animateFloatAsState(
                if (active) 1.10f else 1f,
                spring(dampingRatio = 0.52f, stiffness = 460f),
                label = "railScale",
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(railBg)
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
                    tint = railTint,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            scaleX = railScale
                            scaleY = railScale
                        },
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = railTint,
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
