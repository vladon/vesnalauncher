package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.text.DateFormatSymbols
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeScheduleChooserTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation
    private val base = instrumentation.targetContext
    private val sunrise = R.string.settings_theme_schedule_sunrise
    private val sunset = R.string.settings_theme_schedule_sunset
    private val hour = R.string.settings_theme_schedule_hour
    private val minute = R.string.settings_theme_schedule_minute

    @Test
    fun styleDropdownEditsCancelAndReopen() = exerciseChooser(dropdown = true)

    @Test
    fun appearanceRadioSelectorEditsCancelAndReopen() = exerciseChooser(dropdown = false)

    @Test
    fun styleScheduleRowShowsSavedTimesAndEditsWithoutChangingModeOnCancel() {
        val file = "theme-chooser-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(file, mode)
        }
        val preferences = AppearancePreferences(context)
        val reversed = ThemeSchedule(22 * 60, 6 * 60)
        val equal = ThemeSchedule(8 * 60 + 30, 8 * 60 + 30)
        preferences.themeMode = ThemeMode.SCHEDULE
        preferences.themeSchedule = reversed
        val selected = mutableStateOf(ThemeMode.SCHEDULE)
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides context) {
                            VesnaTheme(dark = false) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                    ThemeModeChooser(selected.value, {
                                        preferences.themeMode = it
                                        selected.value = it
                                    }, dropdown = true)
                                }
                            }
                        }
                    }
                }
                fun summary(dayMinutes: Int, nightMinutes: Int): String {
                    val formatter = DateFormat.getTimeFormat(context).apply {
                        timeZone = java.util.TimeZone.getTimeZone("UTC")
                    }
                    return context.getString(
                        R.string.settings_theme_schedule_summary,
                        formatter.format(java.util.Date(dayMinutes * 60_000L)),
                        formatter.format(java.util.Date(nightMinutes * 60_000L)),
                    )
                }
                fun summaryNode(expected: String): AccessibilityNodeInfo? = find {
                    it.text?.toString()?.contains(expected) == true ||
                        it.contentDescription?.toString()?.contains(expected) == true
                }
                fun openRow(expected: String) {
                    val node = reveal { summaryNode(expected) }
                        ?: throw AssertionError("Missing schedule summary $expected:\n${windowDiagnostics()}")
                    val row = generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                        ?: throw AssertionError("Missing clickable schedule row:\n${windowDiagnostics()}")
                    assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    awaitInlineControls()
                }
                fun editEqualTimes() {
                    editTime(sunrise, "08", "30")
                    editTime(sunset, "08", "30")
                    if (!DateFormat.is24HourFormat(context)) {
                        selectPeriod(sunrise, pm = false)
                        selectPeriod(sunset, pm = false)
                    }
                }
                val reversedSummary = summary(22 * 60, 6 * 60)
                val equalSummary = summary(8 * 60 + 30, 8 * 60 + 30)
                assertNotNull(reveal { summaryNode(reversedSummary) })
                openRow(reversedSummary)
                val is24Hour = DateFormat.is24HourFormat(context)
                assertTrue(until { fieldNumber(sunrise, hour) == if (is24Hour) 22 else 10 })
                assertTrue(until { fieldNumber(sunset, hour) == 6 })
                if (!is24Hour) {
                    assertTrue(until { periodSelected(sunrise, pm = true) })
                    assertTrue(until { periodSelected(sunset, pm = false) })
                }
                editEqualTimes()
                click(context.getString(R.string.drawer_groups_cancel))
                assertEquals(ThemeMode.SCHEDULE, AppearancePreferences(context).themeMode)
                assertEquals(reversed, AppearancePreferences(context).themeSchedule)
                assertNotNull(reveal { summaryNode(reversedSummary) })

                openRow(reversedSummary)
                editEqualTimes()
                click(context.getString(R.string.drawer_groups_ok))
                assertTrue(until { AppearancePreferences(context).themeSchedule == equal })
                assertEquals(ThemeMode.SCHEDULE, AppearancePreferences(context).themeMode)
                assertTrue(until { summaryNode(equalSummary) != null })
                openRow(equalSummary)
                assertTrue(until { fieldNumber(sunrise, hour) == 8 && fieldNumber(sunrise, minute) == 30 })
                assertTrue(until { fieldNumber(sunset, hour) == 8 && fieldNumber(sunset, minute) == 30 })
                if (!is24Hour) {
                    assertTrue(until { periodSelected(sunrise, pm = false) })
                    assertTrue(until { periodSelected(sunset, pm = false) })
                }
                click(context.getString(R.string.drawer_groups_cancel))
                click(context.getString(R.string.settings_style_mode))
                click(context.getString(R.string.settings_theme_light))
                assertTrue(until { AppearancePreferences(context).themeMode == ThemeMode.LIGHT })
                assertTrue(until { summaryNode(equalSummary) == null })
                assertEquals(equal, AppearancePreferences(context).themeSchedule)
            }
        } finally {
            try {
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            } finally {
                base.deleteSharedPreferences(file)
            }
        }
    }

    @Test
    fun scheduleDialogKeepsEditedTimeAndLocalizedSemanticsAcrossLocaleChanges() {
        val englishConfiguration = Configuration(base.resources.configuration).apply { setLocale(Locale.US) }
        val russianConfiguration = Configuration(base.resources.configuration).apply { setLocale(Locale("ru")) }
        val english = base.createConfigurationContext(englishConfiguration)
        val russian = base.createConfigurationContext(russianConfiguration)
        val useRussian = mutableStateOf(false)
        val confirmed = AtomicReference<ThemeSchedule?>(null)
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(
                            LocalContext provides if (useRussian.value) russian else english,
                            LocalConfiguration provides if (useRussian.value) russianConfiguration else englishConfiguration,
                        ) {
                            VesnaTheme(dark = false) {
                                ThemeScheduleDialog(
                                    initial = ThemeSchedule(13 * 60 + 5, 23 * 60 + 45),
                                    onDismiss = {},
                                    onConfirm = { confirmed.set(it) },
                                )
                            }
                        }
                    }
                }
                fun localizedField(context: Context, unit: Int): AccessibilityNodeInfo? {
                    val label = context.getString(
                        R.string.settings_theme_schedule_field,
                        context.getString(sunrise),
                        context.getString(unit),
                    )
                    return find { it.isEditable && it.contentDescription?.toString() == label }
                }
                val minutes = requireNotNull(reveal { localizedField(english, minute) })
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "17") }
                assertTrue(minutes.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
                assertTrue(until { localizedField(english, minute)?.text?.toString() == "17" })

                scenario.onActivity { useRussian.value = true }
                val expectedHour = if (DateFormat.is24HourFormat(russian)) "13" else "1"
                assertTrue(until {
                    localizedField(russian, hour)?.text?.toString() == expectedHour &&
                        localizedField(russian, minute)?.text?.toString() == "17"
                })
                click(russian.getString(R.string.drawer_groups_ok))
                assertTrue(until { confirmed.get() == ThemeSchedule(13 * 60 + 17, 23 * 60 + 45) })
            }
        } finally {
            serviceInfo.flags = originalFlags
            automation.serviceInfo = serviceInfo
        }
    }

    @Test
    fun styleScheduleSummaryUsesConfiguredLocaleAndPlatformTimeFormat() {
        val file = "theme-chooser-${UUID.randomUUID()}"
        val configuration = android.content.res.Configuration(base.resources.configuration).apply { setLocale(Locale("ru")) }
        val localized = base.createConfigurationContext(configuration)
        val context = object : ContextWrapper(localized) {
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(file, mode)
        }
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            AppearancePreferences(context).themeSchedule = ThemeSchedule(13 * 60 + 5, 23 * 60 + 45)
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(
                            LocalContext provides context,
                            androidx.compose.ui.platform.LocalConfiguration provides configuration,
                        ) {
                            VesnaTheme(dark = false) {
                                ThemeModeChooser(ThemeMode.SCHEDULE, {}, dropdown = true)
                            }
                        }
                    }
                }
                val formatter = DateFormat.getTimeFormat(context).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                val expected = context.getString(
                    R.string.settings_theme_schedule_summary,
                    formatter.format(java.util.Date(13 * 3_600_000L + 5 * 60_000L)),
                    formatter.format(java.util.Date(23 * 3_600_000L + 45 * 60_000L)),
                )
                assertTrue(expected.contains("День:"))
                assertTrue(expected.contains("Ночь:"))
                assertTrue(until {
                    find {
                        it.text?.toString()?.contains(expected) == true ||
                            it.contentDescription?.toString()?.contains(expected) == true
                    } != null
                })
            }
        } finally {
            try {
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            } finally {
                base.deleteSharedPreferences(file)
            }
        }
    }

    private fun exerciseChooser(dropdown: Boolean) {
        val file = "theme-chooser-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String?, mode: Int) = base.getSharedPreferences(file, mode)
        }
        val preferences = AppearancePreferences(context)
        val selected = mutableStateOf(ThemeMode.SYSTEM)
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        val originalNow = ThemeTimeSource.nowZoned
        try {
            ThemeTimeSource.nowZoned = { java.time.ZonedDateTime.of(2024, 3, 20, 12, 0, 0, 0, java.time.ZoneId.of("Europe/London")) }
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides context) {
                            VesnaTheme(dark = false) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                    ThemeModeChooser(selected.value, {
                                        preferences.themeMode = it
                                        selected.value = it
                                    }, dropdown)
                                }
                            }
                        }
                    }
                }
                fun openOptions() {
                    if (dropdown) click(context.getString(R.string.settings_style_mode))
                }
                fun openSchedule() {
                    openOptions()
                    click(context.getString(R.string.settings_theme_schedule))
                    awaitInlineControls()
                }
                openOptions()
                val autoLabel = context.getString(R.string.settings_theme_auto)
                val auto = reveal { find { it.text?.toString() == autoLabel || it.contentDescription?.toString() == autoLabel } }
                    ?: throw AssertionError("Missing Auto option:\n${windowDiagnostics()}")
                val autoOption = generateSequence(auto) { it.parent }.firstOrNull { it.isClickable }
                assertNotNull(autoOption)
                assertTrue(requireNotNull(autoOption).isEnabled)
                click(autoLabel)
                assertTrue(until { AppearancePreferences(context).themeMode == ThemeMode.AUTO })
                val estimated = context.getString(R.string.settings_theme_auto_estimated)
                reveal { find { it.text?.toString()?.contains(estimated) == true || it.contentDescription?.toString()?.contains(estimated) == true } }
                    ?: throw AssertionError("Missing Auto estimate:\n${windowDiagnostics()}")
                val timeZone = ThemeTimeSource.nowZoned().zone.id
                reveal { find { it.text?.toString()?.contains(timeZone) == true || it.contentDescription?.toString()?.contains(timeZone) == true } }
                    ?: throw AssertionError("Missing Auto timezone $timeZone:\n${windowDiagnostics()}")
                if (!dropdown) {
                    val selectedAuto = reveal { find { it.isCheckable && (it.text?.toString()?.contains(autoLabel) == true || it.contentDescription?.toString()?.contains(autoLabel) == true) && (it.isChecked || it.isSelected) } }
                        ?: throw AssertionError("Missing selected Auto radio:\n${windowDiagnostics()}")
                    assertTrue(selectedAuto.isEnabled)
                    assertTrue(selectedAuto.isChecked || selectedAuto.isSelected)
                    assertTrue(selectedAuto.isClickable)
                    assertTrue(selectedAuto.contentDescription?.toString()?.contains(autoLabel) == true)
                    assertTrue(selectedAuto.contentDescription?.toString()?.contains(timeZone) == true)
                    assertTrue(selectedAuto.contentDescription?.toString()?.contains(estimated) == true)
                    val times = AutoTheme.forTime(ThemeTimeSource.nowZoned())
                    val formatter = DateFormat.getTimeFormat(context).apply {
                        this.timeZone = java.util.TimeZone.getTimeZone(times.zone)
                    }
                    val expectedSummary = context.getString(
                        R.string.settings_theme_auto_summary,
                        times.zone.id,
                        formatter.format(java.util.Date.from(requireNotNull(times.sunrise))),
                        formatter.format(java.util.Date.from(requireNotNull(times.sunset))),
                    )
                    assertTrue(selectedAuto.contentDescription?.toString()?.contains(expectedSummary) == true)
                    assertTrue(selectedAuto.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                }
                openOptions()
                click(context.getString(if (dropdown) R.string.settings_style_follow_system else R.string.settings_theme_system))
                assertTrue(until { AppearancePreferences(context).themeMode == ThemeMode.SYSTEM })
                openOptions()
                click(context.getString(R.string.settings_theme_schedule))
                awaitInlineControls()
                typeField(sunrise, hour, "07")
                typeField(sunrise, minute, "15")
                assertEquals(ThemeSchedule(), AppearancePreferences(context).themeSchedule)
                assertEquals(ThemeMode.SYSTEM, AppearancePreferences(context).themeMode)
                click(context.getString(R.string.drawer_groups_cancel))
                assertEquals(ThemeSchedule(), AppearancePreferences(context).themeSchedule)
                assertEquals(ThemeMode.SYSTEM, AppearancePreferences(context).themeMode)

                openSchedule()
                editTime(sunrise, "08", "30")
                assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                if (!until { field(sunrise, hour) == null }) {
                    assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                }
                assertTrue(until { field(sunrise, hour) == null })
                assertEquals(ThemeSchedule(), AppearancePreferences(context).themeSchedule)
                assertEquals(ThemeMode.SYSTEM, AppearancePreferences(context).themeMode)

                openSchedule()
                editTime(sunrise, "07", "15")
                editTime(sunset, if (DateFormat.is24HourFormat(context)) "21" else "09", "45")
                setField(sunrise, hour, "99")
                val ok = context.getString(R.string.drawer_groups_ok)
                assertValidationError(sunrise, hour, context.getString(R.string.settings_theme_schedule_invalid_hour, if (DateFormat.is24HourFormat(context)) 0 else 1, if (DateFormat.is24HourFormat(context)) 23 else 12))
                assertTrue(until { button(ok)?.isEnabled == false })
                assertEquals(ThemeSchedule(), AppearancePreferences(context).themeSchedule)
                setField(sunrise, hour, "07")
                assertValidationCleared(sunrise, hour)
                setField(sunset, minute, "60")
                assertValidationError(sunset, minute, context.getString(R.string.settings_theme_schedule_invalid_minute))
                assertTrue(until { button(ok)?.isEnabled == false })
                assertEquals(ThemeSchedule(), AppearancePreferences(context).themeSchedule)
                setField(sunset, minute, "45")
                assertValidationCleared(sunset, minute)
                assertTrue(until { button(ok)?.isEnabled == true })

                step(sunrise, minute, increase = true)
                assertTrue(until { fieldNumber(sunrise, minute) == 16 })
                step(sunrise, minute, increase = false)
                assertTrue(until { fieldNumber(sunrise, minute) == 15 })

                val is24Hour = DateFormat.is24HourFormat(context)
                editTime(sunrise, if (is24Hour) "23" else "11", "59")
                if (!is24Hour) selectPeriod(sunrise, pm = true)
                step(sunrise, minute, increase = true)
                assertTrue(until { fieldNumber(sunrise, minute) == 0 && fieldNumber(sunrise, hour) == (if (is24Hour) 0 else 12) })
                if (!is24Hour) assertTrue(until { periodSelected(sunrise, pm = false) })
                step(sunrise, minute, increase = false)
                assertTrue(until { fieldNumber(sunrise, minute) == 59 && fieldNumber(sunrise, hour) == (if (is24Hour) 23 else 11) })
                if (!is24Hour) assertTrue(until { periodSelected(sunrise, pm = true) })
                editTime(sunrise, "07", "15")
                if (!is24Hour) selectPeriod(sunrise, pm = false)

                step(sunset, hour, increase = true)
                assertTrue(until { fieldNumber(sunset, hour) == (if (DateFormat.is24HourFormat(context)) 22 else 10) })
                step(sunset, hour, increase = false)
                assertTrue(until { fieldNumber(sunset, hour) == (if (DateFormat.is24HourFormat(context)) 21 else 9) })
                if (!DateFormat.is24HourFormat(context)) {
                    selectPeriod(sunrise, pm = true)
                    selectPeriod(sunrise, pm = false)
                    selectPeriod(sunset, pm = false)
                    selectPeriod(sunset, pm = true)
                }
                assertEquals(ThemeSchedule(), AppearancePreferences(context).themeSchedule)
                click(ok)
                assertTrue(until { AppearancePreferences(context).themeMode == ThemeMode.SCHEDULE })
                assertEquals(ThemeSchedule(7 * 60 + 15, 21 * 60 + 45), AppearancePreferences(context).themeSchedule)
                if (!dropdown) {
                    val schedule = reveal { find { it.contentDescription?.toString() == context.getString(R.string.settings_theme_schedule) && it.isCheckable } }
                        ?: throw AssertionError("Missing selected Schedule radio:\n${windowDiagnostics()}")
                    assertTrue(schedule.isEnabled)
                    assertTrue(schedule.isChecked || schedule.isSelected)
                    assertTrue(schedule.isClickable)
                    assertTrue(schedule.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                }

                openSchedule()
                reveal { field(sunrise, hour) }
                assertTrue(until { fieldNumber(sunrise, hour) == 7 && fieldNumber(sunrise, minute) == 15 })
                reveal { field(sunset, hour) }
                assertTrue(until { fieldNumber(sunset, hour) == (if (DateFormat.is24HourFormat(context)) 21 else 9) })
                assertTrue(until { fieldNumber(sunset, minute) == 45 })
                editTime(sunrise, "08", "30")
                click(context.getString(R.string.drawer_groups_cancel))
                assertEquals(ThemeSchedule(7 * 60 + 15, 21 * 60 + 45), AppearancePreferences(context).themeSchedule)
                assertEquals(ThemeMode.SCHEDULE, AppearancePreferences(context).themeMode)
                if (!dropdown) {
                    val schedule = reveal { find { it.contentDescription?.toString() == context.getString(R.string.settings_theme_schedule) && it.isCheckable && (it.isChecked || it.isSelected) } }
                        ?: throw AssertionError("Missing selected Schedule radio:\n${windowDiagnostics()}")
                    tap(schedule)
                    awaitInlineControls()
                    click(context.getString(R.string.drawer_groups_cancel))
                    assertEquals(ThemeMode.SCHEDULE, AppearancePreferences(context).themeMode)
                    assertEquals(ThemeSchedule(7 * 60 + 15, 21 * 60 + 45), AppearancePreferences(context).themeSchedule)
                }
                openOptions()
                click(context.getString(R.string.settings_theme_light))
                assertEquals(ThemeMode.LIGHT, AppearancePreferences(context).themeMode)
                assertEquals(ThemeSchedule(7 * 60 + 15, 21 * 60 + 45), AppearancePreferences(context).themeSchedule)
                openSchedule()
                click(ok)
                assertEquals(ThemeMode.SCHEDULE, AppearancePreferences(context).themeMode)
                assertEquals(ThemeSchedule(7 * 60 + 15, 21 * 60 + 45), AppearancePreferences(context).themeSchedule)
            }
        } finally {
            ThemeTimeSource.nowZoned = originalNow
            try {
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            } finally {
                base.deleteSharedPreferences(file)
            }
        }
    }

    @Test
    fun locationEnhancementRequestsOnlyOnExplicitToggle() {
        val raw = base.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(AppearancePreferences.THEME_MODE, AppearancePreferences.LOCATION_ENHANCEMENT)
        val saved = raw.all.filterKeys { it in keys }
        val originalNow = ThemeTimeSource.nowZoned
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        val fake = FakeAutoLocationProvider()
        val requests = java.util.concurrent.atomic.AtomicInteger()
        try {
            AutoThemeLocation.installForTest(AutoLocationController(fake) { 10_000_000L })
            ThemeTimeSource.nowZoned = {
                java.time.ZonedDateTime.of(2024, 3, 20, 12, 0, 0, 0, java.time.ZoneId.of("Europe/London"))
            }
            assertTrue(raw.edit().putString(AppearancePreferences.THEME_MODE, ThemeMode.SYSTEM.preferenceValue)
                .putBoolean(AppearancePreferences.LOCATION_ENHANCEMENT, false).commit())
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                click(base.getString(R.string.settings_tab_style))
                click(base.getString(R.string.settings_style_mode))
                click(base.getString(R.string.settings_theme_auto))
                instrumentation.waitForIdleSync()
                scenario.onActivity { it.requestAutoLocationPermission = { requests.incrementAndGet(); Unit } }
                assertEquals(0, requests.get())
                val label = base.getString(R.string.settings_theme_location)
                val initial = reveal { clickable(label) } ?: throw AssertionError("Missing location switch")
                assertTrue(initial.isCheckable)
                assertFalse(initial.isChecked)
                click(label)
                assertTrue(until { requests.get() == 1 && AppearancePreferences(base).locationEnhancement })
                assertNotNull(reveal { find { it.text?.toString() == base.getString(R.string.settings_theme_location_permission) } })

                click(label)
                assertTrue(until { !AppearancePreferences(base).locationEnhancement })
                assertEquals(1, requests.get())
                click(label)
                assertTrue(until { requests.get() == 2 && AppearancePreferences(base).locationEnhancement })
                click(label)
                assertTrue(until { !AppearancePreferences(base).locationEnhancement })

                scenario.onActivity {
                    fake.permitted = true
                    fake.last = AutoLocationFix(51.5, -0.1, 9_999_000L)
                }
                click(label)
                assertTrue(until { AppearancePreferences(base).locationEnhancement })
                assertEquals(2, requests.get())
                assertNotNull(reveal { find { it.text?.toString() == base.getString(R.string.settings_theme_location_active) } })
                assertNotNull(reveal { find { it.text?.toString()?.contains(base.getString(R.string.settings_theme_auto_location)) == true } })

                scenario.onActivity { fake.locationEnabled = false; fake.change() }
                assertNotNull(reveal { find { it.text?.toString() == base.getString(R.string.settings_theme_location_disabled) } })
                assertNotNull(reveal { find { it.text?.toString()?.contains(base.getString(R.string.settings_theme_auto_estimated)) == true } })
                click(label)
                assertTrue(until { !AppearancePreferences(base).locationEnhancement })
                assertFalse(fake.watching)
            }
        } finally {
            AutoThemeLocation.installForTest(null)
            ThemeTimeSource.nowZoned = originalNow
            serviceInfo.flags = originalFlags
            automation.serviceInfo = serviceInfo
            assertTrue(raw.edit().apply {
                keys.forEach { remove(it) }
                saved.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                    }
                }
            }.commit())
        }
    }

    @Test
    fun autoSummaryHasVisibleContrastOnBothChooserSurfaces() {
        val originalNow = ThemeTimeSource.nowZoned
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            ThemeTimeSource.nowZoned = {
                java.time.ZonedDateTime.of(2024, 3, 20, 12, 0, 0, 0, java.time.ZoneId.of("Europe/London"))
            }
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                val cases = listOf(
                    false to SurfaceStyle(),
                    true to SurfaceStyle(),
                    false to SurfaceStyle(surface = 0xFF10192B.toInt(), text = 0xFFFFE0AB.toInt()),
                    true to SurfaceStyle(surface = 0xFFFFF0DD.toInt(), text = 0xFF32161A.toInt()),
                )
                val estimated = base.getString(R.string.settings_theme_auto_estimated)
                for ((dark, style) in cases) {
                    val scheme = settingsBaseColors(dark, LauncherPalette.VESNA).withSettingsStyle(style)
                    for (dropdown in listOf(true, false)) {
                        scenario.onActivity { activity ->
                            activity.setContent {
                                VesnaTheme(dark = dark, colorScheme = scheme) {
                                    Column(Modifier.fillMaxSize().background(scheme.surface).verticalScroll(rememberScrollState())) {
                                        ThemeModeChooser(ThemeMode.AUTO, {}, dropdown)
                                    }
                                }
                            }
                        }
                        instrumentation.waitForIdleSync()
                        val node = reveal {
                            find {
                                if (dropdown) {
                                    it.text?.toString()?.contains(estimated) == true
                                } else {
                                    it.isCheckable && (it.isChecked || it.isSelected) &&
                                        it.contentDescription?.toString()?.contains(estimated) == true
                                }
                            }
                        } ?: throw AssertionError("Missing Auto summary, dropdown=$dropdown:\n${windowDiagnostics()}")
                        val bounds = Rect().also(node::getBoundsInScreen)
                        val sample = Rect(bounds)
                        if (!dropdown) {
                            // The radio node also contains the heading and icon; sample its lower text area.
                            sample.left += (64 * base.resources.displayMetrics.density).roundToInt()
                            sample.top += bounds.height() / 2
                            sample.bottom -= (4 * base.resources.displayMetrics.density).roundToInt()
                        }
                        assertFalse("Empty summary sample: $sample", sample.isEmpty)
                        val background = scheme.surface.toArgb()
                        val foreground = scheme.onSurface.toArgb()
                        val pixels = IntArray(sample.width() * sample.height())
                        var observedBackground: Int? = null
                        var readablePixels = 0
                        fun nearForeground(pixel: Int): Boolean =
                            kotlin.math.abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(foreground)) <= 32 &&
                                kotlin.math.abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(foreground)) <= 32 &&
                                kotlin.math.abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(foreground)) <= 32
                        // Accessibility can update before the new composition has been drawn.
                        val visible = until {
                            val screenshot = automation.takeScreenshot() ?: return@until false
                            try {
                                val clipped = Rect(sample)
                                if (!clipped.intersect(0, 0, screenshot.width, screenshot.height)) return@until false
                                val actualBackground = screenshot.getPixel(0, clipped.centerY())
                                observedBackground = actualBackground
                                readablePixels = 0
                                if (ColorUtils.calculateContrast(actualBackground, background) > 1.1) return@until false
                                screenshot.getPixels(
                                    pixels, 0, clipped.width(), clipped.left, clipped.top, clipped.width(), clipped.height(),
                                )
                                for (index in 0 until clipped.width() * clipped.height()) {
                                    val pixel = pixels[index]
                                    if (nearForeground(pixel) && ColorUtils.calculateContrast(pixel, actualBackground) >= 4.5 &&
                                        ++readablePixels >= 24
                                    ) break
                                }
                                readablePixels >= 24
                            } finally {
                                screenshot.recycle()
                            }
                        }
                        assertTrue(
                            "Auto summary lacks readable ink: dark=$dark style=$style dropdown=$dropdown bounds=$sample " +
                                "surface=${background.toUInt().toString(16)} actual=${observedBackground?.toUInt()?.toString(16)} " +
                                "foreground=${foreground.toUInt().toString(16)} matchingPixels=$readablePixels",
                            visible,
                        )
                    }
                }
            }
        } finally {
            ThemeTimeSource.nowZoned = originalNow
            serviceInfo.flags = originalFlags
            automation.serviceInfo = serviceInfo
        }
    }

    @Test
    fun bothInlineDraftsSurviveActivityRecreationAndCancelOrConfirm() {
        val raw = base.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(AppearancePreferences.THEME_MODE, AppearancePreferences.THEME_SCHEDULE_DAY, AppearancePreferences.THEME_SCHEDULE_NIGHT)
        val saved = raw.all.filterKeys { it in keys }
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            assertTrue(raw.edit().putString(AppearancePreferences.THEME_MODE, ThemeMode.LIGHT.preferenceValue)
                .putInt(AppearancePreferences.THEME_SCHEDULE_DAY, 360)
                .putInt(AppearancePreferences.THEME_SCHEDULE_NIGHT, 1320).commit())
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                click(base.getString(R.string.settings_tab_style))
                fun openSchedule() {
                    click(base.getString(R.string.settings_style_mode))
                    click(base.getString(R.string.settings_theme_schedule))
                    awaitInlineControls()
                }
                fun editBoth() {
                    editTime(sunrise, "07", "15")
                    editTime(sunset, if (DateFormat.is24HourFormat(base)) "21" else "09", "45")
                }
                fun assertDraft() {
                    awaitInlineControls()
                    reveal { field(sunrise, hour) }
                    assertTrue(until { fieldNumber(sunrise, hour) == 7 && fieldNumber(sunrise, minute) == 15 })
                    reveal { field(sunset, hour) }
                    assertTrue(until { fieldNumber(sunset, hour) == (if (DateFormat.is24HourFormat(base)) 21 else 9) })
                    assertTrue(until { fieldNumber(sunset, minute) == 45 })
                }
                openSchedule()
                editBoth()
                scenario.recreate()
                assertDraft()
                assertEquals(ThemeMode.LIGHT, AppearancePreferences(base).themeMode)
                assertEquals(ThemeSchedule(), AppearancePreferences(base).themeSchedule)
                click(base.getString(R.string.drawer_groups_cancel))
                assertEquals(ThemeMode.LIGHT, AppearancePreferences(base).themeMode)
                assertEquals(ThemeSchedule(), AppearancePreferences(base).themeSchedule)

                openSchedule()
                editBoth()
                scenario.recreate()
                assertDraft()
                click(base.getString(R.string.drawer_groups_ok))
                assertTrue(until { AppearancePreferences(base).themeMode == ThemeMode.SCHEDULE })
                assertEquals(ThemeSchedule(7 * 60 + 15, 21 * 60 + 45), AppearancePreferences(base).themeSchedule)
            }
        } finally {
            try {
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            } finally {
                assertTrue(raw.edit().apply {
                    keys.forEach { remove(it) }
                    saved.forEach { (key, value) ->
                        when (value) {
                            is Int -> putInt(key, value)
                            is String -> putString(key, value)
                        }
                    }
                }.commit())
            }
        }
    }

    @Test
    fun autoSummaryRefreshesOnDateChangeAndResumeWithoutAThemeTransition() {
        val raw = base.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = AppearancePreferences.THEME_MODE
        val hadMode = raw.contains(key)
        val savedMode = raw.getString(key, null)
        val locationKey = AppearancePreferences.LOCATION_ENHANCEMENT
        val hadLocation = raw.contains(locationKey)
        val savedLocation = raw.getBoolean(locationKey, false)
        val london = java.time.ZoneId.of("Europe/London")
        val tokyo = java.time.ZoneId.of("Asia/Tokyo")
        val first = java.time.ZonedDateTime.of(2024, 3, 20, 12, 0, 0, 0, london)
        val next = java.time.ZonedDateTime.of(2024, 4, 1, 12, 0, 0, 0, london)
        val moved = java.time.ZonedDateTime.of(2024, 4, 1, 12, 0, 0, 0, tokyo)
        fun sunrise(now: java.time.ZonedDateTime): String {
            val formatter = DateFormat.getTimeFormat(base)
            formatter.timeZone = java.util.TimeZone.getTimeZone(now.zone)
            return formatter.format(java.util.Date.from(requireNotNull(AutoTheme.forTime(now).sunrise)))
        }
        assertTrue(sunrise(first) != sunrise(next))
        try {
            ThemeTimeSource.nowZoned = { first }
            assertTrue(raw.edit().putString(key, ThemeMode.AUTO.preferenceValue).putBoolean(locationKey, false).commit())
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                click(base.getString(R.string.settings_tab_style))
                assertTrue(until { find { it.text?.toString()?.let { text -> text.contains("Europe/London") && text.contains(sunrise(first)) } == true } != null })
                ThemeTimeSource.nowZoned = { next }
                scenario.onActivity { it.onThemeTimeChanged() }
                assertTrue(until { find { it.text?.toString()?.let { text -> text.contains("Europe/London") && text.contains(sunrise(next)) } == true } != null })
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                ThemeTimeSource.nowZoned = { moved }
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                assertTrue(until { find { it.text?.toString()?.let { text -> text.contains("Asia/Tokyo") && text.contains(sunrise(moved)) } == true } != null })
            }
        } finally {
            ThemeTimeSource.nowZoned = { java.time.ZonedDateTime.now() }
            assertTrue(raw.edit().apply {
                if (hadMode) putString(key, savedMode) else remove(key)
                if (hadLocation) putBoolean(locationKey, savedLocation) else remove(locationKey)
            }.commit())
        }
    }

    private fun fieldLabel(title: Int, unit: Int): String =
        base.getString(R.string.settings_theme_schedule_field, base.getString(title), base.getString(unit))

    private fun field(title: Int, unit: Int): AccessibilityNodeInfo? =
        find { it.isEditable && it.contentDescription?.toString() == fieldLabel(title, unit) }

    private fun awaitInlineControls() {
        val windowIds = listOf(sunrise to hour, sunrise to minute, sunset to hour, sunset to minute).map { (title, unit) ->
            val node = reveal { field(title, unit) }
                ?: throw AssertionError("Both inline time controls must expose editable hours and minutes:\n${windowDiagnostics()}")
            assertTrue(node.isEnabled)
            assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT })
            assertTrue(!node.text.isNullOrEmpty())
            node.windowId
        }
        assertEquals(1, windowIds.distinct().size)
        if (!DateFormat.is24HourFormat(base)) {
            for (title in listOf(sunrise, sunset)) {
                for (pm in listOf(false, true)) {
                    val label = periodLabel(title, pm)
                    val node = reveal { find { it.contentDescription?.toString() == label } }
                        ?: throw AssertionError("Missing $label:\n${windowDiagnostics()}")
                    assertTrue(node.isEnabled)
                    assertTrue(node.isCheckable)
                    assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                    assertEquals(windowIds.first(), node.windowId)
                }
            }
        }
        assertNotNull(reveal { find { it.text?.toString() == base.getString(sunrise) } })
        assertNotNull(reveal { find { it.text?.toString() == base.getString(sunset) } })
    }

    private fun editTime(title: Int, hourValue: String, minuteValue: String) {
        setField(title, hour, hourValue)
        setField(title, minute, minuteValue)
    }

    private fun setField(title: Int, unit: Int, value: String) {
        val target = reveal { field(title, unit) }
            ?: throw AssertionError("Missing ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        val arguments = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        if (!target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
            throw AssertionError("Failed to set ${fieldLabel(title, unit)} to $value:\n${windowDiagnostics()}")
        }
        assertTrue(until { field(title, unit)?.text?.toString() == value })
    }

    private fun assertValidationError(title: Int, unit: Int, expected: String) {
        reveal { field(title, unit) }
            ?: throw AssertionError("Missing ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        if (!until { field(title, unit)?.let { it.error?.toString() == expected && it.isContentInvalid } == true }) {
            throw AssertionError("Expected validation error for ${fieldLabel(title, unit)}: $expected\n${windowDiagnostics()}")
        }
        val message = base.getString(R.string.settings_theme_schedule_field_error, fieldLabel(title, unit), expected)
        if (reveal { find { it.text?.toString() == message } } == null) {
            throw AssertionError("Missing inline validation message $message:\n${windowDiagnostics()}")
        }
    }

    private fun assertValidationCleared(title: Int, unit: Int) {
        reveal { field(title, unit) }
            ?: throw AssertionError("Missing ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        if (!until { field(title, unit)?.let { it.error == null && !it.isContentInvalid } == true }) {
            throw AssertionError("Validation did not clear for ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        }
    }

    private fun typeField(title: Int, unit: Int, value: String) {
        val target = reveal { field(title, unit) }
            ?: throw AssertionError("Missing ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        val initialText = target.text?.toString()
        if (!target.isFocused && !target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
            throw AssertionError("Failed to focus ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        }
        if (!until { field(title, unit)?.isFocused == true }) {
            throw AssertionError("Failed to focus ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        }
        val focused = field(title, unit)
            ?: throw AssertionError("Missing ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        assertTrue(focused.isEditable)
        assertTrue(focused.isEnabled)
        assertEquals(fieldLabel(title, unit), focused.contentDescription?.toString())
        assertTrue(!focused.text.isNullOrEmpty())
        assertEquals(initialText, focused.text?.toString())
        assertTrue(focused.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT })
        val arguments = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, focused.text?.length ?: 0)
        }
        if (!focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, arguments)) {
            throw AssertionError("Failed to select ${fieldLabel(title, unit)}:\n${windowDiagnostics()}")
        }
        instrumentation.sendStringSync(value)
        assertTrue(until { field(title, unit)?.text?.toString() == value })
    }

    private fun fieldNumber(title: Int, unit: Int): Int? {
        val text = field(title, unit)?.text?.toString().orEmpty()
        if (text.isEmpty()) return null
        var value = 0
        for (character in text) {
            val digit = Character.digit(character, 10)
            if (digit < 0) return null
            value = value * 10 + digit
        }
        return value
    }

    private fun step(title: Int, unit: Int, increase: Boolean) {
        val action = if (increase) R.string.settings_dock_count_increase else R.string.settings_dock_count_decrease
        click(base.getString(action, fieldLabel(title, unit)))
    }

    private fun periodLabel(title: Int, pm: Boolean): String {
        val locale = base.resources.configuration.locales[0] ?: Locale.getDefault()
        val period = DateFormatSymbols.getInstance(locale).amPmStrings[if (pm) 1 else 0]
        return base.getString(R.string.settings_theme_schedule_period, base.getString(title), period)
    }

    private fun selectPeriod(title: Int, pm: Boolean) {
        click(periodLabel(title, pm))
        assertTrue(until { periodSelected(title, pm) })
    }

    private fun periodSelected(title: Int, pm: Boolean): Boolean {
        val label = periodLabel(title, pm)
        return find { it.contentDescription?.toString() == label }?.let { it.isChecked || it.isSelected } == true
    }

    private fun button(label: String): AccessibilityNodeInfo? = nodes().asSequence()
        .filter { it.text?.toString() == label || it.contentDescription?.toString() == label }
        .mapNotNull { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable || !it.isEnabled } }
        .firstOrNull()

    private fun tap(node: AccessibilityNodeInfo) {
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        assertFalse(bounds.isEmpty)
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0)
        val up = MotionEvent.obtain(downTime, downTime + 1, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0)
        try {
            down.source = InputDevice.SOURCE_TOUCHSCREEN
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            assertTrue(automation.injectInputEvent(down, true))
            assertTrue(automation.injectInputEvent(up, true))
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun click(label: String) {
        val target = reveal { clickable(label) }
            ?: throw AssertionError("Missing clickable $label:\n${windowDiagnostics()}")
        if (!target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            throw AssertionError("Failed to click $label:\n${windowDiagnostics()}")
        }
    }

    private fun clickable(label: String): AccessibilityNodeInfo? =
        nodes().asSequence()
            .filter { it.text?.toString() == label || it.contentDescription?.toString() == label }
            .mapNotNull { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled } }
            .firstOrNull()

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean) = nodes().firstOrNull(predicate)

    private fun nodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val roots = automation.windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .mapNotNull { it.root }
            .filter { it.packageName?.toString() == base.packageName }
        val fieldLabels = setOf(
            fieldLabel(sunrise, hour),
            fieldLabel(sunrise, minute),
            fieldLabel(sunset, hour),
            fieldLabel(sunset, minute),
        )
        val scheduleHeadings = setOf(base.getString(sunrise), base.getString(sunset))
        fun containsScheduleField(node: AccessibilityNodeInfo): Boolean {
            val contentDescription = node.contentDescription?.toString()
            val text = node.text?.toString()
            if (node.isEditable && contentDescription != null && contentDescription in fieldLabels) return true
            if (text != null && text in scheduleHeadings) return true
            for (index in 0 until node.childCount) {
                if (node.getChild(index)?.let(::containsScheduleField) == true) return true
            }
            return false
        }
        val root = roots.firstOrNull(::containsScheduleField)
            ?: roots.firstOrNull()
            ?: automation.rootInActiveWindow?.takeIf { it.packageName?.toString() == base.packageName }
            ?: return emptyList()
        val found = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo) {
            if (!node.isVisibleToUser) return
            found.add(node)
            for (index in 0 until node.childCount) node.getChild(index)?.let(::visit)
        }
        visit(root)
        return found
    }

    private fun reveal(findTarget: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var target: AccessibilityNodeInfo? = null
        if (until { findTarget().also { target = it } != null }) return target
        for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            for (attempt in 0 until 8) {
                val scrollable = nodes().filter { it.isScrollable }.maxByOrNull { node ->
                    Rect().also { node.getBoundsInScreen(it) }.height()
                } ?: break
                if (!scrollable.performAction(action)) break
                SystemClock.sleep(100)
                findTarget()?.let { return it }
            }
        }
        return null
    }

    private fun windowDiagnostics(): String {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return buildString {
            appendLine("activeRootPackage=${automation.rootInActiveWindow?.packageName} flags=${automation.serviceInfo.flags}")
            automation.windows.take(8).forEach { window ->
                val bounds = Rect().also { window.getBoundsInScreen(it) }
                appendLine("window id=${window.id} type=${window.type} layer=${window.layer} active=${window.isActive} focused=${window.isFocused} bounds=$bounds")
                val root = window.root
                if (root?.packageName?.toString() == base.packageName) {
                    var count = 0
                    fun visit(node: AccessibilityNodeInfo, depth: Int) {
                        if (count >= 120 || depth > 16) return
                        count++
                        val nodeBounds = Rect().also { node.getBoundsInScreen(it) }
                        appendLine("  depth=$depth class=${node.className?.toString()?.take(80)} text=${node.text?.toString()?.take(80)} contentDescription=${node.contentDescription?.toString()?.take(80)} visible=${node.isVisibleToUser} enabled=${node.isEnabled} clickable=${node.isClickable} editable=${node.isEditable} bounds=$nodeBounds actions=${node.actionList.take(20).map { it.id }} isContentInvalid=${node.isContentInvalid} error=${node.error?.toString()?.take(80)}")
                        if (depth < 16) {
                            for (index in 0 until node.childCount) {
                                if (count >= 120) break
                                node.getChild(index)?.let { visit(it, depth + 1) }
                            }
                        }
                    }
                    visit(root, 0)
                }
            }
        }
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return condition()
    }
}
