package dev.vladon.vesna.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.WorkerThread
import androidx.core.graphics.ColorUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Stateless icon colors. The caller retains the bitmap and must not change or recycle it while
 * sampling; an immutable snapshot of the resolved, displayed artwork is preferable. Call off the
 * main thread: hardware bitmaps need GPU readback, and the HCT conversions are not trivial.
 */
internal object IconPopupPalette {
    private const val SAMPLE_EDGE = 64
    private const val HUE_BINS = 36
    private val tones = floatArrayOf(99f, 95f, 90f, 80f, 70f, 60f, 50f, 40f, 30f, 20f, 10f, 0f)

    @WorkerThread
    fun fromBitmap(bitmap: Bitmap): IntArray? = seedFromBitmap(bitmap)?.let(::fromSeed)

    /** Returns null for a recycled/fully transparent bitmap or when hardware readback times out, cannot be acquired, or cannot be copied. */
    @WorkerThread
    fun seedFromBitmap(bitmap: Bitmap): Int? {
        if (bitmap.isRecycled) return null
        val pixels = sample(bitmap) ?: return null
        val weights = IntArray(HUE_BINS)
        val reds = IntArray(HUE_BINS)
        val greens = IntArray(HUE_BINS)
        val blues = IntArray(HUE_BINS)
        var totalWeight = 0
        var neutralWeight = 0
        var neutralRed = 0
        var neutralGreen = 0
        var neutralBlue = 0
        for (pixel in pixels) {
            val alpha = Color.alpha(pixel)
            if (alpha == 0) continue
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            totalWeight += alpha

            val high = maxOf(red, green, blue)
            val low = minOf(red, green, blue)
            val delta = high - low
            // Ignore near-neutral paper and antialiasing when colored artwork is present.
            if (delta < 24 || delta * 100 < high * 15) {
                neutralWeight += alpha
                neutralRed += red * alpha
                neutralGreen += green * alpha
                neutralBlue += blue * alpha
                continue
            }
            val sector = when (high) {
                red -> (green - blue).toFloat() / delta
                green -> (blue - red).toFloat() / delta + 2f
                else -> (red - green).toFloat() / delta + 4f
            }
            val bin = (((sector * 60f + 365f) % 360f) / 10f).toInt()
            weights[bin] += alpha
            reds[bin] += red * alpha
            greens[bin] += green * alpha
            blues[bin] += blue * alpha
        }
        if (totalWeight == 0) return null

        var bestSeed: Int? = null
        var bestScore = Double.NEGATIVE_INFINITY
        val candidateHct = FloatArray(3)
        for (bin in 0 until HUE_BINS) {
            val previous = (bin + HUE_BINS - 1) % HUE_BINS
            val next = (bin + 1) % HUE_BINS
            val weight = weights[previous] + weights[bin] + weights[next]
            // Ignore hue clusters contributing less than 1% of the visible alpha.
            if (weight * 100 < totalWeight) continue
            val candidate = Color.rgb(
                (reds[previous] + reds[bin] + reds[next] + weight / 2) / weight,
                (greens[previous] + greens[bin] + greens[next] + weight / 2) / weight,
                (blues[previous] + blues[bin] + blues[next] + weight / 2) / weight,
            )
            ColorUtils.colorToM3HCT(candidate, candidateHct)
            // A chroma preference resolves close populations without discarding dominant hues; Nova's scorer is unknown.
            val score = weight.toDouble() * (candidateHct[1] + 32.0)
            if (score > bestScore) {
                bestScore = score
                bestSeed = candidate
            }
        }
        if (bestSeed != null) return bestSeed
        val gray = (neutralRed + neutralGreen + neutralBlue + neutralWeight * 3 / 2) / (neutralWeight * 3)
        return Color.rgb(gray, gray, gray)
    }

