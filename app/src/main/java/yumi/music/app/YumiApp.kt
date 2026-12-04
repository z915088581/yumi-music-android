package yumi.music.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.liquidTouchGlow
import yumi.music.app.design.seedTint
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.MiniPlayer
import yumi.music.app.ui.components.YumiPill
import yumi.music.app.ui.screens.CollectionDetailScreen
import yumi.music.app.ui.screens.HomeScreen
import yumi.music.app.ui.screens.LibraryScreen
import yumi.music.app.ui.screens.PlayerScreen
import yumi.music.app.ui.screens.SearchScreen
import yumi.music.app.ui.screens.StudioScreen
import yumi.music.model.Song

private data class TabItem(val tab: Tab, val label: String, val icon: ImageVector)

private val tabItems = listOf(
    TabItem(Tab.Listen, "聆听", Icons.Rounded.Radio),
    TabItem(Tab.Library, "唱片架", Icons.Rounded.LibraryMusic),
    TabItem(Tab.Studio, "调音台", Icons.Rounded.Equalizer),
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun YumiApp(vm: YumiViewModel) {
    val c = yumiColors
    val tab by vm.tab.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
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
    BackHandler(enabled = !showPlayer && detail == null && tab != Tab.Listen) {
        vm.selectTab(Tab.Listen)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp || (maxWidth >= 700.dp && maxWidth > maxHeight)
        val compactBottom = 10.dp
        val wideBottom = 18.dp
        val contentBottom = if (wide) wideBottom else compactBottom
        val stateHolder = rememberSaveableStateHolder()

        AmbientBackdrop(
            Modifier.fillMaxSize(),
            coverSeed = player.song?.let { "${it.name}${it.artist}" },
            coverUrl = player.song?.picUrl,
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
                                    player = player,
                                    dark = dark,
                                    glass = glass,
                                    glassStyle = glassStyle,
                                    wide = true,
                                    bottomPadding = contentBottom,
                                    onLongPress = { actionSong = it },
                                )
                            }
                        }
                        MiniPlayer(
                            state = player,
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .padding(bottom = 14.dp),
                            onOpen = vm::openPlayer,
                            onToggle = vm::togglePlay,
                            onNext = vm::next,
                        )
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
                                player = player,
                                dark = dark,
                                glass = glass,
                                glassStyle = glassStyle,
                                wide = false,
                                bottomPadding = contentBottom,
                                onLongPress = { actionSong = it },
                            )
                        }
                    }
                    MiniPlayer(
                        state = player,
                        modifier = Modifier.padding(horizontal = 12.dp),
                        onOpen = vm::openPlayer,
                        onToggle = vm::togglePlay,
                        onNext = vm::next,
                    )
                    BottomBar(
                        selected = tab,
                        onSelect = vm::selectTab,
                    )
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
                    )
                }
            }

            // 全屏播放页
            AnimatedVisibility(
                visible = showPlayer,
                enter = slideInVertically(tween(380)) { it / 3 } + fadeIn(tween(260)),
                exit = slideOutVertically(tween(300)) { it / 3 } + fadeOut(tween(200)),
            ) {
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
                    onPlayIndex = { index -> vm.playFrom(player.queue, index) },
                    onAddToPlaylist = { actionSong = it },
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
            onDismiss = { actionSong = null },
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
}

