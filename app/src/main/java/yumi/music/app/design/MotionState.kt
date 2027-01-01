package yumi.music.app.design

import androidx.compose.runtime.compositionLocalOf

/**
 * 播放页整屏盖住主界面时，主界面里持续重绘的流光/动态条应暂停。
 *
 * 播放页背景会采样主界面图层做毛玻璃；如果背后的光带和动态条还在以 60fps 重绘，
 * 这层背景就会被迫逐帧重新录制并重算全屏模糊，唱片旋转也会跟着掉帧。
 * 这些装饰在播放页下面本来完全看不见，暂停后背景层保持静止，模糊结果可以复用。
 */
val LocalAmbientMotionPaused = compositionLocalOf { false }