    @WorkerThread
    fun fromSeed(seed: Int): IntArray {
        val hue = seedHue(seed)
        return IntArray(tones.size * 3) { colorFromHue(hue, it) }
    }

    @WorkerThread
    fun colorFromSeed(seed: Int, position: Int): Int {
        require(position in 0 until tones.size * 3)
        return colorFromHue(seedHue(seed), position)
    }

    private fun seedHue(seed: Int): Float {
        val hct = FloatArray(3)
        ColorUtils.colorToM3HCT(seed, hct)
        // Grayscale CAM16 hues are unstable; the palette still applies the requested chroma families.
        return if (hct[1] < 8f) 0f else hct[0]
    }

    private fun colorFromHue(seedHue: Float, position: Int): Int {
        val family = position / tones.size
        val hue = (seedHue + if (family == 2) 60f else 0f) % 360f
        val chroma = when (family) {
            0 -> 40f
            1 -> 16f
            else -> 24f
        }
        return ColorUtils.M3HCTToColor(hue, chroma, tones[position % tones.size])
    }

    private fun sample(bitmap: Bitmap): IntArray? {
        // shortcut: subpixel artwork can be missed; raise SAMPLE_EDGE if relevant icon details are smaller.
        val width = minOf(bitmap.width, SAMPLE_EDGE)
        val height = minOf(bitmap.height, SAMPLE_EDGE)
        if (bitmap.config == Bitmap.Config.HARDWARE) return sampleHardware(bitmap, width, height)
        val pixels = IntArray(width * height)
        if (width == bitmap.width && height == bitmap.height) {
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        } else if (bitmap.hasAlpha() && !bitmap.isPremultiplied) {
            // Canvas cannot draw unpremultiplied alpha bitmaps.
            for (y in 0 until height) for (x in 0 until width) {
                val sourceX = ((2L * x + 1) * bitmap.width / (2 * width)).toInt()
                val sourceY = ((2L * y + 1) * bitmap.height / (2 * height)).toInt()
                pixels[y * width + x] = bitmap.getPixel(sourceX, sourceY)
            }
        } else {
            val snapshot = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                Canvas(snapshot).drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
                snapshot.getPixels(pixels, 0, width, 0, 0, width, height)
            } finally {
                snapshot.recycle()
            }
        }
        return pixels
    }

    private fun sampleHardware(bitmap: Bitmap, width: Int, height: Int): IntArray? {
        if (bitmap.width == width && bitmap.height == height) {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            try {
                val pixels = IntArray(width * height)
                copy.getPixels(pixels, 0, width, 0, 0, width, height)
                return pixels
            } finally {
                copy.recycle()
            }
        }
        // Surface rendering scales on the GPU before the bounded CPU readback, even on API 26.
        val thread = HandlerThread("icon-palette-readback").apply { start() }
        try {
            ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1).use { reader ->
                val ready = CountDownLatch(1)
                reader.setOnImageAvailableListener({ ready.countDown() }, Handler(thread.looper))
                val surface = reader.surface
                val canvas = try {
                    surface.lockHardwareCanvas()
                } catch (_: IllegalStateException) {
                    return null
                }
                try {
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                if (!ready.await(3, TimeUnit.SECONDS)) return null
                val image = reader.acquireNextImage() ?: return null
                image.use {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val start = buffer.position()
                    val pixels = IntArray(width * height)
                    for (y in 0 until height) for (x in 0 until width) {
                        val offset = start + y * plane.rowStride + x * plane.pixelStride
                        val alpha = buffer.get(offset + 3).toInt() and 0xff
                        if (alpha == 0) continue
                        fun component(index: Int): Int =
                            (((buffer.get(offset + index).toInt() and 0xff) * 255 + alpha / 2) / alpha)
                                .coerceAtMost(255)
                        pixels[y * width + x] = Color.argb(alpha, component(0), component(1), component(2))
                    }
                    return pixels
                }
            }
        } finally {
            thread.quitSafely()
        }
    }
}
