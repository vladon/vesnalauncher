package dev.vladon.vesna.launcher.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.PageTransition
import dev.vladon.vesna.launcher.settings.WallpaperScroll
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageEffectsTest {
    @Test
    fun eachEffectReachesCleanEndpointsInBothDirections() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val outgoing = View(context)
        val incoming = View(context)
        for (direction in listOf(-1, 1)) for (effect in PageTransition.entries) {
            applyWorkspacePageEffect(effect, 0f, direction, 200f, 70f, outgoing, incoming)
            assertEquals("$effect outgoing x", 0f, outgoing.translationX, 0.001f)
            assertEquals("$effect outgoing scale", 1f, outgoing.scaleX, 0.001f)
            assertEquals("$effect outgoing rotation", 0f, outgoing.rotationY, 0.001f)
            assertEquals("$effect outgoing alpha", 1f, outgoing.alpha, 0.001f)
            applyWorkspacePageEffect(effect, 1f, direction, 200f, 70f, outgoing, incoming)
            assertEquals("$effect incoming x", 0f, incoming.translationX, 0.001f)
            assertEquals("$effect incoming scale", 1f, incoming.scaleX, 0.001f)
            assertEquals("$effect incoming X rotation", 0f, incoming.rotationX, 0.001f)
            assertEquals("$effect incoming Y rotation", 0f, incoming.rotationY, 0.001f)
            assertEquals("$effect incoming alpha", 1f, incoming.alpha, 0.001f)
        }
    }

    @Test
    fun effectsHaveDistinctMidpointsAndFlipNeverShowsABackFace() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val out = View(context)
        val incoming = View(context)
        applyWorkspacePageEffect(PageTransition.SIMPLE, 0.5f, -1, 200f, 70f, out, incoming)
        assertEquals(-100f, out.translationX, 0.001f)
        assertEquals(100f, incoming.translationX, 0.001f)
        applyWorkspacePageEffect(PageTransition.CUBE, 0.5f, -1, 200f, 70f, out, incoming)
        assertEquals(200f, out.pivotX, 0.001f)
        assertEquals(0f, incoming.pivotX, 0.001f)
        assertEquals(45f, out.rotationY, 0.001f)
        applyWorkspacePageEffect(PageTransition.CARD_STACK, 0.5f, -1, 200f, 70f, out, incoming)
        assertEquals(0f, incoming.translationX, 0.001f)
        assertEquals(0.9f, incoming.scaleX, 0.001f)
        assertEquals(0.5f, incoming.alpha, 0.001f)
        applyWorkspacePageEffect(PageTransition.TABLET, 0.5f, 1, 200f, 70f, out, incoming)
        assertEquals(-15f, out.rotationY, 0.001f)
        applyWorkspacePageEffect(PageTransition.REVOLVING_DOOR, 0.5f, 1, 200f, 70f, out, incoming)
        assertEquals(0f, out.translationX, 0.001f)
        assertEquals(0.5f, out.alpha, 0.001f)
        for (effect in listOf(PageTransition.FLIP, PageTransition.FLIP_VERTICAL)) {
            applyWorkspacePageEffect(effect, 0.49f, 1, 200f, 70f, out, incoming)
            assertEquals(1f, out.alpha, 0.001f)
            assertEquals(0f, incoming.alpha, 0.001f)
            applyWorkspacePageEffect(effect, 0.5f, 1, 200f, 70f, out, incoming)
            assertEquals(0f, out.alpha, 0.001f)
            assertEquals(1f, incoming.alpha, 0.001f)
            assertEquals(70f, incoming.pivotY, 0.001f)
        }
        applyWorkspacePageEffect(PageTransition.IN_AND_OUT, 0.5f, 1, 200f, 70f, out, incoming)
        assertEquals(0.6f, out.scaleX, 0.001f)
        assertEquals(0.6f, incoming.scaleX, 0.001f)
    }

    @Test
    fun wallpaperScrollModeMath() {
        val pages = listOf(11L, 12L, 13L)
        assertEquals(0.125f, workspaceWallpaperOffset(pages, 11L, 12L, .25f, false, WallpaperScroll.ON), .001f)
        assertEquals(0.875f, workspaceWallpaperOffset(pages, 11L, 12L, .25f, true, WallpaperScroll.ON), .001f)
        assertEquals(0.875f, workspaceWallpaperOffset(pages, 11L, 12L, .25f, false, WallpaperScroll.REVERSE), .001f)
        assertEquals(0.125f, workspaceWallpaperOffset(pages, 11L, 12L, .25f, true, WallpaperScroll.REVERSE), .001f)
        assertEquals(0.5f, workspaceWallpaperOffset(pages, 11L, 12L, .25f, false, WallpaperScroll.OFF), .001f)

        data class Case(val pages: List<Long>, val original: Long, val target: Long?, val progress: Float, val expected: Float)
        val cases = listOf(
            Case(pages, 11L, 12L, 0f, 0f),
            Case(pages, 11L, 12L, 1f, .5f),
            Case(pages, 12L, 13L, 1f, 1f),
            Case(listOf(11L, 12L), 11L, 12L, 0f, 0f),
            Case(listOf(11L, 12L), 11L, 12L, .5f, .5f),
            Case(listOf(11L, 12L), 11L, 12L, 1f, 1f),
            Case(pages, 13L, 11L, .25f, .75f),
            Case(pages, 11L, 13L, .25f, .25f),
            Case(pages, 11L, 12L, -1f, 0f),
            Case(pages, 11L, 12L, 2f, .5f),
            Case(pages, 12L, null, .75f, .5f),
            Case(pages, 13L, 99L, .75f, 1f)
        )
        for (case in cases) for (rtl in listOf(false, true)) {
            val on = workspaceWallpaperOffset(case.pages, case.original, case.target, case.progress, rtl, WallpaperScroll.ON)
            val reverse = workspaceWallpaperOffset(case.pages, case.original, case.target, case.progress, rtl, WallpaperScroll.REVERSE)
            val off = workspaceWallpaperOffset(case.pages, case.original, case.target, case.progress, rtl, WallpaperScroll.OFF)
            assertEquals(if (rtl) 1f - case.expected else case.expected, on, .001f)
            assertEquals(1f - on, reverse, .001f)
            assertEquals(.5f, off, .001f)
        }
        for (mode in WallpaperScroll.entries) for (rtl in listOf(false, true)) {
            assertEquals(.5f, workspaceWallpaperOffset(emptyList(), 11L, 12L, .25f, rtl, mode), .001f)
            assertEquals(.5f, workspaceWallpaperOffset(listOf(11L), 11L, null, .25f, rtl, mode), .001f)
            assertEquals(.5f, workspaceWallpaperOffset(pages, 99L, 12L, .25f, rtl, mode), .001f)
        }
    }

    @Test
    fun previewSnapshotsOrdinaryWidgetsWithoutReplacingTheLiveWorkspace() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val widget = WidgetEntity(id = 42, appWidgetId = 7, providerPackage = "example", providerClass = "Example",
            pageId = 2, cellIndex = 0, spanX = 1, spanY = 1)
        val state = LauncherUiState(workspaceCells = mapOf(0 to CellContent.WidgetCell(widget)), activePageId = 2)
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val workspace = WorkspaceView(context).apply {
                layoutDirection = direction
                setPadding(7, 11, 19, 23)
                setWorkspacePadding(8, 24)
                widgetCanAttach = { true }
            }
            workspace.measure(View.MeasureSpec.makeMeasureSpec(241, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(403, View.MeasureSpec.EXACTLY))
            workspace.layout(0, 0, 241, 403)
            val bitmap = workspace.capturePageBitmapFor(state) { View(context).apply { setBackgroundColor(Color.MAGENTA) } }
            assertEquals("Capturing a preview must not replace the live page", 0, workspace.childCount)
            workspace.widgetViewProvider = { View(context).apply { setBackgroundColor(Color.MAGENTA) } }
            workspace.bind(state.grid, state.workspaceCells)
            workspace.measure(View.MeasureSpec.makeMeasureSpec(241, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(403, View.MeasureSpec.EXACTLY))
            workspace.layout(0, 0, 241, 403)
            val live = workspace.capturePageBitmap()
            try {
                assertTrue("A padded adjacent page must match the live page in either direction", bitmap.sameAs(live))
                assertTrue("The widget's real view should be drawn in the adjacent page snapshot",
                    (0 until bitmap.height).any { y -> (0 until bitmap.width).any { x -> bitmap.getPixel(x, y) == Color.MAGENTA } })
            } finally {
                live.recycle()
                bitmap.recycle()
            }
        }
    }

    @Test
    fun adjacentPageSnapshotUsesLiveHomeIconScaleInBothDirections() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = LauncherApp(AppKey("test.snapshot.scale", "Main"), "Favorite", ColorDrawable(Color.RED))
        val state = LauncherUiState(workspaceCells = mapOf(0 to CellContent.App(app)))
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val workspace = WorkspaceView(context).apply { layoutDirection = direction }
            var previousWidth = 0
            for (scale in listOf(.8f, 1.3f)) {
                workspace.iconScale = scale
                workspace.bind(state.grid, state.workspaceCells)
                workspace.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
                workspace.layout(0, 0, 480, 600)
                val width = workspace.getChildAt(0).findViewById<View>(R.id.app_icon).layoutParams.width
                assertTrue(width > previousWidth)
                previousWidth = width
                val preview = workspace.capturePageBitmapFor(state) { null }
                val live = workspace.capturePageBitmap()
                try {
                    assertTrue("Adjacent snapshot must retain the current icon size in either direction", preview.sameAs(live))
                } finally {
                    preview.recycle()
                    live.recycle()
                }
            }
        }
    }

    @Test
    fun hidingTheLivePageDoesNotDrawItTwiceOrDetachItsTouchStream() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val workspace = WorkspaceView(context)
        val widget = WidgetEntity(id = 1, appWidgetId = 7, providerPackage = "example", providerClass = "Example",
            pageId = 1, cellIndex = 0, spanX = 1, spanY = 1)
        workspace.widgetViewProvider = { View(context).apply { setBackgroundColor(Color.MAGENTA) } }
        workspace.widgetCanAttach = { true }
        workspace.bind(dev.vladon.vesna.launcher.workspace.GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(widget)))
        workspace.measure(View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
        workspace.layout(0, 0, 240, 400)
        val visible = workspace.capturePageBitmap()
        assertTrue((0 until visible.height).any { y ->
            (0 until visible.width).any { x -> visible.getPixel(x, y) == Color.MAGENTA }
        })
        visible.recycle()
        workspace.suppressPageDrawing = true
        val hidden = workspace.capturePageBitmap()
        assertTrue((0 until hidden.height).all { y ->
            (0 until hidden.width).all { x -> hidden.getPixel(x, y) == Color.TRANSPARENT }
        })
        hidden.recycle()
        var accessibilityClicks = 0
        workspace.onGestureOpenDrawer = { accessibilityClicks++ }
        assertTrue(workspace.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(1, accessibilityClicks)
        val endings = mutableListOf<Boolean>()
        workspace.onPageDragEnd = { _, completed -> endings += completed }
        val now = SystemClock.uptimeMillis()
        for ((action, x) in listOf(MotionEvent.ACTION_DOWN to 180f, MotionEvent.ACTION_MOVE to 60f, MotionEvent.ACTION_UP to 60f)) {
            val event = MotionEvent.obtain(now, now + 20, action, x, 300f, 0)
            try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        assertEquals(listOf(true), endings)
    }

    private fun onMain(action: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(action) }
        result!!.getOrThrow()
    }
}
