package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import kotlin.math.abs
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CustomPalettePickerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    @Test
    fun paletteChoicesRemainSelectableAfterSwitchingToSystem() {
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = AppearancePreferences.PALETTE
        val previous = preferences.getString(key, null)
        try {
            assertTrue(preferences.edit().putString(key, LauncherPalette.VESNA.preferenceValue).commit())
            val appearance = AppearancePreferences(context)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                val style = context.getString(R.string.settings_tab_style)
                val palette = context.getString(R.string.settings_palette)
                val system = context.getString(R.string.settings_palette_system)
                val vesna = context.getString(R.string.settings_palette_vesna)
                val options = listOf(
                    vesna,
                    context.getString(R.string.settings_palette_ocean),
                    context.getString(R.string.settings_palette_sunset),
                    context.getString(R.string.settings_palette_wallpaper),
                    context.getString(R.string.settings_palette_custom),
                )
                fun textButton(label: String) = find {
                    it.text?.toString() == label && it.clickableAncestor() != null
                }?.clickableAncestor()
                fun paletteButton() = find {
                    it.contentDescription?.toString() == palette && it.clickableAncestor() != null
                }?.clickableAncestor()

                assertTrue(until { textButton(style) != null })
                assertTrue(requireNotNull(textButton(style)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { paletteButton() != null })
                assertTrue(requireNotNull(paletteButton()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { textButton(system) != null })
                assertTrue(requireNotNull(textButton(system)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { appearance.palette == LauncherPalette.SYSTEM })

                assertTrue(until { paletteButton() != null })
                assertTrue(requireNotNull(paletteButton()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                options.forEach { label ->
                    assertTrue("Palette option $label should be selectable", until { textButton(label) != null })
                }
                assertTrue(requireNotNull(textButton(vesna)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { appearance.palette == LauncherPalette.VESNA })
                scenario.recreate()
                assertTrue(until {
                    paletteButton()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == vesna } == true
                })
            }
        } finally {
            assertTrue(preferences.edit().apply {
                if (previous == null) remove(key) else putString(key, previous)
            }.commit())
        }
    }

    @Test
    fun lastColumnIsUnclippedAndCancelAndConfirmSurviveRecreation() {
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(AppearancePreferences.PALETTE, AppearancePreferences.PALETTE_CUSTOM_SEED)
        val previous = preferences.all.filterKeys { it in keys }
        val originalSeed = 0xFF4C66FF.toInt()
        val chosenSeed = 0xFFE1009D.toInt()
        try {
            assertTrue(preferences.edit().putString(AppearancePreferences.PALETTE, LauncherPalette.SYSTEM.preferenceValue)
                .putInt(AppearancePreferences.PALETTE_CUSTOM_SEED, originalSeed).commit())
            val appearance = AppearancePreferences(context)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                val style = context.getString(R.string.settings_tab_style)
                val palette = context.getString(R.string.settings_palette)
                val custom = context.getString(R.string.settings_palette_custom)
                val cancel = context.getString(android.R.string.cancel)
                val ok = context.getString(android.R.string.ok)
                val first = context.getString(R.string.settings_style_color_value, "#E7007B")
                val topRight = context.getString(R.string.settings_style_color_value, "#C05900")
                val last = context.getString(R.string.settings_style_color_value, "#E1009D")
                val dialogTitle = context.getString(R.string.settings_style_custom_color)
                fun pickerRoot(): AccessibilityNodeInfo? {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    val roots = listOfNotNull(automation.rootInActiveWindow) +
                        automation.windows.mapNotNull { it.root }
                    return roots.firstOrNull { root ->
                        root.packageName?.toString() == context.packageName &&
                            root.findVisible { node ->
                                node.text?.toString() == dialogTitle ||
                                    (node.contentDescription?.toString()?.contains("#") == true && node.isCheckable)
                            } != null
                    }
                }

                fun swatch(label: String): AccessibilityNodeInfo? = pickerRoot()?.findVisible { node ->
                    node.isEnabled && node.isClickable && node.isCheckable &&
                        node.contentDescription?.toString()?.contains(label) == true &&
                        node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                }
                fun textButton(label: String) = (pickerRoot() ?: automation.rootInActiveWindow)?.findVisible {
                    it.text?.toString() == label && it.clickableAncestor() != null
                }?.clickableAncestor()
                fun paletteButton() = find {
                    it.contentDescription?.toString() == palette && it.clickableAncestor() != null
                }?.clickableAncestor()
                fun reveal(target: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    do {
                        target()?.let { return it }
                        (pickerRoot() ?: automation.rootInActiveWindow)?.findVisible { it.isScrollable && it.actionList.any { action ->
                            action.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        } }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        SystemClock.sleep(50)
                    } while (SystemClock.uptimeMillis() < deadline)
                    return target()
                }
                fun openPicker() {
                    assertTrue(until { paletteButton() != null })
                    assertTrue(requireNotNull(paletteButton()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { textButton(custom) != null })
                    assertTrue(requireNotNull(textButton(custom)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val opened = until { pickerRoot() != null }
                    assertTrue(if (opened) "" else "Picker window not found:\n${windowDiagnostics()}", opened)
                    val found = until { swatch(topRight) != null }
                    assertTrue(if (found) "" else "Top-right actionable radio not found:\n${windowDiagnostics()}", found)
                }
                fun checked(label: String): Boolean = swatch(label)?.let { it.isChecked || it.isSelected } == true

                assertTrue(until { textButton(style) != null })
                assertTrue(requireNotNull(textButton(style)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                openPicker()

                val firstBounds = Rect().also(requireNotNull(swatch(first))::getBoundsInScreen)
                val rightBounds = Rect().also(requireNotNull(swatch(topRight))::getBoundsInScreen)
                val density = context.resources.displayMetrics.density
                assertTrue("The last column has a clipped touch target: $firstBounds vs $rightBounds",
                    abs(firstBounds.width() - rightBounds.width()) <= 2 * density)
                val expectedDiameter = min(38 * density, firstBounds.width() - 6 * density)
                assertTrue("The last circle must be fully visible without horizontal scrolling", until {
                    val image = automation.takeScreenshot() ?: return@until false
                    try {
                        val y = rightBounds.centerY()
                        if (y !in 0 until image.height) return@until false
                        var matching = 0
                        for (x in 0 until image.width) {
                            val pixel = image.getPixel(x, y)
                            if (abs(Color.red(pixel) - 0xC0) <= 5 && abs(Color.green(pixel) - 0x59) <= 5 &&
                                abs(Color.blue(pixel) - 0x00) <= 5) matching++
                        }
                        matching >= expectedDiameter * .85f
                    } finally {
                        image.recycle()
                    }
                })

                val lastChoice = reveal { swatch(last) }
                assertNotNull("The last swatch must be reachable", lastChoice)
                assertTrue(requireNotNull(lastChoice).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { checked(last) })
                assertEquals(LauncherPalette.SYSTEM, appearance.palette)
                assertEquals(originalSeed, appearance.customPaletteSeed)
                scenario.recreate()
                assertNotNull("The open picker should survive recreation", reveal { swatch(last) })
                assertTrue("The draft choice should survive recreation", until { checked(last) })
                assertTrue(requireNotNull(reveal { textButton(cancel) }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { pickerRoot() == null })
                assertEquals(LauncherPalette.SYSTEM, appearance.palette)
                assertEquals(originalSeed, appearance.customPaletteSeed)

                openPicker()
                assertNotNull(reveal { swatch(last) })
                assertFalse("Cancel must discard the draft", checked(last))
                assertTrue(requireNotNull(reveal { swatch(last) }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { checked(last) })
                assertTrue(requireNotNull(reveal { textButton(ok) }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { appearance.palette == LauncherPalette.CUSTOM && appearance.customPaletteSeed == chosenSeed })
                assertTrue(until { pickerRoot() == null })
                scenario.recreate()
                assertTrue(until {
                    paletteButton()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == custom } == true
                })
                scenario.onActivity { activity ->
                    val applied = activity.paletteColors(LauncherPalette.CUSTOM)
                    assertEquals(seedPalette(chosenSeed, false).primary, applied.light.primary)
                    assertEquals(seedPalette(chosenSeed, true).primary, applied.dark.primary)
                }
                openPicker()
                assertNotNull(reveal { swatch(last) })
                assertTrue("The saved swatch should be selected when reopened", until { checked(last) })
            }
        } finally {
            assertTrue(preferences.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit())
        }
    }

    private fun AccessibilityNodeInfo.clickableAncestor(): AccessibilityNodeInfo? =
        generateSequence(this) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.rootInActiveWindow?.findVisible(predicate)
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun windowDiagnostics(): String {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val result = StringBuilder()
        for (window in automation.windows.take(8)) {
            val bounds = Rect().also(window::getBoundsInScreen)
            result.append("window id=${window.id} active=${window.isActive} focused=${window.isFocused} bounds=$bounds\n")
            val root = window.root ?: continue
            if (root.packageName?.toString() != context.packageName) continue
            var count = 0
            fun collect(node: AccessibilityNodeInfo, depth: Int) {
                if (depth > 12 || count++ >= 100) return
                result.append("  ".repeat(depth))
                    .append("class=${node.className} text=${node.text?.toString()?.take(100)} ")
                    .append("desc=${node.contentDescription?.toString()?.take(100)} ")
                    .append("visible=${node.isVisibleToUser} clickable=${node.isClickable} ")
                    .append("checkable=${node.isCheckable} checked=${node.isChecked}\n")
                for (index in 0 until node.childCount) node.getChild(index)?.let { collect(it, depth + 1) }
            }
            collect(root, 0)
        }
        return result.toString()
    }
}
