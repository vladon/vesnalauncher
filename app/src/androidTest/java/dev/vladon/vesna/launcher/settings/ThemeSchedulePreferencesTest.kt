package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeSchedulePreferencesTest {
    @Test
    fun timesAndModePersistIndependentlyOfOtherAppearanceChoices() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "theme-schedule-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(nameForTest, mode)
            private val nameForTest = name
        }
        try {
            val prefs = AppearancePreferences(context)
            assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
            assertEquals(ThemeSchedule(360, 1320), prefs.themeSchedule)
            prefs.palette = LauncherPalette.CUSTOM
            prefs.customPaletteSeed = 0xFF2879B3.toInt()
            val styles = SurfaceStylePreferences(context)
            styles.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, 0xFFF4F0E8.toInt())
            styles.set(StyleSurface.HOME, StyleColorRole.SURFACE, 0xFF132835.toInt())
            prefs.themeSchedule = ThemeSchedule(75, 1410)
            prefs.themeMode = ThemeMode.SCHEDULE
            var reopened = AppearancePreferences(context)
            assertEquals(ThemeMode.SCHEDULE, reopened.themeMode)
            assertEquals(ThemeSchedule(75, 1410), reopened.themeSchedule)
            reopened.themeMode = ThemeMode.DARK
            reopened = AppearancePreferences(context)
            assertEquals(ThemeSchedule(75, 1410), reopened.themeSchedule)
            assertEquals(LauncherPalette.CUSTOM, reopened.palette)
            assertEquals(0xFF2879B3.toInt(), reopened.customPaletteSeed)
            val reopenedStyles = SurfaceStylePreferences(context)
            assertEquals(0xFFF4F0E8.toInt(), reopenedStyles.get(StyleSurface.SETTINGS).surface)
            assertEquals(0xFF132835.toInt(), reopenedStyles.get(StyleSurface.HOME).surface)
            reopened.themeMode = ThemeMode.SCHEDULE
            reopened = AppearancePreferences(context)
            assertEquals(ThemeMode.SCHEDULE, reopened.themeMode)
            assertEquals(ThemeSchedule(75, 1410), reopened.themeSchedule)
            reopened.themeMode = ThemeMode.AUTO
            reopened = AppearancePreferences(context)
            assertEquals(ThemeMode.AUTO, reopened.themeMode)
            assertEquals(ThemeSchedule(75, 1410), reopened.themeSchedule)
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
                .putString(AppearancePreferences.THEME_MODE, "unsupported-auto")
                .commit()
            reopened = AppearancePreferences(context)
            assertEquals(ThemeMode.SYSTEM, reopened.themeMode)
            assertEquals(ThemeSchedule(75, 1410), reopened.themeSchedule)
        } finally {
            base.deleteSharedPreferences(name)
        }
    }
}
