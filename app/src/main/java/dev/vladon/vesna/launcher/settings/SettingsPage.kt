package dev.vladon.vesna.launcher.settings

import android.content.Intent
import androidx.annotation.StringRes
import dev.vladon.vesna.launcher.R

internal enum class SettingsPage(private val path: String?, @StringRes val title: Int, val styleSurface: StyleSurface? = null) {
    ROOT("/", R.string.menu_launcher_settings),
    BACKUP_RESTORE("/backup-restore", R.string.settings_backup_restore),
    STYLE(null, R.string.settings_tab_style),
    STYLE_SETTINGS(null, R.string.menu_launcher_settings, StyleSurface.SETTINGS),
    STYLE_HOME(null, R.string.settings_home_screen, StyleSurface.HOME),
    STYLE_HOME_SEARCH(null, R.string.settings_style_home_search, StyleSurface.HOME_SEARCH),
    STYLE_DRAWER(null, R.string.settings_app_drawer, StyleSurface.DRAWER),
    STYLE_DRAWER_SEARCH(null, R.string.settings_style_drawer_search, StyleSurface.DRAWER_SEARCH),
    STYLE_FEED("/feed/colors", R.string.feed_settings_title, StyleSurface.FEED),
    STYLE_FEED_SEARCH(null, R.string.settings_style_feed_search, StyleSurface.FEED_SEARCH),
    STYLE_FOLDERS(null, R.string.settings_directory_folders, StyleSurface.FOLDER),
    STYLE_POPUP(null, R.string.settings_style_popup, StyleSurface.POPUP),
    DEFAULT_LAUNCHER("/default-launcher", R.string.settings_default_launcher),
    HOME_SCREEN("/home-screen", R.string.settings_home_screen),
    DOCK("/home-screen/dock", R.string.settings_section_dock),
    FOLDERS("/folders", R.string.settings_directory_folders),
    APP_DRAWER("/app-drawer", R.string.settings_app_drawer),
    SEARCH("/search", R.string.settings_tab_search),
    DRAWER_GROUPS("/app-drawer/groups", R.string.drawer_groups_title),
    NOTIFICATION_BADGES("/notification-badges", R.string.settings_notification_badges),
    APPEARANCE("/appearance", R.string.settings_appearance),
    ICON_STYLE("/appearance/icon-style", R.string.settings_icon_style),
    POPUP_MENU("/appearance/popup-menu", R.string.settings_style_popup),
    GESTURES("/gestures", R.string.settings_gestures),
    FEED("/feed", R.string.feed_settings_title),
    ABOUT("/about", R.string.settings_about),
    ;

    val isPeerTab: Boolean get() = this == ROOT || this == STYLE

    companion object {
        val styleEditors = listOf(
            STYLE_SETTINGS,
            STYLE_HOME,
            STYLE_DRAWER,
            STYLE_FOLDERS,
            STYLE_POPUP,
            STYLE_FEED,
            STYLE_HOME_SEARCH,
            STYLE_DRAWER_SEARCH,
            STYLE_FEED_SEARCH,
        )

        fun fromIntent(intent: Intent): SettingsPage {
            val link = intent.data
            if (intent.action != Intent.ACTION_VIEW || link?.scheme != "vesna" || link.authority != "settings") {
                return ROOT
            }
            val path = link.encodedPath ?: return ROOT
            return entries.firstOrNull { it.path == path } ?: ROOT
        }
    }
}
