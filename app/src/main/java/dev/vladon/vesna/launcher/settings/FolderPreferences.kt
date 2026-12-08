package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

internal enum class FolderMode { WINDOW, IMMERSIVE }
internal enum class FolderIconLayout { GRID_2, GRID_3, RADIAL_5, RADIAL_9, STACK, FAN, LINE }
internal enum class FolderBackgroundShape {
    ADAPTIVE, ROUND, SQUIRCLE, ROUNDED_SQUARE, FLOWER, PLATFORM,
    SQUARE, TEARDROP, PEBBLE, VESSEL, PENTAGON, HEXAGON_FLAT, HEXAGON_POINT, HEPTAGON, OCTAGON, CROP,
}

internal data class FolderAppearance(
    val mode: FolderMode,
    val horizontalPaging: Boolean,
    val matchDesktopSize: Boolean,
    val iconPercent: Int,
    val showLabels: Boolean,
    val labelPercent: Int,
    val labelShadow: Boolean,
    val shadow: Boolean,
    val cornerRadius: Int,
    val showName: Boolean,
    val cardBackground: Boolean,
    val alignBottom: Boolean,
    val rows: Int,
    val columns: Int,
    val iconLayout: FolderIconLayout,
    val backgroundShape: FolderBackgroundShape,
    val clipToBackground: Boolean,
    val outline: Boolean,
    val matchWindowColor: Boolean,
    val iconBackgroundColor: Int,
)

internal class FolderPreferences(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE))

    var horizontalPaging: Boolean
        get() = prefs.getBoolean("folder_horizontal_paging", true)
        set(value) = prefs.edit { putBoolean("folder_horizontal_paging", value) }

    var mode: FolderMode
        get() = enumValue("folder_mode", FolderMode.WINDOW)
        set(value) = putEnum("folder_mode", value)
    var matchDesktopSize: Boolean
        get() = prefs.getBoolean("folder_match_desktop_size", true)
        set(value) = putBoolean("folder_match_desktop_size", value)
    var iconPercent: Int
        get() = prefs.getInt("folder_icon_percent", IconScale.DEFAULT).coerceIn(IconScale.FOLDER_MIN, IconScale.FOLDER_MAX)
        set(value) = putInt("folder_icon_percent", value.coerceIn(IconScale.FOLDER_MIN, IconScale.FOLDER_MAX))
    var showLabels: Boolean
        get() = prefs.getBoolean("folder_show_labels", true)
        set(value) = putBoolean("folder_show_labels", value)
    var labelPercent: Int
        get() = prefs.getInt("folder_label_percent", 100).coerceIn(70, 150)
        set(value) = putInt("folder_label_percent", value.coerceIn(70, 150))
    var labelShadow: Boolean
        get() = prefs.getBoolean("folder_label_shadow", false)
        set(value) = putBoolean("folder_label_shadow", value)
    var shadow: Boolean
        get() = prefs.getBoolean("folder_shadow", true)
        set(value) = putBoolean("folder_shadow", value)
    var cornerRadius: Int
        get() = prefs.getInt("folder_corner_radius", 24).coerceIn(0, 48)
        set(value) = putInt("folder_corner_radius", value.coerceIn(0, 48))
    var showName: Boolean
        get() = prefs.getBoolean("folder_show_name", true)
        set(value) = putBoolean("folder_show_name", value)
    var cardBackground: Boolean
        get() = prefs.getBoolean("folder_card_background", true)
        set(value) = putBoolean("folder_card_background", value)
    var alignBottom: Boolean
        get() = prefs.getBoolean("folder_align_bottom", false)
        set(value) = putBoolean("folder_align_bottom", value)
    var rows: Int
        get() = prefs.getInt("folder_grid_rows", 3).coerceIn(1, 4)
        set(value) = putInt("folder_grid_rows", value.coerceIn(1, 4))
    var columns: Int
        get() = prefs.getInt("folder_grid_columns", 4).coerceIn(1, 6)
        set(value) = putInt("folder_grid_columns", value.coerceIn(1, 6))
    var iconLayout: FolderIconLayout
        get() = enumValue("folder_icon_layout", FolderIconLayout.GRID_2)
        set(value) = putEnum("folder_icon_layout", value)
    var backgroundShape: FolderBackgroundShape
        get() = enumValue("folder_background_shape", FolderBackgroundShape.ADAPTIVE)
        set(value) = putEnum("folder_background_shape", value)
    var clipToBackground: Boolean
        get() = prefs.getBoolean("folder_icon_clip", true)
        set(value) = putBoolean("folder_icon_clip", value)
    var outline: Boolean
        get() = prefs.getBoolean("folder_icon_outline", true)
        set(value) = putBoolean("folder_icon_outline", value)
    var matchWindowColor: Boolean
        get() = prefs.getBoolean("folder_icon_match_window", true)
        set(value) = putBoolean("folder_icon_match_window", value)
    var iconBackgroundColor: Int
        get() = prefs.getInt("folder_icon_background_color", 0x99777777.toInt())
        set(value) = putInt("folder_icon_background_color", value)

    fun snapshot() = FolderAppearance(
        mode, horizontalPaging, matchDesktopSize, iconPercent, showLabels, labelPercent, labelShadow,
        shadow, cornerRadius, showName, cardBackground, alignBottom, rows, columns,
        iconLayout, backgroundShape, clipToBackground, outline, matchWindowColor, iconBackgroundColor,
    )

    private inline fun <reified T : Enum<T>> enumValue(key: String, default: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: default
    private fun putEnum(key: String, value: Enum<*>) = prefs.edit { putString(key, value.name) }
    private fun putBoolean(key: String, value: Boolean) = prefs.edit { putBoolean(key, value) }
    private fun putInt(key: String, value: Int) = prefs.edit { putInt(key, value) }
}
