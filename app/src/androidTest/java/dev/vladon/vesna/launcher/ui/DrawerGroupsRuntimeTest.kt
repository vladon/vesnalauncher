package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DRAWER_WORK_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.settings.DrawerGrid
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerGroupsRuntimeTest {
    @Test
    fun reorderedTabsAndProfileAwareFoldersWorkInEveryDrawerMode() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context: Context = instrumentation.targetContext
        val directory = File(context.cacheDir, "drawer-runtime-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val personal = LauncherApp(AppKey("fixture.personal", "Main", 0), "Personal")
        val work = LauncherApp(AppKey("fixture.work", "Main", 987654L), "Work fixture", badgedLabel = "Work fixture (Work)")
        val hidden = LauncherApp(AppKey("fixture.hidden", "Main", 0), "Hidden fixture")
        val absent = AppKey("fixture.absent", "Main", 987654L)
        val folder = DrawerFolder(id = "folder:projects", title = "Projects", includedApps = listOf(personal.key, work.key, hidden.key, absent))
        val tab = DrawerTab(id = "tab:projects", title = "Projects tab", folderIds = listOf(folder.id))
        store.update { it.addingFolder(folder).addingTab(tab).reorderingTabs(listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID)) }
        val launched = AtomicReference<AppKey?>()
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val view = DrawerView(activity)
                    view.labelStyle = DrawerLabelStyle(false, 120, LabelFont.LIGHT, true, false)
                    view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    view.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(personal.key.userSerial, work.key.userSerial), true) }
                    view.groupsStore = store
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    view.submitApps(listOf(personal, work, hidden), setOf(hidden.key))
                    view.onAppClick = { launched.set(it.key); true }
                    view.open(showKeyboard = false)
                    drawer = view
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                fun tabLabels(view: DrawerView): List<String> {
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    return (0 until bar.childCount).map { bar.getChildAt(it) }
                        .filter { it.visibility == View.VISIBLE }.map { (it as TextView).text.toString() }
                }
                assertTrue(until {
                    var labels = emptyList<String>()
                    onDrawer { labels = tabLabels(it) }
                    labels == listOf(tab.title, context.getString(R.string.drawer_tab_apps))
                })
                onDrawer { view ->
                    view.workProfileUserSerial = work.key.userSerial
                    assertEquals(listOf(tab.title, context.getString(R.string.drawer_tab_work), context.getString(R.string.drawer_tab_apps)), tabLabels(view))
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    (0 until bar.childCount).map(bar::getChildAt).first { (it as TextView).text == tab.title }.performClick()
                }
                val description = context.getString(R.string.drawer_folder_accessibility, folder.title)
                var savedFolderState: Bundle? = null
                for (mode in DrawerLayoutMode.entries) {
                    onDrawer { it.layoutMode = mode }
                    assertTrue("Missing folder in $mode", until {
                        var found = false
                        onDrawer { found = it.findVisibleView(description) != null }
                        found
                    })
                    onDrawer {
                        val tile = requireNotNull(it.findVisibleView(description))
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        assertEquals(View.INVISIBLE, label.visibility)
                        assertEquals(2, label.maxLines)
                        assertEquals(description, tile.contentDescription?.toString())
                        tile.performClick()
                    }
                    if (mode == DrawerLayoutMode.GRID) {
                        val automation = instrumentation.uiAutomation
                        assertTrue("Personal member missing before membership update", until {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            automation.rootInActiveWindow?.findVisibleNode {
                                it.contentDescription?.toString() == personal.accessibilityLabel
                            } != null
                        })
                        assertTrue("Folder options missing", until {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            val options = automation.rootInActiveWindow?.findVisibleNode {
                                it.contentDescription?.toString() == context.getString(R.string.folder_options) && it.isClickable
                            }
                            options?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                        })
                        assertTrue("Folder options menu missing actions", until {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            val root = automation.rootInActiveWindow
                            root != null && listOf(R.string.folder_action_select_apps, R.string.folder_action_sort).all { label ->
                                root.findVisibleNode {
                                    it.text?.toString() == context.getString(label) && it.isEnabled && it.isClickable
                                } != null
                            }
                        })
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        assertTrue("Folder did not remain open after closing options", until {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            automation.rootInActiveWindow?.findVisibleNode {
                                it.contentDescription?.toString() == personal.accessibilityLabel
                            } != null
                        })
                        store.update { groups ->
                            groups.copy(folders = groups.folders.map {
                                if (it.id == folder.id) it.copy(includedApps = listOf(work.key, hidden.key, absent)) else it
                            })
                        }
                        assertTrue("Folder membership did not update", until {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            val root = automation.rootInActiveWindow
                            root != null && root.findVisibleNode {
                                it.contentDescription?.toString() == personal.accessibilityLabel
                            } == null && root.findVisibleNode {
                                it.contentDescription?.toString() == work.accessibilityLabel
                            } != null
                        })
                        store.update { groups ->
                            groups.copy(folders = groups.folders.map {
                                if (it.id == folder.id) it.copy(includedApps = folder.includedApps) else it
                            })
                        }
                        assertTrue("Personal member missing after membership restoration", until {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            automation.rootInActiveWindow?.findVisibleNode {
                                it.contentDescription?.toString() == personal.accessibilityLabel
                            } != null
                        })
                        scenario.onActivity { activity ->
                            val view = requireNotNull(drawer)
                            val saved = Bundle()
                            view.saveResultViewport(saved)
                            assertEquals("Open folder was not saved", folder.id,
                                saved.getBundle("drawer_open_folder_state")?.getString(DrawerFolderDialog.FOLDER_ID))
                            savedFolderState = Bundle(saved)
                            (view.parent as ViewGroup).removeView(view)
                            val replacement = DrawerView(activity)
                            replacement.labelStyle = view.labelStyle
                            replacement.tabBarPlacement = DrawerTabBarPlacement.TOP
                            replacement.profileAccessProvider = view.profileAccessProvider
                            replacement.groupsStore = store
                            activity.findViewById<FrameLayout>(android.R.id.content).addView(
                                replacement, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                            )
                            replacement.submitApps(listOf(personal, work, hidden), setOf(hidden.key))
                            replacement.workProfileUserSerial = work.key.userSerial
                            replacement.onAppClick = { launched.set(it.key); true }
                            replacement.open(showKeyboard = false)
                            replacement.restoreResults(saved, focusedApp = null)
                            drawer = replacement
                        }
                    }
                    val automation = instrumentation.uiAutomation
                    val personalMemberFound = until {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        automation.rootInActiveWindow?.findVisibleNode {
                            it.contentDescription?.toString() == personal.accessibilityLabel
                        } != null
                    }
                    if (!personalMemberFound) {
                        val restored = Bundle()
                        var eligibleSerials: Any? = null
                        var identities: List<DrawerIdentity?> = emptyList()
                        onDrawer { view ->
                            view.saveResultViewport(restored)
                            eligibleSerials = view.eligibleProfileSerials
                            identities = (view.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter)
                                .currentList.map { it.identity }
                        }
                        val root = automation.rootInActiveWindow
                        fun tabState(state: Bundle?): Map<String, Any?> = state?.keySet()
                            ?.filter { it.contains("tab", ignoreCase = true) }
                            ?.associateWith { state.get(it) } ?: emptyMap()
                        throw AssertionError("Personal member missing in $mode; " +
                            "saved selected tab=${tabState(savedFolderState)}, restored selected tab=${tabState(restored)}; " +
                            "saved state=$savedFolderState, restored state=$restored; " +
                            "saved folder state=${savedFolderState?.getBundle("drawer_open_folder_state")}, " +
                            "restored folder state=${restored.getBundle("drawer_open_folder_state")}; " +
                            "eligible serials=$eligibleSerials, adapter identities=$identities; " +
                            "root package=${root?.packageName}, class=${root?.className}")
                    }
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    assertTrue("Hidden member visible in $mode", automation.rootInActiveWindow?.findVisibleNode {
                        it.contentDescription?.toString() == hidden.accessibilityLabel
                    } == null)
                    assertTrue("Work member missing in $mode", until {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        val member = automation.rootInActiveWindow?.findVisibleNode {
                            it.contentDescription?.toString() == work.accessibilityLabel && it.isClickable
                        }
                        member?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                    assertEquals(work.key, launched.getAndSet(null))
                }
                store.update { groups -> groups.copy(folders = groups.folders.map { if (it.id == folder.id) it.copy(enabled = false) else it }) }
                assertTrue(until {
                    var found = false
                    onDrawer { found = it.findVisibleView(description) != null }
                    !found
                })
                store.update { groups -> groups.copy(folders = groups.folders.map { if (it.id == folder.id) it.copy(enabled = true) else it }) }
                assertTrue(until {
                    var found = false
                    onDrawer { found = it.findVisibleView(description) != null }
                    found
                })
                store.update { it.reorderingTabs(listOf(DRAWER_APPS_TAB_ID, tab.id, DRAWER_WORK_TAB_ID)) }
                assertTrue(until {
                    var labels = emptyList<String>()
                    onDrawer { labels = tabLabels(it) }
                    labels == listOf(context.getString(R.string.drawer_tab_apps), tab.title, context.getString(R.string.drawer_tab_work))
                })
                onDrawer { view ->
                    view.selectWorkTab(false)
                    view.findViewById<EditText>(R.id.drawer_search).setText("Hidden fixture")
                }
                assertTrue(until {
                    var visible = emptyList<LauncherApp>()
                    onDrawer { visible = it.visibleApps }
                    visible == listOf(hidden)
                })
                onDrawer { view ->
                    view.findViewById<EditText>(R.id.drawer_search).setText("")
                    view.workAppsPaused = true
                    view.selectWorkTab(true)
                    assertEquals(View.VISIBLE, view.findViewById<View>(R.id.drawer_work_paused).visibility)
                }
                onDrawer { view ->
                    val scroller = view.findViewById<DrawerFastScroller>(R.id.drawer_fast_scroller)
                    var selectedPosition = -1
                    scroller.onSectionSelected = { selectedPosition = it }
                    scroller.index(listOf(
                        DrawerEntry.App(personal.copy(label = "Alpha")),
                        DrawerEntry.Folder("folder:beta", "Beta", emptyList()),
                        DrawerEntry.App(work.copy(label = "Charlie")),
                    ))
                    val initialArguments = Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0f)
                    }
                    scroller.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, initialArguments)
                    selectedPosition = -1
                    val arguments = Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 1f)
                    }
                    scroller.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, arguments)
                    assertEquals(1, selectedPosition)
                }
                assertEquals(listOf(personal.key, work.key, hidden.key, absent), store.state.value.folders.first { it.id == folder.id }.includedApps)
                onDrawer { (it.parent as ViewGroup).removeView(it) }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun foldersFirstUpdatesEveryModeAndKeepsTabAndFastScrollPositions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-order-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val personal = LauncherApp(AppKey("fixture.order", "Personal", 0), "Alpha")
        val work = LauncherApp(AppKey("fixture.order", "Work", 987654L), "Zulu")
        val missing = AppKey("fixture.order", "Missing", 987654L)
        val folder = DrawerFolder(id = "folder:order", title = "Zulu", includedApps = listOf(personal.key, work.key, missing))
        val tab = DrawerTab(id = "tab:order", title = "Ordering", apps = listOf(personal.key, work.key), folderIds = listOf(folder.id))
        store.update { it.addingFolder(folder).addingTab(tab) }
        val appId = DrawerIdentity.App(personal.key)
        val workId = DrawerIdentity.App(work.key)
        val folderId = DrawerIdentity.Folder(folder.id)
        val off = listOf(appId, workId, folderId)
        val on = listOf(folderId, appId, workId)
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val view = DrawerView(activity)
                    view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    view.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(0L, work.key.userSerial), true) }
                    view.groupsStore = store
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    view.workProfileUserSerial = work.key.userSerial
                    view.submitApps(listOf(personal, work))
                    view.open(showKeyboard = false)
                    drawer = view
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                fun tabView(view: DrawerView): TextView {
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    return (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>().first { it.text == tab.title }
                }
                fun order(view: DrawerView, mode: DrawerLayoutMode): List<DrawerIdentity?> {
                    if (mode != DrawerLayoutMode.PAGED) {
                        val adapter = view.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter
                        return adapter.currentList.map { it.identity }
                    }
                    val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                    val positions = listOf(pager.positionOf(personal.key) to appId, pager.positionOf(work.key) to workId,
                        pager.positionOfFolder(folder.id) to folderId)
                    return if (positions.any { it.first < 0 }) emptyList() else positions.sortedBy { it.first }.map { it.second }
                }
                assertTrue(until {
                    var shown = false
                    onDrawer { shown = tabView(it).isShown }
                    shown
                })
                onDrawer { tabView(it).performClick() }
                for (mode in DrawerLayoutMode.entries) {
                    onDrawer { it.layoutMode = mode; it.foldersFirst = false }
                    assertTrue("Interleaved order in $mode", until {
                        var ready = false
                        onDrawer { ready = tabView(it).isSelected && order(it, mode) == off }
                        ready
                    })
                    onDrawer { it.foldersFirst = true }
                    assertTrue("Folders-first order in $mode", until {
                        var ready = false
                        onDrawer { ready = tabView(it).isSelected && order(it, mode) == on }
                        ready
                    })
                    if (mode == DrawerLayoutMode.LIST) onDrawer { view ->
                        val adapter = view.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter
                        val scroller = view.findViewById<DrawerFastScroller>(R.id.drawer_fast_scroller)
                        val previous = scroller.onSectionSelected
                        var position = -1
                        scroller.onSectionSelected = { position = it }
                        scroller.index(adapter.currentList.toList())
                        scroller.syncViewport(true, 0, false, true)
                        assertEquals("Z", ViewCompat.getStateDescription(scroller))
                        assertTrue(scroller.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                        assertEquals(1, position)
                        assertEquals("A", ViewCompat.getStateDescription(scroller))
                        assertTrue(scroller.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                        assertEquals(2, position)
                        assertEquals("Z", ViewCompat.getStateDescription(scroller))
                        assertTrue(scroller.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
                        assertEquals(1, position)
                        assertEquals("A", ViewCompat.getStateDescription(scroller))
                        scroller.onSectionSelected = previous
                    }
                    onDrawer { it.foldersFirst = false }
                    assertTrue("Restored order in $mode", until {
                        var ready = false
                        onDrawer { ready = tabView(it).isSelected && order(it, mode) == off }
                        ready
                    })
                }
                onDrawer { it.selectWorkTab(true); it.foldersFirst = true }
                assertTrue(until {
                    var ready = false
                    onDrawer {
                        val pager = it.findViewById<DrawerPager>(R.id.drawer_pager)
                        ready = it.workTabActive && pager.positionOf(work.key) == 0 &&
                            pager.positionOf(personal.key) < 0 && pager.positionOfFolder(folder.id) < 0
                    }
                    ready
                })
                assertEquals(listOf(personal.key, work.key, missing), store.state.value.folders.single { it.id == folder.id }.includedApps)
                onDrawer { (it.parent as ViewGroup).removeView(it) }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun masterChangesUpdateAnOpenDrawerWithoutLosingTheSelectedTab() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = File(context.cacheDir, "drawer-master-runtime-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val personal = LauncherApp(AppKey("fixture.personal", "Main", 0), "Personal fixture")
        val work = LauncherApp(AppKey("fixture.work", "Main", 987654L), "Work fixture")
        val missing = AppKey("fixture.missing", "Main", 987654L)
        val games = DrawerSmartCategory.GAMES
        val food = DrawerSmartCategory.FOOD
        val custom = DrawerFolder(id = "folder:custom", title = "Projects")
        val tab = DrawerTab(id = "tab:custom", title = "Team", keepAppsInMain = true,
            folderIds = listOf(games.folderId, food.folderId, custom.id))
        store.update { groups ->
            groups.copy(folders = groups.folders.map {
                when (it.smartCategory) {
                    games -> it.copy(enabled = true, includedApps = listOf(personal.key, work.key, missing))
                    food -> it.copy(enabled = true)
                    else -> it
                }
            } + custom).addingTab(tab)
        }
        var drawer: DrawerView? = null
        val launched = AtomicReference<AppKey?>()
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val view = DrawerView(activity)
                    view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    view.profileAccessProvider = { required ->
                        DrawerProfileAccess(required + setOf(personal.key.userSerial, work.key.userSerial), true)
                    }
                    view.groupsStore = store
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    view.workProfileUserSerial = work.key.userSerial
                    view.submitApps(listOf(personal, work))
                    view.onAppClick = { launched.set(it.key); true }
                    view.open(showKeyboard = false)
                    drawer = view
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                fun tabView(view: DrawerView, title: String): TextView {
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    return (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>().first { it.text == title }
                }
                val gamesDescription = context.getString(R.string.drawer_folder_accessibility, context.getString(R.string.drawer_group_games))
                val foodDescription = context.getString(R.string.drawer_folder_accessibility, context.getString(R.string.drawer_group_food))
                val customDescription = context.getString(R.string.drawer_folder_accessibility, custom.title)
                assertTrue(until {
                    var found = false
                    onDrawer { found = tabView(it, tab.title).isShown }
                    found
                })
                onDrawer { tabView(it, tab.title).performClick() }
                for (mode in DrawerLayoutMode.entries) {
                    onDrawer { it.layoutMode = mode }
                    assertTrue("Smart folders missing in $mode", until {
                        var found = false
                        onDrawer { found = it.findVisibleView(gamesDescription) != null && it.findVisibleView(foodDescription) != null }
                        found
                    })
                }
                onDrawer { it.layoutMode = DrawerLayoutMode.GRID }
                assertTrue(until {
                    var clicked = false
                    onDrawer { clicked = it.findVisibleView(gamesDescription)?.performClick() == true }
                    clicked
                })
                val automation = instrumentation.uiAutomation
                var staleMember: AccessibilityNodeInfo? = null
                assertTrue(until {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    staleMember = automation.rootInActiveWindow?.findVisibleNode {
                        it.contentDescription?.toString() == personal.accessibilityLabel
                    }
                    staleMember != null
                })
                store.setSmartFoldersEnabled(false)
                assertTrue(until {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    var updated = false
                    onDrawer {
                        updated = tabView(it, tab.title).isSelected && it.findVisibleView(gamesDescription) == null &&
                            it.findVisibleView(foodDescription) == null && it.findVisibleView(customDescription) != null
                    }
                    updated && automation.rootInActiveWindow?.findVisibleNode {
                        it.contentDescription?.toString() == personal.accessibilityLabel
                    } == null
                })
                staleMember?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertNull(launched.get())
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Personal") }
                assertTrue(until {
                    var filtered = false
                    onDrawer { filtered = it.visibleApps.isEmpty() && it.findVisibleView(customDescription) == null }
                    filtered
                })
                onDrawer {
                    it.findViewById<EditText>(R.id.drawer_search).setText("")
                    it.selectWorkTab(false)
                }
                assertTrue(until {
                    var apps = emptyList<LauncherApp>()
                    onDrawer { apps = it.visibleApps }
                    personal in apps
                })
                assertTrue(store.state.value.folders.single { it.smartCategory == games }.enabled)
                store.setSmartFoldersEnabled(true)
                assertFalse(store.state.value.folders.single { it.smartCategory == games }.enabled)
                assertTrue(store.state.value.folders.single { it.id == custom.id }.enabled)
                assertEquals(listOf(personal.key, work.key, missing), store.state.value.folders.single { it.smartCategory == games }.includedApps)
                onDrawer { tabView(it, tab.title).performClick() }
                assertTrue(until {
                    var updated = false
                    onDrawer {
                        updated = tabView(it, tab.title).isSelected && it.findVisibleView(gamesDescription) == null &&
                            it.findVisibleView(customDescription) != null
                    }
                    updated
                })
                val saved = Bundle()
                onDrawer { it.saveResultViewport(saved) }
                scenario.onActivity { activity ->
                    val previous = requireNotNull(drawer)
                    (previous.parent as ViewGroup).removeView(previous)
                    val replacement = DrawerView(activity)
                    replacement.tabBarPlacement = DrawerTabBarPlacement.TOP
                    replacement.profileAccessProvider = previous.profileAccessProvider
                    replacement.groupsStore = store
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        replacement, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    replacement.workProfileUserSerial = work.key.userSerial
                    replacement.submitApps(listOf(personal, work))
                    replacement.open(showKeyboard = false)
                    replacement.restoreResults(saved, focusedApp = null)
                    drawer = replacement
                }
                assertTrue(until {
                    var restored = false
                    onDrawer {
                        restored = tabView(it, tab.title).isSelected && it.findVisibleView(customDescription) != null &&
                            it.findVisibleView(gamesDescription) == null
                    }
                    restored
                })
                onDrawer { (it.parent as ViewGroup).removeView(it) }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun pagedCustomTabKeepsItsViewportAcrossMasterChangesAndRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-master-pages-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val apps = List(150) { index ->
            LauncherApp(AppKey("fixture.pages", ".A$index", 0), "Aster ${index.toString().padStart(3, '0')}")
        }
        val games = DrawerSmartCategory.GAMES
        val tab = DrawerTab(id = "tab:pages", title = "Pages", keepAppsInMain = true,
            apps = apps.map { it.key }, folderIds = listOf(games.folderId))
        store.update { groups -> groups.copy(folders = groups.folders.map {
            if (it.smartCategory == games) it.copy(enabled = true, includedApps = listOf(apps.first().key)) else it
        }).addingTab(tab) }
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                fun tabView(view: DrawerView): TextView {
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    return (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>().first { it.text == tab.title }
                }
                scenario.onActivity { activity ->
                    val view = DrawerView(activity)
                    view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    view.profileAccessProvider = { required -> DrawerProfileAccess(required + 0L, true) }
                    view.groupsStore = store
                    view.gridConfiguration = DrawerGrid(3, 3, 3, 3)
                    view.layoutMode = DrawerLayoutMode.PAGED
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    view.submitApps(apps)
                    view.open(showKeyboard = false)
                    drawer = view
                }
                assertTrue(until {
                    var shown = false
                    onDrawer { shown = tabView(it).isShown }
                    shown
                })
                onDrawer { tabView(it).performClick() }
                assertTrue(until {
                    var ready = false
                    onDrawer {
                        val pager = it.findViewById<DrawerPager>(R.id.drawer_pager)
                        ready = pager.positionOf(apps[120].key) >= 0 && pager.positionOfFolder(games.folderId) >= 0
                    }
                    ready
                })
                onDrawer { view ->
                    val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                    pager.scrollToApp(pager.positionOf(apps[120].key))
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                var anchor: DrawerIdentity? = null
                onDrawer { view ->
                    val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                    assertTrue(pager.viewportAppPosition() > 0)
                    anchor = pager.identityAt(pager.viewportAppPosition())
                }
                assertTrue(anchor is DrawerIdentity.App)
                onDrawer { it.gridConfiguration = DrawerGrid(6, 5, 5, 6) }
                assertTrue(until {
                    var preserved = false
                    onDrawer { view ->
                        val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                        preserved = tabView(view).isSelected && pager.identityAt(pager.viewportAppPosition()) == anchor
                    }
                    preserved
                })
                store.setSmartFoldersEnabled(false)
                assertTrue(until {
                    var preserved = false
                    onDrawer { view ->
                        val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                        preserved = tabView(view).isSelected && pager.positionOfFolder(games.folderId) < 0 &&
                            pager.identityAt(pager.viewportAppPosition()) == anchor
                    }
                    preserved
                })
                store.setSmartFoldersEnabled(true)
                val saved = Bundle()
                onDrawer { it.saveResultViewport(saved) }
                scenario.onActivity { activity ->
                    val previous = requireNotNull(drawer)
                    (previous.parent as ViewGroup).removeView(previous)
                    val replacement = DrawerView(activity)
                    replacement.tabBarPlacement = DrawerTabBarPlacement.TOP
                    replacement.profileAccessProvider = previous.profileAccessProvider
                    replacement.groupsStore = store
                    replacement.gridConfiguration = DrawerGrid(6, 5, 5, 6)
                    replacement.layoutMode = DrawerLayoutMode.PAGED
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        replacement, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    replacement.submitApps(apps)
                    replacement.open(showKeyboard = false)
                    replacement.restoreResults(saved, focusedApp = null)
                    drawer = replacement
                }
                assertTrue(until {
                    var restored = false
                    onDrawer { view ->
                        val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                        restored = tabView(view).isSelected && pager.identityAt(pager.viewportAppPosition()) == anchor
                    }
                    restored
                })
                onDrawer { (it.parent as ViewGroup).removeView(it) }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun unnamedTabsAreAccessibleSelectableAndRestoredByIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-unnamed-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val file = File(directory, "groups.json")
        val store = DrawerGroupsStore(file)
        val firstApp = LauncherApp(AppKey("fixture.unnamed.first", "Main", 0), "First app")
        val secondApp = LauncherApp(AppKey("fixture.unnamed.second", "Main", 0), "Second app")
        val first = DrawerTab(id = "tab:unnamed-first", title = "", apps = listOf(firstApp.key), color = Color.RED)
        val second = DrawerTab(id = "tab:unnamed-second", title = "", apps = listOf(secondApp.key))
        store.addTab(first)
        store.addTab(second)
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                try {
                    fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                    fun tab(view: DrawerView, id: String): TextView? {
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        return (0 until bar.childCount).map(bar::getChildAt)
                            .filterIsInstance<TextView>().firstOrNull { it.tag == id }
                    }
                    fun colorText(color: Int?): String =
                        color?.let { String.format(java.util.Locale.ROOT, "#%08X", it) } ?: "null"
                    fun centerPixel(drawable: Drawable, width: Int, height: Int): Int {
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        val bounds = android.graphics.Rect(drawable.bounds)
                        try {
                            drawable.setBounds(0, 0, width, height)
                            drawable.draw(Canvas(bitmap))
                            return bitmap.getPixel(width / 2, height / 2)
                        } finally {
                            drawable.bounds = bounds
                            bitmap.recycle()
                        }
                    }
                    fun renderedPixels(drawable: Drawable, width: Int, height: Int): IntArray {
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        val bounds = android.graphics.Rect(drawable.bounds)
                        try {
                            drawable.setBounds(0, 0, width, height)
                            drawable.draw(Canvas(bitmap))
                            return IntArray(width * height).also {
                                bitmap.getPixels(it, 0, width, 0, 0, width, height)
                            }
                        } finally {
                            drawable.bounds = bounds
                            bitmap.recycle()
                        }
                    }
                    fun sampleState(item: TextView, pixel: Int?, elapsed: Long): String {
                        val drawable = item.background
                        return "t=${elapsed}ms pixel=${colorText(pixel)} selected=${item.isSelected} " +
                            "focused=${item.isFocused} pressed=${item.isPressed} hovered=${item.isHovered} " +
                            "windowFocus=${item.hasWindowFocus()} attached=${item.isAttachedToWindow} " +
                            "enabled=${item.isEnabled} size=${item.width}x${item.height} " +
                            "viewAlpha=${item.alpha} backgroundAlpha=${drawable?.alpha} " +
                            "tint=${item.backgroundTintList} tintMode=${item.backgroundTintMode} " +
                            "viewState=${item.drawableState.joinToString()} " +
                            "background=${drawable?.javaClass?.name} backgroundState=${drawable?.state?.joinToString()}"
                    }
                    fun layerState(item: TextView): String {
                        val outer = item.background ?: return "background=null"
                        val ripple = (outer as? InsetDrawable)?.drawable as? RippleDrawable
                        val inner = ripple?.let { if (it.numberOfLayers > 0) it.getDrawable(0) else null }
                        val current = inner?.current
                        val gradient = current as? GradientDrawable
                        fun pixel(drawable: Drawable?): String =
                            if (drawable != null && item.width > 0 && item.height > 0) {
                                colorText(centerPixel(drawable, item.width, item.height))
                            } else "null"
                        return "outer=${outer.javaClass.name} outerPixel=${pixel(outer)} " +
                            "ripple=${ripple?.javaClass?.name} rippleAlpha=${ripple?.alpha} ripplePixel=${pixel(ripple)} " +
                            "inner=${inner?.javaClass?.name} innerAlpha=${inner?.alpha} innerPixel=${pixel(inner)} " +
                            "current=${current?.javaClass?.name} gradientAlpha=${gradient?.alpha} " +
                            "gradientColor=${colorText(gradient?.color?.defaultColor)} gradientPixel=${pixel(gradient)}"
                    }
                    scenario.onActivity { activity ->
                        val view = DrawerView(activity)
                        view.tabBarPlacement = DrawerTabBarPlacement.TOP
                        view.profileAccessProvider = { required -> DrawerProfileAccess(required + 0L, true, personalSerial = 0L) }
                        view.groupsStore = store
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        view.submitApps(listOf(firstApp, secondApp))
                        view.open(showKeyboard = false)
                        drawer = view
                    }
                    assertTrue(until {
                        var ready = false
                        onDrawer { view ->
                            ready = tab(view, first.id)?.let { it.isShown && it.width > 0 && it.height > 0 } == true &&
                                tab(view, second.id)?.isShown == true
                        }
                        ready
                    })
                    onDrawer { view ->
                        val item = requireNotNull(tab(view, first.id))
                        assertEquals("", item.text.toString())
                        assertEquals(context.getString(R.string.drawer_tab_unnamed), item.contentDescription.toString())
                        val minTarget = (48 * context.resources.displayMetrics.density + 0.5f).toInt()
                        assertTrue(item.width >= minTarget && item.height >= minTarget)
                        assertTrue(item.isFocusable)
                        assertTrue(item.requestFocus())
                        val node = item.createAccessibilityNodeInfo()
                        assertEquals(context.getString(R.string.drawer_tab_unnamed), node.contentDescription.toString())
                        assertTrue(node.isClickable)
                        assertFalse(node.isSelected)
                        node.recycle()
                        assertTrue(item.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    }
                    assertTrue(until {
                        var selected = false
                        onDrawer { selected = tab(it, first.id)?.isSelected == true && it.visibleApps == listOf(firstApp) }
                        selected
                    })
                    onDrawer { view ->
                        val item = requireNotNull(tab(view, second.id))
                        assertEquals("", item.text.toString())
                        assertEquals(context.getString(R.string.drawer_tab_unnamed), item.contentDescription.toString())
                        assertTrue(item.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    }
                    assertTrue(until {
                        var selected = false
                        onDrawer { selected = tab(it, second.id)?.isSelected == true && it.visibleApps == listOf(secondApp) }
                        selected
                    })

                    val saved = Bundle()
                    onDrawer { it.saveResultViewport(saved) }
                    val reopenedFile = File(directory, "reopened.json")
                    file.copyTo(reopenedFile)
                    val reopened = DrawerGroupsStore(reopenedFile)
                    scenario.onActivity { activity ->
                        val previous = requireNotNull(drawer)
                        (previous.parent as ViewGroup).removeView(previous)
                        val replacement = DrawerView(activity)
                        replacement.tabBarPlacement = DrawerTabBarPlacement.TOP
                        replacement.profileAccessProvider = previous.profileAccessProvider
                        replacement.groupsStore = reopened
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            replacement, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        replacement.submitApps(listOf(firstApp, secondApp))
                        replacement.open(showKeyboard = false)
                        replacement.restoreResults(saved, focusedApp = null)
                        drawer = replacement
                    }
                    assertTrue(until {
                        var restored = false
                        onDrawer { view ->
                            restored = tab(view, second.id)?.isSelected == true && view.visibleApps == listOf(secondApp)
                        }
                        restored
                    })
                    onDrawer { view ->
                        val node = requireNotNull(tab(view, second.id)).createAccessibilityNodeInfo()
                        assertTrue(node.isSelected)
                        assertEquals(context.getString(R.string.drawer_tab_unnamed), node.contentDescription.toString())
                        node.recycle()
                    }
                    reopened.removeTab(second.id)
                    assertTrue(until {
                        var removed = false
                        onDrawer { view ->
                            removed = tab(view, second.id) == null && tab(view, DRAWER_APPS_TAB_ID)?.isSelected == true
                        }
                        removed
                    })
                    onDrawer { view ->
                        assertTrue(tab(view, DRAWER_WORK_TAB_ID) != null)
                        assertTrue(requireNotNull(tab(view, first.id)).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    }
                    assertTrue(until {
                        var selected = false
                        onDrawer { selected = tab(it, first.id)?.isSelected == true && it.visibleApps == listOf(firstApp) }
                        selected
                    })
                    assertTrue("The unnamed tab should fill its share of the tab bar", until {
                        var equalWidths = false
                        onDrawer { view ->
                            val apps = tab(view, DRAWER_APPS_TAB_ID)
                            val unnamed = tab(view, first.id)
                            equalWidths = apps != null && unnamed != null && apps.width > 0 &&
                                kotlin.math.abs(apps.width - unnamed.width) <= 1
                        }
                        equalWidths
                    })
                    assertEquals(Color.RED, reopened.state.value.tabs.first { it.id == first.id }.color)
                    var focusedPixels = IntArray(0)
                    var focusedWidth = 0
                    var focusedHeight = 0
                    onDrawer { view ->
                        val item = requireNotNull(tab(view, first.id))
                        assertEquals("", item.text.toString())
                        assertEquals(context.getString(R.string.drawer_tab_unnamed), item.contentDescription.toString())
                        assertTrue(item.isSelected)
                        assertTrue(item.requestFocus())
                        assertTrue(item.isFocused)
                        val inset = requireNotNull(item.background as? InsetDrawable)
                        val ripple = requireNotNull(inset.drawable as? RippleDrawable)
                        assertTrue(ripple.numberOfLayers > 0)
                        val inner = ripple.getDrawable(0)
                        val gradient = requireNotNull(inner.current as? GradientDrawable)
                        assertEquals(Color.RED, gradient.color?.defaultColor)
                        assertEquals(Color.RED, centerPixel(inner, item.width, item.height))
                        focusedWidth = item.width
                        focusedHeight = item.height
                        focusedPixels = renderedPixels(inset, item.width, item.height)
                        assertTrue(view.findViewById<View>(R.id.drawer_close).requestFocus())
                        assertFalse(item.isFocused)
                        assertTrue(item.isSelected)
                    }
                    val samplesStarted = SystemClock.uptimeMillis()
                    var firstSample: String? = null
                    var lastSample: String? = null
                    var sampleCount = 0
                    val observedPixels = linkedSetOf<String>()
                    val settled = until {
                        var matches = false
                        onDrawer { view ->
                            val item = requireNotNull(tab(view, first.id))
                            assertEquals("", item.text.toString())
                            val pixel = if (item.width > 0 && item.height > 0) {
                                item.background?.let { centerPixel(it, item.width, item.height) }
                            } else null
                            val sample = sampleState(item, pixel, SystemClock.uptimeMillis() - samplesStarted)
                            if (firstSample == null) firstSample = sample
                            lastSample = sample
                            sampleCount++
                            if (observedPixels.size < 8) observedPixels.add(colorText(pixel))
                            matches = item.isSelected && !item.isFocused && pixel == Color.RED
                        }
                        matches
                    }
                    if (!settled) {
                        var layers = "not captured"
                        onDrawer { view -> layers = layerState(requireNotNull(tab(view, first.id))) }
                        val storedColor = reopened.state.value.tabs.firstOrNull { it.id == first.id }?.color
                        assertTrue(
                            "Unfocused selected unnamed tab did not settle on its requested color: " +
                                "requested=${colorText(Color.RED)} stored=${colorText(storedColor)} samples=$sampleCount " +
                                "observed=$observedPixels\nfirst=$firstSample\nlast=$lastSample\nlayers=$layers",
                            settled,
                        )
                    }
                    onDrawer { view ->
                        val item = requireNotNull(tab(view, first.id))
                        assertTrue(item.isSelected)
                        assertFalse(item.isFocused)
                        assertEquals(focusedWidth, item.width)
                        assertEquals(focusedHeight, item.height)
                        val unfocusedPixels = renderedPixels(requireNotNull(item.background), item.width, item.height)
                        assertFalse("Keyboard focus must visibly change the selected tab", focusedPixels.contentEquals(unfocusedPixels))
                    }
                    val savedFile = File(directory, "after-delete.json")
                    reopenedFile.copyTo(savedFile)
                    val afterDelete = DrawerGroupsStore(savedFile).state.value
                    assertEquals(listOf(first), afterDelete.tabs)
                    assertTrue(DRAWER_APPS_TAB_ID in afterDelete.orderedTabIds)
                    assertTrue(DRAWER_WORK_TAB_ID in afterDelete.orderedTabIds)
                } finally {
                    scenario.onActivity { drawer?.let { (it.parent as? ViewGroup)?.removeView(it) } }
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun unnamedFoldersOpenAccessibleNestedContentsAcrossDrawerModes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = File(context.cacheDir, "drawer-unnamed-folder-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val firstApp = LauncherApp(AppKey("fixture.unnamed.parent", "Main", 0), "Parent app")
        val secondApp = LauncherApp(AppKey("fixture.unnamed.child", "Main", 0), "Child app")
        val child = DrawerFolder(id = "folder:unnamed-child", title = "", includedApps = listOf(secondApp.key))
        val parent = DrawerFolder(id = "folder:unnamed-parent", title = "", includedApps = listOf(firstApp.key), folderIds = listOf(child.id))
        val tab = DrawerTab(id = "tab:unnamed-folder", title = "", folderIds = listOf(parent.id))
        store.update { it.addingFolder(child).addingFolder(parent).addingTab(tab) }
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                try {
                    fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                    scenario.onActivity { activity ->
                        val view = DrawerView(activity)
                        view.tabBarPlacement = DrawerTabBarPlacement.TOP
                        view.profileAccessProvider = { required -> DrawerProfileAccess(required + 0L, true, personalSerial = 0L) }
                        view.groupsStore = store
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        view.submitApps(listOf(firstApp, secondApp))
                        view.open(showKeyboard = false)
                        drawer = view
                    }
                    assertTrue(until {
                        var ready = false
                        onDrawer { view ->
                            val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                            ready = (0 until bar.childCount).map(bar::getChildAt).any { it.tag == tab.id && it.isShown }
                        }
                        ready
                    })
                    onDrawer { view ->
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == tab.id }
                            .performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    }
                    val label = context.getString(R.string.drawer_folder_unnamed)
                    for (mode in DrawerLayoutMode.entries) {
                        onDrawer { it.layoutMode = mode }
                        assertTrue("Unnamed folder missing in $mode", until {
                            var found = false
                            onDrawer { found = it.findVisibleView(label)?.getTag(R.id.drawer_folder_identity) == parent.id }
                            found
                        })
                        onDrawer { view ->
                            val tile = requireNotNull(view.findVisibleView(label))
                            assertEquals("", tile.findViewById<TextView>(R.id.app_label).text.toString())
                            assertTrue(tile.isClickable)
                        }
                    }
                    onDrawer { view ->
                        assertTrue(requireNotNull(view.findVisibleView(label))
                            .performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    }
                    val automation = instrumentation.uiAutomation
                    assertTrue("Unnamed parent folder did not open", until {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        val root = automation.rootInActiveWindow
                        root != null && root.findVisibleNode { it.contentDescription?.toString() == firstApp.accessibilityLabel } != null &&
                            root.findVisibleNode { it.contentDescription?.toString() == label && !it.isClickable } != null
                    })
                    assertTrue("Unnamed child folder was not accessible", until {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        val childNode = automation.rootInActiveWindow?.findVisibleNode {
                            it.contentDescription?.toString() == label && it.isClickable
                        }
                        childNode?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                    assertTrue("Unnamed child folder did not open", until {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        automation.rootInActiveWindow?.findVisibleNode {
                            it.contentDescription?.toString() == secondApp.accessibilityLabel
                        } != null
                    })
                } finally {
                    scenario.onActivity { drawer?.let { (it.parent as? ViewGroup)?.removeView(it) } }
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun customTabColorsUpdateLiveAndSurviveReorderingAndRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-tab-color-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val tab = DrawerTab(id = "tab:color", title = "Color fixture", color = Color.RED)
        store.update { it.addingTab(tab) }
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                try {
                    fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                    fun tabView(view: DrawerView, title: String): TextView {
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        return (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>()
                            .first { it.text == title }
                    }
                    fun background(tabView: TextView): Int {
                        val drawable = requireNotNull(tabView.background)
                        val bitmap = Bitmap.createBitmap(tabView.width, tabView.height, Bitmap.Config.ARGB_8888)
                        try {
                            val bounds = android.graphics.Rect(drawable.bounds)
                            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                            drawable.draw(Canvas(bitmap))
                            drawable.bounds = bounds
                            return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    fun setColor(color: Int?, targetStore: DrawerGroupsStore = store) {
                        targetStore.update { groups -> groups.copy(tabs = groups.tabs.map {
                            if (it.id == tab.id) it.copy(color = color) else it
                        }) }
                    }
                    fun waitForColor(color: Int) {
                        assertTrue("Selected tab did not show color $color", until {
                            var matches = false
                            onDrawer { view ->
                                val item = tabView(view, tab.title)
                                matches = item.isSelected && item.width > 0 && item.height > 0 &&
                                    background(item) == color &&
                                    ColorUtils.calculateContrast(item.currentTextColor, color) >= 4.5
                            }
                            matches
                        })
                    }
                    scenario.onActivity { activity ->
                        val view = DrawerView(activity)
                        view.tabBarPlacement = DrawerTabBarPlacement.TOP
                        view.groupsStore = store
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        view.open(showKeyboard = false)
                        drawer = view
                    }
                    assertTrue(until {
                        var ready = false
                        onDrawer { val item = tabView(it, tab.title); ready = item.isShown && item.width > 0 && item.height > 0 }
                        ready
                    })
                    var unselectedBackground = 0
                    var unselectedText = 0
                    var defaultBackground = 0
                    var defaultText = 0
                    onDrawer { view ->
                        val item = tabView(view, tab.title)
                        assertFalse(item.isSelected)
                        unselectedBackground = background(item)
                        unselectedText = item.currentTextColor
                        val apps = tabView(view, context.getString(R.string.drawer_tab_apps))
                        defaultBackground = background(apps)
                        defaultText = apps.currentTextColor
                        item.performClick()
                    }
                    waitForColor(Color.RED)
                    onDrawer { assertEquals(Color.BLACK, tabView(it, tab.title).currentTextColor) }
                    onDrawer { tabView(it, context.getString(R.string.drawer_tab_apps)).performClick() }
                    assertTrue(until {
                        var restored = false
                        onDrawer { view ->
                            val item = tabView(view, tab.title)
                            restored = !item.isSelected && background(item) == unselectedBackground && item.currentTextColor == unselectedText
                        }
                        restored
                    })
                    onDrawer { tabView(it, tab.title).performClick() }
                    waitForColor(Color.RED)
                    val blue = Color.BLUE
                    val dark = Color.rgb(20, 30, 40)
                    val midTone = Color.rgb(120, 130, 140)
                    for (color in listOf(blue, dark, midTone)) {
                        setColor(color)
                        waitForColor(color)
                    }
                    store.update { it.reorderingTabs(listOf(tab.id, DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID)) }
                    waitForColor(midTone)
                    onDrawer { view ->
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        assertEquals(tab.title, (bar.getChildAt(0) as TextView).text.toString())
                    }
                    val reopenedStore = DrawerGroupsStore(File(directory, "groups.json"))
                    scenario.onActivity { activity ->
                        val previous = requireNotNull(drawer)
                        (previous.parent as ViewGroup).removeView(previous)
                        val replacement = DrawerView(activity)
                        replacement.tabBarPlacement = DrawerTabBarPlacement.TOP
                        replacement.groupsStore = reopenedStore
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            replacement, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        replacement.open(showKeyboard = false)
                        drawer = replacement
                    }
                    assertTrue(until {
                        var ready = false
                        onDrawer { val item = tabView(it, tab.title); ready = item.isShown && item.width > 0 && item.height > 0 }
                        ready
                    })
                    onDrawer { tabView(it, tab.title).performClick() }
                    waitForColor(midTone)
                    setColor(null, reopenedStore)
                    assertTrue(until {
                        var restored = false
                        onDrawer { view ->
                            val item = tabView(view, tab.title)
                            restored = item.isSelected && background(item) == defaultBackground && item.currentTextColor == defaultText
                        }
                        restored
                    })
                } finally {
                    scenario.onActivity { drawer?.let { (it.parent as? ViewGroup)?.removeView(it) } }
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun appsTabAppearanceUpdatesWithoutLeakingToOtherTabsAndRestores() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = File(context.cacheDir, "drawer-apps-tab-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val file = File(directory, "groups.json")
        val store = DrawerGroupsStore(file)
        val personal = LauncherApp(AppKey("fixture.apps", "Main", 0), "Personal fixture")
        val custom = DrawerTab(id = "tab:other", title = "Other fixture", keepAppsInMain = true, apps = listOf(personal.key), color = Color.RED)
        val fixturePrefix = "drawer-apps-tab-${UUID.randomUUID()}"
        val preferenceNames = ConcurrentHashMap.newKeySet<String>()
        fun isolated(base: Context): Context = object : ContextWrapper(base) {
            private var inflater: LayoutInflater? = null
            override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
                inflater ?: LayoutInflater.from(base).cloneInContext(this).also { inflater = it }
            } else base.getSystemService(name)
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val fixture = "$fixturePrefix-$name"
                preferenceNames.add(fixture)
                return base.getSharedPreferences(fixture, mode)
            }
        }
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                var previousTouchMode: Boolean? = null
                try {
                    fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                    fun apps(view: DrawerView) = view.findViewById<TextView>(R.id.drawer_tab_apps)
                    fun work(view: DrawerView) = view.findViewById<TextView>(R.id.drawer_tab_work)
                    fun other(view: DrawerView) = requireNotNull(view.findViewWithTag<TextView>(custom.id))
                    fun background(tab: TextView): Int {
                        val drawable = requireNotNull(tab.background)
                        val bitmap = Bitmap.createBitmap(tab.width, tab.height, Bitmap.Config.ARGB_8888)
                        val bounds = android.graphics.Rect(drawable.bounds)
                        try {
                            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                            drawable.draw(Canvas(bitmap))
                            return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
                        } finally {
                            drawable.bounds = bounds
                            bitmap.recycle()
                        }
                    }
                    fun fillColor(tab: TextView): Int? {
                        val ripple = (tab.background as? InsetDrawable)?.drawable as? RippleDrawable ?: return null
                        if (ripple.numberOfLayers == 0) return null
                        return (ripple.getDrawable(0).current as? GradientDrawable)?.color?.defaultColor
                    }
                    scenario.onActivity { activity ->
                        val view = DrawerView(isolated(activity))
                        view.tabBarPlacement = DrawerTabBarPlacement.TOP
                        view.profileAccessProvider = { required -> DrawerProfileAccess(required + setOf(0L, 987654L), true, personalSerial = 0L) }
                        view.groupsStore = store
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        view.submitApps(listOf(personal))
                        view.open(showKeyboard = false)
                        drawer = view
                    }
                    assertTrue(until {
                        var ready = false
                        onDrawer { view ->
                            ready = apps(view).isShown && apps(view).width > 0 && apps(view).height > 0 &&
                                apps(view).isSelected && view.visibleApps == listOf(personal)
                        }
                        ready
                    })
                    assertTrue("Drawer window did not gain focus", until {
                        var focused = false
                        onDrawer { focused = it.hasWindowFocus() }
                        focused
                    })
                    onDrawer { view ->
                        assertEquals(context.getString(R.string.drawer_tab_apps), apps(view).text.toString())
                        assertTrue(apps(view).isFocusable)
                        previousTouchMode = view.isInTouchMode
                    }
                    instrumentation.setInTouchMode(false)
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                    assertTrue("Apps tab did not take keyboard focus", until {
                        var focused = false
                        onDrawer { view ->
                            focused = !view.isInTouchMode && view.hasWindowFocus() &&
                                apps(view).requestFocus() && apps(view).isFocused
                        }
                        focused
                    })
                    store.update { it.copy(appsTabTitle = "Personalized fixture", appsTabColor = Color.BLUE) }
                    assertTrue("Focused Apps tab did not show its live appearance", until {
                        var updated = false
                        onDrawer { view ->
                            val item = apps(view)
                            updated = item.text.toString() == "Personalized fixture" &&
                                item.contentDescription.toString() == "Personalized fixture" &&
                                item.isSelected && item.isFocused && fillColor(item) == Color.BLUE &&
                                ColorUtils.calculateContrast(item.currentTextColor, Color.BLUE) >= 4.5
                        }
                        updated
                    })
                    store.update { it.copy(appsTabTitle = "", appsTabColor = Color.BLUE) }
                    assertTrue(until {
                        var updated = false
                        onDrawer { view ->
                            val item = apps(view)
                            updated = item.text.isEmpty() && item.isSelected && item.isFocused &&
                                item.contentDescription.toString() == context.getString(R.string.drawer_tab_unnamed) &&
                                fillColor(item) == Color.BLUE &&
                                ColorUtils.calculateContrast(item.currentTextColor, Color.BLUE) >= 4.5 &&
                                view.visibleApps == listOf(personal)
                        }
                        updated
                    })
                    onDrawer { view ->
                        val node = apps(view).createAccessibilityNodeInfo()
                        assertEquals(context.getString(R.string.drawer_tab_unnamed), node.contentDescription.toString())
                        assertTrue(node.isSelected)
                        assertTrue(node.isClickable)
                        node.recycle()
                    }
                    onDrawer { view ->
                        assertTrue(view.findViewById<View>(R.id.drawer_close).requestFocus())
                    }
                    assertTrue("Unfocused Apps tab did not render its chosen color", until {
                        var rendered = false
                        onDrawer { view ->
                            val item = apps(view)
                            rendered = item.isSelected && !item.isFocused && fillColor(item) == Color.BLUE &&
                                background(item) == Color.BLUE
                        }
                        rendered
                    })
                    store.update { it.addingTab(custom) }
                    onDrawer { it.workProfileUserSerial = 987654L }
                    assertTrue(until {
                        var ready = false
                        onDrawer { view ->
                            val item = view.findViewWithTag<TextView>(custom.id)
                            ready = item != null && item.isShown && item.width > 0 && work(view).isShown && work(view).width > 0
                        }
                        ready
                    })
                    onDrawer { view ->
                        assertEquals(fillColor(work(view)), fillColor(other(view)))
                        assertEquals(work(view).currentTextColor, other(view).currentTextColor)
                        assertNotEquals(Color.BLUE, fillColor(other(view)))
                        view.tabBarPlacement = DrawerTabBarPlacement.NONE
                        view.selectWorkTab(true)
                        val switch = requireNotNull(view.findViewWithTag<Button>("drawer:profile-switch"))
                        assertTrue(switch.isShown)
                        assertEquals("", switch.text.toString())
                        assertEquals(context.getString(R.string.drawer_tab_unnamed), switch.contentDescription.toString())
                        view.selectWorkTab(false)
                        view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    }
                    onDrawer { view ->
                        SurfaceStylePreferences(view.context).set(StyleSurface.DRAWER, StyleColorRole.ACCENT, Color.rgb(25, 110, 75))
                        view.refreshSurfaceStyle()
                        assertEquals(Color.BLUE, fillColor(apps(view)))
                        assertEquals(fillColor(work(view)), fillColor(other(view)))
                        other(view).performClick()
                    }
                    assertTrue(until {
                        var selected = false
                        onDrawer { view ->
                            selected = other(view).isSelected && !other(view).isFocused &&
                                fillColor(other(view)) == Color.RED && background(other(view)) == Color.RED &&
                                ColorUtils.calculateContrast(other(view).currentTextColor, Color.RED) >= 4.5 &&
                                !apps(view).isFocused && !work(view).isFocused &&
                                fillColor(apps(view)) == fillColor(work(view)) &&
                                background(apps(view)) == background(work(view)) &&
                                apps(view).currentTextColor == work(view).currentTextColor
                        }
                        selected
                    })
                    var defaultSelectedFill = 0
                    var defaultSelectedText = 0
                    onDrawer { view ->
                        view.selectWorkTab(true)
                        assertFalse(work(view).isFocused)
                        defaultSelectedFill = requireNotNull(fillColor(work(view)))
                        defaultSelectedText = work(view).currentTextColor
                        view.selectWorkTab(false)
                    }
                    assertTrue(until {
                        var restored = false
                        onDrawer { view ->
                            restored = apps(view).isSelected && !apps(view).isFocused &&
                                fillColor(apps(view)) == Color.BLUE && background(apps(view)) == Color.BLUE &&
                                !other(view).isFocused && !work(view).isFocused &&
                                fillColor(other(view)) == fillColor(work(view)) &&
                                background(other(view)) == background(work(view)) &&
                                other(view).currentTextColor == work(view).currentTextColor
                        }
                        restored
                    })
                    val reopened = DrawerGroupsStore(file)
                    scenario.onActivity { activity ->
                        val previous = requireNotNull(drawer)
                        (previous.parent as ViewGroup).removeView(previous)
                        val replacement = DrawerView(isolated(activity))
                        replacement.tabBarPlacement = DrawerTabBarPlacement.TOP
                        replacement.profileAccessProvider = previous.profileAccessProvider
                        replacement.groupsStore = reopened
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            replacement, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        replacement.workProfileUserSerial = 987654L
                        replacement.submitApps(listOf(personal))
                        replacement.open(showKeyboard = false)
                        drawer = replacement
                    }
                    assertTrue(until {
                        var restored = false
                        onDrawer { view ->
                            val item = apps(view)
                            restored = item.isShown && item.width > 0 && item.isSelected && !item.isFocused && item.text.isEmpty() &&
                                item.contentDescription.toString() == context.getString(R.string.drawer_tab_unnamed) &&
                                fillColor(item) == Color.BLUE && background(item) == Color.BLUE &&
                                ColorUtils.calculateContrast(item.currentTextColor, Color.BLUE) >= 4.5 &&
                                view.visibleApps == listOf(personal)
                        }
                        restored
                    })
                    reopened.update { it.copy(appsTabTitle = null, appsTabColor = null) }
                    assertTrue(until {
                        var reset = false
                        onDrawer { view ->
                            val item = apps(view)
                            reset = item.isSelected && !item.isFocused && item.text.toString() == context.getString(R.string.drawer_tab_apps) &&
                                item.contentDescription.toString() == item.text.toString() &&
                                fillColor(item) == defaultSelectedFill && background(item) == defaultSelectedFill &&
                                item.currentTextColor == defaultSelectedText
                        }
                        reset
                    })
                    onDrawer { view -> other(view).performClick() }
                    assertTrue("Other tab did not keep its own color after Apps reset", until {
                        var rendered = false
                        onDrawer { view ->
                            val item = other(view)
                            rendered = item.isSelected && !item.isFocused &&
                                fillColor(item) == Color.RED && background(item) == Color.RED &&
                                ColorUtils.calculateContrast(item.currentTextColor, Color.RED) >= 4.5 &&
                                !apps(view).isFocused && !work(view).isFocused &&
                                fillColor(apps(view)) == fillColor(work(view)) &&
                                background(apps(view)) == background(work(view))
                        }
                        rendered
                    })
                } finally {
                    try {
                        previousTouchMode?.let { instrumentation.setInTouchMode(it) }
                    } finally {
                        scenario.onActivity { drawer?.let { (it.parent as? ViewGroup)?.removeView(it) } }
                    }
                }
            }
        } finally {
            preferenceNames.forEach { context.deleteSharedPreferences(it) }
            directory.deleteRecursively()
        }
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun View.findVisibleView(description: String): View? {
        if (isShown && contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) {
            getChildAt(index).findVisibleView(description)?.let { return it }
        }
        return null
    }

    private fun AccessibilityNodeInfo.findVisibleNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisibleNode(predicate)?.let { return it }
        return null
    }
}
