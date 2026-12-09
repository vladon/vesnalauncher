package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetQuarantineGestureAndRecoveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun placeholderHoldOpensOptionsOnReleaseButNotOnCancellation() {
        val widget = widget(cell = 0)
        val options = mutableListOf<Pair<WidgetEntity, View>>()
        lateinit var workspace: WorkspaceView
        lateinit var cell: WidgetCellView
        instrumentation.runOnMainSync {
            workspace = workspaceWith(widget)
            workspace.onWidgetOptions = { selected, anchor -> options += selected to anchor }
            cell = workspace.findChildForCell(0) as WidgetCellView
            assertTrue(cell.getChildAt(0) is TextView)
        }
        val x = cell.left + cell.width / 2f
        val y = cell.top + cell.height / 2f

        hold(workspace, x, y, MotionEvent.ACTION_UP)
        assertEquals(listOf(widget to cell), options)
        hold(workspace, x, y, MotionEvent.ACTION_CANCEL)
        assertEquals(listOf(widget to cell), options)
        hold(workspace, x, y, MotionEvent.ACTION_UP)
        assertEquals(listOf(widget to cell, widget to cell), options)
    }

    @Test
    fun placeholderDragDropsWithoutOpeningTheDrawer() {
        val widget = widget(cell = 16)
        val moves = mutableListOf<Pair<WidgetEntity, Int>>()
        var drawerOpens = 0
        lateinit var workspace: WorkspaceView
        lateinit var cell: WidgetCellView
        instrumentation.runOnMainSync {
            workspace = workspaceWith(widget)
            workspace.onWidgetMoveCellPicked = { selected, target -> moves += selected to target }
            workspace.onSwipeUp = { drawerOpens++ }
            cell = workspace.findChildForCell(16) as WidgetCellView
        }
        val x = cell.left + cell.width / 2f
        val y = cell.top + cell.height / 2f
        hold(workspace, x, y, MotionEvent.ACTION_UP, x, workspace.height / 10f)

        assertEquals(listOf(widget to 0), moves)
        assertEquals(0, drawerOpens)
    }

    @Test
    fun unchangedOwnedWidgetRecoversAndInvalidatesItsHostOnRefresh() {
        instrumentation.runOnMainSync {
            val widget = widget(cell = 0).copy(ownerToken = "owned")
            var available = false
            var created = 0
            val workspace = WorkspaceView(instrumentation.targetContext).apply {
                widgetCanAttach = { available }
                widgetViewProvider = {
                    if (available) {
                        created++
                        AppWidgetHostView(context)
                    } else null
                }
            }
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(widget)))
            val cell = workspace.findChildForCell(0) as WidgetCellView
            val placeholder = cell.getChildAt(0)
            assertTrue(placeholder is TextView)

            workspace.refreshWidgetHosts()
            assertSame(placeholder, cell.getChildAt(0))
            available = true
            workspace.refreshWidgetHosts()
            val host = cell.getChildAt(0)
            assertTrue(host is AppWidgetHostView)
            assertSame(cell, workspace.findChildForCell(0))
            workspace.refreshWidgetHosts()
            assertSame(host, cell.getChildAt(0))
            assertEquals(1, created)

            available = false
            workspace.capturePageBitmap().recycle()
            assertTrue(cell.getChildAt(0) is TextView)
            available = true
            workspace.refreshWidgetHosts()
            assertTrue(cell.getChildAt(0) is AppWidgetHostView)
            assertNotSame(host, cell.getChildAt(0))
            assertEquals(2, created)
        }
    }

    @Test
    fun ordinaryTapStillReachesTheWidgetChild() {
        val actions = mutableListOf<Int>()
        instrumentation.runOnMainSync {
            val cell = WidgetCellView(instrumentation.targetContext)
            cell.installHost(object : View(cell.context) {
                override fun onTouchEvent(event: MotionEvent): Boolean {
                    actions += event.actionMasked
                    return true
                }
            })
            val size = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY)
            cell.measure(size, size)
            cell.layout(0, 0, 100, 100)
            val downTime = SystemClock.uptimeMillis()
            send(cell, downTime, MotionEvent.ACTION_DOWN, 50f, 50f)
            send(cell, downTime, MotionEvent.ACTION_UP, 50f, 50f)
        }
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), actions)
    }

    private fun widget(cell: Int) = WidgetEntity(
        appWidgetId = 42, providerPackage = "qa", providerClass = "qa.Widget",
        pageId = 1, cellIndex = cell, spanX = 1, spanY = 1,
    )

    private fun workspaceWith(widget: WidgetEntity): WorkspaceView =
        WorkspaceView(instrumentation.targetContext).apply {
            widgetViewProvider = { null }
            widgetCanAttach = { false }
            bind(GridCanvas.DEFAULT, mapOf(widget.cellIndex to CellContent.WidgetCell(widget)))
            val width = (320 * resources.displayMetrics.density).toInt()
            val height = (800 * resources.displayMetrics.density).toInt()
            measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, width, height)
        }

    private fun hold(
        view: View,
        x: Float,
        y: Float,
        endAction: Int,
        endX: Float = x,
        endY: Float = y,
    ) {
        val downTime = SystemClock.uptimeMillis()
        instrumentation.runOnMainSync { send(view, downTime, MotionEvent.ACTION_DOWN, x, y) }
        SystemClock.sleep((ViewConfiguration.getLongPressTimeout() + ViewConfiguration.getTapTimeout() + 150).toLong())
        instrumentation.runOnMainSync {
            if (endX != x || endY != y) send(view, downTime, MotionEvent.ACTION_MOVE, endX, endY)
            send(view, downTime, endAction, endX, endY)
        }
    }

    private fun send(view: View, downTime: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        try {
            view.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
