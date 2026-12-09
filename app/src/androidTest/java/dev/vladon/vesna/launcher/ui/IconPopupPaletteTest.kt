package dev.vladon.vesna.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconPopupPaletteTest {
    private val tones = floatArrayOf(99f, 95f, 90f, 80f, 70f, 60f, 50f, 40f, 30f, 20f, 10f, 0f)

    @Test
    fun palettesContainThreeTonalFamiliesAndMeasuredRedSwatch() {
        val palette = IconPopupPalette.fromSeed(Color.RED)
        assertEquals(36, palette.size)
        // The observed red family at tone 80 is approximately #ffb4a8.
        assertColorNear(0xffffb4a8.toInt(), palette[3], 8)
        for (family in 0..2) {
            for (tone in tones.indices) {
                val color = palette[family * 12 + tone]
                assertEquals(255, Color.alpha(color))
                assertEquals(tones[tone], hct(color)[2], 1.5f)
            }
            assertEquals(Color.BLACK, palette[family * 12 + 11])
        }
        val seedHue = hct(Color.RED)[0]
        val primary = hct(palette[6])
        val secondary = hct(palette[18])
        val tertiary = hct(palette[30])
        assertHueNear(seedHue, primary[0], 3f)
        assertHueNear(seedHue, secondary[0], 3f)
        assertHueNear((seedHue + 60f) % 360f, tertiary[0], 3f)
        assertEquals(40f, primary[1], 3f)
        assertEquals(16f, secondary[1], 3f)
        assertEquals(24f, tertiary[1], 3f)
    }

    @Test
    fun individualPositionsUseTheSameFamiliesAndWrappedHue() {
        val seed = Color.MAGENTA
        val palette = IconPopupPalette.fromSeed(seed)
        for (position in palette.indices) {
            assertEquals(palette[position], IconPopupPalette.colorFromSeed(seed, position))
        }
        assertHueNear((hct(seed)[0] + 60f) % 360f, hct(palette[30])[0], 3f)
    }

    @Test
    fun whiteBackgroundDoesNotWinOverRedOrBlueArtwork() {
        val red = artwork(0xfff9faff.toInt(), Color.RED)
        val blue = artwork(Color.WHITE, 0xff4285f4.toInt())
        try {
            val redPalette = requireNotNull(IconPopupPalette.fromBitmap(red))
            val bluePalette = requireNotNull(IconPopupPalette.fromBitmap(blue))
            assertColorNear(0xffffb4a8.toInt(), redPalette[3], 8)
            assertColorNear(0xffaac7ff.toInt(), bluePalette[3], 12)
            assertTrue(Color.red(redPalette[3]) > Color.blue(redPalette[3]))
            assertTrue(Color.blue(bluePalette[3]) > Color.red(bluePalette[3]))
        } finally {
            red.recycle()
            blue.recycle()
        }
    }

    @Test
    fun transparentAndGrayscaleArtHaveMeaningfulFallbacks() {
        val transparent = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val gray = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            transparent.eraseColor(Color.TRANSPARENT)
            assertNull(IconPopupPalette.seedFromBitmap(transparent))
            assertNull(IconPopupPalette.fromBitmap(transparent))
            gray.eraseColor(Color.GRAY)
            assertEquals(Color.GRAY, IconPopupPalette.seedFromBitmap(gray))
            assertArrayEquals(IconPopupPalette.fromSeed(Color.GRAY), IconPopupPalette.fromBitmap(gray))
            gray.eraseColor(Color.BLACK)
            assertNotNull(IconPopupPalette.fromBitmap(gray))
        } finally {
            transparent.recycle()
            gray.recycle()
        }
    }

    @Test
    fun negligibleColoredPixelsDoNotOverrideGrayButSmallDetailsAreRetained() {
        val gray = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val detail = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            gray.eraseColor(Color.GRAY)
            gray.setPixel(0, 0, Color.argb(1, 255, 0, 0))
            assertEquals(Color.GRAY, IconPopupPalette.seedFromBitmap(gray))
            assertArrayEquals(IconPopupPalette.fromSeed(Color.GRAY), IconPopupPalette.fromBitmap(gray))

            detail.eraseColor(Color.GRAY)
            detail.setPixel(0, 0, Color.RED)
            assertColorNear(0xffffb4a8.toInt(), requireNotNull(IconPopupPalette.fromBitmap(detail))[3], 8)
        } finally {
            gray.recycle()
            detail.recycle()
        }
    }

    @Test
    fun neutralSeedsProduceIdenticalPalettes() {
        val black = IconPopupPalette.fromSeed(Color.BLACK)
        assertArrayEquals(black, IconPopupPalette.fromSeed(Color.rgb(1, 1, 1)))
        assertArrayEquals(black, IconPopupPalette.fromSeed(Color.GRAY))
        assertArrayEquals(black, IconPopupPalette.fromSeed(Color.WHITE))
        assertEquals(IconPopupPalette.colorFromSeed(Color.BLACK, 3), IconPopupPalette.colorFromSeed(Color.GRAY, 3))
    }

    @Test
    fun alphaWeightsColoredPixelsAndKeepsTranslucentArtwork() {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.argb(8, 0, 0, 255))
            Canvas(bitmap).drawRect(0f, 0f, 32f, 32f, Paint().apply {
                color = Color.argb(128, 255, 0, 0)
            })
            assertColorNear(0xffffb4a8.toInt(), requireNotNull(IconPopupPalette.fromBitmap(bitmap))[3], 8)
            bitmap.eraseColor(Color.argb(1, 255, 0, 0))
            assertColorNear(0xffffb4a8.toInt(), requireNotNull(IconPopupPalette.fromBitmap(bitmap))[3], 8)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun adaptiveLikeArtworkAndLargeBitmapsUseVisibleColorsWithoutMutation() {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bitmap)
            val paint = Paint().apply { color = 0xff4285f4.toInt() }
            canvas.drawCircle(128f, 128f, 112f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(128f, 128f, 48f, paint)
            val before = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(before, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val generation = bitmap.generationId
            val palette = requireNotNull(IconPopupPalette.fromBitmap(bitmap))
            assertColorNear(0xffaac7ff.toInt(), palette[3], 12)
            val after = IntArray(before.size)
            bitmap.getPixels(after, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            assertArrayEquals(before, after)
            assertEquals(generation, bitmap.generationId)
            assertFalse(bitmap.isRecycled)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun multicolorChoiceUsesPopulationAndStableTieBreaking() {
        fun stripes(redWidth: Int, reverse: Boolean): Bitmap =
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.BLUE)
                Canvas(this).drawRect(
                    if (reverse) (64 - redWidth).toFloat() else 0f,
                    0f,
                    if (reverse) 64f else redWidth.toFloat(),
                    64f,
                    Paint().apply { color = Color.RED },
                )
            }
        val first = stripes(32, false)
        val second = stripes(32, true)
        val mostlyBlue = stripes(16, false)
        try {
            assertArrayEquals(requireNotNull(IconPopupPalette.fromBitmap(first)), requireNotNull(IconPopupPalette.fromBitmap(second)))
            val blue = requireNotNull(IconPopupPalette.fromBitmap(mostlyBlue))
            assertHueNear(hct(Color.BLUE)[0], hct(blue[6])[0], 3f)
        } finally {
            first.recycle()
            second.recycle()
            mostlyBlue.recycle()
        }
    }

    @Test
    fun multicolorChoiceFavorsRedDespiteSlightlyMoreBlue() {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint()
            paint.color = 0xffea4335.toInt()
            canvas.drawRect(0f, 0f, 32f, 32f, paint)
            paint.color = 0xfffbbc04.toInt()
            canvas.drawRect(32f, 0f, 64f, 32f, paint)
            paint.color = 0xff34a853.toInt()
            canvas.drawRect(0f, 32f, 32f, 64f, paint)
            paint.color = 0xff4285f4.toInt()
            canvas.drawRect(32f, 32f, 64f, 64f, paint)
            bitmap.setPixel(0, 0, 0xff4285f4.toInt())
            assertColorNear(0xffffb4a8.toInt(), requireNotNull(IconPopupPalette.fromBitmap(bitmap))[3], 8)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun hardwareBitmapIsSampledWithoutLosingAlphaOrTakingOwnership() {
        val software = Bitmap.createBitmap(256, 128, Bitmap.Config.ARGB_8888)
        software.eraseColor(Color.TRANSPARENT)
        Canvas(software).drawRect(64f, 32f, 192f, 96f, Paint().apply { color = Color.RED })
        val empty = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        empty.eraseColor(Color.TRANSPARENT)
        val translucent = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        translucent.eraseColor(Color.argb(8, 0, 0, 255))
        Canvas(translucent).drawRect(0f, 0f, 64f, 64f, Paint().apply {
            color = Color.argb(128, 255, 0, 0)
        })
        val singlePixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        singlePixel.eraseColor(Color.RED)
        val hardware = requireNotNull(software.copy(Bitmap.Config.HARDWARE, false))
        val emptyHardware = requireNotNull(empty.copy(Bitmap.Config.HARDWARE, false))
        val translucentHardware = requireNotNull(translucent.copy(Bitmap.Config.HARDWARE, false))
        val singlePixelHardware = requireNotNull(singlePixel.copy(Bitmap.Config.HARDWARE, false))
        try {
            assertColorNear(0xffffb4a8.toInt(), requireNotNull(IconPopupPalette.fromBitmap(hardware))[3], 8)
            assertNull(IconPopupPalette.fromBitmap(emptyHardware))
            assertColorNear(0xffffb4a8.toInt(), requireNotNull(IconPopupPalette.fromBitmap(translucentHardware))[3], 8)
            assertColorNear(0xffffb4a8.toInt(), requireNotNull(IconPopupPalette.fromBitmap(singlePixelHardware))[3], 8)
            assertFalse(hardware.isRecycled)
            assertEquals(Bitmap.Config.HARDWARE, hardware.config)
        } finally {
            hardware.recycle()
            emptyHardware.recycle()
            translucentHardware.recycle()
            singlePixelHardware.recycle()
            software.recycle()
            empty.recycle()
            translucent.recycle()
            singlePixel.recycle()
        }
    }

    private fun artwork(background: Int, foreground: Int): Bitmap =
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(background)
            Canvas(this).drawRect(16f, 16f, 48f, 48f, Paint().apply { color = foreground })
        }

    private fun hct(color: Int): FloatArray = FloatArray(3).also { ColorUtils.colorToM3HCT(color, it) }

    private fun assertHueNear(expected: Float, actual: Float, tolerance: Float) {
        val difference = abs(expected - actual)
        assertTrue("hue $actual is not near $expected", minOf(difference, 360f - difference) <= tolerance)
    }

    private fun assertColorNear(expected: Int, actual: Int, tolerance: Int) {
        assertEquals(255, Color.alpha(actual))
        assertTrue("red ${Color.red(actual)} vs ${Color.red(expected)}", abs(Color.red(actual) - Color.red(expected)) <= tolerance)
        assertTrue("green ${Color.green(actual)} vs ${Color.green(expected)}", abs(Color.green(actual) - Color.green(expected)) <= tolerance)
        assertTrue("blue ${Color.blue(actual)} vs ${Color.blue(expected)}", abs(Color.blue(actual) - Color.blue(expected)) <= tolerance)
    }
}
