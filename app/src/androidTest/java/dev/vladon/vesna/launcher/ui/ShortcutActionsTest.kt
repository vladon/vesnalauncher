package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.GridCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShortcutActionsTest {
    @Test
    fun accessibilityOpensDrawerAppOptionsWithoutStartingADrag() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val menuItem = instrumentation.targetContext.getString(R.string.menu_add_to_workspace)
        val actionLabel = instrumentation.targetContext.getString(R.string.shortcut_options)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open() }
            val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK
            var acted = false
            assertTrue("No drawer tile accepted the accessibility action", until {
                home.onActivity { activity ->
                    val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                    val tile = list.getChildAt(0) ?: return@onActivity
                    val offered = tile.createAccessibilityNodeInfo().actionList.single { it.id == action.id }
                    assertEquals(actionLabel, offered.label.toString())
                    acted = tile.performAccessibilityAction(action.id, null)
                }
                acted
            })
            val automation = instrumentation.uiAutomation
            assertTrue("The drawer's Add to workspace menu did not open", until {
                automation.rootInActiveWindow?.findAccessibilityNodeInfosByText(menuItem)
                    ?.any { it.text?.toString() == menuItem } == true
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            home.onActivity { assertTrue("Back closed the drawer instead of the menu", it.findViewById<View>(R.id.drawer_search).isShown) }
        }
    }

    @Test
    fun longMenuActionGrowsAndRemainsAccessible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val label = List(3) { "Rename the folder containing shared work files" }.joinToString(" ")
        val shortLabel = "Cancel"
        var performed = false
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { activity ->
                val anchor = activity.findViewById<View>(R.id.menu_anchor)
                VesnaPopupMenu(anchor).apply {
                    add(label) { performed = true }
                    add(shortLabel) {}
                    show {}
                }
            }
            fun row(text: String) = automation.rootInActiveWindow?.findMenuAction(text)
            assertTrue("The long and short actions were not both visible", until {
                row(label) != null && row(shortLabel) != null
            })
            val longBounds = Rect().apply { row(label)!!.getBoundsInScreen(this) }
            val shortBounds = Rect().apply { row(shortLabel)!!.getBoundsInScreen(this) }
            assertTrue("The long label was constrained to one line", longBounds.height() > shortBounds.height())
            assertTrue(row(label)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            home.onActivity { assertTrue("Accessibility did not activate the wrapped action", performed) }
        }
    }

    @Test
    fun shortcutStripActionsAreOrderedAccessibleAndDismissTheirMenu() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val expected = listOf(R.string.menu_remove, R.string.menu_app_info, R.string.icon_swipe_edit)
        val labels = expected.map { instrumentation.targetContext.getString(it) }
        val activated = mutableListOf<Int>()
        var dismissals = 0
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            var originalDirection = View.LAYOUT_DIRECTION_INHERIT
            home.onActivity { activity ->
                val anchor = activity.findViewById<View>(R.id.menu_anchor)
                originalDirection = anchor.layoutDirection
                anchor.layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            try {
                fun action(label: String) = automation.rootInActiveWindow?.findVisible {
                    it.isClickable && it.contentDescription?.toString() == label
                }
                expected.forEachIndexed { index, _ ->
                    home.onActivity { activity ->
                        val anchor = activity.findViewById<View>(R.id.menu_anchor)
                        VesnaPopupMenu(anchor).apply {
                            addIconAction(R.string.icon_swipe_edit, R.drawable.ic_folder_edit) { activated += R.string.icon_swipe_edit }
                            addIconAction(R.string.menu_app_info, R.drawable.ic_popup_info) { activated += R.string.menu_app_info }
                            addIconAction(R.string.menu_remove, R.drawable.ic_popup_remove) { activated += R.string.menu_remove }
                            add("Fixture publisher shortcut") {}
                            show { dismissals++ }
                        }
                    }
                    assertTrue("All strip actions must be accessible", until { labels.all { action(it) != null } })
                    val bounds = labels.map { label -> Rect().apply { action(label)!!.getBoundsInScreen(this) } }
                    assertTrue("Strip actions must have positive bounds", bounds.all { it.width() > 0 && it.height() > 0 })
                    assertTrue("Strip actions must be ordered Remove, App info, Edit", bounds[0].right <= bounds[1].left && bounds[1].right <= bounds[2].left)
                    assertTrue(action(labels[index])!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue("The shortcut menu stayed open after activation", until { action(labels[index]) == null })
                    home.onActivity {
                        assertEquals(expected.take(index + 1), activated)
                        assertEquals(index + 1, dismissals)
                    }
                }
            } finally {
                home.onActivity { it.findViewById<View>(R.id.menu_anchor).layoutDirection = originalDirection }
            }
        }
    }

    @Test
    fun returningHomeDismissesHomeOptionsWithoutRestartingTheActivity() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val settings = context.getString(R.string.settings_tab_settings)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            lateinit var original: HomeActivity
            home.onActivity {
                original = it
                it.findViewById<DrawerView>(R.id.drawer).close()
            }
            fun originalHasWindowFocus(): Boolean {
                var focused = false
                home.onActivity {
                    assertSame(original, it)
                    focused = it.hasWindowFocus()
                }
                return focused
            }

            assertTrue("Home workspace was not ready for options", until {
                var ready = false
                home.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val anchor = activity.findViewById<View>(R.id.menu_anchor)
                    val frame = Rect()
                    anchor.getWindowVisibleDisplayFrame(frame)
                    ready = activity.hasWindowFocus() && !drawer.isOpen && !drawer.isShown &&
                        workspace.isShown && workspace.width > 0 && workspace.height > 0 &&
                        anchor.isShown && anchor.isAttachedToWindow && frame.width() > 0
                }
                ready
            })
            home.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                assertTrue(
                    "The workspace did not accept the Home options accessibility action",
                    workspace.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null),
                )
            }
            assertTrue("Home options did not open", until {
                automation.rootInActiveWindow?.findAccessibilityNodeInfosByText(settings)
                    ?.any { it.text?.toString() == settings } == true
            })
            assertTrue("Home options did not take window focus", until { !originalHasWindowFocus() })

            val command = "am start -W -a android.intent.action.MAIN -c android.intent.category.HOME " +
                "-f 0x10000000 -n ${context.packageName}/${HomeActivity::class.java.name}"
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use {
                val result = it.bufferedReader().readText()
                assertTrue(result, result.contains("Status: ok"))
            }
            // The active accessibility root can lag behind popup dismissal on Android 8.
            assertTrue("Home did not regain window focus after dismissing options", until(::originalHasWindowFocus))
        }
    }

    @Test
    fun rejectedDrawerLaunchAnnouncesFailureAndKeepsTheSearchEditable() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        // Present a stale drawer result without installing or disabling any package.
        // The actual Home click handler still calls Android to start the activity.
        val stale = LauncherApp(AppKey("dev.vladon.qa.missing", "dev.vladon.qa.missing.Main"), "Stale app")
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open() }
            assertTrue("The installed app list did not load", until {
                var catalogueLoaded = false
                home.onActivity {
                    catalogueLoaded = it.findViewById<RecyclerView>(R.id.drawer_list).childCount > 0
                }
                catalogueLoaded
            })
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val search = drawer.findViewById<EditText>(R.id.drawer_search)
                drawer.submitApps(listOf(stale))
                search.setText(stale.label)
                assertTrue(search.requestFocus())
            }
            assertTrue("The stale result was not displayed", until {
                var shown = false
                home.onActivity {
                    val tile = it.findViewById<RecyclerView>(R.id.drawer_list).getChildAt(0)
                    shown = tile?.contentDescription == stale.label
                }
                shown
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            val message = instrumentation.targetContext.getString(R.string.app_launch_failed)
            assertTrue("Launch failure message was not visible to accessibility", until {
                automation.rootInActiveWindow?.hasVisibleText(message) == true
            })
            home.onActivity { activity ->
                val search = activity.findViewById<EditText>(R.id.drawer_search)
                assertTrue(search.isShown && search.hasFocus())
                assertEquals(stale.label, search.text.toString())
            }
        }
    }

    @Test
    fun cancelledDrawerHoldDoesNotTakeOverTheNextScroll() {
        val apps = List(96) { index ->
            val pkg = "dev.vladon.qa.drawer$index"
            LauncherApp(AppKey(pkg, "$pkg.Main"), "Fixture $index")
        }
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open() }
            fun withList(action: (RecyclerView) -> Unit) {
                home.onActivity { action(it.findViewById(R.id.drawer_list)) }
            }
            assertTrue("The installed app list did not load", until {
                var loaded = false
                withList { loaded = it.childCount > 0 }
                loaded
            })
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).submitApps(apps) }
            var ready = false
            assertTrue("The scroll fixture did not become visible", until {
                withList { list ->
                    val first = list.getChildAt(0) ?: return@withList
                    val host = list.rootView.findViewById<DrawerView>(R.id.drawer)
                    if (first.contentDescription == apps[0].label && host.translationY == 0f &&
                        list.canScrollVertically(1) && list.hasWindowFocus()
                    ) {
                        ready = true
                    }
                }
                ready
            })

            home.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                val tile = list.getChildAt(0)
                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                val host = activity.findViewById<DrawerView>(R.id.drawer)
                val startDrag = checkNotNull(host.onItemDragStarted)

                fun bounds(view: View): Rect = Rect(0, 0, view.width, view.height).also {
                    root.offsetDescendantRectToMyCoords(view, it)
                }
                val viewport = bounds(list)

                fun send(action: Int, x: Int, y: Int, down: Long) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
                    try {
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        root.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                }

                val hold = SystemClock.uptimeMillis()
                val x = viewport.centerX()
                val bottom = viewport.top + viewport.height() * 3 / 4
                val top = viewport.top + viewport.height() / 4
                send(MotionEvent.ACTION_DOWN, x, bottom, hold)
                // Start at the handoff after the tile recognized the hold. The
                // drawer still owns the down stream because no move has occurred.
                startDrag(apps.first(), tile)
                send(MotionEvent.ACTION_CANCEL, x, bottom, hold)

                val swipe = SystemClock.uptimeMillis()
                send(MotionEvent.ACTION_DOWN, x, bottom, swipe)
                try {
                    send(MotionEvent.ACTION_MOVE, x, (bottom + top) / 2, swipe)
                    send(MotionEvent.ACTION_MOVE, x, top, swipe)
                    assertNotEquals(
                        "The next swipe must not close the drawer",
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                        host.importantForAccessibility,
                    )
                    assertTrue("The next swipe must scroll", list.canScrollVertically(-1))
                } finally {
                    // Never commit a drop on a build where the regression still exists.
                    send(MotionEvent.ACTION_CANCEL, x, top, swipe)
                }
            }
        }
    }

    @Test
    fun changingDrawerSearchWhileTileIsHeldDisarmsTheHold() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open() }
            assertTrue("The drawer is ready for touch", until {
                var ready = false
                home.onActivity {
                    val drawer = it.findViewById<DrawerView>(R.id.drawer)
                    val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                    ready = drawer.translationY == 0f && list.childCount > 1 && list.hasWindowFocus()
                }
                ready
            })

            home.onActivity { activity ->
                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val search = drawer.findViewById<EditText>(R.id.drawer_search)
                val tile = drawer.findViewById<RecyclerView>(R.id.drawer_list).getChildAt(1)
                val rect = Rect(0, 0, tile.width, tile.height).also { root.offsetDescendantRectToMyCoords(tile, it) }
                val down = SystemClock.uptimeMillis()
                val x = rect.exactCenterX()
                val y = rect.exactCenterY()
                val slop = ViewConfiguration.get(root.context).scaledTouchSlop
                fun send(action: Int, atX: Float) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, atX, y, 0)
                    try {
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        root.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                }
                send(MotionEvent.ACTION_DOWN, x)
                try {
                    assertTrue(tile.performLongClick())
                    assertTrue(root.isDrawerHoldArmed?.invoke() == true)
                    search.setText("vesna_unmatched_query_${SystemClock.uptimeMillis()}")
                    send(MotionEvent.ACTION_UP, x)
                    assertTrue("The drawer must remain open", drawer.isOpen)
                    assertTrue("The old hold must be disarmed", root.isDrawerHoldArmed?.invoke() == false)
                    assertTrue("The old hold must not start a drag", root.isDragActive?.invoke() == false)
                    send(MotionEvent.ACTION_MOVE, x + slop + 1f)
                    assertTrue("A subsequent move must not start a stale drag", root.isDragActive?.invoke() == false)
                    assertTrue("The drawer must remain open after the move", drawer.isOpen)
                } finally {
                    if (root.isDrawerHoldArmed?.invoke() == true || root.isDragActive?.invoke() == true) {
                        send(MotionEvent.ACTION_CANCEL, x)
                    }
                    search.setText("")
                }
            }
        }
    }

    @Test
    fun drawerHoldIsCancelledBeforeAnAsyncListRemovalCompletes() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open() }
            assertTrue("The drawer list must be laid out", until {
                var ready = false
                home.onActivity {
                    val drawer = it.findViewById<DrawerView>(R.id.drawer)
                    val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                    val tile = if (list.childCount > 1) list.getChildAt(1) else null
                    val position = if (tile != null) list.getChildAdapterPosition(tile) else RecyclerView.NO_POSITION
                    val entry = (list.adapter as? DrawerAppsAdapter)?.currentList?.getOrNull(position) as? DrawerEntry.App
                    ready = drawer.isOpen && drawer.translationY == 0f && list.isShown &&
                        list.hasWindowFocus() && !list.hasPendingAdapterUpdates() &&
                        tile != null && tile.width > 0 && entry != null &&
                        entry.app.key.userSerial in drawer.eligibleProfileSerials
                }
                ready
            })

            var tile: View? = null
            lateinit var heldKey: AppKey
            var down = 0L
            var x = 0f
            var y = 0f
            try {
                home.onActivity { activity ->
                    val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                    val oldTile = list.getChildAt(1)
                    heldKey = ((list.adapter as DrawerAppsAdapter).currentList[list.getChildAdapterPosition(oldTile)] as DrawerEntry.App).app.key
                    tile = oldTile
                    val rect = Rect(0, 0, oldTile.width, oldTile.height).also {
                        root.offsetDescendantRectToMyCoords(oldTile, it)
                    }
                    x = rect.exactCenterX()
                    y = rect.exactCenterY()
                    down = SystemClock.uptimeMillis()
                    val event = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0)
                    try {
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        root.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                    assertTrue(oldTile.performLongClick())
                    assertTrue(root.isDrawerHoldArmed?.invoke() == true)
                    drawer.findViewById<EditText>(R.id.drawer_search)
                        .setText("vesna_unmatched_query_${SystemClock.uptimeMillis()}")
                    assertTrue("The old hold must be disarmed immediately", root.isDrawerHoldArmed?.invoke() == false)
                }

                assertTrue("The search diff must remove the old tile", until {
                    var committed = false
                    home.onActivity { activity ->
                        val list = activity.findViewById<DrawerView>(R.id.drawer)
                            .findViewById<RecyclerView>(R.id.drawer_list)
                        committed = (tile?.parent == null || tile?.isShown == false) &&
                            (list.adapter as? DrawerAppsAdapter)?.currentList?.none { entry ->
                                entry is DrawerEntry.App && entry.app.key == heldKey
                            } == true && !list.hasPendingAdapterUpdates()
                    }
                    committed
                })
                home.onActivity { activity ->
                    val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    assertTrue("The old hold must be disarmed", root.isDrawerHoldArmed?.invoke() == false)
                    assertTrue("The old hold must not start a drag", root.isDragActive?.invoke() == false)
                    fun send(action: Int, eventDown: Long, atX: Float) {
                        val event = MotionEvent.obtain(eventDown, SystemClock.uptimeMillis(), action, atX, y, 0)
                        try {
                            event.source = InputDevice.SOURCE_TOUCHSCREEN
                            root.dispatchTouchEvent(event)
                        } finally {
                            event.recycle()
                        }
                    }
                    send(MotionEvent.ACTION_UP, down, x)
                    val freshDown = SystemClock.uptimeMillis()
                    send(MotionEvent.ACTION_DOWN, freshDown, x)
                    send(MotionEvent.ACTION_MOVE, freshDown, x + ViewConfiguration.get(root.context).scaledTouchSlop + 1f)
                    assertTrue("A fresh move must not start a stale drag", root.isDragActive?.invoke() == false)
                    assertTrue("The drawer must remain open", drawer.isOpen)
                    send(MotionEvent.ACTION_CANCEL, freshDown, x)
                }
            } finally {
                home.onActivity { activity ->
                    val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y, 0)
                    try {
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        root.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                        activity.findViewById<DrawerView>(R.id.drawer)
                            .findViewById<EditText>(R.id.drawer_search).setText("")
                    }
                }
            }
        }
    }

    @Test
    fun drawerHoldOpensOptionsWithinTouchSlopAndStartsDraggingOnTheFirstMovePastIt() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val menu = instrumentation.targetContext.getString(R.string.menu_app_info)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open() }
            fun drawerReady(): Boolean {
                var ready = false
                home.onActivity {
                    val drawer = it.findViewById<DrawerView>(R.id.drawer)
                    val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                    val tile = list.getChildAt(1)
                    val position = if (tile != null) list.getChildAdapterPosition(tile) else RecyclerView.NO_POSITION
                    val entry = (list.adapter as? DrawerAppsAdapter)?.currentList?.getOrNull(position) as? DrawerEntry.App
                    ready = drawer.isOpen && drawer.translationY == 0f && list.isShown &&
                        list.childCount > 1 && list.hasWindowFocus() && !list.hasPendingAdapterUpdates() &&
                        entry != null && entry.app.key.userSerial in drawer.eligibleProfileSerials
                }
                return ready
            }
            assertTrue("The drawer is ready for touch", until(::drawerReady))

            fun holdAndMove(drag: Boolean) = home.onActivity { activity ->
                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val tile = drawer.findViewById<RecyclerView>(R.id.drawer_list).getChildAt(1)
                val rect = Rect(0, 0, tile.width, tile.height).also { root.offsetDescendantRectToMyCoords(tile, it) }
                val down = SystemClock.uptimeMillis()
                val slop = ViewConfiguration.get(root.context).scaledTouchSlop
                val x = rect.exactCenterX()
                val y = rect.exactCenterY()
                fun send(action: Int, atX: Float) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, atX, y, 0)
                    try {
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        root.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                }
                send(MotionEvent.ACTION_DOWN, x)
                try {
                    assertTrue(tile.performLongClick())
                    assertTrue(root.isDrawerHoldArmed?.invoke() == true)
                    send(MotionEvent.ACTION_MOVE, x + slop / 2f)
                    send(MotionEvent.ACTION_MOVE, x - slop)
                    assertTrue("Touch drift must not dismiss the drawer", drawer.isOpen)
                    if (drag) {
                        send(MotionEvent.ACTION_MOVE, x + slop + 1f)
                        assertTrue("The first move past touch slop must start the drag", !drawer.isOpen)
                    } else {
                        send(MotionEvent.ACTION_UP, x)
                    }
                } finally {
                    if (drag || root.isDragActive?.invoke() == true) send(MotionEvent.ACTION_CANCEL, x)
                }
            }

            holdAndMove(drag = false)
            assertTrue("A small movement must leave the shortcut menu available", until {
                instrumentation.uiAutomation.rootInActiveWindow?.hasVisibleText(menu) == true
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue("The drawer is ready after dismissing the menu", until(::drawerReady))
            holdAndMove(drag = true)
        }
    }

    @Test
    fun backDismissesAHeldOrDraggingDrawerTileAndLeavesHomeOpen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val menu = context.getString(R.string.menu_add_to_workspace)
        val appInfo = context.getString(R.string.menu_app_info)
        val userSerial = context.getSystemService(UserManager::class.java)
            .getSerialNumberForUser(Process.myUserHandle())
        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        try {
            serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            for (dragging in listOf(false, true)) {
                val marker = "shortcut-actions-home-$dragging"
                ActivityScenario.launch(HomeActivity::class.java).use { home ->
                    fun hasHomeMarker(root: AccessibilityNodeInfo?): Boolean =
                        root?.findAccessibilityNodeInfosByText(marker)?.any {
                            it.isVisibleToUser && it.contentDescription?.toString() == marker
                        } == true

                    fun describeRoot(root: AccessibilityNodeInfo?): String =
                        if (root == null) "<null>" else
                            "id=${root.windowId}, class=${root.className}, package=${root.packageName}, " +
                                "home=${hasHomeMarker(root)}, add=${root.hasVisibleText(menu)}, " +
                                "info=${root.hasVisibleText(appInfo)}"

                    fun failWithState(reason: String): Nothing {
                        var activityState = "<activity unavailable>"
                        home.onActivity { activity ->
                            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                            val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                            val tile = list.getChildAt(0)
                            val visible = Rect()
                            val tileVisible = tile?.getGlobalVisibleRect(visible)
                            val imeVisible = ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime())
                            activityState = "finishing=${activity.isFinishing}, destroyed=${activity.isDestroyed}, " +
                                "windowFocus=${activity.hasWindowFocus()}, imeVisible=$imeVisible, currentFocus=${activity.currentFocus}, " +
                                "drawerOpen=${drawer.isOpen}, drawerShown=${drawer.isShown}, " +
                                "translationY=${drawer.translationY}, mode=${drawer.layoutMode}, " +
                                "locked=${drawer.isLayoutLocked()}, listShown=${list.isShown}, " +
                                "scrollState=${list.scrollState}, animating=${list.itemAnimator?.isRunning()}, " +
                                "children=${list.childCount}, apps=${drawer.visibleApps.size}, " +
                                "tile=${tile?.contentDescription}, tileVisible=$tileVisible/$visible, " +
                                "armed=${root.isDrawerHoldArmed?.invoke()}, active=${root.isDragActive?.invoke()}"
                        }
                        val activeRoot = describeRoot(automation.rootInActiveWindow)
                        val windows = automation.windows.joinToString("\n") { window ->
                            "id=${window.id}, type=${window.type}, active=${window.isActive}, " +
                                "focused=${window.isFocused}, root=[${describeRoot(window.root)}]"
                        }
                        throw AssertionError(
                            "$reason (dragging=$dragging)\n$activityState\n" +
                                "activeRoot=[$activeRoot]\nwindows:\n$windows",
                        )
                    }

                    home.onActivity { activity ->
                        val content = activity.findViewById<FrameLayout>(R.id.home_content)
                        content.addView(
                            View(activity).apply {
                                contentDescription = marker
                                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                            },
                            FrameLayout.LayoutParams(1, 1, Gravity.CENTER),
                        )
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        drawer.close()
                        drawer.layoutMode = DrawerLayoutMode.GRID
                        drawer.rememberPosition = false
                        drawer.isLayoutLocked = { false }
                        drawer.selectWorkTab(false)
                        drawer.open(showKeyboard = false)
                        WindowCompat.getInsetsController(activity.window, drawer).hide(WindowInsetsCompat.Type.ime())
                    }

                    var fixture: LauncherApp? = null
                    val catalogueReady = until {
                        fixture = VesnaApplication.graph(context).controller.drawerApps.value
                            .firstOrNull { it.key.userSerial == userSerial }
                        fixture != null
                    }
                    if (!catalogueReady) failWithState("No current-profile drawer app was available")
                    val app = checkNotNull(fixture)
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        drawer.submitApps(listOf(app))
                        drawer.findViewById<RecyclerView>(R.id.drawer_list).scrollToPosition(0)
                    }

                    fun fixtureTile(drawer: DrawerView): View? {
                        val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                        val tile = list.getChildAt(0) ?: return null
                        val position = list.getChildAdapterPosition(tile)
                        if (list.scrollState != RecyclerView.SCROLL_STATE_IDLE || list.itemAnimator?.isRunning() == true ||
                            !list.isShown || !tile.isShown || tile.width <= 0 || tile.height <= 0 ||
                            position == RecyclerView.NO_POSITION ||
                            drawer.visibleApps.getOrNull(position)?.key != app.key ||
                            tile.contentDescription?.toString() != app.accessibilityLabel
                        ) return null
                        val location = IntArray(2)
                        tile.getLocationOnScreen(location)
                        val bounds = Rect(location[0], location[1], location[0] + tile.width, location[1] + tile.height)
                        val visible = Rect()
                        return tile.takeIf { it.getGlobalVisibleRect(visible) && visible == bounds }
                    }

                    val ready = until {
                        var readyOnMain = false
                        home.onActivity { activity ->
                            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                            readyOnMain = drawer.isOpen && drawer.translationY == 0f &&
                                drawer.layoutMode == DrawerLayoutMode.GRID && !drawer.isLayoutLocked() &&
                                activity.hasWindowFocus() && fixtureTile(drawer) != null &&
                                ViewCompat.getRootWindowInsets(drawer)?.isVisible(WindowInsetsCompat.Type.ime()) == false
                        }
                        readyOnMain
                    }
                    if (!ready) failWithState("Drawer fixture was not ready before testing Back")

                    var pointerDown = false
                    var x = 0f
                    var y = 0f
                    var movedX = 0f
                    lateinit var send: (Int, Float, Float) -> Boolean
                    try {
                        var gestureReady = false
                        var gestureState = "<not sampled>"
                        home.onActivity { activity ->
                            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                            val tile = fixtureTile(drawer)
                            if (tile == null) {
                                gestureState = "fixture tile disappeared before DOWN"
                                return@onActivity
                            }
                            val tileOnScreen = IntArray(2).also { tile.getLocationOnScreen(it) }
                            val rootOnScreen = IntArray(2).also { root.getLocationOnScreen(it) }
                            val left = tileOnScreen[0] - rootOnScreen[0]
                            val top = tileOnScreen[1] - rootOnScreen[1]
                            val rect = Rect(left, top, left + tile.width, top + tile.height)
                            val layoutRect = Rect(0, 0, tile.width, tile.height).also {
                                root.offsetDescendantRectToMyCoords(tile, it)
                            }
                            x = rect.exactCenterX()
                            y = rect.exactCenterY()
                            movedX = x + ViewConfiguration.get(root.context).scaledTouchSlop + 1f
                            val down = SystemClock.uptimeMillis()
                            send = { action, atX, atY ->
                                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, atX, atY, 0)
                                try {
                                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                                    root.dispatchTouchEvent(event)
                                } finally {
                                    event.recycle()
                                }
                            }
                            pointerDown = true
                            var downOnTile = false
                            tile.setOnTouchListener { _, event ->
                                if (event.actionMasked == MotionEvent.ACTION_DOWN) downOnTile = true
                                false
                            }
                            val downHandled = try {
                                send(MotionEvent.ACTION_DOWN, x, y)
                            } finally {
                                tile.setOnTouchListener(null)
                            }
                            val longClicked = downOnTile && tile.performLongClick()
                            val armedAfterHold = root.isDrawerHoldArmed?.invoke()
                            val activeAfterHold = root.isDragActive?.invoke()
                            if (dragging && armedAfterHold == true && activeAfterHold == true) {
                                send(MotionEvent.ACTION_MOVE, movedX, y)
                            }
                            val armedBeforeBack = root.isDrawerHoldArmed?.invoke()
                            val activeBeforeBack = root.isDragActive?.invoke()
                            gestureReady = downHandled && downOnTile && longClicked && armedAfterHold == true &&
                                activeAfterHold == true && armedBeforeBack == true && activeBeforeBack == true &&
                                drawer.isOpen == !dragging && activity.hasWindowFocus()
                            gestureState = "bounds=$rect, layoutBounds=$layoutRect, " +
                                "tileOnScreen=${tileOnScreen.contentToString()}, rootOnScreen=${rootOnScreen.contentToString()}, " +
                                "downHandled=$downHandled, downOnTile=$downOnTile, longClicked=$longClicked, " +
                                "armedAfterHold=$armedAfterHold, activeAfterHold=$activeAfterHold, " +
                                "armedBeforeBack=$armedBeforeBack, activeBeforeBack=$activeBeforeBack, " +
                                "drawerOpen=${drawer.isOpen}, windowFocus=${activity.hasWindowFocus()}"
                        }
                        if (!gestureReady) failWithState("The held/dragging gesture was not established: $gestureState")

                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        var cancelledByBack = false
                        home.onActivity { activity ->
                            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                            cancelledByBack = !drawer.isOpen && !activity.isFinishing &&
                                root.isDrawerHoldArmed?.invoke() == false && root.isDragActive?.invoke() == false
                        }
                        if (!cancelledByBack) failWithState("Back did not cancel the gesture and leave Home open")

                        var inactiveAfterRelease = false
                        home.onActivity { activity ->
                            if (dragging) send(MotionEvent.ACTION_MOVE, movedX, y)
                            send(MotionEvent.ACTION_UP, if (dragging) movedX else x, y)
                            pointerDown = false
                            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                            inactiveAfterRelease = !drawer.isOpen && !activity.isFinishing &&
                                root.isDrawerHoldArmed?.invoke() == false && root.isDragActive?.invoke() == false
                        }
                        if (!inactiveAfterRelease) failWithState("The released gesture became active again")

                        var polls = 0
                        var sawWindowFocus = false
                        var sawNullRoot = false
                        var sawHomeRoot = false
                        var sawActiveMenu = false
                        var sawActiveInfo = false
                        var sawPopup = false
                        var stableSince = 0L
                        var lastState = "<not sampled>"
                        val settled = until {
                            polls++
                            var focused = false
                            home.onActivity { focused = it.hasWindowFocus() }
                            val activeRoot = automation.rootInActiveWindow
                            val homeRoot = hasHomeMarker(activeRoot)
                            val activeMenu = activeRoot?.hasVisibleText(menu)
                            val activeInfo = activeRoot?.hasVisibleText(appInfo)
                            val popupWindows = automation.windows.mapNotNull { window ->
                                val windowRoot = window.root
                                if (windowRoot != null && windowRoot.packageName?.toString() == context.packageName &&
                                    !hasHomeMarker(windowRoot) &&
                                    (windowRoot.findMenuAction(menu) != null || windowRoot.findMenuAction(appInfo) != null)
                                ) window.id else null
                            }
                            sawWindowFocus = sawWindowFocus || focused
                            sawNullRoot = sawNullRoot || activeRoot == null
                            sawHomeRoot = sawHomeRoot || homeRoot
                            sawActiveMenu = sawActiveMenu || activeMenu == true
                            sawActiveInfo = sawActiveInfo || activeInfo == true
                            sawPopup = sawPopup || popupWindows.isNotEmpty()
                            lastState = "focused=$focused, rootId=${activeRoot?.windowId}, rootClass=${activeRoot?.className}, " +
                                "rootPackage=${activeRoot?.packageName}, home=$homeRoot, add=$activeMenu, " +
                                "info=$activeInfo, shortcutPopupWindows=$popupWindows"
                            val now = SystemClock.uptimeMillis()
                            if (focused && homeRoot && activeMenu == false && activeInfo == false && popupWindows.isEmpty()) {
                                if (stableSince == 0L) stableSince = now
                                now - stableSince >= 300
                            } else {
                                stableSince = 0L
                                false
                            }
                        }
                        if (!settled) {
                            failWithState(
                                "Home did not regain focus without a shortcut menu: polls=$polls, " +
                                    "sawWindowFocus=$sawWindowFocus, sawNullRoot=$sawNullRoot, " +
                                    "sawHomeRoot=$sawHomeRoot, sawActiveMenu=$sawActiveMenu, " +
                                    "sawActiveInfo=$sawActiveInfo, sawPopup=$sawPopup, last=[$lastState]",
                            )
                        }
                    } finally {
                        if (pointerDown) instrumentation.runOnMainSync { send(MotionEvent.ACTION_CANCEL, x, y) }
                    }
                }
            }
        } finally {
            serviceInfo.flags = previousFlags
            automation.serviceInfo = serviceInfo
        }
    }

    @Test
    fun secondFingerCancelsNativePopupDragWithoutDeliveringTouchRelease() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val root = LauncherDragLayer(instrumentation.targetContext)
            val delivered = mutableListOf<Int>()
            val child = View(root.context).apply {
                setOnTouchListener { _, event -> delivered += event.actionMasked; true }
            }
            root.addView(child, FrameLayout.LayoutParams(200, 200))
            root.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 200, 200)
            var nativeDrag = true
            var cancelled = 0
            var rootReleases = 0
            root.isDragActive = { nativeDrag }
            root.isDrawerHoldArmed = { false }
            root.cancelSystemDragOnTouch = {
                if (nativeDrag) {
                    nativeDrag = false
                    cancelled++
                    true
                } else false
            }
            root.dragTouchHandler = { if (it.actionMasked == MotionEvent.ACTION_UP) rootReleases++ }

            fun send(action: Int, two: Boolean = false) {
                val count = if (two) 2 else 1
                val pointers = Array(count) { i ->
                    MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
                }
                val coords = Array(count) {
                    MotionEvent.PointerCoords().apply { x = 50f; y = 50f; pressure = 1f; size = 1f }
                }
                val now = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(now, now, action, count, pointers, coords,
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                try { root.dispatchTouchEvent(event) } finally { event.recycle() }
            }

            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE)
            send(MotionEvent.ACTION_UP)
            assertEquals(1, cancelled)
            assertTrue(delivered.isEmpty())
            assertEquals(0, rootReleases)

            send(MotionEvent.ACTION_DOWN)
            nativeDrag = true
            val pointerIndex = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            send(MotionEvent.ACTION_POINTER_DOWN or pointerIndex, two = true)
            send(MotionEvent.ACTION_POINTER_UP or pointerIndex, two = true)
            send(MotionEvent.ACTION_UP)
            assertEquals(2, cancelled)
            assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL), delivered)
            assertEquals(0, rootReleases)

            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_UP)
            assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL,
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), delivered)
            assertEquals(0, rootReleases)
        }
    }

    @Test
    fun secondFingerCancelsAFolderDragWithoutBlockingTheNextDrag() {
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            assertTrue(until {
                var ready = false
                home.onActivity {
                    val workspace = it.findViewById<WorkspaceView>(R.id.workspace)
                    ready = workspace.width > 0 && workspace.height > 0
                }
                ready
            })
            home.onActivity { activity ->
                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val folder = Folder(1L, "Fixture folder", 0)
                workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.FolderCell(folder, memberCount = 2)))
                workspace.measure(
                    View.MeasureSpec.makeMeasureSpec(workspace.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(workspace.height, View.MeasureSpec.EXACTLY),
                )
                workspace.layout(workspace.left, workspace.top, workspace.right, workspace.bottom)
                val tile = workspace.getChildAt(0)
                val origin = Rect(0, 0, tile.width, tile.height).also {
                    root.offsetDescendantRectToMyCoords(tile, it)
                }
                val x = origin.exactCenterX()
                val y = origin.exactCenterY()
                val target = x + origin.width()
                val movedTo = mutableListOf<Int>()
                workspace.onFolderDragReleased = { _, cell, _, _, _ -> if (cell != null) movedTo += cell }

                fun drag(interrupt: Boolean) {
                    val down = SystemClock.uptimeMillis()
                    fun send(action: Int, firstX: Float, second: Boolean = false) {
                        val count = if (second) 2 else 1
                        val pointers = Array(count) { index ->
                            MotionEvent.PointerProperties().apply {
                                id = index
                                toolType = MotionEvent.TOOL_TYPE_FINGER
                            }
                        }
                        val coordinates = Array(count) { index ->
                            MotionEvent.PointerCoords().apply {
                                this.x = if (index == 0) firstX else x
                                this.y = y
                                pressure = 1f
                            }
                        }
                        val event = MotionEvent.obtain(
                            down, SystemClock.uptimeMillis(), action, count, pointers, coordinates,
                            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
                        )
                        try {
                            root.dispatchTouchEvent(event)
                        } finally {
                            event.recycle()
                        }
                    }
                    send(MotionEvent.ACTION_DOWN, x)
                    assertTrue(tile.performLongClick())
                    assertTrue(workspace.isDragging)
                    send(MotionEvent.ACTION_MOVE, target)
                    if (interrupt) {
                        val index = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
                        send(MotionEvent.ACTION_POINTER_DOWN or index, target, second = true)
                        send(MotionEvent.ACTION_POINTER_UP or index, target, second = true)
                    }
                    send(MotionEvent.ACTION_UP, target)
                    assertEquals(1f, tile.alpha, 0f)
                }

                drag(interrupt = true)
                assertTrue("A folder drag interrupted by a second finger must not move it", movedTo.isEmpty())
                drag(interrupt = false)
                assertEquals(listOf(1), movedTo)
            }
        }
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) {
            getChild(index)?.findVisible(predicate)?.let { return it }
        }
        return null
    }

    private fun AccessibilityNodeInfo.hasVisibleText(expected: String): Boolean =
        (isVisibleToUser && text?.toString() == expected) ||
            (0 until childCount).any { getChild(it)?.hasVisibleText(expected) == true }

    private fun AccessibilityNodeInfo.findMenuAction(expected: String): AccessibilityNodeInfo? {
        if (isVisibleToUser && isClickable && text?.toString() == expected) return this
        for (index in 0 until childCount) {
            getChild(index)?.findMenuAction(expected)?.let { return it }
        }
        return null
    }

    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
