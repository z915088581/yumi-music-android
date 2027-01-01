package yumi.music.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import yumi.music.app.TrashUiState
import yumi.music.app.data.TrashPlaylistInfo
import yumi.music.app.data.TrashSongInfo
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.revealOnEnter
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.CoverArt
import yumi.music.app.ui.components.EmptyState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import yumi.music.app.design.YumiDialog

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
    Box(Modifier.fillMaxSize().background(c.background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (wide) 40.dp else 20.dp,
                end = if (wide) 40.dp else 20.dp,
                top = statusTop + 16.dp,
                bottom = 40.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(
                    Modifier.revealOnEnter(index = 0, initialScale = 0.98f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .yumiPanel(21.dp, solid = c.surface.copy(alpha = 0.7f))
                            .liquidClickable(onClick = onBack, pressedScale = 0.90f, glow = 0.10f, radius = 21.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ArrowBack, "返回", tint = c.text, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("回收站", style = MaterialTheme.typography.headlineSmall, color = c.text)
                        Text(
                            "已删除的歌单和歌曲会留在这里，并跟随云账号多端同步",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                        )
                    }
                    if (!state.isEmpty) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp, c.hairline, RoundedCornerShape(50))
                                .liquidClickable(onClick = { confirmEmpty = true }, pressedScale = 0.94f, glow = 0.06f, radius = 50.dp)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text("清空", style = MaterialTheme.typography.labelMedium, color = c.ember)
                        }
                    }
                }
            }

            if (state.isEmpty) {
                item {
                    EmptyState(
                        title = "回收站是空的",
                        subtitle = "删除的歌单或从歌单移除的歌曲会先来到这里，可随时找回",
                        modifier = Modifier.revealOnEnter(index = 1, initialScale = 0.98f),
                    )
                }
            }

            if (state.playlists.isNotEmpty()) {
                item {
                    Text(
                        "已删除歌单 · ${state.playlists.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textDim,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                            .revealOnEnter(index = 1, offsetY = 8.dp),
                    )
                }
                itemsIndexed(state.playlists, key = { _, it -> it.id }) { index, item ->
                    TrashPlaylistCard(
                        item,
                        modifier = Modifier.animateItem().revealOnEnter(
                            index = index + 2,
                            offsetY = 8.dp,
                            initialScale = 0.98f,
                        ),
                        onRestore = { onRestorePlaylist(item.id) },
                        onPurge = { pendingPurge = item.id to ("歌单「${item.name.ifBlank { "未命名歌单" }}」") },
                    )
                }
            }

            if (state.songs.isNotEmpty()) {
                item {
                    Text(
                        "已删除歌曲 · ${state.songs.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textDim,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                            .revealOnEnter(index = 1, offsetY = 8.dp),
                    )
                }
                itemsIndexed(state.songs, key = { _, it -> it.id }) { index, item ->
                    TrashSongCard(
                        item,
                        modifier = Modifier.animateItem().revealOnEnter(
                            index = index + 2,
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
            .yumiPanel(18.dp, solid = c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(18.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                url = item.cover,
                seed = item.name,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(12.dp),
                showNote = false,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.name.ifBlank { "未命名歌单" },
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "歌单 · ${item.count} 首 · ${timeText(item.deletedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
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
            .yumiPanel(18.dp, solid = c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(18.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                url = item.song.picUrl,
                seed = item.song.name + item.song.artist,
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(11.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.song.name.ifBlank { "未知曲目" },
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${item.song.artist.ifBlank { "未知歌手" }} · 原歌单：${item.playlist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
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
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Box(
        Modifier
            .clip(RoundedCornerShape(11.dp))
            .border(0.8.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
            .liquidClickable(onClick = onClick, pressedScale = 0.93f, glow = 0.08f, radius = 11.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp),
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
