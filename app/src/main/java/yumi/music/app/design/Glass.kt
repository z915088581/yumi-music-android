package yumi.music.app.design

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.draw.shadow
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
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.exposureAdjustment
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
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

    // 1) 底：只留一层几乎看不见的薄雾。
    //    真正让它像玻璃的是背后被 blur/lens 处理过的封面，不是这层白色。
    val topFill = if (dark) (if (clear) 0.010f else 0.040f) else (if (clear) 0.06f else 0.16f)
    val bottomFill = if (dark) (if (clear) 0.004f else 0.016f) else (if (clear) 0.025f else 0.07f)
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

    // 下缘极轻的暗侧，给白字一点底，不形成灰块
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(
                    alpha = (if (dark) (if (clear) 0.10f else 0.14f) else (if (clear) 0.03f else 0.06f)) * strength,
                ),
            ),
            startY = h * 0.55f,
            endY = h,
        ),
        cornerRadius = corner,
    )

    // 2) 环境色：只渗一点点，不能把封面盖住
    if (tint.alpha > 0f) {
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    tint.copy(alpha = (if (clear) 0.10f else 0.14f) * strength),
                    tint.copy(alpha = 0.04f * strength),
                    Color.Transparent,
                ),
                center = Offset(w * 0.88f, -h * 0.22f),
                radius = maxOf(w, h) * 1.0f,
            ),
            cornerRadius = corner,
        )
    }

    // 3) 镜面：只保留顶部一条很淡的亮带 + 左上一点柔光
    val bandH = (h * 0.09f).coerceIn(2f, 16f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(
                    alpha = (if (dark) (if (clear) 0.14f else 0.20f) else (if (clear) 0.30f else 0.38f)) * strength,
                ),
                Color.Transparent,
            ),
            startY = 0f,
            endY = bandH,
        ),
        cornerRadius = corner,
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = (if (dark) 0.08f else 0.18f) * strength),
                Color.Transparent,
            ),
            center = Offset(w * 0.08f, 0f),
            radius = maxOf(w, h) * 0.55f,
        ),
        cornerRadius = corner,
    )

    // 4) 色散：1px 的冷/暖细边，透明玻璃只剩这一丝彩边
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF6FE3FF).copy(alpha = (if (clear) 0.22f else 0.10f) * strength),
                Color.Transparent,
                Color(0xFFFFB98F).copy(alpha = (if (clear) 0.18f else 0.08f) * strength),
            ),
        ),
        cornerRadius = corner,
        style = Stroke(1.dp.toPx()),
    )

    // 5) 外沿亮边：上缘一道细高光，侧边几乎消失
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (if (dark) 0.55f else 0.78f) * strength),
                Color.White.copy(alpha = (if (dark) 0.08f else 0.22f) * strength),
                Color.White.copy(alpha = (if (dark) 0.18f else 0.42f) * strength),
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
 * 完整接入 Backdrop 1.0 管线：真实背景采样 → vibrancy 提亮增艳 → blur → lens 折射/色散，
 * 再叠加库提供的 Highlight / Shadow / InnerShadow，最后才是自绘的厚度与镜面细节。
 *
 * @param tint 环境色，通常传封面主色或强调色；不传则是中性玻璃
 * @param pressed 按压进度 0..1，按下时折射与色散会明显增强（液体被挤压的手感）
 * @param lift 是否需要投影，浮在内容之上的底栏 / 播放器传 true
 */
fun Modifier.liquidGlass(
    dark: Boolean,
    radius: Dp = 22.dp,
    strength: Float = 1f,
    tint: Color = Color.Transparent,
    pressed: Float = 0f,
    lift: Boolean = false,
): Modifier = composed {
    val style = LocalGlassStyle.current
    val clear = style == GlassStyle.Clear
    val backdrop = LocalGlassBackdrop.current
    val press = pressed.coerceIn(0f, 1f)
    this
        .clip(RoundedCornerShape(radius))
        .then(
            if (backdrop != null) {
                Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { RoundedCornerShape(radius) },
                    effects = {
                        // 提亮并增艳，避免玻璃后面的内容发灰
                        vibrancy()
                        exposureAdjustment(0.04f + 0.03f * press)
                        blur((if (clear) 3.5f else 6f).dp.toPx() * (1f + 0.35f * press))
                        lens(
                            refractionHeight = (if (clear) 26f else 20f).dp.toPx(),
                            refractionAmount = (if (clear) 34f else 26f).dp.toPx() *
                                strength * (0.7f + 0.8f * press),
                            depthEffect = true,
                            chromaticAberration = clear || press > 0.02f,
                        )
                    },
                    highlight = {
                        Highlight.Default.copy(alpha = (if (clear) 0.9f else 0.55f) * (0.8f + 0.2f * press))
                    },
                    shadow = if (lift) {
                        { Shadow(radius = 22.dp, alpha = 0.34f).copy(alpha = 0.34f) }
                    } else {
                        null
                    },
                    innerShadow = {
                        InnerShadow(radius = 16.dp, alpha = if (clear) 0.30f else 0.45f)
                    },
                    onDrawSurface = {
                        if (tint.alpha > 0f) {
                            drawRect(tint.copy(alpha = tint.alpha * (if (clear) 0.08f else 0.14f)))
                        }
                    },
                )
            } else {
                Modifier
            },
        )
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
            // 有真实折射时压低自绘填充，让背景透出来
            val paintStrength = strength * (if (backdrop != null) 0.72f else 1f)
            onDrawBehind {
                drawLiquidGlass(dark, r, paintStrength, tint, style)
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
    lift: Boolean = false,
): Modifier = composed {
    val glass = LocalGlassEnabled.current
    val c = yumiColors
    Modifier
        .shadow(
            elevation = 10.dp,
            shape = RoundedCornerShape(radius),
            clip = false,
            ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.10f else 0.06f),
            spotColor = Color.Black.copy(alpha = if (c.isDark) 0.16f else 0.10f),
        )
        .then(
            if (glass) {
                Modifier.liquidGlass(c.isDark, radius, strength, tint, lift = lift)
            } else {
                Modifier
                    .clip(RoundedCornerShape(radius))
                    .background(solid ?: c.raised)
            },
        )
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
    val pressed by source.collectIsPressedAsState()
    // 按压进度驱动折射强度：越按越「厚」，松手弹回
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 520f),
        label = "glassPress",
    )
    Modifier
        .liquidGlass(c.isDark, radius, strength, tint, pressed = press)
        .pressScale(
            source = source,
            pressedScale = pressedScale,
            glow = if (c.isDark) 0.12f else 0.20f,
            radius = radius,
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
