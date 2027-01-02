package dev.vladon.vesna.launcher.workspace

import kotlin.math.ceil
import kotlin.math.floor

data class WorkspacePosition(val x: Float, val y: Float)

/** Workspace geometry, indexed row by row from the reading start edge. */
data class GridCanvas(val columns: Int, val rows: Int, val subgrid: Boolean = false) {
    init {
        require(columns in MIN_COLUMNS..MAX_COLUMNS && rows in MIN_ROWS..MAX_ROWS)
    }

    val capacity: Int = columns * rows
    val fullMask: Long = (1L shl capacity) - 1L

    fun isValidCell(cellIndex: Int): Boolean = cellIndex in 0 until capacity

    fun rowOf(cellIndex: Int): Int = cellIndex / columns

    fun columnOf(cellIndex: Int): Int = cellIndex % columns

    internal fun rectangleMask(cell: Int, spanX: Int, spanY: Int): Long? {
        if (!isValidCell(cell) || spanX <= 0 || spanY <= 0 ||
            spanX > columns - columnOf(cell) || spanY > rows - rowOf(cell)
        ) return null
        var mask = 0L
        for (y in 0 until spanY) {
            for (x in 0 until spanX) {
                mask = mask or (1L shl (cell + y * columns + x))
            }
        }
        return mask
    }

    fun position(cellIndex: Int, exactX: Float?, exactY: Float?): WorkspacePosition? {
        if (!isValidCell(cellIndex) || (exactX == null) != (exactY == null)) return null
        val x = exactX ?: columnOf(cellIndex).toFloat()
        val y = exactY ?: rowOf(cellIndex).toFloat()
        if (cellForPosition(x, y) != cellIndex) return null
        return WorkspacePosition(x, y)
    }

    fun cellForPosition(x: Float, y: Float): Int? {
        if (!x.isFinite() || !y.isFinite() || x < 0f || y < 0f ||
            x > columns - 1 || y > rows - 1
        ) return null
        return floor(y).toInt() * columns + floor(x).toInt()
    }

    fun coveredCells(cellIndex: Int, exactX: Float?, exactY: Float?): Set<Int> {
        val position = position(cellIndex, exactX, exactY) ?: return emptySet()
        val cells = mutableSetOf<Int>()
        for (row in floor(position.y).toInt() until ceil(position.y + 1f).toInt()) {
            for (column in floor(position.x).toInt() until ceil(position.x + 1f).toInt()) {
                cells.add(row * columns + column)
            }
        }
        return cells
    }

    /**
     * The first unoccupied cell scanning row by row, or null when the grid is full.
     * Out-of-range indexes in the input are ignored.
     */
    fun firstFreeCell(occupiedCells: Set<Int>): Int? =
        (0 until capacity).firstOrNull { it !in occupiedCells }

    /**
     * The grid cell containing the point, given the grid origin and cell size used
     * by the layout pass; null when the point is outside the grid or the cell size
     * is degenerate. Used by drag-and-drop to find the drop target.
     */
    fun cellAtPoint(
        x: Float,
        y: Float,
        gridLeft: Float,
        gridTop: Float,
        cellWidth: Float,
        cellHeight: Float,
    ): Int? {
        if (cellWidth <= 0f || cellHeight <= 0f) return null
        // Floor (not truncate): points left/above the grid origin must map to
        // "outside", not to the first cell.
        val column = floor((x - gridLeft) / cellWidth).toInt()
        val row = floor((y - gridTop) / cellHeight).toInt()
        return if (column in 0 until columns && row in 0 until rows) row * columns + column else null
    }

    companion object {
        const val MIN_COLUMNS = 2
        const val MAX_COLUMNS = 6
        const val MIN_ROWS = 2
        const val MAX_ROWS = 7
        val DEFAULT = GridCanvas(columns = 4, rows = 5)
        val FIRST_RUN_DEFAULT = GridCanvas(columns = 5, rows = 6, subgrid = true)

        /** Default favorite slots per dock page, independent of the workspace grid. */
        const val DOCK_CAPACITY = 5
    }
}

internal fun workspaceRectanglesOverlap(
    ax: Float, ay: Float, aw: Float, ah: Float,
    bx: Float, by: Float, bw: Float, bh: Float,
): Boolean = ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah
