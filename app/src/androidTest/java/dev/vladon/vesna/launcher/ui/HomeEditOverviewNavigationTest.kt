package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_COLLAPSE
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_EXPAND
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD
import androidx.core.view.children
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import dev.vladon.vesna.launcher.workspace.MAX_WORKSPACE_PAGES
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeEditOverviewNavigationTest {
    @Test
    fun previewSwipesRespectRtlAndDoNotDismissOrActivatePlus() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val directions = mutableListOf<Boolean>()
            var additions = 0
            lateinit var dialog: HomeEditOverview
            var dialogCreated = false
            lateinit var preview: ViewGroup
            try {
                scenario.onActivity { activity ->
                    dialog = HomeEditOverview(
                        context = activity,
                        currentPage = "Page",
                        isMainPage = true,
                        onChoosePage = null,
                        onWallpaper = null,
                        onSettings = {},
                        widgetCatalog = null,
                        catalogExpanded = mutableStateOf(false),
                        onMore = null,
                        onPageSwipe = { directions += it },
                        onAddPage = { additions++ },
                    )
                    dialogCreated = true
                    dialog.show()
                    dialog.showPage("Page", true, false, false, true, true, false, false)
                    val root = dialog.findViewById<ViewGroup>(android.R.id.content)!!.getChildAt(0) as ViewGroup
                    preview = root.getChildAt(0) as ViewGroup
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    assertTrue(preview.width > 0 && preview.height > 0)
                    fun gesture(dx: Float, dy: Float, end: Int = MotionEvent.ACTION_UP) {
                        val down = SystemClock.uptimeMillis()
                        val x = preview.width / 2f
                        val y = preview.height / 2f
                        fun send(action: Int, px: Float, py: Float, time: Long) {
                            val event = MotionEvent.obtain(down, time, action, px, py, 0)
                            try { preview.dispatchTouchEvent(event) } finally { event.recycle() }
                        }
                        send(MotionEvent.ACTION_DOWN, x, y, down)
                        send(MotionEvent.ACTION_MOVE, x + dx, y + dy, down + 20)
                        send(end, x + dx, y + dy, down + 40)
                    }
                    val swipe = preview.width * 0.35f
                    preview.layoutDirection = View.LAYOUT_DIRECTION_LTR
                    gesture(-swipe, 0f)
                    preview.layoutDirection = View.LAYOUT_DIRECTION_RTL
                    gesture(-swipe, 0f)
                    gesture(swipe, 0f)
                    assertEquals(listOf(true, false, true), directions)
                    gesture(0f, preview.height * 0.3f)
                    val slop = ViewConfiguration.get(preview.context).scaledTouchSlop.toFloat()
                    gesture(slop + 1f, 0f)
                    gesture(swipe, 0f, MotionEvent.ACTION_CANCEL)
                    assertEquals("Drags and cancellation must not navigate", listOf(true, false, true), directions)
                    assertTrue("A drag must not dismiss the overview", dialog.isShowing)
                    dialog.showPage("Add", false, true, false, true, true, false, false)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val down = SystemClock.uptimeMillis()
                    val x = preview.width / 2f
                    val y = preview.height / 2f
                    val dx = preview.width * 0.35f
                    for ((action, px, time) in listOf(
                        Triple(MotionEvent.ACTION_DOWN, x, down),
                        Triple(MotionEvent.ACTION_MOVE, x + dx, down + 20),
                        Triple(MotionEvent.ACTION_UP, x + dx, down + 40),
                    )) {
                        val event = MotionEvent.obtain(down, time, action, px, y, 0)
                        try { preview.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    assertEquals("Dragging from plus must navigate, not create", 0, additions)
                    assertEquals(listOf(true, false, true, true), directions)
                    assertTrue(dialog.isShowing)
                    assertTrue(ViewCompat.performAccessibilityAction(preview, ACTION_SCROLL_FORWARD.id, null))
                    assertEquals(listOf(true, false, true, true, true), directions)
                    assertTrue(preview.performClick())
                    assertFalse("A background tap must still dismiss", dialog.isShowing)
                }
            } finally {
                scenario.onActivity { if (dialogCreated) dialog.dismiss() }
            }
        }
    }

    @Test
    fun disabledPagePickerDoesNotAdvertiseOrPerformAccessibilityClick() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var dialog: HomeEditOverview
            var created = false
            var choices = 0
            try {
                scenario.onActivity { activity ->
                    dialog = HomeEditOverview(activity, "Page", true, { choices++ }, null, {}, null,
                        mutableStateOf(false), null)
                    created = true
                    dialog.show()
                    dialog.showPage("Page", true, false, false, false, false, false, false)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val root = dialog.findViewById<ViewGroup>(android.R.id.content)!!
                    fun find(view: View): View? {
                        if (view.contentDescription?.toString() == "Page") return view
                        if (view is ViewGroup) for (child in view.children) find(child)?.let { return it }
                        return null
                    }
                    val badge = requireNotNull(find(root))
                    val info = badge.createAccessibilityNodeInfo()
                    try {
                        assertFalse(info.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                    } finally {
                        info.recycle()
                    }
                    assertFalse(ViewCompat.performAccessibilityAction(badge, AccessibilityNodeInfo.ACTION_CLICK, null))
                    assertEquals(0, choices)
                    assertTrue(dialog.isShowing)
                    badge.performClick()
                    assertEquals(0, choices)
                    assertTrue(dialog.isShowing)
                    dialog.showPage("Page", true, false, true, false, false, false, false)
                    assertTrue(ViewCompat.performAccessibilityAction(badge, AccessibilityNodeInfo.ACTION_CLICK, null))
                    assertEquals(1, choices)
                    assertFalse(dialog.isShowing)
                }
            } finally {
                scenario.onActivity { if (created) dialog.dismiss() }
            }
        }
    }

    @Test
    fun shortLandscapeRetainsAUsablePreviewAndWidgetHandle() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var dialog: HomeEditOverview
            lateinit var catalog: ComposeView
            var dialogCreated = false
            var catalogCreated = false
            val directions = mutableListOf<Boolean>()
            var additions = 0
            try {
                scenario.onActivity { activity ->
                    val expanded = mutableStateOf(false)
                    catalog = ComposeView(activity).apply {
                        setContent { WidgetCatalog(emptyList(), expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                    }
                    catalogCreated = true
                    dialog = HomeEditOverview(activity, "Page", true, null, null, {}, catalog, expanded, null,
                        onPageSwipe = { directions += it }, onAddPage = { additions++ })
                    dialogCreated = true
                    dialog.show()
                    dialog.showPage("Add", false, true, false, true, true, false, false)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val density = activity.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density + 0.5f).toInt()
                    val root = dialog.findViewById<ViewGroup>(android.R.id.content)!!.getChildAt(0) as ViewGroup
                    val insets = WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, dp(24), 0, 0))
                        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, dp(24)))
                        .build()
                    ViewCompat.dispatchApplyWindowInsets(root, insets)
                    repeat(5) {
                        root.measure(View.MeasureSpec.makeMeasureSpec(dp(640), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(dp(320), View.MeasureSpec.EXACTLY))
                        root.layout(0, 0, dp(640), dp(320))
                    }
                    val preview = root.getChildAt(0) as ViewGroup
                    fun descendants(view: View): Sequence<View> = sequence {
                        yield(view)
                        if (view is ViewGroup) for (child in view.children) yieldAll(descendants(child))
                    }
                    val plus = descendants(preview).first { it.visibility == View.VISIBLE &&
                        it.contentDescription?.toString() == activity.getString(R.string.menu_add_workspace_page) && it.isClickable }
                    val controls = root.getChildAt(2) as android.widget.LinearLayout
                    assertTrue("Preview height=${preview.height}, root height=${root.height}, controls top=${controls.top}, bottom=${controls.bottom}, orientation=${controls.orientation}",
                        preview.height >= dp(48))
                    assertTrue(plus.width >= dp(48) && plus.height >= dp(48))
                    val plusBounds = Rect(0, 0, plus.width, plus.height)
                    preview.offsetDescendantRectToMyCoords(plus, plusBounds)
                    assertTrue(plusBounds.left >= 0 && plusBounds.top >= 0)
                    assertTrue(plusBounds.right <= preview.width && plusBounds.bottom <= preview.height)
                    val sheet = catalog.parent as ViewGroup
                    assertTrue("Preview top=${preview.top}, bottom=${preview.bottom}; controls top=${controls.top}, bottom=${controls.bottom}",
                        preview.bottom <= controls.top)
                    preview.layoutDirection = View.LAYOUT_DIRECTION_LTR
                    val down = SystemClock.uptimeMillis()
                    val x = preview.width / 2f
                    val y = preview.height / 2f
                    for ((action, px, time) in listOf(
                        Triple(MotionEvent.ACTION_DOWN, x, down),
                        Triple(MotionEvent.ACTION_MOVE, x - preview.width * 0.35f, down + 20),
                        Triple(MotionEvent.ACTION_UP, x - preview.width * 0.35f, down + 40),
                    )) {
                        val event = MotionEvent.obtain(down, time, action, px, y, 0)
                        try { preview.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    assertEquals(listOf(true), directions)
                    assertEquals(0, additions)
                    assertTrue(dialog.isShowing)
                    assertTrue(plus.performClick())
                    assertEquals(1, additions)
                    val header = sheet.getChildAt(0) as ViewGroup
                    val handle = header.children.single { it.contentDescription == it.context.getString(R.string.home_edit_widgets) }
                    val info = handle.createAccessibilityNodeInfo()
                    try {
                        assertTrue(info.actionList.any { it.id == ACTION_EXPAND.id })
                    } finally {
                        info.recycle()
                    }
                    repeat(5) {
                        root.measure(View.MeasureSpec.makeMeasureSpec(dp(640), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(dp(800), View.MeasureSpec.EXACTLY))
                        root.layout(0, 0, dp(640), dp(800))
                    }
                    assertEquals(android.widget.LinearLayout.VERTICAL, (root.getChildAt(2) as android.widget.LinearLayout).orientation)
                }
            } finally {
                scenario.onActivity {
                    if (dialogCreated) dialog.dismiss()
                    if (catalogCreated) catalog.disposeComposition()
                }
            }
        }
    }

    @Test
    fun widgetHandleStillExpandsOnVerticalSwipeAndBackCollapsesIt() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            lateinit var dialog: HomeEditOverview
            var dialogCreated = false
            lateinit var catalog: ComposeView
            var catalogCreated = false
            try {
                scenario.onActivity { activity ->
                    catalog = ComposeView(activity).apply {
                        setContent { WidgetCatalog(emptyList(), expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                    }
                    catalogCreated = true
                    dialog = HomeEditOverview(activity, "Page", true, null, null, {}, catalog, expanded, null,
                        onPageSwipe = {})
                    dialogCreated = true
                    dialog.show()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val root = dialog.findViewById<ViewGroup>(android.R.id.content)!!.getChildAt(0) as ViewGroup
                    val sheet = catalog.parent as ViewGroup
                    val header = sheet.getChildAt(0) as ViewGroup
                    val handle = header.children.single { it.contentDescription == it.context.getString(R.string.home_edit_widgets) }
                    val collapsedInfo = handle.createAccessibilityNodeInfo()
                    try {
                        assertTrue(collapsedInfo.actionList.any { it.id == ACTION_EXPAND.id })
                    } finally {
                        collapsedInfo.recycle()
                    }
                    val rootLocation = IntArray(2).also(root::getLocationInWindow)
                    val handleLocation = IntArray(2).also(handle::getLocationInWindow)
                    val x = (handleLocation[0] - rootLocation[0] + handle.width / 2).toFloat()
                    val startY = (handleLocation[1] - rootLocation[1] + handle.height - 2).toFloat()
                    val endY = startY - handle.height + 4
                    val down = SystemClock.uptimeMillis()
                    for ((action, y, time) in listOf(
                        Triple(MotionEvent.ACTION_DOWN, startY, down),
                        Triple(MotionEvent.ACTION_MOVE, endY, down + 20),
                        Triple(MotionEvent.ACTION_UP, endY, down + 40),
                    )) {
                        val event = MotionEvent.obtain(down, time, action, x, y, 0)
                        try { root.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    assertTrue("Vertical handle swipe must expand widgets", expanded.value)
                    val expandedInfo = handle.createAccessibilityNodeInfo()
                    try {
                        assertTrue(expandedInfo.actionList.any { it.id == ACTION_COLLAPSE.id })
                    } finally {
                        expandedInfo.recycle()
                    }
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { dialog.onBackPressedDispatcher.onBackPressed() }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    assertFalse("Back must collapse widgets first", expanded.value)
                    assertTrue("Collapsing widgets must leave overview open", dialog.isShowing)
                    dialog.onBackPressedDispatcher.onBackPressed()
                    assertFalse("Back from the collapsed overview must dismiss", dialog.isShowing)
                }
            } finally {
                scenario.onActivity {
                    if (dialogCreated) dialog.dismiss()
                    if (catalogCreated) catalog.disposeComposition()
                }
            }
        }
    }

    @Test
    fun concurrentPageCapRejectionLeavesOverviewNavigable(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val pages = graph.database.workspacePageDao()
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("workspace_layout_locked", "gesture_hint_shown")
        val saved = preferences.all.filterKeys { it in keys }
        suspend fun state(label: String, predicate: (LauncherUiState) -> Boolean): LauncherUiState =
            try { withTimeout(10_000) { controller.state.first { predicate(it) } } }
            catch (error: kotlinx.coroutines.TimeoutCancellationException) {
                throw AssertionError("Timed out waiting for $label: ${controller.state.value}", error)
            }
        fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (isVisibleToUser && predicate(this)) return this
            for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
            return null
        }
        fun awaitNode(label: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val deadline = SystemClock.uptimeMillis() + 10_000
            do {
                if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.rootInActiveWindow?.findVisible(predicate)?.let { return it }
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Could not find $label in the active window (root package=${automation.rootInActiveWindow?.packageName}, target package=${context.packageName})")
        }
        val initial = state("initial workspace") { it.pageIds.isNotEmpty() && it.mainPageId != null }
        assertTrue("The test needs a free page slot", initial.pageIds.size < MAX_WORKSPACE_PAGES)
        val selected = initial.pageIds.last()
        var inserted: List<Long> = emptyList()
        val transactionReady = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var transaction: Deferred<List<Long>>? = null
        try {
            preferences.edit().putBoolean("workspace_layout_locked", false).putBoolean("gesture_hint_shown", true).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                val main = requireNotNull(controller.mainPageId())
                state("Home initialization") { it.activePageId == main }
                controller.selectWorkspacePage(selected)
                state("last page selected") { it.activePageId == selected && !it.isDragPagePreview }
                instrumentation.waitForIdleSync()
                scenario.onActivity { it.findViewById<WorkspaceView>(R.id.workspace).onEmptyAreaLongClick!!.invoke() }
                fun pageLabel(count: Int) = context.getString(
                    if (selected == initial.mainPageId) R.string.home_edit_main_page_position else R.string.workspace_page_position,
                    initial.pageIds.indexOf(selected) + 1, count,
                )
                fun preview(label: String) = awaitNode("forward preview $label") {
                    it.contentDescription?.toString() == label && it.actionList.any { action -> action.id == ACTION_SCROLL_FORWARD.id }
                }
                assertTrue(preview(pageLabel(initial.pageIds.size)).performAction(ACTION_SCROLL_FORWARD.id))
                val addLabel = context.getString(R.string.menu_add_workspace_page)
                fun plus(enabled: Boolean) = awaitNode("${if (enabled) "enabled" else "disabled"} plus") {
                    it.className == android.widget.TextView::class.java.name &&
                        it.contentDescription?.toString() == addLabel && it.isEnabled == enabled
                }
                val add = plus(true)
                transaction = async(Dispatchers.IO) {
                    graph.database.withTransaction {
                        val added = mutableListOf<Long>()
                        var rank = pages.getAll().maxOf { it.rank }
                        repeat(MAX_WORKSPACE_PAGES - initial.pageIds.size) {
                            added += pages.insert(WorkspacePageEntity(rank = ++rank))
                        }
                        transactionReady.complete(Unit)
                        release.await()
                        added
                    }
                }
                withTimeout(10_000) { transactionReady.await() }
                assertEquals(initial.pageIds, controller.state.value.pageIds)
                assertTrue(add.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                plus(false)
                release.complete(Unit)
                val ids = withTimeout(10_000) { requireNotNull(transaction).await() }
                inserted = ids
                state("capped workspace") { it.pageIds == initial.pageIds + ids }
                assertTrue(preview(pageLabel(MAX_WORKSPACE_PAGES)).performAction(ACTION_SCROLL_FORWARD.id))
                state("first inserted page selected") { it.activePageId == ids.first() && !it.isDragPagePreview }
                scenario.onActivity {
                    assertTrue("Overview must remain open", it.findViewById<WorkspaceView>(R.id.workspace).scaleX in 0.01f..0.82f)
                }
            }
        } finally {
            release.complete(Unit)
            try {
                try {
                    transaction?.let { inserted = withTimeout(10_000) { it.await() } }
                } finally {
                    controller.selectWorkspacePage(initial.activePageId)
                    state("restoring original page") { it.activePageId == initial.activePageId && !it.isDragPagePreview }
                    for (id in inserted) {
                        assertEquals("Only empty test pages may be removed", 1, pages.deleteIfEmpty(id))
                        state("removing inserted page") { id !in it.pageIds }
                    }
                }
            } finally {
                val edit = preferences.edit()
                for (key in keys) {
                    val value = saved[key]
                    if (value is Boolean) edit.putBoolean(key, value) else edit.remove(key)
                }
                edit.commit()
            }
        }
    }

    @Test
    fun realOverviewSwipesPagesAndPlusCreatesOnlyWhenTapped(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val pages = graph.database.workspacePageDao()
        val items = graph.database.workspaceItemDao()
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("workspace_layout_locked", "gesture_hint_shown")
        val saved = preferences.all.filterKeys { it in keys }
        suspend fun state(label: String, predicate: (LauncherUiState) -> Boolean): LauncherUiState =
            try { withTimeout(10_000) { controller.state.first { predicate(it) } } }
            catch (error: kotlinx.coroutines.TimeoutCancellationException) {
                throw AssertionError("Timed out waiting for $label: ${controller.state.value}", error)
            }
        fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (isVisibleToUser && predicate(this)) return this
            for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
            return null
        }
        fun awaitNode(label: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val deadline = SystemClock.uptimeMillis() + 10_000
            do {
                if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.rootInActiveWindow?.findVisible(predicate)?.let { return it }
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Could not find $label in the active window (root package=${automation.rootInActiveWindow?.packageName}, target package=${context.packageName})")
        }
        fun awaitCondition(label: String, predicate: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 10_000
            do {
                if (predicate()) return
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Timed out waiting for $label")
        }
        fun preview(label: String, action: Int) = awaitNode(label) { node ->
            node.contentDescription?.toString() == label && node.actionList.any { it.id == action }
        }
        fun swipe(node: AccessibilityNodeInfo, forward: Boolean) {
            val rect = Rect().also(node::getBoundsInScreen)
            val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val leftward = forward != rtl
            val start = rect.left + rect.width() * if (leftward) 0.75f else 0.25f
            val end = rect.left + rect.width() * if (leftward) 0.25f else 0.75f
            val y = rect.centerY().toFloat()
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue("Touch injection failed", automation.injectInputEvent(event, true)) }
                finally { event.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, start)
            SystemClock.sleep(20)
            send(MotionEvent.ACTION_MOVE, end)
            SystemClock.sleep(20)
            send(MotionEvent.ACTION_UP, end)
        }

        val initial = state("initial workspace and app catalogue") { it.pageIds.isNotEmpty() && it.mainPageId != null && it.apps.isNotEmpty() }
        val app = initial.apps.first().key
        var fixturePage: Long? = null
        var fixtureItem: Long? = null
        var createdPage: Long? = null
        var clickedAdd = false
        try {
            assertTrue("The test needs room for one created page", initial.pageIds.size < MAX_WORKSPACE_PAGES)
            preferences.edit().putBoolean("workspace_layout_locked", false).putBoolean("gesture_hint_shown", true).commit()
            val first: Long
            val second: Long
            val secondPin: Long?
            if (initial.pageIds.size < MAX_WORKSPACE_PAGES - 1) {
                first = initial.pageIds.last()
                second = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1)).also { fixturePage = it }
                secondPin = items.insert(WorkspaceItemEntity(packageName = app.packageName, className = app.className,
                    userSerial = app.userSerial, container = "WORKSPACE", cellIndex = 1, pageId = second)).also { fixtureItem = it }
            } else {
                first = initial.pageIds[initial.pageIds.lastIndex - 1]
                second = initial.pageIds.last()
                secondPin = null
            }
            val fixture = state("fixture pages") { second in it.pageIds }
            val fixturePages = fixture.pageIds
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                val main = requireNotNull(controller.mainPageId())
                val homeState = state("Home initialization") { it.activePageId == main }
                scenario.onActivity { it.findViewById<WorkspaceView>(R.id.workspace).onEmptyAreaLongClick!!.invoke() }
                val mainLabel = context.getString(R.string.home_edit_main_page_position, homeState.pageIds.indexOf(main) + 1, homeState.pageIds.size)
                awaitNode("main page marker") { it.className == android.widget.ImageButton::class.java.name && it.contentDescription?.toString() == mainLabel }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                awaitCondition("initial overview dismissal") {
                    var closed = false
                    scenario.onActivity { closed = it.findViewById<WorkspaceView>(R.id.workspace).scaleX == 1f }
                    closed
                }
                controller.selectWorkspacePage(first)
                state("first fixture selected") { it.activePageId == first && !it.isDragPagePreview }
                instrumentation.waitForIdleSync()
                scenario.onActivity { it.findViewById<WorkspaceView>(R.id.workspace).onEmptyAreaLongClick!!.invoke() }
                val firstLabel = context.getString(if (first == fixture.mainPageId) R.string.home_edit_main_page_position else R.string.workspace_page_position, fixturePages.indexOf(first) + 1, fixturePages.size)
                val secondLabel = context.getString(if (second == fixture.mainPageId) R.string.home_edit_main_page_position else R.string.workspace_page_position, fixturePages.indexOf(second) + 1, fixturePages.size)
                swipe(preview(firstLabel, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD), true)
                state("second existing page") { it.activePageId == second && !it.isDragPagePreview }
                awaitNode("selected page marker") { it.className == android.widget.ImageButton::class.java.name && it.contentDescription?.toString() == secondLabel }
                awaitCondition("the real second page content") {
                    var bound = false
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val selected = controller.state.value
                        val content = workspace.contentAt(1)
                        bound = selected.activePageId == second && content == selected.workspaceCells[1] &&
                            (secondPin == null || (content as? CellContent.App)?.pinId == secondPin) && workspace.scaleX in 0.01f..0.82f && workspace.scaleX == workspace.scaleY
                    }
                    bound
                }
                assertEquals("Swiping an existing page must not create a page", fixturePages, pages.getAll().map { it.id })

                swipe(preview(secondLabel, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD), true)
                val addLabel = context.getString(R.string.menu_add_workspace_page)
                preview(addLabel, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                assertEquals(fixturePages, pages.getAll().map { it.id })
                assertEquals(second, controller.state.value.activePageId)

                val widgets = graph.widgetDao
                val existingWidgets = widgets.all()
                val provider = AppWidgetManager.getInstance(context).getInstalledProvidersForProfile(Process.myUserHandle())
                    .first { it.provider == ComponentName(context, WidgetFixtureProvider::class.java) }
                val widgetLabel = provider.loadLabel(context.packageManager).toString()
                val handleLabel = context.getString(R.string.home_edit_widgets)
                fun handle(action: Int) = awaitNode("widget handle") {
                    it.contentDescription?.toString() == handleLabel && it.actionList.any { a -> a.id == action }
                }
                fun openFilteredCatalog() {
                    assertTrue(handle(ACTION_EXPAND.id).performAction(ACTION_EXPAND.id))
                    val search = awaitNode("widget search") {
                        it.isEditable && it.actionList.any { a -> a.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
                    }
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, widgetLabel)
                    }
                    assertTrue(search.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
                    val providerNode = awaitNode("fixture provider") {
                        it.actionList.any { a -> a.id == ACTION_EXPAND.id } &&
                            it.findVisible { descendant -> descendant.text?.toString()?.contains(widgetLabel) == true } != null
                    }
                    assertTrue(providerNode.performAction(ACTION_EXPAND.id))
                }
                fun widgetButton(enabled: Boolean) = awaitNode("fixture widget button") {
                    it.className == android.view.View::class.java.name && it.isClickable &&
                        it.isEnabled == enabled &&
                        it.actionList.none { action -> action.id == ACTION_EXPAND.id || action.id == ACTION_COLLAPSE.id } &&
                        it.findVisible { descendant ->
                            descendant.text?.toString()?.contains(widgetLabel) == true ||
                                descendant.contentDescription?.toString()?.contains(widgetLabel) == true
                        } != null
                }
                openFilteredCatalog()
                val disabledWidget = widgetButton(false)
                assertFalse(disabledWidget.isEnabled)
                disabledWidget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertEquals(existingWidgets, widgets.all())
                assertEquals(second, controller.state.value.activePageId)
                assertTrue(handle(ACTION_COLLAPSE.id).performAction(ACTION_COLLAPSE.id))
                swipe(preview(addLabel, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD), false)
                preview(secondLabel, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                openFilteredCatalog()
                assertTrue(widgetButton(true).isEnabled)
                assertTrue(handle(ACTION_COLLAPSE.id).performAction(ACTION_COLLAPSE.id))
                swipe(preview(secondLabel, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD), true)
                assertEquals("Entering and leaving add-preview must not create a page", fixturePages, pages.getAll().map { it.id })
                val add = awaitNode("add page button") { node ->
                    node.className == android.widget.TextView::class.java.name && node.contentDescription?.toString() == addLabel && node.isClickable
                }
                assertTrue(add.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                clickedAdd = true
                val created = state("newly created page") { it.pageIds.size == fixturePages.size + 1 && it.activePageId !in fixturePages }
                createdPage = created.activePageId
                assertEquals(fixturePages + created.activePageId, pages.getAll().map { it.id })
                assertTrue("The new page must be empty", created.workspaceCells.isEmpty())
                assertEquals(created.activePageId, graph.workspaceRepository.savedActivePageId())
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                awaitCondition("overview dismissal") {
                    var closed = false
                    scenario.onActivity { closed = it.findViewById<WorkspaceView>(R.id.workspace).scaleX == 1f }
                    closed
                }
                assertEquals(created.activePageId, controller.state.value.activePageId)
                fixtureItem?.let { id -> assertTrue("The fixture item must remain intact", items.getAll().any { it.id == id }) }
            }
        } finally {
            try {
                if (createdPage == null && clickedAdd) {
                    createdPage = kotlinx.coroutines.withTimeoutOrNull(10_000) {
                        controller.state.first { state ->
                            state.pageIds.any { it !in initial.pageIds && it != fixturePage }
                        }.pageIds.first { it !in initial.pageIds && it != fixturePage }
                    }
                }
                controller.selectWorkspacePage(initial.activePageId)
                state("restoring original page") { it.activePageId == initial.activePageId && !it.isDragPagePreview }
                fixtureItem?.let { items.deleteById(it) }
                for (id in listOfNotNull(createdPage, fixturePage)) {
                    assertEquals("Fixture page must be empty during cleanup", 1, pages.deleteIfEmpty(id))
                    state("removing fixture page") { id !in it.pageIds }
                }
            } finally {
                val edit = preferences.edit()
                for (key in keys) {
                    val value = saved[key]
                    if (value is Boolean) edit.putBoolean(key, value) else edit.remove(key)
                }
                edit.commit()
            }
        }
    }
}
