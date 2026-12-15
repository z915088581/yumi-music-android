package yumi.music.app.design

import kotlin.math.sqrt

/**
 * 旧系统的 Dock 胶囊透镜。只在尺寸变化时计算采样表；内容更新时才由调用方传入新一帧。
 * 输入是四边各留 [margin] 像素的 ARGB，输出不含留边，胶囊裁剪和高光交给界面层。
 * 先把背景合成到不透明底色上再 getPixels；若有透明度，输入输出都必须是预乘色。
 */
internal class LegacyDockOptics(
    val width: Int,
    val height: Int,
    val margin: Int = 0,
) {
    private val stride: Int
    private val sourceSize: Int
    private val offsets: IntArray
    private val weights: ShortArray

    init {
        require(width > 0 && height > 0 && margin >= 0)
        require(width + 2L * margin <= Int.MAX_VALUE / (height + 2L * margin))
        stride = width + 2 * margin
        sourceSize = stride * (height + 2 * margin)
        offsets = IntArray(width * height)
        weights = ShortArray(offsets.size)

        // 对齐 clearDockSurface 的 56dp 基准，按采样尺寸缩放。与高版本一样向内取样，
        // 但只做一次双线性采样，不做七次色散。仅在对照测试副本中把 amount 改成 0.0 即为原图。
        val radius = minOf(width, height) * 0.5
        val band = radius * (26.0 / 28.0)
        val amount = radius * (34.0 * 0.85 / 28.0)
        val spineX = width * 0.5 - radius
        val spineY = height * 0.5 - radius
        for (y in 0 until height) {
            val cy = y + 0.5 - height * 0.5
            val dy = cy - cy.coerceIn(-spineY, spineY)
            for (x in 0 until width) {
                val cx = x + 0.5 - width * 0.5
                val dx = cx - cx.coerceIn(-spineX, spineX)
                // 到胶囊中轴线段的距离减去半径即为有符号距离。中心区域保留原像素。
                val distance = sqrt(dx * dx + dy * dy)
                val depth = (radius - distance).coerceAtLeast(0.0)
                var sx = (x + margin).toDouble()
                var sy = (y + margin).toDouble()
                if (depth < band) {
                    // 沿边缘法线和径向的角平分线折射，越靠近边缘位移越大。
                    val radial = sqrt(cx * cx + cy * cy)
                    val nx = dx / distance + cx / radial
                    val ny = dy / distance + cy / radial
                    val t = 1.0 - depth / band
                    val scale = amount * (1.0 - sqrt(1.0 - t * t)) / sqrt(nx * nx + ny * ny)
                    sx -= scale * nx
                    sy -= scale * ny
                }

                // 每像素缓存一个左上角索引和两个 8 位小数。边界处相应权重为零，不读邻行/列。
                val u = sx.coerceIn(0.0, stride - 1.0)
                val v = sy.coerceIn(0.0, height + 2 * margin - 1.0)
                val i = y * width + x
                offsets[i] = v.toInt() * stride + u.toInt()
                val fx = ((u - u.toInt()) * 256).toInt()
                val fy = ((v - v.toInt()) * 256).toInt()
                weights[i] = (fx or (fy shl 8)).toShort()
            }
        }
    }

    fun render(source: IntArray, output: IntArray) {
        require(source !== output && source.size >= sourceSize && output.size >= offsets.size)
        for (i in offsets.indices) {
            val index = offsets[i]
            val packed = weights[i].toInt()
            val fx = packed and 255
            val fy = (packed ushr 8) and 255
            val top = if (fx == 0) source[index] else mix(source[index], source[index + 1], fx)
            if (fy == 0) {
                output[i] = top
            } else {
                val next = index + stride
                val bottom = if (fx == 0) source[next] else mix(source[next], source[next + 1], fx)
                output[i] = mix(top, bottom, fy)
            }
        }
    }

    // 分别对 RB、AG 两组通道并行插值；每个通道的乘积之和加舍入偏移不超过 16 位。
    private fun mix(a: Int, b: Int, weight: Int): Int {
        val mask = 0x00ff00ff
        val inverse = 256 - weight
        val rb = (a and mask) * inverse + (b and mask) * weight + 0x00800080
        val ag = ((a ushr 8) and mask) * inverse + ((b ushr 8) and mask) * weight + 0x00800080
        return ((rb ushr 8) and mask) or (ag and (mask shl 8))
    }
}
