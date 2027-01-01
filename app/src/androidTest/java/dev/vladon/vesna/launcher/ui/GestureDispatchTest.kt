package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.toFolderActionStorage
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Home gesture bindings (#183 phase 1): the two-finger swipe up, the
 * pinch in and out on an empty grid dispatch the bound action and never
 * fire during a one-finger page swipe. The events are constructed
 * programmatically because the shell injection cannot drive two pointers.
 */
@RunWith(AndroidJUnit4::class)
class GestureDispatchTest {

    @Test
    fun swipeDownNotificationHapticRequestsViewFeedbackOnlyWhenEnabled() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "swipe-down-haptic-dispatch-${UUID.randomUUID()}"
        val preferences = WorkspacePreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        try {
            instrumentation.runOnMainSync {
                val calls = mutableListOf<Int>()
                val view = object : View(context) {
                    override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                        calls.add(feedbackConstant)
                        return false
                    }
                }
                val binding = preferences.gestureBindingValue(GestureId.SWIPE_DOWN)
                assertEquals(GestureAction.EXPAND_NOTIFICATIONS, binding.action)
                performGestureHaptic(view, GestureId.SWIPE_DOWN, binding, preferences)
                assertEquals(listOf(HapticFeedbackConstants.CLOCK_TICK), calls)

                preferences.swipeDownNotificationsHapticEnabled = false
                performGestureHaptic(view, GestureId.SWIPE_DOWN, binding, preferences)
                assertEquals(listOf(HapticFeedbackConstants.CLOCK_TICK), calls)

                preferences.swipeDownNotificationsHapticEnabled = true
                performGestureHaptic(view, GestureId.SWIPE_DOWN, binding, preferences)
                assertEquals(listOf(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackConstants.CLOCK_TICK), calls)

                preferences.setGestureBinding(GestureId.SWIPE_UP, GestureAction.OPEN_DRAWER)
                val drawer = preferences.gestureBindingValue(GestureId.SWIPE_UP)
                calls.clear()
                performGestureHaptic(view, GestureId.SWIPE_UP, drawer, preferences)
                preferences.drawerSwipeHaptic = false
                performGestureHaptic(view, GestureId.SWIPE_UP, drawer, preferences)
                assertEquals(listOf(HapticFeedbackConstants.CLOCK_TICK), calls)
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun otherGesturesActionsAndTargetsNeverRequestNotificationHaptic() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "swipe-down-haptic-other-${UUID.randomUUID()}"
        val protectedName = "$name-protected"
        val preferences = WorkspacePreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE), context.getSharedPreferences(protectedName, Context.MODE_PRIVATE))
        try {
            instrumentation.runOnMainSync {
                val calls = mutableListOf<Int>()
                val view = object : View(context) {
                    override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                        calls.add(feedbackConstant)
                        return false
                    }
                }
                val notificationBinding = preferences.gestureBindingValue(GestureId.SWIPE_DOWN)
                for (gesture in GestureId.ALL.filter { it != GestureId.SWIPE_DOWN }) {
                    performGestureHaptic(view, gesture, notificationBinding, preferences)
                    assertTrue("$gesture must not vibrate", calls.isEmpty())
                }
                for (action in GestureAction.entries.filter { it != GestureAction.EXPAND_NOTIFICATIONS }) {
                    if (action == GestureAction.JUMP_TO_PAGE) {
                        assertTrue(preferences.setJumpPageBinding(GestureId.SWIPE_DOWN, PageTarget(UUID.randomUUID().toString(), 1L)))
                    } else {
                        preferences.setGestureBinding(GestureId.SWIPE_DOWN, action)
                    }
                    val binding = preferences.gestureBindingValue(GestureId.SWIPE_DOWN)
                    assertEquals(action, binding.action)
                    performGestureHaptic(view, GestureId.SWIPE_DOWN, binding, preferences)
                    assertTrue("$action must not vibrate", calls.isEmpty())
                }
                val app = AppKey("personal.example", "personal.example.Main")
                for (target in listOf(app, app.copy(shortcutId = "shortcut"))) {
                    assertTrue(preferences.setTargetBinding(GestureId.SWIPE_DOWN, target, preferences.gestureBindingValue(GestureId.SWIPE_DOWN)))
                    val binding = preferences.gestureBindingValue(GestureId.SWIPE_DOWN)
                    assertEquals(target, binding.target)
                    performGestureHaptic(view, GestureId.SWIPE_DOWN, binding, preferences)
                    assertTrue("$target must not vibrate", calls.isEmpty())
                }
            }
        } finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences(protectedName)
        }
    }

    private fun twoPointerEvent(
        action: Int,
        x0: Float, y0: Float,
        x1: Float?, y1: Float?,
    ): MotionEvent {
        val props0 = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords0 = MotionEvent.PointerCoords().apply { x = x0; y = y0; pressure = 1f; size = 1f }
        if (x1 == null || y1 == null) {
            return MotionEvent.obtain(0, System.currentTimeMillis(), action, x0, y0, 0)
        }
        val props1 = MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords1 = MotionEvent.PointerCoords().apply { x = x1; y = y1; pressure = 1f; size = 1f }
        return MotionEvent.obtain(
            0, System.currentTimeMillis(), action, 2, arrayOf(props0, props1),
            arrayOf(coords0, coords1), 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    private fun moveEvent(action: Int, x0: Float, y0: Float, x1: Float, y1: Float): MotionEvent {
        val props0 = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val props1 = MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords0 = MotionEvent.PointerCoords().apply { x = x0; y = y0; pressure = 1f; size = 1f }
        val coords1 = MotionEvent.PointerCoords().apply { x = x1; y = y1; pressure = 1f; size = 1f }
        return MotionEvent.obtain(
            0, System.currentTimeMillis(), action, 2, arrayOf(props0, props1),
            arrayOf(coords0, coords1), 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    @Test
    fun defaultPageGestureAndHomeBindingReturnFromASecondaryPage() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val pages = graph.database.workspacePageDao()
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(GestureId.TWO_FINGER_SWIPE_UP.preferenceKey, "gesture_home_button", "gesture_home_button_main_page_only")
        val saved = stored.all.filterKeys { it in keys }
        val preferences = WorkspacePreferences(context)
        val initial = withTimeout(10_000) {
            controller.state.first { it.mainPageId != null && it.mainPageId in it.pageIds }
        }
        val main = requireNotNull(initial.mainPageId)
        val second = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        try {
            preferences.setGestureBinding(GestureId.TWO_FINGER_SWIPE_UP, GestureAction.DEFAULT_PAGE)
            preferences.homeButtonBinding = GestureAction.DEFAULT_PAGE
            preferences.homeButtonMainPageOnly = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                withTimeout(10_000) { controller.state.first { it.activePageId == main } }
                suspend fun selectSecond() {
                    controller.selectWorkspacePage(second)
                    withTimeout(10_000) { controller.state.first { it.activePageId == second && !it.isDragPagePreview } }
                    instrumentation.waitForIdleSync()
                }
                suspend fun awaitMain() {
                    withTimeout(10_000) { controller.state.first { it.activePageId == main && !it.isDragPagePreview } }
                    assertEquals(main, graph.database.workspaceStateDao().get()?.activePageId)
                }

                selectSecond()
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val x0 = workspace.width * .35f
                    val x1 = workspace.width * .65f
                    val y0 = workspace.height * .8f
                    val y1 = workspace.height * .45f
                    listOf(
                        twoPointerEvent(MotionEvent.ACTION_DOWN, x0, y0, null, null),
                        twoPointerEvent(MotionEvent.ACTION_POINTER_DOWN, x0, y0, x1, y0),
                        moveEvent(MotionEvent.ACTION_MOVE, x0, (y0 + y1) / 2, x1, (y0 + y1) / 2),
                        moveEvent(MotionEvent.ACTION_MOVE, x0, y1, x1, y1),
                        twoPointerEvent(MotionEvent.ACTION_UP, x0, y1, null, null),
                    ).forEach { event ->
                        try { workspace.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    assertEquals(GestureId.TWO_FINGER_SWIPE_UP, workspace.lastFiredGesture)
                }
                awaitMain()

                selectSecond()
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                }
                awaitMain()
                scenario.recreate()
                assertEquals(GestureAction.DEFAULT_PAGE, WorkspacePreferences(context).homeButtonBinding)
                assertEquals(GestureAction.DEFAULT_PAGE, WorkspacePreferences(context).gestureBinding(GestureId.TWO_FINGER_SWIPE_UP))
                preferences.homeButtonMainPageOnly = false
                selectSecond()
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                }
                awaitMain()
            }
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId } }
                assertEquals(1, pages.deleteIfEmpty(second))
                withTimeout(10_000) { controller.state.first { second !in it.pageIds } }
            } finally {
                val edit = stored.edit()
                for (key in keys) {
                    when (val value = saved[key]) {
                        is String -> edit.putString(key, value)
                        is Boolean -> edit.putBoolean(key, value)
                        else -> edit.remove(key)
                    }
                }
                edit.commit()
            }
        }
    }

    @Test
    fun jumpBindingsDispatchForEveryGestureAndUnassignedSwipeUpStillOpensDrawer(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val pages = graph.database.workspacePageDao()
        val preferences = WorkspacePreferences(context)
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = GestureId.ALL.map { it.preferenceKey } + listOf(
            "gesture_home_button", "gesture_home_button_main_page_only", "drawer_opens_by_swipe", WorkspacePreferences.DRAWER_OPENS_BY_ICON,
        )
        val saved = stored.all.filterKeys { it in keys }
        val initial = withTimeout(10_000) {
            controller.state.first { it.mainPageId != null && it.mainPageId in it.pageIds }
        }
        val main = requireNotNull(initial.mainPageId)
        val source = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        var targetPage: Long? = null
        try {
            val targetId = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
            targetPage = targetId
            val target = graph.workspaceRepository.jumpPageChoices().first { it.pageId == targetId }
            for (gesture in GestureId.ALL) {
                assertTrue(graph.workspaceRepository.bindJumpPage(gesture, target))
            }
            assertTrue(graph.workspaceRepository.bindJumpPage(null, target))
            preferences.drawerOpensBySwipe = true
            preferences.homeButtonMainPageOnly = true

            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                suspend fun selectSource() {
                    controller.selectWorkspacePage(source)
                    withTimeout(10_000) {
                        controller.state.first { it.activePageId == source && !it.isDragPagePreview }
                    }
                    instrumentation.waitForIdleSync()
                }
                suspend fun awaitPage(page: Long) {
                    withTimeout(10_000) {
                        controller.state.first { it.activePageId == page && !it.isDragPagePreview }
                    }
                }
                for (gesture in GestureId.ALL) {
                    selectSource()
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        if (gesture == GestureId.SWIPE_UP) workspace.onSwipeUp?.invoke()
                        else workspace.onGesture?.invoke(gesture)
                    }
                    awaitPage(targetId)
                    assertEquals(targetId, graph.database.workspaceStateDao().get()?.activePageId)
                }

                selectSource()
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                }
                awaitPage(main)
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                }
                awaitPage(targetId)

                stored.edit().putString(GestureId.SWIPE_UP.preferenceKey, "target:work:missing").commit()
                selectSource()
                scenario.onActivity { activity ->
                    activity.findViewById<WorkspaceView>(R.id.workspace).onSwipeUp?.invoke()
                    assertFalse(activity.findViewById<DrawerView>(R.id.drawer).isOpen)
                }

                preferences.setGestureBinding(GestureId.SWIPE_UP, GestureAction.NONE)
                selectSource()
                scenario.onActivity { activity ->
                    activity.findViewById<WorkspaceView>(R.id.workspace).onSwipeUp?.invoke()
                    assertTrue(activity.findViewById<DrawerView>(R.id.drawer).isOpen)
                }
            }
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId } }
                assertEquals(1, pages.deleteIfEmpty(source))
                targetPage?.let { assertEquals(1, pages.deleteIfEmpty(it)) }
            } finally {
                val edit = stored.edit()
                for (key in keys) {
                    when (val value = saved[key]) {
                        is String -> edit.putString(key, value)
                        is Boolean -> edit.putBoolean(key, value)
                        else -> edit.remove(key)
                    }
                }
                edit.commit()
            }
        }
    }

    @Test
    fun cardsManagerMasksDrawerAndBackSurvivesStop() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                drawer.open(showKeyboard = false)
                val close = drawer.findViewById<View>(R.id.drawer_close)
                assertTrue(close.requestFocus())
                instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
                assertTrue(drawer.isOpen)
                assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, drawer.descendantFocusability)
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, drawer.importantForAccessibility)
                assertFalse(close.requestFocus())
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                fun count() = (0 until root.childCount).count { root.getChildAt(it) is FeedView }
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                assertEquals(1, count())
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(1, count())
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(0, count())
                assertTrue(drawer.isOpen)
                assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, drawer.descendantFocusability)
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, drawer.importantForAccessibility)
                assertTrue(drawer.findViewById<View>(R.id.drawer_close).hasFocus())
                drawer.openSearch()
                assertTrue(drawer.findViewById<View>(R.id.drawer_search).requestFocus())
                instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
                assertEquals(1, count())
                assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, drawer.descendantFocusability)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                fun count() = (0 until root.childCount).count { root.getChildAt(it) is FeedView }
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val search = drawer.findViewById<View>(R.id.drawer_search)
                assertEquals(1, count())
                assertFalse(search.hasFocus())
                assertFalse(ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
                activity.onBackPressedDispatcher.onBackPressed()
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(0, count())
                assertTrue(drawer.isOpen)
                assertTrue(search.hasFocus())
                drawer.close()
                instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                fun count() = (0 until root.childCount).count { root.getChildAt(it) is FeedView }
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                assertFalse(drawer.isOpen)
                assertEquals(1, count())
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(1, count())
                assertFalse(drawer.isOpen)
                activity.onBackPressedDispatcher.onBackPressed()
                assertEquals(0, count())
                assertFalse(drawer.isOpen)
            }
        }
    }

    @Test
    fun recreatingHomeRestoresCardsManagerAndUnsavedEditorWithoutOpeningIme() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val shared = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = FeedPreferences.SHOW_KEYBOARD_ON_OPEN
        val previous = shared.all[key]
        fun descendants(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
        }
        fun feed(activity: HomeActivity): FeedView =
            descendants(activity.findViewById(R.id.launcher_root)).filterIsInstance<FeedView>().single()
        fun button(root: View, label: String): TextView =
            descendants(root).filterIsInstance<TextView>().first { it.text.toString() == label && it.isClickable }
        try {
            FeedPreferences(context).showKeyboardOnOpen = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
                }
                scenario.recreate()
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val overlay = feed(activity)
                    assertTrue(descendants(overlay).filterIsInstance<TextView>()
                        .any { it.text.toString() == context.getString(R.string.feed_cards_manager) })
                    assertTrue(button(overlay, context.getString(R.string.feed_add_card)).performClick())
                    descendants(overlay).filterIsInstance<EditText>().first().setText("Unsaved draft")
                }
                scenario.recreate()
                instrumentation.waitForIdleSync()
                val deadline = SystemClock.uptimeMillis() + 5_000
                var imeHidden = false
                while (!imeHidden && SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity { activity ->
                        val insets = ViewCompat.getRootWindowInsets(feed(activity))
                        imeHidden = insets != null && !insets.isVisible(WindowInsetsCompat.Type.ime())
                    }
                    if (!imeHidden) SystemClock.sleep(20)
                }
                assertTrue("IME should be hidden after restoring the editor", imeHidden)
                scenario.onActivity { activity ->
                    val overlay = feed(activity)
                    assertTrue(descendants(overlay).filterIsInstance<TextView>()
                        .any { it.text.toString() == context.getString(R.string.feed_card_details) })
                    val draft = descendants(overlay).filterIsInstance<EditText>().first()
                    assertEquals("Unsaved draft", draft.text.toString())
                    assertFalse(draft.isFocused)
                    activity.onBackPressedDispatcher.onBackPressed()
                    assertTrue(descendants(overlay).filterIsInstance<TextView>()
                        .any { it.text.toString() == context.getString(R.string.feed_cards_manager) })
                }
            }
        } finally {
            val edit = shared.edit()
            if (previous is Boolean) edit.putBoolean(key, previous) else edit.remove(key)
            edit.commit()
        }
    }

    @Test
    fun homeFeedWaitsForImeAndCancelsStaleRequests(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val controller = VesnaApplication.graph(context).controller
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("gesture_home_button", "gesture_home_button_main_page_only", FeedPreferences.SHOW_KEYBOARD_ON_OPEN)
        val saved = stored.all.filterKeys { it in keys }
        val initial = withTimeout(10_000) { controller.state.first { it.mainPageId != null && it.mainPageId in it.pageIds } }
        try {
            stored.edit().putString("gesture_home_button", GestureAction.OPEN_FEED.preferenceValue)
                .putBoolean("gesture_home_button_main_page_only", false)
                .putBoolean(FeedPreferences.SHOW_KEYBOARD_ON_OPEN, false).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                controller.selectWorkspacePage(requireNotNull(initial.mainPageId))
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.mainPageId && !it.isDragPagePreview } }
                instrumentation.waitForIdleSync()
                val deadline = SystemClock.uptimeMillis() + 5_000
                var profilesReady = false
                while (!profilesReady && SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity { profilesReady = it.findViewById<DrawerView>(R.id.drawer).eligibleProfileSerials.isNotEmpty() }
                    if (!profilesReady) SystemClock.sleep(20)
                }
                assertTrue("Profile snapshot did not become ready", profilesReady)
                fun visibleFeed(activity: HomeActivity): Boolean {
                    val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                    return (0 until root.childCount).any { root.getChildAt(it) is FeedView }
                }
                fun insets(activity: HomeActivity, visible: Boolean) {
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val current = requireNotNull(ViewCompat.getRootWindowInsets(workspace))
                    val ime = WindowInsetsCompat.Type.ime()
                    val next = WindowInsetsCompat.Builder(current)
                        .setInsets(ime, if (visible) Insets.of(0, 0, 0, 300) else Insets.NONE)
                        .setVisible(ime, visible).build()
                    activity.updateSystemBarInsets(next)
                }
                fun home(activity: HomeActivity) {
                    activity.findViewById<DrawerView>(R.id.drawer).openSearch()
                    insets(activity, true)
                    instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                    assertFalse(visibleFeed(activity))
                }
                scenario.onActivity { activity -> home(activity); insets(activity, false) }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertTrue(visibleFeed(activity))
                    activity.onBackPressedDispatcher.onBackPressed()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    home(activity)
                    val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                    val now = SystemClock.uptimeMillis()
                    val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, root.width / 2f, root.height / 2f, 0)
                    val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, root.width / 2f, root.height / 2f, 0)
                    try {
                        activity.dispatchTouchEvent(down)
                        activity.dispatchTouchEvent(cancel)
                    } finally {
                        down.recycle()
                        cancel.recycle()
                    }
                    insets(activity, false)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { assertFalse(visibleFeed(it)) }
                scenario.onActivity { activity ->
                    home(activity)
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    drawer.open(showKeyboard = false)
                    drawer.close()
                    insets(activity, false)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { assertFalse(visibleFeed(it)) }
                scenario.onActivity { activity ->
                    home(activity)
                    stored.edit().putString("gesture_home_button", GestureAction.OPEN_DRAWER.preferenceValue).commit()
                    insets(activity, false)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { assertFalse(visibleFeed(it)) }
            }
        } finally {
            controller.selectWorkspacePage(initial.activePageId)
            withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId && !it.isDragPagePreview } }
            val edit = stored.edit()
            for (key in keys) when (val value = saved[key]) {
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                else -> edit.remove(key)
            }
            edit.commit()
        }
    }

    @Test
    fun feedInitialKeyboardIsNotRequestedForCardsManagerOrEditorReturn(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(GestureId.TWO_FINGER_SWIPE_UP.preferenceKey, FeedPreferences.SHOW_KEYBOARD_ON_OPEN)
        val saved = stored.all.filterKeys { it in keys }
        val controller = VesnaApplication.graph(context).controller
        withTimeout(10_000) { controller.state.first { it.mainPageId != null && it.mainPageId in it.pageIds } }
        fun descendants(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
        }
        fun await(message: String, condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < deadline && !condition()) {
                SystemClock.sleep(20)
            }
            assertTrue(message, condition())
        }
        try {
            stored.edit().putString(GestureId.TWO_FINGER_SWIPE_UP.preferenceKey, GestureAction.OPEN_FEED.preferenceValue).commit()
            val options = FeedPreferences(context)
            options.showKeyboardOnOpen = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    activity.findViewById<WorkspaceView>(R.id.workspace).onGesture?.invoke(GestureId.TWO_FINGER_SWIPE_UP)
                }
                await("Normal feed search should receive focus") {
                    var focused = false
                    scenario.onActivity { activity ->
                        val feed = descendants(activity.findViewById(R.id.launcher_root))
                            .filterIsInstance<FeedView>().firstOrNull { it.isAttachedToWindow }
                        focused = feed?.let { descendants(it).filterIsInstance<EditText>().firstOrNull()?.isFocused } == true
                    }
                    focused
                }
                scenario.onActivity { activity ->
                    activity.onBackPressedDispatcher.onBackPressed()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(activity, Intent("dev.vladon.vesna.launcher.action.MANAGE_CARDS"))
                    val feed = descendants(activity.findViewById(R.id.launcher_root)).filterIsInstance<FeedView>().single()
                    assertTrue(feed.handleBack())
                    assertFalse(descendants(feed).filterIsInstance<EditText>().first().isFocused)
                    activity.onBackPressedDispatcher.onBackPressed()
                }
                instrumentation.waitForIdleSync()
                await("Keyboard should be hidden before reopening") {
                    var hidden = false
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val insets = ViewCompat.getRootWindowInsets(workspace)
                        hidden = insets != null && !insets.isVisible(WindowInsetsCompat.Type.ime())
                    }
                    hidden
                }
                options.showKeyboardOnOpen = false
                scenario.onActivity { activity ->
                    activity.findViewById<WorkspaceView>(R.id.workspace).onGesture?.invoke(GestureId.TWO_FINGER_SWIPE_UP)
                    val feed = descendants(activity.findViewById(R.id.launcher_root)).filterIsInstance<FeedView>().single()
                    assertFalse(descendants(feed).filterIsInstance<EditText>().first().isFocused)
                    activity.onBackPressedDispatcher.onBackPressed()
                }
            }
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

    @Test
    fun feedBindingsOpenRealFeedOnSecondaryPageAndBackRestoresHome(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val pages = graph.database.workspacePageDao()
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(GestureId.TWO_FINGER_SWIPE_UP.preferenceKey, "gesture_home_button", "gesture_home_button_main_page_only", FeedPreferences.SHOW_BEFORE_FIRST_PAGE, FeedPreferences.EDGE_SWIPE, FeedPreferences.SHOW_KEYBOARD_ON_OPEN)
        val saved = stored.all.filterKeys { it in keys }
        val initial = withTimeout(10_000) { controller.state.first { it.mainPageId != null && it.mainPageId in it.pageIds } }
        val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        val folderId = graph.database.folderDao().insert(FolderEntity(title = "Feed fixture", cellIndex = 0, pageId = page, swipeDownAction = FolderAction.Global(GestureAction.OPEN_FEED).toFolderActionStorage()))
        graph.database.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "feed.fixture", className = "feed.fixture.Main", container = "WORKSPACE", cellIndex = 0, folderId = folderId, pageId = null, restoredPending = true))
        try {
            FeedPreferences(context).showBeforeFirstPage = false
            FeedPreferences(context).edgeSwipe = false
            FeedPreferences(context).showKeyboardOnOpen = false
            val preferences = WorkspacePreferences(context)
            preferences.setGestureBinding(GestureId.TWO_FINGER_SWIPE_UP, GestureAction.OPEN_FEED)
            preferences.homeButtonBinding = GestureAction.OPEN_FEED
            preferences.homeButtonMainPageOnly = false
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.recreate()
                instrumentation.waitForIdleSync()
                controller.selectWorkspacePage(page)
                withTimeout(10_000) { controller.state.first { it.activePageId == page && !it.isDragPagePreview && (it.workspaceCells[0] as? CellContent.FolderCell)?.folder?.id == folderId } }
                instrumentation.waitForIdleSync()
                assertEquals(GestureAction.OPEN_FEED, WorkspacePreferences(context).gestureBinding(GestureId.TWO_FINGER_SWIPE_UP))
                assertEquals(GestureAction.OPEN_FEED, WorkspacePreferences(context).homeButtonBinding)
                scenario.onActivity { activity ->
                    val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    fun feedCount() = (0 until root.childCount).count { root.getChildAt(it) is FeedView }
                    workspace.onGesture?.invoke(GestureId.TWO_FINGER_SWIPE_UP)
                    assertEquals(1, feedCount())
                    assertFalse(workspace.isShown)
                    activity.onBackPressedDispatcher.onBackPressed()
                    assertEquals(0, feedCount())
                    assertTrue(workspace.isShown)
                    instrumentation.callActivityOnNewIntent(activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                    assertEquals(1, feedCount())
                    activity.onBackPressedDispatcher.onBackPressed()
                    assertEquals(0, feedCount())
                    val folder = (controller.state.value.workspaceCells[0] as CellContent.FolderCell).folder
                    workspace.onFolderSwipe?.invoke(0, folder, true)
                    assertEquals(1, feedCount())
                    activity.onBackPressedDispatcher.onBackPressed()
                    assertEquals(0, feedCount())
                    activity.findViewById<DrawerView>(R.id.drawer).open()
                    workspace.onGesture?.invoke(GestureId.TWO_FINGER_SWIPE_UP)
                    assertEquals(0, feedCount())
                }
            }
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId } }
                graph.database.workspaceItemDao().deleteFolderMembers(folderId)
                graph.database.folderDao().deleteById(folderId)
                assertEquals(1, pages.deleteIfEmpty(page))
            } finally {
                val edit = stored.edit()
                for (key in keys) {
                    when (val value = saved[key]) {
                        is String -> edit.putString(key, value)
                        is Boolean -> edit.putBoolean(key, value)
                        else -> edit.remove(key)
                    }
                }
                edit.commit()
            }
        }
    }

    @Test
    fun desktopPreviewsGestureOpensEditOverviewAndBackPreservesItems() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val pages = graph.database.workspacePageDao()
        val items = graph.database.workspaceItemDao()
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(GestureId.TWO_FINGER_SWIPE_UP.preferenceKey, "workspace_layout_locked", "gesture_hint_shown")
        val saved = stored.all.filterKeys { it in keys }
        val initial = withTimeout(10_000) { controller.state.first { it.mainPageId != null && it.mainPageId in it.pageIds } }
        val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        val item = items.insert(WorkspaceItemEntity(
            packageName = "preview.fixture", className = "preview.fixture.Main", container = "WORKSPACE",
            cellIndex = 0, pageId = page, restoredPending = true,
        ))
        try {
            stored.edit().putBoolean("workspace_layout_locked", false).putBoolean("gesture_hint_shown", true).commit()
            WorkspacePreferences(context).setGestureBinding(GestureId.TWO_FINGER_SWIPE_UP, GestureAction.DESKTOP_PREVIEWS)
            controller.selectWorkspacePage(page)
            withTimeout(10_000) { controller.state.first { it.activePageId == page && !it.isDragPagePreview } }
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                val before = items.getAll().sortedBy { it.id }
                assertTrue(before.any { it.id == item })
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    listOf(
                        twoPointerEvent(MotionEvent.ACTION_DOWN, 500f, 1200f, null, null),
                        twoPointerEvent(MotionEvent.ACTION_POINTER_DOWN, 500f, 1200f, 620f, 1200f),
                        moveEvent(MotionEvent.ACTION_MOVE, 500f, 1150f, 620f, 1150f),
                        moveEvent(MotionEvent.ACTION_MOVE, 500f, 1050f, 620f, 1050f),
                        moveEvent(MotionEvent.ACTION_MOVE, 500f, 950f, 620f, 950f),
                        twoPointerEvent(MotionEvent.ACTION_UP, 500f, 950f, null, null),
                    ).forEach(workspace::dispatchTouchEvent)
                    assertEquals(GestureId.TWO_FINGER_SWIPE_UP, workspace.lastFiredGesture)
                }
                val deadline = android.os.SystemClock.uptimeMillis() + 10_000
                var overviewFocused = false
                while (android.os.SystemClock.uptimeMillis() < deadline && !overviewFocused) {
                    val root = instrumentation.uiAutomation.rootInActiveWindow
                    overviewFocused = root?.findAccessibilityNodeInfosByText(context.getString(R.string.home_edit_widgets))
                        ?.any { it.text?.toString() == context.getString(R.string.home_edit_widgets) } == true
                    if (!overviewFocused) android.os.SystemClock.sleep(50)
                }
                assertTrue("The edit overview must own the active window before Back", overviewFocused)
                val actionTop = instrumentation.uiAutomation.rootInActiveWindow
                    .findAccessibilityNodeInfosByText(context.getString(R.string.settings_tab_settings))
                    .first { it.text?.toString() == context.getString(R.string.settings_tab_settings) }
                    .let { android.graphics.Rect().also(it::getBoundsInScreen).top }
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val top = IntArray(2).also(workspace::getLocationOnScreen)[1]
                    assertTrue("Preview must fit above Settings", top + (workspace.height - workspace.paddingBottom) * workspace.scaleY <= actionTop + 1)
                    assertTrue(workspace.scaleX > 0f && workspace.scaleX < 1f)
                    assertEquals(workspace.scaleX, workspace.scaleY, 0.001f)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                val closeDeadline = android.os.SystemClock.uptimeMillis() + 10_000
                var closed = false
                while (android.os.SystemClock.uptimeMillis() < closeDeadline && !closed) {
                    scenario.onActivity { activity ->
                        closed = activity.findViewById<WorkspaceView>(R.id.workspace).scaleX == 1f
                    }
                    if (!closed) android.os.SystemClock.sleep(50)
                }
                assertTrue("Back must dismiss the collapsed edit overview", closed)
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    assertEquals(1f, workspace.scaleX, 0.001f)
                    assertEquals(1f, workspace.scaleY, 0.001f)
                    assertEquals(0f, workspace.translationY, 0.001f)
                }
                assertEquals(before, items.getAll().sortedBy { it.id })
            }
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                withTimeout(10_000) { controller.state.first { it.activePageId == initial.activePageId } }
                items.deleteById(item)
                assertEquals(1, pages.deleteIfEmpty(page))
            } finally {
                val edit = stored.edit()
                for (key in keys) {
                    when (val value = saved[key]) {
                        is String -> edit.putString(key, value)
                        is Boolean -> edit.putBoolean(key, value)
                        else -> edit.remove(key)
                    }
                }
                edit.commit()
            }
        }
    }

    @Test
    fun twoFingerSwipeUpRunsBoundDrawerAction() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        WorkspacePreferences(context).setGestureBinding(GestureId.TWO_FINGER_SWIPE_UP, GestureAction.OPEN_DRAWER)
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<View>(R.id.workspace)
                listOf(
                    twoPointerEvent(MotionEvent.ACTION_DOWN, 500f, 1200f, null, null),
                    twoPointerEvent(MotionEvent.ACTION_POINTER_DOWN, 500f, 1200f, 620f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 500f, 1150f, 620f, 1150f),
                    moveEvent(MotionEvent.ACTION_MOVE, 500f, 1050f, 620f, 1050f),
                    moveEvent(MotionEvent.ACTION_MOVE, 500f, 950f, 620f, 950f),
                    twoPointerEvent(MotionEvent.ACTION_UP, 500f, 950f, null, null),
                ).forEach(workspace::dispatchTouchEvent)
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                assertTrue(drawer.isOpen)
            }
        }
    }

    @Test
    fun pinchInRunsBoundDrawerAction() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        WorkspacePreferences(context).setGestureBinding(GestureId.PINCH_IN, GestureAction.OPEN_DRAWER)
        WorkspacePreferences(context).setGestureBinding(GestureId.TWO_FINGER_SWIPE_UP, GestureAction.NONE)
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                listOf(
                    twoPointerEvent(MotionEvent.ACTION_DOWN, 300f, 1200f, null, null),
                    twoPointerEvent(MotionEvent.ACTION_POINTER_DOWN, 300f, 1200f, 840f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 350f, 1200f, 790f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 420f, 1200f, 720f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 480f, 1200f, 660f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 520f, 1200f, 620f, 1200f),
                    twoPointerEvent(MotionEvent.ACTION_UP, 520f, 1200f, null, null),
                ).forEach(workspace::dispatchTouchEvent)
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                assertEquals(dev.vladon.vesna.launcher.settings.GestureId.PINCH_IN, workspace.lastFiredGesture)
                val bound = WorkspacePreferences(context).gestureBinding(GestureId.PINCH_IN)
                assertTrue(
                    "binding=" + bound + " isOpen=" + drawer.isOpen + " vis=" + drawer.visibility,
                    drawer.isOpen && bound == GestureAction.OPEN_DRAWER,
                )
            }
        }
    }

    @Test
    fun unassignedPinchOutDoesNothing() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        WorkspacePreferences(context).setGestureBinding(GestureId.PINCH_OUT, GestureAction.NONE)
        WorkspacePreferences(context).setGestureBinding(GestureId.TWO_FINGER_SWIPE_UP, GestureAction.NONE)
        WorkspacePreferences(context).setGestureBinding(GestureId.PINCH_IN, GestureAction.NONE)
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<View>(R.id.workspace)
                listOf(
                    twoPointerEvent(MotionEvent.ACTION_DOWN, 500f, 1200f, null, null),
                    twoPointerEvent(MotionEvent.ACTION_POINTER_DOWN, 500f, 1200f, 560f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 460f, 1200f, 640f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 420f, 1200f, 700f, 1200f),
                    moveEvent(MotionEvent.ACTION_MOVE, 380f, 1200f, 760f, 1200f),
                    twoPointerEvent(MotionEvent.ACTION_UP, 380f, 1200f, null, null),
                ).forEach(workspace::dispatchTouchEvent)
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                assertFalse(drawer.isOpen)
            }
        }
    }

    @Test
    fun secondFingerDuringPageSwipeSuppressesGestures() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        WorkspacePreferences(context).setGestureBinding(GestureId.TWO_FINGER_SWIPE_UP, GestureAction.OPEN_DRAWER)
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<View>(R.id.workspace)
                // A one-finger page swipe starts (past the 56 dp threshold)…
                workspace.dispatchTouchEvent(twoPointerEvent(MotionEvent.ACTION_DOWN, 900f, 1600f, null, null))
                workspace.dispatchTouchEvent(moveEvent(MotionEvent.ACTION_MOVE, 850f, 1600f, 850f, 1600f))
                workspace.dispatchTouchEvent(twoPointerEvent(MotionEvent.ACTION_MOVE, 700f, 1600f, 700f, 1600f))
                // …then the second finger arrives and both travel upward.
                workspace.dispatchTouchEvent(twoPointerEvent(MotionEvent.ACTION_POINTER_DOWN, 700f, 1600f, 820f, 1620f))
                workspace.dispatchTouchEvent(moveEvent(MotionEvent.ACTION_MOVE, 700f, 1500f, 820f, 1520f))
                workspace.dispatchTouchEvent(moveEvent(MotionEvent.ACTION_MOVE, 700f, 1350f, 820f, 1370f))
                workspace.dispatchTouchEvent(moveEvent(MotionEvent.ACTION_MOVE, 700f, 1200f, 820f, 1220f))
                workspace.dispatchTouchEvent(twoPointerEvent(MotionEvent.ACTION_UP, 700f, 1200f, null, null))
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                assertFalse(drawer.isOpen)
            }
        }
    }
}
