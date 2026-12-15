package yumi.music.app.design

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toIntSize
import androidx.core.os.HandlerCompat
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal val LocalLegacyDock = compositionLocalOf<LegacyDock?> { null }

// LazyListState.scrollToItem/animateScrollToItem bypass nested scroll. Observe
// measure updates without reading layoutInfo in composition or polling the window.
@Composable
internal fun TrackLegacyDock(list: LazyListState) {
    val dock = LocalLegacyDock.current ?: return
    LaunchedEffect(dock, list) {
        snapshotFlow { list.layoutInfo }.collect { dock.request() }
    }
}

@Composable
internal fun rememberLegacyDock(enabled: Boolean, paused: Boolean, routeKey: Any): LegacyDock? {
    if (Build.VERSION.SDK_INT >= 31 || !enabled) return null
    val view = LocalView.current
    var failed by remember(view) { mutableStateOf(false) }
    if (failed || !view.isHardwareAccelerated) return null
    val ambient = rememberGraphicsLayer()
    val route = rememberGraphicsLayer()
    val color = yumiColors.background.toArgb()
    val dock = remember(ambient, route, color, routeKey) { LegacyDock(ambient, route, color) }
    if (!paused) {
        LaunchedEffect(dock) {
            try {
                dock.collectFrames()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.w("LegacyDock", "Surface readback unavailable; using static dock", error)
                failed = true
            }
        }
    }
    return dock
}

/**
 * Record the background and the route separately from the controls. These are display
 * lists, not screen bitmaps. Only the low-resolution rectangle under the Dock is read.
 */
