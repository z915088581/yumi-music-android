package yumi.music.app.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import yumi.music.app.SearchUiState
import yumi.music.app.design.Citron
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.shimmer
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.playback.PlaybackUiState
import yumi.music.app.ui.components.EmptyState
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.RoundIconButton
import yumi.music.app.ui.components.SongRow
import yumi.music.app.ui.components.YumiPill
import yumi.music.app.scan.ScanActivity
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.MiyoMyStatusCard
import yumi.music.app.ui.components.MiyoOnlineUserRow
import yumi.music.app.ui.components.MiyoUserChatDialog
import yumi.music.app.ui.components.MiyoUserProfileDialog
import yumi.music.app.ui.components.miyoOtherStatus
import yumi.music.app.ui.components.miyoSelfStatus
import yumi.music.app.MiyoSquareActivity
import yumi.music.MiyoDirectory
import yumi.music.MiyoSocialStore
import yumi.music.model.MiyoUser
import yumi.music.model.Song
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    player: PlaybackUiState,
    favorites: List<Song>,
    myUid: String = "",
    myNick: String = "",
    onMessage: (String) -> Unit = {},
    wide: Boolean,
    bottomPadding: Dp,
    locateTick: Int = 0,
    locateEnabled: Boolean = true,
    onLocateMiss: () -> Unit = {},
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onTapHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    onOpenArtist: (String, List<Song>, String) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onLongPress: (Song) -> Unit,
) {
    val c = yumiColors
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val resultsListState = rememberLazyListState()
    yumi.music.app.design.TrackLegacyDock(resultsListState)
    val scope = rememberCoroutineScope()
    val resultsCurrent = player.song?.let { cur ->
        state.results.indexOfFirst { it.id == cur.id }
    } ?: -1
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    // 键盘弹出时底部的 dock 会被盖住，列表不再为它留白，避免最后几首被顶到键盘后面
    val listBottom = if (imeVisible) 12.dp else bottomPadding
    var focused by remember { mutableStateOf(false) }
    // 0 = 歌曲，1 = 歌手，2 = 用户
    var searchTab by remember { mutableStateOf(0) }
    val fieldBorder by animateColorAsState(if (focused) c.accent else c.hairline, tween(180), label = "searchBorder")
    val fieldIcon by animateColorAsState(if (focused) c.accent else c.textFaint, tween(180), label = "searchIcon")
    val fieldGlow by animateColorAsState(
        if (focused) c.accent.copy(alpha = 0.10f) else Color.Transparent,
        tween(220),
        label = "searchGlow",
    )
    val context = LocalContext.current
    val socialUid = myUid.ifBlank { "guest" }.trim()
    var profileUser by remember { mutableStateOf<MiyoUser?>(null) }
    var chatUser by remember { mutableStateOf<MiyoUser?>(null) }
    var friendRevision by remember { mutableStateOf(0) }
    var privacyMode by remember(socialUid) {
        mutableStateOf(MiyoSocialStore.getPrivacy(context, socialUid))
    }
    var privacyRevision by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                privacyMode = MiyoSocialStore.getPrivacy(context, socialUid)
                privacyRevision++
                friendRevision++
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val currentSongTitle = player.song?.name.orEmpty()
    fun addFriend(user: MiyoUser) {
        if (user.self || user.id == socialUid) {
            onMessage("这是你自己")
        } else if (MiyoSocialStore.isFriend(context, socialUid, user.id)) {
            onMessage("你们已经是好友了")
        } else {
            MiyoSocialStore.setFriend(context, socialUid, user)
            friendRevision++
            onMessage(
                if (user.bot) "已添加 ${user.nick} 为好友"
                else "好友申请已发送给 ${user.nick}",
            )
        }
    }
    var seenLocate by remember { mutableStateOf(locateTick) }
    LaunchedEffect(locateTick, locateEnabled) {
        if (locateTick != seenLocate) {
            seenLocate = locateTick
            if (!locateEnabled) return@LaunchedEffect
            if (resultsCurrent >= 0) {
                focus.clearFocus()
                resultsListState.animateScrollToItem(resultsCurrent)
            } else onLocateMiss()
        }
    }
    val artistGroups = remember(state.results) {
        val map = LinkedHashMap<String, MutableList<Song>>()
        state.results.forEach { song ->
            val name = song.artist.substringBefore('/').substringBefore('、').trim()
            if (name.isNotEmpty()) map.getOrPut(name) { mutableListOf() }.add(song)
        }
        map
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        SearchHeader(wide, state.searched, listBottom, statusTop) { compact ->
            if (!imeVisible && !compact) {
                Label("Search · 全源聚合")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "找一首，\n刚好合拍的。",
                    style = if (wide) MaterialTheme.typography.displayMedium
                    else MaterialTheme.typography.displaySmall,
                    color = c.text,
                )
                Spacer(Modifier.height(18.dp))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .yumiPanel(18.dp, solid = c.surface)
                    .background(fieldGlow, RoundedCornerShape(18.dp))
                    .border(
                        width = if (focused) 1.5.dp else 1.dp,
                        color = fieldBorder,
                        shape = RoundedCornerShape(18.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = fieldIcon,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "歌名、歌手、专辑，或直接粘贴分享链接",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textFaint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focus.clearFocus()
                            onSubmit()
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused },
                    )
                }
                AnimatedVisibility(
                    visible = state.query.isNotEmpty(),
                    enter = fadeIn(tween(140)) + scaleIn(spring(dampingRatio = 0.55f, stiffness = 520f), initialScale = 0.5f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.5f),
                ) {
                    RoundIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "清空",
                        size = 28.dp,
                        tint = c.textDim,
                        onClick = { onQueryChange("") },
                    )
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(c.accent.copy(alpha = 0.10f))
                        .border(1.dp, c.accent.copy(alpha = 0.24f), CircleShape)
                        .liquidClickable(
                            onClick = {
                                context.startActivity(Intent(context, ScanActivity::class.java))
                            },
                            pressedScale = 0.88f,
                            glow = 0.10f,
                            radius = 16.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.QrCodeScanner,
                        contentDescription = "扫一扫",
                        tint = c.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 6.dp else if (imeVisible) 10.dp else 14.dp))

            AnimatedVisibility(
                visible = !imeVisible && state.query.isBlank() && state.history.isNotEmpty(),
                enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 8 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 10 },
            ) {
              Column {
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("最近搜索")
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "清空",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textFaint,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .liquidClickable(
                                onClick = onClearHistory,
                                pressedScale = 0.92f,
                                glow = 0.07f,
                                radius = 50.dp,
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.history.take(10).forEachIndexed { index, kw ->
                        Box(
                            Modifier
                                .revealOnEnter(index = index, offsetY = 8.dp, initialScale = 0.94f)
                                .yumiPanel(50.dp, solid = c.surface)
                                .border(1.dp, c.hairline, RoundedCornerShape(50))
                                .liquidClickable(
                                    onClick = { onTapHistory(kw) },
                                    pressedScale = 0.94f,
                                    glow = 0.08f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 13.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = kw,
                                style = MaterialTheme.typography.labelLarge,
                                color = c.textDim,
                            )
                        }
                    }
                }
              }
            }

            AnimatedVisibility(
                visible = state.query.isBlank() && state.history.isEmpty(),
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(120)),
            ) {
            if (true) {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "试试：晴天 / 林俊杰 / 车载夜行 / 爵士",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textFaint,
                )
            }
            }

            if (state.searched) {
                if (!compact) Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val tabs = listOf(
                        "歌曲" to state.results.size,
                        "歌手" to if (state.artists.isNotEmpty()) state.artists.size else artistGroups.size,
                        "用户" to 0,
                    )
                    tabs.forEachIndexed { index, (label, count) ->
                        YumiPill(
                            text = if (count > 0) "$label $count" else label,
                            selected = searchTab == index,
                            onClick = { searchTab = index },
                        )
                    }
                }
                Spacer(Modifier.height(if (compact) 4.dp else 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(
                        when {
                            state.loading -> "搜索中…"
                            searchTab == 0 -> "找到 ${state.results.size} 首"
                            searchTab == 1 -> "歌手 ${artistGroups.size} 位"
                            else -> "用户"
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    if (searchTab == 0 && state.results.isNotEmpty()) {
                        Text(
                            text = "播放全部",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .liquidClickable(
                                    onClick = { onPlay(state.results, 0) },
                                    pressedScale = 0.92f,
                                    glow = 0.07f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = searchTab,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                // 结果区高度随标签变化很大，关闭默认的尺寸过渡，避免整块列表逐帧重排。
                ContentTransform(
                    targetContentEnter = fadeIn(tween(110)) +
                        slideInHorizontally(tween(140)) { it * dir / 24 },
                    initialContentExit = fadeOut(tween(80)) +
                        slideOutHorizontally(tween(100)) { -it * dir / 30 },
                    sizeTransform = null,
                )
            },
            label = "search-tab-content",
        ) { targetTab ->
            when {
                targetTab == 1 && artistGroups.isNotEmpty() -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = if (wide) 34.dp else 14.dp,
                        end = if (wide) 34.dp else 14.dp,
                        top = 4.dp,
                        bottom = listBottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(artistGroups.keys.toList(), key = { _, name -> "artist-$name" }) { index, name ->
                        val songs = artistGroups[name].orEmpty()
                        ArtistResultRow(
                            name = name,
                            picUrl = songs.firstOrNull()?.picUrl ?: "",
                            count = songs.size,
                            modifier = Modifier.revealOnEnter(index = index, offsetY = 10.dp),
                            onTap = {
                                focus.clearFocus()
                                onOpenArtist(
                                    name,
                                    songs,
                                    songs.firstOrNull()?.picUrl.orEmpty(),
                                )
                            },
                        )
                    }
                }
                targetTab == 2 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = if (wide) 34.dp else 14.dp,
                        end = if (wide) 34.dp else 14.dp,
                        top = 2.dp,
                        bottom = listBottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.users.isNotEmpty()) {
                        itemsIndexed(state.users, key = { _, user -> "user-${user.id}" }) { index, user ->
                            val isFriend = remember(user.id, socialUid, friendRevision) {
                                MiyoSocialStore.isFriend(context, socialUid, user.id)
                            }
                            UserResultRow(
                                user = user,
                                isFriend = isFriend,
                                modifier = Modifier.revealOnEnter(index = index, offsetY = 10.dp, initialScale = 0.98f),
                                onOpenProfile = { profileUser = user },
                                onChat = { chatUser = user },
                                onAddFriend = { addFriend(user) },
                            )
                        }
                    } else if (state.searched && !state.loading) {
                        item(key = "search-users-empty") {
                            Text(
                                text = "没有匹配到这个昵称的用户，试试别的关键词",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textDim,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
                                    .revealOnEnter(index = 0, offsetY = 8.dp),
                            )
                        }
                    }
                }
                targetTab == 1 -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = listBottom),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        state.loading -> SearchSkeleton(wide, Modifier.revealOnEnter(index = 0))
                        state.searched -> EmptyState(
                            title = "没有匹配的歌手",
                            subtitle = "搜索结果里暂时没有这位歌手，换个关键词或切回「歌曲」",
                            modifier = Modifier.revealOnEnter(index = 0, initialScale = 0.97f),
                        )
                        else -> Spacer(Modifier.height(20.dp))
                    }
                }
                state.results.isNotEmpty() -> Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = resultsListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = if (wide) 34.dp else 14.dp,
                            end = if (wide) 34.dp else 14.dp,
                            top = 2.dp,
                            bottom = listBottom,
                        ),
                    ) {
                        itemsIndexed(state.results, key = { _, it -> "${it.source}-${it.sid}-${it.id}" }) { index, song ->
                            SongRow(
                                song = song,
                                isCurrent = player.song?.id == song.id,
                                isPlaying = player.playing && player.song?.id == song.id,
                                isFavorite = favorites.any { it.id == song.id },
                                modifier = Modifier.animateItem().revealOnEnter(
                                    index = index.coerceAtMost(8),
                                    offsetY = 10.dp,
                                ),
                                onTap = {
                                    focus.clearFocus()
                                    val i = state.results.indexOf(song)
                                    onPlay(state.results, if (i >= 0) i else 0)
                                },
                                onFavorite = { onToggleFavorite(song) },
                                onLongPress = { onLongPress(song) },
                                showSourceBadge = true,
                            )
                        }
                    }
                }
                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = listBottom),
                ) {
                    when {
                        state.loading -> SearchSkeleton(wide, Modifier.revealOnEnter(index = 0))
                        state.error != null -> EmptyState(
                            title = "电波中断了",
                            subtitle = state.error,
                            action = "再搜一次",
                            onAction = onSubmit,
                            modifier = Modifier.revealOnEnter(index = 0, initialScale = 0.97f),
                        )
                        state.searched -> EmptyState(
                            title = "没有找到这首歌",
                            subtitle = "试试更短的关键词，或切换到「自动」音源",
                            modifier = Modifier.revealOnEnter(index = 0, initialScale = 0.97f),
                        )
                        else -> Spacer(Modifier.height(20.dp))
                    }
                }
            }
        }
        profileUser?.let { user ->
            val isSelf = user.self || user.id == socialUid
            val statusText = if (isSelf) {
                miyoSelfStatus(privacyMode, currentSongTitle)
            } else {
                miyoOtherStatus(user)
            }
            MiyoUserProfileDialog(
                user = user,
                myUid = myUid,
                myNick = myNick,
                statusText = statusText,
                statusOnline = statusText != "离线" && statusText != "隐私",
                onDismiss = { profileUser = null },
                onChat = {
                    profileUser = null
                    chatUser = user
                },
                onMessage = onMessage,
                onFriendChanged = { friendRevision++ },
                onOpenSquare = {
                    profileUser = null
                    runCatching { context.startActivity(Intent(context, MiyoSquareActivity::class.java)) }
                },
            )
        }
        chatUser?.let { user ->
            MiyoUserChatDialog(
                user = user,
                myUid = myUid,
                myNick = myNick,
                onDismiss = { chatUser = null },
            )
        }
    }
}

