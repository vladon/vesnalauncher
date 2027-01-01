package dev.vladon.vesna.launcher.settings

import android.app.SearchManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.ui.HomeActivity
import dev.vladon.vesna.launcher.ui.SearchProvider
import dev.vladon.vesna.launcher.ui.SearchProviderCache
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchSettingsPreviewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation
    private val started = AtomicReference<Intent?>()
    private lateinit var fixtureName: String
    private lateinit var fixtureContext: Context
    private lateinit var preferences: LauncherSearchPreferences

    @Before
    fun setUp() {
        fixtureName = "search-preview-${UUID.randomUUID()}"
        fixtureContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                baseContext.getSharedPreferences(if (name == "vesna_launcher") fixtureName else name, mode)
        }
        preferences = LauncherSearchPreferences(fixtureContext).apply {
            mode = LauncherSearchMode.IMMERSIVE
            limitAppsToOneRow = true
            foldersEnabled = false
            microresultsEnabled = true
            shortcutsEnabled = true
            privateKeyboard = true
        }
        DrawerPreferences(fixtureContext).tabBarPlacement = DrawerTabBarPlacement.NONE
    }

    @After
    fun tearDown() {
        context.deleteSharedPreferences(fixtureName)
    }

    @Test
    fun profileStopMasksSearchPreviewUntilItsMatchingStartAndUnregisters() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        lateinit var wrapper: PreviewReceiverContext
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                wrapper = PreviewReceiverContext(activity)
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides wrapper) {
                        VesnaTheme(dark = false) {
                            SearchSettingsPreview(
                                mode = LauncherSearchMode.IMMERSIVE,
                                modeLabel = activity.getString(R.string.search_settings_mode_immersive),
                                limitApps = true, folders = false, microresults = false, shortcuts = false,
                                privateKeyboard = true, externalActions = false, hiddenApps = emptySet(),
                                height = 300.dp, wallpaperActive = false,
                            )
                        }
                    }
                }
            }
            assertTrue(until { action(launcherLabel()) != null })
            scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_INACCESSIBLE) }
            assertTrue(until { action(launcherLabel()) == null })
            scenario.onActivity { wrapper.send(Intent.ACTION_MANAGED_PROFILE_AVAILABLE) }
            instrumentation.waitForIdleSync()
            assertNull(action(launcherLabel()))
            scenario.onActivity { wrapper.send(Intent.ACTION_PROFILE_ACCESSIBLE) }
            assertTrue(until { action(launcherLabel()) != null })
            scenario.onActivity { it.setContent { } }
            assertTrue(until {
                var empty = false
                scenario.onActivity { empty = wrapper.receivers.isEmpty() }
                empty
            })
        }
    }

    private inner class PreviewReceiverContext(base: Context) : ContextWrapper(base) {
        val receivers = mutableSetOf<BroadcastReceiver>()
        override fun getSharedPreferences(name: String, mode: Int) =
            if (name == "vesna_launcher") context.getSharedPreferences(fixtureName, mode)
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
            val intent = Intent(action).putExtra(Intent.EXTRA_USER, UserHandle.getUserHandleForUid(2_000_000_000))
            receivers.toList().forEach { it.onReceive(this, intent) }
        }
    }

    @Test
    fun realResultsFieldClearAndSettingsChangesHaveNoAutomaticActions() {
        DrawerPreferences(fixtureContext).externalSearchActions = true
        val initialPreferences = fixtureContext.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE).all.toMap()
        launch(bounded = true).use { scenario ->
            val home = instrumentation.addMonitor(HomeActivity::class.java.name, null, true)
            val settings = instrumentation.addMonitor(SettingsActivity::class.java.name, null, true)
            try {
                val field = awaitField()
                assertTouchTarget(field)
                assertFalse(field.isFocused)
                assertImeHidden(scenario)
                assertEquals(launcherLabel(), field.text?.toString())
                val self = awaitAction(launcherLabel())
                assertTouchTarget(self)
                val local = scrollTo(preview = true) { it.isClickable && it.hasLabel(localSettingsLabel()) }
                assertTouchTarget(local)
                assertTrue(local.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })

                val controller = VesnaApplication.graph(context).controller
                val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
                assertTrue("Current-user catalogue did not load", until { controller.drawerApps.value.any { it.key.userSerial == serial && it.label.isNotBlank() } })
                val app = controller.drawerApps.value.first { it.key.userSerial == serial && it.label.isNotBlank() }
                setQuery(app.label)
                assertTrue("Real catalogue result missing", until { action(app.accessibilityLabel) != null })

                setQuery("1 + 1")
                assertTrue(until { find { it.text?.toString() == "= 2" } != null })
                toggle(R.string.search_settings_microresults)
                assertTrue(until { !preferences.microresultsEnabled && find { it.text?.toString() == "= 2" } == null })
                assertEquals("1 + 1", awaitField().text?.toString())
                toggle(R.string.search_settings_microresults)
                assertTrue(until { preferences.microresultsEnabled && find { it.text?.toString() == "= 2" } != null })
                selectMode(LauncherSearchMode.WINDOW)
                assertEquals("1 + 1", awaitField().text?.toString())
                assertImeHidden(scenario)
                selectMode(LauncherSearchMode.IMMERSIVE)
                assertEquals("1 + 1", awaitField().text?.toString())
                assertImeHidden(scenario)
                clearAfterReturningFromSettings()
                assertEquals(0, home.hits)
                assertEquals(0, settings.hits)
                assertNull(started.get())
                assertEquals(initialPreferences, fixtureContext.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE).all)
            } finally {
                instrumentation.removeMonitor(home)
                instrumentation.removeMonitor(settings)
            }
        }
    }

    @Test
    fun directUrlPreviewRequiresSelectionInBothModesAndHonorsMicroresults() {
        DrawerPreferences(fixtureContext).externalSearchActions = false
        val query = "https://example.org/a%2Fb?q=x%2By%26z"
        launch(bounded = true).use {
            for (mode in LauncherSearchMode.entries) {
                if (preferences.mode != mode) selectMode(mode)
                started.set(null)
                setQuery(query)
                val result = scrollTo(preview = true) {
                    it.isClickable && it.className?.toString() != "android.widget.EditText" &&
                        it.contentDescription?.toString() == context.getString(R.string.search_open_url, query)
                }
                assertTouchTarget(result)
                assertEquals(query, awaitField().text?.toString())
                assertNull(started.get())
                assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { started.get() != null })
                val intent = requireNotNull(started.get())
                assertEquals(Intent.ACTION_VIEW, intent.action)
                assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
                assertNull(intent.component)
                assertEquals(query, intent.data.toString())
                started.set(null)
                toggle(R.string.search_settings_microresults)
                assertTrue(until { action(context.getString(R.string.search_open_url, query)) == null })
                assertEquals(query, awaitField().text?.toString())
                assertNull(started.get())
                toggle(R.string.search_settings_microresults)
                assertTrue(until { action(context.getString(R.string.search_open_url, query)) != null })
            }
        }
    }

    @Test
    fun schemelessUrlPreviewDefaultsToHttpsOnlyAfterSelectionInBothModes() {
        DrawerPreferences(fixtureContext).externalSearchActions = false
        val query = "example.org/a%2Fb?q=x%2By%26z"
        val url = "https://$query"
        val label = context.getString(R.string.search_open_url, url)
        launch(bounded = true).use {
            for (mode in LauncherSearchMode.entries) {
                if (preferences.mode != mode) selectMode(mode)
                started.set(null)
                setQuery(query)
                val result = scrollTo(preview = true) {
                    it.isClickable && it.className?.toString() != "android.widget.EditText" &&
                        it.contentDescription?.toString() == label
                }
                assertTouchTarget(result)
                assertEquals(url, result.text?.toString())
                assertEquals(query, awaitField().text?.toString())
                assertNull(started.get())
                assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { started.get() != null })
                val intent = requireNotNull(started.get())
                assertEquals(Intent.ACTION_VIEW, intent.action)
                assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
                assertNull(intent.component)
                assertEquals(url, intent.data.toString())
            }
        }
    }

    @Test
    fun examplesOpenIndependentlyWithoutTogglingOrSendingTheQuery() {
        launch(bounded = true).use { scenario ->
            setQuery("70F")
            val enabled = preferences.microresultsEnabled
            val label = context.getString(R.string.search_microresults_examples)
            val help = context.getString(R.string.search_microresults_help)
            val button = scrollTo { it.isClickable && !it.isCheckable && it.hasLabel(label) }
            assertTouchTarget(button)
            assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == help } != null })
            assertTrue(awaitAction(context.getString(android.R.string.ok)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == help } == null })
            // On Oreo the active accessibility window may still point to the dismissed dialog.
            assertTrue("Settings must regain focus with the query visible", until {
                var restored = false
                scenario.onActivity { activity ->
                    val editor = findEditor(activity.window.decorView)
                    restored = activity.hasWindowFocus() && editor?.isShown == true &&
                        editor.getGlobalVisibleRect(Rect()) && editor.text.toString() == "70F"
                }
                restored
            })
            assertEquals(enabled, preferences.microresultsEnabled)
            assertNull(started.get())
        }
    }

    @Test
    fun parcelPreviewRespectsMicroresultsAndOpensOnlyTheSelectedCarrier() {
        DrawerPreferences(fixtureContext).externalSearchActions = false
        val number = "1Z999AA10123456784"
        val label = "UPS $number. ${context.getString(R.string.search_track_ups)}"
        launch(bounded = true).use {
            setQuery(number)
            val row = scrollTo(preview = true) { it.isClickable && it.contentDescription?.toString() == label }
            assertTouchTarget(row)
            assertNull(started.get())
            toggle(R.string.search_settings_microresults)
            assertTrue(until { action(label) == null })
            assertEquals(number, awaitField().text?.toString())
            assertNull(started.get())
            toggle(R.string.search_settings_microresults)
            assertTrue(until { action(label) != null })
            assertTrue(requireNotNull(action(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { started.get() != null })
            assertEquals("https://www.ups.com/track?tracknum=$number", started.get()?.data.toString())
        }
    }

    @Test
    fun conversionPreviewWorksInBothModesWithoutLaunchingProviders() {
        val mass = "226.8 ${context.getString(R.string.search_unit_gram)}\n0.5 ${context.getString(R.string.search_unit_pound)}"
        DrawerPreferences(fixtureContext).externalSearchActions = true
        launch(bounded = true).use {
            for (mode in LauncherSearchMode.entries) {
                if (preferences.mode != mode) selectMode(mode)
                for ((query, result) in listOf(
                    "70C" to "158°F\n70°C",
                    "1/2 pounds in grams" to mass,
                )) {
                    setQuery(query)
                    assertTrue("$mode: $query", until { find { it.text?.toString() == result } != null })
                    assertEquals(query, awaitField().text?.toString())
                    assertNull(started.get())
                }
                toggle(R.string.search_settings_microresults)
                assertTrue(until { find { it.text?.toString() == mass } == null })
                assertEquals("1/2 pounds in grams", awaitField().text?.toString())
                toggle(R.string.search_settings_microresults)
                assertTrue(until { find { it.text?.toString() == mass } != null })
            }
            assertNull(started.get())
        }
    }

    @Test
    fun searchPreviewKeepsChromeReadableAtLargeFontWithConfiguredAndAutomaticGrids() {
        val drawer = DrawerPreferences(fixtureContext).apply {
            followsHomeIconScale = false
            iconScalePercent = 100
            grid = DrawerGrid(12, 5, 12, 5)
        }
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val app = LauncherApp(AppKey("fixture.chrome", ".Main", serial), "Chrome", ColorDrawable(Color.BLUE), badgedLabel = "Chrome (Work)")
        val catalogue = MutableStateFlow(listOf(app))
        val artwork = context.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)

        for (mode in listOf(LauncherSearchMode.IMMERSIVE, LauncherSearchMode.WINDOW)) {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    drawer.grid = DrawerGrid(12, 5, 12, 5)
                    drawer.iconScalePercent = 100
                    drawer.labelStyle = DrawerLabelStyle(singleLine = true)
                    val configuration = Configuration(activity.resources.configuration).apply { fontScale = 2f }
                    val configured = activity.createConfigurationContext(configuration)
                    val wrapper = object : ContextWrapper(activityContext(activity)) {
                        override fun getResources() = configured.resources
                    }
                    activity.setContent {
                        CompositionLocalProvider(
                            LocalContext provides wrapper,
                            LocalConfiguration provides configuration,
                            LocalDensity provides Density(configured.resources.displayMetrics.density, 2f),
                        ) {
                            VesnaTheme(dark = false) {
                                Box(Modifier.width(260.dp).height(260.dp)) {
                                    SearchSettingsPreview(
                                        mode = mode,
                                        modeLabel = activity.getString(if (mode == LauncherSearchMode.IMMERSIVE)
                                            R.string.search_settings_mode_immersive else R.string.search_settings_mode_window),
                                        limitApps = true, folders = false, microresults = false, shortcuts = false,
                                        privateKeyboard = true, externalActions = false, hiddenApps = emptySet(),
                                        height = 260.dp, wallpaperActive = false, catalogue = catalogue,
                                    )
                                }
                            }
                        }
                    }
                }
                setQuery("Chrome")
                val single = awaitAction("Chrome (Work)")
                var layoutDiagnostic = "Layout not inspected"
                fun layout(): TextLayoutResult? {
                    var result: TextLayoutResult? = null
                    scenario.onActivity { activity ->
                        fun root(view: View): RootForTest? {
                            if (view is RootForTest) return view
                            if (view is ViewGroup) {
                                for (index in 0 until view.childCount) {
                                    root(view.getChildAt(index))?.let { return it }
                                }
                            }
                            return null
                        }
                        val nodes = root(activity.window.decorView)?.semanticsOwner
                            ?.getAllSemanticsNodes(mergingEnabled = false)
                        val chromeNodes = nodes.orEmpty().filter { candidate ->
                            candidate.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Chrome" } == true
                        }
                        val node = chromeNodes.firstOrNull { candidate ->
                            candidate.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action != null &&
                                generateSequence(candidate) { it.parent }.any { ancestor ->
                                    ancestor.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Chrome (Work)") == true
                                }
                        }
                        val results = mutableListOf<TextLayoutResult>()
                        node?.config?.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                        result = results.firstOrNull()
                        layoutDiagnostic = "Chrome text nodes=${chromeNodes.size}, result text node with layout action=${node != null}, " +
                            (result?.let { "size=${it.size}, constraints=${it.layoutInput.constraints}, " +
                                "firstLineEllipsized=${it.isLineEllipsized(0)}, didOverflowWidth=${it.didOverflowWidth}, " +
                                "multiParagraph.width=${it.multiParagraph.width}, lineCount=${it.lineCount}, " +
                                "lastLineVisibleEnd=${if (it.lineCount > 0) it.getLineEnd(it.lineCount - 1, visibleEnd = true) else null}" }
                                ?: "no layout result")
                    }
                    return result
                }
                fun readable(result: TextLayoutResult): Boolean = !result.didOverflowWidth && !result.didOverflowHeight &&
                    result.lineCount > 0 && (0 until result.lineCount).none { result.isLineEllipsized(it) } &&
                    result.getLineEnd(result.lineCount - 1, visibleEnd = true) == "Chrome".length
                fun readable(): Boolean = layout()?.let(::readable) == true
                val initiallyReadable = until { readable() }
                assertTrue("Chrome label was not readable: $layoutDiagnostic", initiallyReadable)
                assertTouchTarget(single)
                val singleBounds = Rect().also(single::getBoundsInScreen)
                assertTrue(until { previewArtworkSize(scenario, "Chrome (Work)") == (artwork to artwork) })

                scenario.onActivity { drawer.labelStyle = DrawerLabelStyle(singleLine = false) }
                assertTrue("Two-line result did not become taller and remain readable", until {
                    val node = action("Chrome (Work)")
                    val bounds = node?.let { Rect().also(it::getBoundsInScreen) }
                    bounds != null && bounds.height() > singleBounds.height() && readable()
                })
                assertTouchTarget(awaitAction("Chrome (Work)"))
                scenario.onActivity { drawer.iconScalePercent = 125 }
                val scaled = (artwork * 1.25f).roundToInt()
                assertTrue(until { previewArtworkSize(scenario, "Chrome (Work)") == (scaled to scaled) })
                scenario.onActivity { drawer.grid = null }
                assertTrue("Chrome was not readable with the automatic grid", until {
                    action("Chrome (Work)") != null && readable()
                })
                val previousFontSize = requireNotNull(layout()).layoutInput.style.fontSize.value
                scenario.onActivity { drawer.labelStyle = DrawerLabelStyle(fontScalePercent = 130, singleLine = true) }
                assertTrue("Chrome did not remain readable with the larger label font", until {
                    val updated = layout()
                    updated != null && updated.layoutInput.style.fontSize.value > previousFontSize &&
                        readable(updated) && action("Chrome (Work)") != null
                })
            }
        }
    }

    @Test
    fun folderPreviewTracksTheRealGroupAndSetting() {
        val graph = VesnaApplication.graph(context)
        val directory = File(context.cacheDir, "folder-preview-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val enabled = mutableStateOf(false)
        val drawer = DrawerPreferences(fixtureContext).apply {
            grid = DrawerGrid(6, 2, 5, 2)
            iconScalePercent = 126
            followsHomeIconScale = true
        }
        val home = WorkspacePreferences(fixtureContext.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)).apply {
            iconScalePercent = 100
        }
        val baseline = (43.5f * context.resources.displayMetrics.density).roundToInt()
        val folderId = "search-preview:${UUID.randomUUID()}"
        val title = "PreviewFolder${UUID.randomUUID()}"
        val description = context.getString(R.string.drawer_folder_accessibility, title)
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val wrapper = activityContext(activity)
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides wrapper) {
                            VesnaTheme(dark = false) {
                                SearchSettingsPreview(
                                    mode = LauncherSearchMode.IMMERSIVE,
                                    modeLabel = activity.getString(R.string.search_settings_mode_immersive),
                                    limitApps = true,
                                    folders = enabled.value,
                                    microresults = true,
                                    shortcuts = false,
                                    privateKeyboard = true,
                                    externalActions = false,
                                    hiddenApps = DrawerPreferences(wrapper).hiddenApps,
                                    height = 300.dp,
                                    wallpaperActive = false,
                                    groupsStore = store,
                                )
                            }
                        }
                    }
                }
                awaitAction(launcherLabel())
                fun checkArtwork(label: String, percent: Int) {
                    val expected = (baseline * percent / 100f).roundToInt()
                    assertTrue("Preview artwork for $label at $percent% must be $expected px square",
                        until { previewArtworkSize(scenario, label) == (expected to expected) })
                }
                assertTouchTarget(awaitAction(launcherLabel()))
                for (percent in listOf(100, 125, 126)) {
                    scenario.onActivity { home.iconScalePercent = percent }
                    checkArtwork(launcherLabel(), percent)
                }
                scenario.onActivity { home.iconScalePercent = 100 }
                assertTrue("Current-user catalogue did not load", until {
                    graph.controller.drawerApps.value.any { app -> app.key.userSerial == serial && app.label.isNotBlank() }
                })
                val app = graph.controller.drawerApps.value.first { it.key.userSerial == serial && it.label.isNotBlank() }
                store.addFolder(DrawerFolder(id = folderId, title = title, includedApps = listOf(app.key)))
                store.addTab(DrawerTab(id = "exclusive:$folderId", title = "Exclusive", folderIds = listOf(folderId)))
                setQuery(title)
                assertNull(action(description))
                scenario.onActivity {
                    preferences.foldersEnabled = true
                    enabled.value = true
                }
                assertTouchTarget(awaitAction(description))
                scenario.onActivity { drawer.tabBarPlacement = DrawerTabBarPlacement.TOP }
                assertTrue("Exclusive folder remained visible with top tabs", until { action(description) == null })
                scenario.onActivity { drawer.tabBarPlacement = DrawerTabBarPlacement.BOTTOM }
                assertTrue("Exclusive folder remained visible with bottom tabs", until { action(description) == null })
                scenario.onActivity { drawer.tabBarPlacement = DrawerTabBarPlacement.NONE }
                assertTrue("Folder did not return with tabs disabled", until { action(description) != null })
                for (percent in listOf(100, 125, 126)) {
                    scenario.onActivity { home.iconScalePercent = percent }
                    checkArtwork(description, percent)
                }
                scenario.onActivity {
                    drawer.followsHomeIconScale = false
                    home.iconScalePercent = 100
                }
                checkArtwork(description, 126)
                assertEquals(126, drawer.iconScalePercent)
                assertTrue(awaitAction(description).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Preview did not open the real folder member", until { action(app.accessibilityLabel) != null })
                scenario.onActivity { drawer.tabBarPlacement = DrawerTabBarPlacement.TOP }
                assertTrue("Exclusive folder and its member remained visible with top tabs", until {
                    action(app.accessibilityLabel) == null && action(description) == null
                })
                scenario.onActivity { drawer.tabBarPlacement = DrawerTabBarPlacement.NONE }
                assertTrue("Folder did not return with tabs disabled", until { action(description) != null })
                assertTrue(awaitAction(description).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Preview did not reopen the real folder member", until { action(app.accessibilityLabel) != null })

                store.update { groups ->
                    groups.copy(folders = groups.folders.map { folder ->
                        if (folder.id == folderId) folder.copy(includedApps = emptyList()) else folder
                    })
                }
                assertTrue("Changed membership did not dismiss the stale folder", until {
                    action(app.accessibilityLabel) == null && action(description) != null
                })
                assertTrue(awaitAction(description).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { find { it.text?.toString() == context.getString(R.string.drawer_groups_empty) } != null })
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                assertTrue(until { action(description) != null })
                scenario.onActivity {
                    preferences.foldersEnabled = false
                    enabled.value = false
                }
                assertTrue(until { action(description) == null })

                val childId = "search-preview:${UUID.randomUUID()}"
                val parentTitle = "PreviewParent${UUID.randomUUID()}"
                val parentDescription = context.getString(R.string.drawer_folder_accessibility, parentTitle)
                val child = DrawerFolder(id = childId, title = "PreviewChild${UUID.randomUUID()}", includedApps = listOf(app.key))
                val parent = DrawerFolder(id = "search-preview:${UUID.randomUUID()}", title = parentTitle, folderIds = listOf(childId))
                store.update { groups -> groups.addingFolder(child).addingFolder(parent) }
                scenario.onActivity {
                    preferences.foldersEnabled = true
                    enabled.value = true
                }
                setQuery(parentTitle)
                awaitAction(parentDescription)
                val glyphColors = setOf(Color.rgb(53, 81, 94), Color.rgb(104, 124, 133), Color.rgb(224, 224, 224))
                assertTrue("Nested folder generic glyph was not rendered", until {
                    var found = false
                    scenario.onActivity { activity ->
                        fun inspect(view: View) {
                            if (found || !view.isShown) return
                            if (view is ImageView && view.isLaidOut && view.width > 0 && view.height > 0) {
                                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                                try {
                                    view.draw(Canvas(bitmap))
                                    val colors = mutableSetOf<Int>()
                                    for (y in 0 until bitmap.height) {
                                        for (x in 0 until bitmap.width) {
                                            val color = bitmap.getPixel(x, y)
                                            if (color in glyphColors) colors.add(color)
                                        }
                                    }
                                    found = colors.containsAll(glyphColors)
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                            if (view is ViewGroup) {
                                for (index in 0 until view.childCount) inspect(view.getChildAt(index))
                            }
                        }
                        inspect(activity.window.decorView)
                    }
                    found
                })
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun switchingModesDoesNotFocusSearchOrOpenKeyboard() {
        launch().use { scenario ->
            assertEquals(launcherLabel(), awaitField().text?.toString())
            assertFalse(awaitField().isFocused)
            assertImeHidden(scenario)
            selectMode(LauncherSearchMode.WINDOW)
            assertEquals(launcherLabel(), awaitField().text?.toString())
            assertFalse(awaitField().isFocused)
            assertImeHidden(scenario)
            selectMode(LauncherSearchMode.IMMERSIVE)
            assertEquals(launcherLabel(), awaitField().text?.toString())
            assertFalse(awaitField().isFocused)
            assertImeHidden(scenario)
        }
    }

    @Test
    fun disabledLauncherActivityCannotLaunchFromPreviewButEnabledActivityCan() {
        val graph = VesnaApplication.graph(context)
        val user = Process.myUserHandle()
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
        val component = ComponentName(context.packageName, "dev.vladon.vesna.launcher.settings.SearchPreviewFixture")
        val label = "Vesna Search Preview Fixture"
        val fixture = LauncherApp(AppKey(component.packageName, component.className, serial), label)
        val catalogue = MutableStateFlow(listOf(fixture))
        val packages = context.packageManager
        val originalState = packages.getComponentEnabledSetting(component)
        val launcher = requireNotNull(context.applicationContext.getSystemService(LauncherApps::class.java))
        val blockLookup = AtomicBoolean(false)
        val lookupStarted = CountDownLatch(1)
        val releaseLookup = CountDownLatch(1)
        val monitor = instrumentation.addMonitor(component.className, null, true)
        val packageChanges = LinkedBlockingQueue<Unit>()
        val packageCallback = object : LauncherApps.Callback() {
            override fun onPackageChanged(packageName: String, changedUser: UserHandle) {
                if (packageName == component.packageName && changedUser == user) packageChanges.offer(Unit)
            }
            override fun onPackageAdded(packageName: String, user: UserHandle) = Unit
            override fun onPackageRemoved(packageName: String, user: UserHandle) = Unit
            override fun onPackagesAvailable(packageNames: Array<out String?>, user: UserHandle, replacing: Boolean) = Unit
            override fun onPackagesUnavailable(packageNames: Array<out String?>, user: UserHandle, replacing: Boolean) = Unit
        }

        fun setEnabled(enabled: Boolean) {
            val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            packages.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            assertEquals("The fixture component state did not change", state, packages.getComponentEnabledSetting(component))
            assertTrue("LauncherApps did not observe the fixture state", until { launcher.isActivityEnabled(component, user) == enabled })
        }

        fun awaitPackageChange() {
            assertTrue("LauncherApps did not deliver the fixture package change", packageChanges.poll(15, TimeUnit.SECONDS) != null)
        }

        try {
            launcher.registerCallback(packageCallback, Handler(Looper.getMainLooper()))
            assertFalse("The fixture must be a non-saved activity", fixture.isSavedActivity)
            assertFalse("The fixture must be disabled by default", previewAppAvailable(context, fixture))
            setEnabled(true)
            awaitPackageChange()
            assertTrue("The enabled activity must be available", previewAppAvailable(context, fixture))

            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val wrapper = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int) =
                            if (name == "vesna_launcher") context.getSharedPreferences(fixtureName, mode)
                            else super.getSharedPreferences(name, mode)

                        override fun getSystemService(name: String): Any? {
                            if (name == Context.LAUNCHER_APPS_SERVICE && blockLookup.get() &&
                                Looper.myLooper() != Looper.getMainLooper()
                            ) {
                                lookupStarted.countDown()
                                check(releaseLookup.await(10, TimeUnit.SECONDS)) { "Preview lookup remained blocked" }
                            }
                            return super.getSystemService(name)
                        }
                    }
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides wrapper) {
                            VesnaTheme(dark = false) {
                                SearchSettingsPreview(
                                    mode = LauncherSearchMode.IMMERSIVE,
                                    modeLabel = activity.getString(R.string.search_settings_mode_immersive),
                                    limitApps = true,
                                    folders = false,
                                    microresults = false,
                                    shortcuts = false,
                                    privateKeyboard = true,
                                    externalActions = false,
                                    hiddenApps = emptySet(),
                                    height = 300.dp,
                                    wallpaperActive = false,
                                    catalogue = catalogue,
                                )
                            }
                        }
                    }
                }
                setQuery(label)
                var semanticsDescription = ""
                fun fixtureBounds(requireFocus: Boolean = false): Rect? {
                    var result: Rect? = null
                    scenario.onActivity { activity ->
                        if (requireFocus && !activity.window.decorView.hasWindowFocus()) return@onActivity
                        fun composeRoot(view: View): RootForTest? {
                            if (view is RootForTest) return view
                            if (view is ViewGroup) {
                                for (index in 0 until view.childCount) {
                                    composeRoot(view.getChildAt(index))?.let { return it }
                                }
                            }
                            return null
                        }
                        val root = composeRoot(activity.window.decorView)
                        val nodes = root?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled = true)
                        semanticsDescription = nodes?.mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription) }.toString()
                        val tile = nodes?.singleOrNull {
                            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true &&
                                it.config.contains(SemanticsActions.OnClick) &&
                                !it.config.contains(SemanticsProperties.Disabled)
                        }
                        val bounds = tile?.boundsInWindow
                        if (bounds != null && !bounds.isEmpty) {
                            val origin = IntArray(2)
                            activity.window.decorView.getLocationOnScreen(origin)
                            result = Rect(
                                (bounds.left + origin[0]).roundToInt(), (bounds.top + origin[1]).roundToInt(),
                                (bounds.right + origin[0]).roundToInt(), (bounds.bottom + origin[1]).roundToInt(),
                            )
                        }
                    }
                    return result
                }
                fun awaitFixtureBounds(): Rect {
                    var bounds: Rect? = null
                    if (!until { fixtureBounds(requireFocus = true).also { bounds = it } != null }) {
                        throw AssertionError("Missing clickable fixture semantics: $semanticsDescription")
                    }
                    return requireNotNull(bounds)
                }
                fun tapFixture(bounds: Rect) {
                    val time = SystemClock.uptimeMillis()
                    val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                    val up = MotionEvent.obtain(time, time + 40, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                    down.source = InputDevice.SOURCE_TOUCHSCREEN
                    up.source = InputDevice.SOURCE_TOUCHSCREEN
                    try {
                        assertTrue("Fixture pointer down was not delivered", automation.injectInputEvent(down, true))
                        assertTrue("Fixture pointer up was not delivered", automation.injectInputEvent(up, true))
                    } finally {
                        down.recycle()
                        up.recycle()
                    }
                }
                val stale = awaitFixtureBounds()
                blockLookup.set(true)
                tapFixture(stale)
                assertTrue("The preview did not start checking profile access", lookupStarted.await(5, TimeUnit.SECONDS))
                setEnabled(false)
                assertFalse("A disabled launcher activity must not pass the launch gate", previewAppAvailable(context, fixture))
                graph.packageChangeMonitor.callback.onPackageChanged(component.packageName, user)
                catalogue.value = emptyList()
                blockLookup.set(false)
                releaseLookup.countDown()
                awaitPackageChange()
                assertTrue("The disabled result remained visible", until { fixtureBounds() == null })
                instrumentation.waitForIdleSync()
                assertEquals("The disabled activity must not launch", 0, monitor.hits)

                setEnabled(true)
                awaitPackageChange()
                assertTrue("The re-enabled activity must be available", previewAppAvailable(context, fixture))
                catalogue.value = listOf(fixture)
                val enabledBounds = awaitFixtureBounds()
                val revisionAtTap = graph.packageChangeMonitor.revision.value
                tapFixture(enabledBounds)
                if (!until { monitor.hits == 1 }) {
                    var focused = false
                    scenario.onActivity { focused = it.window.decorView.hasWindowFocus() }
                    throw AssertionError(
                        "The enabled activity did not launch: hits=${monitor.hits}, focused=$focused, " +
                            "bounds=${fixtureBounds()}, package revision=$revisionAtTap->${graph.packageChangeMonitor.revision.value}, " +
                            "available=${previewAppAvailable(context, fixture)}",
                    )
                }
            }
        } finally {
            blockLookup.set(false)
            releaseLookup.countDown()
            try {
                packages.setComponentEnabledSetting(component, originalState, PackageManager.DONT_KILL_APP)
                assertEquals("Unable to restore fixture state", originalState, packages.getComponentEnabledSetting(component))
            } finally {
                try {
                    launcher.unregisterCallback(packageCallback)
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
            }
        }
    }

    @Test
    fun previewFindsInjectedLauncherWithATranspositionAlongsideAnExactResult() {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val exact = LauncherApp(AppKey("preview.exact", "Main", serial), "Vesan Maps")
        val catalogue = MutableStateFlow(listOf(exact))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val wrapper = activityContext(activity)
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides wrapper) {
                        VesnaTheme(dark = false) {
                            SearchSettingsPreview(
                                mode = LauncherSearchMode.IMMERSIVE,
                                modeLabel = activity.getString(R.string.search_settings_mode_immersive),
                                limitApps = false, folders = false, microresults = false, shortcuts = false,
                                privateKeyboard = true, externalActions = false, hiddenApps = emptySet(),
                                height = 300.dp, wallpaperActive = false, catalogue = catalogue,
                            )
                        }
                    }
                }
            }
            awaitAction(launcherLabel())
            setQuery("vesan")
            awaitAction(exact.label)
            awaitAction(launcherLabel())
        }
    }

    @Test
    fun launcherResultStartsOnlyAfterExplicitActivation() {
        launch().use {
            val monitor = instrumentation.addMonitor(HomeActivity::class.java.name, null, true)
            try {
                val launcher = awaitAction(launcherLabel())
                assertEquals(0, monitor.hits)
                assertTrue(launcher.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Launcher result did not launch", until { monitor.hits == 1 })
            } finally {
                instrumentation.removeMonitor(monitor)
            }
        }
    }

    @Test
    fun simultaneousPreviewsKeepIndependentShortcutSnapshots() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val wrapper = activityContext(activity)
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides wrapper) {
                        VesnaTheme(dark = false) {
                            Column {
                                repeat(2) {
                                    SearchSettingsPreview(
                                        mode = LauncherSearchMode.IMMERSIVE,
                                        modeLabel = activity.getString(R.string.search_settings_mode_immersive),
                                        limitApps = true,
                                        folders = false,
                                        microresults = true,
                                        shortcuts = true,
                                        privateKeyboard = true,
                                        externalActions = false,
                                        hiddenApps = DrawerPreferences(wrapper).hiddenApps,
                                        height = 240.dp,
                                        wallpaperActive = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            fun fields() = freshRoot()?.findAllVisible {
                it.className?.toString() == "android.widget.EditText" &&
                    it.contentDescription?.toString() == context.getString(R.string.drawer_search_hint)
            }.orEmpty()
            fun shortcuts() = freshRoot()?.findAllVisible {
                it.isClickable && it.hasLabel(localSettingsLabel())
            }.orEmpty()

            assertTrue("Both previews did not appear", until { fields().size == 2 && shortcuts().size == 2 })
            assertImeHidden(scenario)
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "unmatched preview query")
            }
            assertTrue(fields().first().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
            assertTrue(until { fields().size == 2 && fields().first().text?.toString() == "unmatched preview query" && shortcuts().size == 1 })
            assertEquals(launcherLabel(), fields()[1].text?.toString())
        }
    }

    @Test
    fun localSettingsShortcutStartsOnlyAfterExplicitActivation() {
        launch().use {
            val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, true)
            try {
                val local = scrollTo(preview = true) { it.isClickable && it.hasLabel(localSettingsLabel()) }
                assertEquals(0, monitor.hits)
                assertTrue(local.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Settings shortcut did not launch", until { monitor.hits == 1 })
            } finally {
                instrumentation.removeMonitor(monitor)
            }
        }
    }

    @Test
    fun providerReceivesCurrentQueryOnlyOnExplicitActivation() {
        DrawerPreferences(fixtureContext).externalSearchActions = true
        val provider = SearchProvider(
            R.string.drawer_search_action_web,
            ComponentName(context, SettingsActivity::class.java),
            browser = false,
            icon = ColorDrawable(Color.BLUE),
        )
        val cache = SearchProviderCache { listOf(provider) }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val wrapper = activityContext(activity)
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides wrapper) {
                        VesnaTheme(dark = false) {
                            SearchSettingsPreview(
                                mode = LauncherSearchMode.IMMERSIVE,
                                modeLabel = activity.getString(R.string.search_settings_mode_immersive),
                                limitApps = true,
                                folders = false,
                                microresults = true,
                                shortcuts = true,
                                privateKeyboard = true,
                                externalActions = true,
                                hiddenApps = DrawerPreferences(wrapper).hiddenApps,
                                height = 300.dp,
                                wallpaperActive = false,
                                providerCache = cache,
                            )
                        }
                    }
                }
            }
            assertFalse(awaitField().isFocused)
            setQuery("old query")
            setQuery("coffee & milk")
            val web = scrollTo(preview = true) { it.isClickable && it.hasLabel(context.getString(R.string.drawer_search_action_web)) }
            assertTouchTarget(web)
            assertNull(started.get())
            assertTrue(web.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { started.get() != null })
            val intent = requireNotNull(started.get())
            assertEquals(Intent.ACTION_WEB_SEARCH, intent.action)
            assertEquals(ComponentName(context, SettingsActivity::class.java), intent.component)
            assertEquals("coffee & milk", intent.getStringExtra(SearchManager.QUERY))
        }
    }

    @Test
    fun querySurvivesRealActivityRecreationWithoutOpeningKeyboard() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/search"))
            .setClass(context, SettingsActivity::class.java)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            setQuery("restored query")
            assertImeHidden(scenario)
            scenario.recreate()
            assertTrue(until { field()?.text?.toString() == "restored query" })
            assertFalse(awaitField().isFocused)
            assertImeHidden(scenario)
        }
    }

    @Test
    fun privateKeyboardSettingUpdatesEditorWithoutFocusingIt() {
        launch().use { scenario ->
            awaitField()
            val flag = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            assertTrue(editorOptions(scenario) and flag != 0)
            toggle(R.string.search_settings_private_keyboard)
            assertTrue(until { editorOptions(scenario) and flag == 0 })
            assertFalse(awaitField().isFocused)
            assertImeHidden(scenario)
            toggle(R.string.search_settings_private_keyboard)
            assertTrue(until { editorOptions(scenario) and flag != 0 })
        }
    }

    @Test
    fun reducedRtlLargeTextViewportKeepsSearchAndControlsReachable() {
        launch(short = true).use {
            val field = awaitField()
            assertTouchTarget(field)
            setQuery("1 + 1")
            val clear = awaitAction(context.getString(R.string.drawer_clear_search))
            assertTouchTarget(clear)
            assertEquals(context.getString(R.string.drawer_clear_search), clear.contentDescription?.toString())
            toggle(R.string.search_settings_private_keyboard)
            assertFalse(preferences.privateKeyboard)
            selectMode(LauncherSearchMode.WINDOW)
            assertEquals("1 + 1", awaitField().text?.toString())
            clearAfterReturningFromSettings(minimumCalculationHeightDp = 32)
        }
    }

    private fun launch(short: Boolean = false, bounded: Boolean = false): ActivityScenario<SettingsActivity> =
        ActivityScenario.launch(SettingsActivity::class.java).also { scenario ->
            scenario.onActivity { activity ->
                val wrapper = activityContext(activity)
                activity.setContent {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalContext provides wrapper,
                        LocalLayoutDirection provides if (short) LayoutDirection.Rtl else LayoutDirection.Ltr,
                        LocalDensity provides Density(density.density, if (short) 2f else density.fontScale),
                    ) {
                        VesnaTheme(dark = false) {
                            if (short) {
                                Box(Modifier.fillMaxWidth().height(340.dp)) { SearchSettingsScreen(onBack = {}) }
                            } else if (bounded) {
                                Box(Modifier.fillMaxWidth().heightIn(max = 650.dp)) { SearchSettingsScreen(onBack = {}) }
                            } else SearchSettingsScreen(onBack = {})
                        }
                    }
                }
            }
        }

    private fun activityContext(activity: SettingsActivity) = object : ContextWrapper(activity) {
        override fun getSharedPreferences(name: String, mode: Int) =
            if (name == "vesna_launcher") context.getSharedPreferences(fixtureName, mode)
            else super.getSharedPreferences(name, mode)

        override fun startActivity(intent: Intent) {
            started.set(Intent(intent))
        }
    }

    private fun launcherLabel(): String = context.packageManager.getActivityInfo(
        ComponentName(context, HomeActivity::class.java), 0,
    ).loadLabel(context.packageManager).toString()

    private fun localSettingsLabel(): String = context.getString(
        R.string.search_shortcut_label,
        context.applicationInfo.loadLabel(context.packageManager).toString(),
        context.getString(R.string.settings_tab_settings),
    )

    private fun field(): AccessibilityNodeInfo? = find {
        it.className?.toString() == "android.widget.EditText" &&
            it.contentDescription?.toString() == context.getString(R.string.drawer_search_hint)
    }?.takeIf { it.refresh() }

    private fun awaitField(): AccessibilityNodeInfo {
        assertTrue("Search field did not appear", until { field() != null })
        return requireNotNull(field())
    }

    private fun setQuery(value: String) {
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        assertTrue(awaitField().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
        assertTrue(until { field()?.text?.toString() == value })
    }

    private fun editorOptions(scenario: ActivityScenario<SettingsActivity>): Int {
        var options = 0
        scenario.onActivity { activity ->
            options = requireNotNull(findEditor(activity.window.decorView)).imeOptions
        }
        return options
    }

    private fun previewArtworkSize(scenario: ActivityScenario<SettingsActivity>, label: String): Pair<Int, Int>? {
        val node = action(label) ?: return null
        val bounds = Rect().also(node::getBoundsInScreen)
        var size: Pair<Int, Int>? = null
        scenario.onActivity { activity ->
            fun visit(view: View) {
                if (view is ImageView && view.isShown && view.width > 0 && view.height > 0) {
                    val location = IntArray(2)
                    view.getLocationOnScreen(location)
                    val imageBounds = Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
                    if (bounds.contains(imageBounds)) size = view.width to view.height
                }
                if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
            visit(activity.window.decorView)
        }
        return size
    }

    private fun findEditor(view: View): EditText? {
        if (view is EditText && view.contentDescription?.toString() == context.getString(R.string.drawer_search_hint)) {
            return view
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findEditor(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun assertImeHidden(scenario: ActivityScenario<SettingsActivity>) {
        var shown = false
        scenario.onActivity { activity ->
            shown = ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        assertFalse("Search preview opened the keyboard implicitly", shown)
    }

    private fun selectMode(mode: LauncherSearchMode) {
        val control = scrollTo { it.isClickable && it.hasLabel(context.getString(R.string.search_settings_mode)) }
        assertTouchTarget(control)
        assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val windowLabel = context.getString(R.string.search_settings_mode_window)
        val immersiveLabel = context.getString(R.string.search_settings_mode_immersive)
        val label = if (mode == LauncherSearchMode.WINDOW) windowLabel else immersiveLabel
        fun option(optionLabel: String) = find {
            it.className?.toString() == "android.widget.RadioButton" &&
                it.isClickable && it.isCheckable && it.hasLabel(optionLabel)
        }
        assertTrue(until { option(label) != null })
        assertTrue(requireNotNull(option(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until { preferences.mode == mode && option(windowLabel) == null && option(immersiveLabel) == null })
        automation.waitForIdle(200, 4_000)
    }

    private fun toggle(title: Int) {
        val label = context.getString(title)
        val control = scrollTo { it.isClickable && it.isCheckable && it.hasLabel(label) }
        assertTouchTarget(control)
        val checked = control.isChecked
        assertTrue(label, control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        scrollTo { it.isClickable && it.isCheckable && it.hasLabel(label) }
        assertTrue(label, until {
            val node = find { it.isClickable && it.isCheckable && it.hasLabel(label) }
            val preference = when (title) {
                R.string.search_settings_microresults -> preferences.microresultsEnabled
                R.string.search_settings_private_keyboard -> preferences.privateKeyboard
                else -> throw IllegalArgumentException("Unknown toggle title: $title")
            }
            node != null && node.refresh() && node.isVisibleToUser && node.isClickable &&
                node.isCheckable && node.hasLabel(label) && node.isChecked == !checked && preference == !checked
        })
    }

    private fun visibleBounds(node: AccessibilityNodeInfo): Rect {
        if (!node.refresh()) return Rect()
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        if (bounds.isEmpty) return Rect()
        node.window?.let { window ->
            val windowBounds = Rect().also { window.getBoundsInScreen(it) }
            if (!bounds.intersect(windowBounds)) return Rect()
        }
        var parent = node.parent
        while (parent != null) {
            if (!parent.refresh()) return Rect()
            if (parent.isScrollable) {
                if (!parent.isVisibleToUser) return Rect()
                val parentBounds = Rect().also { parent.getBoundsInScreen(it) }
                if (!bounds.intersect(parentBounds)) return Rect()
            }
            parent = parent.parent
        }
        return bounds
    }

    private fun clearDiagnostics(clearLabel: String): String {
        fun findAny(node: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (node == null) return null
            if (predicate(node)) return node
            for (index in 0 until node.childCount) {
                findAny(node.getChild(index), predicate)?.let { return it }
            }
            return null
        }
        fun chain(node: AccessibilityNodeInfo?): String {
            if (node == null) return "<missing>"
            val nodes = mutableListOf<String>()
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                val item = current
                val bounds = Rect().also { item.getBoundsInScreen(it) }
                nodes.add("class=${item.className}, text=${item.text}, description=${item.contentDescription}, " +
                    "visible=${item.isVisibleToUser}, enabled=${item.isEnabled}, focused=${item.isFocused}, " +
                    "clickable=${item.isClickable}, bounds=$bounds, actions=${item.actionList.map { it.id }}")
                current = item.parent
            }
            return nodes.joinToString(" -> ")
        }
        val windows = automation.windows
        val windowDescription = if (windows.isNullOrEmpty()) "<no windows>" else windows.joinToString { window ->
            val bounds = Rect().also { window.getBoundsInScreen(it) }
            "id=${window.id}, type=${window.type}, layer=${window.layer}, active=${window.isActive}, " +
                "focused=${window.isFocused}, bounds=$bounds"
        }
        val clear = action(clearLabel) ?: findAny(freshRoot()) {
            it.className?.toString() != "android.widget.EditText" && it.isClickable && it.hasLabel(clearLabel)
        }
        val input = field() ?: findAny(freshRoot()) {
            it.className?.toString() == "android.widget.EditText" &&
                it.contentDescription?.toString() == context.getString(R.string.drawer_search_hint)
        }
        return "Clear: ${chain(clear)}; field: ${chain(input)}; windows: $windowDescription"
    }

    private fun clearAfterReturningFromSettings(minimumCalculationHeightDp: Int = 16) {
        val clearLabel = context.getString(R.string.drawer_clear_search)
        val privateLabel = context.getString(R.string.search_settings_private_keyboard)
        val modeLabel = context.getString(R.string.search_settings_mode)
        val modeControl: (AccessibilityNodeInfo) -> Boolean = { it.isClickable && it.hasLabel(modeLabel) }

        val calculation = scrollTo(preview = true, minimumTextHeightDp = minimumCalculationHeightDp) { it.text?.toString() == "= 2" }
        val wallpaperNotice = find { it.text?.toString() == context.getString(R.string.folder_wallpaper_preview_unavailable) }
        if (wallpaperNotice != null) {
            val resultBounds = visibleBounds(calculation)
            assertFalse("The calculator result must remain visible", resultBounds.isEmpty)
            assertFalse("The wallpaper notice must not cover the calculator result",
                Rect.intersects(resultBounds, visibleBounds(wallpaperNotice)))
        }
        scrollTo { it.isClickable && it.isCheckable && it.hasLabel(privateLabel) }
        assertTrue("The fixture must scroll past the mode setting", find(modeControl) == null)
        assertTrue("The pinned search field disappeared while scrolling settings", field() != null)
        assertTrue("The pinned Clear control disappeared while scrolling settings", action(clearLabel) != null)
        scrollTo(predicate = modeControl)
        scrollTo(preview = true, minimumTextHeightDp = minimumCalculationHeightDp) { it.text?.toString() == "= 2" }
        assertTrue("The real calculator result must be visible before clearing", find { it.text?.toString() == "= 2" } != null)

        automation.waitForIdle(200, 4_000)
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        var previous: Rect? = null
        var stableSince = 0L
        val ready = until {
            val input = field()
            val clear = action(clearLabel)
            val bounds = clear?.takeIf { it.refresh() }?.let(::visibleBounds)
            val valid = input != null && input.text?.toString() == "1 + 1" &&
                clear != null && clear.isVisibleToUser && clear.isEnabled &&
                clear.isClickable && clear.windowId == input.windowId &&
                clear.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK } &&
                bounds != null && bounds.width() >= minimum && bounds.height() >= minimum
            if (!valid) {
                previous = null
                stableSince = 0L
                false
            } else {
                val now = SystemClock.uptimeMillis()
                if (bounds != previous) {
                    previous = bounds
                    stableSince = now
                }
                now - stableSince >= 200
            }
        }
        if (!ready) throw AssertionError("Clear did not become ready: ${clearDiagnostics(clearLabel)}")
        val beforeClick = clearDiagnostics(clearLabel)
        val clear = action(clearLabel) ?: throw AssertionError("Clear node disappeared: $beforeClick")
        assertTrue("Clear node became stale: $beforeClick", clear.refresh())
        assertEquals(clearLabel, clear.contentDescription?.toString())
        assertEquals("android.widget.Button", clear.className?.toString())
        assertTrue("Clear ACTION_CLICK failed: $beforeClick", clear.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue("The real search query was not cleared", until { field()?.let { it.text.isNullOrEmpty() || it.isShowingHintText } == true })
        assertTrue("The calculator result remained after clearing", until { find { it.text?.toString() == "= 2" } == null })
        assertTrue("The Clear control remained after clearing", until { action(clearLabel) == null })
    }

    private fun awaitAction(label: String): AccessibilityNodeInfo {
        assertTrue("Missing action: $label", until { action(label) != null })
        return requireNotNull(action(label))
    }

    private fun action(label: String): AccessibilityNodeInfo? = find {
        it.className?.toString() != "android.widget.EditText" && it.isClickable && it.hasLabel(label)
    }?.takeIf { it.refresh() && it.isVisibleToUser && it.isClickable && it.hasLabel(label) }

    private fun AccessibilityNodeInfo.hasLabel(label: String): Boolean {
        if (text?.toString() == label || contentDescription?.toString() == label ||
            contentDescription?.toString()?.startsWith("$label. ") == true
        ) return true
        for (index in 0 until childCount) if (getChild(index)?.hasLabel(label) == true) return true
        return false
    }

    private fun assertTouchTarget(node: AccessibilityNodeInfo) {
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        assertTrue("Touch target is too narrow: $bounds", bounds.width() >= minimum)
        assertTrue("Touch target is too short: $bounds", bounds.height() >= minimum)
    }

    private fun scrollTo(preview: Boolean = false, minimumTextHeightDp: Int = 16, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        val minimumTextHeight = ceil(minimumTextHeightDp * context.resources.displayMetrics.density).toInt() - 1
        fun target(requireVisibleSize: Boolean) = find { node ->
            predicate(node) && node.refresh() && node.isVisibleToUser && predicate(node) &&
                (!requireVisibleSize || visibleBounds(node).let { bounds ->
                    if (node.isClickable) bounds.width() >= minimum && bounds.height() >= minimum
                    else bounds.width() > 0 && bounds.height() >= minimumTextHeight
                })
        }
        fun vertical(node: AccessibilityNodeInfo): Boolean = node.isScrollable &&
            (node.className?.toString() == "android.widget.ScrollView" || node.actionList.any {
                it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id ||
                    it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
            })
        fun scroller(partial: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            var parent = partial?.parent
            while (parent != null) {
                if (parent.refresh() && parent.isVisibleToUser && parent.isInPreview() == preview && vertical(parent)) return parent
                parent = parent.parent
            }
            return freshRoot()?.findAllVisible { it.isInPreview() == preview && vertical(it) }?.lastOrNull()
        }
        fun position(node: AccessibilityNodeInfo): List<String> = node.findAllVisible { true }.map { child ->
            val bounds = Rect().also { child.getBoundsInScreen(it) }
            "${child.className}|${child.text}|${child.contentDescription}|$bounds"
        }
        fun describe(node: AccessibilityNodeInfo): String {
            val raw = Rect().also { node.getBoundsInScreen(it) }
            val visible = visibleBounds(node)
            return "class=${node.className}, text=${node.text}, description=${node.contentDescription}, " +
                "visible=${node.isVisibleToUser}, scrollable=${node.isScrollable}, clickable=${node.isClickable}, " +
                "checkable=${node.isCheckable}, checked=${node.isChecked}, raw=$raw, visibleBounds=$visible, " +
                "windowId=${node.windowId}, actions=${node.actionList.map { it.id }}"
        }
        val steps = mutableListOf<String>()
        val deadline = SystemClock.uptimeMillis() + 30_000
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        var previous: Rect? = null
        var stableSince = 0L
        while (SystemClock.uptimeMillis() < deadline) {
            val ready = target(true)
            if (ready != null) {
                val bounds = visibleBounds(ready)
                if (bounds.isEmpty) {
                    previous = null
                    stableSince = 0L
                    SystemClock.sleep(50)
                    continue
                }
                val now = SystemClock.uptimeMillis()
                if (bounds != previous) {
                    previous = Rect(bounds)
                    stableSince = now
                } else if (now - stableSince >= 150) {
                    return ready
                }
                SystemClock.sleep(50)
                continue
            }
            previous = null
            stableSince = 0L
            val partial = target(false)
            val scroll = scroller(partial)
            if (scroll != null) {
                if (partial == null && scroll.refresh()) {
                    val opposite = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    val actions = scroll.actionList
                    if (actions.none { it.id == direction } && actions.any { it.id == opposite }) {
                        steps.add("Scroll boundary reached; switching direction to $opposite")
                        direction = opposite
                    }
                }
                val viewport = visibleBounds(scroll)
                if (!viewport.isEmpty) {
                    val bounds = partial?.let { Rect().also(it::getBoundsInScreen) }
                    val towardTop = if (bounds != null) {
                        bounds.top < viewport.top ||
                            (bounds.bottom <= viewport.bottom && bounds.centerY() < viewport.centerY())
                    } else {
                        direction == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    }
                    val before = position(scroll)
                    val x = viewport.centerX()
                    val distance = (viewport.height() / 2).coerceAtLeast(1)
                    val startY = if (towardTop) viewport.centerY() - distance / 2 else viewport.centerY() + distance / 2
                    val endY = if (towardTop) startY + distance else startY - distance
                    ParcelFileDescriptor.AutoCloseInputStream(
                        automation.executeShellCommand("input swipe $x $startY $x $endY 300")
                    ).use { it.readBytes() }
                    var after = scroller(null)?.let(::position)
                    val movementDeadline = SystemClock.uptimeMillis() + 400
                    while (after == before && SystemClock.uptimeMillis() < movementDeadline) {
                        SystemClock.sleep(50)
                        after = scroller(null)?.let(::position)
                    }
                    steps.add("direction=${if (towardTop) "backward" else "forward"}, viewport=$viewport, " +
                        "partial=${partial?.let(::describe) ?: "<missing>"}, " +
                        "swipe=($x,$startY)->($x,$endY), unchanged=${after == before}")
                    if (partial == null && after == before) {
                        val action = if (towardTop) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                            else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        val current = scroller(null)
                        val advanced = current != null && current.refresh() &&
                            current.actionList.any { it.id == action } && current.performAction(action)
                        steps.add("boundary probe action=$action advanced=$advanced")
                        if (advanced) {
                            automation.waitForIdle(200, 2_000)
                        } else {
                            direction = if (towardTop) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        }
                    }
                    continue
                }
            }
            SystemClock.sleep(50)
        }
        val tree = StringBuilder()
        fun collect(node: AccessibilityNodeInfo, depth: Int) {
            tree.append("  ".repeat(depth)).append(describe(node)).append('\n')
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { collect(it, depth + 1) }
            }
        }
        freshRoot()?.let { collect(it, 0) } ?: tree.append("<no root>\n")
        val windows = automation.windows.orEmpty().joinToString("\n") { window ->
            val bounds = Rect().also { window.getBoundsInScreen(it) }
            "id=${window.id}, type=${window.type}, active=${window.isActive}, bounds=$bounds"
        }
        throw AssertionError("${if (preview) "Preview" else "Settings"} target was unreachable by scrolling\n" +
            "Steps:\n${steps.joinToString("\n")}\nWindows:\n$windows\nTree:\n$tree")
    }

    private fun AccessibilityNodeInfo.isInPreview(): Boolean {
        val prefix = "${context.getString(R.string.settings_tab_search)}, "
        var node: AccessibilityNodeInfo? = this
        while (node != null) {
            if (node.contentDescription?.toString()?.startsWith(prefix) == true) return true
            node = node.parent
        }
        return false
    }

    private fun freshRoot(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.rootInActiveWindow
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        freshRoot()?.findAllVisible(predicate)?.firstOrNull()

    private fun AccessibilityNodeInfo.findAllVisible(predicate: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        if (refresh() && isVisibleToUser && predicate(this)) result.add(this)
        for (index in 0 until childCount) getChild(index)?.let { result.addAll(it.findAllVisible(predicate)) }
        return result
    }

    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
