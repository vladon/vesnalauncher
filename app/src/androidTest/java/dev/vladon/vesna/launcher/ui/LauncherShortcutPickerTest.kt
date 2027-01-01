package dev.vladon.vesna.launcher.ui

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.VesnaTheme
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherShortcutPickerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val alpha = LauncherApp(AppKey("fixture.alpha", "fixture.alpha.Main"), "Alpha")
    private val beta = LauncherApp(AppKey("fixture.beta", "fixture.beta.Main"), "Beta")
    private val catalogue = mutableStateOf(listOf(beta, alpha, beta))
    private val folder = context.getString(R.string.shortcut_picker_folder)
    private val individual = context.getString(R.string.shortcut_picker_individual)
    private val results = CopyOnWriteArrayList<Pair<List<AppKey>, Boolean>>()
    private val screens = CopyOnWriteArrayList<AppKey>()
    private val dismissed = AtomicBoolean()

    @Test fun revocationForgetsTheCheckAndFolderPreservesNewPickOrder() = withPicker {
        click(alpha.label)
        click(beta.label)
        await { control(folder)?.isEnabled == true && control(individual)?.isEnabled == true }
        instrumentation.runOnMainSync { catalogue.value = listOf(beta) }
        await { control(alpha.label) == null && control(beta.label)?.isChecked == true }
        instrumentation.runOnMainSync { catalogue.value = listOf(alpha, beta) }
        await { control(alpha.label)?.isChecked == false && control(beta.label)?.isChecked == true }
        assertTrue(results.isEmpty())
        click(alpha.label)
        click(folder)
        await { results.isNotEmpty() }
        assertEquals(listOf(listOf(beta.key, alpha.key) to true), results.toList())
        assertFalse(dismissed.get())
    }

    @Test fun togglingTheLastAppOffDisablesBothChoicesAndOneAppCanBeAddedAlone() = withPicker {
        click(beta.label)
        await { control(folder)?.isEnabled == true && control(individual)?.isEnabled == true }
        click(beta.label)
        await { control(folder)?.isEnabled == false && control(individual)?.isEnabled == false }
        click(alpha.label)
        click(individual)
        await { results.isNotEmpty() }
        assertEquals(listOf(listOf(alpha.key) to false), results.toList())
        assertFalse(dismissed.get())
    }

    @Test fun hiddenChecksSurviveSubstringSearchNoResultsAndClear() = withPicker(dark = false) {
        click(alpha.label)
        search("eT")
        await { control(alpha.label) == null && control(beta.label)?.isChecked == false }
        click(beta.label)
        search("nothing-here")
        val empty = context.getString(R.string.shortcut_picker_no_matches, "nothing-here")
        val count = context.getString(R.string.shortcut_picker_selected, 2)
        await {
            visible(empty) != null && visible(count) != null && control(beta.label) == null &&
                control(folder)?.isEnabled == true && control(individual)?.isEnabled == true
        }
        click(context.getString(R.string.drawer_clear_search))
        await { control(alpha.label)?.isChecked == true && control(beta.label)?.isChecked == true }
        click(individual)
        await { results.isNotEmpty() }
        assertEquals(listOf(listOf(alpha.key, beta.key) to false), results.toList())
    }

    @Test fun classSubstringAutoExpandsAndRecountsTheAppScreens() = withPicker(kind = LocalShortcut.ACTIVITY) {
        val name = SettingsActivity::class.java.name
        search(name.drop(2).dropLast(1).uppercase())
        val one = context.resources.getQuantityString(R.plurals.shortcut_picker_screens, 1, 1)
        await { visible(one) != null && control(name) != null }
        click(name)
        await { screens.isNotEmpty() }
        assertEquals(context.packageName, screens.single().packageName)
        assertEquals(name, screens.single().className)
        assertFalse(dismissed.get())
    }

    @Test fun largeRtlPickerKeepsBackAtTheStartAndTheAddButtonReachable() = withPicker(largeRtl = true) {
        val back = Rect()
        val title = Rect()
        await {
            val icon = control(context.getString(R.string.shortcut_picker_close)) ?: return@await false
            val heading = visible(context.getString(R.string.shortcut_picker_add_apps)) ?: return@await false
            icon.getBoundsInScreen(back)
            heading.getBoundsInScreen(title)
            back.centerX() > title.centerX()
        }
        click(alpha.label)
        click(individual)
        await { results.isNotEmpty() }
        assertEquals(listOf(listOf(alpha.key) to false), results.toList())
    }

    @Test fun backDiscardsCheckedApps() = withPicker {
        click(alpha.label)
        await { control(alpha.label)?.isChecked == true }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        await { dismissed.get() }
        assertTrue(results.isEmpty())
    }

    private fun withPicker(kind: LocalShortcut = LocalShortcut.APPS, dark: Boolean = true, largeRtl: Boolean = false, block: () -> Unit) {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides if (largeRtl) Density(density.density, 2f) else density,
                        LocalLayoutDirection provides if (largeRtl) LayoutDirection.Rtl else LocalLayoutDirection.current,
                    ) {
                        VesnaTheme(dark = dark) {
                            LauncherShortcutPicker(
                                kind, catalogue.value, packageRevision = 0L,
                                onAction = { _, _ -> error("Unexpected launcher action") },
                                onActivity = { screens.add(it) },
                                onApps = { keys, createFolder -> results.add(keys to createFolder) },
                                onDismiss = { dismissed.set(true) },
                            )
                        }
                    }
                }
            }
            await { control(context.getString(R.string.shortcut_picker_close)) != null }
            if (kind == LocalShortcut.APPS) await { control(folder)?.isEnabled == false && control(individual)?.isEnabled == false }
            block()
        }
    }

    private fun click(label: String) = await {
        control(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun search(query: String) {
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query) }
        val hint = context.getString(R.string.drawer_search_hint)
        await {
            val field = generateSequence(visible(hint)) { it.parent }.firstOrNull { it.isEditable }
            field?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) == true
        }
    }

    private fun control(label: String): AccessibilityNodeInfo? =
        generateSequence(visible(label)) { it.parent }.firstOrNull { it.isClickable || it.isCheckable }?.takeIf { it.refresh() }

    private fun visible(label: String): AccessibilityNodeInfo? = visible {
        it.text?.toString() == label || it.contentDescription?.toString() == label
    }

    private fun visible(matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && matches(node)) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { find(it) }?.let { return it }
            return null
        }
        if (Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Picker did not reach the expected accessibility state")
    }
}
