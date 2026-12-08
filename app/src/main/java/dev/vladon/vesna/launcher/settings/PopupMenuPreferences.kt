package dev.vladon.vesna.launcher.settings

import android.content.Context
import androidx.core.content.edit

internal data class PopupMenuAppearance(
    val cardBackground: Boolean = true,
    val groupShortcuts: Boolean = false,
    val cornerRadiusDp: Int = 8,
)

internal data class PopupActionVisibility(
    val uninstallHome: Boolean = false,
    val uninstallDrawer: Boolean = true,
    val storeHome: Boolean = false,
    val storeDrawer: Boolean = false,
    val hideDrawer: Boolean = true,
)

internal class PopupMenuPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)

    fun get() = PopupMenuAppearance(
        cardBackground = prefs.getBoolean(CARD_BACKGROUND, true),
        groupShortcuts = prefs.getBoolean(GROUP_SHORTCUTS, false),
        cornerRadiusDp = prefs.getInt(CORNER_RADIUS, 8).coerceIn(0, 28),
    )

    fun set(value: PopupMenuAppearance) = prefs.edit {
        putBoolean(CARD_BACKGROUND, value.cardBackground)
        putBoolean(GROUP_SHORTCUTS, value.groupShortcuts)
        putInt(CORNER_RADIUS, value.cornerRadiusDp.coerceIn(0, 28))
    }

    fun actions() = PopupActionVisibility(
        uninstallHome = prefs.getBoolean(UNINSTALL_HOME, false),
        uninstallDrawer = prefs.getBoolean(UNINSTALL_DRAWER, true),
        storeHome = prefs.getBoolean(STORE_HOME, false),
        storeDrawer = prefs.getBoolean(STORE_DRAWER, false),
        hideDrawer = prefs.getBoolean(HIDE_DRAWER, true),
    )

    fun setActions(value: PopupActionVisibility) = prefs.edit {
        putBoolean(UNINSTALL_HOME, value.uninstallHome)
        putBoolean(UNINSTALL_DRAWER, value.uninstallDrawer)
        putBoolean(STORE_HOME, value.storeHome)
        putBoolean(STORE_DRAWER, value.storeDrawer)
        putBoolean(HIDE_DRAWER, value.hideDrawer)
    }

    companion object {
        const val UNINSTALL_HOME = "popup_uninstall_home"
        const val UNINSTALL_DRAWER = "popup_uninstall_drawer"
        const val STORE_HOME = "popup_store_home"
        const val STORE_DRAWER = "popup_store_drawer"
        const val HIDE_DRAWER = "popup_hide_drawer"
        const val CARD_BACKGROUND = "popup_card_background"
        const val GROUP_SHORTCUTS = "popup_group_shortcuts"
        const val CORNER_RADIUS = "popup_corner_radius_dp"
    }
}
