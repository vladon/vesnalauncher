package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_COLLAPSE
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.settings.paletteColors
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class HomeEditOverviewTest {
    @Test
    fun systemPaletteWidgetSheetFollowsLightAndDarkThemes() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val preferences = activity.getSharedPreferences("overview_sheet_color_test", Context.MODE_PRIVATE)
                preferences.edit().clear().commit()
                try {
                    val context = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                            if (name == "vesna_launcher") preferences else super.getSharedPreferences(name, mode)
                    }
                    val appearance = AppearancePreferences(context)
                    appearance.palette = LauncherPalette.SYSTEM
                    val palette = context.paletteColors(LauncherPalette.SYSTEM)
                    for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                        appearance.themeMode = theme
                        val expected = palette.scheme(theme == ThemeMode.DARK)
                        val catalog = ComposeView(context)
                        HomeEditOverview(context, "Main page", true, null, null, {}, catalog, mutableStateOf(false), null)
                        val sheet = catalog.parent as ViewGroup
                        val sheetColor = (sheet.background as GradientDrawable).color!!.defaultColor
                        val header = sheet.getChildAt(0) as ViewGroup
                        val row = header.getChildAt(0) as ViewGroup
                        val widgets = row.children.filterIsInstance<TextView>()
                            .first { it.text.toString() == context.getString(R.string.home_edit_widgets) }
                        assertEquals("$theme sheet", expected.surfaceContainerHigh.toArgb(), sheetColor)
                        assertEquals("$theme heading", expected.onSurface.toArgb(), widgets.currentTextColor)
                        assertTrue("$theme heading contrast", ColorUtils.calculateContrast(widgets.currentTextColor, sheetColor) >= 4.5)
                    }
                } finally {
                    preferences.edit().clear().commit()
                }
            }
        }
    }

    @Test
    fun emptyExpandedCatalogFillsSheetAndAccessibilityCollapseRestoresPreview() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            lateinit var dialog: HomeEditOverview
            lateinit var catalog: ComposeView
            lateinit var collapsedBounds: Rect
            fun awaitLayout(change: () -> Unit) {
                val layout = CountDownLatch(1)
                scenario.onActivity {
                    catalog.doOnNextLayout { layout.countDown() }
                    change()
                }
                assertTrue("Widget catalog was not laid out", layout.await(3, TimeUnit.SECONDS))
            }

            scenario.onActivity { activity ->
                catalog = ComposeView(activity).apply {
                    setContent { WidgetCatalog(emptyList(), expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                }
                dialog = HomeEditOverview(activity, "Main page", true, null, null, {}, catalog, expanded, null)
            }
            try {
                awaitLayout { dialog.show() }
                awaitLayout {
                    assertTrue(
                        "The empty preview must leave room above gesture navigation",
                        catalog.height >= (80 * catalog.resources.displayMetrics.density).roundToInt()
                    )
                    collapsedBounds = (catalog.parent as View).boundsInWindow()
                    expanded.value = true
                }
                awaitLayout {
                    val sheet = catalog.parent as ViewGroup
                    val insets = ViewCompat.getRootWindowInsets(sheet)!!
                    val safeTop = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()).top
                    val expandedTop = sheet.boundsInWindow().top
                    val density = sheet.resources.displayMetrics.density
                    assertTrue("Expanded sheet must start below the status bar", expandedTop >= safeTop)
                    assertTrue("Expanded sheet must start near the status bar", expandedTop <= safeTop + (16 * density).roundToInt())
                    val handle = (sheet.getChildAt(0) as ViewGroup).children.single { it.contentDescription == sheet.context.getString(R.string.home_edit_widgets) }
                    assertTrue("The handle must expose accessible collapse", ViewCompat.performAccessibilityAction(handle, ACTION_COLLAPSE.id, null))
                }
                scenario.onActivity { assertEquals(collapsedBounds, (catalog.parent as View).boundsInWindow()) }
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun collapsedPreviewRespectsNavigationModesAndExpandedKeyboardInsets() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            lateinit var dialog: HomeEditOverview
            lateinit var catalog: ComposeView
            lateinit var root: ViewGroup
            var pageChosen = false
            var moreOpened = false

            fun dp(value: Int) = (value * catalog.resources.displayMetrics.density).roundToInt()
            fun insets(nav: Int, tappable: Int, ime: Int = 0) = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(dp(12), dp(32), dp(20), 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, dp(nav)))
                .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, dp(tappable)))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, dp(ime)))
                .setVisible(WindowInsetsCompat.Type.ime(), ime > 0)
                .build()
            fun awaitLayout(change: () -> Unit) {
                val layout = CountDownLatch(1)
                scenario.onActivity {
                    catalog.doOnNextLayout { layout.countDown() }
                    change()
                }
                assertTrue("Widget catalog was not laid out", layout.await(3, TimeUnit.SECONDS))
            }

            scenario.onActivity { activity ->
                val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
                val info = AppWidgetProviderInfo().apply {
                    provider = ComponentName(activity.packageName, "${activity.packageName}.FixtureWidget")
                }
                val providers = listOf(WidgetCatalogProvider(
                    activity.packageName, serial, "Fixture provider", lazy { null },
                    listOf(WidgetPickerEntry(info, "Fixture widget", 1 to 1)),
                ))
                catalog = ComposeView(activity).apply {
                    setContent { WidgetCatalog(providers, expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                }
                dialog = HomeEditOverview(
                    activity, "Main page", true, { pageChosen = true }, {}, {}, catalog, expanded,
                    { moreOpened = true },
                )
            }
            try {
                awaitLayout { dialog.show() }
                scenario.onActivity { activity ->
                    root = dialog.findViewById<ViewGroup>(android.R.id.content)!!.getChildAt(0) as ViewGroup
                    val position = IntArray(2)
                    root.getLocationOnScreen(position)
                    val windowBottom = activity.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.bottom
                    assertEquals("Overview must reach behind the navigation bar", windowBottom, position[1] + root.height)
                    root.layoutDirection = View.LAYOUT_DIRECTION_RTL
                }

                awaitLayout { ViewCompat.dispatchApplyWindowInsets(root, insets(nav = 24, tappable = 0)) }
                scenario.onActivity {
                    val sheet = catalog.parent as ViewGroup
                    val page = root.children.single { it.contentDescription == "Main page" }
                    val row = (sheet.getChildAt(0) as ViewGroup).getChildAt(0) as ViewGroup
                    val more = row.children.single { it.contentDescription == it.context.getString(R.string.home_edit_more_options) }
                    val handle = (sheet.getChildAt(0) as ViewGroup).children.single { it.contentDescription == sheet.context.getString(R.string.home_edit_widgets) }
                    assertTrue("Page button must keep a 48dp touch target", page.width >= dp(48) && page.height >= dp(48))
                    assertTrue("Handle must keep a 48dp touch target", handle.width >= dp(48) && handle.height >= dp(48))
                    val padding = Rect()
                    assertTrue("Page badge must be inset within its touch target", page.background.getPadding(padding) && padding.left > 0)
                    assertTrue("Overflow must keep a 48dp touch target", more.width >= dp(48) && more.height >= dp(48))
                    assertTrue("Overflow must remain usable", more.performClick() && moreOpened)
                    assertEquals(root.boundsInWindow().bottom, catalog.boundsInWindow().bottom)
                    assertTrue("Preview must leave at least 48dp above gesture navigation",
                        root.boundsInWindow().bottom - dp(24) - catalog.boundsInWindow().top >= dp(48))
                    assertTrue("Preview must respect asymmetric side insets",
                        catalog.boundsInWindow().left >= root.boundsInWindow().left + dp(12) &&
                            catalog.boundsInWindow().right <= root.boundsInWindow().right - dp(20))
                }

                awaitLayout { ViewCompat.dispatchApplyWindowInsets(root, insets(nav = 48, tappable = 48)) }
                scenario.onActivity {
                    assertTrue("Preview must stay above button navigation",
                        catalog.boundsInWindow().bottom <= root.boundsInWindow().bottom - dp(48))
                }

                awaitLayout { expanded.value = true }
                awaitLayout { ViewCompat.dispatchApplyWindowInsets(root, insets(nav = 24, tappable = 0, ime = 220)) }
                scenario.onActivity {
                    val sheet = catalog.parent as ViewGroup
                    val handle = (sheet.getChildAt(0) as ViewGroup).children.single { it.contentDescription == sheet.context.getString(R.string.home_edit_widgets) }
                    assertTrue("Expanded catalog must not overlap the handle's touch target",
                        catalog.boundsInWindow().top >= handle.boundsInWindow().bottom)
                    assertTrue("Expanded content must stay above the keyboard",
                        catalog.boundsInWindow().bottom <= root.boundsInWindow().bottom - dp(220))
                    assertEquals(View.GONE, root.children.single { it.contentDescription == "Main page" }.visibility)
                    assertTrue("Expanded sheet must remain below the top inset", sheet.boundsInWindow().top >= dp(32))
                }

                awaitLayout { ViewCompat.dispatchApplyWindowInsets(root, insets(nav = 24, tappable = 0)) }
                awaitLayout {
                    val sheet = catalog.parent as ViewGroup
                    val handle = (sheet.getChildAt(0) as ViewGroup).children.single { it.contentDescription == sheet.context.getString(R.string.home_edit_widgets) }
                    assertTrue(ViewCompat.performAccessibilityAction(handle, ACTION_COLLAPSE.id, null))
                }
                scenario.onActivity {
                    val page = root.children.single { it.contentDescription == "Main page" }
                    assertTrue("Page selection must remain usable", page.performClick() && pageChosen)
                }
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun collapsedCatalogScrollsAndSelectedWidgetReachesPicker() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (isVisibleToUser && predicate(this)) return this
            for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
            return null
        }
        fun awaitNode(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.rootInActiveWindow?.findVisible(predicate)?.let { return it }
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Could not find $description")
        }
        fun tap(node: AccessibilityNodeInfo) {
            val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
            assertTrue("Target must be clickable", clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }

        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            val selectionEnabled = mutableStateOf(false)
            val selected = AtomicReference<AppWidgetProviderInfo?>()
            lateinit var dialog: HomeEditOverview
            scenario.onActivity { activity ->
                val user = Process.myUserHandle()
                val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
                val component = ComponentName(activity, WidgetFixtureProvider::class.java)
                val info = AppWidgetManager.getInstance(activity).getInstalledProvidersForProfile(user)
                    .first { it.provider == component }
                val providers = listOf("A", "B", "C").map { suffix ->
                    WidgetCatalogProvider(
                        "fixture.$suffix", serial, "Provider $suffix", lazy { null },
                        listOf(WidgetPickerEntry(info, "Widget $suffix", 1 to 1)),
                    )
                }
                val catalog = ComposeView(activity).apply {
                    setContent { WidgetCatalog(providers, expanded.value, { expanded.value = true }, selected::set, { _, _ -> }, selectionEnabled = selectionEnabled.value) }
                }
                dialog = HomeEditOverview(activity, "Main page", true, null, {}, {}, catalog, expanded, null)
                dialog.show()
            }
            try {
                val scroll = awaitNode("scrollable collapsed catalog") {
                    it.isScrollable && it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
                }
                assertTrue("Collapsed catalog must scroll", scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                tap(awaitNode("second provider") { it.text?.toString()?.contains("Provider B") == true })
                fun widgetRow(node: AccessibilityNodeInfo): AccessibilityNodeInfo =
                    generateSequence(node) { it.parent }.first { row ->
                        row.isClickable
                    }
                val disabledWidget = widgetRow(awaitNode("second provider's widget") { it.text?.toString()?.contains("Widget B") == true })
                assertFalse("Widget selection must initially be disabled", disabledWidget.isEnabled)
                disabledWidget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertNull(selected.get())
                scenario.onActivity { selectionEnabled.value = true }
                clickWhenEnabled(disabledWidget)

                assertEquals(ComponentName(instrumentation.targetContext, WidgetFixtureProvider::class.java), selected.get()?.provider)
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun loadingCatalogIsNotReportedAsEmptyAndCanExpand() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (isVisibleToUser && predicate(this)) return this
            for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
            return null
        }
        fun find(text: String): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow?.findVisible { it.text?.toString() == text }
        }
        fun await(text: String): AccessibilityNodeInfo {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                find(text)?.let { return it }
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Could not find $text")
        }

        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            val providers = mutableStateOf<List<WidgetCatalogProvider>?>(null)
            lateinit var dialog: HomeEditOverview
            lateinit var catalog: ComposeView
            scenario.onActivity { activity ->
                catalog = ComposeView(activity).apply {
                    setContent { WidgetCatalog(providers.value, expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                }
                dialog = HomeEditOverview(activity, "Main page", true, null, null, {}, catalog, expanded, null)
                dialog.show()
            }
            try {
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                val loading = context.getString(R.string.widget_picker_loading)
                val empty = context.getString(R.string.widget_picker_empty)
                val loadingNode = await(loading)
                assertNull("Loading must not be announced as an empty catalog", find(empty))
                val target = generateSequence(loadingNode) { it.parent }.first { it.isClickable }
                assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                scenario.onActivity { assertTrue("The loading catalog must be expandable", expanded.value) }
                scenario.onActivity { providers.value = emptyList() }
                await(empty)
                assertNull("Loading must end after the actual empty result", find(loading))
            } catch (failure: Throwable) {
                failure.addSuppressed(AssertionError(widgetCatalogDiagnostics(automation, dialog, catalog)))
                throw failure
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun inaccessibleInitialProfileNeverShowsCatalog() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val expanded = mutableStateOf(false)
                val catalog = ComposeView(activity).apply {
                    setContent { WidgetCatalog(null, expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                }
                val dialog = HomeEditOverview(
                    activity, "Main page", true, null, null, {}, catalog, expanded, null,
                    catalogProfileSerials = setOf(Long.MAX_VALUE),
                )
                try {
                    dialog.show()
                    assertFalse("An inaccessible profile must prevent the dialog from showing", dialog.isShowing)
                    assertFalse("The catalog must not be visible before dismissal", catalog.isShown)
                } finally {
                    dialog.dismiss()
                }
            }
        }
    }

    @Test
    fun lateCatalogResultRejectsProfileChangesAndDismissedDialogs() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val profiles = accessibleWidgetProfiles(activity).toSet()
                val personal = Process.myUserHandle()
                assertTrue("Current profile must be accessible", personal in profiles)
                val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(personal)
                fun showOverview(): HomeEditOverview {
                    val expanded = mutableStateOf(false)
                    val catalog = ComposeView(activity).apply {
                        setContent { WidgetCatalog(null, expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                    }
                    return HomeEditOverview(activity, "Main page", true, null, null, {}, catalog, expanded, null).also { it.show() }
                }

                val changedProfiles = showOverview()
                try {
                    assertTrue(changedProfiles.acceptCatalogProfiles(profiles, setOf(serial)))
                    assertFalse("A changed profile set must reject and dismiss the catalog",
                        changedProfiles.acceptCatalogProfiles(profiles - personal, setOf(serial)))
                    assertFalse(changedProfiles.isShowing)
                    assertFalse("A result after dismissal must not be accepted",
                        changedProfiles.acceptCatalogProfiles(profiles, setOf(serial)))
                } finally {
                    changedProfiles.dismiss()
                }
                val invalidSerial = showOverview()
                try {
                    assertFalse("A provider for an inaccessible serial must be rejected",
                        invalidSerial.acceptCatalogProfiles(profiles, setOf(Long.MAX_VALUE)))
                    assertFalse(invalidSerial.isShowing)
                } finally {
                    invalidSerial.dismiss()
                }
            }
        }
    }

    @Test
    fun slowProviderIconDoesNotBlockTheMainThread() {
        val iconStarted = CountDownLatch(1)
        val releaseIcon = CountDownLatch(1)
        val mainWasBlocked = java.util.concurrent.atomic.AtomicBoolean(true)
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            lateinit var dialog: HomeEditOverview
            scenario.onActivity { activity ->
                val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
                val info = AppWidgetProviderInfo().apply {
                    provider = ComponentName(activity.packageName, "${activity.packageName}.FixtureWidget")
                }
                val icon = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                    mainWasBlocked.set(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                    iconStarted.countDown()
                    releaseIcon.await(15, TimeUnit.SECONDS)
                    android.graphics.drawable.ColorDrawable(android.graphics.Color.MAGENTA)
                }
                val provider = WidgetCatalogProvider(
                    activity.packageName, serial, "Slow fixture", icon,
                    listOf(WidgetPickerEntry(info, "Slow widget", 1 to 1)),
                )
                val catalog = ComposeView(activity).apply {
                    setContent { WidgetCatalog(listOf(provider), expanded.value, { expanded.value = true }, {}, { _, _ -> }) }
                }
                dialog = HomeEditOverview(activity, "Main page", true, null, null, {}, catalog, expanded, null)
                dialog.show()
            }
            try {
                assertTrue("Visible provider icon was not requested", iconStarted.await(5, TimeUnit.SECONDS))
                assertFalse("Provider icon discovery must run off the main thread", mainWasBlocked.get())
                val responsive = CountDownLatch(1)
                android.os.Handler(android.os.Looper.getMainLooper()).post { responsive.countDown() }
                assertTrue("The UI thread must remain responsive while an icon loads", responsive.await(3, TimeUnit.SECONDS))
            } finally {
                releaseIcon.countDown()
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.rootInActiveWindow?.findVisible(predicate)
    }

    private fun await(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            find(predicate)?.let { return it }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Could not find $description")
    }

    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)

    private fun clickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo =
        generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
            ?: throw AssertionError("Accessible label has no clickable ancestor")

    private fun profileControl(node: AccessibilityNodeInfo): AccessibilityNodeInfo =
        generateSequence(node) { it.parent }.firstOrNull { it.isSelected || it.isClickable }
            ?: throw AssertionError("Profile label has no selected or clickable ancestor")

    @Test
    fun pausedAndLockedWorkCatalogOfferRecoveryWithoutExposingWidgets() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val work = context.getString(R.string.drawer_tab_work)
        val personal = context.getString(R.string.widget_picker_tab_personal)
        val warning = context.getString(R.string.widget_picker_work_shortcuts_unavailable)
        val empty = context.getString(R.string.widget_picker_empty)
        val search = context.getString(R.string.widget_picker_search_hint)
        val minTarget = (48 * context.resources.displayMetrics.density).roundToInt()
        fun label(text: String) = await(text) { it.text?.toString() == text }

        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(true)
            val dark = mutableStateOf(false)
            val paused = mutableStateOf(true)
            val recovered = AtomicReference<Boolean?>()
            lateinit var dialog: HomeEditOverview
            scenario.onActivity { activity ->
                val user = Process.myUserHandle()
                val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
                val info = AppWidgetManager.getInstance(activity).getInstalledProvidersForProfile(user)
                    .first { it.provider == ComponentName(activity, WidgetFixtureProvider::class.java) }
                val widgets = listOf(WidgetPickerEntry(info, "Clock", 1 to 1))
                val providers = listOf(
                    WidgetCatalogProvider("personal.first", serial, "Personal publisher", lazy { null }, widgets),
                    WidgetCatalogProvider("work.first", serial + 1, "Work publisher", lazy { null }, widgets),
                )
                val catalog = ComposeView(activity).apply {
                    setContent {
                        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.7f)) {
                            VesnaTheme(dark = dark.value) {
                                val isPaused = paused.value
                                WidgetCatalogContent(
                                    providers, serial, hasWorkProfile = true, expanded = expanded.value,
                                    onExpand = { expanded.value = true }, onPick = {}, onShortcut = { _, _ -> },
                                    workRecovery = WidgetWorkRecovery(paused = isPaused) { recovered.set(isPaused) },
                                )
                            }
                        }
                    }
                }
                dialog = HomeEditOverview(activity, "Main page", true, null, null, {}, catalog, expanded, null)
                dialog.show()
            }
            try {
                for (isDark in listOf(false, true)) for (isPaused in listOf(true, false)) {
                    scenario.onActivity {
                        dark.value = isDark
                        paused.value = isPaused
                    }
                    val message = context.getString(if (isPaused) R.string.widget_picker_work_paused else R.string.widget_picker_work_locked)
                    val action = context.getString(if (isPaused) R.string.drawer_work_resume else R.string.drawer_work_open_security_settings)
                    assertTrue(clickable(label(work)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    label(message)
                    assertTrue(profileControl(label(work)).isSelected)
                    assertNull("Stale work provider", find { it.text?.contains("Work publisher") == true })
                    assertNull("Shortcut warning", find { it.text?.toString() == warning })
                    assertNull("Empty catalog", find { it.text?.toString() == empty })
                    assertNull("Work search", find { it.isEditable || it.contentDescription?.toString() == search })
                    val button = clickable(label(action))
                    val target = bounds(button)
                    assertTrue("$action needs a 48dp target", target.width() >= minTarget && target.height() >= minTarget)
                    assertTrue(button.isEnabled && button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(action, isPaused, recovered.getAndSet(null))

                    assertTrue(clickable(label(personal)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await("personal search") { it.isEditable }
                    await("personal provider") { it.text?.contains("Personal publisher") == true }
                    assertTrue(profileControl(label(personal)).isSelected)
                    assertNull(find { it.text?.toString() == message || it.text?.toString() == action })
                }
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun expandedCatalogSearchPrecedesRtlProfilesAndKeepsResultsPrivate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        lateinit var dialog: HomeEditOverview
        lateinit var catalog: ComposeView
        fun setSearch(text: String) {
            val field = await("catalog search") { it.isEditable }
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        }

        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            lateinit var info: AppWidgetProviderInfo
            val selected = AtomicReference<AppWidgetProviderInfo?>()
            scenario.onActivity { activity ->
                val user = Process.myUserHandle()
                val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
                info = AppWidgetManager.getInstance(activity).getInstalledProvidersForProfile(user)
                    .first { it.provider == ComponentName(activity, WidgetFixtureProvider::class.java) }
                info.previewImage = R.drawable.ic_search
                fun provider(packageName: String, profile: Long, title: String, widget: String) =
                    WidgetCatalogProvider(packageName, profile, title, lazy { null },
                        listOf(WidgetPickerEntry(info, widget, 1 to 1)))
                val providers = listOf(
                    provider("personal.first", serial, "Personal publisher", "Personal Clock"),
                    provider("personal.second", serial, "Other publisher", "Personal Note"),
                    provider("work.first", serial + 1, "Work publisher", "Work Clock"),
                )
                catalog = ComposeView(activity).apply {
                    setContent {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            WidgetCatalogContent(providers, serial, true, expanded.value, { expanded.value = true }, selected::set, { _, _ -> })
                        }
                    }
                }
                dialog = HomeEditOverview(activity, "Main page", true, null, null, {}, catalog, expanded, null)
                dialog.show()
            }
            try {
                val context = instrumentation.targetContext
                val handle = await("expandable widget handle") {
                    it.contentDescription?.toString() == context.getString(R.string.home_edit_widgets) &&
                        it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_EXPAND }
                }
                assertTrue(handle.performAction(AccessibilityNodeInfo.ACTION_EXPAND))
                val dp = context.resources.displayMetrics.density
                val search = bounds(await("catalog search") { it.isEditable })
                val personalLabel = context.getString(R.string.widget_picker_tab_personal)
                val workLabel = context.getString(R.string.drawer_tab_work)
                val personalTab = profileControl(await("personal profile") { it.text?.toString() == personalLabel })
                val workProfileTab = profileControl(await("work profile") { it.text?.toString() == workLabel })
                assertTrue("Personal must initially be selected", personalTab.isSelected)
                assertTrue("Work must initially be unselected and clickable", !workProfileTab.isSelected && workProfileTab.isClickable)
                val personal = bounds(personalTab)
                val work = bounds(workProfileTab)
                assertTrue("Search must be above the profile controls: search=$search, personal=$personal, work=$work",
                    search.bottom <= minOf(personal.top, work.top))
                assertTrue("RTL must place Work before Personal", work.centerX() < personal.centerX())
                for (rect in listOf(search, personal, work)) {
                    assertTrue("Search and profile controls need 48dp touch targets",
                        rect.width() >= (48 * dp).roundToInt() && rect.height() >= (48 * dp).roundToInt())
                }
                val first = bounds(clickable(await("first provider") { it.text?.toString()?.contains("Personal publisher") == true }))
                val second = bounds(clickable(await("second provider") { it.text?.toString()?.contains("Other publisher") == true }))
                assertTrue("Provider cards should have a narrow gap",
                    second.top - first.bottom in 0..(4 * dp).roundToInt())

                setSearch("lock")
                await("no matching widgets") { it.text?.toString() == context.getString(R.string.widget_picker_no_matches) }
                assertNull(find { it.text?.toString() == context.getString(R.string.widget_picker_empty) })
                scenario.onActivity { dialog.onBackPressedDispatcher.onBackPressed() }
                await("Back restores the profile tabs without closing the catalog") { it.text?.toString() == personalLabel }
                assertTrue(expanded.value)

                setSearch("Clock")
                val filtered = clickable(await("collapsed matching provider") {
                    it.text?.toString()?.contains("Personal publisher") == true &&
                        generateSequence(it) { node -> node.parent }.firstOrNull { node -> node.isClickable }
                            ?.findVisible { node -> node.text?.toString()?.contains("Personal Clock") == true } != null
                })
                assertTrue("The provider must summarize its matching widget",
                    filtered.findVisible { it.text?.toString()?.contains("Personal Clock") == true } != null)
                assertTrue(filtered.actionList.any { it.id == AccessibilityNodeInfo.ACTION_EXPAND })
                assertNull(find { it.text?.toString()?.contains("1 × 1") == true })
                assertNull(find { it.text?.toString() == personalLabel })
                assertNull(find { it.text?.toString() == workLabel })
                assertNull(find { it.text?.toString()?.contains("Work publisher") == true })
                assertTrue(filtered.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val widget = clickable(await("expanded matching widget") {
                    it.text?.toString()?.contains("1 × 1") == true
                })
                assertTrue("The expanded widget must retain its label",
                    widget.findVisible { it.text?.toString()?.contains("Personal Clock") == true } != null)
                var previewBounds: Rect? = null
                val previewDeadline = SystemClock.uptimeMillis() + 5_000
                do {
                    scenario.onActivity {
                        fun descendants(view: View): Sequence<View> = sequence {
                            yield(view)
                            if (view is ViewGroup) view.children.forEach { yieldAll(descendants(it)) }
                        }
                        val preview = descendants(catalog).filterIsInstance<ImageView>()
                            .firstOrNull { it.drawable != null && it.width > (100 * dp).roundToInt() }
                        if (preview != null) {
                            val location = IntArray(2)
                            preview.getLocationOnScreen(location)
                            previewBounds = Rect(location[0], location[1], location[0] + preview.width, location[1] + preview.height)
                            assertTrue("Widget preview should be large and square", abs(preview.width - preview.height) <= 1)
                        }
                    }
                    if (previewBounds == null) SystemClock.sleep(50)
                } while (previewBounds == null && SystemClock.uptimeMillis() < previewDeadline)
                val loadedPreviewBounds = previewBounds ?: throw AssertionError("Widget preview did not load")
                val loadedWidget = clickable(await("loaded matching widget") {
                    it.text?.toString()?.contains("1 × 1") == true
                })
                val widgetBounds = bounds(loadedWidget)
                assertTrue("Widget preview should be centered",
                    abs(loadedPreviewBounds.centerX() - widgetBounds.centerX()) <= (2 * dp).roundToInt())
                assertTrue("Expanded widget must occupy the centered content width", widgetBounds.width() >= first.width() - (2 * dp).roundToInt())
                assertTrue("Expanded widget must retain a touch target", widgetBounds.height() >= (48 * dp).roundToInt())
                assertTrue(loadedWidget.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals(info.provider, selected.get()?.provider)
                selected.set(null)

                val clearLabel = context.getString(R.string.drawer_clear_search)
                val clear = clickable(await("clear search") { it.contentDescription?.toString() == clearLabel })
                val clearBounds = bounds(clear)
                assertTrue("Clear needs a 48dp touch target: bounds=$clearBounds, density=$dp",
                    clearBounds.width() >= (48 * dp).roundToInt() && clearBounds.height() >= (48 * dp).roundToInt())
                assertTrue(clear.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertNull("Clearing search must not pick a widget", selected.get())
                val workTab = clickable(await("restored work profile") { it.text?.toString() == workLabel })
                assertTrue(workTab.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await("work provider") { it.text?.toString()?.contains("Work publisher") == true }
                assertNull(find { it.text?.toString()?.contains("Personal publisher") == true })
                setSearch("Clock")
                val workResult = clickable(await("work search result") {
                    it.text?.toString()?.contains("Work publisher") == true &&
                        generateSequence(it) { node -> node.parent }.firstOrNull { node -> node.isClickable }
                            ?.findVisible { node -> node.text?.toString()?.contains("Work Clock") == true } != null
                })
                assertTrue("The work result must summarize its matching widget",
                    workResult.findVisible { it.text?.toString()?.contains("Work Clock") == true } != null)
                assertNull(find { it.text?.toString()?.contains("Personal Clock") == true })
                assertTrue(clickable(await("clear work search") {
                    it.contentDescription?.toString() == clearLabel
                }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(clickable(await("restored personal profile") {
                    it.text?.toString() == personalLabel
                }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await("restored personal provider") { it.text?.toString()?.contains("Personal publisher") == true }
                assertNull(find { it.text?.toString()?.contains("Work publisher") == true })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                val editor = await("catalog search for keyboard input") { it.isEditable }
                if (!editor.isFocused) assertTrue(editor.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                await("keyboard-focused catalog search") { it.isEditable && it.isFocused }
                instrumentation.sendStringSync("Clock")
                await("keyboard search text") { it.isEditable && it.text?.toString() == "Clock" }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                await("keyboard-focused clear search") { node ->
                    node.isFocused && node.findVisible { it.contentDescription?.toString() == clearLabel } != null
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
                await("empty keyboard-focused catalog search") { it.isEditable && it.isFocused && it.text.isNullOrEmpty() }
                instrumentation.sendStringSync("Clock")
                await("continued keyboard search") { it.isEditable && it.text?.toString() == "Clock" }
                assertNull("Keyboard clear must not pick a widget", selected.get())
            } catch (failure: Throwable) {
                failure.addSuppressed(AssertionError(widgetCatalogDiagnostics(automation, dialog, catalog)))
                throw failure
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    @Test
    fun shortcutGridKeepsRtlOrderCentersOddItemAndSelectsWithoutHostPermission() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        lateinit var dialog: HomeEditOverview
        lateinit var catalog: ComposeView
        fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (isVisibleToUser && predicate(this)) return this
            for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
            return null
        }
        fun await(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.rootInActiveWindow?.findVisible(predicate)?.let { return it }
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Could not find $description")
        }
        fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
        fun clickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo =
            generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
                ?: throw AssertionError("Accessible label has no clickable ancestor")

        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val expanded = mutableStateOf(false)
            val selectionEnabled = mutableStateOf(false)
            lateinit var provider: WidgetCatalogProvider
            val providers = mutableStateOf(emptyList<WidgetCatalogProvider>())
            val selected = AtomicReference<Pair<Long, ComponentName>?>()
            scenario.onActivity { activity ->
                val user = Process.myUserHandle()
                val serial = activity.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
                val launcherActivity = activity.getSystemService(LauncherApps::class.java)
                    .getActivityList(activity.packageName, user).first()
                provider = WidgetCatalogProvider(
                    activity.packageName, serial, "Shortcut publisher", lazy { null }, emptyList(),
                    listOf(
                        WidgetShortcutEntry(launcherActivity, "First shortcut", lazy { null }),
                        WidgetShortcutEntry(launcherActivity, "Second shortcut", lazy { null }),
                    ),
                )
                providers.value = listOf(provider)
                catalog = ComposeView(activity).apply {
                    setContent {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            WidgetCatalogContent(providers.value, serial, false, expanded.value, { expanded.value = true }, {},
                                { selectedSerial, entry -> selected.set(selectedSerial to entry.componentName) },
                                selectionEnabled = selectionEnabled.value)
                        }
                    }
                }
                dialog = HomeEditOverview(activity, "Main page", true, null, null, {}, catalog, expanded, null)
                dialog.show()
            }
            try {
                val context = instrumentation.targetContext
                val handle = await("expandable widget handle") {
                    it.contentDescription?.toString() == context.getString(R.string.home_edit_widgets) &&
                        it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_EXPAND }
                }
                assertTrue(handle.performAction(AccessibilityNodeInfo.ACTION_EXPAND))
                val header = clickable(await("shortcut publisher") { it.text?.toString()?.contains("Shortcut publisher") == true })
                val headerBounds = bounds(header)
                assertTrue(header.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val first = clickable(await("first shortcut") { it.text?.toString()?.contains("First shortcut") == true })
                val second = clickable(await("second shortcut") { it.text?.toString()?.contains("Second shortcut") == true })
                val firstBounds = bounds(first)
                val secondBounds = bounds(second)
                val dp = instrumentation.targetContext.resources.displayMetrics.density
                assertTrue("RTL must place the first shortcut on the right", firstBounds.centerX() > secondBounds.centerX())
                assertTrue("Shortcuts should share a row", abs(firstBounds.centerY() - secondBounds.centerY()) <= (2 * dp).roundToInt())
                for (rect in listOf(firstBounds, secondBounds)) {
                    assertTrue("Shortcut cells need 48dp touch targets",
                        rect.width() >= (48 * dp).roundToInt() && rect.height() >= (48 * dp).roundToInt())
                }
                assertFalse("Shortcut selection must initially be disabled", second.isEnabled)
                second.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertNull(selected.get())
                scenario.onActivity { selectionEnabled.value = true }
                clickWhenEnabled(second)
                assertEquals(provider.userSerial to provider.shortcuts[1].info.componentName, selected.get())

                scenario.onActivity {
                    providers.value = listOf(provider.copy(shortcuts = listOf(provider.shortcuts.first().copy(label = "Solo shortcut"))))
                }
                val soloButton = clickable(await("single shortcut") { it.text?.toString()?.contains("Solo shortcut") == true })
                // The label can already be centered while Android still caches the previous two-column parent.
                assertTrue(soloButton.refresh())
                val solo = bounds(soloButton)
                assertTrue("An odd shortcut must be centered in the provider",
                    abs(solo.centerX() - headerBounds.centerX()) <= (2 * dp).roundToInt())
                assertTrue("A single shortcut should use half of the provider width",
                    abs(solo.width() * 2 - headerBounds.width()) <= (2 * dp).roundToInt())
            } catch (failure: Throwable) {
                failure.addSuppressed(AssertionError(widgetCatalogDiagnostics(automation, dialog, catalog)))
                throw failure
            } finally {
                scenario.onActivity { dialog.dismiss() }
            }
        }
    }

    private fun clickWhenEnabled(row: AccessibilityNodeInfo) {
        // Older UiAutomation versions cache the disabled Compose node after recomposition.
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (row.refresh() && row.isEnabled) {
                assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                return
            }
            SystemClock.sleep(50)
        }
        throw AssertionError("Catalog row did not become enabled")
    }

    private fun View.boundsInWindow(): Rect {
        val location = IntArray(2)
        getLocationInWindow(location)
        val (x, y) = location
        return Rect(x, y, x + width, y + height)
    }
}

internal fun widgetCatalogDiagnostics(
    automation: android.app.UiAutomation,
    dialog: HomeEditOverview,
    catalog: ComposeView,
): String {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    val state = AtomicReference("main thread did not respond")
    val latch = CountDownLatch(1)
    android.os.Handler(android.os.Looper.getMainLooper()).post {
        try {
            val visible = Rect()
            val hasVisibleBounds = catalog.getGlobalVisibleRect(visible)
            state.set(
                "dialogShowing=${dialog.isShowing}, catalogAttached=${catalog.isAttachedToWindow}, " +
                    "catalogShown=${catalog.isShown}, catalogSize=${catalog.width}x${catalog.height}, " +
                    "catalogVisible=$hasVisibleBounds, visibleBounds=$visible"
            )
        } finally {
            latch.countDown()
        }
    }
    latch.await(1, TimeUnit.SECONDS)

    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
    val root = automation.rootInActiveWindow
    if (root == null) return "${state.get()}\nActive accessibility window: null"
    if (root.packageName?.toString() != context.packageName) {
        return "${state.get()}\nActive accessibility window belongs to another package; tree omitted"
    }
    val labels = listOf(
        context.getString(R.string.home_edit_widgets),
        context.getString(R.string.widget_picker_search_hint),
        context.getString(R.string.widget_picker_tab_personal),
        context.getString(R.string.drawer_tab_work),
        context.getString(R.string.drawer_clear_search),
        "Personal publisher", "Other publisher", "Work publisher", "Personal Clock", "Work Clock",
        "Shortcut publisher", "First shortcut", "Second shortcut", "Solo shortcut", "1 × 1",
        "Fixture publisher", "Fixture clock", "Configured fixture",
    )
    fun label(value: CharSequence?): String {
        if (value == null) return "null"
        val matches = labels.filter { value.contains(it, ignoreCase = false) }
        return if (matches.isEmpty()) "<redacted>" else matches.joinToString("|")
    }
    val output = StringBuilder(state.get()).append("\nActive accessibility tree:\n")
    var count = 0
    fun appendNode(node: AccessibilityNodeInfo, depth: Int) {
        if (count >= 160) return
        if (node.packageName != null && node.packageName.toString() != context.packageName) {
            output.append("  ".repeat(depth)).append("<other package omitted>\n")
            return
        }
        count++
        val bounds = Rect().also(node::getBoundsInScreen)
        output.append("  ".repeat(depth))
            .append(node.className)
            .append(" text=").append(label(node.text))
            .append(" description=").append(label(node.contentDescription))
            .append(" visible=").append(node.isVisibleToUser)
            .append(" clickable=").append(node.isClickable)
            .append(" editable=").append(node.isEditable)
            .append(" selected=").append(node.isSelected)
            .append(" bounds=").append(bounds)
            .append(" actions=").append(node.actionList.joinToString(",") { it.id.toString() })
            .append('\n')
        for (index in 0 until node.childCount) node.getChild(index)?.let { appendNode(it, depth + 1) }
    }
    appendNode(root, 0)
    if (count >= 160) output.append("<tree truncated>\n")
    return output.toString()
}
