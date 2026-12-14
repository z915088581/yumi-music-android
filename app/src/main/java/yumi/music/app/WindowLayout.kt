package yumi.music.app

/** 按窗口的原始 dp 选择布局，再应用字号以外的视觉缩放。键盘不改变导航位置。 */
internal data class WindowLayout(
    val uiScale: Float,
    val useRail: Boolean,
    val compactRail: Boolean,
    val splitPlayer: Boolean,
)

internal fun windowLayout(
    widthDp: Float,
    heightDp: Float,
    horizontalInsets: Float = 0f,
    verticalInsets: Float = 0f,
): WindowLayout {
    val width = widthDp - horizontalInsets
    val height = heightDp - verticalInsets
    val landscape = widthDp > heightDp && width > height && height > 0f
    // 三个精简侧栏按钮至少需要 240dp。独立播放页不占侧栏，可以更早切换双栏。
    val rail = landscape && width >= 700f && height >= 240f
    val scale = when {
        width <= 0f || height <= 0f -> 1f
        width < 340f -> 0.92f
        height < 480f -> 1f
        width >= 1280f -> 1.15f
        width >= 960f -> 1.08f
        width >= 720f -> 1.03f
        else -> 1f
    }
    return WindowLayout(
        uiScale = scale,
        useRail = rail,
        compactRail = rail && height / scale < 420f,
        splitPlayer = landscape && width >= 500f,
    )
}
