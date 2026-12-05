package yumi.music.app.ui.components

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import yumi.music.app.design.LocalGlassEnabled
import yumi.music.app.design.YumiBouncy
import yumi.music.app.design.liquidGlass
import yumi.music.app.design.rememberPressSource
import yumi.music.app.design.yumiColors
import kotlin.math.roundToInt

/**
 * 液态开关：玻璃轨道 + 弹簧滑块，按压时折射增强。
 * 对应 Backdrop Catalog 的 LiquidToggle。
 */
@Composable
fun LiquidToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    val source = rememberPressSource()
    val pressed by source.collectIsPressedAsState()
    val press = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "togglePress",
    )
    val offset by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (checked) 22.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 480f),
        label = "toggleThumb",
    )
    Box(
        modifier
            .size(width = 48.dp, height = 30.dp)
            .clip(RoundedCornerShape(50))
            .then(
                if (glass) {
                    Modifier.liquidGlass(
                        dark = c.isDark,
                        radius = 15.dp,
                        tint = if (checked) c.accent else c.textFaint,
                        pressed = press.value,
                        lift = true,
                    )
                } else {
                    Modifier.background(if (checked) c.accent else c.hairline)
                },
            )
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
            ) { onCheckedChange(!checked) },
    ) {
        Box(
            Modifier
                .offset(x = offset, y = 4.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (checked) c.background else c.surface),
        )
    }
}

/**
 * 液态滑杆：胶囊轨道 + 玻璃滑块，拖动时折射随按压增强。
 * 对应 Backdrop Catalog 的 LiquidSlider。
 */
@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    val fraction = value.coerceIn(0f, 1f)
    var dragging = remember { false }
    var trackWidth = remember { 0f }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .onSizeChanged { trackWidth = it.width.toFloat() }
            .pointerInput(trackWidth, enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { position ->
                    if (trackWidth > 0f) {
                        onValueChange((position.x / trackWidth).coerceIn(0f, 1f))
                        onValueChangeFinished()
                    }
                }
            }
            .pointerInput(trackWidth, enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                    },
                    onDragEnd = {
                        dragging = false
                        onValueChangeFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        onValueChangeFinished()
                    },
                ) { change, _ ->
                    change.consume()
                    if (trackWidth > 0f) {
                        onValueChange((change.position.x / trackWidth).coerceIn(0f, 1f))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val thumbSize = 22.dp
        val thumbOffset = (maxWidth - thumbSize) * fraction
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(c.hairline),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(c.accent),
            )
        }
        Box(
            Modifier
                .offset { IntOffset(thumbOffset.toPx().roundToInt(), 0) }
                .size(thumbSize)
                .then(
                    if (glass) {
                        Modifier.liquidGlass(
                            dark = c.isDark,
                            radius = 11.dp,
                            tint = c.accent,
                            pressed = if (dragging) 0.6f else 0f,
                            lift = true,
                        )
                    } else {
                        Modifier
                            .clip(CircleShape)
                            .background(c.accent)
                    },
                ),
        )
    }
}
