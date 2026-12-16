package yumi.music.app.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.CoverArt

@Composable
internal fun CarRemoteScreen(
    baseUrl: String,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val c = yumiColors
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var status by remember { mutableStateOf<CarStatus?>(null) }
    var online by remember { mutableStateOf(true) }
    var pollError by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<CarSong>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(baseUrl) {
        while (true) {
            val res = withContext(Dispatchers.IO) { runCatching { ScanProtocol.Car.status(baseUrl) } }
            res.onSuccess {
                status = it
                online = true
                pollError = null
            }.onFailure {
                online = false
                pollError = it.message ?: "请确认手机和车机连接同一个 Wi-Fi"
            }
            delay(1000)
        }
    }

    fun sendCmd(cmd: String, songIndex: Int? = null, label: String? = null) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    if (songIndex != null) ScanProtocol.Car.playIndex(baseUrl, songIndex)
                    else ScanProtocol.Car.command(baseUrl, cmd)
                }
            }
            if (res.isSuccess) {
                feedback = label ?: "已发送"
                val shown = feedback
                launch {
                    delay(1600)
                    if (feedback == shown) feedback = null
                }
            } else {
                feedback = "发送失败：${res.exceptionOrNull()?.message ?: "请检查 Wi-Fi"}"
            }
        }
    }

    fun doSearch() {
        val q = query.trim()
        if (q.isBlank() || searching) return
        searching = true
        searched = true
        searchError = null
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { ScanProtocol.Car.search(baseUrl, q) } }
            searching = false
            res.onSuccess { results = it }
                .onFailure {
                    results = emptyList()
                    searchError = "搜索失败：${it.message ?: "请检查 Wi-Fi"}"
                }
        }
    }

    AmbientBackdrop(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(10.dp))
                ScanTopBar(
                    title = "车机遥控",
                    subtitle = "YUMI MUSIC CAR · ${hostLabel(baseUrl)}",
                    onBack = onBack,
                    onClose = onClose,
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .yumiPanel(50.dp, strength = 0.85f, solid = c.surface.copy(alpha = 0.55f))
                            .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (online) c.sage else c.ember),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (online) "在线" else "重连",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textDim,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    NowPlayingCard(
                        status = status,
                        pollError = pollError,
                        feedback = feedback,
                        onPrev = { sendCmd("prev", label = "上一首") },
                        onToggle = { sendCmd("toggle") },
                        onNext = { sendCmd("next", label = "下一首") },
                    )
                }

                item {
                    KeyRow {
                        GlassKey(
                            text = "音量 −",
                            icon = Icons.Rounded.VolumeDown,
                            modifier = Modifier.weight(1f),
                            compact = true,
                            onClick = { sendCmd("voldown", label = "音量减小") },
                        )
                        GlassKey(
                            text = "音量 +",
                            icon = Icons.Rounded.VolumeUp,
                            modifier = Modifier.weight(1f),
                            compact = true,
                            onClick = { sendCmd("volup", label = "音量增大") },
                        )
                        GlassKey(
                            text = "停止",
                            icon = Icons.Rounded.Stop,
                            modifier = Modifier.weight(1f),
                            compact = true,
                            onClick = { sendCmd("stop", label = "已停止播放") },
                        )
                    }
                }

                item {
                    KeyRow {
                        GlassKey(
                            text = "快退 10s",
                            icon = Icons.Rounded.Replay10,
                            modifier = Modifier.weight(1f),
                            compact = true,
                            onClick = { sendCmd("rewind", label = "快退 10 秒") },
                        )
                        GlassKey(
                            text = "快进 10s",
                            icon = Icons.Rounded.Forward10,
                            modifier = Modifier.weight(1f),
                            compact = true,
                            onClick = { sendCmd("forward", label = "快进 10 秒") },
                        )
                        GlassKey(
                            text = "播放",
                            icon = Icons.Rounded.PlayArrow,
                            accent = true,
                            modifier = Modifier.weight(1f),
                            compact = true,
                            onClick = { sendCmd("play", label = "播放") },
                        )
                    }
                }

                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .yumiPanel(24.dp, strength = 0.92f, solid = c.surface.copy(alpha = 0.58f))
                            .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(21.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "在车机上搜歌",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.text,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        GlassTextField(
                            value = query,
                            onValueChange = { query = it.take(60) },
                            placeholder = "歌名 / 歌手 / 专辑",
                            modifier = Modifier.fillMaxWidth(),
                            imeAction = ImeAction.Search,
                            onImeAction = { doSearch() },
                        )
                        Spacer(Modifier.height(10.dp))
                        GlassKey(
                            text = if (searching) "搜索中…" else "搜索歌曲",
                            icon = Icons.Rounded.Search,
                            accent = true,
                            enabled = !searching && query.isNotBlank(),
                            compact = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { doSearch() },
                        )
                        if (searchError != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = searchError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.ember,
                            )
                        }
                    }
                }

                if (searching) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                color = c.accent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "正在车机曲库里搜索…",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textDim,
                            )
                        }
                    }
                } else if (searched && results.isEmpty() && searchError == null) {
                    item {
                        Text(
                            text = "没有搜到相关歌曲，换个关键词试试",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textDim,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    itemsIndexed(results) { index, song ->
                        CarSongRow(
                            song = song,
                            onClick = {
                                sendCmd("playi", songIndex = index, label = "已发送播放：${song.name}")
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingCard(
    status: CarStatus?,
    pollError: String?,
    feedback: String?,
    onPrev: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
) {
    val c = yumiColors
    val playing = status?.playing == true
    val title = status?.name?.takeIf { it.isNotBlank() } ?: "未在播放"
    val artist = status?.artist.orEmpty()

    Column(
        Modifier
            .fillMaxWidth()
            .yumiPanel(26.dp, strength = 1f, solid = c.surface.copy(alpha = 0.62f))
            .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(26.dp))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                url = null,
                seed = title,
                modifier = Modifier.size(70.dp),
                shape = RoundedCornerShape(20.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = c.text,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = artist.ifBlank { if (status == null) "正在读取车机状态…" else "—" },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    text = when {
                        pollError != null -> "车机连接中断"
                        playing -> "播放中"
                        status != null -> "已暂停"
                        else -> "连接中"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pollError != null) c.ember else if (playing) c.sage else c.textFaint,
                )
            }
        }

        val duration = status?.duration ?: 0L
        val position = status?.position ?: 0L
        if (duration > 0L && position in 0..duration) {
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(c.hairline.copy(alpha = 0.55f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((position.toFloat() / duration.toFloat()).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(c.accent),
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleKey(
                icon = Icons.Rounded.SkipPrevious,
                contentDescription = "上一首",
                size = 58.dp,
                onClick = onPrev,
            )
            CircleKey(
                icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                accent = true,
                size = 78.dp,
                onClick = onToggle,
            )
            CircleKey(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "下一首",
                size = 58.dp,
                onClick = onNext,
            )
        }

        if (feedback != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = feedback,
                style = MaterialTheme.typography.bodySmall,
                color = if (feedback.startsWith("发送失败")) c.ember else c.sage,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        } else if (pollError != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = pollError,
                style = MaterialTheme.typography.bodySmall,
                color = c.ember,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun CarSongRow(
    song: CarSong,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Row(
        Modifier
            .fillMaxWidth()
            .yumiPanel(18.dp, strength = 0.85f, solid = c.surface.copy(alpha = 0.5f))
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.97f,
                glow = 0.08f,
                radius = 18.dp,
            )
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            url = song.pic.takeIf { it.isNotBlank() },
            seed = song.name,
            modifier = Modifier.size(46.dp),
            shape = RoundedCornerShape(13.dp),
        )
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = song.name,
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" },
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = "在车机播放",
            tint = c.accent,
            modifier = Modifier.size(23.dp),
        )
    }
}