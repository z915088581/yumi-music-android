package yumi.music.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import yumi.music.app.TrashUiState
import yumi.music.app.data.TrashPlaylistInfo
import yumi.music.app.data.TrashSongInfo
import yumi.music.app.design.YumiDialog
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.EmptyState
import yumi.music.app.ui.components.Label
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TrashScreen(
    state: TrashUiState,
    wide: Boolean,
    onBack: () -> Unit,
    onRestorePlaylist: (String) -> Unit,
    onRestoreSong: (String) -> Unit,
    onPurge: (String) -> Unit,
    onEmpty: () -> Unit,
) {
    val c = yumiColors
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var pendingPurge by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    // 0 全部 / 1 歌单标签 / 2 歌曲标签
    var filter by remember { mutableStateOf(0) }

    val songGroups = remember(state.songs) {
        val grouped = LinkedHashMap<String, MutableList<TrashSongInfo>>()
        state.songs.forEach { item ->
            val key = item.playlist.ifBlank { "未归类" }
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }
        grouped.map { (name, songs) -> name to songs }
    }
    val total = state.playlists.size + state.songs.size
    val labels = listOf("全部 $total", "歌单 ${state.playlists.size}", "歌曲 ${state.songs.size}")

    Box(Modifier.fillMaxSize().background(c.background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (wide) 40.dp else 18.dp,
                end = if (wide) 40.dp else 18.dp,
                top = statusTop + 14.dp,
                bottom = 44.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().revealOnEnter(index = 0, initialScale = 0.98f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .yumiPanel(21.dp, solid = c.surface.copy(alpha = 0.72f))
                            .border(1.dp, c.hairline, CircleShape)
                            .liquidClickable(onClick = onBack, pressedScale = 0.90f, glow = 0.10f, radius = 21.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ArrowBack, "返回", tint = c.text, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Label("TRASH · 回收站", color = c.accent)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "回收站",
                            style = if (wide) MaterialTheme.typography.displaySmall
                            else MaterialTheme.typography.headlineMedium,
                            color = c.text,
                        )
                    }
                    if (!state.isEmpty) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(c.ember.copy(alpha = 0.10f))
                                .border(1.dp, c.ember.copy(alpha = 0.42f), RoundedCornerShape(50))
                                .liquidClickable(
                                    onClick = { confirmEmpty = true },
                                    pressedScale = 0.93f,
                                    glow = 0.08f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 13.dp, vertical = 8.dp),
                        ) {
                            Text("清空回收站", style = MaterialTheme.typography.labelMedium, color = c.ember)
                        }
                    }
                }
            }

            item {
                Row(
                    Modifier.fillMaxWidth().revealOnEnter(index = 1, initialScale = 0.98f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已删除的歌单与歌曲会留在这里，并跟随云账号多端同步",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (!state.isEmpty) {
                item {
                    TrashSegmented(
                        labels = labels,
                        selected = filter.coerceAtMost(labels.lastIndex),
                        onSelect = { filter = it },
                        modifier = Modifier.revealOnEnter(index = 2, initialScale = 0.98f),
                    )
                }
            }

            if (state.isEmpty) {
                item {
                    EmptyState(
                        title = "回收站是空的",
                        subtitle = "删除的歌单或从歌单移除的歌曲会先来到这里，可随时找回",
                        modifier = Modifier.revealOnEnter(index = 2, initialScale = 0.98f),
                    )
                }
            }

            val showPlaylists = filter == 0 || filter == 1
            val showSongs = filter == 0 || filter == 2

            if (!state.isEmpty && showPlaylists && state.playlists.isEmpty()) {
                item {
                    TrashEmptyTag(
                        icon = Icons.Rounded.QueueMusic,
                        title = "没有已删除歌单",
                        subtitle = "删除整张歌单后会出现在这里",
                    )
                }
            }

            if (showPlaylists && state.playlists.isNotEmpty()) {
                item {
                    SectionTagHeader(
                        tag = "歌单标签",
                        title = "已删除歌单",
                        count = state.playlists.size,
                        modifier = Modifier.revealOnEnter(index = 3, offsetY = 8.dp),
                    )
                }
                itemsIndexed(state.playlists, key = { _, it -> it.id }) { index, item ->
                    TrashPlaylistCard(
                        item,
                        modifier = Modifier.animateItem().revealOnEnter(
                            index = index + 4,
                            offsetY = 8.dp,
                            initialScale = 0.98f,
                        ),
                        onRestore = { onRestorePlaylist(item.id) },
                        onPurge = { pendingPurge = item.id to ("歌单「${item.name.ifBlank { "未命名歌单" }}」") },
                    )
                }
            }

            if (!state.isEmpty && showSongs && state.songs.isEmpty()) {
                item {
                    TrashEmptyTag(
                        icon = Icons.Rounded.MusicNote,
                        title = "没有已删除歌曲",
                        subtitle = "从歌单移除的歌曲会按原歌单标签归类在这里",
                    )
                }
            }

            if (showSongs && state.songs.isNotEmpty()) {
                songGroups.forEachIndexed { groupIndex, (playlistName, songs) ->
                    item(key = "song-group-$playlistName") {
                        PlaylistGroupHeader(
                            name = playlistName,
                            count = songs.size,
                            modifier = Modifier.revealOnEnter(
                                index = groupIndex + 3,
                                offsetY = 8.dp,
                            ),
                        )
                    }
                    itemsIndexed(songs, key = { _, it -> it.id }) { index, item ->
                        TrashSongCard(
                            item,
                            modifier = Modifier.animateItem().revealOnEnter(
                                index = index + 4,
                                offsetY = 8.dp,
                                initialScale = 0.98f,
                            ),
                            onRestore = { onRestoreSong(item.id) },
                            onPurge = { pendingPurge = item.id to ("歌曲「${item.song.name.ifBlank { "未知曲目" }}」") },
                        )
                    }
                }
            }
        }
    }

    pendingPurge?.let { (id, label) ->
        ConfirmDialog(
            title = "彻底删除？",
            body = "$label 将被永久删除，无法找回。",
            confirm = "彻底删除",
            onDismiss = { pendingPurge = null },
            onConfirm = {
                pendingPurge = null
                onPurge(id)
            },
        )
    }
    if (confirmEmpty) {
        ConfirmDialog(
            title = "清空回收站？",
            body = "回收站里的所有已删除歌单和歌曲都会被永久删除，无法找回。",
            confirm = "清空",
            onDismiss = { confirmEmpty = false },
            onConfirm = {
                confirmEmpty = false
                onEmpty()
            },
        )
    }
}

