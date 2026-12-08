package dev.vladon.vesna.launcher.settings

import android.content.res.Configuration
import java.time.LocalTime

internal enum class ThemeMode(val preferenceValue: String, val nightOverride: Int?) {
    SYSTEM("system", null),
    LIGHT("light", Configuration.UI_MODE_NIGHT_NO),
    DARK("dark", Configuration.UI_MODE_NIGHT_YES),
    AUTO("auto", null),
    SCHEDULE("schedule", null);

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
        AUTO, SCHEDULE -> error("Resolve the automatic or scheduled theme before selecting colors")
    }

    fun resolve(schedule: ThemeSchedule, time: LocalTime): ThemeMode = if (this == SCHEDULE) {
        if (schedule.isDark(time)) DARK else LIGHT
    } else this
}
