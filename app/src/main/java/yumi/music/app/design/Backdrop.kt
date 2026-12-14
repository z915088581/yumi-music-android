package yumi.music.app.design

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/** Ambient 录制的整屏背景，玻璃面板通过它做真实折射与模糊。 */
val LocalGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** 播放页打开时的“当前页面”录制层：整块毛玻璃采样的就是它。 */
val LocalPlayerBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Android 7–11 没有 RenderEffect；不要为无法模糊的背景分配全屏录制层。 */
@Composable
internal fun rememberYumiBackdrop(): LayerBackdrop? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rememberLayerBackdrop() else null

internal fun Modifier.yumiBackdrop(layer: LayerBackdrop?): Modifier =
    if (layer != null) layerBackdrop(layer) else this
