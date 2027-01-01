package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey

/** How the app drawer arranges apps while browsing; stored by stable name, not ordinal. */
internal enum class DrawerLayoutMode(@StringRes val title: Int, val preferenceValue: String) {
    GRID(R.string.settings_drawer_layout_grid, "grid"),
    LIST(R.string.settings_drawer_layout_list, "list"),
    PAGED(R.string.settings_drawer_layout_paged, "paged"),
}

internal enum class DrawerTransition(@StringRes val title: Int, val preferenceValue: String) {
    ZOOM(R.string.settings_drawer_transition_zoom, "zoom"),
    SLIDE_UP(R.string.settings_drawer_transition_slide_up, "slide_up"),
    FADE(R.string.settings_drawer_transition_fade, "fade");

    companion object {
        const val ZOOM_START_SCALE = 0.85f
    }
}

internal enum class DrawerTabBarPlacement(@StringRes val title: Int, val preferenceValue: String) {
    NONE(R.string.settings_drawer_tab_bar_none, "none"),
    TOP(R.string.settings_drawer_tab_bar_top, "top"),
    BOTTOM(R.string.settings_drawer_tab_bar_bottom, "bottom"),
}

internal fun isPullToSearchAvailable(placement: DrawerTabBarPlacement, mode: LauncherSearchMode): Boolean =
    placement == DrawerTabBarPlacement.NONE || mode == LauncherSearchMode.WINDOW

internal data class DrawerLabelStyle(
    val visible: Boolean = true,
    val fontScalePercent: Int = LabelFontScale.DEFAULT,
    val font: LabelFont = LabelFont.CONDENSED,
    val shadow: Boolean = false,
    val singleLine: Boolean = true,
)

internal data class DrawerGrid(
    val portraitRows: Int = 6,
    val portraitColumns: Int = 5,
    val landscapeRows: Int = 5,
    val landscapeColumns: Int = 6,
) {
    fun rows(landscape: Boolean) = if (landscape) landscapeRows else portraitRows
    fun columns(landscape: Boolean) = if (landscape) landscapeColumns else portraitColumns
}

