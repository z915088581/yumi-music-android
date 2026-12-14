package yumi.music.app

/**
 * kotlinc app/src/main/java/yumi/music/app/WindowLayout.kt tests/WindowLayoutTest.kt -include-runtime -d /tmp/layout.jar
 * java -jar /tmp/layout.jar
 */
fun main() {
    // 视觉缩放跨越 720dp 时，横屏不能从侧栏反跳到底栏。
    check(!windowLayout(699f, 540f).useRail)
    for (w in listOf(700f, 719f, 720f, 721f, 722f, 840f, 960f, 1280f)) {
        val layout = windowLayout(w, 540f)
        check(layout.useRail && layout.splitPlayer) { "landscape $w: $layout" }
        val portrait = windowLayout(w, w + 100f)
        check(!portrait.useRail && !portrait.splitPlayer) { "portrait $w: $portrait" }
    }
    check(windowLayout(719f, 540f).uiScale == 1f)
    check(windowLayout(720f, 540f).uiScale == 1.03f)
    check(!windowLayout(840f, 840f).useRail)
    check(!windowLayout(1280f, 1300f, verticalInsets = 72f).useRail)
    check(!windowLayout(740f, 520f, horizontalInsets = 48f).useRail)
    check(windowLayout(748f, 520f, horizontalInsets = 48f).useRail)

    // 矮横屏隐藏装饰，保留左右分区；窄横屏单独给播放页分栏。
    val short = windowLayout(800f, 360f, horizontalInsets = 48f, verticalInsets = 24f)
    check(short.useRail && short.compactRail && short.splitPlayer && short.uiScale == 1f)
    check(!windowLayout(800f, 420f).compactRail)
    check(windowLayout(800f, 240f).useRail)
    check(!windowLayout(800f, 239f).useRail)
    val narrow = windowLayout(500f, 320f)
    check(!narrow.useRail && narrow.splitPlayer)
    check(!windowLayout(499f, 320f).splitPlayer)
    check(!windowLayout(800f, 0f).splitPlayer)
    check(windowLayout(320f, 480f).uiScale == 0.92f)
    println("WindowLayoutTest passed")
}
