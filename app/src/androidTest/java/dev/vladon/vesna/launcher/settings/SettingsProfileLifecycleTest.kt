package dev.vladon.vesna.launcher.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Handler
import android.os.Process
import android.os.UserHandle
import android.os.SystemClock
import android.os.UserManager
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.ui.AppIconView
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsProfileLifecycleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val serial: Long get() = context.getSystemService(UserManager::class.java)
        .getSerialNumberForUser(Process.myUserHandle())

    private fun profileSource(secondary: Long, apps: List<LauncherApp>? = null): SettingsProfileSource {
        val personal = serial
        val access = DrawerProfileAccess(
            availableSerials = setOf(personal, secondary),
            complete = false,
            reportedSerials = setOf(personal),
            personalSerial = personal,
            inventoryComplete = true,
            unidentifiedSerials = setOf(secondary),
            legacyOtherSerials = setOf(secondary),
        )
        return SettingsProfileSource(DrawerProfileLifecycle { _, _ -> secondary }, { access }, apps)
    }

    @Test
    fun settingsActivityClearsCachedProfileStateOnStopAndRestoresOnStart() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        val baseline = drawerProfileAccess(context)
        assumeTrue(baseline.complete && serial in baseline.availableSerials)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            assertTrue(until {
                var ready = false
                scenario.onActivity { ready = it.drawerProfilesAvailable && it.hasWorkProfile == (baseline.workSerial != null) }
                ready
            })
            scenario.onActivity { activity ->
                activity.profileReceiver.onReceive(activity, profileIntent(Intent.ACTION_PROFILE_INACCESSIBLE))
                assertFalse(activity.drawerProfilesAvailable)
                assertFalse(activity.hasWorkProfile)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertFalse(it.drawerProfilesAvailable) }
            scenario.onActivity { it.profileReceiver.onReceive(it, profileIntent(Intent.ACTION_PROFILE_ACCESSIBLE)) }
            assertTrue(until {
                var restored = false
                scenario.onActivity { restored = it.drawerProfilesAvailable && it.hasWorkProfile == (baseline.workSerial != null) }
                restored
            })
        }
    }

    @Test
    fun groupEditorMasksStoppedProfileWithoutRemovingSavedMembers() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        assumeTrue(drawerProfileAccess(context).complete)
        val directory = File(context.cacheDir, "groups-profile-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val preferenceName = "settings-profile-${UUID.randomUUID()}"
        val otherSerial = serial + 1_000_000
        val personal = LauncherApp(AppKey("fixture.personal", "Main", serial), "Unique personal group fixture")
        val other = LauncherApp(AppKey("fixture.other", "Main", otherSerial), "Unique secondary group fixture")
        val folder = DrawerFolder(id = "profile:folder", title = "Saved group", includedApps = listOf(personal.key, other.key))
        val source = profileSource(otherSerial)
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        store.update { it.copy(folders = listOf(folder)) }
        try {
            lateinit var wrapper: ReceiverContext
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    wrapper = ReceiverContext(activity, preferenceName)
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides wrapper, LocalSettingsProfileSource provides source) {
                            VesnaTheme(dark = false) {
                                DrawerGroupsScreen(store, listOf(personal, other), false, false, true, onBack = {}, initialFolderId = folder.id)
                            }
                        }
                    }
                }
                assertTrue(until { actionVisible(personal.label) && actionVisible(other.label) })
                scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_INACCESSIBLE) }
                assertTrue(until { actionVisible(personal.label) && !actionVisible(other.label) })
                assertEquals(listOf(personal.key, other.key), store.state.value.folders.single { it.id == folder.id }.includedApps)
                scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_ACCESSIBLE) }
                assertTrue(until { actionVisible(personal.label) && actionVisible(other.label) })
                assertEquals(listOf(personal.key, other.key), store.state.value.folders.single { it.id == folder.id }.includedApps)
                assertReceiverCleanup(scenario, wrapper)
            }
        } finally {
            directory.deleteRecursively()
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun drawerSettingsPreviewMasksStoppedProfileUntilStart() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        assumeTrue(drawerProfileAccess(context).complete)
        val preferenceName = "drawer-preview-profile-${UUID.randomUUID()}"
        val otherSerial = serial + 1_000_000
        val personal = LauncherApp(AppKey("fixture.personal.preview", "Main", serial), "Unique personal drawer fixture", ColorDrawable(Color.RED))
        val other = LauncherApp(AppKey("fixture.other.preview", "Main", otherSerial), "Unique secondary drawer fixture", ColorDrawable(Color.BLUE))
        val source = profileSource(otherSerial)
        try {
            lateinit var wrapper: ReceiverContext
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    wrapper = ReceiverContext(activity, preferenceName)
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides wrapper, LocalSettingsProfileSource provides source) {
                            VesnaTheme(dark = false) {
                                DrawerSettingsPreview(
                                    apps = listOf(personal, other), hiddenApps = emptySet(), layoutMode = DrawerLayoutMode.GRID,
                                    placement = DrawerTabBarPlacement.NONE, iconPercent = 100, labelStyle = DrawerLabelStyle(),
                                    background = DrawerBackgroundMode.THEME, style = SurfaceStyle(), palette = LauncherPalette.VESNA,
                                    themeMode = ThemeMode.LIGHT, foldersFirst = false, modifier = Modifier.width(320.dp).height(300.dp),
                                )
                            }
                        }
                    }
                }
                fun tileVisible(app: LauncherApp): Boolean {
                    var visible = false
                    scenario.onActivity { activity ->
                        fun visit(view: View) {
                            if (view is AppIconView && view.isShown && view.findViewById<TextView>(R.id.app_label).text.toString() == app.label) visible = true
                            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
                        }
                        visit(activity.window.decorView)
                    }
                    return visible
                }
                assertTrue(until { tileVisible(personal) && tileVisible(other) })
                scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_INACCESSIBLE) }
                assertTrue(until { tileVisible(personal) && !tileVisible(other) })
                scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_ACCESSIBLE) }
                assertTrue(until { tileVisible(personal) && tileVisible(other) })
                assertReceiverCleanup(scenario, wrapper)
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun folderSettingsPreviewMasksStoppedProfileUntilStart() = cataloguePreviewMasksStoppedProfile(folder = true)

    @Test
    fun iconStylePreviewMasksStoppedProfileUntilStart() = cataloguePreviewMasksStoppedProfile(folder = false)

    private fun cataloguePreviewMasksStoppedProfile(folder: Boolean) {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        assumeTrue(drawerProfileAccess(context).complete)
        val graph = VesnaApplication.graph(context)
        graph.controller.refreshCatalogue()
        assertTrue(until { graph.controller.state.value.apps.any { it.key.userSerial == serial && it.icon != null } })
        val personal = if (folder) {
            LauncherApp(AppKey("fixture.personal.folder", "Main", serial), "Personal folder fixture", ColorDrawable(Color.RED))
        } else graph.controller.state.value.apps.first { it.key.userSerial == serial && it.icon != null }
        val otherSerial = serial + 1_000_000
        val other = LauncherApp(AppKey("fixture.other.catalogue", "Main", otherSerial), "Unique secondary icon fixture", ColorDrawable(Color.BLUE))
        val source = profileSource(otherSerial, listOf(personal, other))
        val preferenceName = "catalogue-preview-profile-${UUID.randomUUID()}"
        try {
            lateinit var wrapper: ReceiverContext
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    wrapper = ReceiverContext(activity, preferenceName)
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides wrapper, LocalSettingsProfileSource provides source) {
                            VesnaTheme(dark = false) {
                                if (folder) FolderSettingsScreen(onBack = {}, onColors = {})
                                else IconStyleScreen(
                                    onBack = {}, shape = IconShapeMode.ROUND, onShapeSelected = {},
                                    iconPack = AppearancePreferences.SYSTEM_ICON_PACK, iconPacks = emptyList(),
                                    onIconPackSelected = {}, searchTarget = null,
                                )
                            }
                        }
                    }
                }
                fun folderIconVisible(color: Int): Boolean {
                    var found = false
                    scenario.onActivity { activity ->
                        fun visit(view: View) {
                            if (view is ImageView && view.isShown && (view.drawable as? ColorDrawable)?.color == color) found = true
                            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
                        }
                        visit(activity.window.decorView)
                    }
                    return found
                }
                fun personalVisible() = if (folder) folderIconVisible(Color.RED) else textVisible(personal.label)
                fun otherVisible() = if (folder) folderIconVisible(Color.BLUE) else textVisible(other.label)
                assertTrue(until { personalVisible() && otherVisible() })
                scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_INACCESSIBLE) }
                assertTrue(until { personalVisible() && !otherVisible() })
                scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_ACCESSIBLE) }
                assertTrue(until { personalVisible() && otherVisible() })
                assertReceiverCleanup(scenario, wrapper)
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }

    private fun assertReceiverCleanup(scenario: ActivityScenario<SettingsActivity>, wrapper: ReceiverContext) {
        scenario.onActivity { it.setContent {} }
        assertTrue(until {
            var empty = false
            scenario.onActivity { empty = wrapper.receivers.isEmpty() }
            empty
        })
    }

    private inner class ReceiverContext(base: Context, private val preferences: String) : ContextWrapper(base) {
        val receivers = mutableSetOf<BroadcastReceiver>()
        override fun getSharedPreferences(name: String, mode: Int) =
            if (name == "vesna_launcher") context.getSharedPreferences(preferences, mode)
            else super.getSharedPreferences(name, mode)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? =
            if (filter.hasAction(Intent.ACTION_PROFILE_INACCESSIBLE)) remember(receiver) else super.registerReceiver(receiver, filter, flags)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?): Intent? =
            if (filter.hasAction(Intent.ACTION_PROFILE_INACCESSIBLE)) remember(receiver) else super.registerReceiver(receiver, filter, permission, handler)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?, flags: Int): Intent? =
            if (filter.hasAction(Intent.ACTION_PROFILE_INACCESSIBLE)) remember(receiver) else super.registerReceiver(receiver, filter, permission, handler, flags)
        private fun remember(receiver: BroadcastReceiver?): Intent? {
            if (receiver != null) receivers.add(receiver)
            return null
        }
        override fun unregisterReceiver(receiver: BroadcastReceiver) {
            if (!receivers.remove(receiver)) super.unregisterReceiver(receiver)
        }
        fun send(action: String) {
            check(receivers.isNotEmpty())
            receivers.toList().forEach { it.onReceive(this, profileIntent(action)) }
        }
    }

    private fun profileIntent(action: String) = Intent(action).putExtra(Intent.EXTRA_USER, UserHandle.getUserHandleForUid(2_000_000_000))

    private fun actionVisible(label: String): Boolean {
        if (Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        fun find(node: AccessibilityNodeInfo): Boolean {
            if (!node.isVisibleToUser) return false
            if (node.text?.toString()?.contains(label) == true || node.contentDescription?.toString()?.contains(label) == true) {
                var candidate: AccessibilityNodeInfo? = node
                while (candidate != null) {
                    if (candidate.isEnabled && candidate.isClickable) return true
                    candidate = candidate.parent
                }
            }
            for (i in 0 until node.childCount) if (node.getChild(i)?.let(::find) == true) return true
            return false
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find) == true
    }

    private fun textVisible(label: String): Boolean {
        if (Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        fun find(node: AccessibilityNodeInfo): Boolean {
            if (!node.isVisibleToUser) return false
            if (node.text?.toString()?.contains(label) == true || node.contentDescription?.toString()?.contains(label) == true) return true
            for (i in 0 until node.childCount) if (node.getChild(i)?.let(::find) == true) return true
            return false
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find) == true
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
