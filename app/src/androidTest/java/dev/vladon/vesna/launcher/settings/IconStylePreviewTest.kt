package dev.vladon.vesna.launcher.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconStylePreviewTest {
    @Test
    fun previewRebindsArtworkShapeAndCustomCorners() {
        fun app(color: Int) = LauncherApp(
            AppKey("fixture.preview", "Main"), "Preview",
            AdaptiveIconDrawable(ColorDrawable(color), ColorDrawable(Color.TRANSPARENT)),
        )
        val apps = mutableStateOf(listOf(app(Color.RED)))
        val shape = mutableStateOf(IconShapeMode.ROUND)
        val custom = mutableStateOf(CustomIconShape())
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        IconStylePreview(apps.value, shape.value, custom.value, wallpaper = false,
                            modifier = Modifier.fillMaxWidth().height(150.dp))
                    }
                }
            }
            fun image(view: View): ImageView? {
                if (view is ImageView && view.drawable != null) return view
                if (view is ViewGroup) for (index in 0 until view.childCount) image(view.getChildAt(index))?.let { return it }
                return null
            }
            fun pixel(x: Int, y: Int): Int? {
                var value: Int? = null
                scenario.onActivity { activity ->
                    val drawable = image(activity.window.decorView)?.drawable ?: return@onActivity
                    val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                    drawable.setBounds(0, 0, 100, 100)
                    drawable.draw(Canvas(bitmap))
                    value = bitmap.getPixel(x, y)
                    bitmap.recycle()
                }
                return value
            }
            fun await(predicate: () -> Boolean): Boolean {
                val deadline = SystemClock.uptimeMillis() + 5_000
                while (SystemClock.uptimeMillis() < deadline) {
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                    if (predicate()) return true
                    SystemClock.sleep(30)
                }
                return false
            }
            assertTrue(await { pixel(50, 50) == Color.RED && pixel(2, 2) == Color.TRANSPARENT })
            scenario.onActivity { apps.value = listOf(app(Color.BLUE)) }
            assertTrue("Changing artwork should update the displayed icon", await { pixel(50, 50) == Color.BLUE })
            scenario.onActivity { shape.value = IconShapeMode.SQUARE }
            assertTrue("Changing the mask should update the displayed corners", await { pixel(2, 2) == Color.BLUE })
            scenario.onActivity {
                shape.value = IconShapeMode.CUSTOM
                custom.value = CustomIconShape()
            }
            assertTrue(await { pixel(2, 2) == Color.TRANSPARENT })
            scenario.onActivity { custom.value = CustomIconShape(List(4) { IconCorner(percent = 0) }) }
            assertTrue("Editing custom corners should update the live preview", await { pixel(2, 2) == Color.BLUE })
            assertEquals(Color.BLUE, pixel(50, 50))
        }
    }
}