internal class LegacyDock(
    ambientLayer: GraphicsLayer,
    routeLayer: GraphicsLayer,
    private val color: Int,
) {
    private val requests = Channel<Unit>(Channel.CONFLATED)
    fun request() { requests.trySend(Unit) }

    private inner class Source(private val layer: GraphicsLayer) {
        private var origin: Offset? = null
        var recorded = false
            private set

        val modifier = Modifier
            .onGloballyPositioned {
                val point = it.positionInRoot()
                if (point != origin) {
                    origin = point
                    request()
                }
            }
            .graphicsLayer()
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
                recorded = true
                request()
            }

        fun replay(scope: DrawScope, bounds: IntRect) {
            val point = origin ?: return
            scope.translate(point.x - bounds.left, point.y - bounds.top) { drawLayer(layer) }
        }
    }

    private val background = Source(ambientLayer)
    private val content = Source(routeLayer)
    val ambient = background.modifier
    // Lazy lists can move a child render node without re-recording the parent.
    val route = content.modifier.nestedScroll(object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed != Offset.Zero) request()
            return Offset.Zero
        }
    })

    private var rect = IntRect.Zero
    private var frame by mutableStateOf<ImageBitmap?>(null)
    val surface = Modifier
        .onGloballyPositioned {
            val next = IntRect(it.positionInRoot().round(), it.size)
            if (next != rect) {
                rect = next
                frame = null
                request()
            }
        }
        .drawBehind {
            // Read only in the destination draw layer; publishing a frame must not
            // invalidate the route or request another readback.
            frame?.let { drawImage(it, dstSize = size.toIntSize()) }
        }

    suspend fun collectFrames() {
        request()
        var buffer: Buffer? = null
        var nextTime = 0L
        try {
            for (event in requests) {
                delay((nextTime - SystemClock.uptimeMillis()).coerceAtLeast(0L))
                // Never replay a layer from inside its record() callback.
                withFrameNanos { }
                requests.tryReceive()
                val bounds = rect
                if (bounds.isEmpty || !content.recorded || !background.recorded) continue
                val scale = minOf(1f, 320f / bounds.width, 72f / bounds.height)
                val pixels = IntSize(
                    (bounds.width * scale).roundToInt().coerceAtLeast(1),
                    (bounds.height * scale).roundToInt().coerceAtLeast(1),
                )
                if (buffer?.pixels != pixels) {
                    buffer?.close()
                    buffer = Buffer(pixels)
                }
                // Conflate input while busy. Stationary screens have no timer.
                nextTime = SystemClock.uptimeMillis() + 50L
                val image = buffer.capture(bounds)
                if (bounds == rect) frame = image
            }
        } finally {
            buffer?.close()
        }
    }

    // API 24–25 predate hardware-only Bitmaps. If a GPU cannot return its pixels,
    // software replay is safe there; keep that decision across buffer resizes.
    private var software = false

    private inner class Buffer(val pixels: IntSize) : AutoCloseable {
        private val width = pixels.width
        private val height = pixels.height
        private val source = IntArray(width * height)
        private val output = IntArray(source.size)
        private var lastImage: ImageBitmap? = null
        private val previous = IntArray(source.size)
        private val optics by lazy { LegacyDockOptics(width, height) }
        private val drawScope = CanvasDrawScope()
        private val ready = Channel<Unit>(Channel.CONFLATED)
        private var reader: ImageReader? = null
        private val bitmap by lazy { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
        private val bitmapCanvas by lazy { android.graphics.Canvas(bitmap) }

        // Only the UI thread may traverse Compose layers. In either mode the target
        // is clipped by its small physical size; the Dock is not in either layer.
        private fun replay(canvas: android.graphics.Canvas, bounds: IntRect) {
            val checkpoint = canvas.save()
            try {
                canvas.drawColor(color, android.graphics.PorterDuff.Mode.SRC)
                canvas.scale(width.toFloat() / bounds.width, height.toFloat() / bounds.height)
                drawScope.draw(
                    Density(1f), LayoutDirection.Ltr, Canvas(canvas),
                    Size(bounds.width.toFloat(), bounds.height.toFloat()),
                ) {
                    background.replay(this, bounds)
                    content.replay(this, bounds)
                }
            } finally {
                canvas.restoreToCount(checkpoint)
            }
        }

        private suspend fun hardwareReadback(bounds: IntRect) {
            // Match Compose LayerSnapshotV22: the normal main Handler can be held
            // behind a Choreographer barrier while this very frame is being drawn.
            val target = reader ?: ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1)
                .also {
                    reader = it
                    it.setOnImageAvailableListener(
                        { ready.trySend(Unit) }, HandlerCompat.createAsync(Looper.getMainLooper()),
                    )
                }
            val surface = target.surface
            val canvas = surface.lockHardwareCanvas()
            try {
                replay(canvas, bounds)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            withContext(Dispatchers.Default) {
                // Acquire the actual image, not a callback token. A late signal for
                // the last frame or an absent notification must not lose this one.
                val deadline = SystemClock.uptimeMillis() + 2500L
                var acquired = target.acquireNextImage()
                while (acquired == null) {
                    check(SystemClock.uptimeMillis() < deadline) { "Dock readback timed out" }
                    withTimeoutOrNull(32L) { ready.receive() }
                    acquired = target.acquireNextImage()
                }
                checkNotNull(acquired).use { image ->
                    val plane = image.planes.single()
                    check(plane.pixelStride == 4 && plane.rowStride >= width * 4)
                    val bytes = plane.buffer.order(ByteOrder.LITTLE_ENDIAN)
                    for (y in 0 until height) {
                        bytes.position(y * plane.rowStride)
                        for (x in 0 until width) {
                            // RGBA bytes -> Android ARGB. Never assume tightly packed rows.
                            val p = bytes.int
                            val argb = (p and 0xff00ff00.toInt()) or
                                ((p and 0xff) shl 16) or ((p ushr 16) and 0xff)
                            val i = y * width + x
                            source[i] = argb
                        }
                    }
                }
            }
        }

        suspend fun capture(bounds: IntRect): ImageBitmap {
            if (!software) {
                try {
                    hardwareReadback(bounds)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    if (Build.VERSION.SDK_INT >= 26) throw error
                    Log.w("LegacyDock", "Switching to software layer replay", error)
                    close()
                    software = true
                }
            }
            if (software) replay(bitmapCanvas, bounds)
            return withContext(Dispatchers.Default) {
                if (software) bitmap.getPixels(source, 0, width, 0, 0, width, height)
                if (source.contentEquals(previous)) lastImage?.let { return@withContext it }
                source.copyInto(previous)
                optics.render(source, output)
                // Immutable copy: RenderThread may still be using the previous frame.
                Bitmap.createBitmap(output, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
                    .also { lastImage = it }
            }
        }

        override fun close() {
            reader?.close()
            reader = null
        }
    }
}
