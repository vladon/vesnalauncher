package dev.vladon.vesna.launcher.settings

import android.content.Context
import androidx.core.content.edit

internal enum class LauncherSearchMode { IMMERSIVE, WINDOW }

internal class LauncherSearchPreferences(context: Context, private val upgradedInstall: (() -> Boolean)? = null) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)

    var mode: LauncherSearchMode
        get() {
            val saved = prefs.getString(MODE, null)
            return LauncherSearchMode.entries.firstOrNull { it.name == saved } ?: LauncherSearchMode.IMMERSIVE
        }
        set(value) = prefs.edit { putString(MODE, value.name) }

    var limitAppsToOneRow: Boolean
        get() = prefs.getBoolean(LIMIT_APPS, true)
        set(value) = prefs.edit { putBoolean(LIMIT_APPS, value) }

    var foldersEnabled: Boolean
        get() {
            if (prefs.contains(FOLDERS)) return prefs.getBoolean(FOLDERS, false)
            val enabled = upgradedInstall?.invoke()
                ?: appContext.packageManager.getPackageInfo(appContext.packageName, 0).let {
                    it.firstInstallTime < it.lastUpdateTime
                }
            prefs.edit { putBoolean(FOLDERS, enabled) }
            return enabled
        }
        set(value) = prefs.edit { putBoolean(FOLDERS, value) }

    var microresultsEnabled: Boolean
        get() = prefs.getBoolean(MICRORESULTS, true)
        set(value) = prefs.edit { putBoolean(MICRORESULTS, value) }

    var shortcutsEnabled: Boolean
        get() = prefs.getBoolean(SHORTCUTS, true)
        set(value) = prefs.edit { putBoolean(SHORTCUTS, value) }

    var privateKeyboard: Boolean
        get() = prefs.getBoolean(PRIVATE_KEYBOARD, true)
        set(value) = prefs.edit { putBoolean(PRIVATE_KEYBOARD, value) }

    companion object {
        internal const val MODE = "launcher_search_mode"
        private const val LIMIT_APPS = "launcher_search_limit_apps_to_one_row"
        const val FOLDERS = "launcher_search_folders_enabled"
        private const val MICRORESULTS = "launcher_search_microresults_enabled"
        private const val SHORTCUTS = "launcher_search_shortcuts_enabled"
        private const val PRIVATE_KEYBOARD = "launcher_search_private_keyboard"
    }
}
