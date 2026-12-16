package yumi.music.app.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import yumi.music.app.design.AmbientBackdrop
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import kotlin.math.min

private const val MODE_RC = "rc"
private const val MODE_MOUSE = "mouse"
private const val MODE_KB = "kb"
private const val MODE_MIRROR = "mirror"

@Composable
internal fun TvRemoteScreen(
    baseUrl: String,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val c = yumiColors
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(MODE_RC) }
    var connError by remember { mutableStateOf<String?>(null) }

    fun post(block: () -> Unit) {
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching(block) }
            if (res.isSuccess) {
                connError = null
            } else {
                connError = "连接中断：${res.exceptionOrNull()?.message ?: "请确认同一 Wi-Fi"}"
            }
        }
    }

    LaunchedEffect(mode) {
        val res = withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.setMode(baseUrl, mode) } }
        if (res.isSuccess) connError = null else connError = "连接 TV 失败：${res.exceptionOrNull()?.message ?: "请确认同一 Wi-Fi"}"
    }

    DisposableEffect(baseUrl) {
        onDispose {
            val b = baseUrl
            Thread {
                runCatching { ScanProtocol.Tv.bye(b) }
            }.apply { isDaemon = true }.start()
        }
    }

    AmbientBackdrop(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            ScanTopBar(
                title = "TV 遥控",
                subtitle = "YUMI MUSIC TV · ${hostLabel(baseUrl)}",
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
                            .background(if (connError == null) c.sage else c.ember),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (connError == null) "在线" else "重连",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textDim,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            TvModeSelector(
                selected = mode,
                onSelect = { if (it != mode) mode = it },
            )
            if (connError != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = connError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.ember,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when (mode) {
                    MODE_MOUSE -> TvMousePanel(baseUrl, onAction = ::post)
                    MODE_KB -> TvKeyboardPanel(baseUrl)
                    MODE_MIRROR -> TvMirrorPanel(baseUrl)
                    else -> TvRcPanel(baseUrl, onAction = ::post)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun TvModeSelector(
    selected: String,
    onSelect: (String) -> Unit,
) {
    val c = yumiColors
    val items = listOf(
        Triple(MODE_RC, "遥控器", Icons.Rounded.KeyboardArrowUp),
        Triple(MODE_MOUSE, "触控板", Icons.Rounded.TouchApp),
        Triple(MODE_KB, "键盘", Icons.Rounded.Keyboard),
        Triple(MODE_MIRROR, "镜像", Icons.Rounded.WifiTethering),
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { (id, label, icon) ->
            val isOn = id == selected
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .yumiPanel(
                        radius = 18.dp,
                        strength = if (isOn) 1f else 0.8f,
                        tint = if (isOn) c.accent.copy(alpha = 0.75f) else Color.Transparent,
                        solid = if (isOn) c.accent else c.surface.copy(alpha = 0.52f),
                    )
                    .then(
                        if (isOn) Modifier.background(c.accent, RoundedCornerShape(18.dp))
                        else Modifier.border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(18.dp)),
                    )
                    .liquidClickable(
                        onClick = { onSelect(id) },
                        pressedScale = 0.95f,
                        glow = 0.1f,
                        radius = 18.dp,
                    )
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isOn) c.accentInk else c.textDim,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isOn) c.accentInk else c.textDim,
                    fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TvRcPanel(
    baseUrl: String,
    onAction: (() -> Unit) -> Unit,
) {
    val c = yumiColors
    val haptic = LocalHapticFeedback.current

    fun tap(action: String) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onAction { ScanProtocol.Tv.action(baseUrl, action) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 2.dp),
        ) {
            CircleKey(
                icon = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "上",
                size = 64.dp,
                onClick = { tap("up") },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircleKey(
                    icon = Icons.Rounded.KeyboardArrowLeft,
                    contentDescription = "左",
                    size = 64.dp,
                    onClick = { tap("left") },
                )
                CircleKey(
                    icon = Icons.Rounded.Check,
                    contentDescription = "确定",
                    accent = true,
                    size = 86.dp,
                    onClick = { tap("ok") },
                )
                CircleKey(
                    icon = Icons.Rounded.KeyboardArrowRight,
                    contentDescription = "右",
                    size = 64.dp,
                    onClick = { tap("right") },
                )
            }
            CircleKey(
                icon = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "下",
                size = 64.dp,
                onClick = { tap("down") },
            )
        }

        KeyRow {
            GlassKey(
                text = "返回",
                icon = Icons.Rounded.ArrowBack,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("back") },
            )
            GlassKey(
                text = "菜单",
                icon = Icons.Rounded.Menu,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("menu") },
            )
            GlassKey(
                text = "首页",
                icon = Icons.Rounded.Home,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("home") },
            )
        }
        KeyRow {
            GlassKey(
                text = "上一首",
                icon = Icons.Rounded.SkipPrevious,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("prev") },
            )
            GlassKey(
                text = "播放 / 暂停",
                modifier = Modifier.weight(1.35f),
                accent = true,
                compact = true,
                onClick = { tap("play") },
            )
            GlassKey(
                text = "下一首",
                icon = Icons.Rounded.SkipNext,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("next") },
            )
        }
        KeyRow {
            GlassKey(
                text = "音量 −",
                icon = Icons.Rounded.VolumeDown,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("voldown") },
            )
            GlassKey(
                text = "播放列表",
                icon = Icons.Rounded.PlaylistPlay,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("list") },
            )
            GlassKey(
                text = "音量 +",
                icon = Icons.Rounded.VolumeUp,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { tap("volup") },
            )
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun TvMousePanel(
    baseUrl: String,
    onAction: (() -> Unit) -> Unit,
) {
    val c = yumiColors
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    val pending = remember { FloatArray(2) }

    LaunchedEffect(baseUrl) {
        while (true) {
            delay(32)
            val dx = pending[0]
            val dy = pending[1]
            if (dx != 0f || dy != 0f) {
                pending[0] = 0f
                pending[1] = 0f
                withContext(Dispatchers.IO) {
                    runCatching { ScanProtocol.Tv.move(baseUrl, dx, dy) }
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .heightIn(min = 220.dp)
                .clip(RoundedCornerShape(28.dp))
                .yumiPanel(
                    radius = 28.dp,
                    strength = 1.05f,
                    tint = if (pressed) c.accent.copy(alpha = 0.45f) else Color.Transparent,
                    solid = c.surface.copy(alpha = 0.55f),
                )
                .border(
                    1.dp,
                    if (pressed) c.accent.copy(alpha = 0.55f) else c.hairline.copy(alpha = 0.65f),
                    RoundedCornerShape(28.dp),
                )
                .background(if (pressed) c.accent.copy(alpha = 0.07f) else Color.Transparent)
                .pointerInput(baseUrl, density) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        var lastPos = down.position
                        var dragged = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val pos = change.position
                            val delta = pos - lastPos
                            lastPos = pos
                            if (!dragged && (pos - down.position).getDistance() > viewConfiguration.touchSlop) {
                                dragged = true
                            }
                            if (dragged && (delta.x != 0f || delta.y != 0f)) {
                                change.consume()
                                val gain = (1920f / min(size.width.toFloat(), 900f * density)) * 0.92f
                                pending[0] += delta.x * gain
                                pending[1] += delta.y * gain
                            }
                        }
                        pressed = false
                        if (!dragged) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAction { ScanProtocol.Tv.click(baseUrl) }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.TouchApp,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(42.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "触控板",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "滑动移动电视光标 · 轻点一下等于确定",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textDim,
                )
            }
        }
        KeyRow {
            GlassKey(
                text = "上一首",
                icon = Icons.Rounded.SkipPrevious,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { onAction { ScanProtocol.Tv.action(baseUrl, "prev") } },
            )
            GlassKey(
                text = "播放 / 暂停",
                modifier = Modifier.weight(1.35f),
                accent = true,
                compact = true,
                onClick = { onAction { ScanProtocol.Tv.action(baseUrl, "play") } },
            )
            GlassKey(
                text = "下一首",
                icon = Icons.Rounded.SkipNext,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { onAction { ScanProtocol.Tv.action(baseUrl, "next") } },
            )
        }
        KeyRow {
            GlassKey(
                text = "返回",
                icon = Icons.Rounded.ArrowBack,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { onAction { ScanProtocol.Tv.action(baseUrl, "back") } },
            )
            GlassKey(
                text = "确定",
                icon = Icons.Rounded.Check,
                modifier = Modifier.weight(1f),
                accent = true,
                compact = true,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onAction { ScanProtocol.Tv.click(baseUrl) }
                },
            )
            GlassKey(
                text = "菜单",
                icon = Icons.Rounded.Menu,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { onAction { ScanProtocol.Tv.action(baseUrl, "menu") } },
            )
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun TvKeyboardPanel(baseUrl: String) {
    val c = yumiColors
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var lastSent by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(text) {
        if (text == lastSent) return@LaunchedEffect
        delay(140)
        val value = text
        lastSent = value
        withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.text(baseUrl, value) } }
    }

    fun submit() {
        if (sending) return
        val value = text
        sending = true
        status = null
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.commit(baseUrl, value) } }
            sending = false
            if (res.isSuccess) {
                status = "已发送到电视：${value.ifBlank { "（空）" }}"
            } else {
                status = "发送失败：${res.exceptionOrNull()?.message ?: "请检查 Wi-Fi"}"
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .yumiPanel(24.dp, strength = 0.95f, solid = c.surface.copy(alpha = 0.55f))
                .border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "手机键盘输入",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "打字会实时同步到电视搜索框；中文、拼音都可以，打完点「发送 / 搜索」。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(12.dp))
            GlassTextField(
                value = text,
                onValueChange = { v ->
                    text = v.take(60)
                    status = null
                },
                placeholder = "输入歌名 / 歌手 / 专辑…",
                modifier = Modifier.fillMaxWidth(),
                imeAction = ImeAction.Search,
                onImeAction = { submit() },
                trailing = {
                    Text(
                        text = "清空",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .liquidClickable(
                                onClick = {
                                    text = ""
                                    status = null
                                },
                                pressedScale = 0.94f,
                                glow = 0.06f,
                                radius = 10.dp,
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                },
            )
            Spacer(Modifier.height(12.dp))
            GlassKey(
                text = if (sending) "发送中…" else "发送 / 搜索",
                accent = true,
                enabled = !sending,
                modifier = Modifier.fillMaxWidth(),
                onClick = { submit() },
            )
            if (status != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = status.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.orEmpty().startsWith("发送失败")) c.ember else c.sage,
                )
            }
        }
        KeyRow {
            GlassKey(
                text = "返回",
                icon = Icons.Rounded.ArrowBack,
                modifier = Modifier.weight(1f),
                onClick = { scope.launch { withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.action(baseUrl, "back") } } } },
            )
            GlassKey(
                text = "确定",
                icon = Icons.Rounded.Check,
                modifier = Modifier.weight(1f),
                onClick = { scope.launch { withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.action(baseUrl, "ok") } } } },
            )
            GlassKey(
                text = "菜单",
                icon = Icons.Rounded.Menu,
                modifier = Modifier.weight(1f),
                onClick = { scope.launch { withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.action(baseUrl, "menu") } } } },
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun TvMirrorPanel(baseUrl: String) {
    val c = yumiColors
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var mirror by remember { mutableStateOf(TvMirror("正在连接电视画面…", emptyList())) }
    var mirrorError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(baseUrl) {
        while (true) {
            val res = withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.state(baseUrl) } }
            res.onSuccess {
                mirror = it
                mirrorError = null
            }.onFailure {
                mirrorError = "读取电视画面失败：${it.message ?: "请检查 Wi-Fi"}"
            }
            delay(650)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = mirror.title.ifBlank { "YUMI MUSIC TV" },
                style = MaterialTheme.typography.titleMedium,
                color = c.text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${mirror.hits.size} 个可点区域",
                style = MaterialTheme.typography.labelSmall,
                color = c.textFaint,
            )
        }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF120E0A).copy(alpha = 0.86f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
                .pointerInput(baseUrl) {
                    detectTapGestures { pos ->
                        val x = (pos.x / size.width) * 1920f
                        val y = (pos.y / size.height) * 1080f
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { ScanProtocol.Tv.tap(baseUrl, x, y) }
                            }
                        }
                    }
                },
        ) {
            val w = maxWidth
            val h = maxHeight
            Text(
                text = "YUMI MUSIC TV",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.35f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )
            if (mirror.hits.isEmpty()) {
                Text(
                    text = if (mirrorError != null) "暂时读不到画面" else "电视当前页面没有可点项目\n点任意位置也可以发送坐标点击",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.62f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            mirror.hits.forEach { hit ->
                if (hit.w > 0f && hit.h > 0f) {
                    val ox = (hit.x / 1920f) * w.value
                    val oy = (hit.y / 1080f) * h.value
                    val bw = ((hit.w / 1920f) * w.value).coerceAtLeast(8f)
                    val bh = ((hit.h / 1080f) * h.value).coerceAtLeast(8f)
                    Box(
                        Modifier
                            .offset(x = ox.dp, y = oy.dp)
                            .size(width = bw.dp, height = bh.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(c.accent.copy(alpha = 0.16f))
                            .border(1.dp, c.accent.copy(alpha = 0.58f), RoundedCornerShape(7.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (bw > 30f && bh > 16f && hit.title.isNotBlank()) {
                            Text(
                                text = hit.title,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = Color.White.copy(alpha = 0.92f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 3.dp),
                            )
                        }
                    }
                }
            }
        }

        if (mirrorError != null) {
            Text(
                text = mirrorError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = c.ember,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else {
            Text(
                text = "手机同步显示电视上的可点区域；点画面任意位置，电视会在对应坐标点击。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        KeyRow {
            GlassKey(
                text = "返回",
                icon = Icons.Rounded.ArrowBack,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { scope.launch { withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.action(baseUrl, "back") } } } },
            )
            GlassKey(
                text = "首页",
                icon = Icons.Rounded.Home,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { scope.launch { withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.action(baseUrl, "home") } } } },
            )
            GlassKey(
                text = "菜单",
                icon = Icons.Rounded.Menu,
                modifier = Modifier.weight(1f),
                compact = true,
                onClick = { scope.launch { withContext(Dispatchers.IO) { runCatching { ScanProtocol.Tv.action(baseUrl, "menu") } } } },
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}