package yumi.music.app.design

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

/**
 * 氛围背景：暖炭底 + 两团极低饱和的光晕 + 手工颗粒。
 * 所有页面共用，保证「同一个房间」的空间感，而不是每页一张纯色卡片。
 *
 * 液态玻璃模式（[LocalGlassEnabled]）下切换成「被磨砂的景」：
 * Android 12+ 直接把当前封面放大、加饱和、重虚化后铺满整屏（iOS 玻璃后面也是一张被虚化的景），
 * 再压一层渐变遮罩保证文字对比；没有封面或系统低于 12 时退化为四团更浓的环境色。
 */
@Composable
fun AmbientBackdrop(
    modifier: Modifier = Modifier,
    glow: Boolean = true,
    coverSeed: String? = null,
    coverUrl: String? = null,
    wallpaperPath: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = yumiColors
    val glass = LocalGlassEnabled.current
    val style = LocalGlassStyle.current

    val backdrop = rememberLayerBackdrop()

    Box(modifier = modifier.background(c.background)) {
        Box(
            Modifier
                .matchParentSize()
                .layerBackdrop(backdrop),
        ) {
        if (!wallpaperPath.isNullOrBlank()) {
            // 用户自定义壁纸：铺满全屏，轻虚化后压一层可读性遮罩
            AsyncImage(
                model = File(wallpaperPath),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.08f
                        scaleY = 1.08f
                        alpha = if (c.isDark) 0.92f else 0.96f
                    }
                    .blur(6.dp),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            if (c.isDark) {
                                listOf(
                                    Color.Black.copy(alpha = 0.26f),
                                    Color.Black.copy(alpha = 0.52f),
                                )
                            } else {
                                listOf(
                                    Color.White.copy(alpha = 0.30f),
                                    Color.White.copy(alpha = 0.58f),
                                )
                            },
                        ),
                    ),
            )
        } else if (glass && !coverUrl.isNullOrBlank() && Build.VERSION.SDK_INT >= 31) {
            // 真实封面的虚化景：放大 1.25 倍避免模糊后边缘露底
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.colorMatrix(
                    ColorMatrix().apply { setToSaturation(1.6f) },
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.25f
                        scaleY = 1.25f
                        alpha = if (c.isDark) 0.62f else 0.52f
                    }
                    .blur(25.dp),
            )
            // 遮罩：深色压到能读字，浅色提亮到不脏
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        if (c.isDark) {
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.16f),
                                    Color.Black.copy(alpha = 0.44f),
                                ),
                            )
                        } else {
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.34f),
                                    Color.White.copy(alpha = 0.62f),
                                ),
                            )
                        },
                    ),
            )
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .let {
                        if (glass) {
                            if (style == GlassStyle.Clear) it.blur(12.dp) else it.blur(26.dp)
                        } else {
                            it
                        }
                    }
                    .drawWithCache {
                        val seedColor = coverSeed
                            ?.takeIf { it.isNotBlank() }
                            ?.let {
                                Color.hsv(
                                    hue = hueOf(it),
                                    saturation = if (c.isDark) 0.60f else 0.48f,
                                    value = if (c.isDark) 0.78f else 0.95f,
                                )
                            }
                            ?: c.accent

                        val topGlow = Brush.radialGradient(
                            colors = listOf(
                                c.accent.copy(alpha = if (c.isDark) 0.13f else 0.22f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.86f, size.height * 0.02f),
                            radius = size.minDimension * 1.05f,
                        )
                        val bottomGlow = Brush.radialGradient(
                            colors = listOf(
                                c.ember.copy(alpha = if (c.isDark) 0.10f else 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.04f, size.height * 0.96f),
                            radius = size.minDimension * 0.95f,
                        )

                        // 玻璃模式：更大、更饱和、位置更靠中间的几团环境光
                        val glassTop = Brush.radialGradient(
                            colors = listOf(
                                seedColor.copy(alpha = if (c.isDark) 0.52f else 0.55f),
                                seedColor.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.78f, size.height * 0.08f),
                            radius = size.minDimension * 1.15f,
                        )
                        val glassBottom = Brush.radialGradient(
                            colors = listOf(
                                c.ember.copy(alpha = if (c.isDark) 0.44f else 0.40f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.12f, size.height * 0.92f),
                            radius = size.minDimension * 1.0f,
                        )
                        val glassMid = Brush.radialGradient(
                            colors = listOf(
                                c.accent.copy(alpha = if (c.isDark) 0.23f else 0.26f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.28f, size.height * 0.42f),
                            radius = size.minDimension * 0.75f,
                        )

                        val grain = grainPoints(size.width.toInt(), size.height.toInt())
                        onDrawBehind {
                            if (glass) {
                                if (glow) {
                                    drawRect(glassTop)
                                    drawRect(glassBottom)
                                    drawRect(glassMid)
                                }
                                drawGrain(grain, if (c.isDark) 0.018f else 0.025f)
                            } else {
                                if (glow) {
                                    drawRect(topGlow)
                                    drawRect(bottomGlow)
                                }
                                drawGrain(grain, if (c.isDark) 0.035f else 0.05f)
                            }
                        }
                    },
            ) { }
        }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            content()
        }
    }
}

/** 用稳定哈希把封面字符串转成 0–360 的色相，同一首歌永远是同一个颜色。 */
private fun hueOf(seed: String): Float {
    var h = 0
    for (ch in seed) h = h * 31 + ch.code
    return (abs(h) % 360).toFloat()
}

private fun grainPoints(w: Int, h: Int): List<Offset> {
    if (w <= 0 || h <= 0) return emptyList()
    val rnd = Random(29)
    val count = ((w * h) / 5200).coerceIn(180, 1100)
    return List(count) {
        Offset(rnd.nextFloat() * w, rnd.nextFloat() * h)
    }
}

private fun DrawScope.drawGrain(points: List<Offset>, alpha: Float) {
    val ink = Color.White.copy(alpha = alpha)
    points.forEach { p ->
        drawCircle(ink, radius = 0.9f, center = p)
    }
}

/** 在封面之上叠一层细颗粒，避免大色块显得像塑料。 */
fun Modifier.grainOverlay(alpha: Float = 0.05f): Modifier = drawWithCache {
    val rnd = Random(7)
    val pts = List(((size.width * size.height) / 4200).toInt().coerceIn(120, 900)) {
        Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height)
    }
    onDrawBehind {
        val color = Color.White.copy(alpha = alpha)
        pts.forEach { drawCircle(color, 0.8f, it) }
    }
}

/** 自适应外壳用：暗色状态栏图标切换。 */
fun Color.isLightSurface(): Boolean = luminance() > 0.55f
