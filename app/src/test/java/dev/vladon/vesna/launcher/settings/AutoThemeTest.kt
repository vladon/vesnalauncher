package dev.vladon.vesna.launcher.settings

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoThemeTest {
    @Test
    fun actualLocationControlsSolarTimesAndDaylightBoundaries() {
        val date = LocalDate.of(2024, 3, 20)
        val zone = ZoneId.of("America/New_York")
        val theme = AutoTheme.forDate(date, zone, AutoLocationFix(40.7128, -74.0060, 1))
        val sunrise = requireNotNull(theme.sunrise)
        val sunset = requireNotNull(theme.sunset)
        assertFalse(theme.estimated)
        assertTrue(sunrise >= Instant.parse("2024-03-20T10:40:00Z") && sunrise <= Instant.parse("2024-03-20T11:15:00Z"))
        assertTrue(sunset >= Instant.parse("2024-03-20T22:50:00Z") && sunset <= Instant.parse("2024-03-20T23:25:00Z"))
        assertTrue(theme.isDark(sunrise.minusSeconds(1)))
        assertFalse(theme.isDark(sunrise))
        assertFalse(theme.isDark(sunset.minusSeconds(1)))
        assertTrue(theme.isDark(sunset))

        val detroit = AutoTheme.forDate(date, zone, AutoLocationFix(42.3314, -83.0458, 1))
        assertTrue(Duration.between(sunrise, requireNotNull(detroit.sunrise)).toMinutes() >= 25)
        val fixedZone = AutoTheme.forDate(date, ZoneId.of("Etc/GMT+5"), AutoLocationFix(40.7128, -74.0060, 1))
        assertEquals(sunrise, fixedZone.sunrise)
    }

    @Test
    fun locationSupportsPolarSeasonsAndDateLine() {
        val zone = ZoneId.of("Europe/Oslo")
        val polarDay = AutoTheme.forDate(LocalDate.of(2024, 6, 21), zone, AutoLocationFix(69.65, 18.96, 1))
        val polarNight = AutoTheme.forDate(LocalDate.of(2024, 12, 21), zone, AutoLocationFix(69.65, 18.96, 1))
        assertEquals(false, polarDay.alwaysDark)
        assertNull(polarDay.sunrise)
        assertNull(polarDay.sunset)
        assertFalse(polarDay.estimated)
        assertEquals(true, polarNight.alwaysDark)
        assertNull(polarNight.sunrise)
        assertNull(polarNight.sunset)
        assertFalse(polarNight.estimated)

        val date = LocalDate.of(2024, 2, 29)
        val apiaZone = ZoneId.of("Pacific/Apia")
        val apia = AutoTheme.forDate(date, apiaZone, AutoLocationFix(-13.83, -171.75, 1))
        assertEquals(date, requireNotNull(apia.sunrise).atZone(apiaZone).toLocalDate())
        assertFalse(apia.estimated)
    }

    @Test
    fun sunriseAndSunsetAreHalfOpenAtDisplayedMinutes() {
        val theme = AutoTheme.forDate(LocalDate.of(2024, 3, 20), ZoneId.of("Europe/London"))
        val sunrise = requireNotNull(theme.sunrise)
        val sunset = requireNotNull(theme.sunset)
        assertEquals(0L, sunrise.epochSecond % 60)
        assertEquals(0L, sunset.epochSecond % 60)
        assertTrue(sunrise >= Instant.parse("2024-03-20T05:50:00Z") && sunrise <= Instant.parse("2024-03-20T06:20:00Z"))
        assertTrue(sunset >= Instant.parse("2024-03-20T17:55:00Z") && sunset <= Instant.parse("2024-03-20T18:25:00Z"))
        assertTrue(theme.isDark(sunrise.minusSeconds(1)))
        assertFalse(theme.isDark(sunrise))
        assertFalse(theme.isDark(sunset.minusSeconds(1)))
        assertTrue(theme.isDark(sunset))
    }

    @Test
    fun daylightCanCrossLocalMidnight() {
        val sunrise = Instant.parse("2024-06-01T18:00:00Z")
        val theme = AutoTheme(ZoneOffset.UTC, sunrise, sunrise.plusSeconds(12 * 3600), null)
        assertTrue(theme.isDark(Instant.parse("2024-06-01T17:59:59Z")))
        assertFalse(theme.isDark(sunrise))
        assertFalse(theme.isDark(Instant.parse("2024-06-02T00:00:00Z")))
        assertTrue(theme.isDark(Instant.parse("2024-06-02T06:00:00Z")))
        assertFalse(theme.isDark(Instant.parse("2024-06-02T18:00:00Z")))
    }

    @Test
    fun dstChangesEventWallTimesButNotTheirSolarInstants() {
        val zone = ZoneId.of("America/New_York")
        val before = requireNotNull(AutoTheme.forDate(LocalDate.of(2024, 3, 9), zone).sunrise)
        val after = requireNotNull(AutoTheme.forDate(LocalDate.of(2024, 3, 10), zone).sunrise)
        assertEquals(ZoneOffset.ofHours(-5), before.atZone(zone).offset)
        assertEquals(ZoneOffset.ofHours(-4), after.atZone(zone).offset)
        assertTrue(Duration.between(before, after).toMinutes() in 1430..1440)
        val beforeMinutes = before.atZone(zone).toLocalTime().toSecondOfDay() / 60
        val afterMinutes = after.atZone(zone).toLocalTime().toSecondOfDay() / 60
        assertTrue(afterMinutes - beforeMinutes in 50..60)

        val autumn = AutoTheme.forDate(LocalDate.of(2024, 11, 3), zone)
        assertEquals(ZoneOffset.ofHours(-5), requireNotNull(autumn.sunrise).atZone(zone).offset)
        assertTrue(autumn.isDark(Instant.parse("2024-11-03T05:30:00Z")))
        assertTrue(autumn.isDark(Instant.parse("2024-11-03T06:30:00Z")))
    }

    @Test
    fun timezoneChangesAndInternationalDateLineAreRespected() {
        val instant = Instant.parse("2024-01-15T13:00:00Z")
        val london = instant.atZone(ZoneId.of("Europe/London"))
        val tokyo = instant.atZone(ZoneId.of("Asia/Tokyo"))
        assertFalse(AutoTheme.forTime(london).isDark(instant))
        assertTrue(AutoTheme.forTime(tokyo).isDark(instant))
        for (zoneName in listOf("Pacific/Kiritimati", "Etc/GMT+12")) {
            val zone = ZoneId.of(zoneName)
            val date = LocalDate.of(2024, 2, 29)
            val theme = AutoTheme.forDate(date, zone)
            assertNotNull(theme.sunrise)
            assertNotNull(theme.sunset)
            assertTrue(theme.isDark(date.atStartOfDay(zone).toInstant()))
            assertFalse(theme.isDark(date.atTime(12, 0).atZone(zone).toInstant()))
        }
    }

    @Test
    fun seasonsAndPolarDayAndNightAreHandled() {
        fun daylight(date: LocalDate, zone: String): Long {
            val theme = AutoTheme.forDate(date, ZoneId.of(zone))
            return Duration.between(requireNotNull(theme.sunrise), requireNotNull(theme.sunset)).toMinutes()
        }
        val summer = LocalDate.of(2024, 6, 21)
        val winter = LocalDate.of(2024, 12, 21)
        assertTrue(daylight(summer, "Europe/London") > daylight(winter, "Europe/London"))
        assertTrue(daylight(summer, "Australia/Sydney") < daylight(winter, "Australia/Sydney"))
        val polarDay = AutoTheme.forDate(summer, ZoneId.of("Arctic/Longyearbyen"))
        val polarNight = AutoTheme.forDate(winter, ZoneId.of("Arctic/Longyearbyen"))
        assertNull(polarDay.sunrise)
        assertNull(polarDay.sunset)
        assertFalse(polarDay.isDark(summer.atStartOfDay(ZoneOffset.UTC).toInstant()))
        assertNull(polarNight.sunrise)
        assertNull(polarNight.sunset)
        assertTrue(polarNight.isDark(winter.atStartOfDay(ZoneOffset.UTC).toInstant()))
        assertTrue(AutoTheme.forDate(summer, ZoneId.of("Antarctica/McMurdo"))
            .isDark(summer.atStartOfDay(ZoneOffset.UTC).toInstant()))
        assertFalse(AutoTheme.forDate(winter, ZoneId.of("Antarctica/McMurdo"))
            .isDark(winter.atStartOfDay(ZoneOffset.UTC).toInstant()))
    }
}
