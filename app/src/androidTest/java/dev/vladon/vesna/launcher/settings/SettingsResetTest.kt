package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsResetTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "settings-reset-${UUID.randomUUID()}"
    private val prefs = base.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val context = object : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            check(name == "vesna_launcher")
            return prefs
        }
    }

    @After fun cleanUp() { base.deleteSharedPreferences(name) }

    @Test fun resetRestoresDefaultsOnUpgradeWithoutLosingPrivateOrLayoutState() {
        val workspace = WorkspacePreferences(prefs)
        val drawer = DrawerPreferences(context) { true }
        val search = LauncherSearchPreferences(context) { true }
        val hidden = setOf(AppKey("private.app", "private.app.Main", 10))
        drawer.hiddenApps = hidden
        drawer.grid = null
        drawer.tabBarPlacement = DrawerTabBarPlacement.BOTTOM
        drawer.foldersFirst = false
        search.foldersEnabled = true
        workspace.setGestureBinding(GestureId.SWIPE_DOWN, GestureAction.NONE)
        workspace.setGestureBinding(GestureId.PINCH_IN, GestureAction.OPEN_SETTINGS)
        prefs.edit().putBoolean("workspace_seeded", true).putLong("workspace_active_page", 12)
            .putLong("workspace_main_page", 13).putInt("dock_capacity", 7)
            .putBoolean("gesture_hint_shown", true).putString("other", "keep")
            .putBoolean("dock_visible", false).putBoolean("workspace_layout_locked", true)
            .putBoolean("notification_dots_enabled", true).putBoolean("badge_popup_content", true)
            .putInt("style_home_text", 123).putString("icon_pack", "custom.pack")
            .putString("theme_mode", ThemeMode.DARK.preferenceValue).apply()

        assertTrue(workspace.resetSettings())
        val after = prefs.all
        assertTrue(workspace.resetSettings())
        assertEquals(after, prefs.all)
        assertEquals(hidden, drawer.hiddenApps)
        assertEquals(12L, after["workspace_active_page"])
        assertEquals(13L, after["workspace_main_page"])
        assertEquals(7, after["dock_capacity"])
        assertEquals(true, after["workspace_seeded"])
        assertEquals(true, after["gesture_hint_shown"])
        assertEquals("keep", after["other"])
        assertEquals(DrawerGrid(), drawer.grid)
        assertEquals(DrawerLabelStyle(), drawer.labelStyle)
        assertEquals(DrawerTabBarPlacement.NONE, drawer.tabBarPlacement)
        assertTrue(drawer.foldersFirst)
        assertFalse(search.foldersEnabled)
        assertTrue(DockPreferences(prefs) { true }.followsHomeIconScale)
        assertTrue(DockPreferences(prefs).visible)
        assertEquals(ThemeMode.SYSTEM, AppearancePreferences(context).themeMode)
        assertEquals(AppearancePreferences.SYSTEM_ICON_PACK, AppearancePreferences(context).iconPack)
        assertFalse(drawer.notificationDots)
        assertFalse(prefs.contains("badge_popup_content"))
        assertFalse(prefs.contains("workspace_layout_locked"))
        assertFalse(prefs.contains("style_home_text"))
        assertEquals(GestureAction.EXPAND_NOTIFICATIONS, workspace.gestureBinding(GestureId.SWIPE_DOWN))
        assertEquals(GestureAction.DESKTOP_PREVIEWS, workspace.gestureBinding(GestureId.PINCH_IN))
    }

    @Test fun failedCommitRestoresOldSettingsAndRemovesNewPresets() {
        prefs.edit().putBoolean("dock_visible", false).putInt("workspace_icon_scale_percent", 95)
            .putString("gesture_home_button", GestureAction.OPEN_SEARCH.preferenceValue).apply()
        val before = prefs.all
        val failing = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor {
                val editor = prefs.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun commit(): Boolean { editor.apply(); return false }
                }
            }
        }
        assertFalse(WorkspacePreferences(failing).resetSettings())
        assertEquals(before, prefs.all)
    }
}