/** Only drawer browsing consumes these keys; the launcher catalogue stays intact. */
internal class DrawerPreferences(
    context: Context,
    private val upgradedInstall: (() -> Boolean)? = null,
) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)

    init {
        initializeGrid()
        initializeLabelStyle()
        initializeWorkTab()
    }

    private fun initializeWorkTab() = synchronized(prefs) {
        if (!prefs.contains(WORK_APPS_IN_OWN_TAB)) {
            // The retired key has no release marker, so it cannot prove it was still in use.
            prefs.edit {
                putBoolean(WORK_APPS_IN_OWN_TAB, true)
                remove(LEGACY_WORK_TAB)
            }
        }
    }

    private fun initializeGrid() = synchronized(prefs) {
        if (!prefs.contains(GRID)) {
            val wasUpdated = upgradedInstall?.invoke() ?: run {
                val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
                info.firstInstallTime < info.lastUpdateTime
            }
            val legacy = wasUpdated || prefs.contains(LABELS_INITIALIZED) || prefs.contains(LAYOUT_MODE)
            prefs.edit { putString(GRID, if (legacy) "auto" else DEFAULT_GRID) }
        }
    }

    private fun initializeLabelStyle() = synchronized(prefs) {
        if (!prefs.contains(LABELS_INITIALIZED)) {
            val hasLegacyState = prefs.all.keys.any {
                it != DockPreferences.FOLLOWS_HOME_ICON_SCALE && it != GRID && it != WORK_APPS_IN_OWN_TAB
            }
            val wasUpdated = upgradedInstall?.invoke() ?: run {
                val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
                info.firstInstallTime < info.lastUpdateTime
            }
            prefs.edit {
                if (!prefs.contains(LABEL_VISIBLE)) {
                    putBoolean(LABEL_VISIBLE, prefs.getBoolean(AppearancePreferences.SHOW_APP_NAMES, true))
                }
                if (!prefs.contains(LABEL_FONT_SCALE_PERCENT)) {
                    putInt(LABEL_FONT_SCALE_PERCENT, LabelFontScale.DEFAULT)
                }
                if (!prefs.contains(LABEL_FONT)) {
                    val font = when {
                        !hasLegacyState && !wasUpdated -> LabelFont.CONDENSED
                        layoutMode == DrawerLayoutMode.LIST -> LabelFont.INTER_REGULAR
                        else -> LabelFont.INTER_MEDIUM
                    }
                    putString(LABEL_FONT, font.preferenceValue)
                }
                if (!prefs.contains(LABEL_SHADOW)) putBoolean(LABEL_SHADOW, false)
                if (!prefs.contains(LABEL_SINGLE_LINE)) putBoolean(LABEL_SINGLE_LINE, true)
                putBoolean(LABELS_INITIALIZED, true)
            }
        }
    }

    var grid: DrawerGrid?
        get() {
            val saved = prefs.getString(GRID, null) ?: return null
            if (saved == "auto") return null
            val values = saved.split(',').map { it.toIntOrNull() ?: return null }
            if (values.size != 4 || values.any { it !in 1..12 }) return null
            return DrawerGrid(values[0], values[1], values[2], values[3])
        }
        set(value) {
            require(value == null || listOf(
                value.portraitRows, value.portraitColumns, value.landscapeRows, value.landscapeColumns,
            ).all { it in 1..12 })
            prefs.edit {
                putString(GRID, value?.let {
                    listOf(it.portraitRows, it.portraitColumns, it.landscapeRows, it.landscapeColumns).joinToString(",")
                } ?: "auto")
            }
        }

    var tabBarPlacement: DrawerTabBarPlacement
        get() = synchronized(prefs) {
            val saved = prefs.getString(TAB_BAR_PLACEMENT, null)
            if (saved != null) {
                DrawerTabBarPlacement.entries.firstOrNull { it.preferenceValue == saved }
                    ?: DrawerTabBarPlacement.NONE
            } else {
                val isUpgrade = upgradedInstall?.invoke() ?: run {
                    val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
                    info.firstInstallTime < info.lastUpdateTime
                }
                val placement = if (isUpgrade) DrawerTabBarPlacement.TOP else DrawerTabBarPlacement.NONE
                prefs.edit { putString(TAB_BAR_PLACEMENT, placement.preferenceValue) }
                placement
            }
        }
        set(value) = synchronized(prefs) {
            prefs.edit { putString(TAB_BAR_PLACEMENT, value.preferenceValue) }
        }

    fun showTabBarForFirstCustomTab() = synchronized(prefs) {
        if (tabBarPlacement == DrawerTabBarPlacement.NONE) {
            tabBarPlacement = DrawerTabBarPlacement.TOP
        }
    }

    var workAppsInOwnTab: Boolean
        get() = prefs.getBoolean(WORK_APPS_IN_OWN_TAB, true)
        set(value) = prefs.edit { putBoolean(WORK_APPS_IN_OWN_TAB, value) }

    var foldersFirst: Boolean
        get() {
            if (prefs.contains(FOLDERS_FIRST)) return prefs.getBoolean(FOLDERS_FIRST, true)
            val isUpgrade = upgradedInstall?.invoke() ?: appContext.packageManager
                .getPackageInfo(appContext.packageName, 0)
                .let { it.firstInstallTime < it.lastUpdateTime }
            val foldersFirst = !isUpgrade
            prefs.edit { putBoolean(FOLDERS_FIRST, foldersFirst) }
            return foldersFirst
        }
        set(value) = prefs.edit { putBoolean(FOLDERS_FIRST, value) }

    var layoutMode: DrawerLayoutMode
        get() {
            val saved = prefs.getString(LAYOUT_MODE, null)
            return DrawerLayoutMode.entries.firstOrNull { it.preferenceValue == saved } ?: DrawerLayoutMode.GRID
        }
        set(value) = prefs.edit { putString(LAYOUT_MODE, value.preferenceValue) }

    var transition: DrawerTransition
        get() {
            val saved = prefs.getString(TRANSITION, null)
            return DrawerTransition.entries.firstOrNull { it.preferenceValue == saved } ?: DrawerTransition.SLIDE_UP
        }
        set(value) = prefs.edit { putString(TRANSITION, value.preferenceValue) }

    var infiniteScroll: Boolean
        get() = prefs.getBoolean(INFINITE_SCROLL, false)
        set(value) = prefs.edit { putBoolean(INFINITE_SCROLL, value) }

    var pageTransition: PageTransition
        get() = PageTransition.fromPreference(prefs.getString(PAGE_TRANSITION, null))
        set(value) = prefs.edit { putString(PAGE_TRANSITION, value.preferenceValue) }

    var searchBarPlacement: DrawerTabBarPlacement
        get() {
            val saved = prefs.getString(SEARCH_BAR_PLACEMENT, null)
            return DrawerTabBarPlacement.entries.firstOrNull { it.preferenceValue == saved } ?: DrawerTabBarPlacement.TOP
        }
        set(value) = prefs.edit { putString(SEARCH_BAR_PLACEMENT, value.preferenceValue) }

    var pullToSearch: Boolean
        get() = prefs.getBoolean(PULL_TO_SEARCH, false)
        set(value) = prefs.edit { putBoolean(PULL_TO_SEARCH, value) }

    var barOptions: DrawerBarOptions
        get() = DrawerBarOptions.decode(prefs.getString(BAR_OPTIONS, null))
        set(value) = prefs.edit {
            if (value == DrawerBarOptions.Default) remove(BAR_OPTIONS)
            else putString(BAR_OPTIONS, value.encode())
        }

    var searchAppearance: DrawerSearchAppearance
        get() = DrawerSearchAppearance.decode(prefs.getString(SEARCH_APPEARANCE, null))
        set(value) = prefs.edit {
            if (value == DrawerSearchAppearance.Default) remove(SEARCH_APPEARANCE)
            else putString(SEARCH_APPEARANCE, value.encode())
        }

    var showFrequentApps: Boolean
        get() = prefs.getBoolean(SHOW_FREQUENT_APPS, true)
        set(value) = prefs.edit { putBoolean(SHOW_FREQUENT_APPS, value) }

    var showFrequentShortcuts: Boolean
        get() = prefs.getBoolean(SHOW_FREQUENT_SHORTCUTS, true)
        set(value) = prefs.edit { putBoolean(SHOW_FREQUENT_SHORTCUTS, value) }

    var fastScrollbar: Boolean
        get() = prefs.getBoolean(FAST_SCROLLBAR, true)
        set(value) = prefs.edit { putBoolean(FAST_SCROLLBAR, value) }

    var closeOnLaunch: Boolean
        get() = prefs.getBoolean(CLOSE_ON_LAUNCH, false)
        set(value) = prefs.edit { putBoolean(CLOSE_ON_LAUNCH, value) }

    var rememberPosition: Boolean
        get() = prefs.getBoolean(REMEMBER_POSITION, false)
        set(value) = prefs.edit { putBoolean(REMEMBER_POSITION, value) }

    /** Off by default: only this option brings the keyboard up with the drawer. */
    var keyboardOnOpen: Boolean
        get() = prefs.getBoolean(KEYBOARD_ON_OPEN, false)
        set(value) = prefs.edit { putBoolean(KEYBOARD_ON_OPEN, value) }

    /** Off by default: search actions for other apps appear only on an explicit tap. */
    var externalSearchActions: Boolean
        get() = prefs.getBoolean(EXTERNAL_SEARCH_ACTIONS, false)
        set(value) = prefs.edit { putBoolean(EXTERNAL_SEARCH_ACTIONS, value) }

    /** Notification badge dots (#200); dots render only with the listener granted. */
    val notificationDots: Boolean
        get() = prefs.getBoolean(NOTIFICATION_DOTS, false)

    var background: DrawerBackgroundMode
        get() {
            val saved = prefs.getString(BACKGROUND, null)
            return DrawerBackgroundMode.entries.firstOrNull { it.preferenceValue == saved } ?: DrawerBackgroundMode.THEME
        }
        set(value) = prefs.edit { putString(BACKGROUND, value.preferenceValue) }

    /** The drawer's own artwork size, kept for when it stops following Home. */
    var iconScalePercent: Int
        get() = prefs.getInt(ICON_SCALE_PERCENT, IconScale.DEFAULT).coerceIn(IconScale.DRAWER_MIN, IconScale.DRAWER_MAX)
        set(value) = prefs.edit { putInt(ICON_SCALE_PERCENT, value) }

    /** On by default, which keeps the drawer looking as it did before the setting existed. */
    var followsHomeIconScale: Boolean
        get() = prefs.getBoolean(FOLLOWS_HOME_ICON_SCALE, true)
        set(value) = prefs.edit { putBoolean(FOLLOWS_HOME_ICON_SCALE, value) }

    var labelStyle: DrawerLabelStyle
        get() = DrawerLabelStyle(
            visible = prefs.getBoolean(LABEL_VISIBLE, true),
            fontScalePercent = LabelFontScale.coerce(prefs.getInt(LABEL_FONT_SCALE_PERCENT, LabelFontScale.DEFAULT)),
            font = LabelFont.fromPreference(prefs.getString(LABEL_FONT, null)),
            shadow = prefs.getBoolean(LABEL_SHADOW, false),
            singleLine = prefs.getBoolean(LABEL_SINGLE_LINE, true),
        )
        set(value) = prefs.edit {
            putBoolean(LABEL_VISIBLE, value.visible)
            putInt(LABEL_FONT_SCALE_PERCENT, LabelFontScale.coerce(value.fontScalePercent))
            putString(LABEL_FONT, value.font.preferenceValue)
            putBoolean(LABEL_SHADOW, value.shadow)
            putBoolean(LABEL_SINGLE_LINE, value.singleLine)
        }

    var hiddenApps: Set<AppKey>
        get() = prefs.getStringSet(HIDDEN_APPS, null)?.mapNotNullTo(HashSet(), ::parseDrawerKey).orEmpty()
        set(value) {
            require(value.all {
                it.shortcutId == null && it.packageName.isNotEmpty() && it.className.isNotEmpty() &&
                    '/' !in it.packageName && '/' !in it.className
            }) { "Hidden apps must be ordinary activity keys with nonempty package and class names without '/'" }
            prefs.edit {
                putStringSet(HIDDEN_APPS, value.mapTo(HashSet(value.size), AppKey::drawerPreferenceKey))
            }
        }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    companion object {
        internal const val WORK_APPS_IN_OWN_TAB = "drawer_work_apps_in_own_tab"
        private const val LEGACY_WORK_TAB = "drawer_work_tab"
        internal const val FOLDERS_FIRST = "drawer_folders_first"
        internal const val GRID = "drawer_grid"
        internal const val DEFAULT_GRID = "6,5,5,6"
        internal const val LABELS_INITIALIZED = "drawer_labels_initialized"
        internal const val LABEL_VISIBLE = "drawer_label_visible"
        internal const val LABEL_FONT_SCALE_PERCENT = "drawer_label_font_scale_percent"
        internal const val LABEL_FONT = "drawer_label_font"
        internal const val LABEL_SHADOW = "drawer_label_shadow"
        internal const val LABEL_SINGLE_LINE = "drawer_label_single_line"
        private const val CLOSE_ON_LAUNCH = "drawer_close_on_launch"
        internal const val HIDDEN_APPS = "drawer_hidden_apps"
        internal const val SHOW_FREQUENT_APPS = "drawer_show_frequent_apps"
        internal const val SHOW_FREQUENT_SHORTCUTS = "drawer_show_frequent_shortcuts"
        internal const val FAST_SCROLLBAR = "drawer_fast_scrollbar"
        private const val KEYBOARD_ON_OPEN = "drawer_keyboard_on_open"
        private const val EXTERNAL_SEARCH_ACTIONS = "drawer_external_search_actions"
        internal const val FOLLOWS_HOME_ICON_SCALE = "drawer_icon_follows_home_icon_scale"
        internal const val ICON_SCALE_PERCENT = "drawer_icon_scale_percent"
        private const val LAYOUT_MODE = "drawer_layout_mode"
        internal const val TRANSITION = "drawer_transition"
        internal const val INFINITE_SCROLL = "drawer_infinite_scroll"
        internal const val PAGE_TRANSITION = "drawer_page_transition"
        internal const val SEARCH_BAR_PLACEMENT = "drawer_search_bar_placement"
        internal const val PULL_TO_SEARCH = "drawer_pull_to_search"
        internal const val SEARCH_APPEARANCE = "drawer_search_appearance"
        internal const val BAR_OPTIONS = "drawer_search_bar_options"
        internal const val TAB_BAR_PLACEMENT = "drawer_tab_bar_placement"
        private const val REMEMBER_POSITION = "drawer_remember_position"
        private const val NOTIFICATION_DOTS = "notification_dots_enabled"
        private const val BACKGROUND = "drawer_background"
    }
}

internal fun AppKey.drawerPreferenceKey(): String = "$userSerial/$packageName/$className"

private fun parseDrawerKey(value: String): AppKey? {
    val parts = value.split('/')
    if (parts.size != 3 || parts[1].isEmpty() || parts[2].isEmpty()) return null
    val serial = parts[0].toLongOrNull() ?: return null
    return AppKey(parts[1], parts[2], serial)
}
