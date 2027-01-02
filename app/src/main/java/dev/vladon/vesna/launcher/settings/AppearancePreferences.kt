package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

internal enum class DarkStatusIcons(val preferenceValue: String) { AUTO("auto"), ON("on"), OFF("off") }

internal class AppearancePreferences internal constructor(
    private val prefs: SharedPreferences,
) {
    private var locationState: () -> AutoLocationState = { AutoLocationState(AutoLocationStatus.UNAVAILABLE) }

    constructor(context: Context) : this(
        context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE),
    ) {
        val app = context.applicationContext
        locationState = { AutoThemeLocation.controller(app).snapshot(true) }
    }

    var themeMode: ThemeMode
        get() {
            val saved = prefs.getString(THEME_MODE, null)
            return ThemeMode.entries.firstOrNull { it.preferenceValue == saved } ?: ThemeMode.SYSTEM
        }
        set(value) = prefs.edit { putString(THEME_MODE, value.preferenceValue) }

    var locationEnhancement: Boolean
        get() = prefs.getBoolean(LOCATION_ENHANCEMENT, false)
        set(value) = prefs.edit { putBoolean(LOCATION_ENHANCEMENT, value) }

    var themeSchedule: ThemeSchedule
        get() = ThemeSchedule(
            prefs.getInt(THEME_SCHEDULE_DAY, 6 * 60).coerceIn(0, 1439),
            prefs.getInt(THEME_SCHEDULE_NIGHT, 22 * 60).coerceIn(0, 1439),
        )
        set(value) = prefs.edit {
            putInt(THEME_SCHEDULE_DAY, value.dayMinutes)
            putInt(THEME_SCHEDULE_NIGHT, value.nightMinutes)
        }

    fun autoLocationState(): AutoLocationState =
        if (locationEnhancement) locationState() else AutoLocationState(AutoLocationStatus.OFF)

    fun autoTheme(now: java.time.ZonedDateTime): AutoTheme = AutoTheme.forTime(now, autoLocationState().fix)

    fun resolveTheme(mode: ThemeMode = themeMode): ThemeMode =
        when (mode) {
            ThemeMode.AUTO -> {
                val now = ThemeTimeSource.nowZoned()
                if (autoTheme(now).isDark(now.toInstant())) ThemeMode.DARK else ThemeMode.LIGHT
            }
            ThemeMode.SCHEDULE -> mode.resolve(themeSchedule, ThemeTimeSource.now())
            else -> mode
        }

    var iconShape: IconShapeMode
        get() {
            val saved = prefs.getString(ICON_SHAPE, null)
            return IconShapeMode.entries.firstOrNull { it.preferenceValue == saved } ?: IconShapeMode.SYSTEM
        }
        set(value) = prefs.edit { putString(ICON_SHAPE, value.preferenceValue) }

    var customIconShape: CustomIconShape
        get() = CustomIconShape(List(4) { index ->
            val type = prefs.getString("icon_corner_${index}_type", null)
            IconCorner(
                IconCornerType.entries.firstOrNull { it.name == type } ?: IconCornerType.ROUND,
                prefs.getInt("icon_corner_${index}_percent", 100).coerceIn(0, 100),
            )
        })
        set(value) = prefs.edit {
            value.corners.forEachIndexed { index, corner ->
                putString("icon_corner_${index}_type", corner.type.name)
                putInt("icon_corner_${index}_percent", corner.percent.coerceIn(0, 100))
            }
        }

    var palette: LauncherPalette
        get() {
            val saved = prefs.getString(PALETTE, null)
            return LauncherPalette.entries.firstOrNull { it.preferenceValue == saved } ?: LauncherPalette.SYSTEM
        }
        set(value) = prefs.edit { putString(PALETTE, value.preferenceValue) }

    var customPaletteSeed: Int
        get() = prefs.getInt(PALETTE_CUSTOM_SEED, 0xFF4C66FF.toInt()) or 0xFF000000.toInt()
        set(value) = prefs.edit { putInt(PALETTE_CUSTOM_SEED, value or 0xFF000000.toInt()) }

    /** Package name of the selected icon pack, or [SYSTEM_ICON_PACK] for system artwork. */
    var iconPack: String
        get() = prefs.getString(ICON_PACK, null) ?: SYSTEM_ICON_PACK
        set(value) = prefs.edit { putString(ICON_PACK, value) }

    var showAppNames: Boolean
        get() = prefs.getBoolean(SHOW_APP_NAMES, true)
        set(value) = prefs.edit { putBoolean(SHOW_APP_NAMES, value) }

    var showUndoBar: Boolean
        get() = prefs.getBoolean(SHOW_UNDO_BAR, true)
        set(value) = prefs.edit { putBoolean(SHOW_UNDO_BAR, value) }

    var reduceMotion: Boolean
        get() = prefs.getBoolean(REDUCE_MOTION, false)
        set(value) = prefs.edit { putBoolean(REDUCE_MOTION, value) }

    var showHomeDragTargets: Boolean
        get() = prefs.getBoolean(SHOW_HOME_DRAG_TARGETS, false)
        set(value) = prefs.edit { putBoolean(SHOW_HOME_DRAG_TARGETS, value) }

    var homeTopShadow: Boolean
        get() = prefs.getBoolean(HOME_TOP_SHADOW, false)
        set(value) = prefs.edit { putBoolean(HOME_TOP_SHADOW, value) }

    var homeBottomShadow: Boolean
        get() = prefs.getBoolean(HOME_BOTTOM_SHADOW, false)
        set(value) = prefs.edit { putBoolean(HOME_BOTTOM_SHADOW, value) }

    var appLaunchAnimation: AppLaunchAnimation
        get() = AppLaunchAnimation.fromPreference(prefs.getString(APP_LAUNCH_ANIMATION, null))
        set(value) = prefs.edit { putString(APP_LAUNCH_ANIMATION, value.preferenceValue) }

    // Pack changes must reach Home while Settings is foregrounded.
    fun registerIconPackListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterIconPackListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    var showNotificationBar: Boolean
        get() = prefs.getBoolean(SHOW_NOTIFICATION_BAR, true)
        set(value) = prefs.edit { putBoolean(SHOW_NOTIFICATION_BAR, value) }

    var transparentNotificationBar: Boolean
        get() = prefs.getBoolean(TRANSPARENT_NOTIFICATION_BAR, true)
        set(value) = prefs.edit { putBoolean(TRANSPARENT_NOTIFICATION_BAR, value) }

    var transparentNavigationBar: Boolean
        get() = prefs.getBoolean(TRANSPARENT_NAVIGATION_BAR, true)
        set(value) = prefs.edit { putBoolean(TRANSPARENT_NAVIGATION_BAR, value) }

    var darkStatusIcons: DarkStatusIcons
        get() {
            val saved = prefs.getString(DARK_STATUS_ICONS, null)
            return DarkStatusIcons.entries.firstOrNull { it.preferenceValue == saved } ?: DarkStatusIcons.AUTO
        }
        set(value) = prefs.edit { putString(DARK_STATUS_ICONS, value.preferenceValue) }

    val hasDarkStatusIconsChoice: Boolean
        get() = prefs.contains(DARK_STATUS_ICONS)

    val hasStatusTransparencyChoice: Boolean
        get() = prefs.contains(TRANSPARENT_NOTIFICATION_BAR)

    val hasNavigationTransparencyChoice: Boolean
        get() = prefs.contains(TRANSPARENT_NAVIGATION_BAR)

    internal companion object {
        const val SHOW_NOTIFICATION_BAR = "home_show_notification_bar"
        const val TRANSPARENT_NOTIFICATION_BAR = "home_transparent_notification_bar"
        const val TRANSPARENT_NAVIGATION_BAR = "home_transparent_navigation_bar"
        const val DARK_STATUS_ICONS = "home_dark_status_icons"
        const val THEME_MODE = "theme_mode"
        const val LOCATION_ENHANCEMENT = "theme_location_enhancement"
        const val THEME_SCHEDULE_DAY = "theme_schedule_day"
        const val THEME_SCHEDULE_NIGHT = "theme_schedule_night"
        const val SHOW_APP_NAMES = "show_app_names"
        const val SHOW_UNDO_BAR = "appearance_show_undo_bar"
        const val REDUCE_MOTION = "home_reduce_motion"
        const val SHOW_HOME_DRAG_TARGETS = "home_show_drag_targets"
        const val HOME_TOP_SHADOW = "home_top_shadow"
        const val HOME_BOTTOM_SHADOW = "home_bottom_shadow"
        const val APP_LAUNCH_ANIMATION = "home_app_launch_animation"
        const val ICON_SHAPE = "icon_shape"
        const val PALETTE = "palette"
        const val PALETTE_CUSTOM_SEED = "palette_custom_seed"
        internal const val ICON_PACK = "icon_pack"

        /** The preference value meaning system artwork, not an installed pack. */
        const val SYSTEM_ICON_PACK = "system"
    }
}
