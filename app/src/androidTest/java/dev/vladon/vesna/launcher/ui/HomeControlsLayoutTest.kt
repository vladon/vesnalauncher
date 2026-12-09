package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.PageIndicator
import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class HomeControlsLayoutTest {
    @Test
    fun decorationDrawsOnlyTheInterpolatedSegmentInBothDirections() {
        val check = FutureTask<Unit> {
            val context = ApplicationProvider.getApplicationContext<Context>()
                .createConfigurationContext(Configuration().apply { densityDpi = 160 })
            val root = LayoutInflater.from(context).inflate(R.layout.activity_home, null)
            val indicator = root.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
            indicator.measure(MeasureSpec.makeMeasureSpec(600, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(16, MeasureSpec.EXACTLY))
            indicator.layout(0, 0, 600, 16)
            val bitmap = Bitmap.createBitmap(600, 16, Bitmap.Config.ARGB_8888)
            fun assertSegment(from: Int, to: Int, count: Int, progress: Float, first: Int, last: Int) {
                bitmap.eraseColor(Color.TRANSPARENT)
                indicator.showProgress(from, to, progress, count)
                indicator.draw(Canvas(bitmap))
                val occupied = (0 until 600).filter { Color.alpha(bitmap.getPixel(it, 15)) != 0 }
                assertEquals((first..last).toList(), occupied)
                assertTrue(Color.alpha(bitmap.getPixel(first, 15)) in 1..254)
            }
            assertFalse(indicator.isClickable)
            assertFalse(indicator.isFocusable)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, indicator.importantForAccessibility)
            indicator.mode = PageIndicator.LINE
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                indicator.layoutDirection = direction
                assertSegment(0, 0, 1, 0f, 0, 599)
                assertSegment(0, 1, 2, 0.5f, 150, 449)
                val start = if (direction == View.LAYOUT_DIRECTION_LTR) 180 else 300
                assertSegment(1, 2, 5, 0.5f, start, start + 119)
            }
            indicator.mode = PageIndicator.NONE
            bitmap.eraseColor(Color.TRANSPARENT)
            indicator.showProgress(0, 1, 0.5f, 2)
            indicator.draw(Canvas(bitmap))
            assertTrue((0 until 600).all { Color.alpha(bitmap.getPixel(it, 15)) == 0 })
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(check)
        check.get()
    }

    @Test
    fun laterMovementCancelsAnOlderFadeAndIdleEventuallyHidesTheDecoration() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val indicator = it.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                indicator.mode = PageIndicator.LINE
                indicator.showProgress(0, 1, 0.25f, 2)
                indicator.finish()
            }
            SystemClock.sleep(400)
            scenario.onActivity {
                it.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                    .showProgress(0, 1, 0.75f, 2)
            }
            SystemClock.sleep(500)
            scenario.onActivity {
                val indicator = it.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                assertEquals("Old fade must not hide a new drag", View.VISIBLE, indicator.visibility)
                indicator.finish()
            }
            val deadline = SystemClock.uptimeMillis() + 4_000
            var hidden = false
            while (!hidden && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(50)
                scenario.onActivity {
                    hidden = it.findViewById<View>(R.id.workspace_page_decoration).visibility == View.INVISIBLE
                }
            }
            assertTrue("Idle decoration must disappear", hidden)
            scenario.onActivity {
                val indicator = it.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                indicator.showProgress(0, 1, 0.5f, 2)
                indicator.finish()
                indicator.hideNow()
                assertEquals(View.INVISIBLE, indicator.visibility)

                indicator.showProgress(0, 1, 0.5f, 2)
                indicator.finish()
                val parent = indicator.parent as ViewGroup
                val index = parent.indexOfChild(indicator)
                val layoutParams = indicator.layoutParams
                parent.removeView(indicator)
                assertEquals(View.INVISIBLE, indicator.visibility)
                parent.addView(indicator, index, layoutParams)
                indicator.showProgress(0, 1, 0.75f, 2)
            }
            SystemClock.sleep(900)
            scenario.onActivity {
                val indicator = it.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                assertEquals("Detached callback must not hide reattached progress", View.VISIBLE, indicator.visibility)
                indicator.finish()
            }
            SystemClock.sleep(400)
            scenario.onActivity {
                it.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                    .bind(0, 3)
            }
            SystemClock.sleep(400)
            scenario.onActivity {
                val indicator = it.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                assertEquals("Old page count fade must not hide updated progress", View.VISIBLE, indicator.visibility)
                indicator.hideNow()
            }
        }
    }

    @Test
    fun hiddenNavigationAndDecorationNeverStealWorkspaceTouches() {
        val check = FutureTask<Unit> {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val root = LayoutInflater.from(context).inflate(R.layout.activity_home, null) as ViewGroup
            val workspace = root.findViewById<View>(R.id.workspace)
            val controls = root.findViewById<View>(R.id.workspace_page_controls)
            val indicator = root.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
            root.findViewById<View>(R.id.home_dock_area).visibility = View.GONE
            root.findViewById<View>(R.id.drawer).visibility = View.GONE
            controls.visibility = View.GONE
            root.measure(MeasureSpec.makeMeasureSpec(600, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(800, MeasureSpec.EXACTLY))
            root.layout(0, 0, 600, 800)
            var downs = 0
            workspace.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) downs++
                true
            }
            for (style in listOf(PageIndicator.LINE, PageIndicator.NONE)) {
                indicator.mode = style
                indicator.showProgress(0, 1, 0.5f, 2)
                val time = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(time, time, action, 300f, 792f, 0)
                    try { root.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            assertEquals(2, downs)
            assertEquals(View.GONE, controls.visibility)
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(check)
        check.get()
    }

    @Test
    fun allEssentialTargetsFitAtMaximumPagesAndStackWhenNarrow() {
        val checkLayout = FutureTask<Unit> {
            val context = ApplicationProvider.getApplicationContext<Context>()
                .createConfigurationContext(Configuration().apply {
                    fontScale = 2f
                    densityDpi = 160
                })
            val root = LayoutInflater.from(context).inflate(R.layout.activity_home, null) as ViewGroup
            val controls = root.findViewById<ViewGroup>(R.id.home_controls)
            val picker = root.findViewById<WorkspacePageIndicator>(R.id.workspace_page_indicator)
            val previous = root.findViewById<View>(R.id.workspace_previous_page)
            val next = root.findViewById<View>(R.id.workspace_next_page)
            root.findViewById<View>(R.id.workspace_page_controls).visibility = View.VISIBLE
            picker.bind(MAX_WORKSPACE_PAGES - 1, MAX_WORKSPACE_PAGES)

            val density = context.resources.displayMetrics.density
            fun layout(widthDp: Int) {
                val width = (widthDp * density).roundToInt()
                val height = (640 * density).roundToInt()
                root.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, width, height)
                assertTrue("Control row extends outside Home", controls.left >= 0 && controls.right <= root.width)
            }
            val bounds = Rect()
            val target = (48 * density).roundToInt()
            fun assertContained(view: View) {
                view.getDrawingRect(bounds)
                controls.offsetDescendantRectToMyCoords(view, bounds)
                assertTrue("Touch target $bounds is smaller than 48 dp", bounds.width() >= target && bounds.height() >= target)
                assertTrue("Touch target $bounds is clipped", Rect(0, 0, controls.width, controls.height).contains(bounds))
            }

            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                root.layoutDirection = direction
                for (width in listOf(100)) {
                    layout(width)
                    assertEquals(direction, controls.layoutDirection)
                    assertEquals(View.VISIBLE, previous.visibility)
                    assertEquals(View.VISIBLE, next.visibility)
                    listOf(previous, picker, next).forEach(::assertContained)
                    assertTrue("Control row is shorter than three targets", controls.height >= 3 * target)
                }

                for (width in listOf(184, 220, 320)) {
                    layout(width)
                    assertEquals(View.VISIBLE, previous.visibility)
                    assertEquals(View.VISIBLE, next.visibility)
                    listOf(previous, picker, next).forEach(::assertContained)
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(checkLayout)
        checkLayout.get()
    }
}
