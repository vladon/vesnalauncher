package dev.vladon.vesna.launcher.settings

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DockPreferencesTest {
    @Test
    fun freshLinkIsReadOnlyUntilInitializedAndSurvivesAnUpdate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "dock-link-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val workspace = WorkspacePreferences(raw)
            workspace.iconScalePercent = 120
            val preferences = DockPreferences(raw) { false }
            val before = raw.all.toMap()
            assertTrue(preferences.followsHomeIconScale)
            assertEquals(120, preferences.effectiveIconScalePercent(workspace.iconScalePercent))
            assertEquals(before, raw.all)

            preferences.initializeIconScaleLink()
            val recreated = DockPreferences(raw) { true }
            assertTrue(recreated.followsHomeIconScale)
            assertEquals(120, recreated.effectiveIconScalePercent(workspace.iconScalePercent))
            recreated.followsHomeIconScale = false
            assertEquals(100, recreated.effectiveIconScalePercent(workspace.iconScalePercent))
            recreated.iconScalePercent = 80
            recreated.followsHomeIconScale = true
            workspace.iconScalePercent = 130
            assertEquals(130, recreated.effectiveIconScalePercent(workspace.iconScalePercent))
            assertEquals(80, recreated.iconScalePercent)
            recreated.followsHomeIconScale = false
            assertEquals(80, DockPreferences(raw) { true }.effectiveIconScalePercent(workspace.iconScalePercent))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun advancedPagingPreferencesDefaultAndPersistIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "dock-paging-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val preferences = DockPreferences(raw)
            assertFalse(preferences.infiniteScroll)
            assertFalse(preferences.displayAsOverlay)
            assertFalse(preferences.autoCloseAfterLaunch)
            assertFalse(preferences.rememberPosition)
            preferences.infiniteScroll = true
            preferences.displayAsOverlay = true
            preferences.autoCloseAfterLaunch = true
            preferences.rememberPosition = true
            preferences.rememberedPage = 3
            val recreated = DockPreferences(raw)
            assertTrue(recreated.infiniteScroll)
            assertTrue(recreated.displayAsOverlay)
            assertTrue(recreated.autoCloseAfterLaunch)
            assertTrue(recreated.rememberPosition)
            assertEquals(3, recreated.rememberedPage)
            recreated.rememberPosition = false
            assertEquals(0, recreated.rememberedPage)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun preciseDockValuesPersistAcrossHomeLinkChanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "dock-scale-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(raw.edit().putInt(DockPreferences.ICON_SCALE_PERCENT, 155).commit())
            val dock = DockPreferences(raw) { false }
            assertEquals(155, dock.iconScalePercent)
            dock.followsHomeIconScale = true
            assertEquals(125, dock.effectiveIconScalePercent(125))
            assertEquals(126, dock.effectiveIconScalePercent(126))
            assertEquals(155, DockPreferences(raw) { false }.iconScalePercent)
            dock.followsHomeIconScale = false
            assertEquals(155, dock.effectiveIconScalePercent(126))
            dock.iconScalePercent = 156
            assertEquals(156, DockPreferences(raw) { false }.iconScalePercent)
            dock.iconScalePercent = 70
            assertEquals(70, DockPreferences(raw) { false }.iconScalePercent)
            dock.iconScalePercent = 200
            assertEquals(200, DockPreferences(raw) { false }.iconScalePercent)
            dock.iconScalePercent = 250
            val recreated = DockPreferences(raw) { false }
            assertEquals(250, recreated.iconScalePercent)
            assertEquals(250, recreated.effectiveIconScalePercent(126))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun legacyAndRestoredIndependentSizesRemainIndependent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val names = mutableListOf<String>()
        fun isolated() = context.getSharedPreferences("dock-link-${UUID.randomUUID()}".also { names.add(it) }, Context.MODE_PRIVATE)
        try {
            val legacy = isolated()
            val upgraded = DockPreferences(legacy) { true }
            assertFalse(upgraded.followsHomeIconScale)
            assertTrue(legacy.all.isEmpty())
            upgraded.initializeIconScaleLink()
            assertEquals(100, DockPreferences(legacy) { false }.effectiveIconScalePercent(130))

            val restored = isolated()
            restored.edit().putInt(DockPreferences.ICON_SCALE_PERCENT, 110).commit()
            val restoredPreferences = DockPreferences(restored) { false }
            assertFalse(restoredPreferences.followsHomeIconScale)
            restoredPreferences.initializeIconScaleLink()
            assertEquals(110, restoredPreferences.effectiveIconScalePercent(130))
            restoredPreferences.followsHomeIconScale = true
            assertEquals(130, DockPreferences(restored) { true }.effectiveIconScalePercent(130))
            restoredPreferences.followsHomeIconScale = false
            assertEquals(110, DockPreferences(restored) { true }.effectiveIconScalePercent(130))
        } finally {
            names.forEach { context.deleteSharedPreferences(it) }
        }
    }

    @Test
    fun backgroundDefaultsAreReadOnlyAndIndependentSettingsPersist() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "dock-background-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            raw.edit()
                .putBoolean("dock_visible", false)
                .putInt("style_home_surface", 0xff112233.toInt())
                .putInt("style_home_search_surface", 0xff445566.toInt())
                .commit()
            val before = raw.all.toMap()
            val preferences = DockPreferences(raw) { true }
            assertEquals(DockBackgroundStyle(), preferences.backgroundStyle)
            assertEquals(DockBackgroundStyle(), DockPreferences(raw) { false }.backgroundStyle)
            assertEquals(before, raw.all)

            val style = DockBackgroundStyle(
                enabled = true,
                color = 0x80339955.toInt(),
                drawBehindNavigationBar = true,
                padding = true,
                topLeft = IconCorner(IconCornerType.CROP, 30),
                topRight = IconCorner(IconCornerType.SQUIRCLE, 75),
                bottomRight = IconCorner(IconCornerType.ROUND, 100),
                bottomLeft = IconCorner(IconCornerType.CROP, 0),
            )
            preferences.backgroundStyle = style
            val recreated = DockPreferences(raw) { true }
            assertEquals(style, recreated.backgroundStyle)
            assertFalse(raw.getBoolean("dock_visible", true))
            assertEquals(0xff112233.toInt(), raw.getInt("style_home_surface", 0))
            assertEquals(0xff445566.toInt(), raw.getInt("style_home_search_surface", 0))

            recreated.backgroundStyle = recreated.backgroundStyle.copy(enabled = false)
            assertEquals(style.copy(enabled = false), recreated.backgroundStyle)
            recreated.backgroundStyle = recreated.backgroundStyle.copy(enabled = true)
            assertEquals(style, recreated.backgroundStyle)
            recreated.backgroundStyle = recreated.backgroundStyle.copy(color = null)
            assertEquals(style.copy(color = null), recreated.backgroundStyle)
            assertFalse(raw.contains(DockPreferences.BACKGROUND_KEY_PREFIX + "color"))
            recreated.backgroundStyle = recreated.backgroundStyle.copy(color = 0)
            assertEquals(style.copy(color = 0), DockPreferences(raw) { true }.backgroundStyle)
            assertTrue(raw.contains(DockPreferences.BACKGROUND_KEY_PREFIX + "color"))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun dockPaddingDefaultsAndManualValuesPersistIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "dock-padding-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val preferences = DockPreferences(raw)
            val workspace = WorkspacePreferences(raw)
            val before = raw.all.toMap()
            assertEquals(DockPadding(true, WorkspacePadding.NONE, WorkspacePadding.MEDIUM), preferences.padding)
            assertEquals(before, raw.all)

            workspace.homePadding = WorkspacePadding.SMALL to WorkspacePadding.LARGE
            val background = DockBackgroundStyle(enabled = true, color = 0xff112233.toInt())
            preferences.backgroundStyle = background
            val manual = DockPadding(false, WorkspacePadding.LARGE, WorkspacePadding.SMALL)
            preferences.padding = manual

            val recreated = DockPreferences(raw)
            assertEquals(manual, recreated.padding)
            recreated.padding = recreated.padding.copy(horizontalAuto = true)
            assertEquals(manual.copy(horizontalAuto = true), recreated.padding)
            recreated.padding = recreated.padding.copy(horizontalAuto = false)
            assertEquals(manual, recreated.padding)
            assertEquals(WorkspacePadding.SMALL to WorkspacePadding.LARGE, workspace.homePadding)
            assertEquals(background, recreated.backgroundStyle)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun backgroundCornerValuesAreClampedAndUnknownTypesDefaultToRound() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "dock-background-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val preferences = DockPreferences(raw) { true }
            preferences.backgroundStyle = DockBackgroundStyle(
                topLeft = IconCorner(IconCornerType.CROP, -1),
                bottomRight = IconCorner(IconCornerType.CROP, 120),
            )
            raw.edit()
                .putString(DockPreferences.BACKGROUND_KEY_PREFIX + "top_right_type", "unknown")
                .putInt(DockPreferences.BACKGROUND_KEY_PREFIX + "top_right_percent", 72)
                .putInt(DockPreferences.BACKGROUND_KEY_PREFIX + "bottom_left_percent", -20)
                .commit()
            val style = DockPreferences(raw) { true }.backgroundStyle
            assertEquals(0, style.topLeft.percent)
            assertEquals(0, style.bottomLeft.percent)
            assertEquals(100, style.bottomRight.percent)
            assertEquals(IconCorner(IconCornerType.ROUND, 72), style.topRight)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
