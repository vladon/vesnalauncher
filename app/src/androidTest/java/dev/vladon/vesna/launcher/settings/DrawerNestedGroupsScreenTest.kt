package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerNestedGroupsScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation
    private val context get() = instrumentation.targetContext
    private val suffix = UUID.randomUUID().toString()
    private lateinit var directory: File
    private lateinit var store: DrawerGroupsStore
    private lateinit var isolated: Context
    private var originalAutomationFlags = 0
    private var registry = SaveableStateRegistry(null) { true }
    private val profilesAvailable = mutableStateOf(true)
    private val catalogueReady = mutableStateOf(false)
    private val personal = AppKey("editor.personal", "Main", 10)
    private val work = AppKey("editor.work", "Main", 11)
    private val profileSource = SettingsProfileSource(DrawerProfileLifecycle(), {
        DrawerProfileAccess(setOf(10L, 11L), true, personalSerial = 10L, workSerial = 11L)
    })
    private val hidden = AppKey("editor.hidden", "Main", 10)
    private val hiddenShortcut = hidden.copy(shortcutId = "private-action")
    private val unavailable = AppKey("editor.unavailable", "Main", 11)
    private val apps = listOf(
        LauncherApp(personal, "Personal Calendar"),
        LauncherApp(work, "Work Calendar"),
        LauncherApp(hidden, "Private App"),
        LauncherApp(hiddenShortcut, "Private Shortcut"),
    )

    @Before
    fun setUp() {
        val serviceInfo = automation.serviceInfo
        originalAutomationFlags = serviceInfo.flags
        serviceInfo.flags = serviceInfo.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = serviceInfo
        directory = File(context.cacheDir, "nested-editor-$suffix")
        check(directory.mkdirs())
        store = DrawerGroupsStore(File(directory, "groups.json"))
        isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                context.getSharedPreferences("nested-editor-$suffix-$name", mode)
        }
        DrawerPreferences(isolated).hiddenApps = setOf(hidden)
        store.update { current -> current.copy(folders = listOf(
            DrawerFolder(id = "root", title = "Root folder", includedApps = listOf(work, hidden, hiddenShortcut, unavailable)),
            DrawerFolder(id = "parent", title = "Parent folder", folderIds = listOf("root")),
            DrawerFolder(id = "disabled", title = "Disabled child", enabled = false),
            DrawerFolder(id = "other", title = "Other parent", folderIds = listOf("shared")),
            DrawerFolder(id = "shared", title = "Shared child"),
            DrawerFolder(id = DrawerSmartCategory.GAMES.folderId, title = null, enabled = true, smartCategory = DrawerSmartCategory.GAMES),
        ), smartFoldersEnabled = false) }
    }

    @After
    fun tearDown() {
        val serviceInfo = automation.serviceInfo
        serviceInfo.flags = originalAutomationFlags
        automation.serviceInfo = serviceInfo
        context.deleteSharedPreferences("nested-editor-$suffix-vesna_launcher")
        directory.deleteRecursively()
    }

    private fun install(scenario: ActivityScenario<SettingsActivity>, expectRestoredPicker: Boolean = false) {
        scenario.onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(
                    LocalContext provides isolated,
                    LocalSaveableStateRegistry provides registry,
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    VesnaTheme(dark = true) {
                        DrawerGroupsContent(
                            store = store,
                            profileSource = profileSource,
                            apps = apps,
                            availableSerials = if (profilesAvailable.value) setOf(10L, 11L) else setOf(10L),
                            hasWorkProfile = true,
                            personalSerial = 10,
                            profilesAvailable = profilesAvailable.value,
                            discovered = if (catalogueReady.value) DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() } else null,
                            metadataComplete = catalogueReady.value,
                            onRetryDiscovery = { catalogueReady.value = true },
                            onBack = {},
                            onConvert = { _, _ -> },
                        )
                    }
                }
            }
        }
        assertTrue("Drawer groups content did not become ready", until {
            findDescription(context.getString(if (expectRestoredPicker) R.string.drawer_groups_back_list else R.string.drawer_groups_add_tab)) != null
        })
    }

    @Test
    fun folderSummaryDoesNotRevealHiddenOrUnavailableWorkSelections() {
        catalogueReady.value = true
        profilesAvailable.value = false
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            install(scenario)
            assertTrue(reveal { findDescription(context.getString(R.string.drawer_groups_options, "Root folder")) } != null)
            val unavailableSummary = context.resources.getQuantityString(R.plurals.drawer_groups_unavailable, 4, 4)
            listOf("Work Calendar", "Private App", "Private Shortcut", unavailableSummary).forEach { text ->
                assertTrue(find { it.text?.toString()?.contains(text) == true } == null)
            }
            assertEquals(listOf(work, hidden, hiddenShortcut, unavailable), store.state.value.folders.first { it.id == "root" }.includedApps)
        }
    }

    @Test
    fun nestedPickerSupportsSharingDisabledReasonsRtlPrivacyAndRecreation() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            install(scenario)
            tapDescription(context.getString(R.string.drawer_groups_options, "Root folder"))
            assertTrue(until { findText(context.getString(R.string.drawer_groups_select_apps)) != null })
            tapText(context.getString(R.string.drawer_groups_select_apps))
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_back_list)) != null })

            val self = requireNotNull(reveal { checkable(context.getString(R.string.drawer_nested_self)) })
            assertFalse(self.isEnabled)
            assertFalse(self.isChecked)
            val cycle = requireNotNull(reveal { checkable(context.getString(R.string.drawer_nested_cycle)) })
            assertFalse(cycle.isEnabled)
            assertFalse(cycle.isChecked)
            val child = requireNotNull(reveal { checkable("Disabled child") })
            assertTrue(child.isEnabled)
            assertFalse(child.isChecked)
            val bounds = Rect().also(child::getBoundsInScreen)
            val minimum = (48 * context.resources.displayMetrics.density).toInt()
            assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
            assertTrue(findText(context.getString(R.string.drawer_nested_disabled)) != null)
            assertTrue(child.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { store.state.value.folders.first { it.id == "root" }.folderIds == listOf("disabled") })
            assertTrue(until { checkable("Disabled child")?.isChecked == true })
            val shared = requireNotNull(reveal { checkable("Shared child") })
            assertTrue(shared.isEnabled)
            assertTrue(shared.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { store.state.value.folders.first { it.id == "root" }.folderIds == listOf("disabled", "shared") })
            assertEquals(listOf("shared"), store.state.value.folders.first { it.id == "other" }.folderIds)
            val games = requireNotNull(reveal { checkable(context.getString(R.string.drawer_group_games)) })
            assertTrue(games.isEnabled)
            assertFalse(games.isChecked)
            assertTrue(findText(context.getString(R.string.drawer_nested_disabled)) != null)

            scenario.onActivity { catalogueReady.value = true; profilesAvailable.value = false }
            val personalRow = requireNotNull(reveal { checkable("Personal Calendar") })
            assertFalse(personalRow.isChecked)
            assertTrue(findText("Work Calendar") == null)
            assertTrue(findText("Private App") == null)
            assertTrue(findText("Private Shortcut") == null)
            assertTrue(personalRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { personal in store.state.value.folders.first { it.id == "root" }.includedApps })
            assertEquals(listOf(work, hidden, hiddenShortcut, unavailable, personal), store.state.value.folders.first { it.id == "root" }.includedApps)
            scenario.onActivity { profilesAvailable.value = true }
            assertTrue(reveal { checkable("Work Calendar") } != null)
            assertTrue(findText("Private App") == null)
            assertTrue(findText("Private Shortcut") == null)
            scenario.onActivity { DrawerPreferences(isolated).hiddenApps = emptySet() }
            assertTrue(reveal { checkable("Private Shortcut") } != null)
            scenario.onActivity { DrawerPreferences(isolated).hiddenApps = setOf(hidden) }
            assertTrue(until { findText("Private Shortcut") == null })
            assertEquals(listOf(work, hidden, hiddenShortcut, unavailable, personal), store.state.value.folders.first { it.id == "root" }.includedApps)

            var saved: Map<String, List<Any?>> = emptyMap()
            scenario.onActivity { saved = registry.performSave() }
            scenario.recreate()
            registry = SaveableStateRegistry(saved) { true }
            install(scenario, expectRestoredPicker = true)
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_back_list)) != null })
            val restored = requireNotNull(reveal { checkable("Disabled child") })
            assertTrue(restored.isChecked)
            assertTrue(restored.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { store.state.value.folders.first { it.id == "root" }.folderIds == listOf("shared") })
            assertEquals(listOf("shared"), store.state.value.folders.first { it.id == "other" }.folderIds)
            assertEquals(listOf(work, hidden, hiddenShortcut, unavailable, personal), store.state.value.folders.first { it.id == "root" }.includedApps)
        }
    }

    private fun tapText(text: String) {
        val node = requireNotNull(reveal { findText(text) })
        val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
        assertTrue(clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }

    private fun tapDescription(description: String) {
        val node = requireNotNull(reveal { findDescription(description) })
        val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
        assertTrue("No clickable node found or click failed for description: $description", clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }

    private fun checkable(label: String): AccessibilityNodeInfo? =
        generateSequence(findText(label)) { it.parent }.firstOrNull { it.isCheckable }

    private fun findText(text: String): AccessibilityNodeInfo? = find {
        it.text?.toString()?.split('\n')?.contains(text) == true
    }

    private fun findDescription(text: String): AccessibilityNodeInfo? = find { it.contentDescription?.toString() == text }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val window = automation.windows.asSequence()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.layer }
        val root = window?.root ?: automation.rootInActiveWindow
        return root?.takeIf { it.packageName?.toString() == context.packageName && it.refresh() }?.findVisible(predicate)
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (!refresh()) return null
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun reveal(target: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            for (step in 0 until 20) {
                var node: AccessibilityNodeInfo? = null
                if (until(400) { target().also { node = it } != null }) return node
                var scroll = find { it.isScrollable }
                if (scroll == null) {
                    until {
                        node = target()
                        if (node == null) scroll = find { it.isScrollable }
                        node != null || scroll != null
                    }
                    if (node != null) return node
                }
                if (scroll?.performAction(action) != true) break
                automation.waitForIdle(100, 2_000)
            }
        }
        return null
    }

    private fun until(timeoutMs: Long = 5_000, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
