package dev.vladon.vesna.launcher.settings

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.ui.HomeActivity
import dev.vladon.vesna.launcher.ui.dockBackgroundDefaultColor
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeScheduleRuntimeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val keys = listOf(
        AppearancePreferences.THEME_MODE, AppearancePreferences.THEME_SCHEDULE_DAY,
        AppearancePreferences.THEME_SCHEDULE_NIGHT, AppearancePreferences.PALETTE,
        AppearancePreferences.LOCATION_ENHANCEMENT,
    )
    private lateinit var saved: Map<String, *>

    @Before
    fun setUp() {
        saved = raw.all.filterKeys { it in keys }
        ThemeTimeSource.now = { LocalTime.of(5, 59) }
        AppearancePreferences(context).apply {
            palette = LauncherPalette.CUSTOM
            locationEnhancement = false
            themeSchedule = ThemeSchedule()
            themeMode = ThemeMode.SCHEDULE
        }
    }

    @After
    fun tearDown() {
        ThemeTimeSource.now = { LocalTime.now() }
        ThemeTimeSource.nowZoned = { java.time.ZonedDateTime.now() }
        raw.edit().apply {
            keys.forEach { remove(it) }
            saved.forEach { (key, value) ->
                when (value) {
                    is Int -> putInt(key, value)
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                }
            }
        }.commit()
    }

    @Test
    fun settingsTransitionsOnVisibleTickAndResumeWithoutChangingSystemClock() {
        verifyTransitions(SettingsActivity::class.java) { it.onThemeTimeChanged() }
    }

    @Test
    fun homeTransitionsOnVisibleTickAndResumeWithoutChangingSystemClock() {
        verifyTransitions(HomeActivity::class.java) { it.onThemeTimeChanged() }
    }

    @Test
    fun settingsAutoTransitionsOnVisibleTickAndResume() {
        verifyAutoTransitions(SettingsActivity::class.java) { it.onThemeTimeChanged() }
    }

    @Test
    fun homeAutoTransitionsOnVisibleTickAndResume() {
        verifyAutoTransitions(HomeActivity::class.java) { it.onThemeTimeChanged() }
    }

    private fun <T : Activity> verifyAutoTransitions(type: Class<T>, onTimeChanged: (T) -> Unit) {
        val zone = java.time.ZoneId.of("Europe/London")
        val times = AutoTheme.forDate(java.time.LocalDate.of(2024, 3, 20), zone)
        val sunrise = requireNotNull(times.sunrise)
        val sunset = requireNotNull(times.sunset)
        ThemeTimeSource.nowZoned = { sunrise.minusSeconds(60).atZone(zone) }
        AppearancePreferences(context).themeMode = ThemeMode.AUTO

        ActivityScenario.launch(type).use { scenario ->
            scenario.onActivity { assertAppearance(it, dark = true, mode = ThemeMode.AUTO) }
            ThemeTimeSource.nowZoned = { sunrise.atZone(zone) }
            scenario.onActivity { onTimeChanged(it) }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertAppearance(it, dark = false, mode = ThemeMode.AUTO)
                assertEquals(ThemeMode.AUTO, AppearancePreferences(it).themeMode)
            }

            scenario.moveToState(Lifecycle.State.CREATED)
            ThemeTimeSource.nowZoned = { sunset.atZone(zone) }
            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertAppearance(it, dark = true, mode = ThemeMode.AUTO)
                assertEquals(ThemeMode.AUTO, AppearancePreferences(it).themeMode)
            }
        }
    }

    private fun <T : Activity> verifyTransitions(type: Class<T>, onTimeChanged: (T) -> Unit) {
        ActivityScenario.launch(type).use { scenario ->
            lateinit var initial: T
            scenario.onActivity { initial = it; assertAppearance(it, dark = true) }
            scenario.onActivity { onTimeChanged(it); onTimeChanged(it) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertSame(initial, it) }

            ThemeTimeSource.now = { LocalTime.of(6, 0) }
            scenario.onActivity { onTimeChanged(it); onTimeChanged(it) }
            instrumentation.waitForIdleSync()
            lateinit var day: T
            scenario.onActivity {
                day = it
                assertNotSame(initial, it)
                assertAppearance(it, dark = false)
            }
            scenario.onActivity { onTimeChanged(it); onTimeChanged(it) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertSame(day, it) }

            scenario.onActivity { AppearancePreferences(it).themeSchedule = ThemeSchedule(5 * 60, 23 * 60) }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertSame(day, it)
                assertAppearance(it, dark = false)
            }

            scenario.onActivity { AppearancePreferences(it).themeSchedule = ThemeSchedule(12 * 60, 13 * 60) }
            instrumentation.waitForIdleSync()
            lateinit var preferenceNight: T
            scenario.onActivity {
                preferenceNight = it
                assertNotSame(day, it)
                assertAppearance(it, dark = true)
            }

            scenario.onActivity { AppearancePreferences(it).themeSchedule = ThemeSchedule() }
            instrumentation.waitForIdleSync()
            lateinit var dayAfterPreference: T
            scenario.onActivity {
                dayAfterPreference = it
                assertNotSame(preferenceNight, it)
                assertAppearance(it, dark = false)
            }

            scenario.moveToState(Lifecycle.State.CREATED)
            ThemeTimeSource.now = { LocalTime.of(22, 0) }
            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertNotSame(dayAfterPreference, it)
                assertAppearance(it, dark = true)
                assertEquals(ThemeMode.SCHEDULE, AppearancePreferences(it).themeMode)
            }
        }
    }

    private fun assertAppearance(activity: Activity, dark: Boolean, mode: ThemeMode = ThemeMode.SCHEDULE) {
        val actual = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        assertEquals(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO, actual)
        val palette = activity.paletteColors(LauncherPalette.CUSTOM).scheme(dark)
        assertEquals(palette.surface.toArgb(), activity.paletteScheme(LauncherPalette.CUSTOM).surface.toArgb())
        assertEquals(palette.surfaceContainerHigh.toArgb(),
            dockBackgroundDefaultColor(activity, mode, LauncherPalette.CUSTOM))
    }
}
