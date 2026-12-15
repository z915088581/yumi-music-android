package yumi.music.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel

/**
 * 全局歌曲定位按钮：
 * - 点按：定位当前播放歌曲（各页面自己响应）
 * - 长按满 3 秒：弹出底栏样式预览选择
 * - 左上角小字：当前选中的底栏样式名
 */
@Composable
fun LocateOrb(
    styleLabel: String,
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
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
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
                        val up = withTimeoutOrNull(3000L) {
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
                contentDescription = "定位当前歌曲，长按 3 秒切换底栏样式",
                tint = c.accent,
                modifier = Modifier.size(21.dp),
            )
        }
        // 选中底栏样式后的边角文字
        Text(
            text = styleLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.sp,
                lineHeight = 9.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = c.accentInk,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 0.dp, top = 0.dp)
                .border(0.5.dp, c.hairline, RoundedCornerShape(5.dp))
                .background(c.accent, RoundedCornerShape(5.dp))
                .padding(horizontal = 3.dp, vertical = 1.dp),
        )
    }
}