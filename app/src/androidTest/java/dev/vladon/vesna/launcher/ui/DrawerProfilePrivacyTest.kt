package dev.vladon.vesna.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.view.View
import android.view.ViewGroup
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
import dev.vladon.vesna.launcher.data.DrawerGroupDiscovery
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerProfilePrivacyTest {
    @Test
    fun quietProfileIsHiddenAndItsCachedMembershipReturnsAfterUnlock() {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-privacy-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val personal = LauncherApp(AppKey("fixture.calendar", "Main", 0), "Calendar")
        val work = LauncherApp(personal.key.copy(userSerial = 11), "Calendar", badgedLabel = "Calendar (Work)")
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val category = DrawerSmartCategory.GAMES
        store.update { groups -> groups.copy(folders = groups.folders.map {
            if (it.smartCategory == category) it.copy(enabled = true) else it
        }) }
        store.recordAutoDiscovery(DrawerGroupDiscovery(
            DrawerSmartCategory.entries.associateWith { if (it == category) listOf(personal.key, work.key) else emptyList() },
            true, setOf(personal.key, work.key), setOf(0L, 11L),
        ))
        val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L), true))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        val launched = AtomicReference<AppKey?>()
        var drawer: DrawerView? = null
        var invalidations = 0
        val snapshots = CopyOnWriteArrayList<Set<Long>>()
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val view = DrawerView(activity)
                    view.groupsStore = store
                    view.profileAccessProvider = provider
                    view.onProfileVisibilityInvalidated = { invalidations++ }
                    view.onProfileAccessChanged = { snapshots += it }
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    view.workProfileUserSerial = 11
                    view.tabBarPlacement = DrawerTabBarPlacement.TOP
                    view.workAppsInOwnTab = false
                    view.onAppClick = { launched.set(it.key); true }
                    view.submitApps(listOf(personal, work))
                    view.open(showKeyboard = false)
                    view.findViewById<EditText>(R.id.drawer_search).setText("calendar")
                    drawer = view
                }
                fun visibleKeys(): List<AppKey> {
                    var keys = emptyList<AppKey>()
                    scenario.onActivity { keys = requireNotNull(drawer).visibleApps.map { it.key } }
                    return keys
                }
                assertTrue(until { visibleKeys() == listOf(personal.key, work.key) })
                assertTrue(until { snapshots.lastOrNull() == setOf(0L, 11L) })
                var staleTile: View? = null
                var staleHolder: RecyclerView.ViewHolder? = null
                assertTrue(until {
                    scenario.onActivity {
                        val list = requireNotNull(drawer).findViewById<RecyclerView>(R.id.drawer_list)
                        val tile = list.findVisible(work.accessibilityLabel)
                        val holder = tile?.let { list.findContainingViewHolder(it) }
                        if (tile != null && holder != null && holder.itemView === tile) {
                            holder.setIsRecyclable(false)
                            staleTile = tile
                            staleHolder = holder
                        }
                    }
                    staleHolder != null
                })
                val staleStarted = CountDownLatch(1)
                val releaseStale = CountDownLatch(1)
                try {
                    scenario.onActivity {
                        requireNotNull(drawer).profileAccessProvider = {
                            staleStarted.countDown()
                            releaseStale.await(5, TimeUnit.SECONDS)
                            DrawerProfileAccess(setOf(0L, 11L), true)
                        }
                    }
                    assertTrue(staleStarted.await(5, TimeUnit.SECONDS))
                    access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
                    scenario.onActivity {
                        val view = requireNotNull(drawer)
                        view.profileAccessProvider = provider
                        assertEquals(emptySet<Long>(), snapshots.last())
                        assertNull(view.findVisible(work.accessibilityLabel))
                        assertEquals(work.accessibilityLabel, requireNotNull(staleTile).contentDescription?.toString())
                        assertTrue(requireNotNull(staleTile).performClick())
                        assertNull(launched.get())
                    }
                } finally {
                    releaseStale.countDown()
                }
                assertTrue(until { visibleKeys() == listOf(personal.key) })
                assertTrue(until { snapshots.lastOrNull() == setOf(0L) })
                assertEquals(listOf(personal.key, work.key), store.state.value.autoMembers[category])
                store.setSmartFoldersEnabled(false)
                assertTrue(store.state.value.folders.single { it.smartCategory == category }.enabled)
                assertTrue(until {
                    scenario.onActivity {
                        val list = requireNotNull(drawer).findViewById<RecyclerView>(R.id.drawer_list)
                        list.findVisible(personal.accessibilityLabel)?.performClick()
                    }
                    launched.get() == personal.key
                })
                launched.set(null)
                scenario.onActivity {
                    val tile = requireNotNull(staleTile)
                    assertFalse(tile.isShown)
                    assertEquals(work.accessibilityLabel, tile.contentDescription?.toString())
                    assertTrue(tile.performClick())
                    assertNull(launched.get())
                    requireNotNull(staleHolder).setIsRecyclable(true)
                }
                assertNull(launched.get())
                assertTrue(until { visibleKeys() == listOf(personal.key) })
                store.setSmartFoldersEnabled(true)
                assertFalse(store.state.value.folders.single { it.smartCategory == category }.enabled)
                assertEquals(listOf(personal.key, work.key), store.state.value.autoMembers[category])
                assertTrue(until { visibleKeys() == listOf(personal.key) })
                access.set(DrawerProfileAccess(setOf(0L, 11L), true))
                scenario.onActivity { requireNotNull(drawer).profileAccessProvider = provider }
                assertTrue(until { visibleKeys() == listOf(personal.key, work.key) })
                assertEquals(listOf(personal.key, work.key), store.state.value.autoMembers[category])
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L), emptySet(), 0L))
                scenario.onActivity {
                    val current = requireNotNull(drawer)
                    current.profileAccessProvider = provider
                    assertNull(current.findVisible(work.accessibilityLabel))
                }
                assertTrue(until { visibleKeys() == listOf(personal.key) })
                assertEquals(listOf(personal.key, work.key), store.state.value.autoMembers[category])
                access.set(DrawerProfileAccess(setOf(0L, 11L), true))
                scenario.onActivity { requireNotNull(drawer).profileAccessProvider = provider }
                assertTrue(until { visibleKeys() == listOf(personal.key, work.key) })
                scenario.onActivity {
                    val current = requireNotNull(drawer)
                    current.close()
                    val previousInvalidations = invalidations
                    access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
                    current.profileAccessProvider = provider
                    assertEquals(emptySet<Long>(), snapshots.last())
                    assertEquals(previousInvalidations + 1, invalidations)
                    (current.parent as ViewGroup).removeView(current)
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun onlyAnAuthoritativeInventoryRemovesOrReplacesTheSelectedWorkProfile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "drawer-profile-removal-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val personal = LauncherApp(AppKey("fixture.calendar", "Main", 0), "Calendar")
        val work = LauncherApp(personal.key.copy(userSerial = 11), "Calendar", badgedLabel = "Calendar (Work)")
        val clone = LauncherApp(personal.key.copy(userSerial = 1), "Clone")
        val privateApp = LauncherApp(personal.key.copy(userSerial = 2), "Private")
        val tab = DrawerTab(id = "tab:saved", title = "Saved", keepAppsInMain = true, apps = listOf(work.key))
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        store.update { it.addingTab(tab) }
        val access = AtomicReference(DrawerProfileAccess(
            setOf(0L, 11L), true, setOf(0L, 1L, 2L, 11L), emptySet(), 0L,
            inventoryComplete = true, workSerial = 11L, nonWorkSerials = setOf(1L, 2L),
        ))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                scenario.onActivity { activity ->
                    drawer = DrawerView(activity)
                    drawer.groupsStore = store
                    drawer.profileAccessProvider = provider
                    drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                    drawer.workAppsInOwnTab = false
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(listOf(personal, work, clone, privateApp))
                    drawer.open(showKeyboard = false)
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(drawer) }
                fun state(check: (DrawerView) -> Boolean): Boolean {
                    var matches = false
                    onDrawer { matches = check(it) }
                    return matches
                }
                assertTrue(until { state {
                    it.workProfileUserSerial == 11L &&
                        it.visibleApps.map { app -> app.key }.toSet() == setOf(personal.key, work.key)
                } })
                onDrawer {
                    it.onResumeWorkApps = {}
                    it.onTurnOffWorkApps = {}
                }
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L), emptySet(), 0L, inventoryComplete = true, unidentifiedSerials = setOf(11L)))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { state {
                    it.workProfileUserSerial == 11L && it.eligibleProfileSerials == setOf(0L) &&
                        it.visibleApps.map { app -> app.key } == listOf(personal.key) &&
                        it.findViewById<View>(R.id.drawer_work_paused).isShown &&
                        it.findViewById<android.widget.TextView>(R.id.drawer_work_paused_text).text.toString() ==
                            context.getString(R.string.drawer_work_locked)
                } })
                access.set(DrawerProfileAccess(
                    setOf(0L), false, setOf(0L), emptySet(), 0L,
                    inventoryComplete = false, nonWorkSerials = setOf(11L),
                ))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { state {
                    it.workProfileUserSerial == null && it.eligibleProfileSerials == setOf(0L) &&
                        it.visibleApps.map { app -> app.key } == listOf(personal.key)
                } })
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 22L), setOf(22L), 0L, inventoryComplete = true, workSerial = 22L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { state {
                    it.workProfileUserSerial == 22L && it.workAppsPaused &&
                        it.eligibleProfileSerials == setOf(0L) &&
                        it.visibleApps.map { app -> app.key } == listOf(personal.key) &&
                        it.findViewById<View>(R.id.drawer_work_paused).isShown &&
                        it.findViewById<android.widget.TextView>(R.id.drawer_work_paused_text).text.toString() ==
                            context.getString(R.string.drawer_work_paused)
                } })
                onDrawer {
                    assertNull(it.onResumeWorkApps)
                    assertNull(it.onTurnOffWorkApps)
                }
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L), emptySet(), 0L, inventoryComplete = true))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { state {
                    it.workProfileUserSerial == null && !it.findViewById<View>(R.id.drawer_work_paused).isShown &&
                        it.visibleApps.map { app -> app.key } == listOf(personal.key)
                } })
                onDrawer {
                    it.workAppsInOwnTab = true
                    assertFalse(it.findViewById<View>(R.id.drawer_tab_work).isShown)
                }
                assertEquals(listOf(work.key), store.state.value.tabs.single().apps)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun profileStopMasksImmediatelyAndRestoresOnlyAfterStartWithoutLosingMembership() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val personalSerial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val workSerial = personalSerial + 1_000_000
        val workHandle = UserHandle.getUserHandleForUid(2_000_000_000)
        val cloneSerial = workSerial + 2_000_000
        val privateSerial = workSerial + 3_000_000
        val personal = LauncherApp(AppKey("fixture.personal", "Main", personalSerial), "Personal")
        val work = LauncherApp(AppKey("fixture.work", "Main", workSerial), "Work")
        val clone = LauncherApp(AppKey("fixture.clone", "Main", cloneSerial), "Clone")
        val privateApp = LauncherApp(AppKey("fixture.private", "Main", privateSerial), "Private")
        val directory = File(context.cacheDir, "drawer-stop-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val prefsName = "drawer-stop-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val tab = DrawerTab(id = "tab:retained", title = "Saved", keepAppsInMain = true, apps = listOf(work.key))
        store.update { it.addingTab(tab) }
        FeedCards(prefs).recordLaunch(work.key)
        val access = DrawerProfileAccess(
            setOf(personalSerial, workSerial), true, personalSerial = personalSerial, workSerial = workSerial,
            nonWorkSerials = setOf(cloneSerial, privateSerial),
        )
        val block = AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val launched = AtomicReference<AppKey?>()
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var drawer: DrawerView
                lateinit var wrapper: ProfileReceiverContext
                val popupOpen = AtomicBoolean(false)
                scenario.onActivity { activity ->
                    wrapper = ProfileReceiverContext(activity, prefs)
                    drawer = DrawerView(wrapper)
                    drawer.groupsStore = store
                    drawer.profileLifecycle = DrawerProfileLifecycle { _, _ -> workSerial }
                    drawer.profileAccessProvider = {
                        if (block.get()) {
                            entered.countDown()
                            release.await(5, TimeUnit.SECONDS)
                        }
                        access
                    }
                    drawer.tabBarPlacement = DrawerTabBarPlacement.TOP
                    drawer.onAppClick = { launched.set(it.key); true }
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        drawer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    drawer.submitApps(listOf(personal, work, clone, privateApp))
                    drawer.open(showKeyboard = false)
                }
                assertTrue(until {
                    var ready = false
                    scenario.onActivity {
                        ready = drawer.workProfileUserSerial == workSerial && workSerial in drawer.eligibleProfileSerials
                        if (ready && !drawer.workTabActive) drawer.selectWorkTab(true)
                    }
                    ready
                })
                assertTrue(until {
                    var ready = false
                    scenario.onActivity {
                        ready = drawer.visibleApps.map { it.key } == listOf(work.key) &&
                            drawer.findViewById<LinearLayout>(R.id.drawer_predictions)?.childCount == 1
                    }
                    ready
                })
                scenario.onActivity {
                    val list = drawer.findViewById<RecyclerView>(R.id.drawer_list)
                    val stale = requireNotNull(list.findVisible(work.accessibilityLabel))
                    val predictions = requireNotNull(drawer.findViewById<LinearLayout>(R.id.drawer_predictions))
                    val oldEpoch = drawer.drawerActionEpoch
                    popupOpen.set(true)
                    drawer.onDrawerActionsInvalidated = { popupOpen.set(false) }
                    block.set(true)
                    drawer.profileReceiver.onReceive(wrapper, Intent(Intent.ACTION_PROFILE_INACCESSIBLE)
                        .putExtra(Intent.EXTRA_USER, workHandle))
                    assertEquals(setOf(personalSerial), drawer.eligibleProfileSerials)
                    assertTrue(drawer.drawerActionEpoch > oldEpoch)
                    assertFalse(popupOpen.get())
                    assertEquals(0, predictions.childCount)
                    assertFalse(stale.isShown)
                    stale.performClick()
                    assertNull(launched.get())
                    assertTrue(drawer.visibleApps.none { it.key == clone.key || it.key == privateApp.key })
                }
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                block.set(false)
                release.countDown()
                assertTrue(until {
                    var masked = false
                    scenario.onActivity {
                        masked = personalSerial in drawer.eligibleProfileSerials &&
                            workSerial !in drawer.eligibleProfileSerials && drawer.visibleApps.isEmpty()
                    }
                    masked
                })
                assertEquals(listOf(work.key), store.state.value.tabs.single().apps)
                scenario.onActivity {
                    drawer.profileReceiver.onReceive(wrapper, Intent(Intent.ACTION_PROFILE_ACCESSIBLE)
                        .putExtra(Intent.EXTRA_USER, workHandle))
                }
                assertTrue(until {
                    var restored = false
                    scenario.onActivity { restored = drawer.visibleApps.map { it.key } == listOf(work.key) }
                    restored
                })
                scenario.onActivity {
                    assertTrue(drawer.profileReceiver in wrapper.receivers)
                    (drawer.parent as ViewGroup).removeView(drawer)
                    assertFalse(drawer.profileReceiver in wrapper.receivers)
                }
                assertEquals(listOf(work.key), store.state.value.tabs.single().apps)
            }
        } finally {
            release.countDown()
            directory.deleteRecursively()
            context.deleteSharedPreferences(prefsName)
        }
    }

    private class ProfileReceiverContext(base: Context, private val prefs: SharedPreferences) : ContextWrapper(base) {
        val receivers = mutableSetOf<BroadcastReceiver>()
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            if (name == "feed_cards") prefs else super.getSharedPreferences(name, mode)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? =
            remember(receiver)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?): Intent? =
            remember(receiver)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?, flags: Int): Intent? =
            remember(receiver)
        private fun remember(receiver: BroadcastReceiver?): Intent? {
            if (receiver != null) receivers.add(receiver)
            return null
        }
        override fun unregisterReceiver(receiver: BroadcastReceiver) {
            check(receivers.remove(receiver))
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

    private fun View.findVisible(description: String): View? {
        if (isShown && contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) {
            getChildAt(index).findVisible(description)?.let { return it }
        }
        return null
    }
}
