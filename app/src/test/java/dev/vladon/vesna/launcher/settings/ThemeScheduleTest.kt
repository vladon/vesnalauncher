package dev.vladon.vesna.launcher.settings

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeScheduleTest {
    @Test
    fun existingModesKeepTheirSystemLightAndDarkSemantics() {
        assertFalse(ThemeMode.SYSTEM.isDark(false))
        assertTrue(ThemeMode.SYSTEM.isDark(true))
        assertFalse(ThemeMode.LIGHT.isDark(false))
        assertFalse(ThemeMode.LIGHT.isDark(true))
        assertTrue(ThemeMode.DARK.isDark(false))
        assertTrue(ThemeMode.DARK.isDark(true))
    }

    @Test
    fun dayIsHalfOpenAtBothBoundaries() {
        val schedule = ThemeSchedule()
        assertTrue(schedule.isDark(LocalTime.of(5, 59, 59)))
        assertFalse(schedule.isDark(LocalTime.of(6, 0)))
        assertFalse(schedule.isDark(LocalTime.of(21, 59, 59)))
        assertTrue(schedule.isDark(LocalTime.of(22, 0)))
    }

    @Test
    fun dayIntervalCanCrossMidnight() {
        val schedule = ThemeSchedule(dayMinutes = 22 * 60, nightMinutes = 6 * 60)
        assertTrue(schedule.isDark(LocalTime.of(21, 59)))
        assertFalse(schedule.isDark(LocalTime.of(22, 0)))
        assertFalse(schedule.isDark(LocalTime.MIDNIGHT))
        assertFalse(schedule.isDark(LocalTime.of(5, 59)))
        assertTrue(schedule.isDark(LocalTime.of(6, 0)))
    }

    @Test
    fun equalBoundariesAreNightForTheWholeDay() {
        val schedule = ThemeSchedule(dayMinutes = 360, nightMinutes = 360)
        assertTrue(schedule.isDark(LocalTime.MIDNIGHT))
        assertTrue(schedule.isDark(LocalTime.of(5, 59)))
        assertTrue(schedule.isDark(LocalTime.of(6, 0)))
        assertTrue(schedule.isDark(LocalTime.of(23, 59)))
    }

    @Test
    fun zonesAndDstUseTheCurrentLocalWallClock() {
        fun local(instant: String, zone: String) = Instant.parse(instant).atZone(ZoneId.of(zone)).toLocalTime()
        val schedule = ThemeSchedule(dayMinutes = 2 * 60 + 30, nightMinutes = 4 * 60)
        // The spring gap skips 02:30: the next observed wall time is already day.
        assertTrue(schedule.isDark(local("2024-03-10T06:59:59Z", "America/New_York")))
        assertFalse(schedule.isDark(local("2024-03-10T07:00:00Z", "America/New_York")))
        // A repeated autumn hour can cross the same boundary twice.
        val repeated = ThemeSchedule(dayMinutes = 90, nightMinutes = 3 * 60)
        assertFalse(repeated.isDark(local("2024-11-03T05:45:00Z", "America/New_York")))
        assertTrue(repeated.isDark(local("2024-11-03T06:15:00Z", "America/New_York")))
        assertFalse(repeated.isDark(local("2024-11-03T06:30:00Z", "America/New_York")))
        val instant = "2024-01-15T13:00:00Z"
        assertFalse(ThemeSchedule().isDark(local(instant, "Europe/London")))
        assertTrue(ThemeSchedule().isDark(local(instant, "Asia/Tokyo")))
    }
}
