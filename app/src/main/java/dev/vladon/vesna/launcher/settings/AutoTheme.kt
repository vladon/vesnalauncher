package dev.vladon.vesna.launcher.settings

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

internal data class AutoTheme(
    val zone: ZoneId,
    val sunrise: Instant?,
    val sunset: Instant?,
    val alwaysDark: Boolean?,
    val estimated: Boolean = true,
) {
    fun isDark(now: Instant): Boolean {
        alwaysDark?.let { return it }
        val start = checkNotNull(sunrise).epochSecond
        val end = checkNotNull(sunset).epochSecond
        return Math.floorMod(now.epochSecond - start, 86_400L) >= end - start
    }

    companion object {
        fun forTime(now: ZonedDateTime, location: AutoLocationFix? = null): AutoTheme =
            forDate(now.toLocalDate(), now.zone, location)

        fun forDate(date: LocalDate, zone: ZoneId, location: AutoLocationFix? = null): AutoTheme {
            val localNoon = date.atTime(12, 0).atZone(zone).toInstant()
            val standardOffset = zone.rules.getStandardOffset(localNoon).totalSeconds
            val longitude = location?.longitude ?: when (zone.id) {
                "Arctic/Longyearbyen" -> 15.6
                "Antarctica/McMurdo" -> 166.7
                "Antarctica/Troll" -> 2.5
                else -> (standardOffset / 240.0 + 540.0) % 360.0 - 180.0
            }
            // shortcut: time zones do not reveal latitude; use a regional estimate until a recent location is available.
            val latitude = location?.latitude ?: when {
                zone.id == "Arctic/Longyearbyen" -> 78.2
                zone.id == "Antarctica/Macquarie" -> -54.5
                zone.id.startsWith("Antarctica/") -> -75.0
                zone.id.startsWith("Australia/") || zone.id.startsWith("America/Argentina/") -> -30.0
                else -> when (zone.id) {
                    "Pacific/Auckland", "Pacific/Chatham", "NZ", "NZ-CHAT",
                    "America/Sao_Paulo", "America/Montevideo", "America/Santiago", "America/Asuncion",
                    "America/La_Paz", "America/Lima", "Africa/Johannesburg", "Africa/Maputo", "Africa/Harare" -> -30.0
                    else -> 40.0
                }
            }

            // NOAA's fractional-year approximation, evaluated at local noon.
            val yearAngle = 2.0 * PI * (date.dayOfYear - 1) / date.lengthOfYear()
            val equation = 229.18 * (0.000075 + 0.001868 * cos(yearAngle) - 0.032077 * sin(yearAngle) -
                0.014615 * cos(2 * yearAngle) - 0.040849 * sin(2 * yearAngle))
            val declination = 0.006918 - 0.399912 * cos(yearAngle) + 0.070257 * sin(yearAngle) -
                0.006758 * cos(2 * yearAngle) + 0.000907 * sin(2 * yearAngle) -
                0.002697 * cos(3 * yearAngle) + 0.00148 * sin(3 * yearAngle)
            val latitudeRadians = latitude * PI / 180.0
            val midAltitude = sin(latitudeRadians) * sin(declination)
            val amplitude = cos(latitudeRadians) * cos(declination)
            val horizon = sin(-0.833 * PI / 180.0)
            if (horizon >= midAltitude + amplitude) return AutoTheme(zone, null, null, true, location == null)
            if (horizon <= midAltitude - amplitude) return AutoTheme(zone, null, null, false, location == null)

            val angle = acos((horizon - midAltitude) / amplitude) * 180.0 / PI
            val utcMidnight = localNoon.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC).toEpochSecond()
            val baseNoon = utcMidnight + ((720.0 - 4.0 * longitude - equation) * 60).roundToLong()
            val solarNoon = baseNoon + ((localNoon.epochSecond - baseNoon) / 86_400.0).roundToLong() * 86_400L
            fun event(minutes: Double): Instant {
                val seconds = solarNoon + (minutes * 60).roundToLong()
                return Instant.ofEpochSecond(Math.floorDiv(seconds + 30, 60) * 60)
            }
            return AutoTheme(zone, event(-4 * angle), event(4 * angle), null, location == null)
        }
    }
}
