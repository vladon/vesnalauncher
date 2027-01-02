package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.vladon.vesna.launcher.workspace.DockPages

internal data class DockBackgroundStyle(
    val enabled: Boolean = false,
    val color: Int? = null,
    val drawBehindNavigationBar: Boolean = false,
    val padding: Boolean = false,
    val topLeft: IconCorner = IconCorner(percent = 0),
    val topRight: IconCorner = IconCorner(percent = 0),
    val bottomRight: IconCorner = IconCorner(percent = 0),
    val bottomLeft: IconCorner = IconCorner(percent = 0),
)

internal data class DockPadding(
    val horizontalAuto: Boolean = true,
    val horizontal: WorkspacePadding = WorkspacePadding.NONE,
    val vertical: WorkspacePadding = WorkspacePadding.MEDIUM,
)

internal class DockPreferences internal constructor(
    private val prefs: SharedPreferences,
    private val upgradedInstall: () -> Boolean = { false },
) {
    /** Home and Settings share the launcher preference file; the repository reuses its own. */
    constructor(context: Context) : this(
        context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE),
        {
            val app = context.applicationContext
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            info.firstInstallTime < info.lastUpdateTime
        },
    )

    /** The dock strip at the bottom of Home; pins are kept while it is hidden. */
    var visible: Boolean
        get() = prefs.getBoolean(DOCK_VISIBLE, true)
        set(value) = prefs.edit { putBoolean(DOCK_VISIBLE, value) }

    var showLabels: Boolean
        get() = prefs.getBoolean(DOCK_SHOW_LABELS, false)
        set(value) = prefs.edit { putBoolean(DOCK_SHOW_LABELS, value) }

    var infiniteScroll: Boolean
        get() = prefs.getBoolean(INFINITE_SCROLL, false)
        set(value) = prefs.edit { putBoolean(INFINITE_SCROLL, value) }

    var displayAsOverlay: Boolean
        get() = prefs.getBoolean(DISPLAY_AS_OVERLAY, false)
        set(value) = prefs.edit { putBoolean(DISPLAY_AS_OVERLAY, value) }

    var autoCloseAfterLaunch: Boolean
        get() = prefs.getBoolean(AUTO_CLOSE_AFTER_LAUNCH, false)
        set(value) = prefs.edit { putBoolean(AUTO_CLOSE_AFTER_LAUNCH, value) }

    var rememberPosition: Boolean
        get() = prefs.getBoolean(REMEMBER_POSITION, false)
        set(value) = prefs.edit {
            putBoolean(REMEMBER_POSITION, value)
            if (!value) remove(DOCK_REMEMBERED_PAGE)
        }

    var rememberedPage: Int
        get() = prefs.getInt(DOCK_REMEMBERED_PAGE, 0).coerceIn(0, DockPages.MAX_PAGES - 1)
        set(value) = prefs.edit { putInt(DOCK_REMEMBERED_PAGE, value.coerceIn(0, DockPages.MAX_PAGES - 1)) }

    var padding: DockPadding
        get() {
            val defaults = DockPadding()
            val horizontal = prefs.getString(PADDING_HORIZONTAL, null)
            val vertical = prefs.getString(PADDING_VERTICAL, null)
            return DockPadding(
                horizontalAuto = prefs.getBoolean(PADDING_AUTO, defaults.horizontalAuto),
                horizontal = WorkspacePadding.entries.firstOrNull {
                    it.preferenceValue == horizontal
                } ?: defaults.horizontal,
                vertical = WorkspacePadding.entries.firstOrNull {
                    it.preferenceValue == vertical
                } ?: defaults.vertical,
            )
        }
        set(value) = prefs.edit {
            putBoolean(PADDING_AUTO, value.horizontalAuto)
            putString(PADDING_HORIZONTAL, value.horizontal.preferenceValue)
            putString(PADDING_VERTICAL, value.vertical.preferenceValue)
        }

    var backgroundStyle: DockBackgroundStyle
        get() = DockBackgroundStyle(
            enabled = prefs.getBoolean(BACKGROUND_ENABLED, false),
            color = if (prefs.contains(BACKGROUND_COLOR)) prefs.getInt(BACKGROUND_COLOR, 0) else null,
            drawBehindNavigationBar = prefs.getBoolean(BACKGROUND_DRAW_BEHIND_NAVIGATION_BAR, false),
            padding = prefs.getBoolean(BACKGROUND_PADDING, false),
            topLeft = backgroundCorner("top_left"),
            topRight = backgroundCorner("top_right"),
            bottomRight = backgroundCorner("bottom_right"),
            bottomLeft = backgroundCorner("bottom_left"),
        )
        set(value) = prefs.edit {
            putBoolean(BACKGROUND_ENABLED, value.enabled)
            if (value.color == null) remove(BACKGROUND_COLOR) else putInt(BACKGROUND_COLOR, value.color)
            putBoolean(BACKGROUND_DRAW_BEHIND_NAVIGATION_BAR, value.drawBehindNavigationBar)
            putBoolean(BACKGROUND_PADDING, value.padding)
            putBackgroundCorner("top_left", value.topLeft)
            putBackgroundCorner("top_right", value.topRight)
            putBackgroundCorner("bottom_right", value.bottomRight)
            putBackgroundCorner("bottom_left", value.bottomLeft)
        }

    /** Dock artwork size; portrait slots and labels stay fixed, while landscape rail columns follow the artwork. */
    var iconScalePercent: Int
        get() = prefs.getInt(ICON_SCALE_PERCENT, IconScale.DEFAULT).coerceAtLeast(IconScale.DOCK_MIN)
        set(value) = prefs.edit { putInt(ICON_SCALE_PERCENT, value) }

    /** Keep the independent value for when matching is turned off. */
    var followsHomeIconScale: Boolean
        get() = if (prefs.contains(FOLLOWS_HOME_ICON_SCALE)) {
            prefs.getBoolean(FOLLOWS_HOME_ICON_SCALE, false)
        } else {
            !prefs.contains(ICON_SCALE_PERCENT) && !upgradedInstall()
        }
        set(value) = prefs.edit { putBoolean(FOLLOWS_HOME_ICON_SCALE, value) }

    fun initializeIconScaleLink() {
        if (!prefs.contains(FOLLOWS_HOME_ICON_SCALE)) {
            prefs.edit { putBoolean(FOLLOWS_HOME_ICON_SCALE, followsHomeIconScale) }
        }
    }

    fun effectiveIconScalePercent(homePercent: Int): Int =
        if (followsHomeIconScale) homePercent else iconScalePercent

    private fun backgroundCorner(position: String): IconCorner {
        val typeName = prefs.getString("${BACKGROUND_KEY_PREFIX}${position}_type", null)
        val type = IconCornerType.entries.firstOrNull { it.name == typeName } ?: IconCornerType.ROUND
        val percent = prefs.getInt("${BACKGROUND_KEY_PREFIX}${position}_percent", 0).coerceIn(0, 100)
        return IconCorner(type = type, percent = percent)
    }

    private fun SharedPreferences.Editor.putBackgroundCorner(position: String, corner: IconCorner) {
        putString("${BACKGROUND_KEY_PREFIX}${position}_type", corner.type.name)
        putInt("${BACKGROUND_KEY_PREFIX}${position}_percent", corner.percent.coerceIn(0, 100))
    }

    companion object {
        const val PADDING_KEY_PREFIX = "dock_padding_"
        private const val PADDING_AUTO = PADDING_KEY_PREFIX + "auto"
        private const val PADDING_HORIZONTAL = PADDING_KEY_PREFIX + "horizontal"
        private const val PADDING_VERTICAL = PADDING_KEY_PREFIX + "vertical"
        const val BACKGROUND_KEY_PREFIX = "dock_background_"
        private const val BACKGROUND_ENABLED = BACKGROUND_KEY_PREFIX + "enabled"
        private const val BACKGROUND_COLOR = BACKGROUND_KEY_PREFIX + "color"
        private const val BACKGROUND_DRAW_BEHIND_NAVIGATION_BAR = BACKGROUND_KEY_PREFIX + "draw_behind_navigation_bar"
        private const val BACKGROUND_PADDING = BACKGROUND_KEY_PREFIX + "padding"
        private const val DOCK_VISIBLE = "dock_visible"
        const val DOCK_SHOW_LABELS = "dock_show_labels"
        const val INFINITE_SCROLL = "dock_infinite_scroll"
        const val DISPLAY_AS_OVERLAY = "dock_display_as_overlay"
        const val AUTO_CLOSE_AFTER_LAUNCH = "dock_auto_close_after_launch"
        const val REMEMBER_POSITION = "dock_remember_position"
        private const val DOCK_REMEMBERED_PAGE = "dock_remembered_page"
        const val ICON_SCALE_PERCENT = "dock_icon_scale_percent"
        const val FOLLOWS_HOME_ICON_SCALE = "dock_icon_follows_home_icon_scale"
    }
}
