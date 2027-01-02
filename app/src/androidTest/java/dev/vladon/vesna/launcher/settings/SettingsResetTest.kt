package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.notifications.NotificationBadges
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

    @After fun cleanUp() {
        base.deleteSharedPreferences(name)
        NotificationBadges.init(base)
    }

    @Test fun setupSurvivesRestartButNeverReopensAfterCompletionOrReset() {
        val home = WorkspacePreferences(prefs)
        home.initializeDefaults(upgradedInstall = false, installTime = 123L)
        val restarted = WorkspacePreferences(prefs)
        restarted.initializeDefaults(upgradedInstall = false, installTime = 123L)
        assertTrue(restarted.setupPending)
        restarted.finishSetup()
        assertFalse(home.setupPending)
        assertTrue(home.resetSettings())
        home.initializeDefaults(upgradedInstall = false, installTime = 123L)
        assertFalse(home.setupPending)
    }

    @Test fun interruptedSetupIsDiscardedOnUpdateOrRestoreToAnotherInstall() {
        val home = WorkspacePreferences(prefs)
        home.initializeDefaults(upgradedInstall = false, installTime = 123L)
        home.initializeDefaults(upgradedInstall = false, installTime = 456L)
        assertFalse(home.setupPending)
        prefs.edit().clear().apply()
        home.initializeDefaults(upgradedInstall = false, installTime = 123L)
        home.initializeDefaults(upgradedInstall = true, installTime = 123L)
        assertFalse(home.setupPending)
    }

    @Test fun setupDoesNotStartOnUpgradeOrWithExistingPreferences() {
        val home = WorkspacePreferences(prefs)
        home.initializeDefaults(upgradedInstall = true)
        assertFalse(home.setupPending)
        prefs.edit().clear().putBoolean("workspace_seeded", false).apply()
        home.initializeDefaults(upgradedInstall = false)
        assertFalse(home.setupPending)
    }

    @Test fun upgradeKeepsHomeAndDockGeometryAcrossRestartsUntilReset() {
        val home = WorkspacePreferences(prefs)
        val dock = DockPreferences(prefs) { true }
        prefs.edit().putBoolean("workspace_seeded", true).apply()
        home.initializeDefaults(upgradedInstall = true)
        dock.initializeIconScaleLink()
        val drawer = DrawerPreferences(context) { true }
        assertTrue(dock.showLabels)
        assertEquals(WorkspacePadding.MEDIUM to WorkspacePadding.LARGE, home.homePadding)
        assertEquals(110, home.iconScalePercent)
        assertFalse(dock.followsHomeIconScale)
        assertEquals(110, dock.effectiveIconScalePercent(home.iconScalePercent))
        assertTrue(drawer.followsHomeIconScale)
        assertEquals(110, drawer.iconScalePercent)

        dock.showLabels = false
        home.homePadding = WorkspacePadding.NONE to WorkspacePadding.SMALL
        home.iconScalePercent = 103
        WorkspacePreferences(prefs).initializeDefaults(upgradedInstall = true)
        assertFalse(dock.showLabels)
        assertEquals(WorkspacePadding.NONE to WorkspacePadding.SMALL, home.homePadding)
        assertEquals(103, home.iconScalePercent)
        assertEquals(110, dock.iconScalePercent)

        assertTrue(home.resetSettings())
        WorkspacePreferences(prefs).initializeDefaults(upgradedInstall = true)
        assertFalse(dock.showLabels)
        assertEquals(WorkspacePadding.NONE to WorkspacePadding.NONE, home.homePadding)
        assertEquals(125, home.iconScalePercent)
        assertEquals(125, dock.iconScalePercent)
        assertEquals(125, drawer.iconScalePercent)
        assertTrue(dock.followsHomeIconScale)
    }

    @Test fun upgradeConvertsIndependentArtworkSizesWithoutChangingLabelAndPaddingChoices() {
        val home = WorkspacePreferences(prefs)
        val dock = DockPreferences(prefs) { true }
        home.iconScalePercent = 120
        home.hideHomeAppNames = true
        dock.iconScalePercent = 80
        dock.showLabels = false
        home.homePadding = WorkspacePadding.NONE to WorkspacePadding.MEDIUM
        prefs.edit().putInt(DrawerPreferences.ICON_SCALE_PERCENT, 130)
            .putBoolean(DrawerPreferences.FOLLOWS_HOME_ICON_SCALE, false).apply()
        home.initializeDefaults(upgradedInstall = true)
        val drawer = DrawerPreferences(context) { true }
        assertEquals(132, home.iconScalePercent)
        assertEquals(88, dock.effectiveIconScalePercent(home.iconScalePercent))
        assertFalse(drawer.followsHomeIconScale)
        assertEquals(143, drawer.iconScalePercent)
        assertTrue(home.hideHomeAppNames)
        assertFalse(dock.showLabels)
        assertEquals(WorkspacePadding.NONE to WorkspacePadding.MEDIUM, home.homePadding)
    }

    @Test fun freshInstallKeepsItsOwnLayoutOnLaterUpdates() {
        val home = WorkspacePreferences(prefs)
        home.initializeDefaults(upgradedInstall = false)
        val dock = DockPreferences(prefs) { false }
        dock.initializeIconScaleLink()
        WorkspacePreferences(prefs).initializeDefaults(upgradedInstall = true)
        assertFalse(dock.showLabels)
        assertTrue(dock.followsHomeIconScale)
        assertEquals(WorkspacePadding.NONE to WorkspacePadding.NONE, home.homePadding)
        assertEquals(125, home.iconScalePercent)
        assertEquals(125, dock.iconScalePercent)
        assertEquals(125, DrawerPreferences(context) { true }.iconScalePercent)
        home.iconScalePercent = 95
        assertEquals(95, dock.effectiveIconScalePercent(home.iconScalePercent))
    }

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
        val appearance = AppearancePreferences(context)
        appearance.showUndoBar = false
        appearance.reduceMotion = true
        appearance.showHomeDragTargets = true
        appearance.homeTopShadow = true
        appearance.homeBottomShadow = true
        appearance.appLaunchAnimation = AppLaunchAnimation.FADE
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
        assertTrue(AppearancePreferences(context).showUndoBar)
        assertFalse(appearance.reduceMotion)
        assertFalse(appearance.showHomeDragTargets)
        assertFalse(appearance.homeTopShadow)
        assertFalse(appearance.homeBottomShadow)
        assertEquals(AppLaunchAnimation.SYSTEM, appearance.appLaunchAnimation)
        val after = prefs.all
        assertTrue(workspace.resetSettings())
        assertTrue(AppearancePreferences(context).showUndoBar)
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
        assertEquals(HomeOrientation.PORTRAIT, workspace.orientation)
        assertEquals(DarkStatusIcons.AUTO, AppearancePreferences(context).darkStatusIcons)
        assertEquals(LauncherPalette.SYSTEM, AppearancePreferences(context).palette)
        assertEquals(AppearancePreferences.SYSTEM_ICON_PACK, AppearancePreferences(context).iconPack)
        assertFalse(drawer.notificationDots)
        assertFalse(prefs.contains("badge_style"))
        assertFalse(prefs.contains("badge_popup_content"))
        assertFalse(prefs.contains("workspace_layout_locked"))
        assertFalse(prefs.contains("style_home_text"))
        assertEquals(GestureAction.EXPAND_NOTIFICATIONS, workspace.gestureBinding(GestureId.SWIPE_DOWN))
        assertEquals(GestureAction.DESKTOP_PREVIEWS, workspace.gestureBinding(GestureId.PINCH_IN))
    }

    @Test fun overlapPreferencesStartDisabledCanBeEnabledIndependentlyAndReset() {
        val preferences = WorkspacePreferences(prefs)
        assertFalse(preferences.widgetOverlapOnPlacement)
        assertFalse(preferences.widgetOverlapOnResize)

        preferences.widgetOverlapOnPlacement = true
        assertTrue(preferences.widgetOverlapOnPlacement)
        assertFalse(preferences.widgetOverlapOnResize)
        preferences.widgetOverlapOnResize = true
        assertTrue(preferences.widgetOverlapOnPlacement)
        assertTrue(preferences.widgetOverlapOnResize)

        assertTrue(preferences.resetSettings())
        assertFalse(preferences.widgetOverlapOnPlacement)
        assertFalse(preferences.widgetOverlapOnResize)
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
