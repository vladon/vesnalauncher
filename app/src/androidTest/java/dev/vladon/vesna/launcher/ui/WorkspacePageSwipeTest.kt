package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.PageIndicator
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspacePageSwipeTest {
    @Test
    fun accessibleAndKeyboardNavigationKeepRealPageControls() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val graph = VesnaApplication.graph(instrumentation.targetContext)
        val controller = graph.controller
        val dao = graph.database.workspacePageDao()
        suspend fun awaitState(label: String, predicate: (LauncherUiState) -> Boolean): LauncherUiState =
            try {
                withTimeout(10_000) { controller.state.first { predicate(it) } }
            } catch (timeout: TimeoutCancellationException) {
                val state = controller.state.value
                throw AssertionError(
                    "Timed out waiting for $label: activePageId=${state.activePageId}, " +
                        "mainPageId=${controller.mainPageId()}, isDragPagePreview=${state.isDragPagePreview}, " +
                        "pageIds=${state.pageIds}, workspacePageGestureState=${controller.workspacePageGestureState.value}",
                    timeout,
                )
            }
        awaitState("nonempty page inventory") { it.pageIds.isNotEmpty() }
        val initialIds = dao.getAll().map { it.id }
        val initial = awaitState("initial page inventory") { it.pageIds == initialIds }
        var fixturePage: Long? = null
        var failure: Throwable? = null
        try {
            if (initial.pageIds.size < 2) {
                fixturePage = dao.insert(WorkspacePageEntity(rank = dao.getAll().last().rank + 1))
            }
            val fixtureIds = dao.getAll().map { it.id }
            val pages = awaitState("two-page fixture") { it.pageIds == fixtureIds && it.pageIds.size >= 2 }.pageIds
            val first = pages[0]
            val second = pages[1]
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                controller.mainPageId()?.let { mainPage ->
                    awaitState("Home main-page initialization") { it.activePageId == mainPage }
                }
                controller.selectWorkspacePage(first)
                awaitState("selecting first page") { it.activePageId == first && !it.isDragPagePreview }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val picker = activity.findViewById<WorkspacePageIndicator>(R.id.workspace_page_indicator)
                    val next = activity.findViewById<View>(R.id.workspace_next_page)
                    val previous = activity.findViewById<View>(R.id.workspace_previous_page)
                    val indicator = activity.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                    indicator.mode = PageIndicator.LINE
                    val target = (48 * activity.resources.displayMetrics.density).toInt()
                    assertTrue(picker.isShown && picker.width >= target && picker.height >= target)
                    assertTrue(next.isShown && next.width >= target && next.height >= target)
                    assertTrue(previous.isShown && previous.width >= target && previous.height >= target)
                    assertEquals(android.widget.Button::class.java.name, picker.accessibilityClassName)
                    assertTrue(picker.isFocusable)
                    assertTrue(next.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                }
                awaitState("accessibility Next") { it.activePageId == second && !it.isDragPagePreview }
                SystemClock.sleep(600)
                scenario.onActivity {
                    val previous = it.findViewById<View>(R.id.workspace_previous_page)
                    assertTrue(previous.requestFocus())
                    assertTrue(previous.isFocused)
                    assertTrue(previous.drawableState.contains(android.R.attr.state_focused))
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                awaitState("keyboard Previous") { it.activePageId == first && !it.isDragPagePreview }
                SystemClock.sleep(600)
                var label = ""
                scenario.onActivity { activity ->
                    label = activity.getString(R.string.workspace_page_picker_label, 2)
                    val picker = activity.findViewById<WorkspacePageIndicator>(R.id.workspace_page_indicator)
                    assertTrue(picker.isShown)
                    assertTrue(picker.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                }
                val deadline = SystemClock.uptimeMillis() + 5_000
                var row: AccessibilityNodeInfo? = null
                while (row == null && SystemClock.uptimeMillis() < deadline) {
                    val nodes = automation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label).orEmpty()
                    for (node in nodes) {
                        if (!node.isVisibleToUser || node.text?.toString() != label) continue
                        var candidate: AccessibilityNodeInfo? = node
                        while (candidate != null && !candidate.isClickable) candidate = candidate.parent
                        if (candidate != null && candidate.isVisibleToUser) {
                            row = candidate
                            break
                        }
                    }
                    if (row == null) SystemClock.sleep(100)
                }
                assertTrue("Picker row for page 2 was not found", row != null)
                assertTrue(row!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                awaitState("page picker selection") { it.activePageId == second && !it.isDragPagePreview }
                val decorationDeadline = SystemClock.uptimeMillis() + 3_000
                var decorationVisible = false
                while (!decorationVisible && SystemClock.uptimeMillis() < decorationDeadline) {
                    scenario.onActivity { activity ->
                        decorationVisible = activity.findViewById<View>(R.id.workspace_page_decoration).visibility == View.VISIBLE
                    }
                    if (!decorationVisible) SystemClock.sleep(20)
                }
                assertTrue("Page decoration was not observed", decorationVisible)
                controller.selectWorkspacePage(first)
                awaitState("returning to first page") { it.activePageId == first && !it.isDragPagePreview }
                instrumentation.waitForIdleSync()
                SystemClock.sleep(600)
                var originalWorkspaceDirection = View.LAYOUT_DIRECTION_LTR
                var originalIndicatorDirection = View.LAYOUT_DIRECTION_LTR
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val indicator = activity.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                    originalWorkspaceDirection = workspace.layoutDirection
                    originalIndicatorDirection = indicator.layoutDirection
                }
                try {
                    for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            val indicator = activity.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                            workspace.layoutDirection = direction
                            indicator.layoutDirection = direction
                            val start = workspace.width * if (direction == View.LAYOUT_DIRECTION_LTR) 0.75f else 0.25f
                            val dx = workspace.width * if (direction == View.LAYOUT_DIRECTION_LTR) -0.4f else 0.4f
                            val downTime = SystemClock.uptimeMillis()
                            fun send(action: Int, x: Float, time: Long) {
                                val event = MotionEvent.obtain(downTime, time, action, x, workspace.height / 2f, 0)
                                try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
                            }
                            assertEquals(pages, controller.state.value.pageIds)
                            assertTrue(controller.state.value.activePageId == first && !controller.state.value.isDragPagePreview)
                            send(MotionEvent.ACTION_DOWN, start, downTime)
                            send(MotionEvent.ACTION_MOVE, start + dx, downTime + 20)
                            assertEquals(View.VISIBLE, indicator.visibility)
                            val bitmap = Bitmap.createBitmap(indicator.width, indicator.height, Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(Color.TRANSPARENT)
                                indicator.draw(Canvas(bitmap))
                                var firstPainted = indicator.width
                                for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                                    if (Color.alpha(bitmap.getPixel(x, y)) != 0 && x < firstPainted) firstPainted = x
                                }
                                val progress = (kotlin.math.abs(workspace.pageSwipeContentDelta(dx)) / workspace.width).coerceIn(0f, 1f)
                                val segmentWidth = indicator.width.toFloat() / pages.size
                                val offset = if (direction == View.LAYOUT_DIRECTION_RTL) {
                                    indicator.width - segmentWidth * (1f + progress)
                                } else segmentWidth * progress
                                assertTrue("Indicator starts at $firstPainted, expected $offset", kotlin.math.abs(firstPainted - offset) <= 2f)
                            } finally {
                                bitmap.recycle()
                                send(MotionEvent.ACTION_CANCEL, start + dx, downTime + 40)
                            }
                        }
                        awaitState("cancellation settling for layout direction $direction") { it.activePageId == first && !it.isDragPagePreview }
                        instrumentation.waitForIdleSync()
                        val settleDeadline = SystemClock.uptimeMillis() + 4_000
                        var settled = false
                        while (!settled && SystemClock.uptimeMillis() < settleDeadline) {
                            scenario.onActivity { activity ->
                                val indicator = activity.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration)
                                if (indicator.visibility == View.VISIBLE && indicator.width > 0 && indicator.height > 0) {
                                    val bitmap = Bitmap.createBitmap(indicator.width, indicator.height, Bitmap.Config.ARGB_8888)
                                    try {
                                        bitmap.eraseColor(Color.TRANSPARENT)
                                        indicator.draw(Canvas(bitmap))
                                        var firstPainted = indicator.width
                                        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                                            if (Color.alpha(bitmap.getPixel(x, y)) != 0 && x < firstPainted) firstPainted = x
                                        }
                                        val expected = if (direction == View.LAYOUT_DIRECTION_RTL) {
                                            indicator.width - indicator.width.toFloat() / pages.size
                                        } else 0f
                                        settled = firstPainted < indicator.width && kotlin.math.abs(firstPainted - expected) <= 2f
                                    } finally {
                                        bitmap.recycle()
                                    }
                                }
                            }
                            if (!settled) SystemClock.sleep(20)
                        }
                        assertTrue("Cancelled gesture did not visibly settle back", settled)
                        assertEquals(first, controller.state.value.activePageId)
                    }
                } finally {
                    scenario.onActivity { activity ->
                        activity.findViewById<WorkspaceView>(R.id.workspace).layoutDirection = originalWorkspaceDirection
                        activity.findViewById<WorkspacePageIndicatorOverlay>(R.id.workspace_page_decoration).layoutDirection = originalIndicatorDirection
                    }
                }
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                awaitState("restoring initial page") { it.activePageId == initial.activePageId && !it.isDragPagePreview }
                fixturePage?.let { page ->
                    assertEquals(1, dao.deleteIfEmpty(page))
                }
                val restoredIds = dao.getAll().map { it.id }
                assertEquals(initial.pageIds, restoredIds)
                awaitState("restoring page inventory") { it.pageIds == restoredIds }
            } catch (cleanupError: Throwable) {
                failure?.addSuppressed(cleanupError) ?: throw cleanupError
            }
        }
    }

    @Test
    fun realFeedBoundaryAndEdgeSwipesUseIndependentPreferences(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val controller = VesnaApplication.graph(context).controller
        val dao = VesnaApplication.graph(context).database.workspacePageDao()
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(
            FeedPreferences.SHOW_BEFORE_FIRST_PAGE, FeedPreferences.EDGE_SWIPE,
            FeedPreferences.SHOW_KEYBOARD_ON_OPEN, WorkspacePreferences.PAGE_LOOP,
            GestureId.SWIPE_LEFT.preferenceKey, GestureId.SWIPE_RIGHT.preferenceKey,
        )
        val saved = stored.all.filterKeys { it in keys }
        withTimeout(10_000) {
            controller.state.first { it.mainPageId != null && it.mainPageId in it.pageIds }
        }
        val initialIds = dao.getAll().map { it.id }
        val initial = withTimeout(10_000) {
            controller.state.first { it.pageIds == initialIds && it.mainPageId != null && it.mainPageId in it.pageIds }
        }
        val first = dao.insert(WorkspacePageEntity(rank = dao.getAll().first().rank - 1))
        var last: Long? = null
        try {
            last = dao.insert(WorkspacePageEntity(rank = dao.getAll().last().rank + 1))
            val tail = requireNotNull(last)
            stored.edit()
                .putBoolean(FeedPreferences.SHOW_BEFORE_FIRST_PAGE, true)
                .putBoolean(FeedPreferences.EDGE_SWIPE, false)
                .putBoolean(FeedPreferences.SHOW_KEYBOARD_ON_OPEN, false)
                .putBoolean(WorkspacePreferences.PAGE_LOOP, true)
                .putString(GestureId.SWIPE_LEFT.preferenceKey, GestureAction.NONE.preferenceValue)
                .putString(GestureId.SWIPE_RIGHT.preferenceKey, GestureAction.NONE.preferenceValue)
                .commit()
            val options = FeedPreferences(context)
            val workspaceOptions = WorkspacePreferences(context)
            withTimeout(10_000) { controller.state.first { first == it.pageIds.firstOrNull() && tail == it.pageIds.lastOrNull() } }
            assertTrue(first != initial.mainPageId)
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                suspend fun select(page: Long) {
                    controller.selectWorkspacePage(page)
                    withTimeout(10_000) { controller.state.first { it.activePageId == page && !it.isDragPagePreview } }
                    instrumentation.waitForIdleSync()
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var settled = false
                    while (!settled && SystemClock.uptimeMillis() < deadline) {
                        scenario.onActivity { activity ->
                            settled = !activity.findViewById<WorkspaceView>(R.id.workspace).suppressPageDrawing
                        }
                        if (!settled) SystemClock.sleep(20)
                    }
                    assertTrue("Previous page animation did not settle", settled)
                }
                fun swipe(direction: Int, edge: Boolean) {
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        workspace.layoutDirection = direction
                        val rtl = direction == View.LAYOUT_DIRECTION_RTL
                        val edgeInset = minOf(20f * activity.resources.displayMetrics.density, workspace.width * .1f)
                        val start = if (edge) {
                            if (rtl) workspace.width - edgeInset else edgeInset
                        } else workspace.width * .5f
                        val end = start + workspace.width * if (rtl) -.35f else .35f
                        val down = SystemClock.uptimeMillis()
                        for ((action, x, delay) in listOf(
                            Triple(MotionEvent.ACTION_DOWN, start, 0L),
                            Triple(MotionEvent.ACTION_MOVE, end, 30L),
                            Triple(MotionEvent.ACTION_UP, end, 60L),
                        )) {
                            val event = MotionEvent.obtain(down, down + delay, action, x, workspace.height * .5f, 0)
                            try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
                        }
                    }
                }
                fun assertFeed(expected: Boolean) {
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                        assertEquals(expected, (0 until root.childCount).any { root.getChildAt(it) is FeedView })
                        if (expected) {
                            assertFalse(activity.findViewById<DrawerView>(R.id.drawer).isOpen)
                            activity.onBackPressedDispatcher.onBackPressed()
                        }
                    }
                    instrumentation.waitForIdleSync()
                }

                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    select(first)
                    swipe(direction, edge = false)
                    assertFeed(true)
                    assertEquals(first, controller.state.value.activePageId)
                }
                select(first)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val previous = activity.findViewById<View>(R.id.workspace_previous_page)
                    assertTrue(previous.isShown && previous.isEnabled)
                    assertEquals(activity.getString(R.string.feed_title), previous.contentDescription.toString())
                    assertTrue(previous.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                }
                assertFeed(true)
                select(first)
                scenario.onActivity { activity ->
                    val previous = activity.findViewById<View>(R.id.workspace_previous_page)
                    assertTrue(previous.requestFocus())
                    assertTrue(previous.isFocused)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                assertFeed(true)

                scenario.onActivity { activity ->
                    val controls = activity.findViewById<HomeControls>(R.id.home_controls)
                    val actualCount = controls.pageCount
                    val actualFeed = controls.feedBeforeFirstPage
                    try {
                        controls.pageCount = 1
                        controls.feedBeforeFirstPage = true
                        assertTrue(activity.findViewById<View>(R.id.workspace_previous_page).isShown)
                        assertTrue(activity.findViewById<View>(R.id.workspace_next_page).isShown)
                        controls.feedBeforeFirstPage = false
                        assertFalse(activity.findViewById<View>(R.id.workspace_previous_page).isShown)
                        assertFalse(activity.findViewById<View>(R.id.workspace_next_page).isShown)
                    } finally {
                        controls.pageCount = actualCount
                        controls.feedBeforeFirstPage = actualFeed
                    }
                }
                select(first)
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    workspace.layoutDirection = View.LAYOUT_DIRECTION_LTR
                    val center = workspace.width * .5f
                    val down = SystemClock.uptimeMillis()
                    for ((action, x, delay) in listOf(
                        Triple(MotionEvent.ACTION_DOWN, center, 0L),
                        Triple(MotionEvent.ACTION_MOVE, center - workspace.width * .35f, 30L),
                        Triple(MotionEvent.ACTION_MOVE, center + workspace.width * .35f, 60L),
                        Triple(MotionEvent.ACTION_UP, center + workspace.width * .35f, 90L),
                    )) {
                        val event = MotionEvent.obtain(down, down + delay, action, x, workspace.height * .5f, 0)
                        try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                }
                assertFeed(true)
                withTimeout(10_000) { controller.state.first { it.activePageId == first && !it.isDragPagePreview } }

                select(first)
                stored.edit().putString(GestureId.SWIPE_RIGHT.preferenceKey, GestureAction.OPEN_DRAWER.preferenceValue).commit()
                try {
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        workspace.layoutDirection = View.LAYOUT_DIRECTION_LTR
                        val center = workspace.width * .5f
                        val down = SystemClock.uptimeMillis()
                        fun dispatch(action: Int, x: Float, delay: Long) {
                            val event = MotionEvent.obtain(down, down + delay, action, x, workspace.height * .5f, 0)
                            try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
                        }
                        dispatch(MotionEvent.ACTION_DOWN, center, 0L)
                        dispatch(MotionEvent.ACTION_MOVE, center - workspace.width * .35f, 30L)
                        assertTrue("Page preview did not start", workspace.suppressPageDrawing)
                        dispatch(MotionEvent.ACTION_MOVE, center + workspace.width * .35f, 60L)
                        dispatch(MotionEvent.ACTION_UP, center + workspace.width * .35f, 90L)
                    }
                    assertFeed(false)
                    scenario.onActivity { activity ->
                        assertTrue(activity.findViewById<DrawerView>(R.id.drawer).isOpen)
                        activity.onBackPressedDispatcher.onBackPressed()
                    }
                } finally {
                    stored.edit().putString(GestureId.SWIPE_RIGHT.preferenceKey, GestureAction.NONE.preferenceValue).commit()
                    instrumentation.waitForIdleSync()
                }

                options.showBeforeFirstPage = false
                select(first)
                scenario.onActivity { activity ->
                    val previous = activity.findViewById<View>(R.id.workspace_previous_page)
                    assertFalse(previous.isEnabled)
                    assertEquals(activity.getString(R.string.workspace_previous_page), previous.contentDescription.toString())
                }
                swipe(View.LAYOUT_DIRECTION_LTR, edge = false)
                assertFeed(false)
                withTimeout(10_000) { controller.state.first { it.activePageId == tail && !it.isDragPagePreview } }

                workspaceOptions.pageLoop = false
                select(first)
                swipe(View.LAYOUT_DIRECTION_LTR, edge = false)
                scenario.onActivity { activity ->
                    assertTrue(activity.findViewById<DrawerView>(R.id.drawer).isOpen)
                    activity.onBackPressedDispatcher.onBackPressed()
                }
                instrumentation.waitForIdleSync()

                options.edgeSwipe = true
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    select(tail)
                    swipe(direction, edge = true)
                    assertFeed(true)
                    assertEquals(tail, controller.state.value.activePageId)
                }
            }
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && !it.isDragPagePreview } }
                assertEquals(1, dao.deleteIfEmpty(first))
                last?.let { assertEquals(1, dao.deleteIfEmpty(it)) }
                val restoredIds = dao.getAll().map { it.id }
                assertEquals(initial.pageIds, restoredIds)
                withTimeout(10_000) { controller.state.first { it.pageIds == restoredIds } }
            } finally {
                val edit = stored.edit()
                for (key in keys) when (val value = saved[key]) {
                    is String -> edit.putString(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    else -> edit.remove(key)
                }
                edit.commit()
            }
        }
    }

    @Test
    fun replacingTheFirstFingerDoesNotStartAPageSwipe() = withWorkspace { swipe, pages ->
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(SECOND_DOWN, swipe.right, swipe.left)
        swipe.send(MotionEvent.ACTION_POINTER_UP, swipe.right, swipe.left)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left + 3, firstId = 1)
        swipe.send(MotionEvent.ACTION_UP, swipe.left + 3, firstId = 1)
        assertTrue("Changing fingers must not start a page swipe", pages.isEmpty())
    }

    @Test
    fun addingASecondFingerDoesNotFinishAnArmedPageSwipe() = withWorkspace { swipe, pages ->
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(SECOND_DOWN, swipe.left, swipe.right)
        swipe.send(SECOND_UP, swipe.left, swipe.right)
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        assertTrue("A swipe interrupted by a second finger must not change the page", pages.isEmpty())
    }

    @Test
    fun singleFingerSwipeStillPagesInBothLayoutDirections() = withWorkspace { swipe, pages ->
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        swipe.workspace.layoutDirection = View.LAYOUT_DIRECTION_RTL
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        assertEquals(listOf(true, false), pages)
    }

    @Test
    fun leadingEdgeOpensFeedOnlyWhenEligibleAndNeverStartsPaging() = withWorkspace { swipe, pages ->
        var eligible = true
        var opened = 0
        var dragMoves = 0
        swipe.workspace.layoutDirection = View.LAYOUT_DIRECTION_LTR
        swipe.workspace.canOpenFeed = { eligible }
        swipe.workspace.onOpenFeed = { opened++ }
        swipe.workspace.onPageDrag = { dragMoves++ }
        val edge = swipe.workspace.width / 10f
        fun gesture(start: Float, end: Float, finish: Int = MotionEvent.ACTION_UP) {
            swipe.send(MotionEvent.ACTION_DOWN, start)
            swipe.send(MotionEvent.ACTION_MOVE, end)
            swipe.send(finish, end)
        }
        gesture(edge, swipe.right, MotionEvent.ACTION_CANCEL)
        gesture(edge, swipe.right)
        swipe.workspace.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val rtlEdge = swipe.workspace.width - edge
        gesture(rtlEdge, swipe.left)
        assertEquals(2, opened)
        assertEquals(0, dragMoves)
        assertTrue(pages.isEmpty())
        gesture(swipe.right, swipe.left)
        gesture(edge, swipe.right)
        eligible = false
        gesture(rtlEdge, swipe.left)
        assertEquals(2, opened)
        assertEquals(listOf(false, true, false), pages)
    }

    @Test
    fun previewStartsAtTouchSlopButShortReleaseDoesNotInvokeLegacyPaging() = withWorkspace { swipe, pages ->
        val moves = mutableListOf<Float>()
        val ends = mutableListOf<Pair<Float, Boolean>>()
        swipe.workspace.onPageDrag = { moves += it }
        swipe.workspace.onPageDragEnd = { dx, completed -> ends += dx to completed }
        val distance = ViewConfiguration.get(swipe.workspace.context).scaledTouchSlop + 1f
        assertTrue(distance < swipe.workspace.pageSwipeThresholdPx)
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.right - distance)
        swipe.send(MotionEvent.ACTION_UP, swipe.right - distance)
        assertEquals(1, moves.size)
        assertEquals(-distance, moves.single(), 0.01f)
        assertEquals(-1f, swipe.workspace.pageSwipeContentDelta(moves.single()), 0.01f)
        assertEquals(listOf(-distance to true), ends)
        assertTrue(pages.isEmpty())
    }

    @Test
    fun cancellationAndSecondFingerEndThePreviewOnceWithoutPaging() = withWorkspace { swipe, pages ->
        val ends = mutableListOf<Boolean>()
        swipe.workspace.onPageDragEnd = { _, completed -> ends += completed }
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(MotionEvent.ACTION_CANCEL, swipe.left)
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(SECOND_DOWN, swipe.left, swipe.right)
        assertEquals(listOf(false, false), ends)
        swipe.send(SECOND_UP, swipe.left, swipe.right)
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        assertEquals(listOf(false, false), ends)
        assertTrue(pages.isEmpty())
    }

    @Test
    fun reversalReportsTheNewPhysicalDirectionAndOneReleaseInRtl() = withWorkspace { swipe, pages ->
        val moves = mutableListOf<Float>()
        val ends = mutableListOf<Pair<Float, Boolean>>()
        swipe.workspace.layoutDirection = View.LAYOUT_DIRECTION_RTL
        swipe.workspace.onPageDrag = { moves += it }
        swipe.workspace.onPageDragEnd = { dx, completed -> ends += dx to completed }
        swipe.send(MotionEvent.ACTION_DOWN, swipe.workspace.width / 2f)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.right)
        swipe.send(MotionEvent.ACTION_UP, swipe.right)
        assertTrue(moves.first() < 0f)
        assertTrue(moves.last() > 0f)
        assertEquals(listOf(swipe.workspace.width / 4f to true), ends)
        assertTrue(pages.isEmpty())
    }

    @Test
    fun invalidatingTheGestureSuppressesAStaleRelease() = withWorkspace { swipe, pages ->
        val ends = mutableListOf<Boolean>()
        swipe.workspace.onPageDragEnd = { _, completed -> ends += completed }
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.workspace.cancelPageSwipe()
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        assertTrue(ends.isEmpty())
        assertTrue(pages.isEmpty())
    }

    @Test
    fun slowWanderingHoldPreviewsWithoutCancellingThePressedWidget() = withWorkspace { swipe, pages ->
        val cell = 11
        val widget = WidgetEntity(id = 1, appWidgetId = 7, providerPackage = "example",
            providerClass = "Example", pageId = 1, cellIndex = cell, spanX = 1, spanY = 1)
        swipe.workspace.widgetViewProvider = { View(swipe.workspace.context) }
        swipe.workspace.widgetCanAttach = { true }
        swipe.workspace.bind(GridCanvas.DEFAULT, mapOf(cell to CellContent.WidgetCell(widget)))
        swipe.workspace.measure(
            View.MeasureSpec.makeMeasureSpec(swipe.workspace.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(swipe.workspace.height, View.MeasureSpec.EXACTLY),
        )
        swipe.workspace.layout(0, 0, swipe.workspace.width, swipe.workspace.height)
        val child = swipe.workspace.findChildForCell(cell) as WidgetCellView
        var childCancels = 0
        child.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) childCancels++
            false
        }
        var previewMoves = 0
        val ends = mutableListOf<Boolean>()
        swipe.workspace.onPageDrag = { previewMoves++ }
        swipe.workspace.onPageDragEnd = { _, completed -> ends += completed }
        val start = (child.left + child.right) / 2f
        val distance = ViewConfiguration.get(swipe.workspace.context).scaledTouchSlop + 1f
        assertTrue(start - distance > child.left)
        swipe.send(MotionEvent.ACTION_DOWN, start)
        repeat(6) { swipe.send(MotionEvent.ACTION_MOVE, start) }
        swipe.send(MotionEvent.ACTION_MOVE, start - distance)
        assertEquals(1, previewMoves)
        assertEquals(0, childCancels)
        child.onWidgetLongPress!!.invoke()
        assertEquals(listOf(false), ends)
        swipe.send(MotionEvent.ACTION_MOVE, start - swipe.workspace.pageSwipeThresholdPx - 1f)
        assertEquals(1, previewMoves)
        swipe.send(MotionEvent.ACTION_CANCEL, start)
        assertTrue(pages.isEmpty())
        swipe.workspace.cancelDrag()
    }

    @Test
    fun aLongPressedWidgetKeepsItsDragInsteadOfStartingAPagePreview() = withWorkspace { swipe, pages ->
        val widget = WidgetEntity(id = 1, appWidgetId = 7, providerPackage = "example",
            providerClass = "Example", pageId = 1, cellIndex = 0, spanX = 1, spanY = 1)
        swipe.workspace.widgetViewProvider = { View(swipe.workspace.context) }
        swipe.workspace.widgetCanAttach = { true }
        swipe.workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(widget)))
        swipe.workspace.measure(
            View.MeasureSpec.makeMeasureSpec(swipe.workspace.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(swipe.workspace.height, View.MeasureSpec.EXACTLY),
        )
        swipe.workspace.layout(0, 0, swipe.workspace.width, swipe.workspace.height)
        var previewMoves = 0
        swipe.workspace.onPageDrag = { previewMoves++ }
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        (swipe.workspace.findChildForCell(0) as WidgetCellView).onWidgetLongPress!!.invoke()
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(MotionEvent.ACTION_CANCEL, swipe.left)
        assertEquals(0, previewMoves)
        assertTrue(pages.isEmpty())
        swipe.workspace.cancelDrag()
    }

    @Test
    fun inputArrivingBeforeCommittedPageBindingIsReplayedOnce() = withWorkspace { swipe, pages ->
        var waitForBinding = true
        val ends = mutableListOf<Pair<Float, Boolean>>()
        swipe.workspace.onPageTouchDown = { waitForBinding }
        swipe.workspace.onPageDragEnd = { dx, completed -> ends += dx to completed }
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        assertTrue(ends.isEmpty())
        waitForBinding = false
        swipe.workspace.resumeDeferredPageTouches()
        assertEquals(listOf((swipe.left - swipe.right) to true), ends)
        assertTrue(pages.isEmpty())
    }

    @Test
    fun restoreInvalidationAlsoCancelsAStreamBeforeSwipeRecognition() = withWorkspace { swipe, pages ->
        val ends = mutableListOf<Boolean>()
        swipe.workspace.onPageDragEnd = { _, completed -> ends += completed }
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.workspace.cancelPageSwipe()
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        assertTrue(ends.isEmpty())
        assertTrue(pages.isEmpty())
    }

    @Test
    fun layoutTeardownDiscardsDeferredInput() = withWorkspace { swipe, pages ->
        val ends = mutableListOf<Boolean>()
        swipe.workspace.onPageTouchDown = { true }
        swipe.workspace.onPageDragEnd = { _, completed -> ends += completed }
        swipe.send(MotionEvent.ACTION_DOWN, swipe.right)
        swipe.send(MotionEvent.ACTION_MOVE, swipe.left)
        swipe.workspace.cancelPageSwipe()
        swipe.send(MotionEvent.ACTION_UP, swipe.left)
        swipe.workspace.resumeDeferredPageTouches()
        assertTrue(ends.isEmpty())
        assertTrue(pages.isEmpty())
    }

    private fun withWorkspace(check: (TouchStream, MutableList<Boolean>) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var result: Result<Unit>? = null
        instrumentation.runOnMainSync {
            result = runCatching {
                val workspace = WorkspaceView(instrumentation.targetContext)
                val width = (320 * workspace.resources.displayMetrics.density).toInt()
                val height = width * 2
                workspace.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                workspace.layout(0, 0, width, height)
                val pages = mutableListOf<Boolean>()
                workspace.onSwipePage = { pages += it }
                check(TouchStream(workspace), pages)
            }
        }
        result!!.getOrThrow()
    }

    private class TouchStream(val workspace: WorkspaceView) {
        val left = workspace.width / 4f
        val right = workspace.width * 3 / 4f
        private var downTime = 0L
        private var eventTime = 0L

        fun send(action: Int, x: Float, secondX: Float? = null, firstId: Int = 0) {
            if (action == MotionEvent.ACTION_DOWN) {
                downTime = SystemClock.uptimeMillis()
                eventTime = downTime
            } else {
                eventTime += 20
            }
            val count = if (secondX == null) 1 else 2
            val pointers = Array(count) { i ->
                MotionEvent.PointerProperties().apply { id = if (i == 0) firstId else 1; toolType = MotionEvent.TOOL_TYPE_FINGER }
            }
            val coords = Array(count) { i ->
                MotionEvent.PointerCoords().apply {
                    this.x = if (i == 0) x else checkNotNull(secondX)
                    y = workspace.height / 2f
                    pressure = 1f
                    size = 1f
                }
            }
            val event = MotionEvent.obtain(downTime, eventTime, action, count, pointers, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                workspace.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    private companion object {
        const val SECOND_DOWN = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        const val SECOND_UP = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    }
}
