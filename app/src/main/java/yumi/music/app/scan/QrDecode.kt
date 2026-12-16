package yumi.music.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.FormatException
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** CameraX 帧分析：把 YUV_420_888 转成 NV21，交给 ZXing 解 QR。 */
internal class QrAnalyzer(
    private val onDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    @Volatile
    var enabled: Boolean = true

    private val main = Handler(Looper.getMainLooper())
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.CHARACTER_SET to "UTF-8",
                DecodeHintType.ALSO_INVERTED to true,
            ),
        )
    }
    private var lastText: String = ""
    private var lastHitAt: Long = 0L
    private var lastTryAt: Long = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (!enabled || now - lastTryAt < 170) return
            lastTryAt = now
            val w = image.width
            val h = image.height
            if (w < 32 || h < 32) return
            val nv21 = yuv420ToNv21(image)
            val source = PlanarYUVLuminanceSource(nv21, w, h, 0, 0, w, h, false)
            val result = try {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            } catch (_: NotFoundException) {
                null
            } catch (_: ChecksumException) {
                null
            } catch (_: FormatException) {
                null
            } finally {
                reader.reset()
            }
            val text = result?.text?.trim().orEmpty()
            if (text.isNotEmpty() && (text != lastText || now - lastHitAt > 3200)) {
                lastText = text
                lastHitAt = now
                main.post { onDecoded(text) }
            }
        } catch (_: Throwable) {
            // 单帧失败忽略，下一帧继续
        } finally {
            image.close()
        }
    }

    private fun yuv420ToNv21(image: ImageProxy): ByteArray {
        val w = image.width
        val h = image.height
        val out = ByteArray(w * h * 3 / 2)
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        yBuf.rewind()
        var pos = 0
        for (row in 0 until h) {
            val start = row * yPlane.rowStride
            if (start + w <= yBuf.limit()) {
                yBuf.position(start)
                yBuf.get(out, pos, w)
            } else {
                // 极少数机型最后一行的 stride 有裁剪
                val copy = minOf(w, maxOf(0, yBuf.limit() - start))
                if (copy > 0) {
                    yBuf.position(start)
                    yBuf.get(out, pos, copy)
                }
            }
            pos += w
        }

        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        uBuf.rewind()
        vBuf.rewind()
        val chromaH = h / 2
        val chromaW = w / 2
        for (row in 0 until chromaH) {
            val uRow = row * uPlane.rowStride
            val vRow = row * vPlane.rowStride
            for (col in 0 until chromaW) {
                val ui = uRow + col * uPlane.pixelStride
                val vi = vRow + col * vPlane.pixelStride
                out[pos++] = (if (ui < uBuf.limit()) uBuf.get(ui).toInt() else 128).toByte()
                out[pos++] = (if (vi < vBuf.limit()) vBuf.get(vi).toInt() else 128).toByte()
            }
        }
        return out
    }
}

/** 从相册图片解二维码；自动尝试 0/90/180/270 度。 */
internal fun decodeQrFromUri(context: Context, uri: Uri): String? {
    val bitmap = runCatching { loadBitmap(context, uri) }.getOrNull() ?: return null
    return try {
        decodeQrBitmap(bitmap)
    } finally {
        runCatching { bitmap.recycle() }
    }
}

private fun loadBitmap(context: Context, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sw = info.size.width
                val sh = info.size.height
                val maxSide = maxOf(sw, sh)
                if (maxSide > 1800) {
                    decoder.setTargetSampleSize(maxOf(1, maxSide / 1200))
                }
            }
        }.getOrNull()
    }
    val raw = runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull() ?: return null
    val maxSide = maxOf(raw.width, raw.height)
    if (maxSide <= 1800) return raw
    val scale = 1400f / maxSide
    val scaled = Bitmap.createScaledBitmap(
        raw,
        (raw.width * scale).toInt().coerceAtLeast(1),
        (raw.height * scale).toInt().coerceAtLeast(1),
        true,
    )
    if (scaled !== raw) raw.recycle()
    return scaled
}

private fun decodeQrBitmap(bitmap: Bitmap): String? {
    val hints = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8",
        DecodeHintType.ALSO_INVERTED to true,
    )
    val rotations = intArrayOf(0, 90, 180, 270)
    for (deg in rotations) {
        val bmp = if (deg == 0) bitmap else {
            val m = Matrix().apply { postRotate(deg.toFloat()) }
            runCatching { Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true) }.getOrNull()
                ?: continue
        }
        try {
            val w = bmp.width
            val h = bmp.height
            if (w <= 0 || h <= 0) continue
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val reader = MultiFormatReader().apply { setHints(hints) }
            val result = try {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            } catch (_: Throwable) {
                null
            } finally {
                reader.reset()
            }
            val text = result?.text?.trim().orEmpty()
            if (text.isNotEmpty()) return text
        } finally {
            if (bmp !== bitmap) runCatching { bmp.recycle() }
        }
    }
    return null
}