@Composable
private fun SearchSkeleton(wide: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            repeat(5) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (wide) 40.dp else 20.dp, vertical = 6.dp)
                        .height(58.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(yumiColors.surface),
                )
            }
        }
        Box(Modifier.matchParentSize().shimmer())
    }
}

@Composable
private fun SearchHeader(
    wide: Boolean,
    searched: Boolean,
    listBottom: Dp,
    statusTop: Dp,
    content: @Composable ColumnScope.(compact: Boolean) -> Unit,
) {
    // 列表可以滑到底栏下方，固定的搜索框和历史记录不能。小窗口至少留四成可见高度给结果。
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val visibleHeight = (maxHeight - listBottom).coerceAtLeast(0.dp)
        val compact = visibleHeight < 380.dp
        val header = Modifier
            .heightIn(max = if (searched) visibleHeight * 0.6f else visibleHeight)
            .verticalScroll(rememberScrollState())
        Column(
            modifier = header.padding(
                start = if (wide) 40.dp else 20.dp,
                end = if (wide) 40.dp else 20.dp,
                top = statusTop + if (compact) 8.dp else if (wide) 30.dp else 14.dp,
            ),
        ) {
            content(compact)
        }
    }
}

@Composable
private fun ArtistResultRow(
    name: String,
    picUrl: String,
    count: Int,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
) {
    val c = yumiColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .yumiPanel(16.dp)
            .liquidClickable(onClick = onTap, pressedScale = 0.98f, glow = 0.05f, radius = 16.dp)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            url = picUrl,
            seed = name,
            modifier = Modifier.size(46.dp),
            shape = CircleShape,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$count 首相关歌曲",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
        }
        Text(
            text = "播放",
            style = MaterialTheme.typography.labelMedium,
            color = c.accent,
        )
    }
}

