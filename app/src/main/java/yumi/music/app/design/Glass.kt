package yumi.music.app.design

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/**
 * 液态玻璃主题（Liquid Glass）。
 *
 * 与普通「半透明白卡片」的区别在四件事，缺一件就会退回塑料感：
 * 1. **厚度**：外侧 1px 亮边 + 内侧 1px 暗边，下缘再加一层内阴影，玻璃才有实体厚度；
 * 2. **折射**：上缘偏冷、下缘偏暖的色散描边（各 3% 不透明度），模拟白光穿过玻璃的分离；
 * 3. **镜面**：左上角一团柔和的高光 + 顶部一条窄亮带，方向恒定，全应用共享同一束光；
 * 4. **环境色**：面板从封面 / 强调色里吸一点颜色，玻璃后面才有「景」，不是纯灰片。
 *
 * 真背景模糊依赖 Android 12（API 31）的 RenderEffect，由 [AmbientBackdrop] 承担；
 * Android 10/11 上退化为更浓的环境色晕染，观感接近但更省电。
 */

val LocalGlassEnabled = staticCompositionLocalOf { false }

/** 玻璃的两档质感：通透（清玻璃，强镜面/色散）与磨砂（雾面，重填充/颗粒）。 */
enum class GlassStyle(val label: String, val desc: String) {
    Frosted("磨砂", "雾面玻璃，重填充 + 密颗粒，车机强光下更耐看"),
    Clear("通透", "清玻璃，弱填充 + 强镜面与色散，更接近 iOS 26"),
}

val LocalGlassStyle = staticCompositionLocalOf { GlassStyle.Frosted }

/**
 * 把封面字符串转成玻璃的环境色：同一首歌永远得到同一个色相，
 * 切歌时面板颜色跟着换，玻璃后面始终「有景」。
 */
fun seedTint(seed: String?, dark: Boolean): Color {
    if (seed.isNullOrBlank()) return Color.Transparent
    var h = 0
    for (ch in seed) h = h * 31 + ch.code
    val hue = (kotlin.math.abs(h) % 360).toFloat()
    return Color.hsv(
        hue = hue,
        saturation = if (dark) 0.55f else 0.45f,
        value = if (dark) 0.85f else 0.95f,
    ).copy(alpha = if (dark) 0.6f else 0.7f)
}

