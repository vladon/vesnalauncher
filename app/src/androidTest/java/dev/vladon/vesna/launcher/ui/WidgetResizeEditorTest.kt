package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import dev.vladon.vesna.launcher.workspace.WidgetHostManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WidgetResizeEditorTest {
    private class RecordingHost(context: Context) : AppWidgetHostView(context) {
        var options: Bundle? = null
        override fun updateAppWidgetOptions(options: Bundle) {
            this.options = Bundle(options)
        }
    }

    private class Harness(
        initial: WidgetEntity = widget(),
        rtl: Boolean = false,
        blocker: WidgetEntity? = null,
    ) {
        private val app = ApplicationProvider.getApplicationContext<Context>()
        private val portrait = Configuration(app.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_PORTRAIT
        }
        val context: Context = ContextThemeWrapper(app.createConfigurationContext(portrait), R.style.Theme_Vesna_Chrome)
        val grid = GridCanvas(5, 5)
        val cellSize = (100 * context.resources.displayMetrics.density).roundToInt()
        val info = requireNotNull(
            AppWidgetManager.getInstance(app).getInstalledProvidersForPackage(app.packageName, Process.myUserHandle())
                .firstOrNull { it.provider == ComponentName(app, WidgetFixtureProvider::class.java) }
        ).clone().apply {
            resizeMode = AppWidgetProviderInfo.RESIZE_BOTH
            minWidth = 1
            minHeight = 1
            minResizeWidth = 1
            minResizeHeight = 1
            if (Build.VERSION.SDK_INT >= 31) {
                maxResizeWidth = 0
                maxResizeHeight = 0
            }
        }
        val workspace = WorkspaceView(context)
        val hosts = mutableMapOf<Int, RecordingHost>()
        var current = initial
        var obstacle = blocker
        var locked = false
        val commits = mutableListOf<Pair<WidgetEntity, WidgetEntity>>()
        private var downTime = 0L
        private var eventTime = 0L

        init {
            workspace.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            workspace.isLayoutLocked = { locked }
            workspace.widgetCanAttach = { true }
            workspace.widgetViewProvider = { widget -> hosts.getOrPut(widget.appWidgetId) {
                RecordingHost(context).apply {
                    setAppWidget(widget.appWidgetId, info)
                    updateAppWidget(RemoteViews("android", android.R.layout.simple_list_item_1).apply {
                        setTextViewText(android.R.id.text1, "live widget content")
                    })
                }
            } }
            workspace.onWidgetSizeChanged = { host, width, height -> WidgetHostManager.updateSize(host, width, height) }
            workspace.onWidgetResizeCommit = { expected, next, done ->
                commits += expected to next
                current = next
                bind()
                done(true)
            }
            bind()
            layout()
        }

        fun bind() {
            val cells = mutableMapOf(current.cellIndex to CellContent.WidgetCell(current))
            obstacle?.let { cells[it.cellIndex] = CellContent.WidgetCell(it) }
            workspace.bind(grid, cells)
        }

        fun layout() {
            val spec = View.MeasureSpec.makeMeasureSpec(cellSize * 5, View.MeasureSpec.EXACTLY)
            workspace.measure(spec, spec)
            workspace.layout(0, 0, cellSize * 5, cellSize * 5)
        }

        fun begin(canConfigure: Boolean = false) {
            assertTrue(workspace.beginWidgetResize(current, info, canConfigure))
        }

        fun child(): WidgetCellView = workspace.findChildForCell(current.cellIndex) as WidgetCellView
        fun host(): RecordingHost = hosts.getValue(current.appWidgetId)

        fun send(action: Int, x: Float, y: Float) {
            if (action == MotionEvent.ACTION_DOWN) {
                downTime = SystemClock.uptimeMillis()
                eventTime = downTime
            } else eventTime += 20
            val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
            try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
        }

        fun edgePoint(edge: WidgetResizeEdge): Pair<Float, Float> {
            val child = child()
            return when (edge) {
                WidgetResizeEdge.LEFT -> child.left.toFloat() to (child.top + child.bottom) / 2f
                WidgetResizeEdge.RIGHT -> child.right.toFloat() to (child.top + child.bottom) / 2f
                WidgetResizeEdge.TOP -> (child.left + child.right) / 2f to child.top.toFloat()
                WidgetResizeEdge.BOTTOM -> (child.left + child.right) / 2f to child.bottom.toFloat()
            }
        }

        fun drag(edge: WidgetResizeEdge, delta: Int, finish: Int = MotionEvent.ACTION_UP) {
            val (x, y) = edgePoint(edge)
            val horizontal = edge == WidgetResizeEdge.LEFT || edge == WidgetResizeEdge.RIGHT
            val x2 = x + if (horizontal) delta * cellSize else 0
            val y2 = y + if (horizontal) 0 else delta * cellSize
            send(MotionEvent.ACTION_DOWN, x, y)
            send(MotionEvent.ACTION_MOVE, x2, y2)
            layout()
            send(finish, x2, y2)
            layout()
        }
    }

    @Test fun holdingTheFarCellCancelsProviderTapAndMovesRelativeToTheAnchor() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (rtl in listOf(false, true)) {
            lateinit var h: Harness
            var x = 0f
            var y = 0f
            var releases = 0
            var cancels = 0
            var menus = 0
            val moves = mutableListOf<Int>()
            instrumentation.runOnMainSync {
                h = Harness(rtl = rtl)
                val cell = h.child()
                x = if (rtl) cell.left + h.cellSize / 2f else cell.right - h.cellSize / 2f
                y = cell.bottom - h.cellSize / 2f
                h.host().setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_UP -> releases++
                        MotionEvent.ACTION_CANCEL -> cancels++
                    }
                    true
                }
                h.workspace.onWidgetOptions = { item, anchor ->
                    assertSame(cell, anchor)
                    assertEquals(h.current, item)
                    menus++
                }
                h.workspace.onWidgetMoveCellPicked = { _, target -> moves.add(target) }
                h.send(MotionEvent.ACTION_DOWN, x, y)
                h.send(MotionEvent.ACTION_UP, x, y)
                assertEquals(1, releases)
            }
            for (step in 0..2) {
                val armed = java.util.concurrent.CountDownLatch(1)
                instrumentation.runOnMainSync {
                    val cell = h.child()
                    val start = requireNotNull(cell.onWidgetLongPress)
                    cell.onWidgetLongPress = {
                        cell.onWidgetLongPress = start
                        start()
                        armed.countDown()
                    }
                    h.send(MotionEvent.ACTION_DOWN, x, y)
                }
                assertTrue(armed.await(3, java.util.concurrent.TimeUnit.SECONDS))
                instrumentation.runOnMainSync {
                    val end = if (step == 0) x else x + h.cellSize * if (rtl) -1 else 1
                    if (step != 0) h.send(MotionEvent.ACTION_MOVE, end, y)
                    h.send(if (step == 2) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, end, y)
                    assertEquals(1, releases)
                    assertEquals(step + 1, cancels)
                    assertEquals(1, menus)
                    assertEquals(if (step == 0) emptyList<Int>() else listOf(h.current.cellIndex + 1), moves)
                }
            }
        }
    }

    @Test fun eachPhysicalEdgeSnapsAndKeepsTheLiveRemoteViewsInLtrAndRtl() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (rtl in listOf(false, true)) {
                for (edge in WidgetResizeEdge.entries) {
                    val h = Harness(rtl = rtl)
                    val originalCell = h.child()
                    val host = h.host()
                    val content = host.findViewById<TextView>(android.R.id.text1)
                    assertEquals("live widget content", content.text.toString())
                    h.begin()
                    val delta = if (edge == WidgetResizeEdge.LEFT || edge == WidgetResizeEdge.TOP) -1 else 1
                    h.drag(edge, delta)
                    val original = widget()
                    val expected = when (edge) {
                        WidgetResizeEdge.LEFT -> if (rtl) original.copy(spanX = 3) else original.copy(cellIndex = 5, spanX = 3)
                        WidgetResizeEdge.RIGHT -> if (rtl) original.copy(cellIndex = 5, spanX = 3) else original.copy(spanX = 3)
                        WidgetResizeEdge.TOP -> original.copy(cellIndex = 1, spanY = 3)
                        WidgetResizeEdge.BOTTOM -> original.copy(spanY = 3)
                    }
                    assertEquals("$edge, rtl=$rtl", expected, h.current)
                    assertEquals(1, h.commits.size)
                    assertSame(originalCell, h.child())
                    assertSame(host, h.child().getChildAt(0))
                    assertSame(content, host.findViewById<TextView>(android.R.id.text1))
                    assertEquals("live widget content", content.text.toString())
                }
            }
        }
    }

    @Test fun onlyActiveScreenEdgeHandlesTakePriorityOverSystemBack() {
        if (Build.VERSION.SDK_INT < 29) return
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness(initial = widget().copy(cellIndex = 5, spanX = 5, spanY = 1))
            h.info.resizeMode = AppWidgetProviderInfo.RESIZE_HORIZONTAL
            h.begin()
            val right = h.workspace.width - 1
            val middle = (h.child().top + h.child().bottom) / 2
            fun excluded(x: Int, y: Int) = h.workspace.systemGestureExclusionRects.any { it.contains(x, y) }
            assertTrue(excluded(0, middle))
            assertTrue(excluded(right, middle))
            assertFalse(excluded(right, h.child().top))
            assertFalse(excluded(right / 2, middle))
            h.drag(WidgetResizeEdge.RIGHT, -1)
            assertEquals(4, h.current.spanX)
            assertFalse(excluded(right, middle))
            assertTrue(excluded(0, middle))
            h.workspace.endWidgetResize()
            assertTrue(h.workspace.systemGestureExclusionRects.isEmpty())
        }
    }

    @Test fun previewIsLiveButCancelAndOutsideKeepTheCommittedRectangle() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            h.begin()
            val child = h.child()
            val host = h.host()
            val originalOptions = Bundle(requireNotNull(host.options))
            val oldWidth = child.width
            val (x, y) = h.edgePoint(WidgetResizeEdge.RIGHT)
            h.send(MotionEvent.ACTION_DOWN, x, y)
            h.send(MotionEvent.ACTION_MOVE, x + h.cellSize, y)
            h.layout()
            assertEquals(oldWidth + h.cellSize, child.width)
            assertSame(host, child.getChildAt(0))
            assertEquals(originalOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                host.options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
            h.send(MotionEvent.ACTION_CANCEL, x + h.cellSize, y)
            h.layout()
            assertEquals(oldWidth, child.width)
            assertEquals(widget(), h.current)
            assertTrue(h.commits.isEmpty())
            h.send(MotionEvent.ACTION_DOWN, x, y)
            h.send(MotionEvent.ACTION_MOVE, x + h.cellSize, y)
            h.workspace.endWidgetResize()
            h.layout()
            assertEquals(oldWidth, child.width)
            assertTrue(h.commits.isEmpty())
            assertEquals(widget(), h.current)
            h.begin()
            h.send(MotionEvent.ACTION_DOWN, h.cellSize * 4.5f, h.cellSize * 4.5f)
            h.send(MotionEvent.ACTION_UP, h.cellSize * 4.5f, h.cellSize * 4.5f)
            assertFalse(h.workspace.isWidgetResizing)
            assertEquals(widget(), h.current)
        }
    }

    @Test fun collisionLockAndStaleSourceCannotCommit() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val blocked = Harness(blocker = widget().copy(id = 2, appWidgetId = -1002, cellIndex = 5, spanX = 1, spanY = 1))
            blocked.begin()
            blocked.drag(WidgetResizeEdge.LEFT, -1)
            assertEquals(widget(), blocked.current)
            assertTrue(blocked.commits.isEmpty())

            val locked = Harness()
            locked.begin()
            val (lockedX, lockedY) = locked.edgePoint(WidgetResizeEdge.RIGHT)
            locked.send(MotionEvent.ACTION_DOWN, lockedX, lockedY)
            locked.send(MotionEvent.ACTION_MOVE, lockedX + locked.cellSize, lockedY)
            locked.locked = true
            locked.send(MotionEvent.ACTION_UP, lockedX + locked.cellSize, lockedY)
            assertFalse(locked.workspace.isWidgetResizing)
            assertEquals(widget(), locked.current)
            assertTrue(locked.commits.isEmpty())

            val occupied = Harness()
            occupied.begin()
            val (occupiedX, occupiedY) = occupied.edgePoint(WidgetResizeEdge.RIGHT)
            occupied.send(MotionEvent.ACTION_DOWN, occupiedX, occupiedY)
            occupied.send(MotionEvent.ACTION_MOVE, occupiedX + occupied.cellSize, occupiedY)
            occupied.obstacle = widget().copy(id = 2, appWidgetId = -1002, cellIndex = 8, spanX = 1, spanY = 1)
            occupied.bind()
            occupied.send(MotionEvent.ACTION_UP, occupiedX + occupied.cellSize, occupiedY)
            assertTrue(occupied.commits.isEmpty())
            assertEquals(widget(), occupied.current)

            val stale = Harness()
            stale.begin()
            val (x, y) = stale.edgePoint(WidgetResizeEdge.RIGHT)
            stale.send(MotionEvent.ACTION_DOWN, x, y)
            stale.send(MotionEvent.ACTION_MOVE, x + stale.cellSize, y)
            stale.current = stale.current.copy(cellIndex = 7)
            stale.bind()
            stale.send(MotionEvent.ACTION_UP, x + stale.cellSize, y)
            assertFalse(stale.workspace.isWidgetResizing)
            assertTrue(stale.commits.isEmpty())
            assertEquals(7, stale.current.cellIndex)
        }
    }

    @Test fun allowWidgetOverlapOnResizeControlsExpansionOverAnotherWidget() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val blocker = widget().copy(id = 2, appWidgetId = -1002, cellIndex = 8, spanX = 1, spanY = 1)
            val rejected = Harness(blocker = blocker)
            rejected.workspace.allowWidgetOverlapOnResize = { false }
            rejected.begin()
            rejected.drag(WidgetResizeEdge.RIGHT, 1)
            assertEquals(widget(), rejected.current)
            assertTrue(rejected.commits.isEmpty())

            val accepted = Harness(blocker = blocker)
            accepted.workspace.allowWidgetOverlapOnResize = { true }
            accepted.begin()
            accepted.drag(WidgetResizeEdge.RIGHT, 1)
            assertEquals(widget().copy(spanX = 3), accepted.current)
            assertEquals(1, accepted.commits.size)
        }
    }

    @Test fun resizeUsesPaddedStridesAndKeepsTheLiveHostInBothDirections() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (rtl in listOf(false, true)) {
                val h = Harness(rtl = rtl)
                h.workspace.setWorkspacePadding(8, 24)
                h.layout()
                val host = h.host()
                val width = h.child().width
                h.begin()
                h.drag(WidgetResizeEdge.RIGHT, 1)
                assertEquals(if (rtl) widget().copy(cellIndex = 5, spanX = 3) else widget().copy(spanX = 3), h.current)
                assertEquals(1, h.commits.size)
                assertSame(host, h.child().getChildAt(0))
                assertTrue(h.child().width > width)
                assertTrue(requireNotNull(host.options).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) > 0)
            }
        }
    }

    @Test fun paddingUpdatesHostSizeAndCancelsAnActiveResizeWithoutCommitting() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (rtl in listOf(false, true)) {
                val h = Harness(rtl = rtl)
                val host = h.host()
                val originalWidth = h.child().width
                val originalOptions = requireNotNull(host.options).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                h.begin()
                val (x, y) = h.edgePoint(WidgetResizeEdge.RIGHT)
                h.send(MotionEvent.ACTION_DOWN, x, y)
                h.send(MotionEvent.ACTION_MOVE, x + h.cellSize, y)
                h.workspace.setWorkspacePadding(24, 8)
                h.layout()
                h.send(MotionEvent.ACTION_UP, x + h.cellSize, y)
                assertFalse(h.workspace.isWidgetResizing)
                assertTrue(h.commits.isEmpty())
                assertEquals(widget(), h.current)
                assertSame(host, h.child().getChildAt(0))
                assertTrue(h.child().width < originalWidth)
                assertTrue(requireNotNull(host.options).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) < originalOptions)
            }
        }
    }

    @Test fun ownershipRevocationAfterHostAttachmentPreventsResize() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            h.workspace.widgetCanAttach = { false }
            assertFalse(h.workspace.beginWidgetResize(h.current, h.info, false))
            assertFalse(h.workspace.isWidgetResizing)
            assertTrue(h.commits.isEmpty())
        }
    }

    @Test fun providerAxisAndPixelLimitsConstrainResizeIncludingRtl() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            h.info.resizeMode = AppWidgetProviderInfo.RESIZE_NONE
            assertFalse(h.workspace.beginWidgetResize(h.current, h.info, false))
            val size = h.cellSize
            val info = h.info.apply {
                resizeMode = AppWidgetProviderInfo.RESIZE_HORIZONTAL
                minWidth = size * 2
                minResizeWidth = size * 2
                if (Build.VERSION.SDK_INT >= 31) maxResizeWidth = size * 3
            }
            val original = widget()
            fun resize(edge: WidgetResizeEdge, delta: Int, rtl: Boolean = false) = resizeWidgetEdge(
                original, h.grid, info, edge, delta, rtl, size, size, 0, 0,
            )
            assertEquals(original, resize(WidgetResizeEdge.TOP, -1))
            assertEquals(original, resize(WidgetResizeEdge.LEFT, 1))
            assertEquals(original.copy(cellIndex = 5, spanX = 3), resize(WidgetResizeEdge.LEFT, -10))
            assertEquals(original.copy(cellIndex = 5, spanX = 3), resize(WidgetResizeEdge.RIGHT, 1, rtl = true))
            if (Build.VERSION.SDK_INT >= 31) {
                assertEquals(original.copy(spanX = 3), resize(WidgetResizeEdge.RIGHT, 10))
                val oversized = original.copy(cellIndex = 5, spanX = 4)
                assertEquals(oversized, resizeWidgetEdge(oversized, h.grid, info, WidgetResizeEdge.RIGHT, 1,
                    false, size, size, 0, 0))
                assertEquals(oversized.copy(spanX = 3), resizeWidgetEdge(oversized, h.grid, info, WidgetResizeEdge.RIGHT, -1,
                    false, size, size, 0, 0))
            }
            val boundary = original.copy(cellIndex = 0)
            assertEquals(boundary, resizeWidgetEdge(boundary, h.grid, info, WidgetResizeEdge.LEFT, -1,
                false, size, size, 0, 0))
            info.minWidth = Int.MAX_VALUE
            info.minResizeWidth = Int.MAX_VALUE
            if (Build.VERSION.SDK_INT >= 31) info.maxResizeWidth = 0
            assertEquals(original, resize(WidgetResizeEdge.RIGHT, 1))
        }
    }

    @Test fun accessibilityActionsMatchProviderAxesAndNormalProviderTapsReturnAfterEditing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var taps = 0
        lateinit var h: Harness
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                h = Harness()
                activity.setContentView(FrameLayout(activity).apply {
                    addView(h.workspace, FrameLayout.LayoutParams(h.cellSize * 5, h.cellSize * 5))
                })
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertTrue("Widget workspace must be attached for Android to deliver posted clicks",
                    h.workspace.isAttachedToWindow)
                h.info.resizeMode = AppWidgetProviderInfo.RESIZE_HORIZONTAL
                h.begin()
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, h.child().importantForAccessibility)
                val actions = h.workspace.createAccessibilityNodeInfo().actionList.map { it.id }
                assertTrue(R.id.widget_resize_left_expand in actions)
                assertTrue(R.id.widget_resize_right_shrink in actions)
                assertFalse(R.id.widget_resize_top_expand in actions)
                assertFalse(R.id.widget_resize_configure in actions)
                assertTrue(h.workspace.performAccessibilityAction(R.id.widget_resize_left_expand, null))
                h.layout()
                assertEquals(widget().copy(cellIndex = 5, spanX = 3), h.current)
                assertTrue(h.workspace.performAccessibilityAction(R.id.widget_resize_done, null))
                assertFalse(h.child().importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
                assertFalse(h.workspace.isWidgetResizing)

                val content = h.host().findViewById<TextView>(android.R.id.text1)
                assertTrue(content.isAttachedToWindow)
                content.setOnClickListener { taps++ }
                val bounds = Rect(0, 0, content.width, content.height)
                h.workspace.offsetDescendantRectToMyCoords(content, bounds)
                assertTrue("Provider content must have laid-out bounds", !bounds.isEmpty)
                h.send(MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY())
                h.send(MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY())
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertEquals("The live provider child should receive the tap", 1, taps) }
        }
    }

    @Test fun sameDirectionRtlPropertyResolutionKeepsPreviewButDirectionChangeCancelsIt() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            h.begin()
            val original = h.current
            val child = h.child()
            val host = h.host()
            val width = child.width
            val (x, y) = h.edgePoint(WidgetResizeEdge.RIGHT)
            h.send(MotionEvent.ACTION_DOWN, x, y)
            h.send(MotionEvent.ACTION_MOVE, x + h.cellSize, y)
            h.workspace.onRtlPropertiesChanged(h.workspace.layoutDirection)
            h.layout()
            assertTrue(h.workspace.isWidgetResizing)
            assertEquals(width + h.cellSize, child.width)

            h.workspace.layoutDirection = View.LAYOUT_DIRECTION_RTL
            h.layout()
            assertFalse(h.workspace.isWidgetResizing)
            assertEquals(original, h.current)
            assertEquals(width, child.width)
            assertSame(host, h.host())
            assertSame(host, h.child().getChildAt(0))
            assertTrue(h.commits.isEmpty())
        }
    }

    @Test fun rejectedCommitRestoresTheHostWithoutSendingPreviewSize() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            val child = h.child()
            val width = child.width
            val host = h.host()
            val options = host.options
            var commitCount = 0
            h.workspace.onWidgetResizeCommit = { _, _, done ->
                commitCount++
                done(false)
            }
            h.begin()
            h.drag(WidgetResizeEdge.RIGHT, 1)
            h.layout()
            assertEquals(1, commitCount)
            assertEquals(widget(), h.current)
            assertEquals(width, child.width)
            assertSame(host, h.host())
            assertSame(options, host.options)
        }
    }

    @Test fun defaultPlacementUsesProviderPixelsAndTargetCells() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            if (Build.VERSION.SDK_INT >= 31) {
                h.info.targetCellWidth = 0
                h.info.targetCellHeight = 0
            }
            h.info.minWidth = 2 * h.cellSize
            h.info.minHeight = h.cellSize
            val padding = AppWidgetHostView.getDefaultPaddingForWidget(h.context, h.info.provider, null)
            val expectedWidth = (h.info.minWidth + padding.left + padding.right + h.cellSize - 1) / h.cellSize
            val expectedHeight = (h.info.minHeight + padding.top + padding.bottom + h.cellSize - 1) / h.cellSize
            assertEquals(expectedWidth to expectedHeight, h.workspace.defaultWidgetSpans(h.info))
            if (Build.VERSION.SDK_INT >= 31) {
                h.info.targetCellWidth = 1
                h.info.targetCellHeight = 2
                assertEquals(1 to 2, h.workspace.defaultWidgetSpans(h.info))
            }
        }
    }

    @Test fun committedSizeIsSentToTheRealHostAndRecreatedFromTheSavedRectangle() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            h.begin()
            h.drag(WidgetResizeEdge.BOTTOM, 1)
            val saved = h.current
            assertEquals(widget().copy(spanY = 3), saved)
            val host = h.host()
            val options = requireNotNull(host.options)
            val density = h.context.resources.displayMetrics.density
            val padding = AppWidgetHostView.getDefaultPaddingForWidget(h.context, h.info.provider, null)
            val expectedWidth = if (Build.VERSION.SDK_INT >= 31) {
                ((h.child().width - padding.left - padding.right) / density).toInt()
            } else {
                (h.child().width / density).toInt() - ((padding.left + padding.right) / density).toInt()
            }
            val expectedHeight = if (Build.VERSION.SDK_INT >= 31) {
                ((h.child().height - padding.top - padding.bottom) / density).toInt()
            } else {
                (h.child().height / density).toInt() - ((padding.top + padding.bottom) / density).toInt()
            }
            assertEquals(expectedWidth, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
            assertEquals(expectedHeight, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
            assertEquals(expectedWidth, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH))
            assertEquals(expectedHeight, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
            if (Build.VERSION.SDK_INT >= 31) {
                val sizes = requireNotNull(options.getParcelableArrayList<android.util.SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES))
                assertEquals(1, sizes.size)
                assertEquals((h.child().width - padding.left - padding.right) / density, sizes[0].width, 0.001f)
                assertEquals((h.child().height - padding.top - padding.bottom) / density, sizes[0].height, 0.001f)
            }
            val recreated = Harness(initial = saved)
            assertEquals(h.child().width, recreated.child().width)
            assertEquals(h.child().height, recreated.child().height)
            assertEquals(expectedHeight, requireNotNull(recreated.host().options).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
            assertEquals("live widget content", recreated.host().findViewById<TextView>(android.R.id.text1).text.toString())
        }
    }

    @Test fun tinyWidgetOptionsNeverReportNegativeContentDimensions() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val h = Harness()
            h.host().options = null
            WidgetHostManager.updateSize(h.host(), 1, 1)
            val options = h.host().options
            if (options == null) {
                // The legacy API suppresses an unchanged zero-size update for an unbound ID.
                assertTrue(Build.VERSION.SDK_INT < 31)
            } else {
                listOf(
                    AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
                    AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
                    AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
                    AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
                ).forEach { key ->
                    assertEquals("$key must be zero", 0, options.getInt(key))
                }
            }
        }
    }

    private companion object {
        fun widget() = WidgetEntity(
            id = 1, appWidgetId = -1001, providerPackage = "test", providerClass = "Widget",
            pageId = 1, cellIndex = 6, spanX = 2, spanY = 2,
        )
    }
}
