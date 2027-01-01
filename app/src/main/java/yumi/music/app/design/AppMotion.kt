package yumi.music.app.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/**
 * 全局统一的弹窗容器。
 *
 * 原生日志 Dialog 没有任何出入场过渡，点开就硬弹出来。这里统一包一层弹簧缩放 + 淡入 +
 * 轻微上浮，全软件的登录/注册/资料/创建歌单/确认框/底栏选择等都复用同一套手感。
 * 全屏遮罩型弹窗（usePlatformDefaultWidth = false）传 fullscreen = true，只做淡入，避免整屏黑底缩放露边。
 */
@Composable
fun YumiDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    fullscreen: Boolean = false,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        val reduce = rememberReduceMotion()
        val anim = remember { Animatable(if (reduce || fullscreen) 1f else 0f) }
        LaunchedEffect(Unit) {
            if (anim.value < 1f) {
                anim.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 360f))
            }
        }
        androidx.compose.foundation.layout.Box(
            Modifier.graphicsLayer {
                val p = anim.value
                alpha = p.coerceIn(0f, 1f)
                if (!fullscreen) {
                    val s = 0.88f + 0.12f * p
                    scaleX = s
                    scaleY = s
                    translationY = (1f - p.coerceIn(0f, 1f)) * 22.dp.toPx()
                }
            },
        ) {
            content()
        }
    }
}

/**
 * 页面/卡片入场：淡入 + 轻微上浮 + 极浅的回弹，index 用于错峰。
 * 只在首次进入组合时播放一次；系统关闭动画时直接显示最终状态。
 */
@Composable
fun Modifier.revealOnEnter(
    index: Int = 0,
    offsetY: Dp = 16.dp,
    delayStepMs: Long = 42L,
    initialScale: Float = 1f,
): Modifier {
    val reduce = rememberReduceMotion()
    val anim = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (anim.value < 1f) {
            if (index > 0) delay(index.coerceAtMost(8) * delayStepMs)
            anim.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 280f))
        }
    }
    return this.graphicsLayer {
        val p = anim.value.coerceIn(0f, 1f)
        alpha = p
        translationY = (1f - p) * offsetY.toPx()
        if (initialScale != 1f) {
            val s = initialScale + (1f - initialScale) * p
            scaleX = s
            scaleY = s
        }
    }
}

/** 骨架屏流光：沿水平方向循环扫过高光，系统关闭动画时保持静态。 */
@Composable
fun Modifier.shimmer(alpha: Float = 0.10f): Modifier {
    val reduce = rememberReduceMotion()
    if (reduce) return this
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -1.2f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerShift",
    )
    return this.drawWithContent {
        drawContent()
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val start = shift * w
        drawRect(
            Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = alpha),
                    Color.Transparent,
                ),
                start = Offset(start - w * 0.35f, 0f),
                end = Offset(start + w * 0.35f, h),
            ),
        )
    }
}
