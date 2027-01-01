package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.LauncherSearchMode
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NestedDrawerSearchTest {
    @Test
    fun immersiveNestedSearchUsesReachablePathsAndEligibleMembers() = checkNestedSearch(LauncherSearchMode.IMMERSIVE)

    @Test
    fun windowNestedSearchUsesReachablePathsAndEligibleMembers() = checkNestedSearch(LauncherSearchMode.WINDOW)

    private fun checkNestedSearch(mode: LauncherSearchMode) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val token = UUID.randomUUID().toString()
        val directory = File(context.cacheDir, "nested-search-$token")
        check(directory.mkdirs())
        val names = mutableSetOf<String>()
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val personal = LauncherApp(AppKey("fixture.search.personal", "Main", 0), "Visible nested app")
        val work = LauncherApp(AppKey("fixture.search.work", "Main", 11), "Work nested app", badgedLabel = "Work nested app (Work)")
        val hidden = LauncherApp(AppKey("fixture.search.hidden", "Main", 0), "Hidden nested app")
        val marker = LauncherApp(AppKey("fixture.search.marker", "Main", 0), "Left parent marker")
        val shared = DrawerFolder(id = "search:shared", title = "Buried vault", includedApps = listOf(personal.key, work.key, hidden.key))
        val left = DrawerFolder(id = "search:left", title = "Left branch", includedApps = listOf(marker.key), folderIds = listOf(shared.id))
        val right = DrawerFolder(id = "search:right", title = "Right branch", folderIds = listOf(shared.id))
        val root = DrawerFolder(id = "search:root", title = "Root branch", folderIds = listOf(left.id, right.id))
        val tab = DrawerTab(id = "search:tab", title = "Nested search", folderIds = listOf(root.id))
        store.update { it.addingFolder(shared).addingFolder(left).addingFolder(right).addingFolder(root).addingTab(tab) }
        val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        val launches = mutableListOf<AppKey>()
        val description = context.getString(R.string.drawer_folder_accessibility, shared.title)
        var drawer: DrawerView? = null
        lateinit var preferences: LauncherSearchPreferences
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                fun node(description: String): AccessibilityNodeInfo? {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    return automation.rootInActiveWindow?.findVisibleNode { it.contentDescription?.toString() == description }
                }
                fun folderEntries(): List<DrawerEntry.Folder> {
                    var result = emptyList<DrawerEntry.Folder>()
                    onDrawer { view ->
                        result = (view.findViewById<RecyclerView>(R.id.drawer_list).adapter as DrawerAppsAdapter)
                            .currentList.filterIsInstance<DrawerEntry.Folder>()
                    }
                    return result
                }
                fun openResult() {
                    assertTrue(until {
                        var tile: View? = null
                        onDrawer { tile = it.findVisibleView(description) }
                        tile != null
                    })
                    onDrawer { assertTrue(requireNotNull(it.findVisibleView(description)).performClick()) }
                    assertTrue(until { node(personal.accessibilityLabel) != null })
                }
                scenario.onActivity { activity ->
                    val isolated = object : ContextWrapper(activity) {
                        private var inflater: LayoutInflater? = null
                        override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
                            inflater ?: LayoutInflater.from(activity).cloneInContext(this).also { inflater = it }
                        } else super.getSystemService(name)
                        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                            val fixture = "nested-search-$token-$name"
                            names.add(fixture)
                            return context.getSharedPreferences(fixture, mode)
                        }
                    }
                    preferences = LauncherSearchPreferences(isolated).apply {
                        this.mode = mode
                        foldersEnabled = true
                        shortcutsEnabled = false
                        limitAppsToOneRow = false
                        microresultsEnabled = false
                    }
                    drawer = DrawerView(isolated).apply {
                        groupsStore = store
                        profileAccessProvider = provider
                        tabBarPlacement = DrawerTabBarPlacement.TOP
                        onAppClick = { launches.add(it.key); true }
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        workProfileUserSerial = 11
                        submitApps(listOf(personal, work, hidden, marker), setOf(hidden.key))
                        open(showKeyboard = false)
                    }
                }
                assertTrue(until {
                    var found = false
                    onDrawer { view ->
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        found = (0 until bar.childCount).any { bar.getChildAt(it).tag == tab.id && bar.getChildAt(it).isShown }
                    }
                    found
                })
                onDrawer { view ->
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == tab.id }.performClick())
                    view.openSearch()
                    view.findViewById<EditText>(R.id.drawer_search).setText("buried vault")
                }
                assertTrue(until { folderEntries().size == 1 })
                assertEquals(listOf(root.id, left.id, shared.id), folderEntries().single().path)
                assertEquals(listOf(personal, work), folderEntries().single().members)
                onDrawer { view -> preferences.foldersEnabled = false; view.refreshSurfaceStyle() }
                assertTrue(until { folderEntries().isEmpty() })
                onDrawer { view -> preferences.foldersEnabled = true; view.refreshSurfaceStyle() }
                assertTrue(until { folderEntries().size == 1 })
                openResult()
                assertTrue(until { node(work.accessibilityLabel) != null })
                assertNull(node(hidden.accessibilityLabel))
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("Back from a nested search result must return to its actual parent", until {
                    node(marker.accessibilityLabel) != null && node(description) != null
                })
                assertTrue(requireNotNull(node(description)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { node(work.accessibilityLabel) != null })
                val stale = requireNotNull(node(work.accessibilityLabel))
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
                onDrawer { it.profileAccessProvider = provider }
                stale.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertTrue(launches.isEmpty())
                assertTrue(until { node(personal.accessibilityLabel) != null && node(work.accessibilityLabel) == null })
                assertNull(node(hidden.accessibilityLabel))
                assertEquals(shared.includedApps, store.state.value.folders.single { it.id == shared.id }.includedApps)
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { node(work.accessibilityLabel) != null })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("Work nested app") }
                assertTrue(until {
                    var keys = emptyList<AppKey>()
                    onDrawer { keys = it.visibleApps.map { app -> app.key } }
                    keys == listOf(work.key)
                })
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("buried vault") }
                assertTrue(until { folderEntries().singleOrNull()?.path == listOf(root.id, left.id, shared.id) })
                lateinit var staleTile: View
                lateinit var staleHolder: RecyclerView.ViewHolder
                assertTrue(until {
                    var found = false
                    onDrawer { found = it.findVisibleView(description) != null }
                    found
                })
                onDrawer { view ->
                    staleTile = requireNotNull(view.findVisibleView(description))
                    val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                    staleHolder = list.getChildViewHolder(staleTile)
                    staleHolder.setIsRecyclable(false)
                    view.findViewById<EditText>(R.id.drawer_search).setText("no matching folder")
                }
                assertTrue(until {
                    var detached = false
                    onDrawer { detached = !staleTile.isAttachedToWindow || !staleTile.isShown }
                    detached
                })
                store.update { groups -> groups.copy(folders = groups.folders.map { if (it.id == left.id) it.copy(enabled = false) else it }) }
                onDrawer { it.findViewById<EditText>(R.id.drawer_search).setText("buried vault") }
                assertTrue(until { folderEntries().singleOrNull()?.path == listOf(root.id, right.id, shared.id) })
                assertEquals(listOf(personal, work), folderEntries().single().members)
                onDrawer { view -> staleTile.performClick(); val state = Bundle(); view.saveResultViewport(state); assertNull("A stale result opened through a different parent", state.getBundle("drawer_open_folder_state")) }
                assertNull(node(personal.accessibilityLabel))
                onDrawer { staleHolder.setIsRecyclable(true) }
                openResult()
                assertTrue(until { node(personal.accessibilityLabel) != null })
                onDrawer { view -> view.close(); (view.parent as ViewGroup).removeView(view) }
            }
        } finally {
            names.forEach { context.deleteSharedPreferences(it) }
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

    private fun DrawerView.findVisibleView(description: String): View? {
        // A disappearing top-level tile can have the same description as the new nested result.
        val list = findViewById<RecyclerView>(R.id.drawer_list)
        if (list.hasPendingAdapterUpdates()) return null
        val entries = (list.adapter as DrawerAppsAdapter).currentList
        for (position in entries.indices) {
            if (entries[position] !is DrawerEntry.Folder) continue
            val tile = list.findViewHolderForAdapterPosition(position)?.itemView ?: continue
            if (tile.isShown && tile.isLaidOut && tile.contentDescription?.toString() == description &&
                tile.getGlobalVisibleRect(android.graphics.Rect())
            ) return tile
        }
        return null
    }

    private fun AccessibilityNodeInfo.findVisibleNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisibleNode(predicate)?.let { return it }
        return null
    }
}
