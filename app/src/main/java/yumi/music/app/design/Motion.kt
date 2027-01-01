package yumi.music.app.design

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 触感动效（Motion）。
 *
 * 重要：所有视觉反馈都只在「确认是点击」之后播放，不再跟手指按下状态绑定。
 * 这样在列表里滑动时，手指压到的卡片不会先亮一下再被滚动取消——
 * 之前那种白色亮边/亮块就是按下态在滑动时被触发造成的。
 *
 * 按下 55ms 后展开虚线选框，松手收回；点击确认后再做 90ms 果冻下压 + 弹簧回弹。
 * 纯视觉，不依赖震动。
 */

val YumiBouncy = spring<Float>(dampingRatio = 0.62f, stiffness = 420f)
val YumiGentle = spring<Float>(dampingRatio = 0.86f, stiffness = 260f)
val YumiSnap = spring<Float>(dampingRatio = 0.9f, stiffness = 700f)

/** 系统是否关闭了动画。 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

@Composable
fun rememberPressSource(): MutableInteractionSource = remember { MutableInteractionSource() }

/**
 * 点击确认后的动效。
 * - 按住超过 48ms 才慢慢浮起玻璃高光与浅描边，快速滑动列表不会闪；
 * - 点击确认后 85ms 果冻回弹，并从按压点扩散一圈通透的玻璃涟漪；
 * - 所有动画值只在绘制层读取，不触发重组，也不创建逐帧子图层。
 *
 * @param pressedScale 兼容旧调用点，用 1 - 这个值推导下压深度，限制在 4%–10%。
 * @param glow 主题色/玻璃高光浓度；0 表示只保留基础通透反馈。
 */
@Composable
fun Modifier.pressScale(
    source: MutableInteractionSource,
    pressedScale: Float = 0.92f,
    glow: Float = 0.06f,
    radius: Dp = 22.dp,
    pulse: Int = 0,
    fillEnabled: Boolean = true,
): Modifier {
    val reduce = rememberReduceMotion()
    val c = yumiColors
    val pressed by source.collectIsPressedAsState()
    val depth = (1f - pressedScale).coerceIn(0.04f, 0.10f)
    val baseGlow = if (glow <= 0f) 0.05f else glow.coerceIn(0.05f, 0.16f)
    // 列表行只用较淡的玻璃反馈，避免长列表出现大片亮斑
    val strength = if (fillEnabled) 1f else 0.42f
    val showAmount = (baseGlow / 0.06f).coerceIn(0.7f, 1.6f) * strength

    val bounce = remember { Animatable(0f) }
    val hold = remember { Animatable(0f) }
    val ripple = remember { Animatable(0f) }
    var pressPoint by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(source) {
        source.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                pressPoint = interaction.pressPosition
            }
        }
    }

    // 只有真实点击才会触发；滑动列表不会增加 pulse
    LaunchedEffect(pulse) {
        if (pulse == 0 || reduce) return@LaunchedEffect
        bounce.snapTo(0f)
        ripple.snapTo(0f)
        launch {
            ripple.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
        }
        bounce.animateTo(1f, tween(85, easing = FastOutSlowInEasing))
        bounce.animateTo(
            targetValue = 0f,
            animationSpec = spring(dampingRatio = 0.34f, stiffness = 440f),
        )
    }

    LaunchedEffect(pressed) {
        if (reduce) {
            hold.snapTo(0f)
            return@LaunchedEffect
        }
        if (pressed) {
            // 滑动会在这几十毫秒内取消 pressed；按住才展开通透玻璃按压态
            delay(48)
            hold.animateTo(1f, tween(130, easing = FastOutSlowInEasing))
        } else {
            hold.animateTo(0f, tween(140, easing = LinearOutSlowInEasing))
        }
    }

    return this
        .graphicsLayer {
            val b = bounce.value
            val h = hold.value
            // 按压缩放 + 点击确认后的果冻回弹，只在点击时产生位移
            val pressedShrink = depth * h * 0.55f
            scaleX = 1f - pressedShrink - depth * b * 0.65f
            scaleY = 1f - depth * h * 0.42f - depth * b
            translationY = depth * b * 10.dp.toPx()
        }
        .drawWithContent {
            drawContent()
            if (reduce) return@drawWithContent
            val corner = CornerRadius(radius.toPx(), radius.toPx())

            // 按压态：通透玻璃填充 + 浅色描边，只在按住时出现
            val h = hold.value
            if (h > 0.001f) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.16f * h * showAmount),
                        0.55f to Color.White.copy(alpha = 0.035f * h * showAmount),
                        1f to if (c.isDark) {
                            c.accent.copy(alpha = 0.10f * h * showAmount)
                        } else {
                            Color.White.copy(alpha = 0.015f * h)
                        },
                    ),
                    size = size,
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = c.accent.copy(alpha = (if (c.isDark) 0.40f else 0.24f) * h * showAmount),
                    topLeft = Offset(0.5f, 0.5f),
                    size = Size((size.width - 1f).coerceAtLeast(0f), (size.height - 1f).coerceAtLeast(0f)),
                    cornerRadius = corner,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }

            // 点击确认后：从按压点扩散的玻璃涟漪
            val rp = ripple.value
            if (rp > 0.001f && rp < 0.999f) {
                val center = pressPoint ?: Offset(size.width / 2f, size.height / 2f)
                val maxRadius = kotlin.math.hypot(size.width.toDouble(), size.height.toDouble())
                    .toFloat()
                    .coerceAtLeast(1f) * 0.72f
                val currentRadius = maxRadius * (0.18f + 0.82f * rp)
                val fade = (1f - rp) * (1f - rp)
                val highlight = if (c.isDark) Color.White else c.accent
                val body = if (c.isDark) c.accent else Color.White
                val alpha = (0.24f + baseGlow * 1.5f) * fade * strength
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            highlight.copy(alpha = alpha.coerceIn(0f, 0.36f)),
                            body.copy(alpha = (alpha * 0.42f).coerceIn(0f, 0.18f)),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = currentRadius,
                    ),
                    size = size,
                    cornerRadius = corner,
                )
            }
        }
}

/** 点击确认后才播放反馈，滚动时零视觉变化。 */
@Composable
fun Modifier.liquidClickable(
    onClick: () -> Unit,
    source: MutableInteractionSource = rememberPressSource(),
    enabled: Boolean = true,
    pressedScale: Float = 0.92f,
    glow: Float = 0.06f,
    radius: Dp = 22.dp,
): Modifier {
    val pulse = remember { mutableStateOf(0) }
    return this
        .pressScale(
            source = source,
            pressedScale = if (enabled) pressedScale else 1f,
            glow = if (enabled) glow else 0f,
            radius = radius,
            pulse = pulse.value,
        )
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            onClick = {
                onClick()
                pulse.value++
            },
        )
}

/** 既能点又能长按的入口（如歌曲行）。滚动不闪；点击确认后只做很浅的回弹。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.liquidLongClickable(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    source: MutableInteractionSource = rememberPressSource(),
    pressedScale: Float = 0.97f,
    glow: Float = 0.04f,
    radius: Dp = 18.dp,
): Modifier {
    val pulse = remember { mutableStateOf(0) }
    return this
        .pressScale(
            source = source,
            pressedScale = pressedScale,
            glow = glow,
            radius = radius,
            pulse = pulse.value,
            fillEnabled = false,
        )
        .combinedClickable(
            interactionSource = source,
            indication = null,
            onClick = {
                onClick()
                pulse.value++
            },
            onLongClick = onLongClick,
        )
}
