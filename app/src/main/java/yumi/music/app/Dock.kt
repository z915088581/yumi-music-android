package yumi.music.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import yumi.music.app.design.LegacyDock
import yumi.music.app.design.LiquidSheen
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.clearDockSurface
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.R
import kotlin.math.roundToInt
import yumi.music.app.design.YumiDialog

/** 底栏样式：预览顺序里的第 2、3、5 个（N、S、2）已去除，保留 J / T / 25 / 33 / 43 + 原版 + 无。 */
enum class DockStyle(
    val id: String,
    val label: String,
    val short: String,
    val preview: Int,
) {
    ORIGINAL("original", "原版胶囊", "原版", R.drawable.dock_prev_original),
    J("J", "J 双胶囊分组", "J", R.drawable.dock_prev_j),
    T("T", "T 全圆按钮组", "T", R.drawable.dock_prev_t),
    P25("25", "25 唱片盘", "25", R.drawable.dock_prev_25),
    P33("33", "33 轮播切换条", "33", R.drawable.dock_prev_33),
    P43("43", "43 悬浮球展开", "43", R.drawable.dock_prev_43),
    NONE("none", "无底栏", "无", R.drawable.dock_prev_none);

    /** 底栏自身已经带播放键的样式：主页面不再重复显示悬浮播放条。 */
    val hasPlayback: Boolean
        get() = this == J || this == T

    /** 悬浮播放条需要隐藏的底栏：自带播放键的 J/T，以及悬浮球展开（内含播放键）。 */
    val hidesMiniPlayer: Boolean
        get() = hasPlayback || this == P43

    companion object {
        fun fromId(id: String?): DockStyle = entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

private data class DockTab(val tab: Tab, val label: String, val en: String, val icon: ImageVector)

private val dockTabs = listOf(
    DockTab(Tab.Listen, "聆听", "LISTEN", Icons.Rounded.Radio),
    DockTab(Tab.Search, "搜索", "SEARCH", Icons.Rounded.Search),
    DockTab(Tab.Library, "我的", "MINE", Icons.Rounded.Person),
)

@Composable
internal fun DockPickerDialog(
    current: DockStyle,
    onSelect: (DockStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = yumiColors
    YumiDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .yumiPanel(26.dp, solid = c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(26.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("选择底栏样式", style = MaterialTheme.typography.headlineSmall, color = c.text)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "以后长按定位按钮 1.5 秒可再次打开；选中项左上角显示「已选」",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, c.hairline, RoundedCornerShape(50))
                        .liquidClickable(
                            onClick = onDismiss,
                            pressedScale = 0.93f,
                            glow = 0.06f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text("关闭", style = MaterialTheme.typography.labelMedium, color = c.textDim)
                }
            }
            Spacer(Modifier.height(12.dp))
            DockStyle.entries
                .chunked(4)
                .forEach { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        row.forEach { style ->
                            val selected = style == current
                            val cardBorder by animateColorAsState(
                                if (selected) c.accent else c.hairline,
                                tween(170),
                                label = "dockPickBorder",
                            )
                            val cardBg by animateColorAsState(
                                if (selected) c.accent.copy(alpha = 0.10f) else Color.Transparent,
                                tween(170),
                                label = "dockPickBg",
                            )
                            val labelTint by animateColorAsState(
                                if (selected) c.accent else c.textDim,
                                tween(170),
                                label = "dockPickLabel",
                            )
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(cardBg)
                                    .border(
                                        1.5.dp,
                                        cardBorder,
                                        RoundedCornerShape(14.dp),
                                    )
                                    .liquidClickable(
                                        onClick = { onSelect(style) },
                                        pressedScale = 0.94f,
                                        glow = 0.06f,
                                        radius = 14.dp,
                                    )
                                    .padding(5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.fillMaxWidth()) {
                                    Image(
                                        painter = painterResource(style.preview),
                                        contentDescription = style.label,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(96.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = selected,
                                        enter = fadeIn(tween(140)) + scaleIn(tween(170), initialScale = 0.6f),
                                        exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.7f),
                                        modifier = Modifier.align(Alignment.TopStart),
                                    ) {
                                        Text(
                                            "已选",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = c.accentInk,
                                            modifier = Modifier
                                                .padding(3.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(c.accent)
                                                .padding(horizontal = 4.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    style.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = labelTint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
        }
    }
}

@Composable
private fun Modifier.dockSurface(radius: Dp, legacy: LegacyDock?): Modifier {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    val clear = if (glass) clearDockSurface(c.isDark, radius, legacy) else null
    val shadowColor = Color.Black.copy(alpha = if (c.isDark) 0.50f else 0.15f)
    val rim = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (c.isDark) 0.40f else 0.82f),
            Color.White.copy(alpha = if (c.isDark) 0.06f else 0.16f),
            c.text.copy(alpha = 0.10f),
        ),
    )
    val scrim = Brush.verticalGradient(
        listOf(
            c.raised.copy(alpha = if (c.isDark) 0.72f else 0.86f),
            c.surface.copy(alpha = if (c.isDark) 0.60f else 0.78f),
        ),
    )
    val shape = RoundedCornerShape(radius)
    return this
        .shadow(16.dp, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
        .clip(shape)
        .then(
            when {
                clear != null -> clear
                glass -> Modifier.liquidGlass(c.isDark, radius, strength = 1f)
                else -> Modifier
            },
        )
        .background(scrim, shape)
        .then(if (clear == null) Modifier.border(0.9.dp, rim, shape) else Modifier)
}

@Composable
private fun DockLabelCell(
    item: DockTab,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    activeStyle: Int = 0,
) {
    val c = yumiColors
    val tint by animateColorAsState(
        if (active) c.accent else c.text.copy(alpha = if (c.isDark) 0.58f else 0.50f),
        label = "dockLabelTint",
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .liquidClickable(onClick = onClick, pressedScale = 0.90f, glow = 0.04f, radius = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (activeStyle == 3) {
                // J / 25 选中项直接染成主题色
                Icon(item.icon, null, tint = tint, modifier = Modifier.size(21.dp))
            } else {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (active) c.accent.copy(alpha = 0.18f) else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(item.icon, null, tint = tint, modifier = Modifier.size(21.dp))
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                item.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = tint,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PlayOrb(size: Dp, playing: Boolean, onClick: () -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .size(size)
            .shadow(size / 2, CircleShape, spotColor = c.accent, ambientColor = c.accent)
            .clip(CircleShape)
            .background(c.accent)
            .liquidClickable(onClick = onClick, pressedScale = 0.90f, glow = 0.16f, radius = size / 2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "暂停" else "播放",
            tint = c.accentInk,
            modifier = Modifier.size(size * 0.42f),
        )
    }
}

@Composable
internal fun YumiDockBar(
    style: DockStyle,
    selected: Tab,
    onSelect: (Tab) -> Unit,
    legacyDock: LegacyDock?,
    playing: Boolean,
    onTogglePlay: () -> Unit,
) {
    if (style == DockStyle.NONE) return
    val c = yumiColors
    val selectedIndex = dockTabs.indexOfFirst { it.tab == selected }.coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(top = 6.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val dockHeight = 64.dp
        val dockWidth = (maxWidth - 28.dp).coerceAtMost(520.dp)
        when (style) {
            DockStyle.ORIGINAL -> OriginalDock(
                selected = selected,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                legacyDock = legacyDock,
                dockWidth = dockWidth,
                dockHeight = dockHeight,
            )
            DockStyle.J -> Row(
                Modifier.width(dockWidth),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1.25f)
                        .height(dockHeight)
                        .dockSurface(32.dp, legacyDock)
                        .padding(horizontal = 4.dp),
                ) {
                    dockTabs.take(2).forEach { item ->
                        DockLabelCell(
                            item = item,
                            active = selected == item.tab,
                            onClick = { onSelect(item.tab) },
                            modifier = Modifier.weight(1f),
                            activeStyle = 3,
                        )
                    }
                }
                Box(
                    Modifier
                        .width(84.dp)
                        .height(dockHeight)
                        .dockSurface(32.dp, legacyDock),
                ) {
                    DockLabelCell(
                        item = dockTabs[2],
                        active = selected == Tab.Library,
                        onClick = { onSelect(Tab.Library) },
                        modifier = Modifier.fillMaxSize(),
                        activeStyle = 3,
                    )
                }
                PlayOrb(64.dp, playing, onTogglePlay)
            }
            DockStyle.T -> Row(
                Modifier.width(dockWidth),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                dockTabs.forEach { item ->
                    val active = selected == item.tab
                    Box(
                        Modifier
                            .size(58.dp)
                            .then(
                                if (active) {
                                    Modifier
                                        .shadow(14.dp, CircleShape, spotColor = c.accent)
                                        .clip(CircleShape)
                                        .background(c.accent)
                                } else {
                                    Modifier.dockSurface(29.dp, legacyDock)
                                },
                            )
                            .liquidClickable(
                                onClick = { onSelect(item.tab) },
                                pressedScale = 0.90f,
                                glow = 0.08f,
                                radius = 29.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                item.icon,
                                null,
                                tint = if (active) c.accentInk else c.text.copy(alpha = 0.62f),
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                item.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (active) c.accentInk else c.text.copy(alpha = 0.58f),
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                PlayOrb(62.dp, playing, onTogglePlay)
            }
            DockStyle.P25 -> Row(
                Modifier.width(dockWidth),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Disc(playing)
                Row(
                    Modifier
                        .weight(1f)
                        .height(dockHeight)
                        .dockSurface(32.dp, legacyDock)
                        .padding(horizontal = 4.dp),
                ) {
                    dockTabs.forEach { item ->
                        DockLabelCell(
                            item = item,
                            active = selected == item.tab,
                            onClick = { onSelect(item.tab) },
                            modifier = Modifier.weight(1f),
                            activeStyle = 3,
                        )
                    }
                }
            }
            DockStyle.P33 -> Column(
                Modifier.width(dockWidth),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .dockSurface(22.dp, legacyDock)
                            .liquidClickable(
                                onClick = {
                                    val next = (selectedIndex + dockTabs.size - 1) % dockTabs.size
                                    onSelect(dockTabs[next].tab)
                                },
                                pressedScale = 0.88f,
                                glow = 0.08f,
                                radius = 22.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, "上一项", tint = c.text.copy(alpha = 0.68f))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            dockTabs[selectedIndex].label,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                            ),
                            color = c.text,
                        )
                        Text(
                            dockTabs[selectedIndex].en,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.5.sp,
                                letterSpacing = 2.4.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = c.accent,
                        )
                    }
                    Box(
                        Modifier
                            .size(44.dp)
                            .dockSurface(22.dp, legacyDock)
                            .liquidClickable(
                                onClick = {
                                    val next = (selectedIndex + 1) % dockTabs.size
                                    onSelect(dockTabs[next].tab)
                                },
                                pressedScale = 0.88f,
                                glow = 0.08f,
                                radius = 22.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronRight, "下一项", tint = c.text.copy(alpha = 0.68f))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dockTabs.forEachIndexed { i, _ ->
                        Box(
                            Modifier
                                .height(5.dp)
                                .width(if (i == selectedIndex) 18.dp else 5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    if (i == selectedIndex) c.accent else c.text.copy(alpha = 0.28f),
                                ),
                        )
                    }
                }
            }
            DockStyle.P43 -> FloatingDock(
                selected = selected,
                onSelect = onSelect,
                legacyDock = legacyDock,
                playing = playing,
                onTogglePlay = onTogglePlay,
            )
            DockStyle.NONE -> Unit
        }
    }
}

@Composable
private fun OriginalDock(
    selected: Tab,
    selectedIndex: Int,
    onSelect: (Tab) -> Unit,
    legacyDock: LegacyDock?,
    dockWidth: Dp,
    dockHeight: Dp,
) {
    val c = yumiColors
    val slotWidth = dockWidth / dockTabs.size
    val density = LocalDensity.current
    val slotPx = with(density) { slotWidth.toPx() }
    var dragSlot by remember { mutableStateOf<Float?>(null) }
    var dragX by remember { mutableStateOf(0f) }
    val animated by animateFloatAsState(
        targetValue = dragSlot ?: selectedIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "dockLens",
    )
    Box(
        Modifier
            .width(dockWidth)
            .height(dockHeight)
            .dockSurface(dockHeight / 2, legacyDock)
            .pointerInput(dockTabs.size, slotPx) {
                detectHorizontalDragGestures(
                    onDragStart = { pos ->
                        dragX = pos.x.coerceIn(0f, slotPx * dockTabs.size)
                        dragSlot = (dragX / slotPx).coerceIn(0f, dockTabs.lastIndex.toFloat())
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragX = (dragX + dragAmount).coerceIn(0f, slotPx * dockTabs.size)
                        dragSlot = (dragX / slotPx).coerceIn(0f, dockTabs.lastIndex.toFloat())
                    },
                    onDragEnd = {
                        val target = (dragSlot ?: selectedIndex.toFloat()).roundToInt()
                            .coerceIn(0, dockTabs.lastIndex)
                        onSelect(dockTabs[target].tab)
                        dragSlot = null
                    },
                    onDragCancel = { dragSlot = null },
                )
            },
    ) {
        // 选中镜片：弹簧横移 + 液态玻璃边框与流动高光
        Box(
            Modifier
                .offset(x = slotWidth * animated + 5.dp, y = 7.dp)
                .width(slotWidth - 10.dp)
                .height(dockHeight - 14.dp)
                .graphicsLayer {
                    val lift = if (dragSlot != null) 1.08f else 1f
                    scaleX = lift
                    scaleY = lift
                }
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            c.accent.copy(alpha = if (c.isDark) 0.46f else 0.28f),
                            c.accent.copy(alpha = if (c.isDark) 0.16f else 0.08f),
                        ),
                    ),
                )
                .border(
                    1.1.dp,
                    c.accent.copy(alpha = if (dragSlot != null) 0.70f else 0.40f),
                    RoundedCornerShape(50),
                ),
        ) {
            LiquidSheen(Modifier.matchParentSize(), 50.dp, 1.0f)
        }
        Row(Modifier.fillMaxSize()) {
            dockTabs.forEach { item ->
                DockLabelCell(
                    item = item,
                    active = selected == item.tab,
                    onClick = { onSelect(item.tab) },
                    modifier = Modifier.weight(1f),
                    activeStyle = 0,
                )
            }
        }
    }
}

@Composable
private fun Disc(playing: Boolean) {
    val c = yumiColors
    val angle by animateFloatAsState(
        targetValue = if (playing) 360f else 0f,
        animationSpec = spring(stiffness = 10f),
        label = "disc",
    )
    Box(
        Modifier
            .size(58.dp)
            .shadow(10.dp, CircleShape, spotColor = Color.Black)
            .clip(CircleShape)
            .background(Color(0xFF15120F))
            .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
            .graphicsLayer { rotationZ = angle },
        contentAlignment = Alignment.Center,
    ) {
        // 唱片纹理：三圈细环 + 青柠色中心
        listOf(46.dp, 36.dp, 26.dp).forEach { d ->
            Box(
                Modifier
                    .size(d)
                    .clip(CircleShape)
                    .border(0.8.dp, Color.White.copy(alpha = 0.07f), CircleShape),
            )
        }
        Box(
            Modifier
                .size(20.dp)
                .shadow(8.dp, CircleShape, spotColor = c.accent)
                .clip(CircleShape)
                .background(c.accent),
        )
    }
}

@Composable
private fun FloatingDock(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    legacyDock: LegacyDock?,
    playing: Boolean,
    onTogglePlay: () -> Unit,
) {
    val c = yumiColors
    var expanded by rememberSaveable { mutableStateOf(true) }
    val selectedItem = dockTabs.firstOrNull { it.tab == selected } ?: dockTabs[0]
    Box(
        Modifier
            .fillMaxWidth()
            .height(168.dp),
    ) {
        Box(Modifier.align(Alignment.BottomEnd).size(188.dp, 168.dp)) {
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)) + scaleIn(spring(dampingRatio = 0.65f, stiffness = 420f), initialScale = 0.7f),
                exit = fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.7f),
                modifier = Modifier.align(Alignment.TopStart),
            ) {
                Box(Modifier.size(188.dp, 168.dp)) {
                    // 主球位于右下角中心 (151,133)。四颗子按钮沿半径 92dp 的 30° 等角度圆弧排列，
                    // 相邻中心距 47.6dp、按钮直径 42dp，间隔均为 5.6dp，首尾到主球对称。
                    Satellite(
                        item = dockTabs[0],
                        active = selected == Tab.Listen,
                        modifier = Modifier.align(Alignment.TopStart).offset(x = 130.dp, y = 20.dp),
                        legacyDock = legacyDock,
                        onClick = { onSelect(Tab.Listen) },
                    )
                    Satellite(
                        item = dockTabs[1],
                        active = selected == Tab.Search,
                        modifier = Modifier.align(Alignment.TopStart).offset(x = 84.dp, y = 32.dp),
                        legacyDock = legacyDock,
                        onClick = { onSelect(Tab.Search) },
                    )
                    Satellite(
                        item = dockTabs[2],
                        active = selected == Tab.Library,
                        modifier = Modifier.align(Alignment.TopStart).offset(x = 50.dp, y = 66.dp),
                        legacyDock = legacyDock,
                        onClick = { onSelect(Tab.Library) },
                    )
                    SatellitePlay(
                        playing = playing,
                        modifier = Modifier.align(Alignment.TopStart).offset(x = 38.dp, y = 112.dp),
                        legacyDock = legacyDock,
                        onClick = onTogglePlay,
                    )
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 4.dp, bottom = 2.dp)
                .size(66.dp)
                .shadow(20.dp, CircleShape, spotColor = c.accent, ambientColor = c.accent)
                .clip(CircleShape)
                .background(c.accent)
                .liquidClickable(
                    onClick = { expanded = !expanded },
                    pressedScale = 0.90f,
                    glow = 0.16f,
                    radius = 33.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(selectedItem.icon, if (expanded) "收起底栏" else "展开底栏", tint = c.accentInk, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun Satellite(
    item: DockTab,
    active: Boolean,
    modifier: Modifier,
    legacyDock: LegacyDock?,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Box(
        modifier
            .size(42.dp)
            .dockSurface(21.dp, legacyDock)
            .liquidClickable(onClick = onClick, pressedScale = 0.88f, glow = 0.08f, radius = 21.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(item.icon, null, tint = if (active) c.accent else c.text.copy(alpha = 0.70f), modifier = Modifier.size(16.dp))
            Text(item.label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp), color = if (active) c.accent else c.text.copy(alpha = 0.66f), maxLines = 1)
        }
    }
}

@Composable
private fun SatellitePlay(
    playing: Boolean,
    modifier: Modifier,
    legacyDock: LegacyDock?,
    onClick: () -> Unit,
) {
    val c = yumiColors
    Box(
        modifier
            .size(42.dp)
            .shadow(12.dp, CircleShape, spotColor = c.accent)
            .clip(CircleShape)
            .background(c.accent)
            .liquidClickable(onClick = onClick, pressedScale = 0.88f, glow = 0.12f, radius = 21.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "暂停" else "播放",
            tint = c.accentInk,
            modifier = Modifier.size(20.dp),
        )
    }
}
