package yumi.music.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import yumi.music.app.SearchUiState
import yumi.music.app.data.SourceOption
import yumi.music.app.design.Citron
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.playback.PlaybackUiState
import yumi.music.app.ui.components.EmptyState
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.RoundIconButton
import yumi.music.app.ui.components.SongRow
import yumi.music.app.ui.components.YumiPill
import yumi.music.model.Song
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    player: PlaybackUiState,
    favorites: List<Song>,
    sources: List<SourceOption>,
    wide: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onSelectSource: (Int) -> Unit,
    onTapHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onLongPress: (Song) -> Unit,
) {
    val c = yumiColors
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(
            modifier = Modifier.padding(
                start = if (wide) 40.dp else 20.dp,
                end = if (wide) 40.dp else 20.dp,
                top = if (wide) 30.dp else 14.dp,
            ),
        ) {
            Text(
                text = "搜索",
                style = if (wide) MaterialTheme.typography.displayMedium
                else MaterialTheme.typography.displaySmall,
                color = c.text,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "找到此刻想听的音乐",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (c.isDark) Color(0x1FFFFFFF) else Color(0xFFF0EEF8))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = if (focused) c.accent else c.textFaint,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "搜索歌曲 / 专辑 / 作者 / 歌单",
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
                if (state.query.isNotEmpty()) {
                    RoundIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "清空",
                        size = 28.dp,
                        tint = c.textDim,
                        onClick = { onQueryChange("") },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                sources.take(4).forEach { src ->
                    YumiPill(
                        text = src.label,
                        selected = state.sourceIndex == src.index,
                        onClick = { onSelectSource(src.index) },
                    )
                }
            }
            if (sources.size > 4) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.drop(4).forEach { src ->
                        YumiPill(
                            text = src.label,
                            selected = state.sourceIndex == src.index,
                            onClick = { onSelectSource(src.index) },
                        )
                    }
                }
            }

            if (state.query.isBlank() && state.history.isNotEmpty()) {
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
                    state.history.take(10).forEach { kw ->
                        Box(
                            Modifier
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

            if (state.query.isBlank() && state.history.isEmpty()) {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "试试：晴天 / 林俊杰 / 车载夜行 / 爵士",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textFaint,
                )
            }

            if (state.searched) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(if (state.loading) "搜索中…" else "找到 ${state.results.size} 首")
                    Spacer(Modifier.weight(1f))
                    if (state.results.isNotEmpty()) {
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

        if (state.results.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = if (wide) 34.dp else 14.dp,
                    end = if (wide) 34.dp else 14.dp,
                    top = 2.dp,
                    bottom = bottomPadding,
                ),
            ) {
                items(state.results, key = { "${it.source}-${it.sid}-${it.id}" }) { song ->
                    SongRow(
                        song = song,
                        isCurrent = player.song?.id == song.id,
                        isPlaying = player.playing && player.song?.id == song.id,
                        isFavorite = favorites.any { it.id == song.id },
                        modifier = Modifier.animateItem(),
                        onTap = {
                            focus.clearFocus()
                            val i = state.results.indexOf(song)
                            onPlay(state.results, if (i >= 0) i else 0)
                        },
                        onFavorite = { onToggleFavorite(song) },
                        onLongPress = { onLongPress(song) },
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .padding(bottom = bottomPadding),
            ) {
                when {
                    state.loading -> {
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
                    state.error != null -> EmptyState(
                        title = "电波中断了",
                        subtitle = state.error,
                        action = "再搜一次",
                        onAction = onSubmit,
                    )
                    state.searched -> EmptyState(
                        title = "没有找到这首歌",
                        subtitle = "试试更短的关键词，或切换到「自动」音源",
                    )
                    else -> Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}