/** 玻璃面板的基础绘制：调用前已按圆角裁切，这里只负责材质。 */
private fun DrawScope.drawLiquidGlass(
    dark: Boolean,
    radius: Float,
    strength: Float,
    tint: Color,
    style: GlassStyle,
) {
    val clear = style == GlassStyle.Clear
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val corner = CornerRadius(radius, radius)

    // 1) 底：通透更清澈，磨砂更奶白
    val topFill = if (dark) (if (clear) 0.075f else 0.22f) else (if (clear) 0.38f else 0.80f)
    val bottomFill = if (dark) (if (clear) 0.020f else 0.07f) else (if (clear) 0.14f else 0.52f)
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = topFill * strength),
                Color.White.copy(alpha = bottomFill * strength),
            ),
            start = Offset(0f, 0f),
            end = Offset(w * 0.72f, h),
        ),
        cornerRadius = corner,
    )

    // 下缘暗侧：玻璃的厚度
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(
                    alpha = (if (dark) (if (clear) 0.16f else 0.30f) else (if (clear) 0.05f else 0.12f)) * strength,
                ),
            ),
            startY = h * 0.52f,
            endY = h,
        ),
        cornerRadius = corner,
    )

    // 2) 环境色：比之前更浓，封面颜色要真的透进来
    if (tint.alpha > 0f) {
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    tint.copy(alpha = (if (clear) 0.38f else 0.30f) * strength),
                    tint.copy(alpha = 0.10f * strength),
                    Color.Transparent,
                ),
                center = Offset(w * 0.88f, -h * 0.22f),
                radius = maxOf(w, h) * 1.0f,
            ),
            cornerRadius = corner,
        )
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    tint.copy(alpha = 0.18f * strength),
                    Color.Transparent,
                ),
                center = Offset(w * 0.05f, h * 1.10f),
                radius = maxOf(w, h) * 0.85f,
            ),
            cornerRadius = corner,
        )
    }

    // 3) 镜面：左上柔光，通透档拉满
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(
                    alpha = (if (dark) (if (clear) 0.44f else 0.30f) else (if (clear) 0.74f else 0.66f)) * strength,
                ),
                Color.White.copy(alpha = (if (dark) 0.06f else 0.16f) * strength),
                Color.Transparent,
            ),
            center = Offset(w * 0.10f, 0f),
            radius = maxOf(w, h) * 0.70f,
        ),
        cornerRadius = corner,
    )

    // 顶部亮带（3dp 左右）
    val bandH = (h * 0.10f).coerceIn(2f, 18f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(
                    alpha = (if (dark) (if (clear) 0.32f else 0.26f) else (if (clear) 0.62f else 0.56f)) * strength,
                ),
                Color.Transparent,
            ),
            startY = 0f,
            endY = bandH,
        ),
        cornerRadius = corner,
    )

    // 4) 色散：上冷下暖，通透档明显
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF6FE3FF).copy(alpha = (if (clear) 0.30f else 0.08f) * strength),
                Color.Transparent,
                Color(0xFFFFB98F).copy(alpha = (if (clear) 0.24f else 0.07f) * strength),
            ),
        ),
        cornerRadius = corner,
        style = Stroke(1.5f),
    )

    // 5) 透镜带：内圈 4.5–6.5dp 的折射过渡，玻璃边缘「有厚度」的关键
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (if (dark) 0.26f else 0.48f) * strength),
                Color.Transparent,
                Color.Black.copy(alpha = (if (dark) 0.22f else 0.09f) * strength),
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h),
        ),
        topLeft = Offset(1.5f, 1.5f),
        size = Size((w - 3f).coerceAtLeast(1f), (h - 3f).coerceAtLeast(1f)),
        cornerRadius = CornerRadius((radius - 1.5f).coerceAtLeast(0f)),
        style = Stroke(if (clear) 4.5f else 6.5f),
    )

    // 底部反射边：下沿也有一道亮，玻璃才像被环境光包住
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = (if (dark) 0.18f else 0.38f) * strength),
            ),
            startY = h * 0.84f,
            endY = h,
        ),
        cornerRadius = corner,
        style = Stroke(2.5f),
    )

    // 6) 外沿亮边
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (if (dark) 0.75f else 0.96f) * strength),
                Color.White.copy(alpha = (if (dark) 0.14f else 0.35f) * strength),
                Color.White.copy(alpha = (if (dark) 0.44f else 0.74f) * strength),
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h),
        ),
        cornerRadius = corner,
        style = Stroke(1.dp.toPx()),
    )
}

/**
 * 玻璃材质修饰符。会自动按 [radius] 裁切，直接套在容器上即可。
 *
 * @param tint 环境色，通常传封面主色或强调色；不传则是中性玻璃。
 */
fun Modifier.liquidGlass(
    dark: Boolean,
    radius: Dp = 22.dp,
    strength: Float = 1f,
    tint: Color = Color.Transparent,
): Modifier = composed {
    val style = LocalGlassStyle.current
    val clear = style == GlassStyle.Clear
    this
        .clip(RoundedCornerShape(radius))
        .drawWithCache {
            val r = radius.toPx()
            // 磨砂颗粒：通透档也留一点，但更稀更淡，避免变成纯塑料光面
            val rnd = Random(11)
            val divisor = if (clear) 9000f else 3200f
            val maxCount = if (clear) 260 else 700
            val count = ((size.width * size.height) / divisor).toInt().coerceIn(40, maxCount)
            val frost = List(count) {
                Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height)
            }
            onDrawBehind {
                drawLiquidGlass(dark, r, strength, tint, style)
                val dot = Color.White.copy(
                    alpha = (if (dark) (if (clear) 0.022f else 0.050f) else (if (clear) 0.030f else 0.070f)),
                )
                frost.forEach { drawCircle(dot, radius = 0.8f, center = it) }
            }
        }
}

