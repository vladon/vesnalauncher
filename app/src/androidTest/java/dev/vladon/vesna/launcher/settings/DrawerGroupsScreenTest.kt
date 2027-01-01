package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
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
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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

    private fun launch(
        isolatePreferences: Boolean = true,
        hasWorkProfile: Boolean = true,
        rtl: Boolean = false,
        fontScale: Float? = null,
        dark: Boolean = false,
        colors: ColorScheme? = null,
        onConvertObserved: (() -> Unit)? = null,
    ): ActivityScenario<SettingsActivity> =
        ActivityScenario.launch(SettingsActivity::class.java).also { scenario ->
            val baseline: Map<DrawerSmartCategory, Collection<AppKey>> = DrawerSmartCategory.entries.associateWith {
                if (it == DrawerSmartCategory.GAMES) listOf(personal) else emptyList()
            }
            scenario.onActivity { activity ->
                val content = @Composable {
                    val density = LocalDensity.current
                    val direction = LocalLayoutDirection.current
                    CompositionLocalProvider(
                        LocalContext provides if (isolatePreferences) isolated else context,
                        LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else direction,
                        LocalDensity provides if (fontScale != null) Density(density.density, fontScale) else density,
                    ) {
                        VesnaTheme(dark = dark, colorScheme = colors) {
                            DrawerGroupsContent(
                                store = store,
                                profileSource = profileSource,
                                apps = apps.value,
                                availableSerials = if (profilesAvailable.value) setOf(10L, 11L) else setOf(10L),
                                hasWorkProfile = hasWorkProfile,
                                personalSerial = personalSerial.value,
                                profilesAvailable = profilesAvailable.value,
                                discovered = if (catalogueReady.value) baseline else null,
                                metadataComplete = metadataComplete.value,
                                onRetryDiscovery = { metadataComplete.value = true },
                                onBack = {},
                                onConvert = { folder, title ->
                                    onConvertObserved?.invoke()
                                    store.convertWithDiscovery(folder.id, DrawerGroupDiscovery(baseline, true, setOf(personal, work), setOf(10L, 11L)), title)
                                },
                            )
                        }
                    }
                }
                activity.setContent(content = content)
            }
            assertTrue("Drawer groups screen did not become ready", until {
                findDescription(context.getString(R.string.drawer_groups_add_tab)) != null
            })
        }

    @Test
    fun drawerEditorActionsRespectContrastOnDefaultAndCustomSurfaces() {
        val white = android.graphics.Color.WHITE
        val black = android.graphics.Color.BLACK
        val cases = listOf(
            false to SurfaceStyle(),
            true to SurfaceStyle(),
            false to SurfaceStyle(surface = white, accent = 0xFFD64526.toInt(), minimumTextContrast = 70),
            true to SurfaceStyle(surface = black, accent = 0xFFD64526.toInt(), minimumTextContrast = 70),
            false to SurfaceStyle(surface = 0xFFF2EEE5.toInt(), text = 0xFF42220A.toInt(),
                accent = 0xFFAA5511.toInt(), minimumTextContrast = 60, minimumAccentContrast = 50),
            true to SurfaceStyle(surface = 0xFF777777.toInt(), accent = 0xFF3377AA.toInt(),
                minimumTextContrast = 70),
        )
        for ((dark, style) in cases) {
            val scheme = settingsBaseColors(dark, LauncherPalette.VESNA).withSettingsStyle(style)
            val groups = drawerGroupColors(scheme, style)
            val dialog = drawerGroupDialogColors(scheme, groups, style)
            val background = dialog.surface.toArgb()
            val action = dialog.primary.toArgb()
            val ratio = ColorUtils.calculateContrast(action, background)
            val best = maxOf(ColorUtils.calculateContrast(black, background), ColorUtils.calculateContrast(white, background))
            val target = style.minimumTextContrast.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST) / 10.0
            assertEquals(groups.page, dialog.surface)
            assertEquals(dialog.primary, dialog.secondary)
            if (best >= target) {
                assertTrue("Action contrast $ratio < $target on %08X".format(background), ratio >= target)
            } else {
                assertEquals("Impossible target must use the best available contrast", best, ratio, 0.001)
            }
            val filledInk = ColorUtils.calculateContrast(dialog.onPrimary.toArgb(), action)
            val filledBest = maxOf(ColorUtils.calculateContrast(black, action), ColorUtils.calculateContrast(white, action))
            if (filledBest >= target) assertTrue(filledInk >= target)
            else assertEquals(filledBest, filledInk, 0.001)
        }

        for (dark in listOf(false, true)) {
            val style = SurfaceStyle()
            val scheme = settingsBaseColors(dark, LauncherPalette.VESNA)
            val groups = drawerGroupColors(scheme, style)
            val action = drawerGroupDialogColors(scheme, groups, style).primary.toArgb()
            assertNotEquals("Default red should not collapse to black", black, action)
            assertNotEquals("Default red should not collapse to white", white, action)
            assertTrue(android.graphics.Color.red(action) > android.graphics.Color.green(action))
            assertTrue(android.graphics.Color.red(action) > android.graphics.Color.blue(action))
        }

        val alreadyReadable = SurfaceStyle(surface = white, accent = 0xFF8C1B00.toInt())
        val scheme = settingsBaseColors(false, LauncherPalette.VESNA).withSettingsStyle(alreadyReadable)
        val groups = drawerGroupColors(scheme, alreadyReadable)
        assertTrue(ColorUtils.calculateContrast(groups.accent.toArgb(), groups.page.toArgb()) >= 4.5)
        assertEquals(groups.accent, drawerGroupDialogColors(scheme, groups, alreadyReadable).primary)
    }

    @Test
    fun groupMenuUsesVisibleThemeRolesAndDisabledState() {
        data class Case(
            val dark: Boolean,
            val style: SurfaceStyle,
            val rtl: Boolean = false,
            val contrastLimit: Boolean = false,
            val palette: LauncherPalette = LauncherPalette.VESNA,
            val expectedFill: Int? = null,
            val expectedInk: Int? = null,
        )
        val cases = listOf(
            Case(false, SurfaceStyle(), expectedFill = 0xFFEDEFE4.toInt(), expectedInk = 0xFF1A1D16.toInt()),
            Case(true, SurfaceStyle(), expectedFill = 0xFF1E211A.toInt(), expectedInk = 0xFFE2E3D9.toInt()),
            Case(false, SurfaceStyle(minimumTextContrast = 70), expectedFill = 0xFFEDEFE4.toInt(), expectedInk = 0xFF1A1D16.toInt()),
            Case(false, SurfaceStyle(), palette = LauncherPalette.OCEAN),
            Case(true, SurfaceStyle(), palette = LauncherPalette.OCEAN),
            Case(false, SurfaceStyle(), palette = LauncherPalette.CUSTOM),
            Case(false, SurfaceStyle(text = 0xFF3B125C.toInt())),
            Case(false, SurfaceStyle(accent = 0xFF8A4422.toInt())),
            Case(false, SurfaceStyle(
                surface = 0xFFF6E9D5.toInt(), text = 0xFF4A2410.toInt(),
                accent = 0xFF9E4B20.toInt(), minimumTextContrast = 60,
            )),
            Case(true, SurfaceStyle(
                surface = 0xFF132821.toInt(), text = 0xFFCEF4D5.toInt(),
                accent = 0xFF53B68B.toInt(), minimumTextContrast = 60,
            ), rtl = true),
            Case(false, SurfaceStyle(
                surface = 0xFF777777.toInt(), text = AndroidColor.BLACK,
                accent = AndroidColor.BLACK, minimumTextContrast = 70,
            ), contrastLimit = true),
        )
        store.update { groups ->
            groups.copy(folders = groups.folders.map {
                if (it.smartCategory == DrawerSmartCategory.GAMES) it.copy(enabled = true) else it
            })
        }
        val prefs = SurfaceStylePreferences(isolated)
        val edit = context.getString(R.string.drawer_groups_edit)
        val convert = context.getString(R.string.drawer_groups_convert)
        val games = context.getString(R.string.drawer_group_games)

        fun distance(first: Int, second: Int) = maxOf(
            kotlin.math.abs(AndroidColor.red(first) - AndroidColor.red(second)),
            kotlin.math.abs(AndroidColor.green(first) - AndroidColor.green(second)),
            kotlin.math.abs(AndroidColor.blue(first) - AndroidColor.blue(second)),
        )

        for (case in cases) {
            val style = case.style
            AppearancePreferences(isolated).palette = case.palette
            prefs.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, style.surface)
            prefs.set(StyleSurface.SETTINGS, StyleColorRole.TEXT, style.text)
            prefs.set(StyleSurface.SETTINGS, StyleColorRole.ACCENT, style.accent)
            prefs.setMinimumTextContrast(StyleSurface.SETTINGS, style.minimumTextContrast)
            prefs.setMinimumTextToneDifference(StyleSurface.SETTINGS, style.minimumTextToneDifference)
            prefs.setMinimumAccentContrast(StyleSurface.SETTINGS, style.minimumAccentContrast)
            val resolved = if (case.palette == LauncherPalette.CUSTOM) {
                resolvePalette(case.palette, 0xFF43608A.toInt(), wallpaperSeed = null, system = null)
            } else null
            val scheme = settingsBaseColors(case.dark, case.palette, resolved).withSettingsStyle(style)
            val fill = case.expectedFill ?: scheme.surfaceContainer.toArgb()
            val ink = case.expectedInk ?: scheme.onSurface.toArgb()
            if (case.contrastLimit) assertEquals(scheme.surface, scheme.surfaceContainer)
            val best = maxOf(
                ColorUtils.calculateContrast(AndroidColor.BLACK, fill),
                ColorUtils.calculateContrast(AndroidColor.WHITE, fill),
            )
            val target = minOf(style.minimumTextContrast / 10.0, best)
            assertTrue("Theme ink does not reach the achievable contrast for $case",
                ColorUtils.calculateContrast(ink, fill) >= target - 0.02)
            val disabledInk = ColorUtils.compositeColors(
                ColorUtils.setAlphaComponent(ink, (255 * 0.38f).roundToInt()), fill,
            )
            catalogueReady.value = false
            launch(rtl = case.rtl, fontScale = 1.4f, dark = case.dark, colors = scheme).use { scenario ->
                openOptions(games)
                assertTrue("Convert must initially be disabled for $case", until {
                    menuAction(convert)?.isEnabled == false
                })
                val disabled = requireNotNull(menuAction(convert))
                assertFalse(disabled.isEnabled)
                val before = store.state.value
                assertFalse(disabled.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals(before, store.state.value)

                fun rendered(label: String, expected: Int, minimumContrast: Double): Boolean {
                    val text = findText(label) ?: return false
                    val row = menuAction(edit)?.takeIf { it.isEnabled } ?: return false
                    val textBounds = Rect().also(text::getBoundsInScreen)
                    val rowBounds = Rect().also(row::getBoundsInScreen)
                    val image = automation.takeScreenshot() ?: return false
                    return try {
                        val x = rowBounds.right - (8 * context.resources.displayMetrics.density).roundToInt()
                        val y = rowBounds.centerY()
                        if (x !in 0 until image.width || y !in 0 until image.height) return false
                        val background = image.getPixel(x, y)
                        if (distance(background, fill) > 2) return false
                        var nearest = background
                        var nearestDistance = Int.MAX_VALUE
                        for (py in textBounds.top.coerceAtLeast(0) until textBounds.bottom.coerceAtMost(image.height)) {
                            for (px in textBounds.left.coerceAtLeast(0) until textBounds.right.coerceAtMost(image.width)) {
                                val pixel = image.getPixel(px, py)
                                val difference = distance(pixel, expected)
                                if (difference < nearestDistance) {
                                    nearestDistance = difference
                                    nearest = pixel
                                }
                            }
                        }
                        nearestDistance <= 12 && ColorUtils.calculateContrast(nearest, background) >= minimumContrast
                    } finally {
                        image.recycle()
                    }
                }

                assertTrue("Enabled text or menu surface did not render for $case", until {
                    rendered(edit, ink, 4.5)
                })
                assertTrue("Disabled text did not render in the Material state for $case", until {
                    rendered(convert, disabledInk, 1.2)
                })
                scenario.onActivity { catalogueReady.value = true }
                assertTrue("Convert did not become enabled for $case", until {
                    menuAction(convert)?.let { action ->
                        action.isEnabled && action.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                    } == true
                })
                assertTrue("Enabled Convert did not use the theme ink for $case", until {
                    rendered(convert, ink, 4.5)
                })
            }
        }
    }

    @Test
    fun groupMenuAccessibilityConvertsOnlyAfterDiscoveryArrivesWhileOpen() {
        checkGroupMenuConversion(touch = false)
    }

    @Test
    fun groupMenuTouchConvertsOnlyAfterDiscoveryArrivesWhileOpen() {
        checkGroupMenuConversion(touch = true)
    }

    private fun checkGroupMenuConversion(touch: Boolean) {
        val style = SurfaceStyle(
            surface = 0xFFF6E9D5.toInt(), text = 0xFF4A2410.toInt(),
            accent = 0xFF9E4B20.toInt(), minimumTextContrast = 60,
        )
        AppearancePreferences(isolated).palette = LauncherPalette.VESNA
        val preferences = SurfaceStylePreferences(isolated)
        preferences.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, style.surface)
        preferences.set(StyleSurface.SETTINGS, StyleColorRole.TEXT, style.text)
        preferences.set(StyleSurface.SETTINGS, StyleColorRole.ACCENT, style.accent)
        preferences.setMinimumTextContrast(StyleSurface.SETTINGS, style.minimumTextContrast)
        store.update { groups ->
            groups.copy(folders = groups.folders.map {
                if (it.smartCategory == DrawerSmartCategory.GAMES) it.copy(enabled = true) else it
            })
        }
        catalogueReady.value = false
        val conversionCalls = AtomicInteger()
        val games = context.getString(R.string.drawer_group_games)
        val convert = context.getString(R.string.drawer_groups_convert)
        val scheme = settingsBaseColors(false, LauncherPalette.VESNA).withSettingsStyle(style)
        launch(fontScale = 1.4f, colors = scheme,
            onConvertObserved = { conversionCalls.incrementAndGet() }).use { scenario ->
            openOptions(games)
            assertTrue("Convert must initially be disabled", until { menuAction(convert)?.isEnabled == false })
            val disabled = requireNotNull(menuAction(convert))
            assertFalse(disabled.isEnabled)
            val initial = requireNotNull(findText(convert))
            val bounds = Rect().also(initial::getBoundsInScreen)
            val windowId = initial.windowId
            val popup = requireNotNull(automation.windows.firstOrNull { it.id == windowId && it.isActive })
            val popupBounds = Rect().also(popup::getBoundsInScreen)
            assertEquals(context.packageName, popup.root?.packageName?.toString())
            assertTrue(!bounds.isEmpty && popupBounds.contains(bounds))
            val before = store.state.value
            assertFalse(disabled.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            if (touch) assertEquals(true to true, injectTap(bounds))
            automation.waitForIdle(100, 2_000)
            assertEquals(0, conversionCalls.get())
            assertEquals(before, store.state.value)

            scenario.onActivity { catalogueReady.value = true }
            assertTrue("Convert did not become accessible", until {
                menuAction(convert)?.let { action ->
                    action.isEnabled && action.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                } == true
            })
            val action = requireNotNull(menuAction(convert))
            assertEquals("The same menu must remain open", windowId, action.windowId)
            assertTrue(action.isEnabled && action.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
            if (touch) {
                val label = requireNotNull(findText(convert))
                assertEquals(windowId, label.windowId)
                val enabledBounds = Rect().also(label::getBoundsInScreen)
                assertTrue(!enabledBounds.isEmpty && popupBounds.contains(enabledBounds))
                assertEquals(true to true, injectTap(enabledBounds))
            } else {
                assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            }
            assertTrue("Action did not convert the isolated folder after discovery", until {
                store.state.value.let { groups ->
                    groups.tabs.any { it.id == DrawerSmartCategory.GAMES.folderId } &&
                        groups.folders.none { it.id == DrawerSmartCategory.GAMES.folderId }
                }
            })
            assertEquals(1, conversionCalls.get())
        }
    }

    @Test
    fun builtInAppsMenuEditsNameAndColorWithoutCreatingATab() {
        val appsTitle = context.getString(R.string.drawer_tab_apps)
        val edit = context.getString(R.string.drawer_groups_edit)
        val hide = context.getString(R.string.settings_hide_drawer_apps)
        val automatic = context.getString(R.string.drawer_color_automatic)
        val red = context.getString(R.string.settings_style_color_value, "#D32F2F")
        fun chooseRed() {
            tapDescription(context.getString(R.string.settings_style_color_picker))
            assertTrue(until { pickerRoot() != null })
            assertTrue(until {
                val switch = pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic }
                    ?: return@until false
                if (switch.isChecked) switch.performAction(AccessibilityNodeInfo.ACTION_CLICK) else true
            })
            assertTrue(until { pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic }?.isChecked == false })
            assertTrue(until {
                pickerRoot()?.findVisible { it.isClickable && it.contentDescription?.toString() == red }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
            assertTrue(until { pickerRoot()?.findVisible { it.contentDescription?.toString() == red }?.isChecked == true })
            val save = context.getString(R.string.rename_save)
            assertTrue(until {
                pickerRoot()?.findVisible { it.isClickable && it.contentDescription?.toString() == save }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
            assertTrue(until { findDescription(context.getString(R.string.settings_style_color_picker))?.isClickable == true })
        }
        fun editApps(title: String) {
            openOptions(title)
            tapText(edit)
        }
        launch(hasWorkProfile = false, rtl = true, fontScale = 1.4f).use {
            openOptions(appsTitle)
            assertTrue(findText(edit) != null)
            assertTrue(findText(hide) != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_move_up)) == null)
            assertTrue(findText(context.getString(R.string.drawer_groups_move_down)) == null)
            assertTrue(findText(context.getString(R.string.drawer_groups_delete)) == null)
            assertGroupMenuGeometry(listOf(edit, hide), LayoutDirection.Rtl)
            tapText(edit)
            assertTrue(findText(context.getString(R.string.drawer_groups_keep_main)) == null)
            assertTrue(until { find { it.isEditable }?.text?.toString() == appsTitle })
            tapText(context.getString(R.string.drawer_groups_ok))
            awaitGroupsList()
            assertEquals(null, store.state.value.appsTabTitle)
            assertEquals(null, store.state.value.appsTabColor)

            editApps(appsTitle)
            enterTitle("Discarded")
            chooseRed()
            tapText(context.getString(R.string.drawer_groups_cancel))
            awaitGroupsList()
            assertEquals(null, store.state.value.appsTabTitle)
            assertEquals(null, store.state.value.appsTabColor)

            editApps(appsTitle)
            enterTitle("Personal apps")
            chooseRed()
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until {
                store.state.value.let { it.appsTabTitle == "Personal apps" && it.appsTabColor == 0xFFD32F2F.toInt() }
            })
            val copy = File(directory, "apps-tab-reopened.json")
            File(directory, "groups.json").copyTo(copy)
            val reopened = DrawerGroupsStore(copy).state.value
            assertEquals("Personal apps", reopened.appsTabTitle)
            assertEquals(0xFFD32F2F.toInt(), reopened.appsTabColor)
            assertTrue(store.state.value.tabs.isEmpty())
            assertEquals(listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), store.state.value.orderedTabIds)

            editApps("Personal apps")
            enterTitle("")
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.appsTabTitle == "" && store.state.value.appsTabColor == 0xFFD32F2F.toInt() })
            val unnamed = context.getString(R.string.drawer_tab_unnamed)
            assertTrue(reveal(true) { findDescription(context.getString(R.string.drawer_groups_options, unnamed)) } != null)
            editApps(unnamed)
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.appsTabTitle == "" && store.state.value.appsTabColor == 0xFFD32F2F.toInt() })
            editApps(unnamed)
            enterTitle(appsTitle)
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.appsTabTitle == appsTitle })
            editApps(appsTitle)
            enterTitle("From editor")
            tapText(hide)
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_back_list)) != null })
            assertTrue(until { store.state.value.appsTabTitle == "From editor" && store.state.value.appsTabColor == 0xFFD32F2F.toInt() })
            assertTrue("Keyboard remained visible after opening the app selector", until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.windows.none {
                    it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                }
            })
            back()
            awaitGroupsList()
            assertTrue(reveal(true) { findDescription(context.getString(R.string.drawer_groups_options, "From editor")) } != null)
        }
    }

    private fun appsEditorButton(label: String): AccessibilityNodeInfo? =
        generateSequence(findText(label.uppercase(context.resources.configuration.locales[0]))) { it.parent }
            .firstOrNull { it.isEnabled && it.isClickable }

    private fun checkAppsEditorAtNormalWidth() {
        val metrics = context.resources.displayMetrics
        val appsTitle = context.getString(R.string.drawer_tab_apps)
        val edit = context.getString(R.string.drawer_groups_edit)
        val hide = context.getString(R.string.settings_hide_drawer_apps)
        val cancel = context.getString(R.string.drawer_groups_cancel)
        val ok = context.getString(R.string.drawer_groups_ok)
        val expectedTouch = (48f * metrics.density).roundToInt()
        for (rtl in listOf(false, true)) {
            launch(hasWorkProfile = false, rtl = rtl, fontScale = 1f).use {
                openOptions(appsTitle)
                tapText(edit)
                val picker = requireNotNull(reveal(true) {
                    findDescription(context.getString(R.string.settings_style_color_picker))
                })
                val pickerBounds = Rect().also(picker::getBoundsInScreen)
                assertTrue("Color picker width: $pickerBounds", kotlin.math.abs(pickerBounds.width() - expectedTouch) <= 2)
                assertTrue("Color picker height: $pickerBounds", kotlin.math.abs(pickerBounds.height() - expectedTouch) <= 2)
                for (label in listOf(hide, cancel, ok)) {
                    val button = reveal(true) {
                        appsEditorButton(label)?.takeIf { node ->
                            val bounds = Rect().also(node::getBoundsInScreen)
                            bounds.width() >= expectedTouch - 1 && bounds.height() >= expectedTouch - 1 &&
                                bounds.left >= 0 && bounds.top >= 0 &&
                                bounds.right <= metrics.widthPixels && bounds.bottom <= metrics.heightPixels
                        }
                    }
                    assertTrue("Editor action $label has insufficient touch area or is outside the screen (rtl=$rtl)", button != null)
                }
                val heading = requireNotNull(reveal(false) { findText(edit) })
                val hideLabel = requireNotNull(reveal(true) { findText(hide.uppercase(context.resources.configuration.locales[0])) })
                val hideBounds = Rect().also(hideLabel::getBoundsInScreen)
                val headingBounds = Rect().also(heading::getBoundsInScreen)
                val startDifference = if (rtl) hideBounds.right - headingBounds.right else hideBounds.left - headingBounds.left
                assertTrue("Hide and heading start edges differ by $startDifference pixels (rtl=$rtl)",
                    kotlin.math.abs(startDifference) <= (2 * metrics.density).toInt() + 1)
                val field = requireNotNull(reveal(true) { find { it.isEditable } })
                val fieldBounds = Rect().also(field::getBoundsInScreen)
                val buttonBounds = Rect().also(requireNotNull(reveal(true) { appsEditorButton(hide) })::getBoundsInScreen)
                val gap = (buttonBounds.top - fieldBounds.bottom) / metrics.density
                assertTrue("Title field to Hide gap is $gap dp (rtl=$rtl)", gap in 22f..28f)
                tapText(cancel)
                awaitGroupsList()
            }
        }
    }

    private fun checkAppsEditorActionsAtNarrowWidth() {
        val metrics = context.resources.displayMetrics
        val hide = context.getString(R.string.settings_hide_drawer_apps)
        val cancel = context.getString(R.string.drawer_groups_cancel)
        val ok = context.getString(R.string.drawer_groups_ok)
        val locale = context.resources.configuration.locales[0]
        val fixture = "Drawer editor action fixture"
        val minimum = (48f * metrics.density).roundToInt() - 1
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            var baselineHeight = 0f
            for (fontScale in listOf(1f, 1.6f)) {
                val action = AtomicReference<String?>(null)
                ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                    scenario.onActivity { activity ->
                        activity.setContent {
                            val physicalDensity = LocalDensity.current.density
                            Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                                CompositionLocalProvider(
                                    LocalDensity provides Density(physicalDensity, fontScale),
                                    LocalLayoutDirection provides direction,
                                ) {
                                    VesnaTheme(dark = false) {
                                        Surface(Modifier.width(240.dp).semantics { contentDescription = fixture }) {
                                            Column(Modifier.fillMaxWidth().padding(horizontal = 48.dp)) {
                                                DrawerGroupEditorActions(
                                                    creating = false, editingApps = true, enabled = true, canSave = true,
                                                    onSelectApps = { action.set("hide") },
                                                    onCancel = { action.set("cancel") },
                                                    onSave = { action.set("ok") },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    assertTrue("Fixture did not appear (direction=$direction, scale=$fontScale)", until { findDescription(fixture) != null })
                    val fixtureNode = requireNotNull(findDescription(fixture))
                    val fixtureBounds = Rect().also(fixtureNode::getBoundsInScreen)
                    val expectedWidth = (240f * metrics.density).roundToInt()
                    assertTrue("Fixture width (direction=$direction, scale=$fontScale, bounds=$fixtureBounds)",
                        kotlin.math.abs(fixtureBounds.width() - expectedWidth) <= 2)
                    for ((label, expected) in listOf(hide to "hide", cancel to "cancel", ok to "ok")) {
                        requireNotNull(reveal(true) { appsEditorButton(label) }) {
                            "Missing action (direction=$direction, scale=$fontScale, label=$label)"
                        }
                        var button: AccessibilityNodeInfo? = null
                        var candidateId: Int? = null
                        var windowId: Int? = null
                        var bounds: Rect? = null
                        var windowBounds: Rect? = null
                        val valid = until {
                            val candidate = appsEditorButton(label) ?: return@until false
                            candidateId = candidate.windowId
                            bounds = Rect().also(candidate::getBoundsInScreen)
                            val window = automation.windows.firstOrNull {
                                it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.id == candidate.windowId
                            }
                            windowId = window?.id
                            windowBounds = window?.let { Rect().also(it::getBoundsInScreen) }
                            val candidateBounds = requireNotNull(bounds)
                            val containingWindow = windowBounds?.contains(candidateBounds) == true
                            if (!containingWindow) {
                                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                                else automation.serviceInfo = automation.serviceInfo
                            }
                            if (candidate.isEnabled && candidate.isClickable && candidate.isVisibleToUser &&
                                candidate.windowId == fixtureNode.windowId &&
                                candidateBounds.width() >= minimum && candidateBounds.height() >= minimum &&
                                candidateBounds.left >= 0 && candidateBounds.top >= 0 &&
                                candidateBounds.right <= metrics.widthPixels && candidateBounds.bottom <= metrics.heightPixels &&
                                containingWindow) {
                                button = candidate
                                true
                            } else false
                        }
                        val details = "direction=$direction, scale=$fontScale, label=$label, fixtureWindow=${fixtureNode.windowId}, candidateWindow=$candidateId, windowId=$windowId, bounds=$bounds, window=$windowBounds"
                        assertTrue("Invalid action bounds: $details", valid)
                        action.set(null)
                        assertTrue("Action click failed: $details", requireNotNull(button).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        assertTrue("Action callback failed: $details", until { action.get() == expected })
                    }
                    val hideLabel = requireNotNull(reveal(true) { findText(hide.uppercase(locale)) })
                    val hideBounds = Rect().also(hideLabel::getBoundsInScreen)
                    val height = hideBounds.height() / metrics.density
                    if (fontScale == 1f) baselineHeight = height
                    else assertTrue("Hide label did not scale (direction=$direction, scale=$fontScale, bounds=$hideBounds, baseline=$baselineHeight dp)",
                        height > 1.25f * baselineHeight)
                }
            }
        }
    }

    @Test
    fun appsEditorActionsMirrorAndRemainAccessibleInNarrowContentFixture() {
        checkAppsEditorAtNormalWidth()
        checkAppsEditorActionsAtNarrowWidth()
    }

    @Test
    fun builtInAppsHiddenSelectorKeepsOtherProfilesAndShowsPreviouslyHiddenApps() {
        val unavailable = AppKey("missing.profile", "Main", 12)
        val anotherUnavailable = AppKey("another.profile", "Main", 13)
        val shortcut = personal.copy(shortcutId = "action")
        val preferences = DrawerPreferences(isolated)
        preferences.hiddenApps = setOf(work, unavailable)
        apps.value = listOf(
            LauncherApp(personal, "Personal entry"),
            LauncherApp(work, "Work entry"),
            LauncherApp(unavailable, "Unavailable entry"),
            LauncherApp(shortcut, "Shortcut entry"),
        )
        catalogueReady.value = false
        val tab = DrawerTab(title = "Custom", apps = listOf(personal, work))
        store.addTab(tab)
        fun row(label: String): AccessibilityNodeInfo? =
            generateSequence(findText(label)) { it.parent }.firstOrNull { it.isClickable && it.isCheckable }
        launch().use { scenario ->
            openOptions(context.getString(R.string.drawer_tab_apps))
            assertTrue(findText(context.getString(R.string.drawer_groups_edit)) != null)
            assertTrue(findText(context.getString(R.string.settings_hide_drawer_apps)) != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_move_down)) != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_delete)) == null)
            tapText(context.getString(R.string.drawer_groups_move_down))
            assertTrue(until { store.state.value.orderedTabIds == listOf(DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID, tab.id) })
            tapDescription(context.getString(R.string.drawer_groups_options, context.getString(R.string.drawer_tab_work)))
            assertTrue(until { findText(context.getString(R.string.drawer_groups_move_down)) != null })
            assertTrue(findText(context.getString(R.string.drawer_groups_edit)) == null)
            assertTrue(findText(context.getString(R.string.settings_hide_drawer_apps)) == null)
            back()
            openOptions(context.getString(R.string.drawer_tab_apps))
            tapText(context.getString(R.string.settings_hide_drawer_apps))
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_back_list)) != null })
            assertTrue(until { row("Personal entry")?.isChecked == false && row("Work entry")?.isChecked == true })
            assertTrue(findText("Unavailable entry") == null)
            assertTrue(findText("Shortcut entry") == null)
            val bounds = Rect().also(requireNotNull(row("Personal entry"))::getBoundsInScreen)
            val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
            tapText("Personal entry")
            assertTrue(until { preferences.hiddenApps == setOf(personal, work, unavailable) })
            tapText("Work entry")
            assertTrue(until { preferences.hiddenApps == setOf(personal, unavailable) })
            assertEquals(listOf(personal, work), store.state.value.tabs.single { it.id == tab.id }.apps)
            preferences.hiddenApps = setOf(personal, unavailable, anotherUnavailable)
            tapText("Personal entry")
            assertTrue(until { preferences.hiddenApps == setOf(unavailable, anotherUnavailable) })
            scenario.onActivity {
                profilesAvailable.value = false
                preferences.hiddenApps = preferences.hiddenApps + work
            }
            assertTrue(until { findText("Work entry") == null })
            tapText("Personal entry")
            assertTrue(until { preferences.hiddenApps == setOf(personal, work, unavailable, anotherUnavailable) })
            scenario.onActivity { profilesAvailable.value = true }
            assertTrue(until { row("Work entry")?.isChecked == true })
            back()
            awaitGroupsList()
        }
    }

    @Test
    fun hiddenAppsStayInSyncWhenReturningFromGroupsToDrawerSettings() {
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val existed = raw.contains(DrawerPreferences.HIDDEN_APPS)
        val original = raw.getStringSet(DrawerPreferences.HIDDEN_APPS, null)?.toSet()
        val preferences = DrawerPreferences(context)
        val graph = VesnaApplication.graph(context)
        try {
            var candidates = emptyList<LauncherApp>()
            assertTrue("Two distinct personal apps are required", until {
                val state = graph.controller.state.value
                val serial = drawerProfileAccess(context).personalSerial
                val counts = state.apps.groupingBy { it.label }.eachCount()
                val reservedLabels = setOf(
                    context.getString(R.string.settings_hide_drawer_apps),
                    context.getString(R.string.drawer_groups_title),
                )
                candidates = state.apps.filter {
                    serial != null && it.key.userSerial == serial && it.key.shortcutId == null &&
                        it.label.isNotBlank() && '\n' !in it.label && it.label !in reservedLabels &&
                        counts[it.label] == 1 && it.accessibilityLabel == it.label
                }.take(2)
                state.catalogueReady && candidates.size == 2
            })
            val (first, second) = candidates
            val baseline = preferences.hiddenApps - first.key - second.key
            preferences.hiddenApps = baseline
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
                .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
            ActivityScenario.launch<SettingsActivity>(intent).use {
                tapText(context.getString(R.string.drawer_groups_title))
                awaitGroupsList()
                val title = graph.drawerGroups.state.value.appsTabTitle
                    ?: context.getString(R.string.drawer_tab_apps)
                val accessibleTitle = title.ifBlank { context.getString(R.string.drawer_tab_unnamed) }
                openOptions(accessibleTitle)
                tapText(context.getString(R.string.settings_hide_drawer_apps))
                assertTrue(until { findDescription(context.getString(R.string.drawer_groups_back_list)) != null })
                tapText(first.label)
                assertTrue(until { preferences.hiddenApps == baseline + first.key })
                back()
                awaitGroupsList()
                back()
                assertTrue(until { findText(context.getString(R.string.settings_app_drawer)) != null })
                tapText(context.getString(R.string.settings_hide_drawer_apps))
                fun checkable(label: String): AccessibilityNodeInfo? =
                    generateSequence(findText(label)) { node -> node.parent }
                        .firstOrNull { node -> node.isClickable && node.isCheckable }
                assertTrue(reveal(true) { checkable(first.accessibilityLabel) } != null)
                assertTrue(until { checkable(first.accessibilityLabel)?.isChecked == true })
                assertTrue(reveal(true) { checkable(second.accessibilityLabel) } != null)
                assertTrue(requireNotNull(checkable(second.accessibilityLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { preferences.hiddenApps == baseline + first.key + second.key })
                assertTrue(reveal(true) { checkable(first.accessibilityLabel) } != null)
                assertTrue(until { checkable(first.accessibilityLabel)?.isChecked == true })
            }
        } finally {
            val editor = raw.edit()
            if (existed) editor.putStringSet(DrawerPreferences.HIDDEN_APPS, original)
            else editor.remove(DrawerPreferences.HIDDEN_APPS)
            check(editor.commit())
        }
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

        fun editorNodes(): Pair<AccessibilityNodeInfo, AccessibilityNodeInfo>? {
            val pickerLabel = context.getString(R.string.settings_style_color_picker)
            for (root in appRoots()) {
                val title = root.findVisible { it.isEditable && it.text?.toString() == "Colored" } ?: continue
                val picker = root.findVisible { it.contentDescription?.toString() == pickerLabel } ?: continue
                return title to picker
            }
            return null
        }
        fun hexRoot(): AccessibilityNodeInfo? =
            appRoots().firstOrNull { it.findVisible(hexNode) != null }
        fun dialogRoot(): AccessibilityNodeInfo? =
            appRoots().firstOrNull { root ->
                root.findVisible { it.isEditable && it.contentDescription?.toString() == hexLabel } != null
            }
        fun awaitHexDialog() {
            assertTrue("Hex editor did not gain focus", until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val windows = automation.windows
                windows.any { window ->
                    window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isFocused &&
                        window.root?.let { root ->
                            root.packageName?.toString() == context.packageName &&
                                root.findVisible {
                                    it.isEditable && it.isFocused && it.contentDescription?.toString() == hexLabel
                                } != null
                        } == true
                }
            })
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
                val roots = appRoots().toList()
                roots.any { it.findVisible(hexNode) != null } && roots.none { it.findVisible(automaticNode) != null }
            }
            assertTrue(if (opened) "" else "Advanced window or hidden-picker semantics did not settle:\n${windowDiagnostics()}", opened)
        }
        fun openHex() {
            assertTrue("Advanced sheet did not gain window focus", until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.windows.any { window ->
                    window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isFocused &&
                        window.root?.let { root ->
                            root.packageName?.toString() == context.packageName && root.findVisible(hexNode) != null
                        } == true
                }
            })
            assertTrue("Hex rejected keyboard focus", until {
                val target = hexRoot()?.findVisible(hexNode) ?: return@until false
                target.isFocused || target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            })
            assertTrue("Hex did not gain keyboard focus", until { hexRoot()?.findVisible(hexNode)?.isFocused == true })
            action(::hexRoot, R.string.drawer_color_hex)
            awaitHexDialog()
        }
        fun setHex(hex: String) {
            if (dialogRoot() == null) openHex()
            awaitHexDialog()
            assertTrue("Hex editor did not accept input", until {
                dialogRoot()?.findVisible { it.isEditable && it.contentDescription?.toString() == hexLabel }?.setNodeText(hex) == true
            })
            assertTrue(until { dialogRoot()?.findVisible { it.isEditable && it.contentDescription?.toString() == hexLabel && it.text?.toString() == hex } != null })
        }
        fun finishAdvanced(cancel: Boolean) {
            awaitHexDialog()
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
            setAutomatic(false)
            finishPicker(cancel = true)
            assertTrue(store.state.value.tabs.isEmpty())
            assertEquals(
                context.getString(R.string.settings_style_theme_default),
                AccessibilityNodeInfoCompat.wrap(requireNotNull(findDescription(context.getString(R.string.settings_style_color_picker)))).stateDescription?.toString(),
            )

            openColorPicker()
            setAutomatic(false)
            openAdvanced()
            setHex("112233")
            finishAdvanced(cancel = true)
            assertTrue(store.state.value.tabs.isEmpty())
            setAutomatic(false)
            openAdvanced()
            openHex()
            assertTrue(until { dialogRoot()?.findVisible { it.isEditable && it.text?.toString() == "ffffff" } != null })
            setHex("FF0000")
            registry = recreate(scenario, registry)
            install(scenario)
            assertTrue(until { dialogRoot()?.findVisible { it.isEditable && it.text?.toString() == "FF0000" } != null })
            finishAdvanced(cancel = false)

            registry = recreate(scenario, registry)
            install(scenario)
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
            setAutomatic(true)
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
            setAutomatic(true)
            finishPicker()
            tapText(context.getString(R.string.drawer_groups_cancel))
            assertEquals(0xFFFF0000.toInt(), store.state.value.tabs.single().color)

            editTab()
            openColorPicker()
            setAutomatic(true)
            finishPicker()
            tapText(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { store.state.value.tabs.single().color == null })
            val reopened = copyAndReopen("automatic.json")
            assertEquals(id, reopened.id)
            assertEquals(listOf(work), reopened.apps)
            assertEquals(null, reopened.color)

            editTab()
            openColorPicker()
            setAutomatic(false)
            registry = recreate(scenario, registry)
            install(scenario)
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
            if (it.id == category.folderId) it.copy(enabled = true, includedApps = listOf(unavailable), excludedApps = listOf(work)) else it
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
        val automatic = context.getString(R.string.drawer_color_automatic)
        fun openPicker() {
            tapDescription(context.getString(R.string.settings_style_color_picker))
            assertTrue("Color picker did not open", until { pickerRoot() != null })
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
            registry = recreate(scenario, registry)
            install(scenario)
            assertTrue(until { pickerRoot() != null })
            val red = context.getString(R.string.settings_style_color_value, "#D32F2F")
            assertTrue(until { pickerRoot()?.findVisible { it.contentDescription?.toString() == red }?.isChecked == true })
            finishPicker(save = true)
            registry = recreate(scenario, registry)
            install(scenario)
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
    fun smartFolderSummaryRefreshesWhenCatalogueArrivesAndChangesWithoutReopening() {
        val access = drawerProfileAccess(context)
        org.junit.Assume.assumeTrue(access.complete)
        val key = AppKey(context.packageName, SettingsActivity::class.java.name, requireNotNull(access.personalSerial))
        store.update { groups ->
            groups.copy(folders = groups.folders.map {
                if (it.smartCategory == DrawerSmartCategory.ENTERTAINMENT) it.copy(includedApps = listOf(key)) else it
            })
        }
        apps.value = emptyList()
        catalogueReady.value = false
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerGroupsScreen(store, apps.value, false, catalogueReady.value, true, onBack = {})
                    }
                }
            }
            assertTrue(until { findText(context.getString(R.string.drawer_groups_metadata_unavailable)) != null })
            for (name in listOf("Movie player", "Renamed player")) {
                scenario.onActivity {
                    apps.value = listOf(LauncherApp(key, name))
                    catalogueReady.value = true
                }
                assertTrue("Missing smart folder summary: $name", until { findText(name) != null })
            }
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
    fun disabledSmartFolderOnlyEnablesAndPreservesMembershipAcrossToggles() {
        val category = DrawerSmartCategory.GAMES
        val unavailable = AppKey("missing.smart", "Main", 11)
        store.update { groups ->
            groups.copy(folders = groups.folders.map {
                if (it.smartCategory == category) it.copy(
                    includedApps = listOf(unavailable, work),
                    excludedApps = listOf(personal),
                    memberOrder = listOf(unavailable, work),
                    keepAppsInMain = true,
                ) else it
            })
        }
        val before = store.state.value
        val original = before.folders.single { it.smartCategory == category }
        val title = context.getString(R.string.drawer_group_games)
        val edit = context.getString(R.string.drawer_groups_edit)
        val select = context.getString(R.string.drawer_groups_select_apps)
        val convert = context.getString(R.string.drawer_groups_convert)
        val enable = context.getString(R.string.drawer_groups_enable)
        val disable = context.getString(R.string.drawer_groups_disable)

        launch().use {
            val row = requireNotNull(reveal(true) {
                generateSequence(findText(title)) { it.parent }.firstOrNull { node ->
                    AccessibilityNodeInfoCompat.wrap(node).stateDescription?.toString() ==
                        context.getString(R.string.settings_wallpaper_scroll_off)
                }
            })
            assertFalse(row.isClickable)
            assertFalse(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(before, store.state.value)
            assertTrue(findDescription(context.getString(R.string.drawer_groups_back_list)) == null)

            tapDescription(context.getString(R.string.drawer_groups_options, title))
            assertTrue(until { findText(enable) != null })
            assertGroupMenuGeometry(listOf(enable), LayoutDirection.Ltr)
            assertTrue(findText(edit) == null)
            assertTrue(findText(select) == null)
            assertTrue(findText(convert) == null)
            assertTrue(findText(disable) == null)
            back()
            assertTrue(until { findText(enable) == null })
            assertEquals(before, store.state.value)

            tapDescription(context.getString(R.string.drawer_groups_options, title))
            tapText(enable)
            assertTrue(until { store.state.value.folders.single { it.id == original.id }.enabled })
            assertEquals(before.copy(folders = before.folders.map {
                if (it.id == original.id) original.copy(enabled = true) else it
            }), store.state.value)
            assertTrue(until { findText(enable) == null })
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_options, title)) != null })
            tapDescription(context.getString(R.string.drawer_groups_options, title))
            assertTrue(until { findText(edit) != null })
            assertGroupMenuGeometry(listOf(edit, select, disable, convert), LayoutDirection.Ltr)
            assertTrue(findText(select) != null)
            assertTrue(findText(convert) != null)
            assertTrue(findText(disable) != null)
            assertTrue(findText(enable) == null)
            tapText(disable)
            assertTrue(until { !store.state.value.folders.single { it.id == original.id }.enabled })
            assertEquals(before, store.state.value)
            assertTrue(until { findText(disable) == null })
            tapDescription(context.getString(R.string.drawer_groups_options, title))
            assertTrue(until { findText(enable) != null })
            assertTrue(findText(edit) == null)
            assertTrue(findText(select) == null)
            assertTrue(findText(convert) == null)
        }
    }

    @Test
    fun disabledManualFolderRetainsItsExistingActions() {
        val folder = DrawerFolder(title = "Manual", enabled = false, includedApps = listOf(work))
        store.addFolder(folder)
        launch().use {
            openOptions(folder.title!!)
            assertTrue(findText(context.getString(R.string.drawer_groups_select_apps)) != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_enable)) != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_convert)) != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_delete)) != null)
            back()
            assertEquals(folder, store.state.value.folders.single { it.id == folder.id })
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
                        LocalDensity provides Density(density.density * 1.6f, 2f),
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
            val menuDensity = context.resources.displayMetrics.density * 1.6f
            val minimum = (48 * menuDensity).toInt() - 1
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
            assertTrue(until { findText(context.getString(R.string.drawer_groups_enable)) != null })
            assertGroupMenuGeometry(listOf(context.getString(R.string.drawer_groups_enable)), LayoutDirection.Rtl)
            tapText(context.getString(R.string.drawer_groups_enable))
            assertTrue(until { store.state.value.folders.single { it.smartCategory == DrawerSmartCategory.GAMES }.enabled })
            assertTrue(until { findDescription(context.getString(R.string.drawer_groups_back_drawer)) != null })
            assertTrue(reveal(true) { findText(title) } != null)
            assertTrue(until {
                generateSequence(findText(title)) { it.parent }.any {
                    AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == context.getString(R.string.settings_wallpaper_scroll_on)
                }
            })
            tapDescription(context.getString(R.string.drawer_groups_options, title))
            val edit = context.getString(R.string.drawer_groups_edit)
            assertTrue(until { findText(edit) != null })
            assertGroupMenuGeometry(listOf(edit, context.getString(R.string.drawer_groups_select_apps), context.getString(R.string.drawer_groups_disable), context.getString(R.string.drawer_groups_convert)), LayoutDirection.Rtl)
            assertTrue(findText(context.getString(R.string.drawer_groups_select_apps)) != null)
            assertTrue(findText(context.getString(R.string.drawer_groups_disable)) != null)
            back()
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
        store.update { groups -> groups.copy(folders = groups.folders.map { if (it.smartCategory == DrawerSmartCategory.GAMES) it.copy(enabled = true) else it }) }
        launch().use { scenario ->
            val category = DrawerSmartCategory.GAMES
            val games = context.getString(R.string.drawer_group_games)
            scenario.onActivity { catalogueReady.value = false }
            openOptions(games)
            assertTrue(until {
                menuAction(context.getString(R.string.drawer_groups_convert))?.isEnabled == false
            })
            back()
            scenario.onActivity {
                catalogueReady.value = true
                metadataComplete.value = false
            }
            openOptions(games)
            assertTrue(until {
                menuAction(context.getString(R.string.drawer_groups_convert))?.isEnabled == false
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
                menuAction(context.getString(R.string.drawer_groups_convert))?.isEnabled == false
            })
            back()
            scenario.onActivity { profilesAvailable.value = true }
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

    private fun recreate(
        scenario: ActivityScenario<SettingsActivity>,
        registry: SaveableStateRegistry,
    ): SaveableStateRegistry {
        var saved: Map<String, List<Any?>> = emptyMap()
        scenario.onActivity { saved = registry.performSave() }
        scenario.recreate()
        return SaveableStateRegistry(saved) { true }
    }

    private fun setAutomatic(value: Boolean) {
        val automatic = context.getString(R.string.drawer_color_automatic)
        assertTrue("Automatic did not reach $value", until {
            val node = pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic }
                ?: return@until false
            if (node.isChecked != value) node.performAction(AccessibilityNodeInfo.ACTION_CLICK) else true
        })
        assertTrue(until {
            pickerRoot()?.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic }?.isChecked == value
        })
    }

    private fun appRoots(): Sequence<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.windows.asSequence()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .mapNotNull { it.root }
            .filter { it.packageName?.toString() == context.packageName && it.refresh() }
    }

    private fun pickerRoot(): AccessibilityNodeInfo? {
        val automatic = context.getString(R.string.drawer_color_automatic)
        return appRoots()
            .firstOrNull { root -> root.findVisible { it.isCheckable && it.contentDescription?.toString() == automatic } != null }
    }

    private fun injectTap(bounds: Rect): Pair<Boolean, Boolean> {
        val time = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0)
        val up = MotionEvent.obtain(time, time + 40, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        return try {
            val downInjected = automation.injectInputEvent(down, true)
            val upInjected = automation.injectInputEvent(up, true)
            downInjected to upInjected
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun assertGroupMenuGeometry(labels: List<String>, direction: LayoutDirection) {
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val screenWidth = metrics.widthPixels
        val tolerance = (4 * density).toInt() + 1
        val expectedWidth = minOf((196 * density).toInt(), screenWidth)
        val first = requireNotNull(findText(labels.first()))
        val window = requireNotNull(automation.windows.firstOrNull { it.id == first.windowId })
        val menuBounds = Rect().also(window::getBoundsInScreen)

        fun checkGeometry(condition: Boolean, failure: String, node: AccessibilityNodeInfo) {
            if (condition) return
            val details = buildString {
                appendLine("$failure: menu=$menuBounds, direction=$direction, density=$density, " +
                    "densityDpi=${metrics.densityDpi}, scaledDensity=${metrics.scaledDensity}, " +
                    "screen=${metrics.widthPixels}x${metrics.heightPixels}")
                generateSequence(node) { it.parent }.forEachIndexed { index, ancestor ->
                    val before = Rect().also(ancestor::getBoundsInScreen)
                    val refreshed = ancestor.refresh()
                    val after = Rect().also(ancestor::getBoundsInScreen)
                    appendLine("ancestor[$index] window=${ancestor.windowId} class=${ancestor.className} before=$before refreshed=$refreshed after=$after " +
                        "visible=${ancestor.isVisibleToUser} clickable=${ancestor.isClickable} enabled=${ancestor.isEnabled}")
                }
                automation.windows.forEach { candidate ->
                    val rect = Rect().also(candidate::getBoundsInScreen)
                    appendLine("window id=${candidate.id} type=${candidate.type} layer=${candidate.layer} " +
                        "active=${candidate.isActive} focused=${candidate.isFocused} bounds=$rect " +
                        "package=${candidate.root?.packageName}")
                }
            }
            org.junit.Assert.fail(details)
        }

        checkGeometry(menuBounds.width() >= expectedWidth - tolerance, "Menu container too narrow", first)
        checkGeometry(menuBounds.left >= 0 && menuBounds.right <= screenWidth, "Menu extends outside screen", first)
        if (direction == LayoutDirection.Ltr) {
            checkGeometry(screenWidth - menuBounds.right <= tolerance, "Menu is not trailing aligned", first)
        } else {
            checkGeometry(menuBounds.left <= tolerance, "Menu is not trailing aligned", first)
        }
        labels.forEach { label ->
            var item: AccessibilityNodeInfo? = null
            var bounds = Rect()
            val minimum = (48 * density).toInt() - 1
            val settled = until {
                item = findText(label)
                val clickable = generateSequence(item) { it.parent }.firstOrNull {
                    it.refresh() && it.isVisibleToUser && it.isClickable && it.isEnabled &&
                        it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK }
                } ?: return@until false
                bounds = Rect().also(clickable::getBoundsInScreen)
                bounds.width() >= minimum && bounds.height() >= minimum
            }
            val observed = requireNotNull(item) { "Menu action not visible: $label" }
            checkGeometry(settled, "Menu action has insufficient visible touch area or is inaccessible: $label ($bounds)", observed)
        }
    }

    private fun awaitGroupsList() {
        val ready = until {
            findDescription(context.getString(R.string.drawer_groups_back_drawer)) != null &&
                (find { it.isScrollable } != null ||
                    findDescription(context.getString(R.string.drawer_groups_add_tab)) != null ||
                    findDescription(context.getString(R.string.drawer_groups_add_folder)) != null)
        }
        if (!ready) {
            val diagnostics = buildString {
                appendLine("Groups list did not return")
                appendLine("back_drawer=${findDescription(context.getString(R.string.drawer_groups_back_drawer)) != null}, " +
                    "back_list=${findDescription(context.getString(R.string.drawer_groups_back_list)) != null}, " +
                    "scrollable=${this@DrawerGroupsScreenTest.find { it.isScrollable } != null}, " +
                    "enable=${findText(context.getString(R.string.drawer_groups_enable)) != null}, " +
                    "add_tab=${findDescription(context.getString(R.string.drawer_groups_add_tab)) != null}, " +
                    "add_folder=${findDescription(context.getString(R.string.drawer_groups_add_folder)) != null}")
                val windows = automation.windows.sortedByDescending { it.layer }
                appendLine("windows=${windows.size}")
                windows.forEach { window ->
                    val root = window.root
                    appendLine("window id=${window.id} type=${window.type} layer=${window.layer} " +
                        "active=${window.isActive} focused=${window.isFocused} " +
                        "rootPackage=${root?.packageName}")
                    var remaining = 200
                    fun dump(node: AccessibilityNodeInfo, depth: Int) {
                        if (remaining-- <= 0 || depth > 8) return
                        appendLine("${"  ".repeat(depth)}class=${node.className} text=${node.text} " +
                            "description=${node.contentDescription} visible=${node.isVisibleToUser} " +
                            "enabled=${node.isEnabled} clickable=${node.isClickable} scrollable=${node.isScrollable}")
                        for (index in 0 until node.childCount) {
                            node.getChild(index)?.let { dump(it, depth + 1) }
                        }
                    }
                    if (root?.packageName?.toString() == context.packageName) dump(root, 0)
                }
            }
            org.junit.Assert.fail(diagnostics)
        }
    }

    private fun openOptions(title: String, forward: Boolean = true) {
        awaitGroupsList()
        tapDescription(context.getString(R.string.drawer_groups_options, title), forward)
        assertTrue("Options menu did not open", until { findText(context.getString(R.string.drawer_groups_edit)) != null || findText(context.getString(R.string.drawer_groups_enable)) != null })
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

    private fun menuAction(label: String): AccessibilityNodeInfo? =
        generateSequence(findText(label)) { it.parent }.firstOrNull {
            it.refresh() && it.isVisibleToUser && it.isClickable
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
