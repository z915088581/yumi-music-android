package yumi.music.app.design

import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 触感动效（Motion）。
 *
 * 液态玻璃是「材质」，这里是「手感」：按下时整个控件轻微内缩 + 玻璃表面泛白，
 * 松开用弹簧回弹（阻尼 0.62，带一点点过冲），而不是 Material 的水波纹。
 * 波浪扩散和玻璃材质放在一起会很塑料，所以全局关掉 indication。
 *
 * 系统设置「动画时长 0」（开发者选项 / 无障碍）时自动退化为无动画，
 * `animator_duration_scale == 0` 会直接返回静态状态。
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
 * 按压缩放 + 玻璃泛光。
 *
 * @param glow 按下时叠加的白色高光浓度；实色控件传 0.05 左右，玻璃面板 0.10–0.14。
 * @param radius 高光圆角，和控件本身的圆角保持一致。
 */
@Composable
fun Modifier.pressScale(
    source: MutableInteractionSource,
    pressedScale: Float = 0.965f,
    glow: Float = 0f,
    radius: Dp = 22.dp,
): Modifier {
    val reduce = rememberReduceMotion()
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduce) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pressScale",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (pressed && !reduce) glow else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "pressGlow",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (glowAlpha > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = glowAlpha),
                    cornerRadius = CornerRadius(radius.toPx(), radius.toPx()),
                )
            }
        }
}

/** 带弹簧反馈的点击，无 Material 涟漪，更接近 iOS / 原生车机的手感。 */
@Composable
fun Modifier.liquidClickable(
    onClick: () -> Unit,
    source: MutableInteractionSource = rememberPressSource(),
    enabled: Boolean = true,
    pressedScale: Float = 0.965f,
    glow: Float = 0.06f,
    radius: Dp = 22.dp,
): Modifier = this
    .pressScale(source, if (enabled) pressedScale else 1f, if (enabled) glow else 0f, radius)
    .clickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )

/** 既能点又能长按的入口（如歌曲行）用这个，长按弹操作面板。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.liquidLongClickable(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    source: MutableInteractionSource = rememberPressSource(),
    pressedScale: Float = 0.97f,
    glow: Float = 0.06f,
    radius: Dp = 18.dp,
): Modifier = this
    .pressScale(source, pressedScale, glow, radius)
    .combinedClickable(
        interactionSource = source,
        indication = null,
        onClick = onClick,
        onLongClick = onLongClick,
    )

/**
 * 跟手高光：按下时光点跟着手指走，而不是整块均匀泛白。
 * 这是参考 AndroidLiquidGlass 的 InteractiveHighlight 做的轻量版：
 * 只观察指针事件、不消费，因此可以叠在任意 clickable / 长按手势之上。
 */
@Composable
fun Modifier.liquidTouchGlow(
    glow: Float = 0.12f,
    radius: Dp = 36.dp,
): Modifier {
    val reduce = rememberReduceMotion()
    var point by remember { mutableStateOf(Offset.Zero) }
    var active by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        targetValue = if (active && !reduce) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "touchGlow",
    )
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.pressed) {
                        point = change.position
                        active = true
                    } else {
                        active = false
                    }
                }
            }
        }
        .drawWithContent {
            drawContent()
            if (progress <= 0.01f) return@drawWithContent
            val r = radius.toPx()
            val center = Offset(
                point.x.coerceIn(0f, size.width),
                point.y.coerceIn(0f, size.height),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = glow * progress),
                        Color.White.copy(alpha = glow * 0.25f * progress),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
                blendMode = BlendMode.Plus,
            )
        }
}
