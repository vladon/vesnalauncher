package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerAdvancedColorSheetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation
    private val commits = AtomicInteger()
    private val dismissals = AtomicInteger()
    private val committedColor = AtomicInteger()
    private var showing by mutableStateOf(true)
    private var registry = SaveableStateRegistry(null) { true }
    private var initialColor = Color.RED
    private var rtl = false
    private var largeText = false
    private var dark = false
    private var keepOpenOnConfirm = false

    @Test
    fun hexDialogKeepsDraftAndAccessibleActionsAcrossLocaleChanges() {
        val englishConfiguration = Configuration(context.resources.configuration).apply { setLocale(Locale.US) }
        val russianConfiguration = Configuration(context.resources.configuration).apply { setLocale(Locale("ru")) }
        val english = context.createConfigurationContext(englishConfiguration)
        val russian = context.createConfigurationContext(russianConfiguration)
        val useRussian = mutableStateOf(false)
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(
                            LocalContext provides if (useRussian.value) russian else english,
                            LocalConfiguration provides if (useRussian.value) russianConfiguration else englishConfiguration,
                        ) {
                            VesnaTheme(dark = false) {
                                DrawerAdvancedColorSheet(
                                    initialColor = Color.RED,
                                    onConfirm = { committedColor.set(it); commits.incrementAndGet() },
                                    onDismiss = { dismissals.incrementAndGet() },
                                )
                            }
                        }
                    }
                }
                fun findNode(description: String, editable: Boolean = false, slider: Boolean = false): AccessibilityNodeInfo? {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                        if (!node.refresh() || !node.isVisibleToUser) return null
                        if (node.contentDescription?.toString() == description &&
                            when {
                                editable -> node.isEditable
                                slider -> node.rangeInfo != null
                                else -> node.isClickable && !node.isEditable
                            }
                        ) return node
                        for (index in 0 until node.childCount) {
                            node.getChild(index)?.let { search(it)?.let { found -> return found } }
                        }
                        return null
                    }
                    return automation.windows.asSequence()
                        .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                        .sortedByDescending { it.layer }
                        .mapNotNull { it.root }
                        .filter { it.packageName?.toString() == context.packageName }
                        .mapNotNull(::search)
                        .firstOrNull()
                }
                fun requireNode(description: String, editable: Boolean = false): AccessibilityNodeInfo {
                    var found: AccessibilityNodeInfo? = null
                    assertTrue(until { findNode(description, editable).also { found = it } != null })
                    return requireNotNull(found)
                }
                val englishHex = english.getString(R.string.drawer_color_hex)
                assertTrue(until { findNode(english.getString(R.string.settings_style_hue), slider = true) != null })
                assertTrue(requireNode(englishHex).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val draft = requireNode(englishHex, editable = true)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "123456") }
                assertTrue(draft.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
                assertTrue(until { findNode(englishHex, editable = true)?.text?.toString() == "123456" })

                scenario.onActivity { useRussian.value = true }
                val russianHex = russian.getString(R.string.drawer_color_hex)
                assertTrue(until { findNode(russianHex, editable = true)?.text?.toString() == "123456" })
                val set = requireNode(russian.getString(R.string.drawer_color_set))
                assertEquals("android.widget.Button", set.className.toString())
                assertTrue(set.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    findNode(russianHex)?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == "#123456"
                })
                assertTrue(until {
                    findNode(russian.getString(R.string.settings_style_hue), slider = true)
                        ?.rangeInfo?.current?.let { abs(it - 210f) < .02f } == true
                })
                assertTrue(requireNode(russian.getString(R.string.rename_save)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { commits.get() == 1 })
                assertEquals(0xFF123456.toInt(), committedColor.get())
                assertEquals(0, dismissals.get())
            }
        } finally {
            serviceInfo.flags = originalFlags
            automation.serviceInfo = serviceInfo
        }
    }

    @Test
    fun hexAndSlidersStaySynchronizedWithoutRoundingDrift() {
        launch(Color.RED).use {
            setHex("123456")
            val hsv = FloatArray(3).also { values -> Color.colorToHSV(0xFF123456.toInt(), values) }
            assertSlider(R.string.settings_style_hue, hsv[0])
            assertSlider(R.string.settings_style_saturation, hsv[1] * 100f)
            assertSlider(R.string.settings_style_brightness, hsv[2] * 100f)

            setSlider(R.string.settings_style_hue, 211.5f)
            setSlider(R.string.settings_style_saturation, 37.5f)
            setSlider(R.string.settings_style_brightness, 83.5f)
            val expected = Color.HSVToColor(floatArrayOf(211.5f, .375f, .835f))
            assertHex(expected)
            setHex(String.format(Locale.ROOT, "%06X", expected and 0xFFFFFF))
            assertSlider(R.string.settings_style_hue, 211.5f)
            assertSlider(R.string.settings_style_saturation, 37.5f)
            assertSlider(R.string.settings_style_brightness, 83.5f)
            repeat(3) {
                setSlider(R.string.settings_style_brightness, 0f)
                setSlider(R.string.settings_style_brightness, 83.5f)
            }
            assertSlider(R.string.settings_style_hue, 211.5f)
            assertSlider(R.string.settings_style_saturation, 37.5f)
            assertHex(expected)
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(expected, committedColor.get())
        }
    }

    @Test
    fun grayAndBlackKeepHueAndBlackKeepsSaturation() {
        launch(Color.BLUE).use {
            setHex("808080")
            assertSlider(R.string.settings_style_hue, 240f)
            assertSlider(R.string.settings_style_saturation, 0f)
            setSlider(R.string.settings_style_saturation, 100f)
            assertHex(0xFF000080.toInt())

            setHex("000000")
            assertSlider(R.string.settings_style_hue, 240f)
            assertSlider(R.string.settings_style_saturation, 100f)
            assertSlider(R.string.settings_style_brightness, 0f)
            setSlider(R.string.settings_style_brightness, 100f)
            assertHex(Color.BLUE)
        }
    }

    @Test
    fun sliderEndpointsProduceOpaqueRgb() {
        launch(0x00123456).use {
            setSlider(R.string.settings_style_saturation, 100f)
            setSlider(R.string.settings_style_brightness, 100f)
            setSlider(R.string.settings_style_hue, 0f)
            assertHex(Color.RED)
            setSlider(R.string.settings_style_hue, 120f)
            assertHex(Color.GREEN)
            setSlider(R.string.settings_style_hue, 240f)
            assertHex(Color.BLUE)
            setSlider(R.string.settings_style_hue, 360f)
            assertHex(Color.RED)
            setSlider(R.string.settings_style_brightness, 0f)
            assertHex(Color.BLACK)
            assertSlider(R.string.settings_style_hue, 360f)
            assertSlider(R.string.settings_style_saturation, 100f)
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(Color.BLACK, committedColor.get())
        }
    }

    @Test
    fun hexDialogFiltersAndAppliesNumericInputWithoutPrematureCommit() {
        launch(0xFF123456.toInt()).use {
            val hexButton = button(R.string.drawer_color_hex)
            assertEquals("android.widget.Button", hexButton.className.toString())
            assertTrue(hexButton.isFocusable)
            assertHex(0xFF123456.toInt())
            openHex()
            setDraft("12xG?3", "123")
            click(android.R.string.cancel)
            assertHex(0xFF123456.toInt())
            val hsv = FloatArray(3).also { Color.colorToHSV(0xFF123456.toInt(), it) }
            assertSlider(R.string.settings_style_hue, hsv[0])
            assertSlider(R.string.settings_style_saturation, hsv[1] * 100f)
            assertSlider(R.string.settings_style_brightness, hsv[2] * 100f)
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())

            openHex()
            assertText("123456")
            setDraft("12")
            click(R.string.drawer_color_set)
            assertHex(0xFF000012.toInt())
            setHex("11223344")
            assertHex(0xFF223344.toInt())
            openHex()
            setDraft("")
            click(R.string.drawer_color_set)
            assertHex(0xFF223344.toInt())
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(0xFF223344.toInt(), committedColor.get())
        }
    }

    @Test
    fun closeBackAndScrimDiscardDraftButCheckConfirmsOnce() {
        launch(Color.RED).use {
            setHex("abcdef")
            click(android.R.string.cancel)
            assertTrue(until { dismissals.get() == 1 })
            assertEquals(0, commits.get())
        }
        launch(Color.RED).use {
            setHex("abcdef")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { dismissals.get() == 2 })
            assertEquals(0, commits.get())
        }
        launch(Color.RED).use { scenario ->
            setHex("abcdef")
            tapScrim(scenario)
            assertTrue(until { dismissals.get() == 3 })
            assertEquals(0, commits.get())
        }
        keepOpenOnConfirm = true
        launch(Color.RED).use {
            setHex("abcdef")
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 && !button(R.string.rename_save).isEnabled })
            assertEquals(0xFFABCDEF.toInt(), committedColor.get())
            assertFalse(button(R.string.rename_save).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(1, commits.get())
            assertEquals(3, dismissals.get())
        }
    }

    @Test
    fun tappingHexOpensAccessibleEditorAndKeyboard() {
        launch(Color.RED).use {
            val bounds = Rect().also(button(R.string.drawer_color_hex)::getBoundsInScreen)
            tap(bounds.exactCenterX(), bounds.exactCenterY())
            assertTrue(until { field().isFocused })
            val editor = field()
            assertEquals("android.widget.EditText", editor.className.toString())
            assertTrue(editor.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT })
            assertTrue(editor.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_SELECTION })
            val selection = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 1)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, 3)
            }
            assertTrue(editor.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection))
            assertTrue(until { field().textSelectionStart == 1 && field().textSelectionEnd == 3 })

            val info = automation.serviceInfo
            val flags = info.flags
            info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            try {
                assertTrue("Visible IME window not found", until {
                    automation.windows.any {
                        it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                    }
                })
            } finally {
                info.flags = flags
                automation.serviceInfo = info
            }
            for (id in listOf(android.R.string.cancel, R.string.drawer_color_set)) {
                val node = button(id)
                assertEquals("android.widget.Button", node.className.toString())
                assertTrue(node.isFocusable)
            }
            click(android.R.string.cancel)
            assertHex(Color.RED)
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())
        }
    }

    @Test
    fun imeDoneAppliesOnlyTheDialogDraft() {
        keepOpenOnConfirm = true
        launch(Color.RED).use {
            openHex()
            setDraft("abcdef")
            imeDone()
            assertHex(0xFFABCDEF.toInt())
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 && !button(R.string.rename_save).isEnabled })
            assertEquals(0xFFABCDEF.toInt(), committedColor.get())
            assertEquals(0, dismissals.get())
            assertFalse(button(R.string.rename_save).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(1, commits.get())
        }
    }

    @Test
    fun rotationPreservesFilteredHexDialogDraftAndSliderValues() {
        launch(Color.BLUE).use { scenario ->
            setSlider(R.string.settings_style_hue, 218f)
            setSlider(R.string.settings_style_saturation, 70f)
            openHex()
            setDraft("12x", "12")
            var saved: Map<String, List<Any?>>? = null
            var original: SettingsActivity? = null
            var originalRequest = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            var target = Configuration.ORIENTATION_UNDEFINED
            scenario.onActivity { activity ->
                original = activity
                originalRequest = activity.requestedOrientation
                target = if (activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
                    Configuration.ORIENTATION_LANDSCAPE
                } else {
                    Configuration.ORIENTATION_PORTRAIT
                }
                saved = registry.performSave()
                activity.requestedOrientation = if (target == Configuration.ORIENTATION_LANDSCAPE) {
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            try {
                val rotated = until {
                    var matches = false
                    scenario.onActivity { activity ->
                        matches = activity !== original && activity.resources.configuration.orientation == target
                    }
                    matches
                }
                assumeTrue("The device did not allow activity rotation", rotated)
                registry = SaveableStateRegistry(saved) { true }
                install(scenario)
                assertText("12")
                click(android.R.string.cancel)
                assertSlider(R.string.settings_style_hue, 218f)
                assertSlider(R.string.settings_style_saturation, 70f)
                assertTrue(until { button(R.string.rename_save).isEnabled })
            } finally {
                scenario.onActivity { it.requestedOrientation = originalRequest }
            }
        }
    }

    @Test
    fun recreationPreservesHexDialogDraftAndAccessibleSlidersAtLargeTextInRtlDarkMode() {
        rtl = true
        largeText = true
        dark = true
        launch(Color.BLUE).use { scenario ->
            setSlider(R.string.settings_style_hue, 135f)
            openHex()
            assertTrue(until { field().isFocused })
            setDraft("f0")
            recreate(scenario)
            assertText("f0")
            click(android.R.string.cancel)
            assertTrue(until { button(R.string.drawer_color_hex).isFocused })
            assertSlider(R.string.settings_style_hue, 135f)

            val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
            for (id in listOf(R.string.settings_style_hue, R.string.settings_style_saturation, R.string.settings_style_brightness)) {
                val node = slider(id)
                val bounds = Rect().also(node::getBoundsInScreen)
                assertTrue("${text(id)} touch target is too narrow", bounds.width() >= minimum)
                assertTrue("${text(id)} touch target is too short", bounds.height() >= minimum)
                assertEquals(0f, node.rangeInfo.min, 0f)
                assertEquals(if (id == R.string.settings_style_hue) 360f else 100f, node.rangeInfo.max, 0f)
            }
            setHex("00ffff")
            val hue = slider(R.string.settings_style_hue)
            assertTrue(hue.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertTrue(until { slider(R.string.settings_style_hue).isFocused })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSlider(R.string.settings_style_hue, 181f)
            assertTrue(button(R.string.rename_save).isEnabled)
        }
    }

    private fun launch(color: Int): ActivityScenario<SettingsActivity> {
        initialColor = color
        showing = true
        registry = SaveableStateRegistry(null) { true }
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            install(scenario)
            button(R.string.drawer_color_hex)
            return scenario
        } catch (error: Throwable) {
            scenario.close()
            throw error
        }
    }

    private fun install(scenario: ActivityScenario<SettingsActivity>) {
        scenario.onActivity { activity ->
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalSaveableStateRegistry provides registry,
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalDensity provides Density(density.density, if (largeText) 2f else density.fontScale),
                ) {
                    VesnaTheme(dark = dark) {
                        if (showing) {
                            DrawerAdvancedColorSheet(
                                initialColor = initialColor,
                                onConfirm = { color ->
                                    committedColor.set(color)
                                    commits.incrementAndGet()
                                    if (!keepOpenOnConfirm) showing = false
                                },
                                onDismiss = {
                                    dismissals.incrementAndGet()
                                    showing = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun recreate(scenario: ActivityScenario<SettingsActivity>) {
        var saved: Map<String, List<Any?>>? = null
        scenario.onActivity { saved = registry.performSave() }
        scenario.recreate()
        registry = SaveableStateRegistry(saved) { true }
        install(scenario)
    }

    private fun openHex() {
        click(R.string.drawer_color_hex)
        field()
    }

    private fun setDraft(value: String, expected: String = value) {
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        assertTrue("Could not edit hex", field().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        assertText(expected)
    }

    private fun setHex(value: String) {
        openHex()
        setDraft(value)
        click(R.string.drawer_color_set)
        awaitSheetAfterHex()
    }

    private fun awaitSheetAfterHex() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            assertTrue("Hex dialog, keyboard or sheet focus did not settle", until {
                fun contains(node: AccessibilityNodeInfo, predicate: (AccessibilityNodeInfo) -> Boolean): Boolean {
                    if (node.isVisibleToUser && predicate(node)) return true
                    return (0 until node.childCount).any { index ->
                        node.getChild(index)?.let { contains(it, predicate) } == true
                    }
                }
                val windows = automation.windows
                val imeVisible = windows.any {
                    it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                }
                val appWindows = windows.filter {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        it.root?.let { root -> root.isVisibleToUser && root.packageName?.toString() == context.packageName } == true
                }
                val hexDescription = text(R.string.drawer_color_hex)
                val editorVisible = appWindows.any { window ->
                    window.root?.let { root ->
                        contains(root) { it.isEditable && it.contentDescription?.toString() == hexDescription }
                    } == true
                }
                val sheetFocused = appWindows.any { window ->
                    window.isFocused && window.root?.let { root ->
                        contains(root) {
                            it.isClickable && !it.isEditable && it.isFocused &&
                                it.contentDescription?.toString() == hexDescription
                        }
                    } == true
                }
                !imeVisible && !editorVisible && sheetFocused
            })
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun assertText(value: String) {
        assertTrue("Expected hex $value", until { (field().text?.toString() ?: "") == value })
    }

    private fun assertHex(color: Int) {
        val expected = String.format(Locale.ROOT, "#%06x", color and 0xFFFFFF)
        assertTrue("Expected hex $expected", until {
            AccessibilityNodeInfoCompat.wrap(button(R.string.drawer_color_hex)).stateDescription?.toString() == expected
        })
    }

    private fun setSlider(id: Int, value: Float) {
        val node = slider(id)
        if (abs(node.rangeInfo.current - value) < .001f) return
        val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value) }
        assertTrue("Could not set ${text(id)}", node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
        assertSlider(id, value)
    }

    private fun assertSlider(id: Int, expected: Float) {
        assertTrue("Expected ${text(id)} to be $expected", until { abs(slider(id).rangeInfo.current - expected) < .02f })
    }

    private fun slider(id: Int) = await(text(id)) { it.rangeInfo != null && it.contentDescription?.toString() == text(id) }
    private fun field() = await("hex field") { it.isEditable && it.contentDescription?.toString() == text(R.string.drawer_color_hex) }
    private fun button(id: Int) = await(text(id)) { it.isClickable && !it.isEditable && it.contentDescription?.toString() == text(id) }
    private fun text(id: Int) = context.getString(id)

    private fun click(id: Int) {
        val node = button(id)
        assertTrue("${text(id)} is disabled", node.isEnabled)
        assertTrue("Could not click ${text(id)}", node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun imeDone() {
        val previousInfo = automation.serviceInfo
        val info = automation.serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            var keyBounds: Rect? = null
            assertTrue("Visible IME Done key not found", until {
                val ime = automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                fun findDone(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                    val label = node.contentDescription?.toString() ?: node.text?.toString()
                    if (node.isVisibleToUser && (label.equals("Done", ignoreCase = true) ||
                            label?.startsWith("Done,", ignoreCase = true) == true)) return node
                    for (index in 0 until node.childCount) {
                        node.getChild(index)?.let { findDone(it)?.let { found -> return found } }
                    }
                    return null
                }
                keyBounds = ime?.root?.let(::findDone)?.let { Rect().also(it::getBoundsInScreen) }
                keyBounds?.isEmpty == false
            })
            val bounds = requireNotNull(keyBounds)
            tap(bounds.exactCenterX(), bounds.exactCenterY())
            instrumentation.waitForIdleSync()
        } finally {
            automation.serviceInfo = previousInfo
        }
    }

    private fun tapScrim(scenario: ActivityScenario<SettingsActivity>) {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            fun imeVisible() = automation.windows.any {
                it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
            }
            if (imeVisible()) {
                val before = dismissals.get()
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("Keyboard did not close before scrim tap", until { !imeVisible() })
                assertEquals("Closing the keyboard must not dismiss the sheet", before, dismissals.get())
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
        var insets = Rect()
        scenario.onActivity { activity ->
            activity.window.decorView.rootWindowInsets?.let {
                insets = Rect(it.systemWindowInsetLeft, it.systemWindowInsetTop, it.systemWindowInsetRight, it.systemWindowInsetBottom)
            }
        }
        var bounds: Rect? = null
        var since = 0L
        assertTrue("Sheet scrim did not settle", until {
            val current = Rect().also(await("sheet scrim") {
                it.contentDescription?.toString() == "Close sheet" && !it.isFocusable
            }::getBoundsInScreen)
            val now = SystemClock.uptimeMillis()
            if (current != bounds) {
                bounds = current
                since = now
                false
            } else {
                now - since >= 300
            }
        })
        val metrics = context.resources.displayMetrics
        val margin = ceil(24f * metrics.density).toInt()
        val safe = Rect(
            maxOf(margin, insets.left),
            maxOf(margin, insets.top),
            metrics.widthPixels - maxOf(margin, insets.right),
            metrics.heightPixels - maxOf(margin, insets.bottom),
        )
        assertTrue("No safe area inside sheet scrim", safe.intersect(requireNotNull(bounds)))
        tap(safe.exactCenterX(), safe.top + safe.height() * .75f)
    }

    private fun tap(x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(time, time + 40, MotionEvent.ACTION_UP, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue(automation.injectInputEvent(down, true))
            assertTrue(automation.injectInputEvent(up, true))
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun await(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        do {
            val nodes = visibleNodes()
            nodes.firstOrNull(predicate)?.let { return it }
            if (nodes.filter { it.isScrollable }.asReversed().none { it.performAction(direction) }) {
                direction = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        logWindows()
        throw AssertionError("Could not find $description")
    }

    private fun visibleNodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun collect(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
            (if (node.refresh() && node.isVisibleToUser) listOf(node) else emptyList()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::collect).orEmpty() }
        fun isSheet(nodes: List<AccessibilityNodeInfo>) = nodes.any {
            it.isEditable || it.contentDescription?.toString() == "Close sheet" ||
                (it.isClickable && it.contentDescription?.toString() == text(R.string.drawer_color_hex))
        }
        val root = automation.rootInActiveWindow
        val active = root?.takeIf { it.packageName?.toString() == context.packageName }?.let(::collect).orEmpty()
        if (isSheet(active)) return active

        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            return automation.windows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
                .mapNotNull { it.root }
                .filter { it.packageName?.toString() == context.packageName }
                .map(::collect)
                .firstOrNull(::isSheet).orEmpty()
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun logWindows() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            for (window in automation.windows) {
                val bounds = Rect().also(window::getBoundsInScreen)
                val root = window.root
                Log.e("DrawerAdvancedColorTest", "window id=${window.id} type=${window.type} layer=${window.layer} active=${window.isActive} focused=${window.isFocused} bounds=$bounds package=${root?.packageName}")
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        logWindows()
        return false
    }
}
