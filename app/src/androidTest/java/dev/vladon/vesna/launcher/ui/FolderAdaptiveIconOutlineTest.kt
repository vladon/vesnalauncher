package dev.vladon.vesna.launcher.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.IconShapeMode
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.FolderPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class FolderAdaptiveIconOutlineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun firstLayoutAndRecycledRebindKeepTheRefreshedShadow() {
        val previousShape = IconShape.mode
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                awaitWindowLayout(scenario)
                var hardware = false
                scenario.onActivity { hardware = it.window.decorView.isHardwareAccelerated }
                assumeTrue("A hardware-accelerated window is required to observe elevation shadows", hardware)

                lateinit var grid: FolderGridView
                lateinit var reboundAdapter: FolderContentsAdapter
                val fixtureId = UUID.randomUUID().toString()
                frame(scenario) { activity ->
                    IconShape.mode = IconShapeMode.SYSTEM
                    grid = activity.layoutInflater.inflate(R.layout.dialog_folder, null) as FolderGridView
                    grid.itemAnimator = null
                    val density = activity.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density).roundToInt()
                    val width = minOf(dp(288), activity.window.decorView.width - dp(24))
                    assertTrue("Window is too narrow for the folder fixture", width > dp(100))
                    grid.setViewport((width / dp(90)).coerceIn(1, 4), dp(86))
                    activity.setContentView(FrameLayout(activity).apply {
                        setBackgroundColor(Color.WHITE)
                        addView(grid, FrameLayout.LayoutParams(width, dp(180), Gravity.CENTER))
                    })
                    grid.adapter = adapter(fixtureId, 1, 80)
                    reboundAdapter = adapter(fixtureId, 2, 130)
                }

                val first = scene(scenario, grid)
                assertShadowStable(scenario, first, "first layout at 80%")
                val topShadow = topShadowControl(scenario, first)

                frame(scenario) { grid.swapAdapter(reboundAdapter, true) }
                val rebound = scene(scenario, grid)
                assertSame("The second item must reuse the recycled folder holder", first.holder, rebound.holder)
                assertNotSame("Rebinding must install a fresh adaptive drawable", first.drawable, rebound.drawable)
                assertEquals("Fixture 2", rebound.label)
                assertTrue("The two folder scales must produce different artwork widths", first.imageWidth != rebound.imageWidth)
                assertTrue("At least one scale must exercise the ImageView matrix", first.transformed || rebound.transformed)
                assertShadowStable(scenario, rebound, "recycled layout at 130%")
                assertTopShadowNotClipped(topShadow)
            }
        } finally {
            instrumentation.runOnMainSync { IconShape.mode = previousShape }
        }
    }

    private fun adapter(fixtureId: String, id: Int, percent: Int): FolderContentsAdapter {
        val background = GradientDrawable().apply {
            setSize(135, 135)
            setColor(Color.WHITE)
        }
        val icon = AdaptiveIconDrawable(background, ColorDrawable(Color.TRANSPARENT))
        val app = LauncherApp(AppKey("test.folder.outline.$fixtureId.$id", "Main"), "Fixture $id", icon)
        return FolderContentsAdapter({}, { _, _ -> }, { _, _ -> }, { _, _ -> }).apply {
            iconPercent = percent
            submitList(listOf(FolderPin(id.toLong(), app)))
        }
    }

    private data class Scene(
        val holder: FolderContentsAdapter.Holder,
        val image: ImageView,
        val drawable: Drawable,
        val imageWidth: Int,
        val label: String,
        val elevation: Float,
        val clipTop: Int,
        val transformed: Boolean,
        val bounds: Rect,
        val ring: Region,
    )

    private fun scene(scenario: ActivityScenario<SettingsActivity>, grid: FolderGridView): Scene {
        lateinit var scene: Scene
        scenario.onActivity { activity ->
            val holder = grid.findViewHolderForAdapterPosition(0) as FolderContentsAdapter.Holder
            val image = holder.view.findViewById<ImageView>(R.id.app_icon)
            assertTrue("Folder artwork must have a completed attached layout", image.isAttachedToWindow && image.isLaidOut && !image.isLayoutRequested)
            assertTrue("Folder artwork must have nonempty bounds", image.width > 0 && image.height > 0)
            val drawable = image.drawable as AdaptiveIconDrawable
            val location = IntArray(2)
            image.getLocationInWindow(location)
            val margin = (4 * image.resources.displayMetrics.density).roundToInt().coerceAtLeast(2)
            val bounds = Rect(location[0] - margin, location[1] - margin, location[0] + image.width + margin, location[1] + image.height + margin)
            val decor = activity.window.decorView
            assertTrue("Shadow capture must fit within the window", bounds.left >= 0 && bounds.top >= 0 && bounds.right <= decor.width && bounds.bottom <= decor.height)

            val mask = Path(drawable.iconMask).apply {
                transform(image.imageMatrix)
                offset((location[0] - bounds.left + image.paddingLeft).toFloat(), (location[1] - bounds.top + image.paddingTop).toFloat())
            }
            val clip = Region(0, 0, bounds.width(), bounds.height())
            val inside = Region()
            assertTrue("The system adaptive mask must not be empty", inside.setPath(mask, clip))
            val stroke = Path()
            Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = margin * 2f
            }.getFillPath(mask, stroke)
            val ring = Region()
            assertTrue("The adaptive mask must have an observable perimeter", ring.setPath(stroke, clip))
            ring.op(inside, Region.Op.DIFFERENCE)
            assertTrue("The exterior of the adaptive mask must not be empty", !ring.isEmpty)
            val tileLocation = IntArray(2)
            holder.view.getLocationInWindow(tileLocation)
            scene = Scene(holder, image, drawable, image.width, holder.label.text.toString(), image.elevation, tileLocation[1] + holder.view.paddingTop - bounds.top, !image.imageMatrix.isIdentity, bounds, ring)
        }
        return scene
    }

    private fun assertShadowStable(scenario: ActivityScenario<SettingsActivity>, scene: Scene, stage: String) {
        val first = pixels(scenario, scene.bounds)
        frame(scenario) {}
        val unchanged = pixels(scenario, scene.bounds)
        frame(scenario) { scene.image.invalidateOutline() }
        val refreshed = pixels(scenario, scene.bounds)
        frame(scenario) { scene.image.elevation = 0f }
        val withoutElevation = pixels(scenario, scene.bounds)
        frame(scenario) { scene.image.elevation = scene.elevation }

        var noise = 0L
        var difference = 0L
        var signal = 0L
        for (y in 0 until scene.bounds.height()) {
            for (x in 0 until scene.bounds.width()) {
                if (!scene.ring.contains(x, y)) continue
                val index = y * scene.bounds.width() + x
                noise += colorDifference(first[index], unchanged[index])
                difference += colorDifference(first[index], refreshed[index])
                signal += colorDifference(refreshed[index], withoutElevation[index])
            }
        }
        assumeTrue("$stage: hardware produced no stable measurable shadow (signal=$signal, noise=$noise)", signal > 10 && signal > 20 * noise)
        assertTrue(
            "$stage: refreshing the outline changed the adaptive-mask shadow (difference=$difference, signal=$signal, noise=$noise)",
            difference <= noise * 2 + maxOf(1L, signal / 100),
        )
    }

    private data class TopShadowControl(val signal: Long, val noise: Long, val difference: Long)

    private fun topShadowControl(scenario: ActivityScenario<SettingsActivity>, scene: Scene): TopShadowControl {
        val initial = pixels(scenario, scene.bounds)
        val clipped: IntArray
        try {
            frame(scenario) { scene.holder.view.clipToPadding = true }
            clipped = pixels(scenario, scene.bounds)
        } finally {
            frame(scenario) { scene.holder.view.clipToPadding = false }
        }
        val restored = pixels(scenario, scene.bounds)
        frame(scenario) {}
        val unchanged = pixels(scenario, scene.bounds)

        var signal = 0L
        var noise = 0L
        var difference = 0L
        for (y in 0 until scene.bounds.height()) {
            for (x in 0 until scene.bounds.width()) {
                if (y >= scene.clipTop || !scene.ring.contains(x, y)) continue
                val index = y * scene.bounds.width() + x
                signal += (Color.red(clipped[index]) - Color.red(restored[index]) +
                    Color.green(clipped[index]) - Color.green(restored[index]) +
                    Color.blue(clipped[index]) - Color.blue(restored[index])).toLong()
                noise += colorDifference(restored[index], unchanged[index])
                difference += colorDifference(initial[index], restored[index])
            }
        }
        return TopShadowControl(signal, noise, difference)
    }

    private fun assertTopShadowNotClipped(control: TopShadowControl) {
        assumeTrue("Top shadow clipping control produced no stable measurable signal (signal=${control.signal}, noise=${control.noise})", control.signal > 10 && control.signal > 20 * control.noise)
        assertTrue(
            "The folder tile clipped its top adaptive-icon shadow (difference=${control.difference}, signal=${control.signal}, noise=${control.noise})",
            control.difference <= control.noise * 2 + maxOf(1L, control.signal / 100),
        )
    }

    private fun colorDifference(a: Int, b: Int): Int =
        abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))

    private fun awaitWindowLayout(scenario: ActivityScenario<SettingsActivity>) {
        val laidOut = CountDownLatch(1)
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            if (decor.isAttachedToWindow && decor.width > 0 && decor.height > 0) {
                laidOut.countDown()
            } else {
                decor.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        if (decor.isAttachedToWindow && decor.width > 0 && decor.height > 0) {
                            decor.viewTreeObserver.removeOnGlobalLayoutListener(this)
                            laidOut.countDown()
                        }
                    }
                })
            }
        }
        assertTrue("Activity window was not laid out", laidOut.await(5, TimeUnit.SECONDS))
    }

    private fun frame(scenario: ActivityScenario<SettingsActivity>, change: (SettingsActivity) -> Unit) {
        val committed = CountDownLatch(1)
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            decor.viewTreeObserver.registerFrameCommitCallback { committed.countDown() }
            change(activity)
            decor.invalidate()
        }
        assertTrue("Hardware frame was not committed", committed.await(5, TimeUnit.SECONDS))
    }

    private fun pixels(scenario: ActivityScenario<SettingsActivity>, bounds: Rect): IntArray {
        val bitmap = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
        val result = IntArray(bounds.width() * bounds.height())
        val status = AtomicInteger(-1)
        val copied = CountDownLatch(1)
        try {
            scenario.onActivity { activity ->
                PixelCopy.request(activity.window, bounds, bitmap, { code ->
                    try {
                        status.set(code)
                        if (code == PixelCopy.SUCCESS) bitmap.getPixels(result, 0, bounds.width(), 0, 0, bounds.width(), bounds.height())
                    } finally {
                        bitmap.recycle()
                        copied.countDown()
                    }
                }, Handler(Looper.getMainLooper()))
            }
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
        assertTrue("PixelCopy callback timed out", copied.await(5, TimeUnit.SECONDS))
        assertEquals("PixelCopy could not capture the hardware window", PixelCopy.SUCCESS, status.get())
        return result
    }
}
