package yumi.music.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yumi.music.app.design.LiquidSheen
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import kotlin.math.roundToInt

private data class GuideStep(
    val action: String,
    val title: String,
    val body: String,
    val hint: String,
)

private val guideSteps = listOf(
    GuideStep(
        "locate",
        "点一下悬浮定位键",
        "在聆听 / 我的 / 歌单详情页右下角点一下定位按钮，它会跳到当前播放歌曲。",
        "完成后自动解锁下一步 · 搜索页、播放页和歌词页不显示它",
    ),
    GuideStep(
        "dock",
        "长按定位键换底栏",
        "长按定位按钮 1.5 秒，弹出底栏样式预览，点选任意一个样式即可完成。",
        "选中后按钮左上角会显示「已选」",
    ),
    GuideStep(
        "mini",
        "试试悬浮播放条",
        "在底部悬浮播放条上点播放 / 暂停，或左右滑动切歌；进度已经改到播放按钮外圈圆环。",
        "左滑下一曲 · 右滑上一曲（不再显示文字提示）",
    ),
    GuideStep(
        "player_swipe",
        "播放页左右滑切歌",
        "打开播放页，在唱片上向左滑切下一曲，向右滑切上一曲，切换会带横向过渡动画。",
        "点上一曲 / 下一曲按钮也会算完成",
    ),
    GuideStep(
        "miyo",
        "从「我的」进入 MIYO",
        "切到「我的」页，点账户卡片里的 MIYO 按钮进入 MIYO 广场：设置在线 / 在听 / 隐私 / 离线，查看好友、动态和私信。",
        "在听歌曲可以直接点歌名播放",
    ),
    GuideStep(
        "accent",
        "换一个主题色",
        "进入「设置」→「主题色」，点选任意一个颜色，界面按钮、进度环和高亮会同步换色。",
        "主题色会保存在本机，下次打开仍然生效",
    ),
)

/**
 * 2.10.41 操作式引导：卡片本身只占自身大小、默认为收起的小玻璃条，
 * 不会铺满屏幕或拦截卡片以外的点击/滑动；可拖动、可展开阅读，完成当前步骤对应操作后
 * 才能点击「下一步」，右上角始终可以「跳过全部」。
 */
@Composable
fun GuideOverlay(actions: Set<String>, onFinish: () -> Unit) {
    val c = yumiColors
    var index by remember { mutableIntStateOf(0) }
    var collapsed by remember { mutableStateOf(true) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }
    val step = guideSteps[index.coerceIn(0, guideSteps.size - 1)]
    val last = index >= guideSteps.size - 1
    val done = step.action in actions

    Box(
        Modifier
            .statusBarsPadding()
            .padding(start = 12.dp, top = 8.dp)
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) },
    ) {
        AnimatedContent(
            targetState = collapsed,
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(150)) + scaleIn(tween(190), initialScale = 0.95f),
                    initialContentExit = fadeOut(tween(100)) + scaleOut(tween(130), targetScale = 0.97f),
                    sizeTransform = null,
                )
            },
            label = "guide-mode",
        ) { isCollapsed ->
        if (isCollapsed) {
            Row(
                Modifier
                    .yumiPanel(50.dp, strength = 1.1f)
                    .border(1.dp, c.hairline, RoundedCornerShape(50.dp))
                    .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GuideDragHandle(
                    onDrag = { dx, dy ->
                        offsetX += dx
                        offsetY += dy
                    },
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (done) c.accent else Color(0xFF35B98A)),
                )
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(
                        "引导 ${index + 1}/${guideSteps.size} · ${if (done) "已完成" else "待操作"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (done) c.accent else c.textDim,
                    )
                    Text(
                        step.title,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = c.text,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .liquidClickable(onClick = { collapsed = false }, pressedScale = 0.93f, glow = 0.06f, radius = 50.dp)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Text("展开", style = MaterialTheme.typography.labelMedium, color = c.accent)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .liquidClickable(onClick = onFinish, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                ) {
                    Text("跳过", style = MaterialTheme.typography.labelMedium, color = c.textDim)
                }
            }
        } else {
            Box(
                Modifier
                    .width(252.dp)
                    .yumiPanel(22.dp, strength = 1.12f)
                    .border(1.dp, c.hairline, RoundedCornerShape(22.dp)),
            ) {
                LiquidSheen(Modifier.matchParentSize(), 22.dp)
                Column(Modifier.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GuideDragHandle(
                            onDrag = { dx, dy ->
                                offsetX += dx
                                offsetY += dy
                            },
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "上手体验 · ${index + 1}/${guideSteps.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.accent,
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .liquidClickable(onClick = { collapsed = true }, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        ) {
                            Text("收起", style = MaterialTheme.typography.labelMedium, color = c.textDim)
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp, c.hairline, RoundedCornerShape(50))
                                .liquidClickable(onClick = onFinish, pressedScale = 0.93f, glow = 0.05f, radius = 50.dp)
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text("跳过全部", style = MaterialTheme.typography.labelSmall, color = c.textDim)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        step.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = c.text,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        step.body,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                        color = c.textDim,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (done) "✓ 已完成，可进入下一步" else step.hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (done) c.accent else c.textDim,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            guideSteps.indices.forEach { i ->
                                val dotWidth by animateDpAsState(
                                    if (i == index) 14.dp else 5.dp,
                                    spring(dampingRatio = 0.68f, stiffness = 480f),
                                    label = "guideDotWidth",
                                )
                                val dotColor by animateColorAsState(
                                    when {
                                        i == index -> c.accent
                                        guideSteps[i].action in actions -> c.accent.copy(alpha = 0.55f)
                                        else -> c.hairline
                                    },
                                    tween(200),
                                    label = "guideDotColor",
                                )
                                Box(
                                    Modifier
                                        .height(4.dp)
                                        .width(dotWidth)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(dotColor),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (index > 0) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .liquidClickable(onClick = { index--; collapsed = true }, pressedScale = 0.93f, glow = 0.04f, radius = 50.dp)
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                            ) {
                                Text("上一步", style = MaterialTheme.typography.labelSmall, color = c.textDim)
                            }
                            Spacer(Modifier.width(2.dp))
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (done) c.accent else c.hairline)
                                .liquidClickable(
                                    onClick = {
                                        if (done) {
                                            if (last) {
                                                onFinish()
                                            } else {
                                                index++
                                                collapsed = true
                                            }
                                        }
                                    },
                                    pressedScale = 0.94f,
                                    glow = if (done) 0.10f else 0.02f,
                                    radius = 50.dp,
                                )
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(
                                when {
                                    !done -> "先完成操作"
                                    last -> "完成"
                                    else -> "下一步"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (done) c.accentInk else c.textFaint,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun GuideDragHandle(onDrag: (Float, Float) -> Unit) {
    val c = yumiColors
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .padding(horizontal = 5.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("⋮⋮", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
    }
}