/**
 * 面板的统一入口：玻璃开着就是液态玻璃，关着就是原来那块实色面板。
 * 页面里凡是「一张卡片 / 一条工具栏 / 一块底栏」都应该走这里，两套主题才不会割裂。
 */
fun Modifier.yumiPanel(
    radius: Dp,
    strength: Float = 1f,
    tint: Color = Color.Transparent,
    solid: Color? = null,
): Modifier = composed {
    val glass = LocalGlassEnabled.current
    val c = yumiColors
    if (glass) {
        Modifier.liquidGlass(c.isDark, radius, strength, tint)
    } else {
        Modifier
            .clip(RoundedCornerShape(radius))
            .background(solid ?: c.raised)
    }
}

/**
 * 玻璃 + 弹簧点击的手感组合：按下内缩、表面泛白，松开回弹。
 * 页面里的玻璃按钮 / 卡片直接用它，就不需要再单独写 clickable。
 */
@Composable
fun Modifier.glassClickable(
    onClick: () -> Unit,
    radius: Dp,
    tint: Color = Color.Transparent,
    strength: Float = 1f,
    pressedScale: Float = 0.97f,
): Modifier = composed {
    val c = yumiColors
    val source = rememberPressSource()
    Modifier
        .liquidGlass(c.isDark, radius, strength, tint)
        .pressScale(
            source = source,
            pressedScale = pressedScale,
            glow = if (c.isDark) 0.12f else 0.20f,
            radius = radius,
        )
        .liquidTouchGlow(
            glow = if (c.isDark) 0.14f else 0.22f,
            radius = radius * 1.6f,
        )
        .clickable(
            interactionSource = source,
            indication = null,
            onClick = onClick,
        )
}

/**
 * 流动光带：一条很淡的斜向高光缓慢扫过面板，只有玻璃模式时才绘制。
 * 周期偏长（7.2s）且透明度低，避免变成廉价的「闪光贴纸」。
 */
@Composable
fun LiquidSheen(
    modifier: Modifier = Modifier,
    radius: Dp = 22.dp,
    strength: Float = 1f,
) {
    if (!LocalGlassEnabled.current) return
    if (LocalGlassStyle.current != GlassStyle.Clear) return
    val c = yumiColors
    val transition = rememberInfiniteTransition(label = "liquid-sheen")
    val progress by transition.animateFloat(
        initialValue = -0.45f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "liquid-sheen-progress",
    )
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .drawWithContent {
                drawContent()
                if (size.width <= 0f || size.height <= 0f) return@drawWithContent
                val bandWidth = size.width * 0.42f
                val x = progress * (size.width + bandWidth) - bandWidth
                val brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = (if (c.isDark) 0.10f else 0.30f) * strength),
                        Color.Transparent,
                    ),
                    start = Offset(x, -size.height * 0.2f),
                    end = Offset(x + bandWidth, size.height * 1.2f),
                )
                val path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = size.width,
                            bottom = size.height,
                            cornerRadius = CornerRadius(radius.toPx(), radius.toPx()),
                        ),
                    )
                }
                clipPath(path) { drawRect(brush) }
            },
    )
}

/**
 * 玻璃容器：把「裁切 + 材质 + 可选光带」打包，页面里直接包内容。
 */
@Composable
fun LiquidGlass(
    modifier: Modifier = Modifier,
    radius: Dp = 22.dp,
    strength: Float = 1f,
    tint: Color = Color.Transparent,
    animated: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = yumiColors
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .then(
                if (LocalGlassEnabled.current) {
                    Modifier.liquidGlass(c.isDark, radius, strength, tint)
                } else {
                    Modifier.background(c.raised)
                },
            ),
    ) {
        if (animated) LiquidSheen(Modifier.fillMaxSize(), radius, strength)
        content()
    }
}