@Composable
private fun TrashSegmented(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .yumiPanel(16.dp, solid = c.surface)
            .padding(4.dp),
    ) {
        val slot = maxWidth / labels.size
        val offset by animateDpAsState(
            targetValue = slot * selected,
            animationSpec = tween(160),
            label = "trashSeg",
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
                    label = "trashSegText",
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
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTagHeader(
    tag: String,
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Row(
        modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextTag(label = tag, color = c.accent)
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = c.text)
        Spacer(Modifier.weight(1f))
        Text("$count 项", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
    }
}

@Composable
private fun PlaylistGroupHeader(
    name: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Row(
        modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextTag(label = "原歌单", color = c.textDim)
        Spacer(Modifier.width(8.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text("$count 首", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
    }
}

@Composable
private fun TextTag(label: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.10f))
            .border(0.8.dp, color.copy(alpha = 0.28f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

@Composable
private fun TrashEmptyTag(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    val c = yumiColors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .yumiPanel(18.dp, solid = c.surface.copy(alpha = 0.72f))
            .border(1.dp, c.hairline, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(c.accent.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = c.accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textDim)
        }
    }
}

@Composable
private fun ConfirmDialog(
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

@Composable
private fun TrashPlaylistCard(
    item: TrashPlaylistInfo,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Column(
        modifier
            .fillMaxWidth()
            .yumiPanel(20.dp, solid = c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(20.dp))
            .padding(11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                url = item.cover,
                seed = item.name,
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(14.dp),
                showNote = false,
            )
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextTag(label = "歌单", color = c.accent)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        timeText(item.deletedAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textFaint,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    item.name.ifBlank { "未命名歌单" },
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${item.count} 首歌曲 · 歌单标签",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            ActionButton("找回", Icons.Rounded.Restore, c.accent, onRestore)
            Spacer(Modifier.width(6.dp))
            ActionButton("彻底删除", Icons.Rounded.DeleteOutline, c.ember, onPurge)
        }
    }
}

@Composable
private fun TrashSongCard(
    item: TrashSongInfo,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Column(
        modifier
            .fillMaxWidth()
            .yumiPanel(20.dp, solid = c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(20.dp))
            .padding(11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                url = item.song.picUrl,
                seed = item.song.name + item.song.artist,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(13.dp),
            )
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextTag(label = "歌曲", color = c.accent)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        timeText(item.deletedAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textFaint,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    item.song.name.ifBlank { "未知曲目" },
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    item.song.artist.ifBlank { "未知歌手" },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            ActionButton("找回", Icons.Rounded.Restore, c.accent, onRestore)
            Spacer(Modifier.width(6.dp))
            ActionButton("彻底删除", Icons.Rounded.DeleteOutline, c.ember, onPurge)
        }
    }
}

@Composable
private fun ActionButton(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(11.dp))
            .border(0.8.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
            .liquidClickable(onClick = onClick, pressedScale = 0.93f, glow = 0.08f, radius = 11.dp)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
        }
    }
}

private fun timeText(at: Long): String {
    if (at <= 0) return ""
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))
    }.getOrDefault("")
}
