package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.gestureActionLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GestureSettingsCatalogTest {
    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    @Test
    fun gestureInkRetainsPaletteAndRespectsCustomTextAndContrast() {
        val light = lightColorScheme(
            primary = Color(0xFF2A4174),
            onSurface = Color.Black,
            onPrimaryContainer = Color.White,
            surface = Color(0xFFFAF8FF),
            surfaceContainer = Color(0xFFF0EEF5),
            surfaceContainerHigh = Color(0xFFE8E7EF),
        )
        val defaultInk = gestureSettingsTextColor(light, null, light.surface)
        assertNotEquals("System palette text must not collapse to black", Color.Black, defaultInk)
        assertTrue(ColorUtils.calculateContrast(defaultInk.toArgb(), light.surface.toArgb()) >= 4.5)

        val customText = Color(0xFF5A2342)
        val customColors = light.copy(onSurface = customText)
        val customStyle = SurfaceStyle(text = customText.toArgb())
        assertEquals(customText, gestureSettingsTextColor(customColors, customStyle, customColors.surface))

        val blackBackground = Color.Black
        val requestedText = Color(0xFF757575)
        val toneStyle = SurfaceStyle(text = requestedText.toArgb(), minimumTextToneDifference = 50)
        val toneInk = gestureSettingsTextColor(light.copy(onSurface = requestedText), toneStyle, blackBackground)
        assertEquals(Color(toneStyle.readableText(requestedText.toArgb(), blackBackground.toArgb())), toneInk)
        assertNotEquals(requestedText, toneInk)
        assertEquals(requestedText.toArgb(), toneStyle.text)

        val strictStyle = SurfaceStyle(minimumTextContrast = 70, accent = 0xFF2A4174.toInt())
        val strictLight = light.copy(primary = Color(0xFF7189C5))
        val strictInk = gestureSettingsTextColor(strictLight, strictStyle, strictLight.surface)
        assertTrue(ColorUtils.calculateContrast(strictInk.toArgb(), strictLight.surface.toArgb()) >= 7.0)
        assertNotEquals("Contrast correction should retain palette tint when possible", Color.Black, strictInk)

        val dark = seedPalette(0xFF375DDF.toInt(), true)
        for (background in listOf(dark.surface, dark.surfaceContainer, dark.surfaceContainerHigh)) {
            val ink = gestureSettingsTextColor(dark, strictStyle, background)
            assertTrue(ColorUtils.calculateContrast(ink.toArgb(), background.toArgb()) >= 7.0)
        }

        val reversed = SurfaceStyle(surface = 0xFF101725.toInt(), text = 0xFFE9EEFF.toInt(),
            accent = 0xFFA7C2FF.toInt(), minimumTextContrast = 70)
        val reversedColors = light.withSettingsStyle(reversed)
        for (background in listOf(reversedColors.surface, reversedColors.surfaceContainer, reversedColors.surfaceContainerHigh)) {
            val ink = gestureSettingsTextColor(reversedColors, reversed, background)
            assertTrue(ColorUtils.calculateContrast(ink.toArgb(), background.toArgb()) >= 7.0)
        }
        val detail = gestureReadableColor(reversedColors.onSurfaceVariant, reversedColors.onSurfaceVariant, reversedColors.surface, 70)
        assertTrue(ColorUtils.calculateContrast(detail.toArgb(), reversedColors.surface.toArgb()) >= 7.0)
    }

    @Test
    fun swipeDownNotificationOptionsAreExclusiveAndSaveOnlyOnConfirmation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val originalFlags = automation.serviceInfo.flags
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val savedBindings = GestureId.ALL.associateWith { stored.getString(it.preferenceKey, null) }
        val savedHome = stored.getString(WorkspacePreferences.HOME_BUTTON_ACTION, null)
        val hapticKey = "gesture_swipe_down_notifications_haptic_enabled"
        val savedHaptic = if (stored.contains(hapticKey)) stored.getBoolean(hapticKey, true) else null
        val preferences = WorkspacePreferences(context)
        val labels = listOf(
            GestureId.SWIPE_UP to R.string.settings_gesture_swipe_up,
            GestureId.SWIPE_DOWN to R.string.settings_gesture_swipe_down,
            GestureId.SWIPE_LEFT to R.string.settings_gesture_swipe_left,
            GestureId.SWIPE_RIGHT to R.string.settings_gesture_swipe_right,
            GestureId.DOUBLE_TAP to R.string.settings_gesture_double_tap,
            GestureId.DOUBLE_TAP_SWIPE_UP to R.string.settings_gesture_double_tap_swipe_up,
            GestureId.DOUBLE_TAP_SWIPE_DOWN to R.string.settings_gesture_double_tap_swipe_down,
            GestureId.TWO_FINGER_SWIPE_UP to R.string.settings_gesture_two_finger_up,
            GestureId.TWO_FINGER_SWIPE_DOWN to R.string.settings_gesture_two_finger_down,
            GestureId.PINCH_IN to R.string.settings_gesture_pinch_in,
            GestureId.PINCH_OUT to R.string.settings_gesture_pinch_out,
            GestureId.TWO_FINGER_ROTATE_COUNTERCLOCKWISE to R.string.settings_gesture_rotate_counterclockwise,
            GestureId.TWO_FINGER_ROTATE_CLOCKWISE to R.string.settings_gesture_rotate_clockwise,
        )
        val down = context.getString(R.string.settings_gesture_swipe_down)
        val options = context.getString(R.string.drawer_groups_options, down)
        val haptic = context.getString(R.string.settings_gesture_haptic_feedback)
        val notificationAction = context.getString(R.string.settings_gesture_action_notifications)
        val quickSettingsAction = context.getString(R.string.settings_gesture_action_quick_settings)
        val cancel = context.getString(R.string.drawer_groups_cancel)
        val ok = context.getString(R.string.drawer_groups_ok)
        val back = context.getString(R.string.settings_back_to_root)
        val actions = context.getString(R.string.icon_swipe_tab_actions).uppercase(context.resources.configuration.locales[0])
        val optionNames = (labels.map { context.getString(it.second) } +
            context.getString(R.string.settings_gesture_home_button))
            .map { context.getString(R.string.drawer_groups_options, it) }.toSet()

        fun root(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow
        }
        fun matches(node: AccessibilityNodeInfo, label: String): Boolean =
            node.text?.toString()?.lineSequence()?.any { it == label } == true ||
                node.contentDescription?.toString() == label
        fun named(label: String): AccessibilityNodeInfo? = root()?.findVisible { matches(it, label) }
        fun await(condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return
                SystemClock.sleep(30)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Gesture notification options did not reach the expected state")
        }
        fun scroll(action: Int): Boolean {
            val container = root()?.findVisible { it.isScrollable && !it.isEditable }
                ?: throw AssertionError("Gesture list is not scrollable")
            return container.performAction(action)
        }
        fun reveal(label: String): AccessibilityNodeInfo {
            named(label)?.let { return it }
            var attempts = 0
            while (attempts++ < 40 && scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                automation.waitForIdle(100, 2_000)
            }
            repeat(40) {
                named(label)?.let { return it }
                if (!scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    throw AssertionError("Could not find $label")
                }
                automation.waitForIdle(100, 2_000)
            }
            throw AssertionError("Could not find $label")
        }
        fun click(node: AccessibilityNodeInfo) {
            val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
            assertTrue("Control is not clickable", clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }
        fun scanOptions(): Set<AccessibilityNodeInfo> {
            var attempts = 0
            while (attempts++ < 40 && scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                automation.waitForIdle(100, 2_000)
            }
            val found = mutableSetOf<AccessibilityNodeInfo>()
            fun collect(node: AccessibilityNodeInfo?) {
                if (node == null) return
                val description = node.contentDescription?.toString()
                if (node.isVisibleToUser && node.isClickable && description != null && description in optionNames) {
                    found.add(node)
                }
                for (index in 0 until node.childCount) collect(node.getChild(index))
            }
            var reachedEnd = false
            repeat(40) {
                if (!reachedEnd) {
                    collect(root())
                    if (scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                        automation.waitForIdle(100, 2_000)
                    } else {
                        reachedEnd = true
                    }
                }
            }
            assertTrue("Gesture list should be scanned to the end", reachedEnd)
            return found
        }
        fun checkbox(): AccessibilityNodeInfo? = named(haptic)?.let { label ->
            generateSequence(label) { it.parent }.firstOrNull { it.isVisibleToUser && it.isCheckable && it.isClickable }
        }
        fun openOptions(expected: Boolean) {
            click(reveal(options))
            await { checkbox() != null }
            assertNotNull("Notification options title", named(notificationAction))
            val control = requireNotNull(checkbox())
            assertEquals(expected, control.isChecked)
            val bounds = Rect().also(control::getBoundsInScreen)
            val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
        }
        fun toggleHaptic(expected: Boolean) {
            click(requireNotNull(checkbox()))
            await { checkbox()?.isChecked == expected }
        }
        fun chooseDownAction(label: String, action: GestureAction) {
            click(reveal(down))
            await { named(actions) != null }
            repeat(30) {
                val choice = named(label)
                if (choice != null) {
                    click(choice)
                    await { preferences.gestureBinding(GestureId.SWIPE_DOWN) == action && named(back) != null }
                    return
                }
                if (!scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    throw AssertionError("Could not find picker action $label")
                }
                automation.waitForIdle(100, 2_000)
            }
            throw AssertionError("Could not find picker action $label")
        }

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/gestures"))
            .setClass(context, SettingsActivity::class.java)
        try {
            val serviceInfo = automation.serviceInfo
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            val reset = stored.edit().remove(hapticKey)
                .putString(WorkspacePreferences.HOME_BUTTON_ACTION, GestureAction.EXPAND_NOTIFICATIONS.preferenceValue)
            for (gesture in GestureId.ALL) {
                if (gesture == GestureId.SWIPE_DOWN) reset.remove(gesture.preferenceKey)
                else reset.putString(gesture.preferenceKey, GestureAction.EXPAND_NOTIFICATIONS.preferenceValue)
            }
            assertTrue(reset.commit())
            assertTrue(preferences.swipeDownNotificationsHapticEnabled)
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                await { named(back) != null && root()?.findVisible { it.isScrollable && !it.isEditable } != null }
                val gear = reveal(options)
                val row = reveal(down)
                val pickerTarget = generateSequence(row) { it.parent }.firstOrNull { it.isClickable }
                val gearBounds = Rect().also(gear::getBoundsInScreen)
                val rowBounds = Rect().also(requireNotNull(pickerTarget)::getBoundsInScreen)
                val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
                assertTrue(gear.isClickable && gearBounds.width() >= minimum && gearBounds.height() >= minimum)
                assertFalse("Options must not overlap the gesture picker target", Rect.intersects(gearBounds, rowBounds))
                val initialOptions = scanOptions()
                assertEquals("Only swipe down gets options, even when every gesture opens notifications", 1, initialOptions.size)
                assertEquals(options, initialOptions.single().contentDescription?.toString())

                openOptions(expected = true)
                toggleHaptic(expected = false)
                assertTrue(preferences.swipeDownNotificationsHapticEnabled)
                assertFalse(stored.contains(hapticKey))
                click(requireNotNull(named(cancel)))
                await { named(haptic) == null && named(back) != null }
                assertTrue(preferences.swipeDownNotificationsHapticEnabled)
                assertFalse(stored.contains(hapticKey))

                openOptions(expected = true)
                toggleHaptic(expected = false)
                assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                await { named(haptic) == null && named(back) != null }
                assertTrue(preferences.swipeDownNotificationsHapticEnabled)
                assertFalse(stored.contains(hapticKey))

                openOptions(expected = true)
                toggleHaptic(expected = false)
                click(requireNotNull(named(ok)))
                await { !preferences.swipeDownNotificationsHapticEnabled && named(haptic) == null && named(back) != null }
                assertTrue(stored.contains(hapticKey))
                scenario.recreate()
                await { named(back) != null && root()?.findVisible { it.isScrollable && !it.isEditable } != null }
                openOptions(expected = false)
                click(requireNotNull(named(cancel)))
                await { named(haptic) == null && named(back) != null }

                chooseDownAction(quickSettingsAction, GestureAction.EXPAND_QUICK_SETTINGS)
                assertTrue("Other notification gestures must not expose options", scanOptions().isEmpty())
                chooseDownAction(notificationAction, GestureAction.EXPAND_NOTIFICATIONS)
                openOptions(expected = false)
                toggleHaptic(expected = true)
                click(requireNotNull(named(ok)))
                await { preferences.swipeDownNotificationsHapticEnabled && named(haptic) == null && named(back) != null }
                scenario.recreate()
                await { named(back) != null && root()?.findVisible { it.isScrollable && !it.isEditable } != null }
                openOptions(expected = true)
                assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                await { named(haptic) == null && named(back) != null }
            }
        } finally {
            val restore = stored.edit()
            for ((gesture, value) in savedBindings) {
                if (value == null) restore.remove(gesture.preferenceKey) else restore.putString(gesture.preferenceKey, value)
            }
            if (savedHome == null) restore.remove(WorkspacePreferences.HOME_BUTTON_ACTION)
            else restore.putString(WorkspacePreferences.HOME_BUTTON_ACTION, savedHome)
            if (savedHaptic == null) restore.remove(hapticKey) else restore.putBoolean(hapticKey, savedHaptic)
            try {
                assertTrue(restore.commit())
            } finally {
                val serviceInfo = automation.serviceInfo
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            }
        }
    }

    @Test
    fun everyAccessibleGestureOpensTheSamePickerAndPersistsItsChoice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val originalFlags = automation.serviceInfo.flags
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val saved = GestureId.ALL.associateWith { stored.getString(it.preferenceKey, null) }
        val scopeKey = "gesture_home_button_main_page_only"
        val savedScope = if (stored.contains(scopeKey)) stored.getBoolean(scopeKey, true) else null
        val labels = listOf(
            GestureId.SWIPE_UP to R.string.settings_gesture_swipe_up,
            GestureId.SWIPE_DOWN to R.string.settings_gesture_swipe_down,
            GestureId.SWIPE_LEFT to R.string.settings_gesture_swipe_left,
            GestureId.SWIPE_RIGHT to R.string.settings_gesture_swipe_right,
            GestureId.DOUBLE_TAP to R.string.settings_gesture_double_tap,
            GestureId.DOUBLE_TAP_SWIPE_UP to R.string.settings_gesture_double_tap_swipe_up,
            GestureId.DOUBLE_TAP_SWIPE_DOWN to R.string.settings_gesture_double_tap_swipe_down,
            GestureId.TWO_FINGER_SWIPE_UP to R.string.settings_gesture_two_finger_up,
            GestureId.TWO_FINGER_SWIPE_DOWN to R.string.settings_gesture_two_finger_down,
            GestureId.PINCH_IN to R.string.settings_gesture_pinch_in,
            GestureId.PINCH_OUT to R.string.settings_gesture_pinch_out,
            GestureId.TWO_FINGER_ROTATE_COUNTERCLOCKWISE to R.string.settings_gesture_rotate_counterclockwise,
            GestureId.TWO_FINGER_ROTATE_CLOCKWISE to R.string.settings_gesture_rotate_clockwise,
        )
        fun root(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow
        }
        fun matches(node: AccessibilityNodeInfo, label: String): Boolean =
            node.text?.toString()?.lineSequence()?.any { it == label } == true ||
                node.contentDescription?.toString() == label
        fun named(label: String): AccessibilityNodeInfo? = root()?.findVisible { matches(it, label) }
        fun settingsRoot(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val window = automation.windows.firstOrNull {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused && it.isActive &&
                    it.title?.toString() == context.getString(R.string.app_name)
            } ?: return null
            return window.root?.takeIf { root ->
                root.packageName?.toString() == context.packageName &&
                    root.findVisible { it.contentDescription?.toString() == context.getString(R.string.settings_back_to_root) } != null
            }
        }
        fun settingsNamed(label: String): AccessibilityNodeInfo? =
            settingsRoot()?.findVisible { matches(it, label) }
        fun pickerRoot(title: String): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.firstOrNull {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused && it.title?.toString() == title
            }?.root
        }
        fun pickerNamed(title: String, label: String): AccessibilityNodeInfo? =
            pickerRoot(title)?.findVisible { matches(it, label) }
        fun diagnostics(): String {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.joinToString("\n") { window ->
                val tree = StringBuilder()
                var count = 0
                fun visit(node: AccessibilityNodeInfo, depth: Int) {
                    if (count++ >= 120) return
                    val bounds = Rect().also(node::getBoundsInScreen)
                    tree.append("  ".repeat(depth)).append("class=").append(node.className)
                        .append(" text=").append(node.text).append(" description=").append(node.contentDescription)
                        .append(" visible=").append(node.isVisibleToUser).append(" clickable=").append(node.isClickable)
                        .append(" scrollable=").append(node.isScrollable).append(" bounds=").append(bounds)
                        .append(" actions=").append(node.actionList.map { it.id }).append('\n')
                    for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it, depth + 1) }
                }
                window.root?.let { visit(it, 0) }
                "window id=${window.id} type=${window.type} title=${window.title} focused=${window.isFocused} active=${window.isActive}\n$tree"
            }
        }
        fun await(condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return
                SystemClock.sleep(30)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Gesture settings did not reach the expected state:\n${diagnostics()}")
        }
        fun reveal(label: String): AccessibilityNodeInfo {
            repeat(30) {
                await {
                    settingsRoot()?.findVisible { matches(it, label) || it.isScrollable && !it.isEditable } != null
                }
                val current = settingsRoot() ?: return@repeat
                current.findVisible { matches(it, label) }?.let { return it }
                val scroll = current.findVisible { it.isScrollable && !it.isEditable }
                    ?: throw AssertionError("No active settings scroll container for $label:\n${diagnostics()}")
                if (!scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    throw AssertionError("Cannot scroll active settings to $label:\n${diagnostics()}")
                }
                automation.waitForIdle(100, 2_000)
            }
            throw AssertionError("Cannot find $label in active settings:\n${diagnostics()}")
        }
        val actionLabels = GestureAction.entries.map { action ->
            context.getString(when (action) {
                GestureAction.NONE -> R.string.icon_swipe_none
                GestureAction.OPEN_DRAWER -> R.string.icon_swipe_action_drawer
                GestureAction.OPEN_SEARCH -> R.string.icon_swipe_action_search
                GestureAction.OPEN_SETTINGS -> R.string.icon_swipe_action_settings
                else -> gestureActionLabel(action)
            })
        }.toSet()
        fun actionSnapshot(root: AccessibilityNodeInfo?): List<String> {
            val result = mutableListOf<String>()
            fun visit(node: AccessibilityNodeInfo) {
                if (node.isVisibleToUser) {
                    val label = node.text?.toString() ?: node.contentDescription?.toString()
                    if (label in actionLabels) {
                        val bounds = Rect().also(node::getBoundsInScreen)
                        result.add("$label:$bounds")
                    }
                }
                for (index in 0 until node.childCount) node.getChild(index)?.let(::visit)
            }
            root?.let(::visit)
            return result
        }
        fun revealPickerAction(title: String, label: String): AccessibilityNodeInfo {
            repeat(30) {
                val current = pickerRoot(title)
                    ?: throw AssertionError("Focused picker $title is missing:\n${diagnostics()}")
                current.findVisible { matches(it, label) }?.let { return it }
                val anchor = current.findVisible { node -> actionLabels.any { matches(node, it) } }
                val scroll = generateSequence(anchor) { it.parent }
                    .firstOrNull { it.isVisibleToUser && it.isScrollable && !it.isEditable }
                    ?: throw AssertionError("No action-list scroll ancestor in picker $title for $label:\n${diagnostics()}")
                val before = actionSnapshot(current)
                if (scroll.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD } ||
                    !scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                ) throw AssertionError("Cannot scroll picker $title to $label:\n${diagnostics()}")
                await {
                    val after = pickerRoot(title)
                    after?.findVisible { matches(it, label) } != null || actionSnapshot(after) != before
                }
                automation.waitForIdle(100, 2_000)
            }
            throw AssertionError("Cannot find $label in picker $title:\n${diagnostics()}")
        }
        fun click(node: AccessibilityNodeInfo) {
            val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
            assertTrue("Control is not accessible", clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/gestures"))
            .setClass(context, SettingsActivity::class.java)
        try {
            val serviceInfo = automation.serviceInfo
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            val reset = stored.edit()
            GestureId.ALL.forEach { reset.putString(it.preferenceKey, GestureAction.NONE.preferenceValue) }
            assertTrue(reset.commit())
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                val scope = context.getString(R.string.settings_gesture_home_main_page_only)
                await { settingsNamed(scope) != null }
                fun scopeCheckbox(): AccessibilityNodeInfo? = settingsNamed(scope)?.let { label ->
                    generateSequence(label) { it.parent }.firstOrNull { it.isVisibleToUser && it.isCheckable && it.isClickable }
                }
                val label = requireNotNull(settingsNamed(scope))
                val lineage = generateSequence(label) { it.parent }.joinToString(" | ") {
                    "class=${it.className}, text=${it.text}, description=${it.contentDescription}, " +
                        "checkable=${it.isCheckable}, clickable=${it.isClickable}, visible=${it.isVisibleToUser}"
                }
                val checkbox = scopeCheckbox()
                assertNotNull("Home-button scope must have a checkable clickable ancestor: $lineage", checkbox)
                val control = requireNotNull(checkbox)
                assertTrue(control.isEnabled)
                assertTrue("Scope must expose a checkbox role: $lineage",
                    control.className?.toString() == "android.widget.CheckBox" ||
                        control.findVisible { it.className?.toString() == "android.widget.CheckBox" } != null)
                assertTrue(control.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                val bounds = Rect().also(control::getBoundsInScreen)
                val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
                assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                val preferences = WorkspacePreferences(context)
                val initial = preferences.homeButtonMainPageOnly
                assertEquals(initial, control.isChecked)
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await { preferences.homeButtonMainPageOnly != initial && scopeCheckbox()?.isChecked == !initial }
                assertTrue(requireNotNull(scopeCheckbox()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await { preferences.homeButtonMainPageOnly == initial && scopeCheckbox()?.isChecked == initial }

                val actions = context.getString(R.string.icon_swipe_tab_actions).uppercase(context.resources.configuration.locales[0])
                val apps = context.getString(R.string.drawer_tab_apps).uppercase(context.resources.configuration.locales[0])
                val shortcuts = context.getString(R.string.icon_swipe_tab_shortcuts).uppercase(context.resources.configuration.locales[0])
                val drawer = context.getString(R.string.icon_swipe_action_drawer)
                for ((gesture, labelId) in labels) {
                    val label = context.getString(labelId)
                    click(reveal(label))
                    await { pickerNamed(label, actions) != null && pickerNamed(label, apps) != null && pickerNamed(label, shortcuts) != null }
                    assertNotNull("Picker title for $gesture", pickerNamed(label, label))
                    if (gesture == GestureId.SWIPE_UP) {
                        click(revealPickerAction(label, context.getString(R.string.settings_gesture_action_jump_page)))
                        val firstPage = context.getString(R.string.jump_page_number, 1)
                        await { named(firstPage) != null }
                        click(requireNotNull(named(firstPage)))
                        await { WorkspacePreferences(context).gestureBinding(gesture) == GestureAction.JUMP_TO_PAGE }
                        assertNotNull(WorkspacePreferences(context).gestureBindingValue(gesture).pageTarget)
                        reveal(label)
                        await {
                            settingsNamed(label)?.let { rowLabel ->
                                generateSequence(rowLabel) { it.parent }.firstOrNull { it.isClickable }
                                    ?.findVisible { matches(it, firstPage) }
                            } != null
                        }
                        click(requireNotNull(settingsNamed(label)))
                        await { pickerNamed(label, actions) != null && pickerNamed(label, apps) != null && pickerNamed(label, shortcuts) != null }
                    }
                    click(requireNotNull(pickerNamed(label, drawer)))
                    await { WorkspacePreferences(context).gestureBinding(gesture) == GestureAction.OPEN_DRAWER }
                }
                assertNotNull("The accessibility service disclosure must remain reachable", reveal(context.getString(R.string.settings_gesture_service_hint)))
                scenario.recreate()
                for ((gesture, _) in labels) {
                    assertEquals(GestureAction.OPEN_DRAWER, WorkspacePreferences(context).gestureBinding(gesture))
                }
            }
        } finally {
            val restore = stored.edit()
            for ((gesture, value) in saved) {
                if (value == null) restore.remove(gesture.preferenceKey) else restore.putString(gesture.preferenceKey, value)
            }
            if (savedScope == null) restore.remove(scopeKey) else restore.putBoolean(scopeKey, savedScope)
            try {
                assertTrue(restore.commit())
            } finally {
                val restoredInfo = automation.serviceInfo
                restoredInfo.flags = originalFlags
                automation.serviceInfo = restoredInfo
            }
        }
    }
}
