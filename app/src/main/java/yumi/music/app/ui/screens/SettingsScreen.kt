package yumi.music.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.glassSheetSurface
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.input.SwcAction
import yumi.music.app.input.SwcProtocols
import yumi.music.app.input.SwcRuntime
import yumi.music.app.input.SteeringStore
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.RoundIconButton
import yumi.music.app.ui.components.YumiPill
import yumi.music.app.design.YumiDialog

private data class CapturedKey(val code: Int, val label: String)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    wide: Boolean,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
) {
    val c = yumiColors
    val context = LocalContext.current
    val store = remember { SwcRuntime.store(context) }
    var protocolId by remember { mutableStateOf(store.protocolId) }
    var mappings by remember { mutableStateOf(store.mappings()) }
    var capturing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<CapturedKey?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun refresh() {
        protocolId = store.protocolId
        mappings = store.mappings()
    }

    BackHandler(enabled = capturing) { capturing = false }

    DisposableEffect(capturing) {
        if (capturing) {
            SwcRuntime.capture = { code, label ->
                pending = CapturedKey(code, label)
                capturing = false
                pickerOpen = true
            }
        }
        onDispose {
            SwcRuntime.capture = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .then(modifier)
            .background(c.background),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = if (wide) 40.dp else 20.dp,
                end = if (wide) 40.dp else 20.dp,
                top = if (wide) 24.dp else 10.dp,
                bottom = bottomPadding + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(
                        icon = Icons.Rounded.ArrowBack,
                        contentDescription = "返回",
                        onClick = onBack,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Label("Settings · 方控")
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "设置",
                            style = MaterialTheme.typography.titleLarge,
                            color = c.text,
                        )
                    }
                    Text(
                        text = "2.9.9",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textFaint,
                    )
                }
            }

            item {
                Column {
                    Text(
                        text = "让方向盘\n直接控制音乐。",
                        style = if (wide) MaterialTheme.typography.displayMedium
                        else MaterialTheme.typography.displaySmall,
                        color = c.text,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "先选方控协议，再用「记录按键」把车上的按键一个个绑成播放、切歌、收藏。",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
            }

            item {
                SectionCard("01", "方控协议", "决定哪些按键由应用接管。原车方控一般先用标准媒体键。") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SwcProtocols.all.forEach { p ->
                            ProtocolRow(
                                label = p.label,
                                desc = p.desc,
                                selected = p.id == protocolId,
                                onClick = {
                                    store.protocolId = p.id
                                    refresh()
                                },
                            )
                        }
                    }
                }
            }

            item {
                SectionCard(
                    "02",
                    "按键映射",
                    "当前协议：${SwcProtocols.byId(protocolId).label}。记录后会自动切到「自定义学习」。",
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Keyboard,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (mappings.isEmpty()) "还没有记录按键" else "已绑定 ${mappings.size} 个按键",
                                style = MaterialTheme.typography.titleSmall,
                                color = c.text,
                            )
                            Text(
                                text = "点右侧开始，然后按一下方向盘上的键",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textFaint,
                            )
                        }
                        YumiPill(
                            text = "记录按键",
                            selected = true,
                            onClick = { capturing = true },
                        )
                    }

                    if (mappings.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        mappings.entries.sortedBy { it.key }.forEach { entry ->
                            MappingRow(
                                keyCode = entry.key,
                                action = entry.value,
                                onRemove = {
                                    store.remove(entry.key)
                                    refresh()
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "删除映射",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textFaint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .liquidClickable(
                                    onClick = { store.clear(); refresh() },
                                    pressedScale = 0.92f,
                                    glow = 0.12f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            item {
                SectionCard("03", "调试提示", "") {
                    TipRow("标准媒体键", "由系统 MediaSession 处理，应用不拦截；原车方控没反应时换「应用接管媒体键」。")
                    TipRow("车机 F1–F8", "加装方控、老车机常见。F1 上一首、F2 播放暂停、F3 下一首、F4/F5 音量。")
                    TipRow("未知键", "记录时显示「未知键」也能绑定，右侧数字就是原始 keyCode，可对照车机协议。")
                    TipRow("生效范围", "方控接管在应用前台最可靠；切到后台后，标准媒体键仍由系统 MediaSession 处理。")
                }
            }
        }

        if (capturing) {
            CaptureOverlay(onCancel = { capturing = false })
        }
    }

    if (pickerOpen && pending != null) {
        val key = pending!!
        val glassSheet = LocalGlassEnabled.current
        ModalBottomSheet(
            onDismissRequest = { pickerOpen = false; pending = null },
            sheetState = sheetState,
            containerColor = if (glassSheet) Color.Transparent else c.surface,
            contentColor = c.text,
        ) {
            ActionPicker(
                key = key,
                current = mappings[key.code],
                onPick = { action ->
                    store.record(key.code, action)
                    store.protocolId = SwcProtocols.CUSTOM
                    refresh()
                    pickerOpen = false
                    pending = null
                },
                onRemove = {
                    store.remove(key.code)
                    refresh()
                    pickerOpen = false
                    pending = null
                },
                modifier = Modifier.glassSheetSurface(30.dp),
            )
        }
    }
}

@Composable
private fun ProtocolRow(
    label: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = yumiColors
    val rowBg by animateColorAsState(
        if (selected) c.accent.copy(alpha = 0.12f) else Color.Transparent,
        tween(180),
        label = "protocolRowBg",
    )
    val rowBorder by animateColorAsState(
        if (selected) c.accent.copy(alpha = 0.5f) else c.hairline,
        tween(180),
        label = "protocolRowBorder",
    )
    val dotBorder by animateColorAsState(
        if (selected) c.accent else c.textFaint,
        tween(180),
        label = "protocolDotBorder",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .border(
                width = 1.dp,
                color = rowBorder,
                shape = RoundedCornerShape(16.dp),
            )
            .liquidClickable(
                onClick = onClick,
                pressedScale = 0.94f,
                glow = 0.14f,
                radius = 16.dp,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(18.dp)
                .clip(CircleShape)
                .border(
                    1.dp,
                    dotBorder,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = fadeIn(tween(140)) + scaleIn(tween(170), initialScale = 0.4f),
                exit = fadeOut(tween(110)) + scaleOut(tween(120), targetScale = 0.4f),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(c.accent),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = c.text)
            Spacer(Modifier.height(2.dp))
            Text(desc, style = MaterialTheme.typography.bodySmall, color = c.textDim)
        }
    }
}

@Composable
private fun MappingRow(
    keyCode: Int,
    action: SwcAction,
    onRemove: () -> Unit,
) {
    val c = yumiColors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface.copy(alpha = 0.45f))
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 52.dp, height = 34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(c.text.copy(alpha = 0.08f))
                .border(1.dp, c.hairline, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = SwcRuntime.keyLabel(keyCode),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.sp),
                color = c.textDim,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(action.label, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text("keyCode $keyCode", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
        }
        RoundIconButton(
            icon = Icons.Rounded.DeleteOutline,
            contentDescription = "删除",
            size = 32.dp,
            tint = c.textFaint,
            onClick = onRemove,
        )
    }
}

@Composable
private fun CaptureOverlay(onCancel: () -> Unit) {
    val c = yumiColors
    val transition = rememberInfiniteTransition(label = "capture")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Restart),
        label = "pulse",
    )
    YumiDialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
        fullscreen = true,
    ) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(150.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size((96 + pulse * 46).dp)
                        .clip(CircleShape)
                        .border(
                            width = 1.dp,
                            color = c.accent.copy(alpha = (1f - pulse) * 0.7f),
                            shape = CircleShape,
                        ),
                )
                Box(
                    Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(c.accent.copy(alpha = 0.16f))
                        .border(1.dp, c.accent.copy(alpha = 0.55f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.DirectionsCar,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "请按方向盘上的按键",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "按下后会自动弹出动作选择，按返回键取消",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.65f),
            )
            Spacer(Modifier.height(22.dp))
            YumiPill(text = "取消", selected = false, onClick = onCancel)
        }
    }
    }
}

