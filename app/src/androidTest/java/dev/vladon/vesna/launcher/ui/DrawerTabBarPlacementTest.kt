package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.Insets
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
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerTabBarPlacementTest {
    @Test
    fun appsTabIsShownAtEitherEdgeWithoutGroupsAndRespectsRtlAndImeInsets() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-placement-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(activity)
                    drawer.groupsStore = store
                    drawer.profileAccessProvider = { DrawerProfileAccess(setOf(0L), true) }
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(listOf(LauncherApp(AppKey("fixture.calendar", "Main", 0), "Calendar")))
                    drawer.open(showKeyboard = false)
                    drawer.layoutDirection = View.LAYOUT_DIRECTION_RTL
                    val density = activity.resources.displayMetrics.density
                    drawer.applyContentInsets(Insets.of(0, 0, 0, (120 * density).toInt()))
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(drawer) }
                for (placement in listOf(DrawerTabBarPlacement.TOP, DrawerTabBarPlacement.BOTTOM)) {
                    for (mode in DrawerLayoutMode.entries) {
                        for (query in listOf("", "Calendar")) {
                            onDrawer { view ->
                                view.layoutMode = mode
                                view.tabBarPlacement = placement
                                view.findViewById<EditText>(R.id.drawer_search).setText(query)
                            }
                            assertTrue("Missing or misplaced $placement tabs in $mode for query '$query'", until {
                                var correct = false
                                onDrawer { view ->
                                    val tabs = view.findViewById<HorizontalScrollView>(R.id.drawer_tabs_scroller)
                                    val divider = view.findViewById<View>(R.id.drawer_tabs_divider)
                                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                                    val apps = view.findViewById<TextView>(R.id.drawer_tab_apps)
                                    val work = view.findViewById<TextView>(R.id.drawer_tab_work)
                                    val results = view.findViewById<View>(R.id.drawer_grid_scroll).parent as View
                                    val content = tabs.parent as View
                                    val minTouch = (48 * context.resources.displayMetrics.density).toInt()
                                    correct = tabs.isShown && apps.isShown && !work.isShown && apps.isSelected &&
                                        divider.isShown == (placement == DrawerTabBarPlacement.BOTTOM) &&
                                        (!divider.isShown || divider.bottom <= tabs.top) &&
                                        (0 until bar.childCount).count { bar.getChildAt(it).isShown } == 1 &&
                                        bar.layoutDirection == View.LAYOUT_DIRECTION_RTL &&
                                        apps.width >= minTouch && apps.height >= minTouch &&
                                        tabs.width - apps.width >= minTouch &&
                                        (if (placement == DrawerTabBarPlacement.BOTTOM) tabs.bottom == content.height - content.paddingBottom else tabs.bottom <= content.height - content.paddingBottom) &&
                                        (if (mode == DrawerLayoutMode.PAGED && query.isEmpty())
                                            view.findViewById<View>(R.id.drawer_pager).isShown
                                        else view.findViewById<View>(R.id.drawer_list).isShown) &&
                                        (if (placement == DrawerTabBarPlacement.TOP) tabs.bottom <= results.top else tabs.top >= results.bottom)
                                }
                                correct
                            })
                        }
                    }
                }
                onDrawer { view ->
                    view.tabBarPlacement = DrawerTabBarPlacement.NONE
                    assertFalse(view.findViewById<View>(R.id.drawer_tabs_scroller).isShown)
                    assertFalse(view.findViewById<View>(R.id.drawer_tabs_divider).isShown)
                    assertTrue(view.findViewById<EditText>(R.id.drawer_search).text.toString() == "Calendar")
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun hidingSelectedTabsKeepsProfilesSeparateAndRestoresWorkWithoutChangingGroups() {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-placement-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val personal = LauncherApp(AppKey("fixture.calendar", "Main", 0), "Calendar")
        val work = LauncherApp(personal.key.copy(userSerial = 11), "Calendar", badgedLabel = "Calendar (Work)")
        val tab = DrawerTab(id = "tab:calendar", title = "Team", keepAppsInMain = true, apps = listOf(work.key))
        store.update { it.addingTab(tab).reorderingTabs(listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID)) }
        val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(activity)
                    drawer.groupsStore = store
                    drawer.profileAccessProvider = provider
                    drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.workProfileUserSerial = 11
                    drawer.submitApps(listOf(personal, work))
                    drawer.open(showKeyboard = false)
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(drawer) }
                fun keys(): List<AppKey> {
                    var result = emptyList<AppKey>()
                    onDrawer { result = it.visibleApps.map { app -> app.key } }
                    return result
                }
                fun tabs(view: DrawerView): List<TextView> {
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    return (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>().filter { it.isShown }
                }
                assertTrue(until {
                    var ready = false
                    onDrawer { ready = it.eligibleProfileSerials == setOf(0L, 11L) && tabs(it).size == 3 }
                    ready
                })
                onDrawer { view ->
                    assertEquals(listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID), tabs(view).map { it.tag })
                    tabs(view).first { it.tag == tab.id }.performClick()
                }
                assertTrue(until { keys() == listOf(work.key) })
                onDrawer { view ->
                    view.tabBarPlacement = DrawerTabBarPlacement.BOTTOM
                    assertTrue(tabs(view).first { it.tag == tab.id }.isSelected)
                    view.tabBarPlacement = DrawerTabBarPlacement.NONE
                    assertFalse(view.workTabActive)
                    assertFalse(view.findViewById<View>(R.id.drawer_tabs_scroller).isShown)
                }
                assertTrue(until { keys() == listOf(personal.key) })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Calendar") }
                assertTrue(until { keys() == listOf(personal.key) })
                onDrawer { view ->
                    val switch = view.findViewWithTag<View>("drawer:profile-switch")
                    assertTrue(switch.isShown)
                    assertTrue(switch.performClick())
                    assertTrue(view.workTabActive)
                }
                assertTrue(until { keys() == listOf(work.key) })
                onDrawer { view ->
                    val switch = view.findViewWithTag<View>("drawer:profile-switch")
                    assertTrue(switch.isShown)
                    assertTrue(switch.performClick())
                }
                assertTrue(until { keys() == listOf(personal.key) })
                onDrawer { view ->
                    view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    assertTrue(tabs(view).first { it.tag == DRAWER_APPS_TAB_ID }.isSelected)
                    tabs(view).first { it.tag == DRAWER_WORK_TAB_ID }.performClick()
                    assertTrue(view.workTabActive)
                    val saved = Bundle()
                    view.saveResultViewport(saved)
                    view.tabBarPlacement = DrawerTabBarPlacement.NONE
                    view.restoreResults(saved, focusedApp = null)
                    assertTrue(view.workTabActive)
                    assertFalse(view.findViewById<View>(R.id.drawer_tabs_scroller).isShown)
                }
                assertTrue(until { keys() == listOf(work.key) })
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { keys().isEmpty() })
                // A locked but not quiet work profile must be excluded too.
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), emptySet(), 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until {
                    var eligible = emptySet<Long>()
                    onDrawer { eligible = it.eligibleProfileSerials }
                    keys().isEmpty() && eligible == setOf(0L)
                })
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { keys() == listOf(work.key) })
                onDrawer { it.selectWorkTab(false) }
                assertTrue(until { keys() == listOf(personal.key) })
                assertEquals(listOf(work.key), store.state.value.tabs.single().apps)
                assertEquals(listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID), store.state.value.orderedTabIds)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun workTabChoiceIsIndependentOfPlacementAndKeepsProfilesAndGroupsSafe() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-work-choice-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val personal = LauncherApp(AppKey("fixture.calendar", "Main", 0), "Calendar")
        val work = LauncherApp(personal.key.copy(userSerial = 11), "Calendar", badgedLabel = "Calendar (Work)")
        val hidden = LauncherApp(AppKey("fixture.hidden", "Main", 11), "Hidden work")
        val other = LauncherApp(AppKey("fixture.other", "Main", 22), "Unavailable")
        val tab = DrawerTab(id = "tab:team", title = "Team", keepAppsInMain = true, apps = listOf(work.key))
        store.update { it.addingTab(tab).reorderingTabs(listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID)) }
        val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L), false, setOf(0L, 11L, 22L), emptySet(), 0L))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        val launched = AtomicReference<AppKey?>()
        var resumeCount = 0
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(activity)
                    drawer.groupsStore = store
                    drawer.profileAccessProvider = provider
                    drawer.showFrequentApps = false
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.workProfileUserSerial = 11L
                    drawer.onAppClick = { launched.set(it.key); true }
                    drawer.onResumeWorkApps = { resumeCount++ }
                    drawer.submitApps(listOf(personal, work, hidden, other), setOf(hidden.key))
                    drawer.open(showKeyboard = false)
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(drawer) }
                fun keys(): Set<AppKey> {
                    var result = emptySet<AppKey>()
                    onDrawer { result = it.visibleApps.map { app -> app.key }.toSet() }
                    return result
                }
                fun visibleTabs(view: DrawerView): List<TextView> {
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    return (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>().filter { it.isShown }
                }
                assertTrue(until {
                    var eligible = emptySet<Long>()
                    onDrawer { eligible = it.eligibleProfileSerials }
                    eligible == setOf(0L, 11L)
                })
                for (placement in DrawerTabBarPlacement.entries) {
                    for (separate in listOf(false, true)) {
                        onDrawer {
                            it.tabBarPlacement = placement
                            it.workAppsInOwnTab = separate
                            it.selectWorkTab(false)
                        }
                        val expected = if (placement != DrawerTabBarPlacement.NONE && !separate) {
                            setOf(personal.key, work.key)
                        } else setOf(personal.key)
                        assertTrue("Incorrect results for $placement, separate=$separate", until {
                            var tabsMatch = false
                            onDrawer {
                                val tabs = visibleTabs(it).map { tabView -> tabView.tag }
                                tabsMatch = if (placement == DrawerTabBarPlacement.NONE) tabs.isEmpty() else
                                    tabs == if (separate) listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID)
                                    else listOf(tab.id, DRAWER_APPS_TAB_ID)
                            }
                            tabsMatch && keys() == expected
                        })
                    }
                }
                onDrawer {
                    it.tabBarPlacement = DrawerTabBarPlacement.TOP
                    it.workAppsInOwnTab = true
                    visibleTabs(it).first { view -> view.tag == tab.id }.performClick()
                }
                assertTrue(until { keys() == setOf(work.key) })
                onDrawer {
                    it.workAppsInOwnTab = false
                    assertTrue(visibleTabs(it).first { view -> view.tag == tab.id }.isSelected)
                }
                assertTrue(until { keys() == setOf(work.key) })
                onDrawer {
                    it.workAppsInOwnTab = true
                    it.selectWorkTab(true)
                }
                assertTrue(until { keys() == setOf(work.key) })
                val saved = Bundle()
                onDrawer {
                    it.saveResultViewport(saved)
                    it.workAppsInOwnTab = false
                    assertFalse(it.workTabActive)
                    it.restoreResults(saved, focusedApp = null)
                    it.selectWorkTab(true)
                    assertFalse(it.workTabActive)
                }
                assertTrue(until { keys() == setOf(personal.key, work.key) })
                var staleTile: View? = null
                var staleHolder: RecyclerView.ViewHolder? = null
                assertTrue(until {
                    onDrawer {
                        val list = it.findViewById<RecyclerView>(R.id.drawer_list)
                        val tile = list.findVisibleDescription(work.accessibilityLabel)
                        val holder = tile?.let(list::findContainingViewHolder)
                        if (tile != null && holder != null && holder.itemView === tile) {
                            holder.setIsRecyclable(false)
                            staleTile = tile
                            staleHolder = holder
                        }
                    }
                    staleHolder != null
                })
                onDrawer {
                    assertTrue(requireNotNull(staleTile).performClick())
                    assertEquals(work.key, launched.get())
                    launched.set(null)
                    val actionEpoch = it.drawerActionEpoch
                    assertTrue(it.isDrawerActionCurrent(work, actionEpoch))
                    it.workAppsInOwnTab = true
                    assertFalse(it.isDrawerActionCurrent(work, actionEpoch))
                    assertTrue(requireNotNull(staleTile).performClick())
                    assertEquals(null, launched.get())
                }
                assertTrue(until { keys() == setOf(personal.key) })
                onDrawer {
                    it.workAppsInOwnTab = false
                    it.findViewById<EditText>(R.id.drawer_search).setText("Hidden work")
                }
                assertTrue(until { keys() == setOf(hidden.key) })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("") }
                assertTrue(until { keys() == setOf(personal.key, work.key) })
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L, 22L), setOf(11L), 0L))
                onDrawer {
                    val actionEpoch = it.drawerActionEpoch
                    it.profileAccessProvider = provider
                    assertFalse(it.isDrawerActionCurrent(work, actionEpoch))
                    assertTrue(requireNotNull(staleTile).performClick())
                    assertEquals(null, launched.get())
                }
                assertTrue(until {
                    var paused = false
                    onDrawer { paused = it.workAppsPaused && it.findViewById<View>(R.id.drawer_work_paused).isShown }
                    paused && keys() == setOf(personal.key)
                })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Hidden work") }
                assertTrue(until { keys().isEmpty() })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("") }
                assertTrue(until { keys() == setOf(personal.key) })
                onDrawer {
                    val banner = it.findViewById<View>(R.id.drawer_work_paused)
                    assertEquals(context.getString(R.string.drawer_work_paused), banner.findViewById<TextView>(R.id.drawer_work_paused_text).text.toString())
                    assertTrue(banner.findViewById<View>(R.id.drawer_work_resume).performClick())
                }
                assertEquals(1, resumeCount)
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L, 22L), emptySet(), 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until {
                    var locked = false
                    onDrawer {
                        val banner = it.findViewById<View>(R.id.drawer_work_paused)
                        locked = banner.isShown && !it.workAppsPaused &&
                            banner.findViewById<TextView>(R.id.drawer_work_paused_text).text.toString() == context.getString(R.string.drawer_work_locked) &&
                            banner.findViewById<TextView>(R.id.drawer_work_resume).let { button ->
                                button.isShown && button.text.toString() == context.getString(R.string.drawer_work_open_security_settings) &&
                                    button.contentDescription == button.text
                            }
                    }
                    locked && keys() == setOf(personal.key)
                })
                access.set(DrawerProfileAccess(setOf(0L, 11L), false, setOf(0L, 11L, 22L), emptySet(), 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { keys() == setOf(personal.key, work.key) })
                onDrawer { requireNotNull(staleHolder).setIsRecyclable(true) }
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L), emptySet(), 0L))
                onDrawer {
                    it.profileAccessProvider = provider
                    it.workProfileUserSerial = null
                    it.selectWorkTab(true)
                    assertFalse(it.workTabActive)
                }
                assertTrue(until { keys() == setOf(personal.key) })
                for (placement in DrawerTabBarPlacement.entries) {
                    for (separate in listOf(false, true)) {
                        onDrawer {
                            it.tabBarPlacement = placement
                            it.workAppsInOwnTab = separate
                        }
                        assertTrue("Incorrect tabs or results without a work profile for $placement, separate=$separate", until {
                            var tabsMatch = false
                            onDrawer {
                                val tabs = visibleTabs(it).map { tabView -> tabView.tag }
                                tabsMatch = DRAWER_WORK_TAB_ID !in tabs &&
                                    (placement == DrawerTabBarPlacement.NONE || tab.id in tabs)
                            }
                            tabsMatch && keys() == setOf(personal.key)
                        })
                    }
                }
                assertEquals(listOf(work.key), store.state.value.tabs.single().apps)
                assertEquals(listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID), store.state.value.orderedTabIds)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun exclusiveContentRemainsReachableAcrossModesPlacementChangesAndRestart() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = File(context.cacheDir, "drawer-exclusive-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val file = File(directory, "groups.json")
        val store = DrawerGroupsStore(file)
        val direct = LauncherApp(AppKey("fixture.direct", "Main", 0), "Alpha")
        val member = LauncherApp(AppKey("fixture.member", "Main", 0), "Beta")
        val kept = LauncherApp(AppKey("fixture.kept", "Main", 0), "Gamma")
        val nested = LauncherApp(AppKey("fixture.nested", "Main", 0), "Nested member")
        val hidden = LauncherApp(AppKey("fixture.hidden", "Main", 0), "Hidden")
        val work = LauncherApp(AppKey("fixture.work", "Main", 11), "Work item")
        val privateApp = LauncherApp(AppKey("fixture.private", "Main", 22), "Private item")
        val child = DrawerFolder(id = "child", title = "Nested", includedApps = listOf(nested.key))
        val root = DrawerFolder(id = "root", title = "Café Folder", includedApps = listOf(member.key, hidden.key, work.key, privateApp.key), folderIds = listOf(child.id))
        val keptFolder = DrawerFolder(id = "kept", title = "Kept", keepAppsInMain = true, includedApps = listOf(kept.key))
        val tab = DrawerTab(id = "exclusive", title = "Exclusive", apps = listOf(direct.key, kept.key), folderIds = listOf(root.id, keptFolder.id))
        val shared = DrawerTab(id = "shared", title = "Shared", apps = listOf(direct.key), folderIds = listOf(root.id))
        store.update { it.addingFolder(child).addingFolder(root).addingFolder(keptFolder).addingTab(tab).addingTab(shared) }
        val fillers = (0..80).map { LauncherApp(AppKey("fixture.fill.$it", "Main", 0), "Z filler %03d".format(it)) }
        val apps = listOf(direct, member, kept, nested, hidden, work, privateApp) + fillers
        val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L, 22L), true, personalSerial = 0L))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        val launched = AtomicReference<AppKey?>()
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun attach(groups: DrawerGroupsStore, mode: DrawerLayoutMode = DrawerLayoutMode.GRID): DrawerView {
                    lateinit var result: DrawerView
                    scenario.onActivity { activity ->
                        result = DrawerView(activity).apply {
                            groupsStore = groups
                            profileAccessProvider = provider
                            workAppsInOwnTab = false
                            showFrequentApps = false
                            layoutDirection = View.LAYOUT_DIRECTION_RTL
                        }
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            result, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        result.workProfileUserSerial = 11L
                        result.layoutMode = mode
                        result.submitApps(apps, setOf(hidden.key))
                        result.onAppClick = { launched.set(it.key); true }
                        result.open(showKeyboard = false)
                        drawer = result
                    }
                    return result
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                fun has(view: DrawerView, id: DrawerIdentity): Boolean {
                    val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                    return if (pager.isShown) pager.positionOf(id) >= 0
                    else (view.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter).currentList.any { it.identity == id }
                }
                fun matches(check: (DrawerView) -> Boolean): Boolean {
                    var result = false
                    onDrawer { result = check(it) }
                    return result
                }
                val directId = DrawerIdentity.App(direct.key)
                val keptId = DrawerIdentity.App(kept.key)
                val rootId = DrawerIdentity.Folder(root.id)
                val keptFolderId = DrawerIdentity.Folder(keptFolder.id)
                val childId = DrawerIdentity.Folder(child.id)
                val personalIds = listOf(directId, keptId, rootId, keptFolderId, childId)
                attach(store)
                onDrawer { assertEquals(DrawerTabBarPlacement.NONE, it.tabBarPlacement) }
                for (mode in DrawerLayoutMode.entries) {
                    onDrawer { it.layoutMode = mode }
                    assertTrue("Exclusive content missing in $mode", until { matches { view ->
                        personalIds.all { has(view, it) } &&
                            !has(view, DrawerIdentity.App(member.key)) &&
                            !has(view, DrawerIdentity.App(hidden.key)) &&
                            !has(view, DrawerIdentity.App(work.key)) &&
                            !has(view, DrawerIdentity.App(privateApp.key))
                    } })
                }
                onDrawer { it.layoutMode = DrawerLayoutMode.GRID }
                assertTrue(until { matches { it.findVisibleDescription(direct.accessibilityLabel) != null } })
                onDrawer {
                    assertTrue(requireNotNull(it.findVisibleDescription(direct.accessibilityLabel)).performClick())
                    assertEquals(direct.key, launched.getAndSet(null))
                }
                val folderDescription = context.getString(R.string.drawer_folder_accessibility, root.title)
                assertTrue(until { matches { it.findVisibleDescription(folderDescription) != null } })
                onDrawer { assertTrue(requireNotNull(it.findVisibleDescription(folderDescription)).performClick()) }
                fun windowHas(text: String): Boolean =
                    instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.any { it.isVisibleToUser } == true
                assertTrue(until { windowHas(member.label) })
                assertFalse(windowHas(hidden.label))
                assertFalse(windowHas(work.label))
                assertFalse(windowHas(privateApp.label))
                val folderSaved = Bundle()
                onDrawer {
                    it.saveResultViewport(folderSaved)
                    (it.parent as ViewGroup).removeView(it)
                }
                attach(store)
                onDrawer { it.restoreResults(folderSaved, focusedApp = null) }
                assertTrue(until { windowHas(member.label) })
                assertFalse(windowHas(work.label))
                assertFalse(windowHas(privateApp.label))
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("  CAFE folder ") }
                assertTrue(until { matches { has(it, rootId) } })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Hidden") }
                assertTrue(until { matches { has(it, DrawerIdentity.App(hidden.key)) } })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Work item") }
                assertTrue(until { matches { it.visibleApps.isEmpty() } })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("") }
                assertTrue(until { matches { personalIds.all { id -> has(it, id) } } })

                onDrawer { assertTrue(it.findViewWithTag<View>("drawer:profile-switch").performClick()) }
                assertTrue(until { matches { it.workTabActive && has(it, DrawerIdentity.App(work.key)) && !has(it, DrawerIdentity.App(privateApp.key)) } })
                access.set(DrawerProfileAccess(setOf(0L, 22L), false, setOf(0L, 11L, 22L), setOf(11L), 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { matches { it.workAppsPaused && it.visibleApps.isEmpty() && it.findViewById<View>(R.id.drawer_work_paused).isShown } })
                access.set(DrawerProfileAccess(setOf(0L, 22L), false, setOf(0L, 11L, 22L), emptySet(), 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { matches { !it.workAppsPaused && it.visibleApps.isEmpty() && it.findViewById<View>(R.id.drawer_work_paused).isShown } })
                access.set(DrawerProfileAccess(setOf(0L, 11L, 22L), true, personalSerial = 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { matches { it.findVisibleDescription(work.accessibilityLabel) != null } })
                onDrawer {
                    val staleTile = requireNotNull(it.findVisibleDescription(work.accessibilityLabel))
                    assertTrue(it.findViewWithTag<View>("drawer:profile-switch").performClick())
                    assertTrue(staleTile.performClick())
                    assertEquals(null, launched.get())
                }

                onDrawer { it.tabBarPlacement = DrawerTabBarPlacement.TOP }
                assertTrue(until { matches { !has(it, directId) && !has(it, rootId) } })
                onDrawer { view ->
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == tab.id }.performClick())
                }
                assertTrue(until { matches { has(it, directId) && has(it, rootId) } })
                val customTabSaved = Bundle()
                onDrawer {
                    it.saveResultViewport(customTabSaved)
                    it.tabBarPlacement = DrawerTabBarPlacement.NONE
                    it.restoreResults(customTabSaved, focusedApp = null)
                }
                assertTrue(until { matches { personalIds.all { id -> has(it, id) } && !has(it, DrawerIdentity.App(work.key)) } })
                onDrawer { it.tabBarPlacement = DrawerTabBarPlacement.TOP }
                assertTrue(until { matches { !has(it, directId) && !has(it, rootId) } })
                onDrawer { it.tabBarPlacement = DrawerTabBarPlacement.BOTTOM }
                assertTrue(until { matches { !has(it, directId) && !has(it, rootId) } })
                onDrawer {
                    it.tabBarPlacement = DrawerTabBarPlacement.NONE
                    it.layoutMode = DrawerLayoutMode.PAGED
                }
                assertTrue(until { matches { personalIds.all { id -> has(it, id) } } })
                onDrawer {
                    val pager = it.findViewById<DrawerPager>(R.id.drawer_pager)
                    pager.scrollToApp(pager.positionOf(fillers.last().key))
                }
                assertTrue(until { matches {
                    val pager = it.findViewById<DrawerPager>(R.id.drawer_pager)
                    val position = pager.viewportAppPosition()
                    position > 0 && pager.identityAt(position) == DrawerIdentity.App(fillers.last().key)
                } })
                val saved = Bundle()
                onDrawer {
                    it.saveResultViewport(saved)
                    (it.parent as ViewGroup).removeView(it)
                }
                val reopenedFile = File(directory, "reopened.json")
                file.copyTo(reopenedFile)
                val reopened = DrawerGroupsStore(reopenedFile)
                val replacement = attach(reopened, DrawerLayoutMode.PAGED)
                onDrawer { it.restoreResults(saved, focusedApp = null) }
                assertTrue(until { matches {
                    val pager = it.findViewById<DrawerPager>(R.id.drawer_pager)
                    it === replacement && personalIds.all { id -> has(it, id) } &&
                        pager.identityAt(pager.viewportAppPosition()) == DrawerIdentity.App(fillers.last().key)
                } })
                assertEquals(listOf(direct.key, kept.key), reopened.state.value.tabs.first { it.id == tab.id }.apps)
                assertEquals(listOf(member.key, hidden.key, work.key, privateApp.key), reopened.state.value.folders.first { it.id == root.id }.includedApps)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun View.findVisibleDescription(description: String): View? {
        if (isShown && contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) {
            getChildAt(index).findVisibleDescription(description)?.let { return it }
        }
        return null
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
