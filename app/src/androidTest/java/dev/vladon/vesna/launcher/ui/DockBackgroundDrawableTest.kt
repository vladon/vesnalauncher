package dev.vladon.vesna.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.settings.DockBackgroundStyle
import dev.vladon.vesna.launcher.settings.IconCorner
import dev.vladon.vesna.launcher.settings.IconCornerType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DockBackgroundDrawableTest {
    @Test
    fun respectsBoundsDynamicDefaultColorAndAlpha() {
        val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val style = DockBackgroundStyle(enabled = true)
        val drawable = DockBackgroundDrawable(style, Color.BLUE)
        drawable.setBounds(10, 20, 110, 100)
        drawable.draw(canvas)
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(9, 50))
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(50, 100))
        assertEquals(Color.BLUE, bitmap.getPixel(50, 50))

        bitmap.eraseColor(Color.TRANSPARENT)
        drawable.update(style, Color.GREEN)
        drawable.draw(canvas)
        assertEquals(Color.GREEN, bitmap.getPixel(50, 50))

        bitmap.eraseColor(Color.TRANSPARENT)
        drawable.update(style.copy(color = 0x80ff0000.toInt()), Color.BLUE)
        drawable.setAlpha(128)
        drawable.draw(canvas)
        assertEquals(Color.argb(64, 255, 0, 0), bitmap.getPixel(50, 50))

        bitmap.eraseColor(Color.TRANSPARENT)
        drawable.update(style.copy(enabled = false), Color.GREEN)
        drawable.draw(canvas)
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(50, 50))
    }

    @Test
    fun drawsIndependentCornerShapesAndRebuildsOnChanges() {
        val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val style = DockBackgroundStyle(
            enabled = true,
            topLeft = IconCorner(IconCornerType.CROP, 100),
            topRight = IconCorner(IconCornerType.ROUND, 100),
            bottomRight = IconCorner(IconCornerType.SQUIRCLE, 100),
            bottomLeft = IconCorner(IconCornerType.ROUND, 0),
        )
        val drawable = DockBackgroundDrawable(style, Color.RED)
        drawable.setBounds(10, 10, 110, 110)
        drawable.draw(canvas)
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(25, 35)) // Crop cuts the diagonal.
        assertEquals(Color.RED, bitmap.getPixel(94, 35)) // Round retains the matching point.
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(101, 28)) // Round cuts this point.
        assertEquals(Color.RED, bitmap.getPixel(101, 91)) // Squircle retains it.
        assertEquals(Color.RED, bitmap.getPixel(12, 107)) // The fourth corner is square.

        bitmap.eraseColor(Color.TRANSPARENT)
        drawable.update(style.copy(topLeft = IconCorner(IconCornerType.ROUND, 100)), Color.RED)
        drawable.draw(canvas)
        assertEquals(Color.RED, bitmap.getPixel(25, 35))

        bitmap.eraseColor(Color.TRANSPARENT)
        drawable.setBounds(10, 10, 110, 50)
        drawable.draw(canvas)
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(12, 12))
        assertEquals(Color.RED, bitmap.getPixel(27, 17))
        assertEquals(Color.RED, bitmap.getPixel(60, 30))

        bitmap.eraseColor(Color.TRANSPARENT)
        drawable.update(DockBackgroundStyle(enabled = true), Color.BLUE)
        drawable.setBounds(2, 2, 3, 3)
        drawable.draw(canvas)
        assertEquals(Color.BLUE, bitmap.getPixel(2, 2))
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(3, 2))

        bitmap.eraseColor(Color.TRANSPARENT)
        drawable.setBounds(10, 10, 10, 20)
        drawable.draw(canvas)
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(10, 10))
    }
}