@Composable
private fun UserResultRow(
    user: MiyoUser,
    isFriend: Boolean,
    modifier: Modifier = Modifier,
    onOpenProfile: () -> Unit,
    onChat: () -> Unit,
    onAddFriend: () -> Unit,
) {
    val c = yumiColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .yumiPanel(18.dp)
            .liquidClickable(onClick = onOpenProfile, pressedScale = 0.98f, glow = 0.05f, radius = 18.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(c.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = user.nick.take(1),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.accent,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = user.nick,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (user.self) {
                        Spacer(Modifier.width(6.dp))
                        Text("我", style = MaterialTheme.typography.labelSmall, color = c.accent)
                    } else if (user.bot) {
                        Spacer(Modifier.width(6.dp))
                        Text("同好", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
                    }
                }
                Text(
                    text = user.bio.ifBlank { "ID ${user.id.ifBlank { "未登录" }}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserActionPill("主页", accent = false, onClick = onOpenProfile)
            if (!user.self) {
                Spacer(Modifier.width(6.dp))
                UserActionPill("私信", accent = true, onClick = onChat)
                Spacer(Modifier.width(6.dp))
                UserActionPill(
                    text = if (isFriend) "已是好友" else "加好友",
                    accent = !isFriend,
                    onClick = onAddFriend,
                )
            }
        }
    }
}

@Composable
private fun UserActionPill(text: String, accent: Boolean, onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (accent) c.accent.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (accent) c.accent.copy(alpha = 0.55f) else c.hairline, RoundedCornerShape(50))
            .liquidClickable(onClick = onClick, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) c.accent else c.textDim,
        )
    }
}
