package dev.vladon.vesna.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.SystemClock
import android.os.UserHandle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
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
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.data.legacyProfileAvailable
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.FeedPreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyProfileSafetyTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext

    @Test
    fun drawerRenamePreservesOtherProfileMarkerAndPublisher() {
        val app = LauncherApp(AppKey("fixture.other", "Main", 11L), "Calendar", badgedLabel = "Calendar (Work)")
        val other = app.inOtherProfile(target)
        val renamed = other.withDrawerLabel(target, "Schedule")
        val visible = target.getString(R.string.drawer_other_profile_app_label, "Schedule")
        assertEquals(visible, renamed.label)
        assertEquals(visible, renamed.accessibilityLabel)
        assertEquals("Calendar", renamed.publisherLabel)
        assertEquals(other, other.withDrawerLabel(target, null))
        val badged = app.withDrawerLabel(target, "Schedule")
        assertEquals("Schedule", badged.label)
        assertEquals("Schedule, Calendar (Work)", badged.accessibilityLabel)
        assertEquals("Calendar", badged.publisherLabel)
    }

    @Test
    fun otherProfileDrawerRechecksEveryActionAndPreservesSavedMembership() {
        val directory = File(target.cacheDir, "legacy-profile-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val names = ConcurrentHashMap.newKeySet<String>()
        val inventory = FakeInventory()
        val personal = LauncherApp(AppKey("fixture.personal", "Main", 10L), "Personal")
        val other = LauncherApp(
            AppKey("fixture.other", "Main", 11L), "Calendar", badgedLabel = "Calendar (Work)",
        ).inOtherProfile(target)
        val neutral = target.getString(R.string.drawer_other_profile_app_label, "Calendar")
        assertEquals(neutral, other.label)
        assertEquals(neutral, other.accessibilityLabel)
        val file = File(directory, "groups.json")
        val store = DrawerGroupsStore(file)
        val folder = DrawerFolder(
            id = "folder:legacy", title = "Saved", keepAppsInMain = true,
            includedApps = listOf(personal.key, other.key),
        )
        val tab = DrawerTab(id = "tab:legacy", title = "Saved tab", apps = listOf(other.key), keepAppsInMain = true)
        store.update { it.copy(folders = it.folders + folder).addingTab(tab) }
        val originalBytes = file.readBytes()
        val launched = AtomicReference<AppKey?>()
        val usageName = "legacy-${UUID.randomUUID()}-feed_cards"
        names.add(usageName)
        val usage = FeedCards(target.getSharedPreferences(usageName, Context.MODE_PRIVATE))
        usage.recordLaunch(other.key)
        val savedUsage = usage.usageSnapshot()
        val secondary = UserHandle.getUserHandleForUid(2_000_000_000)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                val provider: (Set<Long>) -> DrawerProfileAccess = { inventory.snapshot() }
                scenario.onActivity { activity ->
                    val context = IsolatedContext(activity, directory, names, usageName.removeSuffix("-feed_cards"))
                    drawer = DrawerView(context).apply {
                        groupsStore = store
                        profileLifecycle = DrawerProfileLifecycle { _, _ -> 11L }
                        profileAccessProvider = provider
                        tabBarPlacement = DrawerTabBarPlacement.TOP
                        workAppsInOwnTab = true
                        onAppClick = { launched.set(it.key); true }
                    }
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(listOf(personal, other))
                    drawer.open(showKeyboard = false)
                }
                fun state(predicate: (DrawerView) -> Boolean): Boolean {
                    var result = false
                    scenario.onActivity { result = predicate(drawer) }
                    return result
                }
                fun otherIsVisible() = state { view ->
                    view.visibleApps.any { it.key == other.key } &&
                        view.findViewById<RecyclerView>(R.id.drawer_list).visibleDescription(neutral) != null
                }
                fun otherIsMasked() = state { view ->
                    view.visibleApps.none { it.key == other.key } && 11L !in view.eligibleProfileSerials &&
                        10L in view.eligibleProfileSerials
                }
                assertTrue(until { otherIsVisible() })
                scenario.onActivity {
                    assertNull(drawer.workProfileUserSerial)
                    assertFalse(drawer.findViewById<View>(R.id.drawer_tab_work).isShown)
                    assertFalse(drawer.findViewById<View>(R.id.drawer_work_resume).isShown)
                    assertFalse(drawer.findViewById<View>(R.id.drawer_turn_off_work).isShown)
                    assertEquals(neutral, drawer.findViewById<LinearLayout>(R.id.drawer_predictions)
                        .getChildAt(0).contentDescription.toString())
                }

                val unavailable = listOf(
                    Status(running = false), Status(unlocked = false), Status(quiet = true), Status(associated = false),
                )
                for (status in unavailable) {
                    scenario.onActivity {
                        val tile = requireNotNull(drawer.findViewById<RecyclerView>(R.id.drawer_list).visibleDescription(neutral))
                        val epoch = drawer.drawerActionEpoch
                        assertTrue(drawer.isDrawerActionCurrent(other, epoch))
                        val predictions = requireNotNull(drawer.findViewById<LinearLayout>(R.id.drawer_predictions))
                        inventory.status.set(status)
                        assertFalse("Actions must recheck access before the next refresh", drawer.isDrawerActionCurrent(other, epoch))
                        tile.performClick()
                        assertNull(launched.get())
                        drawer.profileAccessProvider = provider
                        assertNull(drawer.visibleDescription(neutral))
                        assertEquals(0, predictions.childCount)
                    }
                    assertTrue("Unavailable state $status remained visible", until { otherIsMasked() })
                    assertEquals(savedUsage, usage.usageSnapshot())
                    assertTrue(originalBytes.contentEquals(file.readBytes()))
                    inventory.status.set(Status())
                    scenario.onActivity { drawer.profileAccessProvider = provider }
                    assertTrue("Available profile did not return after $status", until { otherIsVisible() })
                }

                scenario.onActivity {
                    val old = requireNotNull(drawer.findViewById<RecyclerView>(R.id.drawer_list).visibleDescription(neutral))
                    val predictions = requireNotNull(drawer.findViewById<LinearLayout>(R.id.drawer_predictions))
                    drawer.profileReceiver.onReceive(drawer.context,
                        Intent(Intent.ACTION_PROFILE_INACCESSIBLE).putExtra(Intent.EXTRA_USER, secondary))
                    assertNull(drawer.visibleDescription(neutral))
                    assertEquals(0, predictions.childCount)
                    old.performClick()
                    assertNull(launched.get())
                }
                assertTrue(until { otherIsMasked() })
                inventory.status.set(Status(unlocked = false))
                scenario.onActivity {
                    drawer.profileReceiver.onReceive(drawer.context,
                        Intent(Intent.ACTION_PROFILE_ACCESSIBLE).putExtra(Intent.EXTRA_USER, secondary))
                }
                assertTrue(until { otherIsMasked() })
                inventory.status.set(Status())
                scenario.onActivity { drawer.refreshProfileAccess() }
                assertTrue(until { otherIsVisible() })
                scenario.onActivity {
                    assertNull(drawer.workProfileUserSerial)
                    assertFalse(drawer.findViewById<View>(R.id.drawer_work_resume).isShown)
                    assertFalse(drawer.findViewById<View>(R.id.drawer_turn_off_work).isShown)
                }
            }
            assertTrue(originalBytes.contentEquals(file.readBytes()))
            val reopened = File(directory, "reopened.json")
            file.copyTo(reopened)
            val saved = DrawerGroupsStore(reopened).state.value
            assertEquals(listOf(personal.key, other.key), saved.folders.single { it.id == folder.id }.includedApps)
            assertEquals(listOf(other.key), saved.tabs.single { it.id == tab.id }.apps)
            assertEquals(savedUsage, usage.usageSnapshot())
        } finally {
            names.forEach { target.deleteSharedPreferences(it) }
            directory.deleteRecursively()
        }
    }

    @Test
    fun modernDrawerShowsManagedWorkButNotUnknownCloneOrPrivateApps() {
        val directory = File(target.cacheDir, "modern-profile-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val names = ConcurrentHashMap.newKeySet<String>()
        val personal = LauncherApp(AppKey("fixture.personal", "Main", 10L), "Personal")
        val managed = LauncherApp(AppKey("fixture.managed", "Main", 40L), "Managed")
        val excluded = listOf(
            LauncherApp(AppKey("fixture.clone", "Main", 1L), "Clone"),
            LauncherApp(AppKey("fixture.unknown", "Main", 2L), "Unknown"),
            LauncherApp(AppKey("fixture.private", "Main", 3L), "Private"),
        )
        val access = DrawerProfileAccess(
            availableSerials = setOf(10L, 40L), complete = false,
            reportedSerials = setOf(10L, 40L), personalSerial = 10L, inventoryComplete = true,
            workSerial = 40L, nonWorkSerials = setOf(1L, 3L), unidentifiedSerials = setOf(2L),
        )
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(IsolatedContext(activity, directory, names, "modern-${UUID.randomUUID()}")).apply {
                        groupsStore = DrawerGroupsStore(File(directory, "groups.json"))
                        profileAccessProvider = { access }
                        tabBarPlacement = DrawerTabBarPlacement.TOP
                        workAppsInOwnTab = true
                    }
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(listOf(personal, managed) + excluded)
                    drawer.open(showKeyboard = false)
                }
                fun state(predicate: (DrawerView) -> Boolean): Boolean {
                    var result = false
                    scenario.onActivity { result = predicate(drawer) }
                    return result
                }
                assertTrue(until { state { it.workProfileUserSerial == 40L && it.visibleApps.map { app -> app.key } == listOf(personal.key) } })
                scenario.onActivity {
                    assertTrue(drawer.findViewById<View>(R.id.drawer_tab_work).isShown)
                    drawer.selectWorkTab(true)
                }
                assertTrue(until { state { it.visibleApps.map { app -> app.key } == listOf(managed.key) } })
                scenario.onActivity {
                    excluded.forEach { app ->
                        assertNull(drawer.visibleDescription(app.accessibilityLabel))
                        assertFalse(drawer.isProfileCurrent(app.key.userSerial))
                    }
                }
            }
        } finally {
            names.forEach { target.deleteSharedPreferences(it) }
            directory.deleteRecursively()
        }
    }

    @Test
    fun maskingHomeDockAndFolderCoversKeepsOccupiedSlotsAndRejectsStaleTiles() {
        instrumentation.runOnMainSync {
            val personal = LauncherApp(AppKey("fixture.personal", "Main", 10L), "Personal")
            val other = LauncherApp(AppKey("fixture.other", "Main", 11L), "Calendar").inOtherProfile(target)
            val folder = Folder(id = 30L, title = "Saved", cellIndex = 5, swipeToOpen = true, firstMemberId = 31L)
            val members = mapOf(folder.id to listOf(FolderPin(31L, other), FolderPin(32L, personal)))
            val otherCell = CellContent.App(other, pinId = 21L)
            val personalCell = CellContent.App(personal, pinId = 22L)
            val cells = mapOf(0 to personalCell, 3 to otherCell, 5 to CellContent.FolderCell(folder, 2))
            val launches = mutableListOf<AppKey>()
            val workspace = WorkspaceView(target).apply {
                onAppClick = { launches.add(it.key) }
                setVisibleProfiles(setOf(10L, 11L))
                bind(GridCanvas.DEFAULT, cells, folderContents = members)
            }
            val dock = DockView(target).apply {
                onAppClick = { launches.add(it.key) }
                setVisibleProfiles(setOf(10L, 11L))
                bind(listOf(DockEntry.App(DockPin(21L, other)), DockEntry.App(DockPin(22L, personal)), DockEntry.Folder(folder)), members)
            }
            val oldWorkspaceTile = requireNotNull(workspace.findChildForCell(3))
            val oldDockTile = requireNotNull(dock.childAtPin(0))
            assertTrue(requireNotNull(workspace.findChildForCell(5)).contentDescription.toString().contains(other.accessibilityLabel))
            assertTrue(requireNotNull(dock.childAtPin(2)).contentDescription.toString().contains(other.accessibilityLabel))
            assertTrue(oldWorkspaceTile.performClick())
            assertTrue(oldDockTile.performClick())
            assertEquals(listOf(other.key, other.key), launches)
            launches.clear()

            workspace.setVisibleProfiles(setOf(10L))
            dock.setVisibleProfiles(setOf(10L))
            assertEquals(otherCell, workspace.contentAt(3))
            assertEquals(personalCell, workspace.contentAt(0))
            assertEquals(View.INVISIBLE, oldWorkspaceTile.visibility)
            assertFalse(oldWorkspaceTile.isEnabled)
            assertFalse(oldWorkspaceTile.contentDescription.toString().contains(other.accessibilityLabel))
            assertFalse(oldWorkspaceTile.performClick())
            assertFalse(oldDockTile.isEnabled)
            assertFalse(oldDockTile.contentDescription.toString().contains(other.accessibilityLabel))
            assertFalse(oldDockTile.performClick())
            assertEquals(0, dock.pinIndexAt(0))
            assertEquals(1, dock.pinIndexAt(1))
            assertFalse(requireNotNull(dock.childAtPin(0)).isClickable)
            val unavailable = target.getString(R.string.folder_action_unavailable)
            for (cover in listOf(requireNotNull(workspace.findChildForCell(5)), requireNotNull(dock.childAtPin(2)))) {
                assertTrue(cover.contentDescription.toString().contains(unavailable))
                assertFalse(cover.contentDescription.toString().contains(other.accessibilityLabel))
            }
            assertTrue(launches.isEmpty())

            workspace.setVisibleProfiles(setOf(10L, 11L))
            dock.setVisibleProfiles(setOf(10L, 11L))
            assertEquals(otherCell, workspace.contentAt(3))
            assertTrue(requireNotNull(workspace.findChildForCell(5)).contentDescription.toString().contains(other.accessibilityLabel))
            assertTrue(requireNotNull(dock.childAtPin(2)).contentDescription.toString().contains(other.accessibilityLabel))
            assertTrue(requireNotNull(workspace.findChildForCell(3)).performClick())
            assertTrue(requireNotNull(dock.childAtPin(0)).performClick())
            assertEquals(listOf(other.key, other.key), launches)
        }
    }

    @Test
    fun feedMasksSuggestionsAndSavedActionsWithoutDeletingThem() {
        val directory = File(target.cacheDir, "legacy-feed-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val names = ConcurrentHashMap.newKeySet<String>()
        val personal = LauncherApp(AppKey("fixture.personal", "Main", 10L), "Personal")
        val other = LauncherApp(AppKey("fixture.other", "Main", 11L), "Calendar").inOtherProfile(target)
        val cards = listOf(FeedCard("Saved", actions = listOf(other.key), featured = personal.key))
        val launches = mutableListOf<AppKey>()
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val context = IsolatedContext(activity, directory, names, "feed-${UUID.randomUUID()}")
                    FeedPreferences(context).apply { showFrequentApps = true; showFrequentShortcuts = false }
                    val store = FeedCards(context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE))
                    store.save(cards)
                    store.recordLaunch(other.key)
                    val usage = store.usageSnapshot()
                    val feed = FeedView(context, store, { launches.add(it.key) }, {}, {})
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    val apps = listOf(personal, other)
                    feed.submitApps(apps, emptySet(), setOf(10L, 11L))
                    val stale = feed.appButtons(other.label)
                    assertTrue("Both the suggestion and saved action should be visible", stale.size >= 2)
                    assertTrue(stale.all { it.contentDescription.toString() == other.accessibilityLabel })
                    feed.submitApps(apps, emptySet(), setOf(10L))
                    assertTrue(feed.appButtons(other.label).isEmpty())
                    stale.forEach { it.performClick() }
                    assertTrue(launches.isEmpty())
                    assertEquals(cards, store.load())
                    assertEquals(usage, store.usageSnapshot())
                    feed.submitApps(apps, emptySet(), setOf(10L, 11L))
                    val restored = feed.appButtons(other.label)
                    assertTrue(restored.size >= 2)
                    assertTrue(restored.first().performClick())
                    assertEquals(listOf(other.key), launches)
                    assertEquals(cards, store.load())
                }
            }
        } finally {
            names.forEach { target.deleteSharedPreferences(it) }
            directory.deleteRecursively()
        }
    }

    private data class Status(
        val associated: Boolean = true,
        val running: Boolean = true,
        val unlocked: Boolean = true,
        val quiet: Boolean = false,
    )

    private class FakeInventory {
        val status = AtomicReference(Status())

        fun snapshot(): DrawerProfileAccess {
            val current = status.get()
            val usable = current.associated && legacyProfileAvailable(current.quiet, current.running, current.unlocked)
            return DrawerProfileAccess(
                availableSerials = if (usable) setOf(10L, 11L) else setOf(10L),
                complete = false,
                reportedSerials = setOf(10L),
                personalSerial = 10L,
                inventoryComplete = true,
                unidentifiedSerials = if (current.associated) setOf(11L) else emptySet(),
                legacyOtherSerials = if (usable) setOf(11L) else emptySet(),
            )
        }
    }

    private class IsolatedContext(
        base: Context,
        private val directory: File,
        private val names: MutableSet<String>,
        private val prefix: String,
    ) : ContextWrapper(base) {
        private var inflater: LayoutInflater? = null

        override fun getNoBackupFilesDir(): File = directory
        override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
            inflater ?: LayoutInflater.from(baseContext).cloneInContext(this).also { inflater = it }
        } else super.getSystemService(name)

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val isolated = "$prefix-$name"
            names.add(isolated)
            return baseContext.getSharedPreferences(isolated, mode)
        }

        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? = null
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? = null
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?): Intent? = null
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?, flags: Int): Intent? = null
        override fun unregisterReceiver(receiver: BroadcastReceiver) = Unit
    }

    private fun View.visibleDescription(description: String): View? {
        if (isShown && contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) {
            getChildAt(index).visibleDescription(description)?.let { return it }
        }
        return null
    }

    private fun View.appButtons(label: String): List<TextView> = walk().filterIsInstance<TextView>()
        .filter { it.text.toString() == label && it.isClickable }.toList()

    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        val group = this@walk as? ViewGroup ?: return@sequence
        for (index in 0 until group.childCount) yieldAll(group.getChildAt(index).walk())
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
