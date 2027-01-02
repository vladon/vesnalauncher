package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.folderActionFromStorage
import dev.vladon.vesna.launcher.workspace.isValidFolderAction
import dev.vladon.vesna.launcher.workspace.toFolderActionStorage
import java.util.UUID
import kotlin.math.roundToInt

internal enum class DrawerOpening { SWIPE, ICON, OTHER }

internal class WorkspacePreferences(
    private val prefs: SharedPreferences,
    private val protectedTargets: SharedPreferences? = null,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE),
        context.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE),
    ) {
        migrateInlineTargets()
        if (!prefs.contains("gesture_defaults_initialized") || setupPending) {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            initializeDefaults(info.firstInstallTime < info.lastUpdateTime, info.firstInstallTime)
        }
    }

    private val targetStore = protectedTargets?.let { GestureTargetStore(it) { false } }

    private fun isCanonicalTargetToken(value: String): Boolean {
        if (!value.startsWith(GestureTargetStore.TOKEN_PREFIX)) return false
        val id = value.removePrefix(GestureTargetStore.TOKEN_PREFIX)
        return try {
            UUID.fromString(id).toString() == id
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun migrateInlineTargets(): Boolean = synchronized(prefs) {
        for (key in GESTURE_BINDING_KEYS) {
            val value = prefs.getString(key, null) ?: continue
            if (isCanonicalTargetToken(value) ||
                GestureAction.entries.any { it != GestureAction.JUMP_TO_PAGE && it.preferenceValue == value } ||
                (value.startsWith("jump_page:") && PageTarget.parse(value.removePrefix("jump_page:")) != null)
            ) continue

            val encoded = if (value.startsWith("target:work:")) {
                protectedTargets?.getString(value, null) ?: QUARANTINED_TARGET + value
            } else {
                QUARANTINED_TARGET + value
            }
            val existing = protectedTargets?.all?.entries?.firstOrNull {
                it.value == encoded && isCanonicalTargetToken(it.key)
            }?.key
            val token = if (existing != null) {
                if (protectedTargets?.edit()?.putString(existing, encoded)?.commit() != true) return@synchronized false
                existing
            } else {
                targetStore?.protect(encoded) ?: return@synchronized false
            }
            if (!commitBindingValue(key, token)) return@synchronized false
        }
        true
    }

    internal fun requireBackupSafe() {
        check(migrateInlineTargets()) { "Unable to protect gesture targets before backup" }
    }

    val setupPending: Boolean get() = prefs.contains(SETUP_PENDING_INSTALL)
    fun finishSetup() = prefs.edit { remove(SETUP_PENDING_INSTALL) }

    // v0.4.145 introduced both the gesture marker and the new icon geometry.
    internal fun initializeDefaults(upgradedInstall: Boolean, installTime: Long = 0L) = synchronized(prefs) {
        if (prefs.contains("gesture_defaults_initialized")) {
            // A pending choice survives process death, not an update or a restored preference file.
            if (setupPending && (upgradedInstall || prefs.getLong(SETUP_PENDING_INSTALL, -1L) != installTime)) {
                finishSetup()
            }
            return@synchronized
        }
        val editor = prefs.edit().remove(SETUP_PENDING_INSTALL)
        if (upgradedInstall && prefs.all.isNotEmpty()) {
            preserveLegacyLayout(editor)
        } else if (!upgradedInstall && prefs.all.isEmpty()) {
            putFreshDefaults(editor)
            editor.putLong(SETUP_PENDING_INSTALL, installTime)
        }
        editor.putBoolean("gesture_defaults_initialized", true).apply()
    }

    private fun preserveLegacyLayout(editor: SharedPreferences.Editor) {
        // Home visibility still gates the separate dock switch.
        if (!prefs.contains(DockPreferences.DOCK_SHOW_LABELS)) {
            editor.putBoolean(DockPreferences.DOCK_SHOW_LABELS, true)
        }
        if (!prefs.contains(HOME_PADDING_HORIZONTAL)) {
            editor.putString(HOME_PADDING_HORIZONTAL, WorkspacePadding.MEDIUM.preferenceValue)
        }
        if (!prefs.contains(HOME_PADDING_VERTICAL)) {
            editor.putString(HOME_PADDING_VERTICAL, WorkspacePadding.LARGE.preferenceValue)
        }

        // The old 80–130% settings scaled 48 dp artwork instead of 43.5 dp.
        fun convertScale(key: String) {
            val percent = prefs.getInt(key, IconScale.DEFAULT).coerceIn(80, 130)
            editor.putInt(key, (percent * 48f / 43.5f).roundToInt())
        }
        convertScale(ICON_SCALE_PERCENT)
        convertScale(DockPreferences.ICON_SCALE_PERCENT)
        convertScale(DrawerPreferences.ICON_SCALE_PERCENT)
    }

    private fun putFreshDefaults(editor: SharedPreferences.Editor) {
        editor.putInt(ICON_SCALE_PERCENT, 125)
        editor.putInt(DockPreferences.ICON_SCALE_PERCENT, 125)
        editor.putInt(DrawerPreferences.ICON_SCALE_PERCENT, 125)
        editor.putBoolean(DockPreferences.FOLLOWS_HOME_ICON_SCALE, true)
        // Once gesture presets are saved, the drawer can no longer distinguish a fresh install from a restore.
        editor.putString(DrawerPreferences.LABEL_FONT, LabelFont.CONDENSED.preferenceValue)
        editor.putString(GestureId.TWO_FINGER_SWIPE_UP.preferenceKey, GestureAction.OPEN_SETTINGS.preferenceValue)
        editor.putString(GestureId.TWO_FINGER_SWIPE_DOWN.preferenceKey, GestureAction.OPEN_SEARCH.preferenceValue)
        editor.putString(GestureId.PINCH_IN.preferenceKey, GestureAction.DESKTOP_PREVIEWS.preferenceValue)
        editor.putString(GestureId.PINCH_OUT.preferenceKey, GestureAction.RECENT_APPS.preferenceValue)
    }

    /** Only launcher preferences, never layout migration keys, hidden apps or first-run state. */
    internal fun resetSettings(): Boolean = synchronized(prefs) {
        val before = prefs.all
        val editor = prefs.edit()
        for (key in before.keys) if (isLauncherSetting(key)) editor.remove(key)
        // These defaults otherwise depend on upgrade history or an entirely empty file.
        putFreshDefaults(editor)
        editor.putBoolean("gesture_defaults_initialized", true)
            .putBoolean(LauncherSearchPreferences.FOLDERS, false)
            .putBoolean(DrawerPreferences.FOLDERS_FIRST, true)
            .putString(DrawerPreferences.TAB_BAR_PLACEMENT, DrawerTabBarPlacement.NONE.preferenceValue)
            .putString(DrawerPreferences.GRID, DrawerPreferences.DEFAULT_GRID)
            .putBoolean(DrawerPreferences.LABELS_INITIALIZED, true)
            .putBoolean(DrawerPreferences.WORK_APPS_IN_OWN_TAB, true)
        if (editor.commit()) return@synchronized true

        // Android publishes changes in memory even if writing the preference file fails.
        val rollback = prefs.edit()
        for (key in prefs.all.keys + before.keys) {
            if (!isLauncherSetting(key)) continue
            when (val value = before[key]) {
                null -> rollback.remove(key)
                is Boolean -> rollback.putBoolean(key, value)
                is Int -> rollback.putInt(key, value)
                is String -> rollback.putString(key, value)
            }
        }
        rollback.apply()
        false
    }

    private fun isLauncherSetting(key: String): Boolean = when (key) {
        DrawerPreferences.HIDDEN_APPS -> false
        LAYOUT_LOCKED, AUTO_RELOCK, PIN_NEW_APPS, HIDE_HOME_APP_NAMES, ICON_SCALE_PERCENT,
        HOME_BUTTON_MAIN_PAGE_ONLY, SWIPE_DOWN_NOTIFICATIONS_HAPTIC_ENABLED, "gesture_defaults_initialized",
        AppearancePreferences.SHOW_APP_NAMES, AppearancePreferences.SHOW_UNDO_BAR,
        AppearancePreferences.PALETTE, AppearancePreferences.PALETTE_CUSTOM_SEED,
        "notification_dots_enabled", "dock_visible", DockPreferences.DOCK_SHOW_LABELS -> true
        else -> key in GESTURE_BINDING_KEYS || SETTING_PREFIXES.any(key::startsWith)
    }

    var widgetCornerRadiusDp: Int
        get() = prefs.getInt(WIDGET_CORNER_RADIUS, DEFAULT_WIDGET_CORNER_RADIUS_DP).coerceIn(0, MAX_WIDGET_CORNER_RADIUS_DP)
        set(value) = prefs.edit { putInt(WIDGET_CORNER_RADIUS, value.coerceIn(0, MAX_WIDGET_CORNER_RADIUS_DP)) }

    var widgetOverlapOnPlacement: Boolean
        get() = prefs.getBoolean(WIDGET_OVERLAP_ON_PLACEMENT, false)
        set(value) = prefs.edit { putBoolean(WIDGET_OVERLAP_ON_PLACEMENT, value) }

    var widgetOverlapOnResize: Boolean
        get() = prefs.getBoolean(WIDGET_OVERLAP_ON_RESIZE, false)
        set(value) = prefs.edit { putBoolean(WIDGET_OVERLAP_ON_RESIZE, value) }

    var homePadding: Pair<WorkspacePadding, WorkspacePadding>
        get() = Pair(
            WorkspacePadding.fromPreference(prefs.getString(HOME_PADDING_HORIZONTAL, null)),
            WorkspacePadding.fromPreference(prefs.getString(HOME_PADDING_VERTICAL, null)),
        )
        set(value) = prefs.edit {
            putString(HOME_PADDING_HORIZONTAL, value.first.preferenceValue)
            putString(HOME_PADDING_VERTICAL, value.second.preferenceValue)
        }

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

    var searchBarAssistantEnabled: Boolean
        get() = prefs.getBoolean(SEARCH_BAR_ASSISTANT_ENABLED, true)
        set(value) = prefs.edit { putBoolean(SEARCH_BAR_ASSISTANT_ENABLED, value) }

    var homeSearchBarActions: List<HomeBarAction>
        get() {
            val saved = prefs.getString(HOME_SEARCH_BAR_ACTIONS, null)
            val actions = saved?.split(',')?.mapNotNull { name ->
                HomeBarAction.entries.firstOrNull { it.name == name }
            }?.distinct()?.toMutableList() ?: mutableListOf()
            if (searchBarAssistantEnabled) {
                if (HomeBarAction.ASSISTANT !in actions) actions.add(HomeBarAction.ASSISTANT)
            } else {
                actions.remove(HomeBarAction.ASSISTANT)
            }
            return actions
        }
        set(value) {
            val actions = value.distinct()
            prefs.edit {
                putString(HOME_SEARCH_BAR_ACTIONS, actions.joinToString(",") { it.name })
                putBoolean(SEARCH_BAR_ASSISTANT_ENABLED, HomeBarAction.ASSISTANT in actions)
            }
        }

    var homeSearchGoogleInterface: Boolean
        get() = prefs.getBoolean(HOME_SEARCH_GOOGLE_INTERFACE, false)
        set(value) = prefs.edit { putBoolean(HOME_SEARCH_GOOGLE_INTERFACE, value) }

    /** #180: the Home page transition effect (Simple by default). */
    var pageTransition: PageTransition
        get() = PageTransition.fromPreference(prefs.getString(PAGE_TRANSITION, null))
        set(value) = prefs.edit { putString(PAGE_TRANSITION, value.preferenceValue) }

    /** #174: wraps the last-page forward swipe onto the first page (off by default). */
    var pageLoop: Boolean
        get() = prefs.getBoolean(PAGE_LOOP, false)
        set(value) = prefs.edit { putBoolean(PAGE_LOOP, value) }

    /** #174: the workspace page indicator style; absent and unknown values use Line without rewriting them. */
    var pageIndicator: PageIndicator
        get() = PageIndicator.fromPreference(prefs.getString(PAGE_INDICATOR, null))
        set(value) = prefs.edit { putString(PAGE_INDICATOR, value.preferenceValue) }

    /** #181: unknown modes fall back to the retained legacy wallpaper scroll preference. */
    var wallpaperScroll: WallpaperScroll
        get() {
            val saved = prefs.getString(WALLPAPER_SCROLL_MODE, null)
            return WallpaperScroll.entries.firstOrNull {
                it.preferenceValue == saved
            } ?: if (prefs.getBoolean(WALLPAPER_SCROLL, true)) WallpaperScroll.ON else WallpaperScroll.OFF
        }
        set(value) = prefs.edit { putString(WALLPAPER_SCROLL_MODE, value.preferenceValue) }

    /**
     * #183: the action bound to a Home gesture. The swipe-down default is the
     * notification expansion (Nova's default) ONLY while the preference is
     * unset — an explicit «Не назначено» (none) persists as "none" and wins.
     */
    fun gestureBinding(gesture: GestureId): GestureAction = gestureBindingValue(gesture).action

    internal fun bindingFromPreference(value: String?): GestureBinding {
        val stored = when {
            value?.startsWith(GestureTargetStore.TOKEN_PREFIX) == true -> targetStore?.resolve(value)
            value?.startsWith("target:work:") == true -> protectedTargets?.getString(value, null)
            value?.startsWith("target:") == true -> null
            else -> return GestureBinding.fromPreference(value)
        }
        val key = (stored?.let { folderActionFromStorage(it) } as? FolderAction.App)?.key
        return GestureBinding(GestureAction.NONE, target = key, targetToken = value)
    }

    internal fun binding(gesture: GestureId?): GestureBinding =
        if (gesture == null) homeButtonBindingValue() else gestureBindingValue(gesture)

    internal fun hasUnresolvedLegacyGestureTargets(): Boolean = synchronized(prefs) {
        fun unresolved(binding: GestureBinding) = binding.isTarget && binding.target == null
        unresolved(homeButtonBindingValue()) || GestureId.ALL.any { unresolved(gestureBindingValue(it)) }
    }

    internal fun bindingSnapshot(gesture: GestureId?): String {
        val current = binding(gesture)
        return current.targetToken ?: if (current.action == GestureAction.JUMP_TO_PAGE) {
            "jump_page:${current.pageTarget!!.storageValue}"
        } else current.action.preferenceValue
    }

    internal fun forgetProtectedTarget(binding: GestureBinding) {
        binding.targetToken?.takeIf { it.startsWith("target:work:") }?.let { token ->
            protectedTargets?.edit()?.remove(token)?.commit()
        }
    }

    fun gestureBindingValue(gesture: GestureId): GestureBinding = synchronized(prefs) {
        val stored = prefs.getString(gesture.preferenceKey, null)
        // Preset binding (CAND-202 / R-GESTURE-100.1): the swipe-down expands
        // notifications while the preference is unset; an explicit
        // «Не назначено» persists and wins. An unassigned swipe-up may open
        // the drawer according to the drawer opening method (R-GESTURE-100.6).
        if (stored == null && gesture == GestureId.SWIPE_DOWN) {
            bindingFromPreference(GestureAction.EXPAND_NOTIFICATIONS.preferenceValue)
        } else {
            bindingFromPreference(stored)
        }
    }

    var swipeDownNotificationsHapticEnabled: Boolean
        get() = prefs.getBoolean(SWIPE_DOWN_NOTIFICATIONS_HAPTIC_ENABLED, true)
        set(value) {
            prefs.edit { putBoolean(SWIPE_DOWN_NOTIFICATIONS_HAPTIC_ENABLED, value) }
        }

    /** R-GESTURE-100.6: whether swipe-up opens the app drawer as a fallback
     * when no action is assigned to it. */
    var drawerOpensBySwipe: Boolean
        get() = prefs.getBoolean(DRAWER_OPENS_BY_SWIPE, true)
        set(value) {
            drawerOpening = if (value) DrawerOpening.SWIPE else DrawerOpening.OTHER
        }

    var drawerOpening: DrawerOpening
        get() = when {
            drawerOpensBySwipe -> DrawerOpening.SWIPE
            prefs.getBoolean(DRAWER_OPENS_BY_ICON, false) -> DrawerOpening.ICON
            else -> DrawerOpening.OTHER
        }
        set(value) = prefs.edit {
            putBoolean(DRAWER_OPENS_BY_SWIPE, value == DrawerOpening.SWIPE)
            if (value == DrawerOpening.ICON) putBoolean(DRAWER_OPENS_BY_ICON, true)
            else remove(DRAWER_OPENS_BY_ICON)
        }

    var drawerSwipeHaptic: Boolean
        get() = prefs.getBoolean(DRAWER_SWIPE_HAPTIC, true)
        set(value) = prefs.edit { putBoolean(DRAWER_SWIPE_HAPTIC, value) }

    var drawerSwipeIndicator: Boolean
        get() = prefs.getBoolean(DRAWER_SWIPE_INDICATOR, false)
        set(value) = prefs.edit { putBoolean(DRAWER_SWIPE_INDICATOR, value) }

    /** R-GESTURE-100.5: the action bound to the device Home button. */
    var homeButtonBinding: GestureAction
        get() = homeButtonBindingValue().action
        set(value) {
            require(value != GestureAction.JUMP_TO_PAGE) { "Jump to page requires a target" }
            setActionBinding(null, value)
        }

    fun homeButtonBindingValue(): GestureBinding = synchronized(prefs) {
        bindingFromPreference(prefs.getString(HOME_BUTTON_ACTION, GestureAction.OPEN_SEARCH.preferenceValue))
    }

    /** R-GESTURE-100.5: the Home button acts only on the main home page. */
    var homeButtonMainPageOnly: Boolean
        get() = prefs.getBoolean(HOME_BUTTON_MAIN_PAGE_ONLY, true)
        set(value) {
            prefs.edit { putBoolean(HOME_BUTTON_MAIN_PAGE_ONLY, value) }
        }
    fun setGestureBinding(gesture: GestureId, action: GestureAction) {
        require(action != GestureAction.JUMP_TO_PAGE) { "Jump to page requires a target" }
        setActionBinding(gesture, action)
    }

    private fun commitBindingValue(key: String, value: String): Boolean {
        val hadValue = prefs.contains(key)
        val previous = prefs.getString(key, null)
        if (prefs.edit().putString(key, value).commit()) return true
        val restore = prefs.edit()
        if (hadValue) restore.putString(key, previous) else restore.remove(key)
        restore.apply()
        return false
    }

    internal fun setActionBinding(gesture: GestureId?, action: GestureAction, expected: GestureBinding? = null): Boolean {
        require(action != GestureAction.JUMP_TO_PAGE) { "Jump to page requires a target" }
        synchronized(prefs) {
            val current = binding(gesture)
            if (expected != null && !current.sameSelectionAs(expected)) return false
            val success = commitBindingValue(gesture?.preferenceKey ?: HOME_BUTTON_ACTION, action.preferenceValue)
            if (success) forgetProtectedTarget(current)
            return success
        }
    }

    internal fun setTargetBinding(gesture: GestureId?, target: AppKey, expected: GestureBinding): Boolean {
        val folderAction = FolderAction.App(target)
        require(folderAction.isValidFolderAction()) { "Invalid app target" }
        synchronized(prefs) {
            val current = binding(gesture)
            if (!current.sameSelectionAs(expected)) return false
            val token = targetStore?.protect(folderAction.toFolderActionStorage()!!) ?: return false
            val success = commitBindingValue(gesture?.preferenceKey ?: HOME_BUTTON_ACTION, token)
            if (success) forgetProtectedTarget(current)
            return success
        }
    }

    fun setJumpPageBinding(gesture: GestureId?, target: PageTarget, expected: GestureBinding? = null): Boolean {
        synchronized(prefs) {
            val current = binding(gesture)
            if (expected != null && !current.sameSelectionAs(expected)) return false
            val success = commitBindingValue(
                gesture?.preferenceKey ?: HOME_BUTTON_ACTION,
                "${GestureAction.JUMP_TO_PAGE.preferenceValue}:${target.storageValue}",
            )
            if (success) forgetProtectedTarget(current)
            return success
        }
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

    var labelShadow: Boolean
        get() = prefs.getBoolean(LABEL_SHADOW, true)
        set(value) = prefs.edit { putBoolean(LABEL_SHADOW, value) }

    var labelSingleLine: Boolean
        get() = prefs.getBoolean(LABEL_SINGLE_LINE, true)
        set(value) = prefs.edit { putBoolean(LABEL_SINGLE_LINE, value) }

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
            return HomeOrientation.entries.firstOrNull { it.preferenceValue == saved } ?: HomeOrientation.PORTRAIT
        }
        set(value) = prefs.edit { putString(HOME_ORIENTATION, value.preferenceValue) }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val SETUP_PENDING_INSTALL = "setup_pending_install"
        private const val QUARANTINED_TARGET = "quarantined:"
        private val GESTURE_BINDING_KEYS = GestureId.ALL.map { it.preferenceKey } + HOME_BUTTON_ACTION
        private val SETTING_PREFIXES = listOf(
            "home_", "dock_icon_", DockPreferences.BACKGROUND_KEY_PREFIX, DockPreferences.PADDING_KEY_PREFIX,
            "drawer_", "folder_", "launcher_search_", "feed_", "popup_", "badge_", "theme_", "icon_", "style_",
        )

        internal fun requireBackupSafe(context: Context) {
            WorkspacePreferences(
                context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE),
                context.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE),
            ).requireBackupSafe()
        }

        const val WIDGET_CORNER_RADIUS = "home_widget_corner_radius"
        const val WIDGET_OVERLAP_ON_PLACEMENT = "home_widget_overlap_on_placement"
        const val WIDGET_OVERLAP_ON_RESIZE = "home_widget_overlap_on_resize"
        const val DEFAULT_WIDGET_CORNER_RADIUS_DP = 16
        const val MAX_WIDGET_CORNER_RADIUS_DP = 28
        const val HOME_PADDING_HORIZONTAL = "home_padding_horizontal"
        const val HOME_PADDING_VERTICAL = "home_padding_vertical"
        const val LAYOUT_LOCKED = "workspace_layout_locked"
        const val DRAWER_OPENS_BY_SWIPE = "drawer_opens_by_swipe"
        const val DRAWER_OPENS_BY_ICON = "drawer_opens_by_icon"
        const val DRAWER_SWIPE_HAPTIC = "drawer_swipe_haptic"
        const val DRAWER_SWIPE_INDICATOR = "drawer_swipe_indicator"
        private const val SWIPE_DOWN_NOTIFICATIONS_HAPTIC_ENABLED = "gesture_swipe_down_notifications_haptic_enabled"
        const val HOME_BUTTON_ACTION = "gesture_home_button"
        private const val HOME_BUTTON_MAIN_PAGE_ONLY = "gesture_home_button_main_page_only"
        private const val PIN_NEW_APPS = "workspace_pin_new_apps"
        private const val HIDE_HOME_APP_NAMES = "workspace_hide_app_names"
        private const val ICON_SCALE_PERCENT = "workspace_icon_scale_percent"
        private const val HOME_ORIENTATION = "home_orientation"

        /** #177: whether an unlocked session relocks after an app launch or the screen turning off. */
        const val AUTO_RELOCK = "workspace_auto_relock"
        const val SEARCH_BAR_PLACEMENT = "home_search_bar_placement"
        const val SEARCH_BAR_ASSISTANT_ENABLED = "home_search_bar_assistant_enabled"
        const val HOME_SEARCH_BAR_ACTIONS = "home_search_bar_actions"
        const val HOME_SEARCH_GOOGLE_INTERFACE = "home_search_google_interface"
        const val PAGE_TRANSITION = "home_page_transition"
        const val PAGE_LOOP = "home_page_loop"
        const val PAGE_INDICATOR = "home_page_indicator"
        const val WALLPAPER_SCROLL = "home_wallpaper_scroll"
        const val WALLPAPER_SCROLL_MODE = "home_wallpaper_scroll_mode"
        const val LABEL_FONT_SCALE_PERCENT = "home_label_font_scale_percent"
        const val LABEL_FONT = "home_label_font"
        const val LABEL_SHADOW = "home_label_shadow"
        const val LABEL_SINGLE_LINE = "home_label_single_line"
    }
}

internal enum class WallpaperScroll(val preferenceValue: String, @StringRes val label: Int) {
    ON("on", R.string.settings_wallpaper_scroll_on),
    OFF("off", R.string.settings_wallpaper_scroll_off),
    REVERSE("reverse", R.string.settings_wallpaper_scroll_reverse),
}

internal enum class WorkspacePadding(val preferenceValue: String, val dp: Int, @StringRes val title: Int) {
    NONE("none", 0, R.string.settings_padding_none),
    SMALL("small", 4, R.string.settings_padding_small),
    MEDIUM("medium", 8, R.string.settings_padding_medium),
    MEDIUM_12("medium_12", 12, R.string.settings_padding_medium),
    LARGE_16("large_16", 16, R.string.settings_padding_large),
    LARGE("large", 24, R.string.settings_padding_large);

    companion object {
        fun fromPreference(value: String?): WorkspacePadding = entries.firstOrNull { it.preferenceValue == value } ?: NONE
    }
}
