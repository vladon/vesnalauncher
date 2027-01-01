package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityServiceInfo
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
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.platform.LocalDensity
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
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerColorPickerSheetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation
    private val commits = AtomicInteger()
    private val dismissals = AtomicInteger()
    private val selected = AtomicReference<Int?>(null)
    private var registry = SaveableStateRegistry(null) { true }
    private var initial: Int? = null
    private var largeRtlDark = false

    @Test
    fun commonPresetsAreAccessibleAndRespectCancelConfirmAndRecreation() {
        val red = 0xFFD32F2F.toInt()
        val presets = listOf(Color.BLACK, 0xFF009688.toInt(), 0xFFFFEB3B.toInt(), red, 0xFF673AB7.toInt())
        launch(null).use {
            assertFalse(preset(red).isEnabled)
            toggleAutomatic(false)
            val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
            for (color in presets) {
                val node = preset(color)
                val bounds = Rect().also(node::getBoundsInScreen)
                assertTrue(node.isEnabled && node.isCheckable && node.isClickable && node.isFocusable)
                assertEquals("android.widget.RadioButton", node.className.toString())
                assertTrue("Preset $color bounds=$bounds; minimum=${minimum}px", bounds.width() >= minimum && bounds.height() >= minimum)
            }
            assertTrue(preset(red).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { presetOrNull(red)?.isChecked == true })
            toggleAutomatic(true)
            assertFalse(preset(red).isEnabled)
            toggleAutomatic(false)
            assertTrue(preset(red).isChecked)
            clickAction(android.R.string.cancel)
            assertTrue(until { dismissals.get() == 1 })
            assertEquals(0, commits.get())
        }
        launch(null).use { scenario ->
            toggleAutomatic(false)
            assertTrue(preset(red).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { presetOrNull(red)?.isChecked == true })
            recreate(scenario)
            awaitPickerWindow()
            assertTrue(until { presetOrNull(red)?.isChecked == true })
            openAdvanced()
            assertHex(red)
            setHex("123456")
            clickAction(android.R.string.cancel)
            awaitPickerWindow()
            assertTrue(until { presetOrNull(red)?.isChecked == true })
            clickAction(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(red, selected.get())
        }
    }

    @Test
    fun automaticOffSelectsOpaqueWhiteAndAutomaticOnCommitsNull() {
        launch(null).use {
            assertTrue(switch().isChecked)
            assertFalse(advanced().isEnabled)
            val automatic = switch()
            assertTrue(automatic.isFocusable && automatic.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertTrue(until { switchOrNull()?.isFocused == true })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_SPACE)
            assertTrue(until { switchOrNull()?.isChecked == false })
            assertTrue(advanced().isEnabled)
            clickAction(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(Color.WHITE, selected.get())
        }
        launch(null).use {
            clickAction(R.string.rename_save)
            assertTrue(until { commits.get() == 2 })
            assertEquals(null, selected.get())
        }
    }

    @Test
    fun togglingAutomaticPreservesTheOpaqueManualColorAndCancelDiscards() {
        launch(0x22010203).use { scenario ->
            assertFalse(switch().isChecked)
            toggleAutomatic(true)
            toggleAutomatic(false)
            recreate(scenario)
            assertFalse(switch().isChecked)
            clickAction(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(0xFF010203.toInt(), selected.get())
        }
        launch(Color.BLUE).use {
            toggleAutomatic(true)
            clickAction(android.R.string.cancel)
            assertTrue(until { dismissals.get() == 1 })
            assertEquals(1, commits.get())
        }
        launch(Color.BLUE).use {
            toggleAutomatic(true)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { dismissals.get() == 2 })
            assertEquals(1, commits.get())
        }
    }

    @Test
    fun scrimDismissesWithoutCommitting() {
        launch(null).use { scenario ->
            toggleAutomatic(false)
            tapScrim(scenario)
            assertTrue(until { dismissals.get() == 1 })
            assertEquals(0, commits.get())
        }
    }

    @Test
    fun advancedCancelReturnsToStagedPickerAndConfirmCommitsDirectly() {
        launch(0xFF112233.toInt()).use {
            openAdvanced()
            setHex("abcdef")
            clickAction(android.R.string.cancel)
            awaitPickerWindow()
            assertTrue(until { switchOrNull()?.isChecked == false })
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())
            openAdvanced()
            assertHex(0xFF112233.toInt())
            setHex("abcdef")
            clickAction(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(0xFFABCDEF.toInt(), selected.get())
            assertTrue(until { switchOrNull() == null && fieldOrNull() == null })
            assertEquals(0, dismissals.get())
        }
    }

    @Test
    fun draftAndAdvancedInputSurviveRecreationWithLargeTextRtlAndDarkTheme() {
        largeRtlDark = true
        launch(null).use { scenario ->
            val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
            for (node in listOf(switch(), button(R.string.drawer_color_automatic_info))) {
                val bounds = Rect().also(node::getBoundsInScreen)
                assertTrue("${node.contentDescription} bounds=$bounds; minimum=${minimum}px", bounds.width() >= minimum && bounds.height() >= minimum)
            }
            toggleAutomatic(false)
            openAdvanced()
            openHex()
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "12x") }
            assertTrue(await("hex field") { fieldOrNull() }.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
            assertTrue(until { fieldOrNull()?.text?.toString() == "12" })
            recreate(scenario)
            awaitHexDialog()
            assertTrue(until { fieldOrNull()?.text?.toString() == "12" })
            clickAction(android.R.string.cancel)
            awaitAdvancedWindow()
            assertHex(Color.WHITE)
            clickAction(android.R.string.cancel)
            awaitPickerWindow()
            assertTrue(until { switchOrNull()?.isChecked == false })
            clickAction(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(Color.WHITE, selected.get())
        }
    }

    @Test
    fun automaticHelpClosesWithoutChangingTheDraft() {
        launch(null).use {
            clickAction(R.string.drawer_color_automatic_info)
            assertTrue(until { nodes().any { it.text?.toString() == context.getString(R.string.drawer_color_automatic_explanation) } })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { switchOrNull()?.isChecked == true })
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())
        }
    }

    private fun launch(color: Int?): ActivityScenario<SettingsActivity> {
        initial = color
        registry = SaveableStateRegistry(null) { true }
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            install(scenario)
            switch()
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
                    LocalLayoutDirection provides if (largeRtlDark) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalDensity provides Density(density.density, if (largeRtlDark) 2f else density.fontScale),
                ) {
                    VesnaTheme(dark = largeRtlDark) {
                        DrawerColorPickerSheet(
                            initialColor = initial,
                            onConfirm = { selected.set(it); commits.incrementAndGet() },
                            onDismiss = { dismissals.incrementAndGet() },
                        )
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

    private fun awaitPickerWindow() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            val automatic = context.getString(R.string.drawer_color_automatic)
            assertTrue("Picker window did not regain focus", until(10_000) {
                applicationWindows().any { (window, nodes) ->
                    window.isFocused && nodes.any {
                        it.isCheckable && it.contentDescription?.toString() == automatic
                    }
                }
            })
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun openHex() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            val hex = context.getString(R.string.drawer_color_hex)
            assertTrue("Advanced sheet did not gain window focus", until(10_000) {
                applicationWindows().any { (window, nodes) ->
                    window.isFocused && nodes.any {
                        it.isClickable && !it.isEditable && it.contentDescription?.toString() == hex
                    }
                }
            })
            val target = button(R.string.drawer_color_hex)
            if (!target.isFocused) assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertTrue("Hex did not gain keyboard focus", until { hexButtonOrNull()?.isFocused == true })
            clickAction(R.string.drawer_color_hex)
            awaitHexDialog()
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun awaitHexDialog() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            val hex = context.getString(R.string.drawer_color_hex)
            assertTrue("Hex editor did not gain focus", until(10_000) {
                val windows = applicationWindows()
                windows.any { (window, nodes) ->
                    window.isFocused && nodes.any {
                        it.isEditable && it.isFocused && it.contentDescription?.toString() == hex
                    }
                }
            })
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun awaitAdvancedWindow() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            val hex = context.getString(R.string.drawer_color_hex)
            assertTrue("Advanced sheet, Hex dialog or keyboard did not settle", until(10_000) {
                val windows = applicationWindows()
                automation.windows.none { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true } &&
                    windows.none { (_, nodes) ->
                        nodes.any { it.isEditable && it.contentDescription?.toString() == hex }
                    } &&
                    windows.any { (window, nodes) ->
                        window.isFocused && nodes.any {
                            it.isClickable && !it.isEditable && it.isFocused && it.contentDescription?.toString() == hex
                        }
                    }
            })
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun toggleAutomatic(checked: Boolean) {
        val node = switch()
        if (node.isChecked != checked) assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until { switchOrNull()?.isChecked == checked })
    }

    private fun openAdvanced() {
        val node = advanced()
        assertTrue(node.isEnabled)
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until { hexButtonOrNull() != null && switchOrNull() == null })
    }

    private fun hexButtonOrNull() = nodes().firstOrNull {
        it.isClickable && !it.isEditable && it.contentDescription?.toString() == context.getString(R.string.drawer_color_hex)
    }

    private fun assertHex(color: Int) {
        val expected = String.format(Locale.ROOT, "#%06x", color and 0xFFFFFF)
        assertTrue(until {
            hexButtonOrNull()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == expected } == true
        })
    }

    private fun setHex(value: String) {
        openHex()
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        assertTrue(await("hex field") { fieldOrNull() }.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        assertTrue(until { fieldOrNull()?.text?.toString() == value })
        clickAction(R.string.drawer_color_set)
        awaitAdvancedWindow()
    }

    private fun presetOrNull(color: Int): AccessibilityNodeInfo? {
        val hex = String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)
        val label = context.getString(R.string.settings_style_color_value, hex)
        return nodes().firstOrNull { it.isCheckable && it.contentDescription?.toString() == label }
    }

    private fun preset(color: Int): AccessibilityNodeInfo =
        await("color ${String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)}") { presetOrNull(color) }

    private fun switchOrNull() = nodes().firstOrNull {
        it.isCheckable && it.contentDescription?.toString() == context.getString(R.string.drawer_color_automatic)
    }
    private fun switch(): AccessibilityNodeInfo = await("automatic switch") { switchOrNull() }
    private fun fieldOrNull() = nodes().firstOrNull {
        it.isEditable && it.contentDescription?.toString() == context.getString(R.string.drawer_color_hex)
    }
    private fun button(id: Int): AccessibilityNodeInfo = await(context.getString(id)) {
        nodes().firstOrNull { it.isClickable && !it.isEditable && it.contentDescription?.toString() == context.getString(id) }
    }
    private fun advanced(): AccessibilityNodeInfo = await("advanced row") {
        val label = context.getString(R.string.drawer_color_advanced)
        val text = nodes().firstOrNull { it.text?.toString() == label }
        generateSequence(text) { it.parent }.firstOrNull { it.isClickable }
    }
    private fun clickAction(id: Int) {
        val node = button(id)
        assertTrue(node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun tapScrim(scenario: ActivityScenario<SettingsActivity>) {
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
                nodes().firstOrNull { it.contentDescription?.toString() == "Close sheet" && !it.isFocusable }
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
        val time = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, safe.exactCenterX(), safe.top + safe.height() * .75f, 0)
        val up = MotionEvent.obtain(time, time + 40, MotionEvent.ACTION_UP, safe.exactCenterX(), safe.top + safe.height() * .75f, 0)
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

    private fun applicationWindows(): List<Pair<AccessibilityWindowInfo, List<AccessibilityNodeInfo>>> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun collect(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
            (if (node.refresh() && node.isVisibleToUser) listOf(node) else emptyList()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::collect).orEmpty() }
        return automation.windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .mapNotNull { window ->
                val root = window.root ?: return@mapNotNull null
                if (root.packageName?.toString() != context.packageName) return@mapNotNull null
                window to collect(root)
            }
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun collect(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
            (if (node.refresh() && node.isVisibleToUser) listOf(node) else emptyList()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::collect).orEmpty() }
        val automatic = context.getString(R.string.drawer_color_automatic)
        val explanation = context.getString(R.string.drawer_color_automatic_explanation)
        val hex = context.getString(R.string.drawer_color_hex)
        fun isSheet(nodes: List<AccessibilityNodeInfo>) = nodes.any {
            (it.isEditable && it.contentDescription?.toString() == hex) || (it.isCheckable && it.contentDescription?.toString() == automatic) ||
                (it.isClickable && it.contentDescription?.toString() == hex) ||
                it.text?.toString() == explanation
        }
        val root = automation.rootInActiveWindow
        val active = root?.takeIf { it.packageName?.toString() == context.packageName }?.let(::collect).orEmpty()
        if (isSheet(active)) return active

        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            return applicationWindows().firstOrNull { (_, nodes) -> isSheet(nodes) }?.second.orEmpty()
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
            val windows = applicationWindows()
            for ((window, nodes) in windows) {
                val bounds = Rect().also(window::getBoundsInScreen)
                val summary = nodes.mapNotNull { node ->
                    val label = node.contentDescription ?: node.text ?: return@mapNotNull null
                    val nodeBounds = Rect().also(node::getBoundsInScreen)
                    "$label checked=${node.isChecked} bounds=$nodeBounds"
                }.joinToString()
                Log.e("DrawerColorPickerTest", "window id=${window.id} type=${window.type} layer=${window.layer} active=${window.isActive} focused=${window.isFocused} bounds=$bounds nodes=[$summary]")
            }
            if (windows.isEmpty()) Log.e("DrawerColorPickerTest", "No target application accessibility windows")
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun await(label: String, node: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo {
        var found: AccessibilityNodeInfo? = null
        assertTrue("Could not find $label", until { found = node(); found != null })
        return requireNotNull(found)
    }

    private fun until(timeoutMillis: Long = 5_000, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        logWindows()
        return false
    }
}
