package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.util.TypedValue
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import kotlin.math.ceil

internal const val MAX_APP_GRID_COLUMNS = 4
private const val MIN_APP_GRID_CELL_WIDTH_DP = 64

private fun drawerGridLabelHeight(context: Context, style: DrawerLabelStyle): Float {
    val metrics = context.resources.displayMetrics
    val text = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, metrics) * style.fontScalePercent / 100f
    return maxOf(16f * metrics.density, text * 1.5f) * (if (style.singleLine) 1 else 2)
}

internal fun drawerGridMinimumRowHeight(context: Context, style: DrawerLabelStyle): Int =
    ceil(64f * context.resources.displayMetrics.density + drawerGridLabelHeight(context, style)).toInt()

internal fun drawerGridAccessibleRowHeight(context: Context, style: DrawerLabelStyle, iconScale: Float): Int {
    val resources = context.resources
    val padding = resources.getDimension(R.dimen.app_icon_tile_padding).toInt()
    val artwork = (resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * maxOf(1f, iconScale) + 0.5f).toInt()
    val gap = resources.getDimensionPixelSize(R.dimen.app_icon_label_gap)
    return ceil(maxOf(48f * resources.displayMetrics.density, 2f * padding + artwork + gap + drawerGridLabelHeight(context, style))).toInt()
}

internal fun drawerGridCellWidth(context: Context, style: DrawerLabelStyle, iconScale: Float): Int {
    val resources = context.resources
    val metrics = resources.displayMetrics
    val text = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, metrics) * style.fontScalePercent / 100f
    val padding = resources.getDimension(R.dimen.app_icon_tile_padding).toInt()
    val artwork = (resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * maxOf(1f, iconScale) + 0.5f).toInt()
    val labelPadding = resources.getDimensionPixelSize(R.dimen.app_icon_label_horizontal_padding)
    // At enlarged sizes, reserve five full ems plus the tile and label padding.
    val labelWidth = if (text > 12f * metrics.density) 5f * text + 2f * (padding + labelPadding) else 0f
    return ceil(maxOf(48f * metrics.density, artwork + 2f * padding, labelWidth)).toInt()
}

internal fun drawerGridColumnCount(availableWidth: Int, context: Context, style: DrawerLabelStyle, iconScale: Float): Int =
    minOf(appGridColumnCount(availableWidth, context.resources.displayMetrics.density), (availableWidth / drawerGridCellWidth(context, style, iconScale)).coerceAtLeast(1))

/** Fits complete app tiles into the measured content width, using at least one column. */
internal fun appGridColumnCount(
    availableWidth: Int,
    density: Float,
    maxColumns: Int = MAX_APP_GRID_COLUMNS,
): Int {
    val minCellWidth = ceil(MIN_APP_GRID_CELL_WIDTH_DP * density).toInt()
    return (availableWidth / minCellWidth).coerceIn(1, maxColumns)
}
