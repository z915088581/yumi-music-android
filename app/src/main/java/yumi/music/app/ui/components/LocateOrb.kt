package yumi.music.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel

/**
 * 全局歌曲定位按钮：
 * - 点按：定位当前播放歌曲（各页面自己响应）
 * - 长按满 1.5 秒：弹出底栏样式预览选择
 * - 按钮本体只保留纯图标，不显示任何边角文字
 */
@Composable
fun LocateOrb(
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = yumiColors
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 800f),
        label = "locateOrbScale",
    )
    // 长按切换底栏样式时，在按钮外圈走一圈通透进度环：按住 1.5 秒满圈即触发
    val hold = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) tween(1500, easing = LinearEasing) else tween(140),
        label = "locateHoldProgress",
    )
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawBehind {
                val p = hold.value.coerceIn(0f, 1f)
                if (p <= 0.001f) return@drawBehind
                val stroke = 2.dp.toPx()
                val radius = size.minDimension / 2f - 1.dp.toPx()
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                drawCircle(
                    color = c.hairline.copy(alpha = 0.55f),
                    radius = radius,
                    style = Stroke(width = stroke),
                )
                drawArc(
                    color = c.accent.copy(alpha = 0.16f),
                    startAngle = -90f,
                    sweepAngle = 360f * p,
                    useCenter = false,
                    style = Stroke(width = stroke * 2.6f, cap = StrokeCap.Round),
                    topLeft = topLeft,
                    size = arcSize,
                )
                drawArc(
                    color = c.accent,
                    startAngle = -90f,
                    sweepAngle = 360f * p,
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                    topLeft = topLeft,
                    size = arcSize,
                )
            },
    ) {
        Box(
            Modifier
                .size(48.dp)
                .yumiPanel(24.dp, solid = c.surface.copy(alpha = 0.90f))
                .border(0.7.dp, c.hairline, CircleShape)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        var cancelled = false
                        val up = withTimeoutOrNull(1500L) {
                            val r = waitForUpOrCancellation()
                            if (r == null) cancelled = true
                            r
                        }
                        pressed = false
                        if (up == null && !cancelled) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongPress()
                        } else if (up != null) {
                            onClick()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.MyLocation,
                contentDescription = "定位当前歌曲，长按 1.5 秒切换底栏样式",
                tint = c.accent,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}