package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerLabelPreferencesTest {
    @Test
    fun freshInstallUsesNovaLabelDefaults() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "drawer-fresh-labels-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = raw
        }
        try {
            val expected = DrawerLabelStyle(true, 100, LabelFont.CONDENSED, false, true)
            assertEquals(expected, DrawerPreferences(isolated) { false }.labelStyle)
            assertEquals(expected, DrawerPreferences(isolated) { true }.labelStyle)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun startupBeforeDrawerUsesTheResetFontOnlyOnFreshInstalls() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "drawer-startup-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = raw
        }
        fun start(upgraded: Boolean): LabelFont {
            WorkspacePreferences(raw).initializeGestureDefaults(upgraded)
            DockPreferences(raw) { upgraded }.initializeIconScaleLink()
            return DrawerPreferences(isolated) { upgraded }.labelStyle.font
        }
        try {
            val fresh = start(upgraded = false)
            assertEquals(LabelFont.CONDENSED, fresh)
            raw.edit().clear().apply()
            assertEquals(LabelFont.INTER_MEDIUM, start(upgraded = true))
            raw.edit().clear().putString(DrawerPreferences.LABEL_FONT, LabelFont.LIGHT.preferenceValue).apply()
            assertEquals(LabelFont.LIGHT, start(upgraded = false))
            assertTrue(WorkspacePreferences(raw).resetSettings())
            assertEquals(fresh, start(upgraded = true))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun preciseDrawerScaleAndIndependentValueSurviveLinkChanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "drawer-scale-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = raw
        }
        try {
            assertTrue(raw.edit().putInt(DrawerPreferences.ICON_SCALE_PERCENT, 125).commit())
            val drawer = DrawerPreferences(isolated) { false }
            assertEquals(125, drawer.iconScalePercent)
            assertTrue(drawer.followsHomeIconScale)
            assertEquals(125, DrawerPreferences(isolated) { false }.iconScalePercent)
            drawer.followsHomeIconScale = false
            assertEquals(125, drawer.iconScalePercent)
            drawer.iconScalePercent = 126
            drawer.followsHomeIconScale = true
            assertEquals(126, DrawerPreferences(isolated) { false }.iconScalePercent)
            drawer.followsHomeIconScale = false
            assertEquals(126, drawer.iconScalePercent)
            for (value in listOf(70, 200)) {
                drawer.iconScalePercent = value
                assertEquals(value, DrawerPreferences(isolated) { false }.iconScalePercent)
                assertEquals(value, raw.getInt(DrawerPreferences.ICON_SCALE_PERCENT, -1))
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun legacyVisibilityAndActualDrawerStyleAreSnapshottedIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "drawer-labels-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = raw
        }
        try {
            raw.edit()
                .putBoolean(AppearancePreferences.SHOW_APP_NAMES, false)
                .putString("drawer_layout_mode", "list")
                .putInt(WorkspacePreferences.LABEL_FONT_SCALE_PERCENT, 130)
                .putString(WorkspacePreferences.LABEL_FONT, LabelFont.LIGHT.preferenceValue)
                .putBoolean(WorkspacePreferences.LABEL_SHADOW, true)
                .putBoolean(WorkspacePreferences.LABEL_SINGLE_LINE, false)
                .commit()
            val drawer = DrawerPreferences(isolated) { false }
            assertEquals(DrawerLabelStyle(false, 100, LabelFont.INTER_REGULAR, false, true), drawer.labelStyle)
            assertTrue(raw.getBoolean(DrawerPreferences.LABELS_INITIALIZED, false))

            raw.edit().putBoolean(AppearancePreferences.SHOW_APP_NAMES, true).commit()
            assertFalse(drawer.labelStyle.visible)
            val changed = DrawerLabelStyle(true, 120, LabelFont.MEDIUM, true, false)
            drawer.labelStyle = changed
            assertEquals(changed, DrawerPreferences(isolated) { false }.labelStyle)
            val home = WorkspacePreferences(raw)
            assertEquals(130, home.labelFontScalePercent)
            assertEquals(LabelFont.LIGHT, home.labelFont)
            assertTrue(home.labelShadow)
            assertFalse(home.labelSingleLine)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun restoredAndPartiallyRestoredDrawerValuesAreNotOverwritten() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "drawer-restored-labels-${UUID.randomUUID()}"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = raw
        }
        try {
            raw.edit()
                .putBoolean(AppearancePreferences.SHOW_APP_NAMES, false)
                .putBoolean(DrawerPreferences.LABEL_VISIBLE, true)
                .putInt(DrawerPreferences.LABEL_FONT_SCALE_PERCENT, 120)
                .putString(DrawerPreferences.LABEL_FONT, LabelFont.LIGHT.preferenceValue)
                .putBoolean(DrawerPreferences.LABEL_SHADOW, true)
                .putBoolean(DrawerPreferences.LABEL_SINGLE_LINE, false)
                .commit()
            val expected = DrawerLabelStyle(true, 120, LabelFont.LIGHT, true, false)
            assertEquals(expected, DrawerPreferences(isolated) { false }.labelStyle)
            raw.edit().putBoolean(AppearancePreferences.SHOW_APP_NAMES, true).commit()
            assertEquals(expected, DrawerPreferences(isolated) { false }.labelStyle)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
