package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

internal class FeedPreferences(val values: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE))

    var showBeforeFirstPage: Boolean
        get() = values.getBoolean(SHOW_BEFORE_FIRST_PAGE, true)
        set(value) = values.edit { putBoolean(SHOW_BEFORE_FIRST_PAGE, value) }

    var edgeSwipe: Boolean
        get() = values.getBoolean(EDGE_SWIPE, false)
        set(value) = values.edit { putBoolean(EDGE_SWIPE, value) }

    var showFrequentApps: Boolean
        get() = values.getBoolean(SHOW_FREQUENT_APPS, true)
        set(value) = values.edit { putBoolean(SHOW_FREQUENT_APPS, value) }

    var frequentAppRows: Int
        get() = values.getInt(FREQUENT_APP_ROWS, 1).coerceIn(1, 3)
        set(value) = values.edit { putInt(FREQUENT_APP_ROWS, value.coerceIn(1, 3)) }

    var showFrequentShortcuts: Boolean
        get() = values.getBoolean(SHOW_FREQUENT_SHORTCUTS, true)
        set(value) = values.edit { putBoolean(SHOW_FREQUENT_SHORTCUTS, value) }

    var suggestedShortcutRows: Int
        get() = values.getInt(SUGGESTED_SHORTCUT_ROWS, 1).coerceIn(1, 3)
        set(value) = values.edit { putInt(SUGGESTED_SHORTCUT_ROWS, value.coerceIn(1, 3)) }

    var showKeyboardOnOpen: Boolean
        get() = values.getBoolean(SHOW_KEYBOARD_ON_OPEN, false)
        set(value) = values.edit { putBoolean(SHOW_KEYBOARD_ON_OPEN, value) }

    companion object {
        const val SHOW_BEFORE_FIRST_PAGE = "feed_show_before_first_page"
        const val EDGE_SWIPE = "feed_edge_swipe"
        const val SHOW_FREQUENT_APPS = "feed_show_frequent_apps"
        const val FREQUENT_APP_ROWS = "feed_frequent_app_rows"
        const val SHOW_FREQUENT_SHORTCUTS = "feed_show_frequent_shortcuts"
        const val SUGGESTED_SHORTCUT_ROWS = "feed_suggested_shortcut_rows"
        const val SHOW_KEYBOARD_ON_OPEN = "feed_show_keyboard_on_open"
    }
}
