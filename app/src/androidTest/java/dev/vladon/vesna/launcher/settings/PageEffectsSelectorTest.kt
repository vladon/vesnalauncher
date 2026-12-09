package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class PageEffectsSelectorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val choices = listOf(
        PageTransition.NONE to R.string.page_effect_none,
        PageTransition.SIMPLE to R.string.page_effect_simple,
        PageTransition.CUBE to R.string.page_effect_cube,
        PageTransition.CARD_STACK to R.string.page_effect_card_stack,
        PageTransition.TABLET to R.string.page_effect_tablet,
        PageTransition.REVOLVING_DOOR to R.string.page_effect_revolving_door,
        PageTransition.FLIP to R.string.page_effect_flip,
        PageTransition.FLIP_VERTICAL to R.string.page_effect_flip_vertical,
        PageTransition.IN_AND_OUT to R.string.page_effect_in_and_out,
    )

    @Test
    fun everyChoiceIsOrderedDraftedAndPersistedOnlyOnOk() {
        val name = "page-effects-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored)
        val selection = mutableStateOf(preferences.pageTransition)
        val title = context.getString(R.string.settings_page_transition)
        val cancel = context.getString(R.string.settings_workspace_grid_cancel)
        val ok = context.getString(R.string.drawer_groups_ok)
        val labels = choices.map { context.getString(it.second) }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        VesnaTheme(dark = false) {
                            PageTransitionRow(selection.value) {
                                preferences.pageTransition = it
                                selection.value = it
                            }
                        }
                    }
                }
                assertTrue(until { clickable(title) != null })
                assertTrue(until {
                    find { it.text?.toString()?.contains(context.getString(R.string.settings_page_transition_detail)) == true } != null
                })
                assertTrue(radio(context.getString(R.string.page_effect_simple)) == null)

                click(title)
                assertTrue(until { clickable(cancel) != null })
                val seen = mutableListOf<String>()
                for (attempt in 0 until 30) {
                    choices.mapNotNull { (_, label) ->
                        val text = context.getString(label)
                        radio(text)?.let { text to bounds(it).top }
                    }.sortedBy { it.second }.forEach { (text, _) ->
                        if (text !in seen) seen.add(text)
                    }
                    val scroll = find { it.isScrollable }
                    if (scroll == null || !scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break
                    SystemClock.sleep(80)
                }
                assertEquals(labels, seen)
                click(cancel)
                assertTrue(until { clickable(cancel) == null && clickable(title) != null })

                for ((effect, label) in choices) {
                    val text = context.getString(label)
                    val before = stored.getString(WorkspacePreferences.PAGE_TRANSITION, null)
                    click(title)
                    val choice = requireNotNull(revealRadio(text))
                    assertTrue("Choice $text must be unselected", !choice.isChecked)
                    assertTrue("Unselected choice $text must be clickable", choice.isClickable)
                    assertTrue("Could not select $text", choice.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue("$text was not selected", until { radio(text)?.isChecked == true })
                    assertEquals("A draft must not write preferences", before, stored.getString(WorkspacePreferences.PAGE_TRANSITION, null))
                    click(ok)
                    assertTrue(until { preferences.pageTransition == effect && clickable(ok) == null })
                    assertEquals(effect.preferenceValue, stored.getString(WorkspacePreferences.PAGE_TRANSITION, null))

                    click(title)
                    assertTrue("Reopening must select $text", requireNotNull(revealRadio(text)).isChecked)
                    click(cancel)
                    assertTrue(until { clickable(cancel) == null && clickable(title) != null })
                }
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun smallViewportLargeTextAndRtlKeepChoicesAndKeyboardUsable() {
        val name = "page-effects-compact-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored)
        val selection = mutableStateOf(preferences.pageTransition)
        val title = context.getString(R.string.settings_page_transition)
        val last = context.getString(R.string.page_effect_in_and_out)
        val cancel = context.getString(R.string.settings_workspace_grid_cancel)
        val ok = context.getString(R.string.drawer_groups_ok)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        val density = LocalDensity.current
                        CompositionLocalProvider(
                            LocalDensity provides Density(density.density * 2f, 1.7f),
                            LocalLayoutDirection provides LayoutDirection.Rtl,
                        ) {
                            VesnaTheme(dark = false) {
                                Box(Modifier.width(260.dp).height(320.dp)) {
                                    PageTransitionRow(selection.value) {
                                        preferences.pageTransition = it
                                        selection.value = it
                                    }
                                }
                            }
                        }
                    }
                }
                click(title)
                assertTrue(until { clickable(cancel) != null })
                assertTrue(until { find { it.isScrollable } != null })
                val node = requireNotNull(revealRadio(last, densityMultiplier = 2f))
                val minimum = (48 * context.resources.displayMetrics.density * 2f).roundToInt() - 1
                assertTrue("The compact radio row needs a full touch target", bounds(node).width() >= minimum && bounds(node).height() >= minimum)
                assertTrue("The radio row must accept keyboard focus", node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                assertTrue("The radio row must be focused", until { radio(last)?.isFocused == true })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
                assertTrue("Enter must select the focused row", until { radio(last)?.isChecked == true })
                assertEquals(PageTransition.SIMPLE, preferences.pageTransition)
                click(ok)
                assertTrue(until { preferences.pageTransition == PageTransition.IN_AND_OUT })
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun persistedLegacyValuesMapToTheMatchingNewEffects() {
        val name = "page-effects-legacy-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val preferences = WorkspacePreferences(stored)
            assertEquals(PageTransition.SIMPLE, preferences.pageTransition)
            stored.edit().putString(WorkspacePreferences.PAGE_TRANSITION, "instant").commit()
            assertEquals(PageTransition.NONE, preferences.pageTransition)
            stored.edit().putString(WorkspacePreferences.PAGE_TRANSITION, "slide").commit()
            assertEquals(PageTransition.SIMPLE, preferences.pageTransition)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    private fun revealRadio(label: String, densityMultiplier: Float = 1f): AccessibilityNodeInfo? {
        val minimum = (48 * context.resources.displayMetrics.density * densityMultiplier).roundToInt() - 1
        repeat(40) {
            radio(label)?.takeIf { bounds(it).height() >= minimum }?.let { return it }
            find { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            SystemClock.sleep(80)
        }
        return null
    }

    private fun radio(label: String): AccessibilityNodeInfo? =
        find { it.text?.toString()?.lineSequence()?.any { line -> line == label } == true }
            ?.let { generateSequence(it) { node -> node.parent }.firstOrNull { node -> node.refresh() && node.isCheckable } }

    private fun clickable(label: String): AccessibilityNodeInfo? =
        find { it.text?.toString()?.lineSequence()?.any { line -> line == label } == true }
            ?.let { generateSequence(it) { node -> node.parent }.firstOrNull { node -> node.isClickable } }

    private fun click(label: String) {
        assertTrue("Missing $label", until { clickable(label) != null })
        assertTrue("Could not click $label", requireNotNull(clickable(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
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
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