@Composable
private fun ActionPicker(
    key: CapturedKey,
    current: SwcAction?,
    onPick: (SwcAction) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 24.dp),
    ) {
        Label("记录到按键")
        Spacer(Modifier.height(6.dp))
        Text(
            text = key.label,
            style = MaterialTheme.typography.headlineSmall,
            color = c.text,
        )
        Text(
            text = "keyCode ${key.code} · 选择要执行的动作",
            style = MaterialTheme.typography.bodySmall,
            color = c.textDim,
        )
        Spacer(Modifier.height(16.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SwcAction.entries.forEach { action ->
                val selected = action == current
                val optionBg by animateColorAsState(
                    if (selected) c.accent.copy(alpha = 0.15f) else c.surface.copy(alpha = 0.55f),
                    tween(180),
                    label = "swcOptionBg",
                )
                val optionBorder by animateColorAsState(
                    if (selected) c.accent.copy(alpha = 0.55f) else c.hairline,
                    tween(180),
                    label = "swcOptionBorder",
                )
                val optionText by animateColorAsState(
                    if (selected) c.accent else c.text,
                    tween(180),
                    label = "swcOptionText",
                )
                Column(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(optionBg)
                        .border(
                            1.dp,
                            optionBorder,
                            RoundedCornerShape(14.dp),
                        )
                        .liquidClickable(
                            onClick = { onPick(action) },
                            pressedScale = 0.94f,
                            glow = 0.14f,
                            radius = 14.dp,
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = optionText,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = action.hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textFaint,
                    )
                }
            }
        }
        if (current != null) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = "当前已绑定：${current.label} · 点击上方可改绑，或删除这条映射",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "删除这条映射",
                style = MaterialTheme.typography.labelLarge,
                color = c.ember,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .liquidClickable(
                        onClick = onRemove,
                        pressedScale = 0.92f,
                        glow = 0.12f,
                        radius = 50.dp,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun SectionCard(
    number: String,
    title: String,
    desc: String,
    content: @Composable () -> Unit,
) {
    val c = yumiColors
    Column(
        Modifier
            .fillMaxWidth()
            .yumiPanel(24.dp, solid = c.surface.copy(alpha = 0.85f))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = c.accent,
                modifier = Modifier.padding(top = 3.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = c.text)
                if (desc.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(desc, style = MaterialTheme.typography.bodySmall, color = c.textDim)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun TipRow(title: String, body: String) {
    val c = yumiColors
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = c.text)
        Spacer(Modifier.height(2.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = c.textDim)
    }
}

/**
 * 方控设置（内嵌到新的「设置」标签页，不再单独占一页）。
 * 协议、映射、记录按键、调试提示都在这里完成。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SteeringPanel() {
    val c = yumiColors
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val store = remember { SwcRuntime.store(context) }
    var protocolId by remember { mutableStateOf(store.protocolId) }
    var mappings by remember { mutableStateOf(store.mappings()) }
    var capturing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<CapturedKey?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun refresh() {
        protocolId = store.protocolId
        mappings = store.mappings()
    }

    BackHandler(enabled = capturing) { capturing = false }

    DisposableEffect(capturing) {
        if (capturing) {
            SwcRuntime.capture = { code, label ->
                pending = CapturedKey(code, label)
                capturing = false
                pickerOpen = true
            }
        }
        onDispose { SwcRuntime.capture = null }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCard(
            "04",
            "方控",
            "协议、按键映射和调试提示合并在一张卡里；默认收起，点右侧展开。",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (expanded) "全部方控设置" else "点开配置协议与方向盘按键",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                    )
                    Text(
                        text = "当前：${SwcProtocols.byId(protocolId).label} · ${mappings.size} 个按键",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textDim,
                    )
                }
                YumiPill(
                    text = if (expanded) "收起" else "展开",
                    selected = expanded,
                    onClick = { expanded = !expanded },
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)) + expandVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top,
                ),
                exit = fadeOut(tween(120)) + shrinkVertically(
                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top,
                ),
            ) {
                // AnimatedVisibility 自身不会像 Column 一样纵向排布多个子项；
                // 必须整体包一层 Column，否则展开后的所有内容会叠在同一位置。
                Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = "协议",
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
            )
            Text(
                text = "决定哪些按键由应用接管。原车方控一般先用标准媒体键。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwcProtocols.all.forEach { p ->
                    ProtocolRow(
                        label = p.label,
                        desc = p.desc,
                        selected = p.id == protocolId,
                        onClick = {
                            store.protocolId = p.id
                            refresh()
                        },
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "按键映射",
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
            )
            Text(
                text = "当前协议：${SwcProtocols.byId(protocolId).label}。记录后会自动切到「自定义学习」。",
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Keyboard,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (mappings.isEmpty()) "还没有记录按键" else "已绑定 ${mappings.size} 个按键",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                    )
                    Text(
                        text = "点右侧开始，然后按一下方向盘上的键",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textFaint,
                    )
                }
                YumiPill(
                    text = "记录按键",
                    selected = true,
                    onClick = { capturing = true },
                )
            }

            if (mappings.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                mappings.entries.sortedBy { it.key }.forEach { entry ->
                    MappingRow(
                        keyCode = entry.key,
                        action = entry.value,
                        onRemove = {
                            store.remove(entry.key)
                            refresh()
                        },
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "清空所有映射",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textFaint,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .liquidClickable(
                            onClick = { store.clear(); refresh() },
                            pressedScale = 0.92f,
                            glow = 0.12f,
                            radius = 50.dp,
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "调试提示",
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
            )
            Spacer(Modifier.height(8.dp))
            TipRow("标准媒体键", "由系统 MediaSession 处理，应用不拦截；原车方控没反应时换「应用接管媒体键」。")
            TipRow("车机 F1–F10", "加装方控、老车机常见。F1 上一首、F2 播放暂停、F3 下一首、F4/F5 音量。")
            TipRow("未知键", "记录时显示「未知键」也能绑定，右侧数字就是原始 keyCode，可对照车机协议。")
            TipRow("生效范围", "方控接管在应用前台最可靠；切到后台后，标准媒体键仍由系统 MediaSession 处理。")
                }
            }
        }
    }

    if (capturing) {
        CaptureOverlay(onCancel = { capturing = false })
    }

    if (pickerOpen && pending != null) {
        val key = pending!!
        val glassSheet = LocalGlassEnabled.current
        ModalBottomSheet(
            onDismissRequest = { pickerOpen = false; pending = null },
            sheetState = sheetState,
            containerColor = if (glassSheet) Color.Transparent else c.surface,
            contentColor = c.text,
        ) {
            ActionPicker(
                key = key,
                current = mappings[key.code],
                onPick = { action ->
                    store.record(key.code, action)
                    store.protocolId = SwcProtocols.CUSTOM
                    refresh()
                    pickerOpen = false
                    pending = null
                },
                onRemove = {
                    store.remove(key.code)
                    refresh()
                    pickerOpen = false
                    pending = null
                },
                modifier = Modifier.glassSheetSurface(30.dp),
            )
        }
    }
}
