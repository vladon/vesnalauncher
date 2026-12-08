package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetProviderInfo
import android.os.Build
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.workspace.GridCanvas
import kotlin.math.ceil
import kotlin.math.floor

internal enum class WidgetResizeEdge { LEFT, TOP, RIGHT, BOTTOM }

/** Moves a physical edge by whole cells, retaining its opposite edge. */
internal fun resizeWidgetEdge(
    widget: WidgetEntity,
    grid: GridCanvas,
    info: AppWidgetProviderInfo,
    edge: WidgetResizeEdge,
    delta: Int,
    rtl: Boolean,
    cellWidth: Int,
    cellHeight: Int,
    horizontalPadding: Int,
    verticalPadding: Int,
): WidgetEntity {
    if (delta == 0) return widget
    val horizontal = edge == WidgetResizeEdge.LEFT || edge == WidgetResizeEdge.RIGHT
    val axis = if (horizontal) AppWidgetProviderInfo.RESIZE_HORIZONTAL else AppWidgetProviderInfo.RESIZE_VERTICAL
    if (info.resizeMode and axis == 0 || cellWidth <= 0 || cellHeight <= 0) return widget

    val defaultSize = if (horizontal) info.minWidth else info.minHeight
    val resizeMin = if (horizontal) info.minResizeWidth else info.minResizeHeight
    val minimum = resizeMin.takeIf { it > 0 && (defaultSize <= 0 || it <= defaultSize) }
        ?: defaultSize.coerceAtLeast(0)
    val declaredMax = if (Build.VERSION.SDK_INT >= 31) {
        if (horizontal) info.maxResizeWidth else info.maxResizeHeight
    } else 0
    val cellSize = if (horizontal) cellWidth else cellHeight
    val padding = if (horizontal) horizontalPadding else verticalPadding
    val total = if (horizontal) grid.columns else grid.rows
    val step = delta.coerceIn(-total, total)
    val minSpan = ceil((minimum.toDouble() + padding) / cellSize).toInt().coerceAtLeast(1)
    if (minSpan > total) return widget
    val maxSpan = if (declaredMax > 0 && declaredMax >= defaultSize) {
        floor((declaredMax.toDouble() + padding) / cellSize).toInt().coerceAtMost(total)
    } else total
    if (maxSpan < minSpan) return widget

    var column = grid.columnOf(widget.cellIndex)
    var row = grid.rowOf(widget.cellIndex)
    var spanX = widget.spanX
    var spanY = widget.spanY
    if (horizontal) {
        val movesStart = (edge == WidgetResizeEdge.LEFT) != rtl
        val logicalDelta = if (rtl) -step else step
        if (movesStart) {
            val end = column + spanX
            if (end < minSpan) return widget
            column = (column + logicalDelta).coerceIn((end - maxSpan).coerceAtLeast(0), end - minSpan)
            spanX = end - column
        } else {
            if (column + minSpan > grid.columns) return widget
            val end = (column + spanX + logicalDelta).coerceIn(column + minSpan, (column + maxSpan).coerceAtMost(grid.columns))
            spanX = end - column
        }
    } else if (edge == WidgetResizeEdge.TOP) {
        val end = row + spanY
        if (end < minSpan) return widget
        row = (row + step).coerceIn((end - maxSpan).coerceAtLeast(0), end - minSpan)
        spanY = end - row
    } else {
        if (row + minSpan > grid.rows) return widget
        val end = (row + spanY + step).coerceIn(row + minSpan, (row + maxSpan).coerceAtMost(grid.rows))
        spanY = end - row
    }
    val oldColumn = grid.columnOf(widget.cellIndex)
    val oldRow = grid.rowOf(widget.cellIndex)
    val oldEdge = when (edge) {
        WidgetResizeEdge.LEFT -> if (rtl) grid.columns - oldColumn - widget.spanX else oldColumn
        WidgetResizeEdge.RIGHT -> if (rtl) grid.columns - oldColumn else oldColumn + widget.spanX
        WidgetResizeEdge.TOP -> oldRow
        WidgetResizeEdge.BOTTOM -> oldRow + widget.spanY
    }
    val newEdge = when (edge) {
        WidgetResizeEdge.LEFT -> if (rtl) grid.columns - column - spanX else column
        WidgetResizeEdge.RIGHT -> if (rtl) grid.columns - column else column + spanX
        WidgetResizeEdge.TOP -> row
        WidgetResizeEdge.BOTTOM -> row + spanY
    }
    if ((delta > 0 && newEdge < oldEdge) || (delta < 0 && newEdge > oldEdge)) return widget
    if (column == oldColumn && row == oldRow && spanX == widget.spanX && spanY == widget.spanY) return widget
    return widget.copy(cellIndex = row * grid.columns + column, spanX = spanX, spanY = spanY)
}
