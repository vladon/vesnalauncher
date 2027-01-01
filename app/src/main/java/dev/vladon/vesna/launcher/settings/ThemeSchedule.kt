package dev.vladon.vesna.launcher.settings

import java.time.LocalTime
import java.time.ZonedDateTime

internal fun isInDailyInterval(minute: Int, start: Int, end: Int): Boolean =
    if (start <= end) minute >= start && minute < end else minute >= start || minute < end

internal data class ThemeSchedule(val dayMinutes: Int = 6 * 60, val nightMinutes: Int = 22 * 60) {
    fun isDark(time: LocalTime): Boolean {
        val minute = time.hour * 60 + time.minute
        // shortcut: Nova is confirmed dark at 09:49 for equal times; revise if a full-day probe differs.
        return !isInDailyInterval(minute, dayMinutes, nightMinutes)
    }
}

internal object ThemeTimeSource {
    var now: () -> LocalTime = { LocalTime.now() }
    var nowZoned: () -> ZonedDateTime = { ZonedDateTime.now() }
}