@Composable
private fun AppContent(
    vm: YumiViewModel,
    tab: Tab,
    home: HomeUiState,
    search: SearchUiState,
    library: LibraryUiState,
    player: yumi.music.app.playback.PlaybackUiState,
    dark: Boolean,
    glass: Boolean,
    glassStyle: yumi.music.app.design.GlassStyle,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onLongPress: (Song) -> Unit,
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
                sources = vm.repository.sources,
                wide = wide,
                bottomPadding = bottomPadding,
                onQueryChange = vm::onQueryChange,
                onSubmit = vm::submitSearch,
                onSelectSource = vm::selectSource,
                onTapHistory = vm::tapHistory,
                onClearHistory = vm::clearHistory,
                onPlay = { list, index -> vm.playFrom(list, index) },
                onToggleFavorite = vm::toggleFavorite,
                onLongPress = onLongPress,
            )
            Tab.Library -> LibraryScreen(
                state = library,
                player = player,
                wide = wide,
                bottomPadding = bottomPadding,
                onPlay = { list, index -> vm.playFrom(list, index) },
                onToggleFavorite = vm::toggleFavorite,
                onLongPress = onLongPress,
                onOpenPlaylist = vm::openLocalPlaylist,
                onCreatePlaylist = vm::createPlaylist,
                onDeletePlaylist = vm::removePlaylist,
                onClearRecent = vm::clearRecent,
            )
            Tab.Studio -> StudioScreen(
                sources = vm.repository.sources,
                sourceIndex = search.sourceIndex,
                qualityLabels = vm.repository.qualityLabels,
                qualityIndex = vm.repository.qualityIndex,
                dark = dark,
                glass = glass,
                glassStyle = glassStyle,
                wide = wide,
                bottomPadding = bottomPadding,
                onSource = vm::setSource,
                onQuality = vm::setQuality,
                onToggleTheme = vm::toggleTheme,
                onToggleGlass = vm::toggleGlass,
                onGlassStyle = vm::setGlassStyle,
            )
        }
    }
}

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    Box(
        Modifier
            .fillMaxWidth()
            .then(
                if (glass) {
                    // 玻璃模式：底栏浮起来变成一颗胶囊，不和页面硬切一刀
                    Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                        .height(56.dp)
                        .liquidGlass(c.isDark, 24.dp, 1f, c.accent.copy(alpha = 0.55f))
                } else {
                    Modifier
                        .background(c.background.copy(alpha = 0.96f))
                        .navigationBarsPadding()
                        .height(60.dp)
                        .drawBehind {
                            drawLine(
                                color = c.hairline,
                                start = androidx.compose.ui.geometry.Offset(0f, 0f),
                                end = androidx.compose.ui.geometry.Offset(size.width, 0f),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                },
            ),
    ) {
        NavTabs(selected, onSelect)
    }
}

/**
 * 底部导航：选中态是一颗滑动的胶囊（参考 AndroidLiquidGlass 的 LiquidBottomTabs），
 * 切换时用弹簧过渡，带一点过冲，比直接换色更有「液体」感。
 */
@Composable
private fun NavTabs(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = yumiColors
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val count = tabItems.size
        val index = tabItems.indexOfFirst { it.tab == selected }.coerceAtLeast(0)
        val tabWidth = maxWidth / count
        val offset by animateDpAsState(
            targetValue = tabWidth * index,
            animationSpec = spring(dampingRatio = 0.76f, stiffness = 380f),
            label = "navPill",
        )
        Box(
            Modifier
                .offset(x = offset)
                .padding(horizontal = 5.dp, vertical = 5.dp)
                .width(tabWidth - 10.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(c.accent.copy(alpha = 0.15f))
                .border(1.dp, c.accent.copy(alpha = 0.28f), RoundedCornerShape(50)),
        )
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabItems.forEach { item ->
                TabEntry(
                    item = item,
                    active = item.tab == selected,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(item.tab) },
                )
            }
        }
    }
}

@Composable
private fun TabEntry(
    item: TabItem,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Column(
        modifier = modifier
            .fillMaxHeight()
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.94f,
                glow = 0.10f,
                radius = 18.dp,
            )
            .liquidTouchGlow(glow = 0.10f, radius = 42.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            item.icon,
            contentDescription = item.label,
            tint = if (active) c.accent else c.textFaint,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            item.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) c.accent else c.textFaint,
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
                    .liquidTouchGlow(glow = 0.10f, radius = 48.dp)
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
    onDismiss: () -> Unit,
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
            Spacer(Modifier.height(20.dp))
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
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.raised)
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
