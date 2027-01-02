package dev.vladon.vesna.launcher.ui

import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The ENG-102 slice-2 render contract: a committed widget placement (a bound
 * host ID plus a Room row) renders a [WidgetCellView] with the live host view
 * inside the workspace after the Home binds the state.
 */
@RunWith(AndroidJUnit4::class)
class WidgetPlacementRenderTest {

    @Test
    fun quarantinedWidgetNeverCreatesPreviewOrLiveHost() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val workspace = WorkspaceView(instrumentation.targetContext)
            var providerCalls = 0
            workspace.widgetViewProvider = {
                providerCalls++
                android.appwidget.AppWidgetHostView(instrumentation.targetContext)
            }
            val widget = WidgetEntity(appWidgetId = 1, providerPackage = "qa", providerClass = "qa.Widget",
                pageId = 1, cellIndex = 0, spanX = 1, spanY = 1, ownerToken = null)
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(widget)))
            val unguardedBitmap = workspace.capturePageBitmapFor(
                LauncherUiState(workspaceCells = mapOf(0 to CellContent.WidgetCell(widget))),
            ) {
                providerCalls++
                android.appwidget.AppWidgetHostView(instrumentation.targetContext)
            }
            unguardedBitmap.recycle()
            assertEquals(0, providerCalls)
            workspace.widgetCanAttach = { false }
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(widget)))
            val size = android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY)
            workspace.measure(size, size)
            workspace.layout(0, 0, 800, 800)
            val bitmap = workspace.capturePageBitmapFor(
                LauncherUiState(workspaceCells = mapOf(0 to CellContent.WidgetCell(widget))),
            ) {
                providerCalls++
                android.appwidget.AppWidgetHostView(instrumentation.targetContext)
            }
            assertEquals(0, providerCalls)
            val cell = workspace.findChildForCell(0) as WidgetCellView
            assertTrue("The quarantined widget must retain a placeholder", cell.childCount > 0)
            bitmap.recycle()
        }
    }

    @Test
    fun overlappingWidgetRendersAboveButKeepsTheAppAccessible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val workspace = WorkspaceView(instrumentation.targetContext)
            val app = LauncherApp(AppKey("qa", "qa.App"), "QA app")
            val widget = WidgetEntity(
                id = 1,
                appWidgetId = 1,
                providerPackage = "qa",
                providerClass = "qa.Widget",
                pageId = 1,
                cellIndex = 0,
                spanX = 1,
                spanY = 1,
                ownerToken = null,
            )
            workspace.widgetCanAttach = { false }
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.App(app)), widgets = listOf(widget))
            val size = android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY)
            workspace.measure(size, size)
            workspace.layout(0, 0, 800, 800)

            val appView = workspace.findChildForCell(0) as AppIconView
            val widgetView = workspace.findWidgetView(widget.id) as WidgetCellView
            assertEquals(android.view.View.VISIBLE, widgetView.visibility)
            assertEquals(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, widgetView.importantForAccessibility)
            assertTrue(appView.isImportantForAccessibility)
            assertTrue(widgetView.isImportantForAccessibility)
            assertTrue(appView.isFocusable)
            assertTrue(widgetView.isFocusable)
            assertEquals(workspace.childCount - 1, workspace.indexOfChild(widgetView))
            assertEquals(CellContent.App(app), workspace.contentAt(0))
            val appCenterX = appView.width / 2f
            val appCenterY = appView.height / 2f
            val local = workspace.contentAtLocal(appView.left + appCenterX, appView.top + appCenterY)
            assertEquals(CellContent.WidgetCell(widget), local?.second)
        }
    }

    @Test
    fun overlappingWidgetsKeepStableHitOrderAndExposeCoveredActions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var workspace: WorkspaceView
            lateinit var coveredWidget: WidgetCellView
            lateinit var topWidget: WidgetCellView
            var centerX = 0f
            var centerY = 0f
            val openedWidgetIds = mutableListOf<Long>()
            val tappedWidgetIds = mutableListOf<Long>()
            scenario.onActivity { activity ->
                val root = FrameLayout(activity)
                workspace = WorkspaceView(activity).apply {
                    widgetCanAttach = { true }
                    widgetViewProvider = { widget ->
                        android.view.View(activity).apply {
                            setOnClickListener { tappedWidgetIds += widget.id }
                        }
                    }
                    onWidgetOptions = { widget, _ -> openedWidgetIds += widget.id }
                }
                root.addView(workspace, FrameLayout.LayoutParams(800, 800))
                activity.setContentView(root)
                val first = WidgetEntity(
                    id = 2, appWidgetId = 2, providerPackage = "qa", providerClass = "qa.Widget",
                    pageId = 1, cellIndex = 0, spanX = 2, spanY = 2, ownerToken = null,
                )
                val second = first.copy(id = 1, appWidgetId = 1)
                workspace.bind(GridCanvas.DEFAULT, emptyMap(), widgets = listOf(first, second))
                val size = android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY)
                workspace.measure(size, size)
                workspace.layout(0, 0, 800, 800)
                coveredWidget = workspace.findWidgetView(1) as WidgetCellView
                topWidget = workspace.findWidgetView(2) as WidgetCellView
                assertEquals(workspace.childCount - 1, workspace.indexOfChild(topWidget))
                assertEquals(
                    CellContent.WidgetCell(first),
                    workspace.contentAtLocal(
                        (topWidget.left + topWidget.right) / 2f,
                        (topWidget.top + topWidget.bottom) / 2f,
                    )?.second,
                )
                val location = IntArray(2)
                topWidget.getLocationOnScreen(location)
                centerX = location[0] + topWidget.width / 2f
                centerY = location[1] + topWidget.height / 2f
                assertTrue(coveredWidget.isFocusable)
            }
            val downTime = android.os.SystemClock.uptimeMillis()
            val down = android.view.MotionEvent.obtain(
                downTime, downTime,
                android.view.MotionEvent.ACTION_DOWN, centerX, centerY, 0,
            ).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
            val up = android.view.MotionEvent.obtain(
                downTime, downTime + 40,
                android.view.MotionEvent.ACTION_UP, centerX, centerY, 0,
            ).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
            try {
                instrumentation.sendPointerSync(down)
                instrumentation.sendPointerSync(up)
            } finally {
                down.recycle()
                up.recycle()
            }
            scenario.onActivity {
                assertTrue(tappedWidgetIds.contains(2L))
                assertTrue(coveredWidget.requestFocusFromTouch())
                assertTrue(coveredWidget.isFocused)
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            scenario.onActivity {
                assertTrue(openedWidgetIds.contains(1L))
                assertTrue(topWidget.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                assertTrue(openedWidgetIds.contains(2L))
                val first = WidgetEntity(
                    id = 2, appWidgetId = 2, providerPackage = "qa", providerClass = "qa.Widget",
                    pageId = 1, cellIndex = 0, spanX = 2, spanY = 2, ownerToken = null,
                )
                val second = first.copy(id = 1, appWidgetId = 1)
                workspace.bind(GridCanvas.DEFAULT, emptyMap(), widgets = listOf(second, first))
                assertEquals(workspace.childCount - 1, workspace.indexOfChild(topWidget))
                assertEquals(
                    CellContent.WidgetCell(first),
                    workspace.contentAtLocal(
                        (topWidget.left + topWidget.right) / 2f,
                        (topWidget.top + topWidget.bottom) / 2f,
                    )?.second,
                )
                workspace.bind(GridCanvas.DEFAULT, emptyMap(), widgets = listOf(second))
                assertEquals(workspace.childCount - 1, workspace.indexOfChild(coveredWidget))
                assertEquals(
                    CellContent.WidgetCell(second),
                    workspace.contentAtLocal(
                        (coveredWidget.left + coveredWidget.right) / 2f,
                        (coveredWidget.top + coveredWidget.bottom) / 2f,
                    )?.second,
                )
                val freshWorkspace = WorkspaceView(it)
                freshWorkspace.widgetCanAttach = { false }
                freshWorkspace.bind(GridCanvas.DEFAULT, emptyMap(), widgets = listOf(second, first))
                val freshSize = android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY)
                freshWorkspace.measure(freshSize, freshSize)
                freshWorkspace.layout(0, 0, 800, 800)
                val freshTopWidget = freshWorkspace.findWidgetView(2) as WidgetCellView
                assertEquals(freshWorkspace.childCount - 1, freshWorkspace.indexOfChild(freshTopWidget))
                assertEquals(
                    CellContent.WidgetCell(first),
                    freshWorkspace.contentAtLocal(
                        (freshTopWidget.left + freshTopWidget.right) / 2f,
                        (freshTopWidget.top + freshTopWidget.bottom) / 2f,
                    )?.second,
                )
            }
        }
    }

    @Test
    fun replacingWidgetAtSameCellReplacesItsHostView() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val workspace = WorkspaceView(instrumentation.targetContext)
            workspace.widgetViewProvider = { android.appwidget.AppWidgetHostView(instrumentation.targetContext) }
            workspace.widgetCanAttach = { true }
            val first = WidgetEntity(appWidgetId = 1, providerPackage = "qa", providerClass = "qa.Widget",
                pageId = 1, cellIndex = 0, spanX = 1, spanY = 1, ownerToken = "first")
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(first)))
            val container = workspace.findChildForCell(0) as WidgetCellView
            val original = container.getChildAt(0)
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(first)))
            assertSame(original, container.getChildAt(0))
            val replacement = first.copy(appWidgetId = 2, ownerToken = "second")
            workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(replacement)))
            assertNotSame(original, container.getChildAt(0))
        }
    }

    @Test
    fun committedWidgetRendersAsWorkspaceChild() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val graph = VesnaApplication.graph(instrumentation.targetContext)
        val db = graph.database
        val pages = db.workspacePageDao()
        val widgetDao = db.widgetDao()
        val hostManager = graph.widgetHostManager
        val previousPageId = graph.controller.state.first().activePageId
        val pageId = db.withTransaction {
            pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        }
        var pending: dev.vladon.vesna.launcher.workspace.PendingWidgetPlacement? = null
        try {
            val operation = requireNotNull(hostManager.begin(
                android.content.ComponentName(
                    instrumentation.targetContext,
                    dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider::class.java,
                ), pageId, 0, 2, 2,
                instrumentation.targetContext.getSystemService(android.os.UserManager::class.java)
                    .getSerialNumberForUser(android.os.Process.myUserHandle()),
            ))
            pending = operation
            val id = operation.appWidgetId
            val manager = android.appwidget.AppWidgetManager.getInstance(instrumentation.targetContext)
            val provider = android.content.ComponentName(
                instrumentation.targetContext,
                dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider::class.java,
            )
            val granted = manager.bindAppWidgetIdIfAllowed(id, provider)
            org.junit.Assume.assumeTrue(
                "The device has not granted the launcher the widget-bind privilege", granted,
            )
            assertTrue("The widget must be bound after the grant flow", manager.getAppWidgetInfo(id) != null)
            hostManager.advance(operation.token, dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.BIND, dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase.READY)
            assertTrue("The pending widget must complete", hostManager.complete(operation.token))

            graph.controller.selectWorkspacePage(pageId)
            val state = withTimeout(10_000) {
                graph.controller.state.first {
                    it.activePageId == pageId && it.workspaceCells.values.any { cell -> cell is CellContent.WidgetCell }
                }
            }
            assertTrue("The widget row must project as a WidgetCell", state.workspaceCells.values.any { it is CellContent.WidgetCell })

            ActivityScenario.launch(dev.vladon.vesna.launcher.ui.HomeActivity::class.java).use { scenario ->
                withTimeout(10_000) {
                    graph.controller.state.first { it.activePageId == graph.controller.mainPageId() }
                }
                graph.controller.selectWorkspacePage(pageId)
                withTimeout(10_000) {
                    graph.controller.state.first {
                        it.activePageId == pageId && it.workspaceCells.values.any { cell -> cell is CellContent.WidgetCell }
                    }
                }
                val deadline = android.os.SystemClock.uptimeMillis() + 10_000
                var widgetAppeared = false
                while (!widgetAppeared && android.os.SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<android.view.ViewGroup>(R.id.workspace)
                        widgetAppeared = (0 until workspace.childCount).any { workspace.getChildAt(it) is WidgetCellView }
                    }
                    if (!widgetAppeared) android.os.SystemClock.sleep(50)
                }
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<android.view.ViewGroup>(R.id.workspace)
                    val widgetViews = (0 until workspace.childCount).map { workspace.getChildAt(it) }
                        .filterIsInstance<WidgetCellView>()
                    assertTrue("The workspace must render a WidgetCellView", widgetViews.isNotEmpty())
                    assertEquals("The host view must be installed", 1, widgetViews[0].childCount)
                    assertTrue("The host view must be a platform host", widgetViews[0].getChildAt(0) is android.appwidget.AppWidgetHostView)
                }
            }
        } finally {
            val operation = pending
            val row = operation?.let { op -> widgetDao.all().singleOrNull { it.appWidgetId == op.appWidgetId } }
            if (row != null) {
                widgetDao.deleteById(row.id)
                hostManager.release(row)
            } else if (operation != null) {
                hostManager.cancel(operation.token)
            }
            graph.workspaceRepository.selectPage(previousPageId)
            graph.controller.selectWorkspacePage(previousPageId)
            pages.deleteIfEmpty(pageId)
        }
        Unit
    }
}
