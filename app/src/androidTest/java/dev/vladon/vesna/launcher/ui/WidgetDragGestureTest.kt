package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetDragGestureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun stationaryHoldInEveryCellOpensOptionsForHostAndPlaceholder() {
        for (placeholder in listOf(false, true)) {
            val fixture = fixture(placeholder)
            val cell = fixture.cell
            val positions = listOf(
                Triple(0, 0.25f, 0.25f),
                Triple(1, 0.75f, 0.25f),
                Triple(4, 0.25f, 0.75f),
                Triple(5, 0.75f, 0.75f),
            )
            for ((index, horizontal, vertical) in positions) {
                val x = cell.left + cell.width * horizontal
                val y = cell.top + cell.height * vertical
                assertEquals(index, fixture.workspace.cellAtLocal(x, y))
                hold(fixture.workspace, x, y)
                assertEquals(fixture.widget to cell, fixture.options.last())
                assertEquals(positions.indexOfFirst { it.first == index } + 1, fixture.options.size)
                assertTrue(fixture.moves.isEmpty())
            }
        }
    }

    @Test
    fun driftAtTouchSlopAcrossCellBoundaryStillOpensOptions() {
        for (placeholder in listOf(false, true)) {
            val fixture = fixture(placeholder)
            val workspace = fixture.workspace
            val cell = fixture.cell
            val slop = ViewConfiguration.get(workspace.context).scaledTouchSlop.toFloat()
            val padding = (4 * workspace.resources.displayMetrics.density).toInt()
            val boundary = cell.left + (cell.width + 2 * padding) / 2f
            val x = boundary - slop / 2f
            val y = cell.top + cell.height * 0.25f
            assertEquals(0, workspace.cellAtLocal(x, y))
            assertEquals(1, workspace.cellAtLocal(x + slop, y))

            hold(workspace, x, y, moveTo = x + slop to y)

            assertEquals(listOf(fixture.widget to cell), fixture.options)
            assertTrue(fixture.moves.isEmpty())
        }
    }

    @Test
    fun draggingMovesTheAnchorByTheFingerDisplacementWithoutOpeningOptions() {
        for (placeholder in listOf(false, true)) {
            val fixture = fixture(placeholder)
            val workspace = fixture.workspace
            val cell = fixture.cell
            val x = cell.left + cell.width * 0.25f
            val y = cell.top + cell.height * 0.75f
            val targetY = cell.bottom + cell.height * 0.25f
            assertEquals(4, workspace.cellAtLocal(x, y))
            assertEquals(8, workspace.cellAtLocal(x, targetY))
            // The finger moves from row 1 to row 2, so the widget anchor moves from row 0 to row 1.

            hold(workspace, x, y, moveTo = x to targetY)
            assertEquals(listOf(fixture.widget to 4), fixture.moves)
            assertTrue(fixture.options.isEmpty())

            val anchorY = cell.top + cell.height * 0.25f
            val slop = ViewConfiguration.get(workspace.context).scaledTouchSlop
            hold(workspace, x, anchorY, moveTo = x + slop + 1 to anchorY, endX = x, endY = anchorY)
            hold(workspace, x, anchorY, moveTo = -1f to anchorY)
            assertEquals(listOf(fixture.widget to 4), fixture.moves)
            assertTrue(fixture.options.isEmpty())

            // A final UP may be the first event beyond the slop.
            hold(workspace, x, y, endX = x, endY = targetY)
            assertEquals(listOf(fixture.widget to 4, fixture.widget to 4), fixture.moves)
            assertTrue(fixture.options.isEmpty())
        }
    }

    @Test
    fun cancellationNeverOpensOptionsOrMovesAndTheNextHoldStillWorks() {
        for (placeholder in listOf(false, true)) {
            val fixture = fixture(placeholder)
            val workspace = fixture.workspace
            val cell = fixture.cell
            val x = cell.left + cell.width * 0.25f
            val y = cell.top + cell.height * 0.75f
            val targetY = cell.bottom + cell.height * 0.25f

            hold(workspace, x, y, endAction = MotionEvent.ACTION_CANCEL)
            hold(workspace, x, y, moveTo = x to targetY, endAction = MotionEvent.ACTION_CANCEL)
            hold(workspace, x, y, moveTo = x to targetY, cancelDrag = true)
            assertTrue(fixture.moves.isEmpty())
            assertTrue(fixture.options.isEmpty())

            hold(workspace, x, y)
            assertEquals(listOf(fixture.widget to cell), fixture.options)
            assertTrue(fixture.moves.isEmpty())
        }
    }

    private data class Fixture(
        val workspace: WorkspaceView,
        val cell: WidgetCellView,
        val widget: WidgetEntity,
        val options: MutableList<Pair<WidgetEntity, View>>,
        val moves: MutableList<Pair<WidgetEntity, Int>>,
    )

    private fun fixture(placeholder: Boolean): Fixture {
        lateinit var fixture: Fixture
        instrumentation.runOnMainSync {
            val widget = WidgetEntity(
                appWidgetId = 42, providerPackage = "qa", providerClass = "qa.Widget",
                pageId = 1, cellIndex = 0, spanX = 2, spanY = 2,
            )
            val options = mutableListOf<Pair<WidgetEntity, View>>()
            val moves = mutableListOf<Pair<WidgetEntity, Int>>()
            val workspace = WorkspaceView(instrumentation.targetContext).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                widgetCanAttach = { !placeholder }
                widgetViewProvider = {
                    if (placeholder) null else AppWidgetHostView(context).apply {
                        addView(
                            View(context).apply { isClickable = true },
                            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                    }
                }
                onWidgetOptions = { selected, anchor -> options += selected to anchor }
                onWidgetMoveCellPicked = { selected, target -> moves += selected to target }
                bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(widget)))
                val width = (320 * resources.displayMetrics.density).toInt()
                val height = (800 * resources.displayMetrics.density).toInt()
                measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
                )
                layout(0, 0, width, height)
            }
            val cell = workspace.findChildForCell(0) as WidgetCellView
            assertTrue(if (placeholder) cell.getChildAt(0) is TextView else cell.getChildAt(0) is AppWidgetHostView)
            fixture = Fixture(workspace, cell, widget, options, moves)
        }
        return fixture
    }

    private fun hold(
        workspace: WorkspaceView,
        x: Float,
        y: Float,
        moveTo: Pair<Float, Float>? = null,
        endX: Float = moveTo?.first ?: x,
        endY: Float = moveTo?.second ?: y,
        endAction: Int = MotionEvent.ACTION_UP,
        cancelDrag: Boolean = false,
    ) {
        val downTime = SystemClock.uptimeMillis()
        instrumentation.runOnMainSync { send(workspace, downTime, MotionEvent.ACTION_DOWN, x, y) }
        SystemClock.sleep((ViewConfiguration.getLongPressTimeout() + ViewConfiguration.getTapTimeout() + 150).toLong())
        instrumentation.runOnMainSync {
            moveTo?.let { send(workspace, downTime, MotionEvent.ACTION_MOVE, it.first, it.second) }
            if (cancelDrag) workspace.cancelDrag()
            send(workspace, downTime, endAction, endX, endY)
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
