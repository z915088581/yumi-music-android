package yumi.music.app.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import yumi.music.CloudAccount
import yumi.music.app.AccountUiState
import yumi.music.app.DownloadUiState
import yumi.music.app.LibraryUiState
import yumi.music.app.TrashUiState
import yumi.music.app.data.PlaylistInfo
import yumi.music.app.data.TrashPlaylistInfo
import yumi.music.app.data.TrashSongInfo
import yumi.music.app.design.LiquidSheen
import yumi.music.app.design.glassClickable
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.scan.ScanActivity
import yumi.music.app.playback.PlaybackUiState
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.EmptyState
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.RoundIconButton
import yumi.music.app.ui.components.SongRow
import yumi.music.app.ui.components.YumiPill
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.launch
import yumi.music.model.Song
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import yumi.music.app.design.YumiDialog
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.shimmer

@Composable
fun MineScreen(
    state: LibraryUiState,
    downloads: DownloadUiState,
    player: PlaybackUiState,
    account: AccountUiState,
    importState: yumi.music.app.ImportPlaylistUiState,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    trashState: TrashUiState = TrashUiState(),
    locateTick: Int = 0,
    locateEnabled: Boolean = true,
    onLocateMiss: () -> Unit = {},
    onPlay: (List<Song>, Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onLongPress: (Song) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onClearRecent: () -> Unit,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onLogout: () -> Unit,
    onClearAccountMessage: () -> Unit,
    onUpdateProfile: (String, String, String, String, String, String, String) -> Unit,
    onRecover: (String, String, String) -> Unit,
    onImportPlaylist: (String) -> Unit,
    onClearImport: () -> Unit,
    onDeleteDownload: (Song) -> Unit = {},
    onClearDownloads: () -> Unit = {},
    onDownloadSongs: (List<Song>) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    onRestoreTrashPlaylist: (String) -> Unit = {},
    onRestoreTrashSong: (String) -> Unit = {},
    onPurgeTrash: (String) -> Unit = {},
    onEmptyTrash: () -> Unit = {},
    onOpenMiyo: () -> Unit = {},
    onFavoritesSort: (Int) -> Unit = {},
    onFavoriteMove: (Int, Int) -> Unit = { _, _ -> },
    onRemoveFavorites: (List<Song>) -> Unit = {},
    onAddSongsToPlaylist: (String, List<Song>) -> Unit = { _, _ -> },
) {
    val c = yumiColors
    val pageContext = LocalContext.current
    val listState = rememberLazyListState()
    yumi.music.app.design.TrackLegacyDock(listState)
    val scope = rememberCoroutineScope()
    var section by rememberSaveable { mutableIntStateOf(0) }
    var showCreate by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var authMode by remember { mutableStateOf<Int?>(null) }
    var showProfile by remember { mutableStateOf(false) }
    var showRecover by remember { mutableStateOf(false) }
    var favSortOpen by remember { mutableStateOf(false) }
    var favManage by remember { mutableStateOf(false) }
    var favReorder by remember { mutableStateOf(false) }
    var favSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pickSongs by remember { mutableStateOf<List<Song>?>(null) }
    var trashFilter by remember { mutableStateOf(0) } // 0 全部 / 1 歌单 / 2 歌曲
    var pendingTrashPurge by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }
    fun favKey(song: Song): String = "${song.source}-${song.sid}-${song.id}"
    LaunchedEffect(section) {
        favManage = false
        favReorder = false
        favSelected = emptySet()
        if (section == 4) {
            trashFilter = 0
            onOpenTrash()
        }
    }

    val activeSongs = when (section) {
        0 -> state.favorites
        2 -> state.recent
        3 -> downloads.songs
        else -> emptyList()
    }
    val activeOffset = when (section) {
        0, 2 -> 2
        3 -> 4 + if (downloads.progress.values.any { it in 0f..0.999f }) 1 else 0
        else -> 0
    }
    val trashTotal = trashState.playlists.size + trashState.songs.size
    val trashSongGroups = remember(trashState.songs) {
        val grouped = LinkedHashMap<String, MutableList<TrashSongInfo>>()
        trashState.songs.forEach { item ->
            val key = item.playlist.ifBlank { "未归类" }
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }
        grouped.map { (name, songs) -> name to songs }
    }
    val trashShowPlaylists = trashFilter == 0 || trashFilter == 1
    val trashShowSongs = trashFilter == 0 || trashFilter == 2
    val activeCurrent = player.song?.let { cur ->
        activeSongs.indexOfFirst { it.id == cur.id }
    } ?: -1
    var seenLocate by remember { mutableStateOf(locateTick) }
    LaunchedEffect(locateTick, locateEnabled) {
        if (locateTick != seenLocate) {
            seenLocate = locateTick
            if (!locateEnabled) return@LaunchedEffect
            if (activeCurrent >= 0) {
                listState.animateScrollToItem((activeOffset + activeCurrent).coerceAtLeast(0))
            } else onLocateMiss()
        }
    }

    LaunchedEffect(account.loggedIn) {
        if (account.loggedIn) {
            authMode = null
            showRecover = false
        } else {
            showProfile = false
        }
    }

    LaunchedEffect(account.message) {
        val msg = account.message.orEmpty()
        if (msg.startsWith("个人资料已更新") || msg.startsWith("资料与密码已更新")) {
            showProfile = false
        }
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = if (wide) 40.dp else 20.dp,
            end = if (wide) 40.dp else 20.dp,
            top = statusTop + if (wide) 30.dp else 14.dp,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    Label("PROFILE · 我的")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "我的",
                        style = if (wide) MaterialTheme.typography.displayMedium
                        else MaterialTheme.typography.displaySmall,
                        color = c.text,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${state.favorites.size} 首个人收藏 · ${state.playlists.size} 张收藏歌单 · ${downloads.songs.size} 首已下载",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
                Spacer(Modifier.width(10.dp))
                SettingsGlassButton(onClick = onOpenSettings)
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.revealOnEnter(index = 1, initialScale = 0.98f)) {
                ProfileCard(
                    account = account,
                    onLogin = {
                        onClearAccountMessage()
                        authMode = 0
                    },
                    onRegister = {
                        onClearAccountMessage()
                        authMode = 1
                    },
                    onLogout = onLogout,
                    onEdit = {
                        onClearAccountMessage()
                        showProfile = true
                    },
                    onOpenMiyo = onOpenMiyo,
                )
            }
            Spacer(Modifier.height(16.dp))
            Segmented(
                labels = listOf("收藏", "歌单", "最近", "下载", "回收站"),
                selected = section,
                onSelect = { section = it },
                modifier = Modifier.revealOnEnter(index = 2, initialScale = 0.98f),
            )
            Spacer(Modifier.height(10.dp))
        }

        when (section) {
            0 -> {
                if (state.favorites.isEmpty()) {
                    item {
                        EmptyState(
                            title = "还没有收藏",
                            subtitle = "在歌曲右侧点一下爱心，它就会留在这里",
                            modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                        )
                    }
                } else {
                    item {
                        ListActionBar(
                            modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                            text = "全部播放 · ${state.favorites.size} 首",
                            onClick = { onPlay(state.favorites, 0) },
                            trailing = "全部下载",
                            onTrailing = { onDownloadSongs(state.favorites) },
                        )
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .yumiPanel(50.dp)
                                        .liquidClickable(onClick = { favSortOpen = true }, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        "排序 · " + when (state.favoritesSort) {
                                            1 -> "最早收藏"
                                            2 -> "手动排序"
                                            3 -> "歌名"
                                            4 -> "歌手"
                                            else -> "最新收藏"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = c.accent,
                                    )
                                }
                                DropdownMenu(
                                    expanded = favSortOpen,
                                    onDismissRequest = { favSortOpen = false },
                                ) {
                                    listOf(
                                        0 to "最新收藏",
                                        1 to "最早收藏",
                                        2 to "手动排序",
                                        3 to "按歌名",
                                        4 to "按歌手",
                                    ).forEach { (mode, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = {
                                                favSortOpen = false
                                                onFavoritesSort(mode)
                                                if (mode == 2) {
                                                    favReorder = true
                                                    favManage = false
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            SortPill(
                                text = if (favReorder) "排序中" else "调整顺序",
                                active = favReorder,
                                onClick = {
                                    favReorder = !favReorder
                                    if (favReorder) favManage = false
                                },
                            )
                            Spacer(Modifier.weight(1f))
                            SortPill(
                                text = if (favManage) "完成" else "批量管理",
                                active = favManage,
                                onClick = {
                                    favManage = !favManage
                                    if (favManage) favReorder = false
                                    if (!favManage) favSelected = emptySet()
                                },
                            )
                        }
                    }
                    if (favManage) {
                        item {
                            BatchActionBar(
                                total = state.favorites.size,
                                selectedCount = favSelected.size,
                                onSelectAll = {
                                    favSelected = if (favSelected.size == state.favorites.size) emptySet()
                                    else state.favorites.map { favKey(it) }.toSet()
                                },
                                actions = listOf(
                                    BatchAction("加入歌单", favSelected.isNotEmpty()) {
                                        pickSongs = state.favorites.filter { favKey(it) in favSelected }
                                    },
                                    BatchAction("下载", favSelected.isNotEmpty()) {
                                        onDownloadSongs(state.favorites.filter { favKey(it) in favSelected })
                                    },
                                    BatchAction("取消收藏", favSelected.isNotEmpty()) {
                                        onRemoveFavorites(state.favorites.filter { favKey(it) in favSelected })
                                        favSelected = emptySet()
                                    },
                                ),
                            )
                        }
                    }
                    items(state.favorites, key = { "fav-${it.source}-${it.sid}-${it.id}" }) { song ->
                        val idx = state.favorites.indexOf(song)
                        SongRow(
                            song = song,
                            isCurrent = player.song?.id == song.id,
                            isPlaying = player.playing && player.song?.id == song.id,
                            isFavorite = true,
                            index = idx,
                            modifier = Modifier.animateItem().revealOnEnter(
                                index = idx.coerceAtMost(8),
                                offsetY = 10.dp,
                                key = section,
                            ),
                            selected = favKey(song) in favSelected,
                            onToggleSelect = if (favManage) {
                                {
                                    val key = favKey(song)
                                    favSelected = if (key in favSelected) favSelected - key else favSelected + key
                                }
                            } else null,
                            onMoveUp = if (favReorder && idx > 0) ({ onFavoriteMove(idx, idx - 1) }) else null,
                            onMoveDown = if (favReorder && idx < state.favorites.lastIndex) ({ onFavoriteMove(idx, idx + 1) }) else null,
                            onTap = {
                                onPlay(state.favorites, if (idx >= 0) idx else 0)
                            },
                            onFavorite = { onToggleFavorite(song) },
                            onLongPress = { onLongPress(song) },
                        )
                    }
                }
            }
            1 -> {
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "我的歌单 · ${state.playlists.size} 张",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.textDim,
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(c.accent.copy(alpha = 0.10f))
                                .liquidClickable(
                                    onClick = {
                                        onClearImport()
                                        showImport = true
                                    },
                                    pressedScale = 0.93f,
                                    glow = 0.06f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.FileDownload,
                                    contentDescription = null,
                                    tint = c.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    "导入歌单",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = c.accent,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                val columns = if (wide) 4 else 2
                val cells: List<PlaylistInfo?> = listOf(null) + state.playlists
                itemsIndexed(cells.chunked(columns)) { rowIndex, row ->
                    Column(
                        Modifier
                            .animateItem()
                            .revealOnEnter(index = rowIndex, offsetY = 12.dp, initialScale = 0.98f, key = section),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            row.forEach { playlist ->
                                if (playlist == null) {
                                    NewPlaylistCard(
                                        modifier = Modifier.weight(1f),
                                        onClick = { showCreate = true },
                                    )
                                } else {
                                    LocalPlaylistCard(
                                        playlist = playlist,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onOpenPlaylist(playlist.name) },
                                        onDelete = { pendingDelete = playlist.name },
                                    )
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
            3 -> {
                item {
                    Text(
                        text = "新下载保存在${downloads.dir}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textFaint,
                    )
                }
                val active = downloads.progress.filter { it.value in 0f..0.999f }
                if (downloads.songs.isEmpty() && active.isEmpty()) {
                    item {
                        EmptyState(
                            title = "还没有下载",
                            subtitle = "长按歌曲或在大播放页点下载图标，离线也能听",
                            modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                        )
                    }
                } else {
                    if (active.isNotEmpty()) {
                        item {
                            Column {
                                Text(
                                    "正在下载 ${active.size} 首",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = c.textDim,
                                )
                                Spacer(Modifier.height(8.dp))
                                active.entries.take(4).forEach { (_, p) ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LinearProgressIndicator(
                                            progress = { p.coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(4.dp),
                                            color = c.accent,
                                            trackColor = c.hairline,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "${(p * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = c.textDim,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (downloads.songs.isNotEmpty()) {
                        item {
                            ListActionBar(
                                modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                                text = "全部播放 · ${downloads.songs.size} 首",
                                onClick = { onPlay(downloads.songs, 0) },
                                trailing = "清空",
                                onTrailing = onClearDownloads,
                            )
                        }
                        item {
                            Text(
                                text = "共 ${sizeText(downloads.totalBytes)} · ${downloads.dir}",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textFaint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                        items(downloads.songs, key = { "down-${it.source}-${it.sid}-${it.id}" }) { song ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    SongRow(
                                        song = song,
                                        isCurrent = player.song?.id == song.id,
                                        isPlaying = player.playing && player.song?.id == song.id,
                                        isFavorite = state.isFavorite(song),
                                        modifier = Modifier.animateItem().revealOnEnter(
                                            index = downloads.songs.indexOf(song).coerceIn(0, 8),
                                            offsetY = 10.dp,
                                            key = section,
                                        ),
                                        onTap = {
                                            val i = downloads.songs.indexOf(song)
                                            onPlay(downloads.songs, if (i >= 0) i else 0)
                                        },
                                        onFavorite = { onToggleFavorite(song) },
                                        onLongPress = { onLongPress(song) },
                                    )
                                }
                                RoundIconButton(
                                    icon = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除下载",
                                    size = 36.dp,
                                    tint = c.textFaint,
                                    onClick = { onDeleteDownload(song) },
                                )
                            }
                        }
                    }
                }
            }
            4 -> {
                if (trashState.isEmpty) {
                    item {
                        EmptyState(
                            title = "回收站是空的",
                            subtitle = "删除的歌单或从歌单移除的歌曲会先来到这里，可随时找回",
                            modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                        )
                    }
                } else {
                    item {
                        Row(
                            Modifier.fillMaxWidth().revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "已删除 · $trashTotal 项",
                                style = MaterialTheme.typography.labelLarge,
                                color = c.textDim,
                            )
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(c.ember.copy(alpha = 0.10f))
                                    .border(1.dp, c.ember.copy(alpha = 0.36f), RoundedCornerShape(50))
                                    .liquidClickable(
                                        onClick = { confirmEmptyTrash = true },
                                        pressedScale = 0.93f,
                                        glow = 0.06f,
                                        radius = 50.dp,
                                    )
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text("清空回收站", style = MaterialTheme.typography.labelMedium, color = c.ember)
                            }
                        }
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SortPill("全部 $trashTotal", trashFilter == 0) { trashFilter = 0 }
                            SortPill("歌单 ${trashState.playlists.size}", trashFilter == 1) { trashFilter = 1 }
                            SortPill("歌曲 ${trashState.songs.size}", trashFilter == 2) { trashFilter = 2 }
                        }
                    }
                    if (trashFilter == 1 && trashState.playlists.isEmpty()) {
                        item {
                            EmptyState(
                                title = "没有已删除歌单",
                                subtitle = "删除整张歌单后会出现在这里",
                                modifier = Modifier.revealOnEnter(index = 2, initialScale = 0.98f, key = section),
                            )
                        }
                    }
                    if (trashFilter == 2 && trashState.songs.isEmpty()) {
                        item {
                            EmptyState(
                                title = "没有已删除歌曲",
                                subtitle = "从歌单移除的歌曲会按原歌单分类出现在这里",
                                modifier = Modifier.revealOnEnter(index = 2, initialScale = 0.98f, key = section),
                            )
                        }
                    }
                    if (trashShowPlaylists && trashState.playlists.isNotEmpty()) {
                        item {
                            Text(
                                "已删除歌单 · ${trashState.playlists.size} 张",
                                style = MaterialTheme.typography.labelLarge,
                                color = c.textDim,
                                modifier = Modifier.padding(top = 4.dp)
                                    .revealOnEnter(index = 2, offsetY = 8.dp, key = section),
                            )
                        }
                        val trashColumns = if (wide) 4 else 2
                        itemsIndexed(trashState.playlists.chunked(trashColumns)) { rowIndex, row ->
                            Row(
                                Modifier.fillMaxWidth().animateItem().revealOnEnter(
                                    index = rowIndex + 1,
                                    offsetY = 12.dp,
                                    initialScale = 0.98f,
                                    key = section,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                row.forEach { item ->
                                    TrashPlaylistTile(
                                        item = item,
                                        modifier = Modifier.weight(1f),
                                        onRestore = { onRestoreTrashPlaylist(item.id) },
                                        onPurge = {
                                            pendingTrashPurge = item.id to
                                                "歌单「${item.name.ifBlank { "未命名歌单" }}」"
                                        },
                                    )
                                }
                                repeat(trashColumns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (trashShowSongs && trashState.songs.isNotEmpty()) {
                        trashSongGroups.forEachIndexed { groupIndex, (playlistName, songs) ->
                            item(key = "trash-group-$playlistName") {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp, end = 4.dp)
                                        .revealOnEnter(index = groupIndex + 1, offsetY = 8.dp, key = section),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "原歌单 · $playlistName",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = c.textDim,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("${songs.size} 首", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
                                }
                            }
                            itemsIndexed(songs, key = { _, it -> "trash-${it.id}" }) { index, item ->
                                TrashInlineSongRow(
                                    item = item,
                                    modifier = Modifier.animateItem().revealOnEnter(
                                        index = index.coerceAtMost(8),
                                        offsetY = 10.dp,
                                        key = section,
                                    ),
                                    onRestore = { onRestoreTrashSong(item.id) },
                                    onPurge = {
                                        pendingTrashPurge = item.id to
                                            "歌曲「${item.song.name.ifBlank { "未知曲目" }}」"
                                    },
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                if (state.recent.isEmpty()) {
                    item {
                        EmptyState(
                            title = "最近很安静",
                            subtitle = "播放过的歌会自动出现在这里",
                            modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                        )
                    }
                } else {
                    item {
                        ListActionBar(
                            modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f, key = section),
                            text = "播放最近 · ${state.recent.size} 首",
                            onClick = { onPlay(state.recent, 0) },
                            trailing = "清空",
                            onTrailing = onClearRecent,
                        )
                    }
                    items(state.recent, key = { "recent-${it.source}-${it.sid}-${it.id}" }) { song ->
                        SongRow(
                            song = song,
                            isCurrent = player.song?.id == song.id,
                            isPlaying = player.playing && player.song?.id == song.id,
                            isFavorite = state.isFavorite(song),
                            index = state.recent.indexOf(song),
                            modifier = Modifier.animateItem().revealOnEnter(
                                index = state.recent.indexOf(song).coerceIn(0, 8),
                                offsetY = 10.dp,
                                key = section,
                            ),
                            onTap = {
                                val i = state.recent.indexOf(song)
                                onPlay(state.recent, if (i >= 0) i else 0)
                            },
                            onFavorite = { onToggleFavorite(song) },
                            onLongPress = { onLongPress(song) },
                        )
                    }
                }
            }
        }
    }
    }

    if (showCreate) {
        CreatePlaylistDialog(
            onDismiss = { showCreate = false },
            onConfirm = {
                showCreate = false
                onCreatePlaylist(it)
            },
        )
    }

    authMode?.let { mode ->
        AuthDialog(
            mode = mode,
            account = account,
            onDismiss = { authMode = null },
            onClearMessage = onClearAccountMessage,
            onLogin = onLogin,
            onRegister = onRegister,
            onForgot = {
                authMode = null
                onClearAccountMessage()
                showRecover = true
            },
        )
    }

    if (showProfile) {
        ProfileDialog(
            account = account,
            onDismiss = {
                if (!account.busy) {
                    showProfile = false
                    onClearAccountMessage()
                }
            },
            onSave = onUpdateProfile,
        )
    }

    if (showRecover) {
        RecoverDialog(
            account = account,
            onDismiss = {
                if (!account.busy) {
                    showRecover = false
                    onClearAccountMessage()
                }
            },
            onRecover = onRecover,
        )
    }

    if (showImport) {
        ImportPlaylistDialog(
            state = importState,
            onDismiss = {
                if (!importState.busy) {
                    showImport = false
                    onClearImport()
                }
            },
            onImport = onImportPlaylist,
            onClear = onClearImport,
        )
    }

    pendingDelete?.let { name ->
        DeletePlaylistDialog(
            name = name,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                onDeletePlaylist(name)
            },
        )
    }

    pickSongs?.let { songs ->
        PlaylistPickDialog(
            playlists = state.playlists,
            songs = songs,
            onDismiss = { pickSongs = null },
            onPick = { name ->
                onAddSongsToPlaylist(name, songs)
                pickSongs = null
            },
        )
    }

    pendingTrashPurge?.let { (id, label) ->
        TrashConfirmDialog(
            title = "彻底删除？",
            body = "$label 将被永久删除，无法找回。",
            confirm = "彻底删除",
            onDismiss = { pendingTrashPurge = null },
            onConfirm = {
                pendingTrashPurge = null
                onPurgeTrash(id)
            },
        )
    }
    if (confirmEmptyTrash) {
        TrashConfirmDialog(
            title = "清空回收站？",
            body = "回收站里的所有已删除歌单和歌曲都会被永久删除，无法找回。",
            confirm = "清空",
            onDismiss = { confirmEmptyTrash = false },
            onConfirm = {
                confirmEmptyTrash = false
                onEmptyTrash()
            },
        )
    }
}

/** 头像以 data:image/jpeg;base64 保存在加密账号快照里，避免跨设备依赖本机文件。 */
private fun decodeAvatar(raw: String): ImageBitmap? {
    if (raw.isBlank() || !raw.startsWith("data:image")) return null
    val comma = raw.indexOf(',')
    if (comma < 0) return null
    return runCatching {
        val bytes = Base64.decode(raw.substring(comma + 1), Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

@Composable
private fun ProfileCard(
    account: AccountUiState,
    onLogin: () -> Unit,
    onRegister: () -> Unit,
    onLogout: () -> Unit,
    onEdit: () -> Unit,
    onOpenMiyo: () -> Unit = {},
) {
    val c = yumiColors
    Box(
        Modifier
            .fillMaxWidth()
            .yumiPanel(24.dp, solid = c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(24.dp))
            .padding(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val avatar = remember(account.avatar) { decodeAvatar(account.avatar) }
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(c.accent.copy(alpha = 0.14f))
                    .then(
                        if (account.loggedIn) {
                            Modifier.liquidClickable(
                                onClick = onEdit,
                                pressedScale = 0.92f,
                                glow = 0.10f,
                                radius = 28.dp,
                            )
                        } else Modifier,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    account.loggedIn && avatar != null -> Image(
                        bitmap = avatar,
                        contentDescription = "头像",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    account.loggedIn && account.avatar.startsWith("http") -> coil.compose.AsyncImage(
                        model = account.avatar,
                        contentDescription = "头像",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    account.loggedIn -> Text(
                        text = account.nick.take(1).ifBlank { "我" },
                        style = MaterialTheme.typography.headlineMedium,
                        color = c.accent,
                    )
                    else -> Icon(
                        Icons.Rounded.Person,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(
                Modifier
                    .weight(1f)
                    .then(
                        if (account.loggedIn) {
                            Modifier.liquidClickable(
                                onClick = onEdit,
                                pressedScale = 0.98f,
                                glow = 0.04f,
                                radius = 16.dp,
                            )
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Text(
                    text = if (account.loggedIn) account.nick else "未登录",
                    style = MaterialTheme.typography.headlineSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (account.loggedIn) {
                        "云账号 ID · ${account.id}"
                    } else {
                        "登录后同步个人收藏和收藏歌单"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
                if (account.loggedIn && account.phone.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "手机 ${CloudAccount.maskPhone(account.phone)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textFaint,
                    )
                }
                if (account.loggedIn && account.bio.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = account.bio,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (account.loggedIn) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "点击头像或这里编辑资料 / 改密码",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.accent,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            if (account.loggedIn) {
                Column(horizontalAlignment = Alignment.End) {
                    MiyoGlassPill(onClick = onOpenMiyo)
                    Spacer(Modifier.height(6.dp))
                    AccountPill("退出", filled = false, onClick = onLogout)
                }
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    AccountPill("登录", filled = true, onClick = onLogin)
                    Spacer(Modifier.height(6.dp))
                    AccountPill("注册", filled = false, onClick = onRegister)
                }
            }
        }
        if (account.loggedIn) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "默认自动同步 · 自动拉取最新云端数据并上传本机改动",
                style = MaterialTheme.typography.labelSmall,
                color = c.textFaint,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        }
    }
}

@Composable
private fun SettingsGlassButton(onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .glassClickable(
                onClick = onClick,
                radius = 24.dp,
                strength = 1.16f,
                pressedScale = 0.90f,
            )
            .border(1.dp, c.hairline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        LiquidSheen(Modifier.matchParentSize(), 24.dp, 0.9f)
        Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = "设置",
            tint = c.text,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun MiyoGlassPill(onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .glassClickable(
                onClick = onClick,
                radius = 50.dp,
                strength = 1.18f,
                pressedScale = 0.92f,
            )
            .border(1.dp, c.accent.copy(alpha = 0.30f), RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        LiquidSheen(Modifier.matchParentSize(), 50.dp, 0.9f)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(c.accent),
            )
            Text(
                text = "MIYO",
                style = MaterialTheme.typography.labelLarge,
                color = c.accent,
            )
        }
    }
}

@Composable
private fun AccountPill(text: String, filled: Boolean, onClick: () -> Unit) {
    val c = yumiColors
    val base = Modifier
        .clip(RoundedCornerShape(50))
        .let { if (filled) it.background(c.accent) else it.border(1.dp, c.hairline, RoundedCornerShape(50)) }
    Box(
        modifier = base
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.92f,
                glow = 0.08f,
                radius = 50.dp,
            )
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (filled) c.accentInk else c.textDim,
        )
    }
}

@Composable
private fun QuickActionPill(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .yumiPanel(
                radius = 50.dp,
                strength = if (accent) 1f else 0.9f,
                tint = if (accent) c.accent.copy(alpha = 0.16f) else Color.Transparent,
                solid = if (accent) c.accent.copy(alpha = 0.13f) else c.surface,
            )
            .border(
                1.dp,
                if (accent) c.accent.copy(alpha = 0.34f) else c.hairline,
                RoundedCornerShape(50),
            )
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.94f,
                glow = if (accent) 0.12f else 0.08f,
                radius = 50.dp,
            )
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) c.accent else c.textDim,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (accent) c.accent else c.textDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AuthDialog(
    mode: Int,
    account: AccountUiState,
    onDismiss: () -> Unit,
    onClearMessage: () -> Unit,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onForgot: () -> Unit,
) {
    val c = yumiColors
    val context = LocalContext.current
    var tab by remember(mode) { mutableIntStateOf(mode) }
    var identifier by remember { mutableStateOf("") }
    var nick by remember { mutableStateOf("") }
    var pwd by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val idOk = tab == 0 && (identifier.trim().length == 8 || identifier.trim().length == 11)
    val nickOk = tab == 1 && nick.trim().isNotEmpty()
    val pwdOk = if (tab == 0) pwd.isNotBlank() else pwd.length >= 6 && pwd == confirm
    val canSubmit = (idOk || nickOk) && pwdOk && !account.busy

    YumiDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .animateContentSize(tween(180))
                .padding(22.dp),
        ) {
            Text(
                text = if (tab == 0) "登录云账号" else "注册云账号",
                style = MaterialTheme.typography.headlineSmall,
                color = c.text,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = "YUMI 云账号 · 多设备双向自动同步",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(14.dp))
            AuthTabs(
                selected = tab,
                onSelect = {
                    if (it != tab) {
                        tab = it
                        onClearMessage()
                    }
                },
            )
            Spacer(Modifier.height(14.dp))
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    ContentTransform(
                        targetContentEnter = fadeIn(tween(150)) + slideInHorizontally(tween(180)) { it / 10 },
                        initialContentExit = fadeOut(tween(100)) + slideOutHorizontally(tween(140)) { -it / 10 },
                        sizeTransform = null,
                    )
                },
                label = "authTabFields",
            ) { currentTab ->
                Column {
                    if (currentTab == 0) {
                        AuthField(
                            value = identifier,
                            onValueChange = { identifier = it.filter { ch -> ch.isDigit() }.take(11) },
                            placeholder = "8 位云账号 ID / 11 位手机号",
                            keyboardType = KeyboardType.Number,
                        )
                    } else {
                        AuthField(
                            value = nick,
                            onValueChange = { nick = it.take(20) },
                            placeholder = "昵称（允许重名）",
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    AuthField(
                        value = pwd,
                        onValueChange = { pwd = it.take(64) },
                        placeholder = if (currentTab == 0) "密码" else "密码（至少 6 位）",
                        password = true,
                    )
                    if (currentTab == 1) {
                        Spacer(Modifier.height(10.dp))
                        AuthField(
                            value = confirm,
                            onValueChange = { confirm = it.take(64) },
                            placeholder = "再输一次密码",
                            password = true,
                        )
                    }
                }
            }
            account.message?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.ember,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                        .liquidClickable(
                            onClick = onDismiss,
                            pressedScale = 0.95f,
                            glow = 0.06f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                }
                Box(
                    Modifier
                        .weight(1.4f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (canSubmit) c.accent else c.accent.copy(alpha = 0.3f))
                        .liquidClickable(
                            onClick = {
                                if (tab == 0) onLogin(identifier.trim(), pwd)
                                else onRegister(nick.trim(), pwd)
                            },
                            enabled = canSubmit,
                            pressedScale = 0.95f,
                            glow = 0.12f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            account.busy && tab == 0 -> "登录中…"
                            account.busy -> "注册中…"
                            tab == 0 -> "登录"
                            else -> "注册并登录"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accentInk,
                    )
                }
            }
            if (tab == 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "首次使用请点上方「注册」创建账号；注册后会显示 8 位 ID。",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textFaint,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "忘记密码？在这台登录过的设备上找回",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .liquidClickable(
                            onClick = onForgot,
                            pressedScale = 0.95f,
                            glow = 0.06f,
                            radius = 10.dp,
                        )
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                    .liquidClickable(
                        onClick = {
                            onDismiss()
                            context.startActivity(Intent(context, ScanActivity::class.java))
                        },
                        pressedScale = 0.96f,
                        glow = 0.08f,
                        radius = 14.dp,
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = "扫码连接：TV / 车机遥控器 · 车机账号登录码",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProfileDialog(
    account: AccountUiState,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, String) -> Unit,
) {
    val c = yumiColors
    val ctx = LocalContext.current
    var nick by remember(account.id) { mutableStateOf(account.nick) }
    var avatar by remember(account.id) { mutableStateOf(account.avatar) }
    var bio by remember(account.id) { mutableStateOf(account.bio) }
    var phone by remember(account.id) { mutableStateOf(account.phone) }
    var pwdOpen by remember { mutableStateOf(false) }
    var oldPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) compressAvatar(ctx, uri)?.let { avatar = it }
    }
    val avatarImage = remember(avatar) { decodeAvatar(avatar) }
    val pwdOk = newPwd.isBlank() || (newPwd.length >= 6 && newPwd == confirm)
    // 登录后的会话密码可直接保存；重启 App 后如提示验证，再填当前密码。
    val canSave = nick.trim().isNotEmpty() && pwdOk && !account.busy

    YumiDialog(onDismissRequest = { if (!account.busy) onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 650.dp)
                .verticalScroll(rememberScrollState())
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .padding(22.dp),
        ) {
            Text(
                text = "个人资料",
                style = MaterialTheme.typography.headlineSmall,
                color = c.text,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "云账号 ID · ${account.id}",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(c.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        avatarImage != null -> Image(
                            bitmap = avatarImage,
                            contentDescription = "头像预览",
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        avatar.startsWith("http") -> coil.compose.AsyncImage(
                            model = avatar,
                            contentDescription = "头像预览",
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        else -> Text(
                            text = nick.take(1).ifBlank { "我" },
                            style = MaterialTheme.typography.headlineMedium,
                            color = c.accent,
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "头像",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.text,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "从相册选择，自动压缩后随账号加密同步",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textDim,
                    )
                    Spacer(Modifier.height(8.dp))
                    AccountPill(
                        text = "选择图片",
                        filled = false,
                        onClick = { picker.launch("image/*") },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            AuthField(
                value = nick,
                onValueChange = { nick = it.take(20) },
                placeholder = "昵称（1–20 字）",
            )
            Spacer(Modifier.height(10.dp))
            AuthField(
                value = bio,
                onValueChange = { bio = it.take(60) },
                placeholder = "个人简介（选填，60 字内）",
            )
            Spacer(Modifier.height(10.dp))
            AuthField(
                value = phone,
                onValueChange = { phone = it.filter { ch -> ch.isDigit() }.take(11) },
                placeholder = "手机号（选填，绑定后可用手机号登录）",
                keyboardType = KeyboardType.Number,
            )
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "修改密码",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                    )
                    Text(
                        text = if (pwdOpen) "改密码会立即让旧密码失效" else "只改头像、昵称、简介不用密码",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textDim,
                    )
                }
                Text(
                    text = if (pwdOpen) "收起" else "展开改密",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .liquidClickable(
                            onClick = { pwdOpen = !pwdOpen },
                            pressedScale = 0.94f,
                            glow = 0.08f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            AnimatedVisibility(
                visible = pwdOpen,
                enter = fadeIn(tween(170)) + expandVertically(
                    tween(210),
                    expandFrom = Alignment.Top,
                ),
                exit = fadeOut(tween(110)) + shrinkVertically(
                    tween(170),
                    shrinkTowards = Alignment.Top,
                ),
            ) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    AuthField(
                        value = oldPwd,
                        onValueChange = { oldPwd = it.take(64) },
                        placeholder = "当前密码",
                        password = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    AuthField(
                        value = newPwd,
                        onValueChange = { newPwd = it.take(64) },
                        placeholder = "新密码（至少 6 位）",
                        password = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    AuthField(
                        value = confirm,
                        onValueChange = { confirm = it.take(64) },
                        placeholder = "再输一次新密码",
                        password = true,
                    )
                }
            }
            account.message?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.ember,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                        .liquidClickable(
                            onClick = onDismiss,
                            enabled = !account.busy,
                            pressedScale = 0.95f,
                            glow = 0.06f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                }
                Box(
                    Modifier
                        .weight(1.5f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (canSave) c.accent else c.accent.copy(alpha = 0.3f))
                        .liquidClickable(
                            onClick = { onSave(nick.trim(), avatar, bio.trim(), phone.trim(), oldPwd, newPwd, confirm) },
                            enabled = canSave,
                            pressedScale = 0.95f,
                            glow = 0.12f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (account.busy) "保存中…" else "保存资料",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accentInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecoverDialog(
    account: AccountUiState,
    onDismiss: () -> Unit,
    onRecover: (String, String, String) -> Unit,
) {
    val c = yumiColors
    var id by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val canSubmit = id.length == 8 && newPwd.length >= 6 && newPwd == confirm && !account.busy
    YumiDialog(onDismissRequest = { if (!account.busy) onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .animateContentSize(tween(180))
                .padding(22.dp),
        ) {
            Text(
                text = "找回密码",
                style = MaterialTheme.typography.headlineSmall,
                color = c.text,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = "只支持在这台登录过的设备上找回；用本机快照重新加密，收藏和歌单不会丢。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(14.dp))
            AuthField(
                value = id,
                onValueChange = { id = it.filter { ch -> ch.isDigit() }.take(8) },
                placeholder = "8 位云账号 ID",
                keyboardType = KeyboardType.Number,
            )
            Spacer(Modifier.height(10.dp))
            AuthField(
                value = newPwd,
                onValueChange = { newPwd = it.take(64) },
                placeholder = "新密码（至少 6 位）",
                password = true,
            )
            Spacer(Modifier.height(10.dp))
            AuthField(
                value = confirm,
                onValueChange = { confirm = it.take(64) },
                placeholder = "再输一次新密码",
                password = true,
            )
            account.message?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.ember,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                        .liquidClickable(
                            onClick = onDismiss,
                            enabled = !account.busy,
                            pressedScale = 0.95f,
                            glow = 0.06f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                }
                Box(
                    Modifier
                        .weight(1.6f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (canSubmit) c.accent else c.accent.copy(alpha = 0.3f))
                        .liquidClickable(
                            onClick = { onRecover(id, newPwd, confirm) },
                            enabled = canSubmit,
                            pressedScale = 0.95f,
                            glow = 0.12f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (account.busy) "找回中…" else "重置并登录",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accentInk,
                    )
                }
            }
        }
    }
}

private fun compressAvatar(ctx: Context, uri: Uri): String? {
    return runCatching {
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input)
        } ?: return null
        val max = maxOf(bmp.width, bmp.height)
        val scaled = if (max > 160) {
            val ratio = 160f / max
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * ratio).toInt().coerceAtLeast(1),
                (bmp.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else bmp
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 58, out)
        "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()
}

@Composable
private fun AuthTabs(selected: Int, onSelect: (Int) -> Unit) {
    val c = yumiColors
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .yumiPanel(14.dp, solid = c.surface)
            .padding(3.dp),
    ) {
        val slot = maxWidth / 2
        val indicatorX by animateDpAsState(
            targetValue = if (selected == 0) 0.dp else slot,
            animationSpec = tween(190),
            label = "authTabPill",
        )
        Box(
            Modifier
                .offset(x = indicatorX)
                .width(slot)
                .fillMaxHeight()
                .clip(RoundedCornerShape(11.dp))
                .background(c.accent),
        )
        Row(Modifier.fillMaxSize()) {
            listOf("登录", "注册").forEachIndexed { index, label ->
                val active = selected == index
                val textColor by animateColorAsState(
                    if (active) c.accentInk else c.textDim,
                    tween(160),
                    label = "authTabText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(11.dp))
                        .liquidClickable(
                            onClick = { onSelect(index) },
                            pressedScale = 0.95f,
                            glow = 0.07f,
                            radius = 11.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = textColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val c = yumiColors
    Box(
        Modifier
            .fillMaxWidth()
            .yumiPanel(14.dp, strength = 0.7f)
            .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textFaint,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
            cursorBrush = SolidColor(c.accent),
            visualTransformation = if (password) PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Segmented(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .yumiPanel(16.dp, solid = c.surface)
            .padding(4.dp),
    ) {
        val slot = maxWidth / labels.size
        val offset by animateDpAsState(
            targetValue = slot * selected,
            animationSpec = tween(150),
            label = "segIndicator",
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(slot)
                .fillMaxHeight()
                .clip(RoundedCornerShape(13.dp))
                .background(c.accent)
                .border(0.8.dp, c.accentInk.copy(alpha = 0.16f), RoundedCornerShape(13.dp)),
        )
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { index, label ->
                val active = index == selected
                val textColor by animateColorAsState(
                    if (active) c.accentInk else c.textDim,
                    tween(130),
                    label = "segText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(13.dp))
                        .liquidClickable(
                            onClick = { onSelect(index) },
                            pressedScale = 0.95f,
                            glow = 0.08f,
                            radius = 13.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = textColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun ListActionBar(
    text: String,
    onClick: () -> Unit,
    trailing: String? = null,
    onTrailing: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(c.accent)
                .liquidClickable(
                    onClick = onClick,
                    pressedScale = 0.92f,
                    glow = 0.12f,
                    radius = 50.dp,
                )
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = c.accentInk,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(text, style = MaterialTheme.typography.labelLarge, color = c.accentInk)
            }
        }
        Spacer(Modifier.weight(1f))
        if (trailing != null && onTrailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelLarge,
                color = c.textDim,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .liquidClickable(
                        onClick = onTrailing,
                        pressedScale = 0.92f,
                        glow = 0.07f,
                        radius = 50.dp,
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun LocalPlaylistCard(
    playlist: PlaylistInfo,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = yumiColors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.97f,
                glow = 0.06f,
                radius = 22.dp,
            ),
    ) {
        Box {
            CoverArt(
                url = playlist.cover,
                seed = playlist.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                shape = RoundedCornerShape(22.dp),
                showNote = true,
            )
            RoundIconButton(
                icon = Icons.Rounded.DeleteOutline,
                contentDescription = "删除歌单",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
                size = 30.dp,
                tint = Color.White.copy(alpha = 0.85f),
                background = Color.Black.copy(alpha = 0.35f),
                onClick = onDelete,
            )
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.titleSmall,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${playlist.count} 首",
            style = MaterialTheme.typography.bodySmall,
            color = c.textFaint,
        )
    }
}

@Composable
private fun NewPlaylistCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = yumiColors
    Column(
        modifier = modifier
            .aspectRatio(0.82f)
            .yumiPanel(22.dp, solid = c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(22.dp))
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.97f,
                glow = 0.07f,
                radius = 22.dp,
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(c.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "新建歌单",
            style = MaterialTheme.typography.titleSmall,
            color = c.text,
        )
        Text(
            text = "把喜欢的歌收进来",
            style = MaterialTheme.typography.bodySmall,
            color = c.textFaint,
        )
    }
}

@Composable
private fun ImportPlaylistDialog(
    state: yumi.music.app.ImportPlaylistUiState,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
    onClear: () -> Unit,
) {
    val c = yumiColors
    var input by remember { mutableStateOf("") }
    YumiDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .animateContentSize(tween(180))
                .padding(22.dp),
        ) {
            Text("导入歌单", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "粘贴网易云 / QQ音乐 / 酷我歌单链接，或每行「歌名 - 歌手」的清单；不限制曲目数量。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(14.dp))
            if (!state.done) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .yumiPanel(14.dp, strength = 0.7f)
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    if (input.isEmpty()) {
                        Text(
                            "https://music.163.com/playlist?id=…\n\n或：\n晴天 - 周杰伦\n七里香 - 周杰伦",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textFaint,
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                state.message?.let { message ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.busy) c.textDim else c.ember,
                    )
                }
            } else {
                Text(
                    text = state.message ?: "已导入「${state.name}」${state.count} 首",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.text,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "歌单已出现在「我的歌单」里，曲目已全部落库。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                        .liquidClickable(
                            onClick = onDismiss,
                            enabled = !state.busy,
                            pressedScale = 0.95f,
                            glow = 0.06f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (state.done) "关闭" else "取消",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textDim,
                    )
                }
                Box(
                    Modifier
                        .weight(1.4f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (!state.busy && (state.done || input.isNotBlank())) c.accent
                            else c.accent.copy(alpha = 0.3f),
                        )
                        .liquidClickable(
                            onClick = {
                                if (state.done) {
                                    onDismiss()
                                    onClear()
                                } else {
                                    onImport(input)
                                }
                            },
                            enabled = !state.busy && (state.done || input.isNotBlank()),
                            pressedScale = 0.95f,
                            glow = 0.12f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            state.busy -> "正在导入…"
                            state.done -> "完成"
                            else -> "开始导入"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accentInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val c = yumiColors
    var name by remember { mutableStateOf("") }
    YumiDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .animateContentSize(tween(180))
                .padding(22.dp),
        ) {
            Text("新建歌单", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "给这段私人电台起个名字。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .yumiPanel(14.dp, strength = 0.7f)
                    .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                if (name.isEmpty()) {
                    Text(
                        "例如：深夜巡航",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textFaint,
                    )
                }
                BasicTextField(
                    value = name,
                    onValueChange = { name = it.take(24) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                        .liquidClickable(
                            onClick = onDismiss,
                            pressedScale = 0.95f,
                            glow = 0.06f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (name.isBlank()) c.accent.copy(alpha = 0.3f) else c.accent)
                        .liquidClickable(
                            onClick = { onConfirm(name) },
                            enabled = name.isNotBlank(),
                            pressedScale = 0.95f,
                            glow = 0.12f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "创建",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accentInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeletePlaylistDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val c = yumiColors
    YumiDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .animateContentSize(tween(180))
                .padding(22.dp),
        ) {
            Text("删除歌单？", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Spacer(Modifier.height(8.dp))
            Text(
                "「$name」会连同曲目一起移入回收站，可在「我的 → 回收站」找回或彻底删除。",
                style = MaterialTheme.typography.bodyMedium,
                color = c.textDim,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
                        .liquidClickable(
                            onClick = onDismiss,
                            pressedScale = 0.95f,
                            glow = 0.06f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("保留", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.ember)
                        .liquidClickable(
                            onClick = onConfirm,
                            pressedScale = 0.95f,
                            glow = 0.14f,
                            radius = 14.dp,
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("删除", style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
            }
        }
    }
}

private fun sizeText(bytes: Long): String {
    if (bytes <= 0) return "0 MB"
    val mb = bytes / 1024f / 1024f
    return if (mb < 1024f) String.format(java.util.Locale.US, "%.1f MB", mb)
    else String.format(java.util.Locale.US, "%.2f GB", mb / 1024f)
}


@Composable
private fun TrashPlaylistTile(
    item: TrashPlaylistInfo,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .liquidClickable(
                onClick = onRestore,
                pressedScale = 0.97f,
                glow = 0.06f,
                radius = 22.dp,
            ),
    ) {
        Box {
            CoverArt(
                url = item.cover,
                seed = item.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                shape = RoundedCornerShape(22.dp),
                showNote = true,
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.34f))
                    .liquidClickable(onClick = onRestore, pressedScale = 0.90f, glow = 0.08f, radius = 50.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text("找回", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.34f))
                    .liquidClickable(onClick = onPurge, pressedScale = 0.90f, glow = 0.08f, radius = 50.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text("删除", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFB4A2))
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = item.name.ifBlank { "未命名歌单" },
            style = MaterialTheme.typography.titleSmall,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "歌单 · ${item.count} 首 · ${trashTimeText(item.deletedAt)}",
            style = MaterialTheme.typography.bodySmall,
            color = c.textFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TrashInlineSongRow(
    item: TrashSongInfo,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            url = item.song.picUrl,
            seed = item.song.name + item.song.artist,
            modifier = Modifier.size(46.dp),
            shape = RoundedCornerShape(12.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.song.name.ifBlank { "未知曲目" },
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "歌曲 · ${item.song.artist.ifBlank { "未知歌手" }} · ${trashTimeText(item.deletedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        TrashRowAction("找回", c.accent, onRestore)
        Spacer(Modifier.width(2.dp))
        TrashRowAction("删除", c.ember, onPurge)
    }
}

@Composable
private fun TrashRowAction(label: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .liquidClickable(onClick = onClick, pressedScale = 0.92f, glow = 0.07f, radius = 10.dp)
            .padding(horizontal = 7.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}

@Composable
private fun TrashConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = yumiColors
    YumiDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 26.dp)
                .fillMaxWidth()
                .yumiPanel(24.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(24.dp))
                .padding(20.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = c.text)
            Spacer(Modifier.height(8.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = c.textDim)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(13.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(13.dp))
                        .liquidClickable(onClick = onDismiss, pressedScale = 0.95f, glow = 0.05f, radius = 13.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLarge, color = c.textDim)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(13.dp))
                        .background(c.ember)
                        .liquidClickable(onClick = onConfirm, pressedScale = 0.95f, glow = 0.10f, radius = 13.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(confirm, style = MaterialTheme.typography.labelLarge, color = Color(0xFF2A0D05))
                }
            }
        }
    }
}

private fun trashTimeText(at: Long): String {
    if (at <= 0) return ""
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))
    }.getOrDefault("")
}

@Composable
internal fun SortPill(text: String, active: Boolean, onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .yumiPanel(50.dp)
            .border(1.dp, if (active) c.accent else c.hairline, RoundedCornerShape(50))
            .liquidClickable(onClick = onClick, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) c.accent else c.textDim,
        )
    }
}

internal data class BatchAction(val label: String, val enabled: Boolean, val onClick: () -> Unit)

@Composable
internal fun BatchActionBar(
    total: Int,
    selectedCount: Int,
    onSelectAll: () -> Unit,
    actions: List<BatchAction>,
) {
    val c = yumiColors
    Column(
        Modifier
            .fillMaxWidth()
            .yumiPanel(20.dp)
            .border(1.dp, c.hairline, RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "已选 $selectedCount / $total",
                style = MaterialTheme.typography.labelMedium,
                color = c.accent,
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (selectedCount == total && total > 0) "取消全选" else "全选",
                style = MaterialTheme.typography.labelMedium,
                color = c.text,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .liquidClickable(onClick = onSelectAll, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            actions.forEach { action ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (action.enabled) c.accent.copy(alpha = 0.14f) else c.hairline.copy(alpha = 0.4f))
                        .liquidClickable(
                            onClick = { if (action.enabled) action.onClick() },
                            enabled = action.enabled,
                            pressedScale = 0.93f,
                            glow = 0.05f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        action.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (action.enabled) c.accent else c.textFaint,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlaylistPickDialog(
    playlists: List<PlaylistInfo>,
    songs: List<Song>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val c = yumiColors
    YumiDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .padding(20.dp),
        ) {
            Text("加入歌单", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Spacer(Modifier.height(4.dp))
            Text("将选中的 ${songs.size} 首歌加入：", style = MaterialTheme.typography.bodySmall, color = c.textDim)
            Spacer(Modifier.height(12.dp))
            if (playlists.isEmpty()) {
                Text("还没有歌单，请先在「我的 → 歌单」里新建一个。", style = MaterialTheme.typography.bodyMedium, color = c.textDim)
            } else {
                Column(
                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    playlists.forEach { pl ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .yumiPanel(16.dp)
                                .border(1.dp, c.hairline, RoundedCornerShape(16.dp))
                                .liquidClickable(onClick = { onPick(pl.name) }, pressedScale = 0.97f, glow = 0.05f, radius = 16.dp)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(pl.name, style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
                                Text("${pl.count} 首", style = MaterialTheme.typography.labelSmall, color = c.textDim)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(50))
                    .liquidClickable(onClick = onDismiss, pressedScale = 0.93f, glow = 0.04f, radius = 50.dp)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text("取消", style = MaterialTheme.typography.labelLarge, color = c.textDim)
            }
        }
    }
}
