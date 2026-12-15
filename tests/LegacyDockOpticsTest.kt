package yumi.music.app.design

/**
 * kotlinc app/src/main/java/yumi/music/app/design/LegacyDockOptics.kt tests/LegacyDockOpticsTest.kt -include-runtime -d /tmp/optics.jar
 * java -jar /tmp/optics.jar [--benchmark]
 */
fun main(args: Array<String>) {
    val width = 320
    val height = 56
    val lens = LegacyDockOptics(width, height)
    val source = IntArray(width * height)
    val output = IntArray(source.size)

    // 移动红蓝分界线。中部保持原位，上下边缘向外弯，第二帧必须跟着内容走。
    fun edge(y: Int) = (0 until width).first { x -> (output[y * width + x] and 255) >= 128 }
    fun moveBoundary(x: Int): Int {
        for (i in source.indices) {
            source[i] = if (i % width < x) 0xffff0000.toInt() else 0xff0000ff.toInt()
        }
        lens.render(source, output)
        check(output.all { it ushr 24 == 255 })
        check(edge(height / 2) == x)
        check(edge(1) == edge(height - 2))
        check(edge(1) < edge(8) && edge(8) < x)
        return edge(1)
    }
    val first = moveBoundary(80)
    val original = output.copyOf()
    val second = moveBoundary(110)
    check(first in 67..69 && second in 98..100)
    check(moveBoundary(80) == first && output.contentEquals(original))

    // (80,1) 折射到约 (91.242,16.597)。让 RGB 分别编码 x、y 和 x*y 权重。
    source.fill(0xff000000.toInt())
    source[16 * width + 92] = 0xffff0000.toInt()
    source[17 * width + 91] = 0xff00ff00.toInt()
    source[17 * width + 92] = 0xffffffff.toInt()
    lens.render(source, output)
    val sample = output[width + 80]
    check(sample ushr 24 == 255)
    check((sample ushr 16 and 255) in 60..63)
    check((sample ushr 8 and 255) in 150..153)
    check((sample and 255) in 35..38)

    // 不同留边不改变坐标；奇数尺寸、极小尺寸、透明色和预乘色不越界/串通道。
    for (w in listOf(1, 2, 53, 241)) for (h in listOf(1, 2, 49, 56)) {
        val unpadded = LegacyDockOptics(w, h)
        val padded = LegacyDockOptics(w, h, 3)
        val input = IntArray(w * h) { (it * 0x10659) or 0xff000000.toInt() }
        val marginInput = IntArray((w + 6) * (h + 6))
        for (y in 0 until h) input.copyInto(marginInput, (y + 3) * (w + 6) + 3, y * w, y * w + w)
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        unpadded.render(input, a)
        padded.render(marginInput, b)
        check(a.contentEquals(b) && b.all { it ushr 24 == 255 })
        for (color in listOf(0, 0x80450735.toInt(), 0xff38bb00.toInt())) {
            input.fill(color)
            unpadded.render(input, a)
            check(a.all { it == color })
        }
    }
    check(runCatching { lens.render(source, source) }.isFailure)
    check(runCatching { lens.render(IntArray(1), output) }.isFailure)
    check(runCatching { LegacyDockOptics(Int.MAX_VALUE, 2) }.isFailure)
    println("LegacyDockOpticsTest passed: center 80 -> 110, rim $first -> $second")

    // 仅测当前 JVM 上复用映射表的采样时间，不含界面抓取、贴图或合成，不代表设备帧率。
    if ("--benchmark" in args) {
        for (i in source.indices) source[i] = (i * 0x10659) or 0xff000000.toInt()
        repeat(100) { lens.render(source, output) }
        val times = LongArray(500)
        for (frame in times.indices) {
            source[frame] = source[frame] xor 0xffffff
            val start = System.nanoTime()
            lens.render(source, output)
            times[frame] = System.nanoTime() - start
        }
        times.sort()
        println("Sampler only: p50=${times[250] / 1000}us p95=${times[475] / 1000}us hash=${output.contentHashCode()}")
    }
}
