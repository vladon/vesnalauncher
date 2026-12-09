package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.util.TypedValue
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import kotlin.math.ceil

internal const val MAX_APP_GRID_COLUMNS = 4
private const val MIN_APP_GRID_CELL_WIDTH_DP = 64

internal fun drawerGridMinimumRowHeight(context: Context, style: DrawerLabelStyle): Int {
    val metrics = context.resources.displayMetrics
    val lineSp = maxOf(16f, 12f * style.fontScalePercent / 100f * (if (style.singleLine) 1 else 2) * 1.25f)
    return ceil(64f * metrics.density + TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, lineSp, metrics)).toInt()
}

internal fun drawerGridAccessibleRowHeight(context: Context, style: DrawerLabelStyle): Int {
    val metrics = context.resources.displayMetrics
    val lineSp = maxOf(16f, 12f * style.fontScalePercent / 100f * (if (style.singleLine) 1 else 2) * 1.25f)
    val linePixels = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, lineSp, metrics)
    return ceil(maxOf(48f * metrics.density, 28f * metrics.density + linePixels)).toInt()
}

/** Fits complete app tiles into the measured content width, using at least one column. */
internal fun appGridColumnCount(availableWidth: Int, density: Float): Int {
    val minCellWidth = ceil(MIN_APP_GRID_CELL_WIDTH_DP * density).toInt()
    return (availableWidth / minCellWidth).coerceIn(1, MAX_APP_GRID_COLUMNS)
}
