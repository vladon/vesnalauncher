package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DRAWER_WORK_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupDiscovery
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerProfileLifecycle
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.data.DrawerTab
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerGroupsScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation
    private val context: Context get() = instrumentation.targetContext
    private val personal = AppKey("example.calendar", "Main", 10)
    private val work = personal.copy(userSerial = 11)
    private val profileSource = SettingsProfileSource(DrawerProfileLifecycle(), {
        DrawerProfileAccess(setOf(10L, 11L), true, personalSerial = 10L, workSerial = 11L)
    })
    private val apps = mutableStateOf(listOf(LauncherApp(personal, "Calendar"), LauncherApp(work, "Calendar")))
    private val personalSerial = mutableStateOf<Long?>(10)
    private val profilesAvailable = mutableStateOf(true)
    private val catalogueReady = mutableStateOf(true)
    private val metadataComplete = mutableStateOf(true)
    private lateinit var directory: File
    private lateinit var store: DrawerGroupsStore
    private lateinit var isolated: Context
    private var originalAutomationFlags = 0
    private val placementKey = "drawer_tab_bar_placement"
    private var hadPlacement = false
    private var savedPlacement: String? = null

    @Before
    fun setUp() {
        val serviceInfo = automation.serviceInfo
        originalAutomationFlags = serviceInfo.flags
        serviceInfo.flags = originalAutomationFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = serviceInfo
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        hadPlacement = preferences.contains(placementKey)
        savedPlacement = preferences.getString(placementKey, null)
        directory = File(context.cacheDir, "drawer-groups-screen-${UUID.randomUUID()}")
        check(directory.mkdirs())
        isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                context.getSharedPreferences("${directory.name}-$name", mode)
        }
        store = DrawerGroupsStore(File(directory, "groups.json"))
    }

    @After
    fun tearDown() {
        val editor = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE).edit()
        if (hadPlacement) editor.putString(placementKey, savedPlacement) else editor.remove(placementKey)
        check(editor.commit())
        context.deleteSharedPreferences("${directory.name}-vesna_launcher")
        val serviceInfo = automation.serviceInfo
        serviceInfo.flags = originalAutomationFlags
        automation.serviceInfo = serviceInfo
        directory.deleteRecursively()
    }

    private fun launch(isolatePreferences: Boolean = true): ActivityScenario<SettingsActivity> =
        ActivityScenario.launch(SettingsActivity::class.java).also { scenario ->
            val baseline: Map<DrawerSmartCategory, Collection<AppKey>> = DrawerSmartCategory.entries.associateWith {
                if (it == DrawerSmartCategory.GAMES) listOf(personal) else emptyList()
            }
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides if (isolatePreferences) isolated else context) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsContent(
                                store = store,
                                profileSource = profileSource,
                                apps = apps.value,
                                availableSerials = if (profilesAvailable.value) setOf(10L, 11L) else setOf(10L),
                                hasWorkProfile = true,
                                personalSerial = personalSerial.value,
                                profilesAvailable = profilesAvailable.value,
                                discovered = if (catalogueReady.value) baseline else null,
                                metadataComplete = metadataComplete.value,
                                onRetryDiscovery = { metadataComplete.value = true },
                                onBack = {},
                                onConvert = { folder, title ->
                                    store.convertWithDiscovery(folder.id, DrawerGroupDiscovery(baseline, true, setOf(personal, work), setOf(10L, 11L)), title)
                                },
                            )
                        }
                    }
                }
            }
            assertTrue("Drawer groups screen did not become ready", until {
                findDescription(context.getString(R.string.drawer_groups_add_tab)) != null
            })
        }

    @Test
    fun openGroupMenuAndUnnamedActionsFollowLocaleChanges() {
        val tab = DrawerTab(title = "")
        store.addTab(tab)
        val englishConfiguration = Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        val russianConfiguration = Configuration(context.resources.configuration).apply { setLocale(Locale("ru")) }
        fun localized(configuration: Configuration): Context =
            object : ContextWrapper(context.createConfigurationContext(configuration)) {
                override fun getSharedPreferences(name: String, mode: Int) = isolated.getSharedPreferences(name, mode)
            }
        val english = localized(englishConfiguration)
        val russian = localized(russianConfiguration)
        val useRussian = mutableStateOf(false)

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(
                        LocalContext provides if (useRussian.value) russian else english,
                        LocalConfiguration provides if (useRussian.value) russianConfiguration else englishConfiguration,
                    ) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsContent(
                                store = store,
                                profileSource = profileSource,
                                apps = apps.value,
                                availableSerials = setOf(10L, 11L),
                                hasWorkProfile = true,
                                personalSerial = 10L,
                                profilesAvailable = true,
                                discovered = DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() },
                                metadataComplete = true,
                                onRetryDiscovery = {},
                                onBack = {},
                                onConvert = { _, _ -> },
                            )
                        }
                    }
                }
            }
            val englishTitle = english.getString(R.string.drawer_tab_unnamed)
            val russianTitle = russian.getString(R.string.drawer_tab_unnamed)
            assertTrue(reveal(true) { findDescription(english.getString(R.string.drawer_groups_move_handle, englishTitle)) } != null)
            tapDescription(english.getString(R.string.drawer_groups_options, englishTitle))
            assertTrue(until { findText(english.getString(R.string.drawer_groups_edit)) != null })

            scenario.onActivity { useRussian.value = true }
            assertTrue("Open group menu did not update to Russian", until { findText(russian.getString(R.string.drawer_groups_edit)) != null })
            tapText(russian.getString(R.string.drawer_groups_delete))
            assertTrue(until { findText(russian.getString(R.string.drawer_groups_delete_title, russianTitle)) != null })
            scenario.onActivity { useRussian.value = false }
            assertTrue(until { findText(english.getString(R.string.drawer_groups_delete_title, englishTitle)) != null })
            tapText(english.getString(R.string.drawer_groups_cancel))
            assertTrue(store.state.value.tabs.any { it.id == tab.id })
            scenario.onActivity { useRussian.value = true }
            assertTrue(reveal(true) { findDescription(russian.getString(R.string.drawer_groups_move_handle, russianTitle)) } != null)

            val category = DrawerSmartCategory.GAMES
            val games = russian.getString(R.string.drawer_group_games)
            val wasEnabled = store.state.value.folders.single { it.smartCategory == category }.enabled
            tapDescription(russian.getString(R.string.drawer_groups_options, games))
            tapText(russian.getString(if (wasEnabled) R.string.drawer_groups_disable else R.string.drawer_groups_enable))
            assertTrue(until { store.state.value.folders.single { it.smartCategory == category }.enabled != wasEnabled })

            tapDescription(russian.getString(R.string.drawer_groups_options, russianTitle))
            tapText(russian.getString(R.string.drawer_groups_select_apps))
            assertTrue(until { findDescription(russian.getString(R.string.drawer_groups_back_list)) != null })
            scenario.onActivity { useRussian.value = false }
            assertTrue(until { findDescription(english.getString(R.string.drawer_groups_back_list)) != null })
            back()

            tapDescription(english.getString(R.string.drawer_groups_options, englishTitle))
            tapText(english.getString(R.string.drawer_groups_delete))
            assertTrue(until { findText(english.getString(R.string.drawer_groups_delete_title, englishTitle)) != null })
            tapText(english.getString(R.string.drawer_groups_delete))
            assertTrue(until { store.state.value.tabs.none { it.id == tab.id } })
        }
    }

    @Test
    fun groupsListRestoresViewportAfterKeyboardAndColorPickerClose() {
        val viewportDp = context.resources.displayMetrics.heightPixels / context.resources.displayMetrics.density
        val extraFolders = (viewportDp / 72f).toInt() + 1
        store.update { current ->
            current.copy(folders = current.folders + List(extraFolders) { index ->
                DrawerFolder(title = "Viewport fixture ${index + 1}")
            })
        }
        launch().use { scenario ->
            val list = requireNotNull(find { it.isScrollable })
            val before = Rect().also(list::getBoundsInScreen)
            tapDescription(context.getString(R.string.drawer_groups_add_tab))
            val title = requireNotNull(reveal(true) { find { it.isEditable } })
            assertTrue(title.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The title field did not show the keyboard", until {
                var visible = false
                scenario.onActivity { activity ->
                    visible = ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                }
                visible
            })
            tapDescription(context.getString(R.string.settings_style_color_picker))
            val automatic = context.getString(R.string.drawer_color_automatic)
            assertTrue(until { find { it.isCheckable && it.contentDescription?.toString() == automatic } != null })
            back()
            assertTrue(until { findDescription(context.getString(R.string.settings_style_color_picker)) != null })
            tapText(context.getString(R.string.drawer_groups_cancel))
            val tolerance = (2 * context.resources.displayMetrics.density).toInt()
            assertTrue("The groups list stayed clipped after the keyboard closed", until {
                val restored = find { it.isScrollable } ?: return@until false
                val bounds = Rect().also(restored::getBoundsInScreen)
                bounds.bottom >= before.bottom - tolerance && bounds.height() >= before.height() - tolerance
            })
        }
    }

    @Test
    fun tabColorDraftsSurviveRecreationAndCancelWithoutChangingTheSavedTab() {
        var registry = SaveableStateRegistry(null) { true }
        val baseline: Map<DrawerSmartCategory, Collection<AppKey>> =
            DrawerSmartCategory.entries.associateWith { emptyList() }
        fun install(scenario: ActivityScenario<SettingsActivity>) {
            scenario.onActivity { activity ->
                activity.setContent {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalSaveableStateRegistry provides registry,
                        LocalLayoutDirection provides LayoutDirection.Rtl,
                        LocalDensity provides Density(density.density, 1.4f),
                    ) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsContent(
                                store = store,
                                profileSource = profileSource,
                                apps = apps.value,
                                availableSerials = setOf(10L, 11L),
                                hasWorkProfile = true,
                                personalSerial = 10L,
                                profilesAvailable = true,
                                discovered = baseline,
                                metadataComplete = true,
                                onRetryDiscovery = {},
                                onBack = {},
                                onConvert = { _, _ -> },
                            )
                        }
                    }
                }
            }
        }
        val automaticLabel = context.getString(R.string.drawer_color_automatic)
        val advancedLabel = context.getString(R.string.drawer_color_advanced)
        val hexLabel = context.getString(R.string.drawer_color_hex)
        val automaticNode: (AccessibilityNodeInfo) -> Boolean = {
            it.isCheckable && it.contentDescription?.toString() == automaticLabel
        }
        val hexNode: (AccessibilityNodeInfo) -> Boolean = { node ->
            node.isClickable && !node.isEditable && node.contentDescription?.toString() == hexLabel
        }
        fun appRoots(): List<AccessibilityNodeInfo> {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.asSequence()
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
                .mapNotNull { it.root }
                .filter { it.packageName?.toString() == context.packageName && it.refresh() }
                .toList()
        }
        fun editorNodes(): Pair<AccessibilityNodeInfo, AccessibilityNodeInfo>? {
            val pickerLabel = context.getString(R.string.settings_style_color_picker)
            for (root in appRoots()) {
                val title = root.findVisible { it.isEditable && it.text?.toString() == "Colored" } ?: continue
                val picker = root.findVisible { it.contentDescription?.toString() == pickerLabel } ?: continue
                return title to picker
            }
            return null
        }
        fun pickerRoot(): AccessibilityNodeInfo? =
            appRoots().firstOrNull { it.findVisible(automaticNode) != null }
        fun hexRoot(): AccessibilityNodeInfo? =
            appRoots().firstOrNull { it.findVisible(hexNode) != null }
        fun dialogRoot(): AccessibilityNodeInfo? =
            appRoots().firstOrNull { root ->
                root.findVisible { it.isEditable && it.contentDescription?.toString() == hexLabel } != null
            }
        fun awaitAdvancedWindow() {
            assertTrue("Advanced sheet, Hex dialog or keyboard did not settle", until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val windows = automation.windows
                val appWindows = windows.filter { window ->
                    window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        window.root?.packageName?.toString() == context.packageName
                }
                windows.none { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true } &&
                    appWindows.none { window ->
                        window.root?.findVisible { it.isEditable && it.contentDescription?.toString() == hexLabel } != null
                    } &&
                    appWindows.any { window ->
                        window.isFocused && window.root?.findVisible { hexNode(it) && it.isFocused } != null
                    }
            })
        }
        fun windowDiagnostics(): String = buildString {
            val active = automation.rootInActiveWindow
            appendLine("activeRoot window=${active?.windowId} package=${active?.packageName}")
            automation.windows.forEach { window ->
                val bounds = Rect().also(window::getBoundsInScreen)
                appendLine("window id=${window.id} type=${window.type} layer=${window.layer} focused=${window.isFocused} active=${window.isActive} bounds=$bounds")
                val root = window.root ?: return@forEach
                var count = 0
                fun dump(node: AccessibilityNodeInfo, depth: Int) {
                    if (count++ >= 120) return
                    val nodeBounds = Rect().also(node::getBoundsInScreen)
                    appendLine("${" ".repeat(depth)}class=${node.className} text=${node.text} desc=${node.contentDescription} visible=${node.isVisibleToUser} editable=${node.isEditable} checkable=${node.isCheckable} focusable=${node.isFocusable} focused=${node.isFocused} clickable=${node.isClickable} bounds=$nodeBounds")
                    for (index in 0 until node.childCount) node.getChild(index)?.let { dump(it, depth + 1) }
                }
                dump(root, 0)
            }
        }
        fun action(root: () -> AccessibilityNodeInfo?, id: Int) {
            val label = context.getString(id)
            assertTrue("Could not click $label", until {
                root()?.findVisible { it.isClickable && it.contentDescription?.toString() == label }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
        }
        fun automatic(checked: Boolean) {
            assertTrue("Automatic switch did not reach $checked", until {
                val node = pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automaticLabel }
                    ?: return@until false
                if (node.isChecked != checked) node.performAction(AccessibilityNodeInfo.ACTION_CLICK) else true
            })
            assertTrue(until {
                pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automaticLabel }?.isChecked == checked
            })
        }
        fun openColorPicker() {
            tapDescription(context.getString(R.string.settings_style_color_picker))
            assertTrue("Color picker did not open", until { pickerRoot() != null })
        }
        fun openAdvanced() {
            assertTrue("Advanced picker did not open", until {
                val node = pickerRoot()?.findVisible { it.text?.toString() == advancedLabel } ?: return@until false
                generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
            val opened = until {
                val roots = appRoots()
                roots.any { it.findVisible(hexNode) != null } && roots.none { it.findVisible(automaticNode) != null }
            }
            assertTrue(if (opened) "" else "Advanced window or hidden-picker semantics did not settle:\n${windowDiagnostics()}", opened)
        }
        fun setHex(hex: String) {
            if (dialogRoot() == null) action(::hexRoot, R.string.drawer_color_hex)
            assertTrue("Hex editor did not accept input", until {
                dialogRoot()?.findVisible { it.isEditable && it.contentDescription?.toString() == hexLabel }?.setNodeText(hex) == true
            })
            assertTrue(until { dialogRoot()?.findVisible { it.isEditable && it.contentDescription?.toString() == hexLabel && it.text?.toString() == hex } != null })
        }
        fun finishAdvanced(cancel: Boolean) {
            action(::dialogRoot, R.string.drawer_color_set)
            awaitAdvancedWindow()
            action(::hexRoot, if (cancel) android.R.string.cancel else R.string.rename_save)
            if (cancel) {
                assertTrue(until { pickerRoot() != null })
            } else {
                assertTrue(until { findDescription(context.getString(R.string.settings_style_color_picker))?.isClickable == true })
            }
        }
        fun finishPicker(cancel: Boolean = false) {
            action(::pickerRoot, if (cancel) android.R.string.cancel else R.string.rename_save)
            assertTrue(until { findDescription(context.getString(R.string.settings_style_color_picker))?.isClickable == true })
        }
        fun recreate(scenario: ActivityScenario<SettingsActivity>) {
            var saved: Map<String, List<Any?>> = emptyMap()
            scenario.onActivity { saved = registry.performSave() }
            scenario.recreate()
            registry = SaveableStateRegistry(saved) { true }
            install(scenario)
        }
        fun editTab() {
            openOptions("Colored")
            tapText(context.getString(R.string.drawer_groups_edit))
        }
        fun copyAndReopen(name: String): DrawerTab {
            val copy = File(directory, name)
            File(directory, "groups.json").copyTo(copy)
            return DrawerGroupsStore(copy).state.value.tabs.single()
        }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            install(scenario)
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_add_tab)) != null })
            tapDescription(context.getString(R.string.drawer_groups_add_tab))
            enterTitle("Colored")
            lateinit var control: AccessibilityNodeInfo
            lateinit var controlBounds: Rect
            lateinit var titleBounds: Rect
            val editorReady = until {
                val (title, picker) = editorNodes() ?: return@until false
                control = picker
                controlBounds = Rect().also(picker::getBoundsInScreen)
                titleBounds = Rect().also(title::getBoundsInScreen)
                true
            }
            assertTrue(if (editorReady) "" else "Editor controls did not settle in one window:\n${windowDiagnostics()}", editorReady)
            assertTrue(control.isClickable)
            assertEquals("android.widget.Button", control.className?.toString())
            assertTrue(control.isFocusable)
            assertEquals(
                context.getString(R.string.settings_style_theme_default),
                AccessibilityNodeInfoCompat.wrap(control).stateDescription?.toString(),
            )
            assertTrue(controlBounds.width() >= (48 * context.resources.displayMetrics.density).toInt() - 1)
            assertTrue(controlBounds.height() >= (48 * context.resources.displayMetrics.density).toInt() - 1)
            assertTrue(controlBounds.centerX() < titleBounds.centerX())
            val focusRequested = until {
                editorNodes()?.second?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true
            }
            assertTrue(if (focusRequested) "" else "Color picker rejected focus:\n${windowDiagnostics()}", focusRequested)
            val pickerFocused = until { editorNodes()?.second?.isFocused == true }
            assertTrue(if (pickerFocused) "" else "Color picker did not receive focus:\n${windowDiagnostics()}", pickerFocused)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            assertTrue(until { pickerRoot() != null })
            automatic(false)
            finishPicker(cancel = true)
            assertTrue(store.state.value.tabs.isEmpty())
            assertEquals(
                context.getString(R.string.settings_style_theme_default),
                AccessibilityNodeInfoCompat.wrap(requireNotNull(findDescription(context.getString(R.string.settings_style_color_picker)))).stateDescription?.toString(),
            )

            openColorPicker()
            automatic(false)
            openAdvanced()
            setHex("112233")
            finishAdvanced(cancel = true)
            assertTrue(store.state.value.tabs.isEmpty())
            automatic(false)
            openAdvanced()
            action(::hexRoot, R.string.drawer_color_hex)
            assertTrue(until { dialogRoot()?.findVisible { it.isEditable && it.text?.toString() == "ffffff" } != null })
            setHex("FF0000")
            recreate(scenario)
            assertTrue(until { dialogRoot()?.findVisible { it.isEditable && it.text?.toString() == "FF0000" } != null })
            finishAdvanced(cancel = false)

            recreate(scenario)
            assertTrue(until {
                findDescription(context.getString(R.string.settings_style_color_picker))?.let {
                    AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString()
                } == context.getString(R.string.settings_style_color_value, "#FF0000")
            })
            assertEquals(
                context.getString(R.string.settings_style_color_value, "#FF0000"),
                AccessibilityNodeInfoCompat.wrap(requireNotNull(findDescription(context.getString(R.string.settings_style_color_picker)))).stateDescription?.toString(),
            )
            tapText(context.getString(R.string.drawer_groups_add))
            assertTrue(until { store.state.value.tabs.singleOrNull()?.color == 0xFFFF0000.toInt() })
            val id = store.state.value.tabs.single().id
            store.update { current ->
                current.copy(tabs = current.tabs.map { if (it.id == id) it.copy(apps = listOf(work)) else it })
            }
            assertEquals(0xFFFF0000.toInt(), copyAndReopen("red.json").color)

            editTab()
            openColorPicker()
            automatic(true)
            finishPicker(cancel = true)
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_options, "Colored")) != null })
            assertEquals(0xFFFF0000.toInt(), store.state.value.tabs.single().color)

            editTab()
            openColorPicker()
            openAdvanced()
            setHex("0033FF")
            finishAdvanced(cancel = true)
            finishPicker(cancel = true)
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_options, "Colored")) != null })
            assertEquals(0xFFFF0000.toInt(), store.state.value.tabs.single().color)

            editTab()
            openColorPicker()
            automatic(true)
            finishPicker()
            tapText(context.getString(R.string.drawer_groups_cancel))
            assertEquals(0xFFFF0000.toInt(), store.state.value.tabs.single().color)

            editTab()
            openColorPicker()
            automatic(true)
            finishPicker()
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.tabs.single().color == null })
            val reopened = copyAndReopen("automatic.json")
            assertEquals(id, reopened.id)
            assertEquals(listOf(work), reopened.apps)
            assertEquals(null, reopened.color)

            editTab()
            openColorPicker()
            automatic(false)
            recreate(scenario)
            assertTrue(until { pickerRoot() != null })
            assertTrue(until {
                pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automaticLabel }?.isChecked == false
            })
            finishPicker()
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.tabs.single().color == android.graphics.Color.WHITE })
            assertEquals(listOf(work), store.state.value.tabs.single().apps)
        }
    }

    @Test
    fun folderColorDraftsRestoreCancelAndCommitThroughSelectApps() {
        var registry = SaveableStateRegistry(null) { true }
        val unavailable = AppKey("missing.app", "Main", 11, "saved-action")
        val category = DrawerSmartCategory.GAMES
        val baseline: Map<DrawerSmartCategory, Collection<AppKey>> = DrawerSmartCategory.entries.associateWith {
            if (it == category) listOf(personal) else emptyList()
        }
        store.update { groups -> groups.copy(folders = groups.folders.map {
            if (it.id == category.folderId) it.copy(includedApps = listOf(unavailable), excludedApps = listOf(work)) else it
        }) }
        fun install(scenario: ActivityScenario<SettingsActivity>) {
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(
                        LocalContext provides isolated,
                        LocalSaveableStateRegistry provides registry,
                    ) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsContent(
                                store = store, profileSource = profileSource, apps = apps.value,
                                availableSerials = setOf(10L, 11L), hasWorkProfile = true,
                                personalSerial = 10L, profilesAvailable = true, discovered = baseline,
                                metadataComplete = true, onRetryDiscovery = {}, onBack = {},
                                onConvert = { _, _ -> },
                            )
                        }
                    }
                }
            }
        }
        fun recreate(scenario: ActivityScenario<SettingsActivity>) {
            var saved: Map<String, List<Any?>> = emptyMap()
            scenario.onActivity { saved = registry.performSave() }
            scenario.recreate()
            registry = SaveableStateRegistry(saved) { true }
            install(scenario)
        }
        val automatic = context.getString(R.string.drawer_color_automatic)
        fun pickerRoot(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.asSequence()
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
                .mapNotNull { it.root }
                .filter { it.packageName?.toString() == context.packageName && it.refresh() }
                .firstOrNull { root -> root.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic } != null }
        }
        fun openPicker() {
            tapDescription(context.getString(R.string.settings_style_color_picker))
            assertTrue("Color picker did not open", until { pickerRoot() != null })
        }
        fun setAutomatic(value: Boolean) {
            assertTrue("Automatic did not reach $value", until {
                val node = pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic }
                    ?: return@until false
                if (node.isChecked != value) node.performAction(AccessibilityNodeInfo.ACTION_CLICK) else true
            })
            assertTrue(until {
                pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic }?.isChecked == value
            })
        }
        fun selectColor(hex: String) {
            val description = context.getString(R.string.settings_style_color_value, hex)
            assertTrue("Could not select $hex", until {
                pickerRoot()?.findVisible { it.isClickable && it.contentDescription?.toString() == description }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
            assertTrue(until {
                pickerRoot()?.findVisible { it.contentDescription?.toString() == description }?.isChecked == true
            })
        }
        fun finishPicker(save: Boolean) {
            val label = context.getString(if (save) R.string.rename_save else android.R.string.cancel)
            assertTrue("Could not close picker", until {
                pickerRoot()?.findVisible { it.isClickable && it.contentDescription?.toString() == label }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
            assertTrue(until { findDescription(context.getString(R.string.settings_style_color_picker))?.isClickable == true })
        }
        fun assertDraft(value: String) {
            assertTrue(until {
                findDescription(context.getString(R.string.settings_style_color_picker))?.let {
                    AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString()
                } == value
            })
        }
        fun editFolder(title: String) {
            openOptions(title)
            tapText(context.getString(R.string.drawer_groups_edit))
        }
        fun reopened(): DrawerGroupsStore {
            val copy = File(directory, "folder-colors-${UUID.randomUUID()}.json")
            File(directory, "groups.json").copyTo(copy)
            return DrawerGroupsStore(copy)
        }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            install(scenario)
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_add_folder)) != null })
            tapDescription(context.getString(R.string.drawer_groups_add_folder))
            enterTitle("Colored folder")
            assertDraft(context.getString(R.string.settings_style_theme_default))
            openPicker()
            setAutomatic(false)
            selectColor("#D32F2F")
            recreate(scenario)
            assertTrue(until { pickerRoot() != null })
            val red = context.getString(R.string.settings_style_color_value, "#D32F2F")
            assertTrue(until { pickerRoot()?.findVisible { it.contentDescription?.toString() == red }?.isChecked == true })
            finishPicker(save = true)
            recreate(scenario)
            assertDraft(red)
            tapText(context.getString(R.string.drawer_groups_cancel))
            assertTrue(store.state.value.folders.none { it.title == "Colored folder" })

            tapDescription(context.getString(R.string.drawer_groups_add_folder))
            enterTitle("Colored folder")
            assertDraft(context.getString(R.string.settings_style_theme_default))
            openPicker()
            setAutomatic(false)
            selectColor("#D32F2F")
            finishPicker(save = true)
            tapText(context.getString(R.string.drawer_groups_add))
            assertTrue(until { store.state.value.folders.any { it.title == "Colored folder" && it.color == 0xFFD32F2F.toInt() } })
            val id = store.state.value.folders.first { it.title == "Colored folder" }.id
            assertEquals(0xFFD32F2F.toInt(), reopened().state.value.folders.first { it.id == id }.color)
            store.update { groups -> groups.copy(folders = groups.folders.map {
                if (it.id == id) it.copy(includedApps = listOf(personal, unavailable)) else it
            }) }

            editFolder("Colored folder")
            assertDraft(red)
            openPicker()
            assertTrue(until { pickerRoot()?.findVisible { it.contentDescription?.toString() == red }?.isChecked == true })
            setAutomatic(true)
            finishPicker(save = false)
            assertDraft(red)
            openPicker()
            setAutomatic(true)
            finishPicker(save = true)
            tapText(context.getString(R.string.drawer_groups_cancel))
            assertEquals(0xFFD32F2F.toInt(), store.state.value.folders.first { it.id == id }.color)

            editFolder("Colored folder")
            openPicker()
            setAutomatic(true)
            finishPicker(save = true)
            selectApps()
            assertTrue(until { store.state.value.folders.first { it.id == id }.color == null })
            tapText(context.getString(R.string.drawer_groups_work_profile))
            assertTrue(until { store.state.value.folders.first { it.id == id }.includedApps == listOf(personal, unavailable, work) })
            back()
            assertEquals(store.state.value.folders.first { it.id == id }, reopened().state.value.folders.first { it.id == id })

            val games = context.getString(R.string.drawer_group_games)
            editFolder(games)
            assertDraft(context.getString(R.string.settings_style_theme_default))
            openPicker()
            setAutomatic(false)
            selectColor("#009688")
            finishPicker(save = true)
            selectApps()
            assertTrue(until { store.state.value.folders.first { it.id == category.folderId }.color == 0xFF009688.toInt() })
            tapText(context.getString(R.string.drawer_groups_work_profile))
            assertTrue(until {
                val folder = store.state.value.folders.first { it.id == category.folderId }
                folder.includedApps == listOf(unavailable, work) && folder.excludedApps.isEmpty()
            })
            back()
            val smart = reopened().state.value.folders.first { it.id == category.folderId }
            assertEquals(null, smart.title)
            assertEquals(0xFF009688.toInt(), smart.color)
            assertEquals(listOf(unavailable, work), smart.includedApps)

            editFolder(games)
            assertDraft(context.getString(R.string.settings_style_color_value, "#009688"))
            openPicker()
            assertTrue(until {
                pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic }?.isChecked == false
            })
            val teal = context.getString(R.string.settings_style_color_value, "#009688")
            assertTrue(until { pickerRoot()?.findVisible { it.contentDescription?.toString() == teal }?.isChecked == true })
            setAutomatic(true)
            finishPicker(save = true)
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.folders.first { it.id == category.folderId }.color == null })
            assertEquals(listOf(unavailable, work), reopened().state.value.folders.first { it.id == category.folderId }.includedApps)
        }
    }

    @Test
    fun workRowFollowsKnownProfilesWithoutLosingSavedWorkOrMisclassifyingOtherProfiles() {
        val other = 12L
        val access = AtomicReference(DrawerProfileAccess(setOf(10L), true, personalSerial = 10L))
        val source = SettingsProfileSource(DrawerProfileLifecycle(), { access.get() })
        val refresh = mutableStateOf(true)
        val savedWork = DrawerTab(title = "Saved", apps = listOf(work))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalSettingsProfileSource provides source) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsScreen(
                                store = store, apps = apps.value, hasWorkProfile = false,
                                catalogueReady = false, profilesAvailable = refresh.value, onBack = {},
                            )
                        }
                    }
                }
            }
            val workTitle = context.getString(R.string.drawer_tab_work)
            assertTrue(until { 10L in store.state.value.knownProfileSerials })
            assertTrue(findText(workTitle) == null)

            access.set(DrawerProfileAccess(setOf(10L, 11L), true, personalSerial = 10L, workSerial = 11L))
            scenario.onActivity { refresh.value = false }
            assertTrue(until { findText(workTitle) != null && 11L in store.state.value.knownProfileSerials })
            assertTrue(until { 11L in store.state.value.knownWorkProfileSerials })
            store.addTab(savedWork)
            access.set(DrawerProfileAccess(setOf(10L), false, reportedSerials = setOf(10L, 11L), quietSerials = setOf(11L), personalSerial = 10L, inventoryComplete = true, workSerial = 11L))
            scenario.onActivity { refresh.value = true }
            assertTrue(until { findText(context.getString(R.string.drawer_groups_work_unavailable)) != null })
            assertEquals(listOf(work), store.state.value.tabs.single { it.id == savedWork.id }.apps)

            access.set(DrawerProfileAccess(setOf(10L), false, reportedSerials = setOf(10L), personalSerial = 10L, inventoryComplete = true))
            scenario.onActivity { refresh.value = false }
            assertTrue(until { findText(workTitle) != null && findText(context.getString(R.string.drawer_groups_work_unavailable)) != null })
            assertEquals(listOf(work), store.state.value.tabs.single { it.id == savedWork.id }.apps)
        }

        val reopenedFile = File(directory, "reopened-groups.json")
        File(directory, "groups.json").copyTo(reopenedFile)
        val reopenedStore = DrawerGroupsStore(reopenedFile)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalSettingsProfileSource provides source) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsScreen(reopenedStore, apps.value, false, false, true, onBack = {})
                        }
                    }
                }
            }
            assertTrue(until { findText(context.getString(R.string.drawer_groups_work_unavailable)) != null })
            assertEquals(listOf(work), reopenedStore.state.value.tabs.single { it.id == savedWork.id }.apps)
        }

        val otherStore = DrawerGroupsStore(File(directory, "other-groups.json"))
        otherStore.addTab(DrawerTab(title = "Personal sample", apps = listOf(personal)))
        otherStore.update { it.copy(knownProfileSerials = listOf(10L, other)) }
        val otherAccess = AtomicReference(DrawerProfileAccess(setOf(10L), false, reportedSerials = setOf(10L), personalSerial = 10L, inventoryComplete = true, nonWorkSerials = setOf(other)))
        val otherSource = SettingsProfileSource(DrawerProfileLifecycle(), { otherAccess.get() })
        val otherRefresh = mutableStateOf(true)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalSettingsProfileSource provides otherSource) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsScreen(otherStore, apps.value, false, false, otherRefresh.value, onBack = {})
                        }
                    }
                }
            }
            assertTrue(until { findText("Calendar") != null })
            assertTrue(findText(context.getString(R.string.drawer_tab_work)) == null)
            otherAccess.set(DrawerProfileAccess(emptySet(), false, reportedSerials = setOf(10L), personalSerial = 10L, inventoryComplete = false))
            scenario.onActivity { otherRefresh.value = false }
            assertTrue(until { findText("Calendar") == null })
            assertTrue(findText(context.getString(R.string.drawer_tab_work)) == null)
            assertEquals(listOf(10L, other), otherStore.state.value.knownProfileSerials)
            assertTrue(otherStore.state.value.knownWorkProfileSerials.isEmpty())
        }

        val legacyStore = DrawerGroupsStore(File(directory, "legacy-groups.json"))
        legacyStore.addTab(DrawerTab(title = "Legacy", apps = listOf(personal, work)))
        val personalOnly = SettingsProfileSource(DrawerProfileLifecycle(), {
            DrawerProfileAccess(setOf(10L), false, reportedSerials = setOf(10L), personalSerial = 10L, inventoryComplete = true)
        })
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalSettingsProfileSource provides personalOnly) {
                        VesnaTheme(dark = false) {
                            DrawerGroupsScreen(legacyStore, apps.value, false, false, true, onBack = {})
                        }
                    }
                }
            }
            assertTrue(until { findText(context.getString(R.string.drawer_groups_profile_unknown)) != null })
            assertTrue(until { findText("Calendar") != null })
            assertTrue(findText(context.getString(R.string.drawer_tab_work)) == null)
            assertTrue(legacyStore.state.value.knownWorkProfileSerials.isEmpty())
            assertEquals(listOf(personal, work), legacyStore.state.value.tabs.single().apps)
        }
    }

    @Test
    fun hiddenWorkRowDoesNotBlockVisibleTabReordering() {
        val tab = DrawerTab(title = "Team")
        store.addTab(tab)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerGroupsContent(
                            store = store, apps = emptyList(), availableSerials = setOf(10L),
                            hasWorkProfile = false, personalSerial = 10L, profilesAvailable = true,
                            discovered = DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() },
                            metadataComplete = true, onRetryDiscovery = {}, onBack = {}, onConvert = { _, _ -> },
                        )
                    }
                }
            }
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_options, "Team")) != null })
            assertTrue(findText(context.getString(R.string.drawer_tab_work)) == null)
            openOptions("Team")
            tapText(context.getString(R.string.drawer_groups_move_up))
            assertTrue(until { store.state.value.orderedTabIds == listOf(tab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID) })
            assertEquals(tab.id, store.state.value.tabs.single().id)
        }
    }

    @Test
    fun disabledFolderKeepsAnAccessibleStateAndUsableOptions() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Rtl,
                        LocalDensity provides Density(density.density, 1.4f),
                    ) {
                        VesnaTheme(dark = true) {
                            DrawerGroupsContent(
                                store = store, profileSource = profileSource, apps = apps.value,
                                availableSerials = setOf(10L, 11L), hasWorkProfile = true,
                                personalSerial = 10L, profilesAvailable = true,
                                discovered = DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() },
                                metadataComplete = true, onRetryDiscovery = {}, onBack = {}, onConvert = { _, _ -> },
                            )
                        }
                    }
                }
            }
            val title = context.getString(R.string.drawer_group_games)
            val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
            val options = requireNotNull(reveal(true) {
                val label = findDescription(context.getString(R.string.drawer_groups_options, title))
                generateSequence(label) { it.parent }.firstOrNull { it.isClickable && it.isVisibleToUser }?.takeIf {
                    val bounds = Rect().also(it::getBoundsInScreen)
                    bounds.width() >= minimum && bounds.height() >= minimum
                }
            })
            val bounds = Rect().also(options::getBoundsInScreen)
            assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
            val titleBounds = Rect().also(requireNotNull(findText(title))::getBoundsInScreen)
            assertTrue(bounds.centerX() < titleBounds.centerX())
            val row = generateSequence(findText(title)) { it.parent }.firstOrNull {
                AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == context.getString(R.string.settings_wallpaper_scroll_off)
            }
            assertTrue(row != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_disabled)) == null)
            assertTrue(until {
                val label = findDescription(context.getString(R.string.drawer_groups_options, title))
                generateSequence(label) { it.parent }.firstOrNull { it.isClickable && it.isEnabled && it.isVisibleToUser }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
            tapText(context.getString(R.string.drawer_groups_enable))
            assertTrue(until { store.state.value.folders.single { it.smartCategory == DrawerSmartCategory.GAMES }.enabled })
            awaitGroupsList()
            assertTrue(reveal(true) { findText(title) } != null)
            assertTrue(until {
                generateSequence(findText(title)) { it.parent }.any {
                    AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == context.getString(R.string.settings_wallpaper_scroll_on)
                }
            })
        }
    }

    @Test
    fun unnamedFolderCanBeCreatedReopenedRenamedAndDeleted() {
        launch().use {
            val unnamed = context.getString(R.string.drawer_folder_unnamed)
            val smartTitles = store.state.value.folders.filter { it.smartCategory != null }.associate { it.id to it.title }
            fun awaitGroups() {
                assertTrue("The groups list did not return", until {
                    find { it.isScrollable } != null && find { it.isEditable } == null &&
                        findDescription(context.getString(R.string.drawer_groups_back_drawer)) != null
                })
            }
            tapDescription(context.getString(R.string.drawer_groups_add_folder))
            val field = requireNotNull(reveal(true) { find { it.isEditable } })
            assertTrue(field.text.isNullOrEmpty() || field.isShowingHintText)
            tapText(context.getString(R.string.drawer_groups_add))
            assertTrue(until { store.state.value.folders.any { it.smartCategory == null && it.title == "" } })
            awaitGroups()
            val id = store.state.value.folders.single { it.smartCategory == null && it.title == "" }.id
            assertTrue(reveal(true) { findDescription(context.getString(R.string.drawer_groups_options, unnamed)) } != null)
            assertTrue("An unnamed folder must not paint a replacement title", findText(unnamed) == null)
            assertTrue("The unnamed row needs an accessible label", findDescription(unnamed) != null)

            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_edit))
            assertTrue(until {
                find { it.isEditable }?.let { it.text.isNullOrEmpty() || it.isShowingHintText } == true
            })
            tapText(context.getString(R.string.drawer_groups_ok))
            awaitGroups()
            assertTrue(reveal(true) { findDescription(context.getString(R.string.drawer_groups_options, unnamed)) } != null)
            assertEquals("", store.state.value.folders.single { it.id == id }.title)

            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_edit))
            enterTitle("Discarded")
            tapText(context.getString(R.string.drawer_groups_cancel))
            awaitGroups()
            assertTrue(reveal(true) { findDescription(context.getString(R.string.drawer_groups_options, unnamed)) } != null)
            assertEquals("", store.state.value.folders.single { it.id == id }.title)

            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_edit))
            enterTitle("Named folder")
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.folders.single { it.id == id }.title == "Named folder" })
            awaitGroups()
            openOptions("Named folder")
            tapText(context.getString(R.string.drawer_groups_edit))
            enterTitle("")
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.folders.single { it.id == id }.title == "" })
            awaitGroups()

            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_delete))
            awaitDeletion(unnamed)
            tapText(context.getString(R.string.drawer_groups_cancel))
            awaitGroups()
            assertTrue(store.state.value.folders.any { it.id == id && it.title == "" })
            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_delete))
            confirmDeletion(unnamed)
            assertTrue(until { store.state.value.folders.none { it.id == id } })
            assertEquals(smartTitles, store.state.value.folders.filter { it.smartCategory != null }.associate { it.id to it.title })
        }
    }

    @Test
    fun firstCustomTabShowsHiddenTabBarButCancellationAndExistingPlacementsArePreserved() {
        val preferences = DrawerPreferences(context)
        val unnamed = context.getString(R.string.drawer_tab_unnamed)
        for (placement in DrawerTabBarPlacement.entries) {
            store = DrawerGroupsStore(File(directory, "placement-${placement.preferenceValue}.json"))
            preferences.tabBarPlacement = placement
            launch(isolatePreferences = false).use {
                tapDescription(context.getString(R.string.drawer_groups_add_tab))
                tapText(context.getString(R.string.drawer_groups_cancel))
                assertTrue(until { findDescription(context.getString(R.string.drawer_groups_add_tab)) != null })
                assertTrue(store.state.value.tabs.isEmpty())
                assertEquals(placement, preferences.tabBarPlacement)

                tapDescription(context.getString(R.string.drawer_groups_add_tab))
                val title = requireNotNull(reveal(true) { find { it.isEditable } })
                assertTrue(title.text.isNullOrEmpty() || title.isShowingHintText)
                tapText(context.getString(R.string.drawer_groups_add))
                val expected = if (placement == DrawerTabBarPlacement.NONE) DrawerTabBarPlacement.TOP else placement
                assertTrue(until {
                    store.state.value.tabs.singleOrNull()?.title == "" && preferences.tabBarPlacement == expected
                })
                assertTrue(until { findDescription(context.getString(R.string.drawer_groups_add_tab)) != null })
                openOptions(unnamed)
                tapText(context.getString(R.string.drawer_groups_delete))
                confirmDeletion(unnamed)
                assertTrue(until { store.state.value.tabs.isEmpty() })
                assertEquals(expected, preferences.tabBarPlacement)
            }
        }
    }

    @Test
    fun unnamedTabCanBeCreatedReopenedRenamedAndDeleted() {
        launch().use {
            val unnamed = context.getString(R.string.drawer_tab_unnamed)
            tapDescription(context.getString(R.string.drawer_groups_add_tab))
            val field = requireNotNull(reveal(true) { find { it.isEditable } })
            assertTrue(field.text.isNullOrEmpty() || field.isShowingHintText)
            tapText(context.getString(R.string.drawer_groups_add))
            assertTrue(until { store.state.value.tabs.singleOrNull()?.title == "" })
            val id = store.state.value.tabs.single().id
            awaitGroupsList()
            assertTrue(reveal(true) { findDescription(context.getString(R.string.drawer_groups_options, unnamed)) } != null)
            assertTrue("An unnamed tab must not paint a replacement title", findText(unnamed) == null)
            assertTrue("The unnamed row needs an accessible label", findDescription(unnamed) != null)

            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_edit))
            assertTrue(until {
                find { it.isEditable }?.let { it.text.isNullOrEmpty() || it.isShowingHintText } == true
            })
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_options, unnamed)) != null })
            assertTrue(until { store.state.value.tabs.singleOrNull()?.let { it.id == id && it.title == "" } == true })

            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_edit))
            enterTitle("Discarded")
            tapText(context.getString(R.string.drawer_groups_cancel))
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_options, unnamed)) != null })
            assertEquals("", store.state.value.tabs.single().title)

            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_edit))
            enterTitle("Named")
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.tabs.singleOrNull()?.let { it.id == id && it.title == "Named" } == true })

            openOptions("Named")
            tapText(context.getString(R.string.drawer_groups_edit))
            enterTitle("")
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.tabs.singleOrNull()?.let { it.id == id && it.title == "" } == true })
            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_delete))
            awaitDeletion(unnamed)
            tapText(context.getString(R.string.drawer_groups_cancel))
            assertTrue(store.state.value.tabs.any { it.id == id && it.title == "" })
            openOptions(unnamed)
            tapText(context.getString(R.string.drawer_groups_delete))
            confirmDeletion(unnamed)
            assertTrue(until { store.state.value.tabs.none { it.id == id } })
        }
    }

    @Test
    fun tabCreationEditingReorderDeletionAndPausedProfileSelection() {
        launch().use { scenario ->
            tapDescription(context.getString(R.string.drawer_groups_add_tab))
            enterTitle("Team")
            tapText(context.getString(R.string.drawer_groups_keep_main))
            tapText(context.getString(R.string.drawer_groups_add))
            assertTrue(until { store.state.value.tabs.singleOrNull()?.title == "Team" })
            val tabId = store.state.value.tabs.single().id
            assertTrue(store.state.value.tabs.single().keepAppsInMain)

            openOptions("Team")
            selectApps()
            tapText(context.getString(R.string.drawer_groups_personal_profile))
            tapText(context.getString(R.string.drawer_groups_work_profile))
            assertTrue(until { store.state.value.tabs.single().apps.toSet() == setOf(personal, work) })
            scenario.onActivity { apps.value = listOf(LauncherApp(personal, "Calendar")) }
            tapText(context.getString(R.string.drawer_groups_personal_profile))
            assertTrue(until { store.state.value.tabs.single().apps == listOf(work) })
            scenario.onActivity { apps.value = listOf(LauncherApp(personal, "Calendar"), LauncherApp(work, "Calendar")) }
            assertTrue(until { generateSequence(findText(context.getString(R.string.drawer_groups_work_profile))) { it.parent }.firstOrNull { it.isCheckable }?.isChecked == true })
            scenario.onActivity { personalSerial.value = null }
            assertTrue(until { findText(context.getString(R.string.drawer_groups_profile_unknown)) != null })
            scenario.onActivity { personalSerial.value = 10 }
            back()

            openOptions("Team")
            tapText(context.getString(R.string.drawer_groups_edit))
            enterTitle("Renamed")
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.tabs.single().title == "Renamed" })
            repeat(2) {
                openOptions("Renamed")
                tapText(context.getString(R.string.drawer_groups_move_up))
            }
            assertTrue(until { store.state.value.orderedTabIds == listOf(tabId, DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID) })
            openOptions("Renamed")
            tapText(context.getString(R.string.drawer_groups_delete))
            awaitDeletion("Renamed")
            tapText(context.getString(R.string.drawer_groups_cancel))
            assertTrue(store.state.value.tabs.any { it.id == tabId })
            openOptions("Renamed")
            tapText(context.getString(R.string.drawer_groups_delete))
            confirmDeletion("Renamed")
            assertTrue(until { store.state.value.tabs.isEmpty() })
            assertEquals(listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), store.state.value.orderedTabIds)
        }
    }

    @Test
    fun unavailableWorkProfileNeverAppearsInThePickerAndReturnsWithoutLosingMembership() {
        val tab = DrawerTab(title = "Profiles", apps = listOf(personal, work))
        store.addTab(tab)
        launch().use { scenario ->
            scenario.onActivity { profilesAvailable.value = false }
            openOptions("Profiles")
            selectApps()
            val personalLabel = context.getString(R.string.drawer_groups_personal_profile)
            val workLabel = context.getString(R.string.drawer_groups_work_profile)
            assertTrue("Personal app is not reachable", reveal(true) { findText(personalLabel) } != null)
            var reachedEnd = false
            for (step in 0 until 20) {
                assertTrue("Unavailable work app is visible", findText(workLabel) == null)
                val scroller = find { it.isScrollable }
                if (scroller?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) != true) {
                    reachedEnd = true
                    break
                }
                automation.waitForIdle(100, 2_000)
            }
            assertTrue("Could not inspect the end of the picker", reachedEnd)
            assertEquals(listOf(personal, work), store.state.value.tabs.first { it.id == tab.id }.apps)

            scenario.onActivity { profilesAvailable.value = true }
            assertTrue("Work app did not become reachable", reveal(true) { findText(workLabel) } != null)
            assertEquals(listOf(personal, work), store.state.value.tabs.first { it.id == tab.id }.apps)
        }
    }

    @Test
    fun otherExclusiveTabHidesOnlyItsProfileCopyAndKeepsUnavailableSelections() {
        val unavailable = AppKey("missing.app", "Main", 11)
        val first = DrawerTab(title = "Exclusive", apps = listOf(personal))
        val second = DrawerTab(title = "Other", apps = listOf(unavailable))
        store.addTab(first)
        store.addTab(second)
        launch().use {
            openOptions("Other")
            selectApps()
            assertTrue(until { findText(context.getString(R.string.drawer_groups_work_profile)) != null })
            assertTrue(findText(context.getString(R.string.drawer_groups_personal_profile)) == null)
            assertEquals(listOf(unavailable), store.state.value.tabs.first { it.id == second.id }.apps)
            back()

            openOptions("Exclusive", forward = false)
            tapText(context.getString(R.string.drawer_groups_edit))
            tapText(context.getString(R.string.drawer_groups_keep_main))
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.tabs.first { it.id == first.id }.keepAppsInMain })
            openOptions("Other")
            selectApps()
            tapText(context.getString(R.string.drawer_groups_personal_profile))
            assertTrue(until { personal in store.state.value.tabs.first { it.id == second.id }.apps })
            val saved = store.state.value
            assertTrue(unavailable in saved.tabs.first { it.id == second.id }.apps)
            assertTrue(personal in saved.tabs.first { it.id == first.id }.apps)
            assertFalse(personal in saved.mainTabApps(listOf(personal, work), emptyMap()))
        }
    }

    @Test
    fun emptyFolderCanBeReferencedSelectedAndConvertedWithoutLosingMembers() {
        launch().use {
            tapDescription(context.getString(R.string.drawer_groups_add_folder))
            enterTitle("Tools")
            tapText(context.getString(R.string.drawer_groups_add))
            assertTrue(until { store.state.value.folders.any { it.title == "Tools" } })
            val folderId = store.state.value.folders.first { it.title == "Tools" }.id
            assertTrue(store.state.value.folders.first { it.id == folderId }.includedApps.isEmpty())

            tapDescription(context.getString(R.string.drawer_groups_add_tab), forward = false)
            enterTitle("Team")
            tapText(context.getString(R.string.drawer_groups_add))
            assertTrue(until { store.state.value.tabs.any { it.title == "Team" } })
            openOptions("Team", forward = false)
            selectApps()
            tapText("Tools")
            assertTrue(until { folderId in store.state.value.tabs.single().folderIds })
            back()

            openOptions("Tools")
            selectApps()
            tapText(context.getString(R.string.drawer_groups_work_profile))
            assertTrue(until { store.state.value.folders.first { it.id == folderId }.includedApps == listOf(work) })
            back()
            openOptions("Tools")
            tapText(context.getString(R.string.drawer_groups_convert))
            assertTrue(until { store.state.value.tabs.any { it.id == folderId } })
            val groups = store.state.value
            assertFalse(groups.folders.any { it.id == folderId })
            assertEquals(listOf(work), groups.tabs.first { it.title == "Team" }.apps)
            assertTrue(groups.tabs.first { it.title == "Team" }.folderIds.isEmpty())
            assertEquals(listOf(work), groups.tabs.first { it.id == folderId }.apps)
        }
    }

    @Test
    fun smartFolderEnableOverridesAndConversionUseTheDiscoveredBaseline() {
        launch().use { scenario ->
            val category = DrawerSmartCategory.GAMES
            val games = context.getString(R.string.drawer_group_games)
            scenario.onActivity { catalogueReady.value = false }
            openOptions(games)
            assertTrue(until {
                generateSequence(findText(context.getString(R.string.drawer_groups_convert))) { it.parent }
                    .any { !it.isEnabled }
            })
            back()
            scenario.onActivity {
                catalogueReady.value = true
                metadataComplete.value = false
            }
            openOptions(games)
            assertTrue(until {
                generateSequence(findText(context.getString(R.string.drawer_groups_convert))) { it.parent }
                    .any { !it.isEnabled }
            })
            back()
            awaitGroupsList()
            assertTrue(reveal(true) { findDescription(context.getString(R.string.drawer_groups_options, games)) } != null)
            assertTrue(until {
                findDescription(context.getString(R.string.drawer_groups_options, games)) != null &&
                    find { it.isScrollable } != null
            })
            tap({ findText(context.getString(R.string.drawer_groups_retry)) }, context.getString(R.string.drawer_groups_retry), forward = false)
            assertTrue(until { metadataComplete.value })
            scenario.onActivity {
                profilesAvailable.value = false
            }
            openOptions(games)
            assertTrue(until {
                generateSequence(findText(context.getString(R.string.drawer_groups_convert))) { it.parent }
                    .any { !it.isEnabled }
            })
            back()
            scenario.onActivity { profilesAvailable.value = true }
            openOptions(games)
            tapText(context.getString(R.string.drawer_groups_enable))
            assertTrue(until { store.state.value.folders.first { it.id == category.folderId }.enabled })
            openOptions(games)
            tapText(context.getString(R.string.drawer_groups_disable))
            assertTrue(until { !store.state.value.folders.first { it.id == category.folderId }.enabled })
            openOptions(games)
            tapText(context.getString(R.string.drawer_groups_enable))
            assertTrue(until { store.state.value.folders.first { it.id == category.folderId }.enabled })
            openOptions(games)
            selectApps()
            tapText(context.getString(R.string.drawer_groups_personal_profile))
            tapText(context.getString(R.string.drawer_groups_work_profile))
            assertTrue(until {
                val folder = store.state.value.folders.first { it.id == category.folderId }
                folder.excludedApps == listOf(personal) && folder.includedApps == listOf(work)
            })
            scenario.onActivity { metadataComplete.value = false }
            val retry = context.getString(R.string.drawer_groups_retry)
            assertTrue(until { findText(retry) != null })
            tapText(retry)
            assertTrue(until { findText(context.getString(R.string.drawer_groups_work_profile)) != null })
            scenario.onActivity { apps.value = listOf(LauncherApp(personal, "Calendar")) }
            assertEquals(listOf(work), store.state.value.folders.first { it.id == category.folderId }.includedApps)
            scenario.onActivity { apps.value = listOf(LauncherApp(personal, "Calendar"), LauncherApp(work, "Calendar")) }
            back()
            openOptions(games)
            tapText(context.getString(R.string.drawer_groups_convert))
            assertTrue(until { store.state.value.tabs.any { it.id == category.folderId } })
            assertEquals(listOf(work), store.state.value.tabs.first { it.id == category.folderId }.apps)
        }
    }

    @Test
    fun masterSwitchIsAccessibleInDarkRtlAndPersistsItsReset() {
        val category = DrawerSmartCategory.GAMES
        store.update { groups -> groups.copy(folders = groups.folders.map {
            if (it.smartCategory == category) it.copy(enabled = true, includedApps = listOf(work)) else it
        }) }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        VesnaTheme(dark = true) { SmartFoldersSetting(store) }
                    }
                }
            }
            val label = context.getString(R.string.settings_smart_folders)
            fun control(): AccessibilityNodeInfo? = find {
                it.isClickable && it.isCheckable &&
                    it.findVisible { child ->
                        child.text?.toString()?.contains(label) == true ||
                            child.contentDescription?.toString()?.contains(label) == true
                    } != null
            }
            assertTrue(until { control()?.isChecked == true })
            val node = requireNotNull(control())
            val roleId = context.resources.getIdentifier("switch_role", "string", context.packageName)
            val switchRole = if (roleId != 0) context.getString(roleId) else null
            assertTrue(node.findVisible { child ->
                child.className?.toString() == "android.widget.Switch" ||
                    (switchRole != null && AccessibilityNodeInfoCompat.wrap(child).roleDescription?.toString() == switchRole)
            } != null)
            val bounds = Rect().also(node::getBoundsInScreen)
            val minimum = (48 * context.resources.displayMetrics.density).toInt()
            assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
            assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
            assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !store.state.value.smartFoldersEnabled && control()?.isChecked == false })
            assertTrue(store.state.value.folders.single { it.smartCategory == category }.enabled)

            assertTrue(requireNotNull(control()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { store.state.value.smartFoldersEnabled && control()?.isChecked == true })
            val saved = store.state.value.folders.single { it.smartCategory == category }
            assertFalse(saved.enabled)
            assertEquals(listOf(work), saved.includedApps)
            val copy = File(directory, "switch-reopened.json")
            File(directory, "groups.json").copyTo(copy)
            assertEquals(store.state.value, DrawerGroupsStore(copy).state.value)
        }
    }

    @Test
    fun settingsSearchOpensGroupsAndBackReturnsThroughAppDrawer() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val title = context.getString(R.string.drawer_groups_title)
            assertTrue(until { find { node -> node.isEditable }?.setNodeText(title) == true })
            var statusAppearance = false
            var navigationAppearance = false
            scenario.onActivity { activity ->
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                statusAppearance = controller.isAppearanceLightStatusBars
                navigationAppearance = controller.isAppearanceLightNavigationBars
            }
            tap({ find { node -> !node.isEditable && node.text?.toString()?.split('\n')?.contains(title) == true } }, title)
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_add_tab)) != null })
            scenario.onActivity { activity ->
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                val style = SurfaceStylePreferences(context).get(StyleSurface.SETTINGS)
                if (style.surface == null && style.accent == null) {
                    assertFalse(controller.isAppearanceLightStatusBars)
                    assertEquals(navigationAppearance, controller.isAppearanceLightNavigationBars)
                }
            }
            back()
            assertTrue(until { findText(context.getString(R.string.settings_app_drawer)) != null })
            scenario.onActivity { activity ->
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                assertEquals(statusAppearance, controller.isAppearanceLightStatusBars)
                assertEquals(navigationAppearance, controller.isAppearanceLightNavigationBars)
            }
            back()
            assertTrue(until { find { node -> node.isEditable } != null })
        }
    }

    @Test
    fun directFolderPickerPersistsOnlyThatFolderAndPreservesUnavailableProfiles() {
        val unavailable = AppKey("missing.app", "Main", 11)
        val target = DrawerFolder(title = "Target", includedApps = listOf(work, unavailable))
        val other = DrawerFolder(title = "Other", includedApps = listOf(personal))
        store.addFolder(target)
        store.addFolder(other)
        val closed = AtomicInteger()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerGroupsContent(
                            store = store,
                            profileSource = profileSource,
                            apps = apps.value,
                            availableSerials = if (profilesAvailable.value) setOf(10L, 11L) else setOf(10L),
                            hasWorkProfile = true,
                            personalSerial = personalSerial.value,
                            profilesAvailable = profilesAvailable.value,
                            discovered = DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() },
                            metadataComplete = metadataComplete.value,
                            onRetryDiscovery = { metadataComplete.value = true },
                            onBack = { closed.incrementAndGet() },
                            onConvert = { _, _ -> },
                            initialFolderId = target.id,
                        )
                    }
                }
            }
            val personalRow = context.getString(R.string.drawer_groups_personal_profile)
            val workRow = context.getString(R.string.drawer_groups_work_profile)
            assertTrue(reveal(true) { findText(personalRow) } != null)
            tapText(personalRow)
            assertTrue(until { personal in store.state.value.folders.first { it.id == target.id }.includedApps })
            scenario.onActivity { profilesAvailable.value = false }
            assertTrue(until { findText(workRow) == null })
            tapText(personalRow)
            assertTrue(until { personal !in store.state.value.folders.single { it.id == target.id }.includedApps })
            tapText(personalRow)
            assertTrue(until { personal in store.state.value.folders.single { it.id == target.id }.includedApps })
            val saved = store.state.value
            assertEquals(setOf(personal, work, unavailable), saved.folders.first { it.id == target.id }.includedApps.toSet())
            assertEquals(other, saved.folders.first { it.id == other.id })
            val copy = File(directory, "direct-picker-reopened.json")
            File(directory, "groups.json").copyTo(copy)
            assertEquals(saved, DrawerGroupsStore(copy).state.value)
            back()
            assertTrue(until { closed.get() == 1 })
            assertTrue(findDescription(context.getString(R.string.drawer_groups_add_tab)) == null)
        }
    }

    @Test
    fun directSmartFolderPickerRetainsDiscoveryOverridesAndUnavailableMembers() {
        val category = DrawerSmartCategory.GAMES
        val unavailable = AppKey("missing.smart", "Main", 11)
        store.update { groups ->
            groups.copy(folders = groups.folders.map {
                if (it.smartCategory == category) it.copy(
                    enabled = true,
                    includedApps = listOf(unavailable),
                    memberOrder = listOf(personal, unavailable),
                ) else it
            })
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerGroupsContent(
                            store = store,
                            profileSource = profileSource,
                            apps = apps.value,
                            availableSerials = if (profilesAvailable.value) setOf(10L, 11L) else setOf(10L),
                            hasWorkProfile = true,
                            personalSerial = personalSerial.value,
                            profilesAvailable = profilesAvailable.value,
                            discovered = mapOf(category to listOf(personal)),
                            metadataComplete = true,
                            onRetryDiscovery = {},
                            onBack = {},
                            onConvert = { _, _ -> },
                            initialFolderId = category.folderId,
                        )
                    }
                }
            }
            assertTrue(reveal(true) { findText(context.getString(R.string.drawer_groups_personal_profile)) } != null)
            tapText(context.getString(R.string.drawer_groups_personal_profile))
            assertTrue(until { personal in store.state.value.folders.single { it.id == category.folderId }.excludedApps })
            tapText(context.getString(R.string.drawer_groups_work_profile))
            assertTrue(until { work in store.state.value.folders.single { it.id == category.folderId }.includedApps })
            scenario.onActivity { profilesAvailable.value = false }
            assertTrue(until { findText(context.getString(R.string.drawer_groups_work_profile)) == null })
            val folder = store.state.value.folders.single { it.id == category.folderId }
            assertEquals(listOf(unavailable, work), folder.includedApps)
            assertEquals(listOf(personal), folder.excludedApps)
            assertEquals(listOf(unavailable), folder.memberOrder)
            val copy = File(directory, "smart-picker-reopened.json")
            File(directory, "groups.json").copyTo(copy)
            assertEquals(store.state.value, DrawerGroupsStore(copy).state.value)
        }
    }

    @Test
    fun directFolderPickerClosesWhenItsFolderIsRemoved() {
        val target = DrawerFolder(title = "Target")
        store.addFolder(target)
        val closed = AtomicInteger()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerGroupsContent(
                            store = store,
                            profileSource = profileSource,
                            apps = apps.value,
                            availableSerials = if (profilesAvailable.value) setOf(10L, 11L) else setOf(10L),
                            hasWorkProfile = true,
                            personalSerial = personalSerial.value,
                            profilesAvailable = profilesAvailable.value,
                            discovered = DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() },
                            metadataComplete = metadataComplete.value,
                            onRetryDiscovery = { metadataComplete.value = true },
                            onBack = { closed.incrementAndGet() },
                            onConvert = { _, _ -> },
                            initialFolderId = target.id,
                        )
                    }
                }
            }
            assertTrue(reveal(true) { findText(context.getString(R.string.drawer_groups_personal_profile)) } != null)
            scenario.onActivity { store.removeFolder(target.id) }
            assertTrue(until { closed.get() == 1 })
            automation.waitForIdle(100, 2_000)
            assertEquals(1, closed.get())
            assertTrue(findDescription(context.getString(R.string.drawer_groups_add_tab)) == null)
        }
    }

    private fun awaitGroupsList() {
        assertTrue("Groups list did not return", until {
            findDescription(context.getString(R.string.drawer_groups_back_drawer)) != null &&
                find { it.isScrollable } != null
        })
    }

    private fun openOptions(title: String, forward: Boolean = true) {
        awaitGroupsList()
        tapDescription(context.getString(R.string.drawer_groups_options, title), forward)
        assertTrue("Options menu did not open", until { findText(context.getString(R.string.drawer_groups_edit)) != null })
    }

    private fun selectApps() {
        tapText(context.getString(R.string.drawer_groups_select_apps))
        assertTrue("Group app picker did not open", until {
            findDescription(context.getString(R.string.drawer_groups_back_list)) != null
        })
    }

    private fun awaitDeletion(title: String) {
        val prompt = context.getString(R.string.drawer_groups_delete_title, title)
        assertTrue("Delete confirmation did not open", until { findText(prompt) != null })
    }

    private fun confirmDeletion(title: String) {
        awaitDeletion(title)
        tapText(context.getString(R.string.drawer_groups_delete))
    }

    private fun enterTitle(title: String) {
        assertTrue("Title field was not available", until { find { it.isEditable }?.setNodeText(title) == true })
    }

    private fun AccessibilityNodeInfo.setNodeText(value: String): Boolean = performAction(
        AccessibilityNodeInfo.ACTION_SET_TEXT,
        Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) },
    )

    private fun tapText(text: String) = tap({
        findText(text) ?: findText(text.uppercase(context.resources.configuration.locales[0]))
    }, text)
    private fun tapDescription(description: String, forward: Boolean = true) =
        tap({ findDescription(description) }, description, forward)

    private fun tap(target: () -> AccessibilityNodeInfo?, label: String, forward: Boolean = true) {
        val node = reveal(forward, target)
        assertTrue("Could not find $label", node != null)
        val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
        assertTrue("Could not click $label", clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }

    private fun findText(text: String): AccessibilityNodeInfo? = find {
        it.text?.toString()?.split('\n')?.contains(text) == true
    }

    private fun findDescription(text: String): AccessibilityNodeInfo? = find { it.contentDescription?.toString() == text }

    private fun activeAppRoot(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val window = automation.windows.asSequence()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.layer }
        val root = window?.root ?: automation.rootInActiveWindow
        return root?.takeIf { it.packageName?.toString() == context.packageName && it.refresh() }
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        return activeAppRoot()?.findVisible(predicate)
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (!refresh()) return null
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun reveal(forward: Boolean, target: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        for (direction in listOf(forward, !forward)) {
            for (step in 0 until 14) {
                var found: AccessibilityNodeInfo? = null
                if (until(500) { target().also { found = it } != null }) return found
                var scroll = find { it.isScrollable }
                if (scroll == null) {
                    until {
                        target().also { found = it } != null ||
                            find { it.isScrollable }.also { scroll = it } != null
                    }
                    if (found != null) return found
                }
                val availableScroll = scroll ?: break
                val action = if (direction) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (!availableScroll.performAction(action)) break
                automation.waitForIdle(100, 2_000)
            }
        }
        return null
    }

    private fun back() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        automation.waitForIdle(100, 2_000)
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
