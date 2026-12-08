package dev.vladon.vesna.launcher.ui

import android.app.UiAutomation
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.workspace.FolderAction
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GesturePickerPresentationTest {
    @Test
    fun tabsSelectRealKeysAndKeepTheSelectedTabAfterRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val locale = context.resources.configuration.locales[0]
        val appsTab = context.getString(R.string.drawer_tab_apps).uppercase(locale)
        val shortcutsTab = context.getString(R.string.icon_swipe_tab_shortcuts).uppercase(locale)
        val actionsTab = context.getString(R.string.icon_swipe_tab_actions).uppercase(locale)
        val app = LauncherApp(AppKey("fixture.publisher", "fixture.publisher.Main"), "Fixture app")
        val shortcut = LauncherApp(app.key.copy(shortcutId = "published"), "Fixture shortcut")
        val selected = AtomicReference<AppKey?>()
        val selectedAction = AtomicReference<GestureAction?>()
        val dismissed = AtomicBoolean(false)
        val visible = mutableStateOf(true)
        val registry = mutableStateOf(SaveableStateRegistry(null) { true })
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    if (visible.value) CompositionLocalProvider(LocalSaveableStateRegistry provides registry.value) {
                        VesnaTheme(dark = false) {
                            var open by rememberSaveable { mutableStateOf(true) }
                            var showApps by rememberSaveable { mutableStateOf(false) }
                            var showShortcuts by rememberSaveable { mutableStateOf(false) }
                            if (open) IconSwipePickerDialog(
                                apps = listOf(app),
                                query = "",
                                onQueryChange = {},
                                onSelect = { selected.set(it) },
                                onDismiss = { dismissed.set(true); open = false },
                                showApps = showApps,
                                onShowAppsChange = { showApps = it },
                                titleRes = R.string.icon_swipe_up,
                                extraChoices = listOf(
                                    FolderAction.Global(GestureAction.EXPAND_QUICK_SETTINGS) to {},
                                    FolderAction.Global(GestureAction.EXPAND_NOTIFICATIONS) to {},
                                    FolderAction.Global(GestureAction.OPEN_DRAWER) to {
                                        selectedAction.set(GestureAction.OPEN_DRAWER)
                                    },
                                ),
                                shortcuts = listOf(shortcut),
                                shortcutParents = listOf(app),
                                showShortcuts = showShortcuts,
                                onShowShortcutsChange = { showShortcuts = it },
                                gestureMode = true,
                            )
                        }
                    }
                }
            }
            assertTrue(until { automation.node(context.getString(R.string.icon_swipe_up)) != null })
            val drawerLabel = context.getString(R.string.icon_swipe_action_drawer)
            val notificationsLabel = context.getString(R.string.settings_gesture_action_notifications)
            val quickSettingsLabel = context.getString(R.string.settings_gesture_action_quick_settings)
            assertTrue(until {
                automation.node(drawerLabel) != null &&
                    automation.node(notificationsLabel) != null &&
                    automation.node(quickSettingsLabel) != null
            })
            val drawerBounds = Rect().also { automation.node(drawerLabel)!!.getBoundsInScreen(it) }
            val notificationsBounds = Rect().also { automation.node(notificationsLabel)!!.getBoundsInScreen(it) }
            val quickSettingsBounds = Rect().also { automation.node(quickSettingsLabel)!!.getBoundsInScreen(it) }
            assertTrue(drawerBounds.top < notificationsBounds.top)
            assertTrue(notificationsBounds.top < quickSettingsBounds.top)
            assertTrue(click(automation, appsTab))
            assertTrue(until { automation.node("Fixture app") != null })
            assertFalse(automation.rootInActiveWindow?.findVisible { it.isEditable } != null)
            assertTrue(click(automation, "Fixture app"))
            assertEquals(app.key, selected.get())

            assertTrue(click(automation, shortcutsTab))
            assertTrue(until { automation.node("Fixture app") != null })
            assertTrue(click(automation, "Fixture app"))
            assertTrue(until { automation.node("Fixture shortcut") != null })
            scenario.onActivity {
                registry.value = SaveableStateRegistry(registry.value.performSave()) { true }
                visible.value = false
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { visible.value = true }
            assertTrue("The expanded shortcuts group should survive recreation", until { automation.node("Fixture shortcut") != null })
            assertTrue(click(automation, "Fixture shortcut"))
            assertEquals(shortcut.key, selected.get())

            assertTrue(click(automation, actionsTab))
            assertTrue(click(automation, context.getString(R.string.icon_swipe_action_drawer)))
            assertEquals(GestureAction.OPEN_DRAWER, selectedAction.get())
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { dismissed.get() })
            assertEquals(shortcut.key, selected.get())
        }
    }

    private fun UiAutomation.node(label: String): AccessibilityNodeInfo? = rootInActiveWindow?.findVisible {
        it.text?.toString() == label || it.contentDescription?.toString() == label
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun click(automation: UiAutomation, label: String): Boolean = until {
        val node = automation.node(label)
        val action = generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
        action?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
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
