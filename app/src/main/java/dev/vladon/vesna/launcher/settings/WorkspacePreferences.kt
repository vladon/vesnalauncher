package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

internal class WorkspacePreferences(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE))

    var layoutLocked: Boolean
        get() = prefs.getBoolean(LAYOUT_LOCKED, false)
        set(value) = prefs.edit { putBoolean(LAYOUT_LOCKED, value) }

    var pinNewApps: Boolean
        get() = prefs.getBoolean(PIN_NEW_APPS, false)
        set(value) = prefs.edit { putBoolean(PIN_NEW_APPS, value) }

    /**
     * #177: whether an unlocked session relocks after launching an app or
     * turning the display off. On by default; the stored layout lock itself
     * is never touched by the relock.
     */
    var autoRelock: Boolean
        get() = prefs.getBoolean(WorkspacePreferences.AUTO_RELOCK, true)
        set(value) = prefs.edit { putBoolean(WorkspacePreferences.AUTO_RELOCK, value) }

    /**
     * #186: placement of the optional persistent search bar on Home.
     */
    var searchBarPlacement: HomeSearchBarPlacement
        get() = HomeSearchBarPlacement.fromPreference(prefs.getString(SEARCH_BAR_PLACEMENT, null))
        set(value) = prefs.edit { putString(SEARCH_BAR_PLACEMENT, value.preferenceValue) }

    /** #180: the Home page transition effect (Instant by default). */
    var pageTransition: PageTransition
        get() = PageTransition.fromPreference(prefs.getString(PAGE_TRANSITION, null))
        set(value) = prefs.edit { putString(PAGE_TRANSITION, value.preferenceValue) }

    /** #174: wraps the last-page forward swipe onto the first page (off by default). */
    var pageLoop: Boolean
        get() = prefs.getBoolean(PAGE_LOOP, false)
        set(value) = prefs.edit { putBoolean(PAGE_LOOP, value) }

    /** #174: the workspace page indicator style (today's counter dots by default). */
    var pageIndicator: PageIndicator
        get() = PageIndicator.fromPreference(prefs.getString(PAGE_INDICATOR, null))
        set(value) = prefs.edit { putString(PAGE_INDICATOR, value.preferenceValue) }

    /** #181: scrolls the wallpaper with the pages (on by default, Nova's default). */
    var wallpaperScroll: Boolean
        get() = prefs.getBoolean(WALLPAPER_SCROLL, true)
        set(value) = prefs.edit { putBoolean(WALLPAPER_SCROLL, value) }

    /**
     * #183: the action bound to a Home gesture. The swipe-down default is the
     * notification expansion (Nova's default) ONLY while the preference is
     * unset — an explicit «Не назначено» (none) persists as "none" and wins.
     */
    fun gestureBinding(gesture: GestureId): GestureAction {
        val stored = prefs.getString(gesture.preferenceKey, null)
        // Preset binding (CAND-202 / R-GESTURE-100.1): the swipe-down expands
        // notifications while the preference is unset; an explicit
        // «Не назначено» persists and wins. The swipe-up is gated by the
        // drawer-open toggle (R-GESTURE-100.6) before this lookup.
        if (stored == null && gesture == GestureId.SWIPE_DOWN) {
            return GestureAction.EXPAND_NOTIFICATIONS
        }
        return GestureAction.fromPreference(stored)
    }

    /** R-GESTURE-100.6: whether the swipe-up opens the app drawer (independent
     * of the gesture-assignment catalog). */
    var drawerOpensBySwipe: Boolean
        get() = prefs.getBoolean(DRAWER_OPENS_BY_SWIPE, true)
        set(value) {
            prefs.edit { putBoolean(DRAWER_OPENS_BY_SWIPE, value) }
        }

    /** R-GESTURE-100.5: the action bound to the device Home button. */
    var homeButtonBinding: GestureAction
        get() = GestureAction.fromPreference(prefs.getString(HOME_BUTTON_ACTION, null))
        set(value) {
            prefs.edit { putString(HOME_BUTTON_ACTION, value.preferenceValue) }
        }

    /** R-GESTURE-100.5: the Home button acts only on the main home page. */
    var homeButtonMainPageOnly: Boolean
        get() = prefs.getBoolean(HOME_BUTTON_MAIN_PAGE_ONLY, true)
        set(value) {
            prefs.edit { putBoolean(HOME_BUTTON_MAIN_PAGE_ONLY, value) }
        }
    fun setGestureBinding(gesture: GestureId, action: GestureAction) {
        prefs.edit { putString(gesture.preferenceKey, action.preferenceValue) }
    }

    /**
     * #173: Home and dock label size, as a percent of the default text.
     */
    var labelFontScalePercent: Int
        get() = LabelFontScale.coerce(prefs.getInt(LABEL_FONT_SCALE_PERCENT, LabelFontScale.DEFAULT))
        set(value) = prefs.edit { putInt(LABEL_FONT_SCALE_PERCENT, LabelFontScale.coerce(value)) }

    /**
     * #173: Home and dock label font face.
     */
    var labelFont: LabelFont
        get() = LabelFont.fromPreference(prefs.getString(LABEL_FONT, null))
        set(value) = prefs.edit { putString(LABEL_FONT, value.preferenceValue) }

    var hideHomeAppNames: Boolean
        get() = prefs.getBoolean(HIDE_HOME_APP_NAMES, false)
        set(value) = prefs.edit { putBoolean(HIDE_HOME_APP_NAMES, value) }

    /** Home icon artwork as a percentage of the default; cells and labels are not scaled. */
    var iconScalePercent: Int
        get() = IconScale.coerce(prefs.getInt(ICON_SCALE_PERCENT, IconScale.DEFAULT))
        set(value) = prefs.edit { putInt(ICON_SCALE_PERCENT, value) }

    /** Whether the Home window follows the device rotation or stays portrait. */
    var orientation: HomeOrientation
        get() {
            val saved = prefs.getString(HOME_ORIENTATION, null)
            return HomeOrientation.entries.firstOrNull { it.preferenceValue == saved } ?: HomeOrientation.SYSTEM
        }
        set(value) = prefs.edit { putString(HOME_ORIENTATION, value.preferenceValue) }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val LAYOUT_LOCKED = "workspace_layout_locked"
        private const val DRAWER_OPENS_BY_SWIPE = "drawer_opens_by_swipe"
        private const val HOME_BUTTON_ACTION = "gesture_home_button"
        private const val HOME_BUTTON_MAIN_PAGE_ONLY = "gesture_home_button_main_page_only"
        private const val PIN_NEW_APPS = "workspace_pin_new_apps"
        private const val HIDE_HOME_APP_NAMES = "workspace_hide_app_names"
        private const val ICON_SCALE_PERCENT = "workspace_icon_scale_percent"
        private const val HOME_ORIENTATION = "home_orientation"

        /** #177: whether an unlocked session relocks after an app launch or the screen turning off. */
        const val AUTO_RELOCK = "workspace_auto_relock"
        const val SEARCH_BAR_PLACEMENT = "home_search_bar_placement"
        const val PAGE_TRANSITION = "home_page_transition"
        const val PAGE_LOOP = "home_page_loop"
        const val PAGE_INDICATOR = "home_page_indicator"
        const val WALLPAPER_SCROLL = "home_wallpaper_scroll"
        const val LABEL_FONT_SCALE_PERCENT = "home_label_font_scale_percent"
        const val LABEL_FONT = "home_label_font"
    }
}
