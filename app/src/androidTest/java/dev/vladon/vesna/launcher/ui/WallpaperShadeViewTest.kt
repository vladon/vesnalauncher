package dev.vladon.vesna.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WallpaperShadeViewTest {
    @Test
    fun topAndBottomShadesRenderIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val view = WallpaperShadeView(context).apply { layout(0, 0, 320, 800) }

        view.setShadows(top = true, bottom = false, topColor = Color.BLACK, bottomColor = Color.BLACK)
        val topOnly = Bitmap.createBitmap(320, 800, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(topOnly))
        assertNotEquals(Color.TRANSPARENT, topOnly.getPixel(160, 0))
        assertEquals(Color.TRANSPARENT, topOnly.getPixel(160, 799))

        view.setShadows(top = false, bottom = true, topColor = Color.BLACK, bottomColor = Color.BLACK)
        val bottomOnly = Bitmap.createBitmap(320, 800, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bottomOnly))
        assertEquals(Color.TRANSPARENT, bottomOnly.getPixel(160, 0))
        assertNotEquals(Color.TRANSPARENT, bottomOnly.getPixel(160, 799))
    }
}
