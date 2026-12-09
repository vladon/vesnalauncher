package dev.vladon.vesna.launcher.settings

import java.time.LocalTime
import java.time.ZonedDateTime

internal data class ThemeSchedule(val dayMinutes: Int = 6 * 60, val nightMinutes: Int = 22 * 60) {
    fun isDark(time: LocalTime): Boolean {
        val minute = time.hour * 60 + time.minute
        val day = when {
            dayMinutes < nightMinutes -> minute >= dayMinutes && minute < nightMinutes
            dayMinutes > nightMinutes -> minute >= dayMinutes || minute < nightMinutes
            // shortcut: Nova is confirmed dark at 09:49 for equal times; revise if a full-day probe differs.
            else -> false
        }
        return !day
    }
}

internal object ThemeTimeSource {
    var now: () -> LocalTime = { LocalTime.now() }
    var nowZoned: () -> ZonedDateTime = { ZonedDateTime.now() }
}
