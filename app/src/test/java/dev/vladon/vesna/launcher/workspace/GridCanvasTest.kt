package dev.vladon.vesna.launcher.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GridCanvasTest {
    private val grid = GridCanvas.DEFAULT

    @Test
    fun `maximum grid dimensions and capacity support cell 41`() {
        val maxGrid = GridCanvas(6, 7)
        assertEquals(6, maxGrid.columns)
        assertEquals(7, maxGrid.rows)
        assertEquals(42, maxGrid.capacity)
        assertEquals(1L shl 41, maxGrid.rectangleMask(41, 1, 1))
    }

    @Test
    fun `empty grid places at cell zero`() {
        assertEquals(0, grid.firstFreeCell(emptySet()))
    }

    @Test
    fun `first gap after occupied prefix is found`() {
        assertEquals(2, grid.firstFreeCell(setOf(0, 1, 3)))
    }

    @Test
    fun `full grid has no free cell`() {
        val full = (0 until grid.capacity).toSet()
        assertNull(grid.firstFreeCell(full))
    }

    @Test
    fun `out of range cells are ignored`() {
        assertEquals(0, grid.firstFreeCell(setOf(-1, grid.capacity, 99)))
        assertNull(grid.firstFreeCell((0..99).toSet()))
    }

    @Test
    fun `row and column conversions match linear indexing`() {
        assertEquals(0, grid.rowOf(0))
        assertEquals(0, grid.columnOf(0))
        assertEquals(1, grid.rowOf(grid.columns + 1))
        assertEquals(1, grid.columnOf(grid.columns + 1))
        assertEquals(grid.rows - 1, grid.rowOf(grid.capacity - 1))
        assertEquals(grid.columns - 1, grid.columnOf(grid.capacity - 1))
    }

    @Test
    fun `validity range covers the grid only`() {
        assertTrue(grid.isValidCell(0))
        assertTrue(grid.isValidCell(grid.capacity - 1))
        assertFalse(grid.isValidCell(-1))
        assertFalse(grid.isValidCell(grid.capacity))
    }

    @Test
    fun `rectangleMask validates bounds and spans`() {
        assertEquals((1L shl 1) or (1L shl 2) or (1L shl 5) or (1L shl 6), grid.rectangleMask(1, 2, 2))
        assertNull(grid.rectangleMask(grid.columns - 1, 2, 2))
        assertNull(grid.rectangleMask(grid.capacity - grid.columns, 2, 2))
        assertNull(grid.rectangleMask(-1, 1, 1))
        assertNull(grid.rectangleMask(0, 0, 1))
        assertNull(grid.rectangleMask(0, 1, 0))
        assertNull(grid.rectangleMask(0, -1, 1))
        assertNull(grid.rectangleMask(0, 1, -1))
    }

    @Test
    fun `cellAtPoint maps coordinates onto cells`() {
        val cellW = 100f
        val cellH = 120f
        // Cell (row 1, col 2) starts at (200, 120).
        assertEquals(6, grid.cellAtPoint(205f, 125f, 0f, 0f, cellW, cellH))
        assertEquals(6, grid.cellAtPoint(250f, 200f, 0f, 0f, cellW, cellH))
    }

    @Test
    fun `cellAtPoint respects grid origin offset`() {
        assertEquals(
            0,
            grid.cellAtPoint(505f, 610f, 500f, 600f, 100f, 120f),
        )
    }

    @Test
    fun `cellAtPoint returns null outside the grid`() {
        assertNull(grid.cellAtPoint(-1f, 10f, 0f, 0f, 100f, 100f))
        assertNull(grid.cellAtPoint(100 * grid.columns + 1f, 10f, 0f, 0f, 100f, 100f))
        assertNull(grid.cellAtPoint(10f, 100 * grid.rows + 1f, 0f, 0f, 100f, 100f))
    }

    @Test
    fun `cellAtPoint returns null for degenerate cell sizes`() {
        assertNull(grid.cellAtPoint(10f, 10f, 0f, 0f, 0f, 100f))
        assertNull(grid.cellAtPoint(10f, 10f, 0f, 0f, 100f, -1f))
    }

    @Test
    fun `fractional rectangles keep their anchor and cover adjacent cells`() {
        assertEquals(WorkspacePosition(0f, 1.5f), grid.position(4, 0f, 1.5f))
        assertEquals(setOf(4, 8), grid.coveredCells(4, 0f, 1.5f))
        assertNull(grid.position(8, 0f, 1.5f))
        assertNull(grid.position(4, 0f, null))
        assertNull(grid.position(4, Float.NaN, 1.5f))
        assertNull(grid.cellForPosition(3.5f, 0f))
    }

    @Test
    fun `subgrid drop pushes a neighboring icon by half a cell`() {
        val existing = listOf(WorkspacePosition(2f, 0f))
        assertEquals(listOf(WorkspacePosition(2.5f, 0f)),
            planSubgridMove(GridCanvas(4, 4), WorkspacePosition(1.5f, 0f), existing, emptyList()))
        assertEquals(listOf(WorkspacePosition(2f, 0f)), existing)
    }

    @Test
    fun `subgrid moves reject widget overlap`() {
        val existing = listOf(WorkspacePosition(2f, 0f))
        assertNull(planSubgridMove(GridCanvas(4, 4), WorkspacePosition(0.5f, 0f), existing,
            listOf(SubgridObstacle(0f, 0f, 1f, 1f))))
        assertEquals(listOf(WorkspacePosition(2f, 0f)), existing)
    }

    @Test
    fun `grid resize preserves fractions and relocates a widget conflict`() {
        val from = GridCanvas(4, 4)
        val to = GridCanvas(3, 4)
        val placements = mutableListOf(GridPlacement(1, false, 0, 4, 0f, 1.5f), GridPlacement(2, true, 0, 2))
        val reserved = LongArray(MAX_WORKSPACE_PAGES).apply { this[0] = 1L shl 2 }
        assertEquals(1, reflowWorkspaceGrid(from, to, 1, placements, reserved))
        val app = placements.single { it.id == 1L }
        val folder = placements.single { it.id == 2L }
        assertEquals(3, app.cell)
        assertEquals(0f, app.exactX)
        assertEquals(1.5f, app.exactY)
        assertTrue(folder.cell != 2)
        val a = checkNotNull(to.position(app.cell, app.exactX, app.exactY))
        val b = checkNotNull(to.position(folder.cell, folder.exactX, folder.exactY))
        assertFalse(workspaceRectanglesOverlap(a.x, a.y, 1f, 1f, b.x, b.y, 1f, 1f))
    }
}
