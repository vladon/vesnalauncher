package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WidgetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceResolverWidgetTest {

    private fun app(key: AppKey) = LauncherApp(key = key, label = key.packageName)

    private val keyA = AppKey("com.a", "com.a.Main")

    private fun widget(cell: Int, pageId: Long = 1L, spanX: Int = 2, spanY: Int = 2) = WidgetEntity(
        appWidgetId = cell + 100,
        providerPackage = "p",
        providerClass = "c",
        pageId = pageId,
        cellIndex = cell,
        spanX = spanX,
        spanY = spanY,
    )

    @Test
    fun `widget occupies anchor cell and reserves covered cells`() {
        val grid = GridCanvas(columns = 4, rows = 5)
        val layout = WorkspaceResolver.workspaceLayout(
            emptyList(), emptyMap(), emptyList(), pageId = 1L, grid = grid,
            widgets = listOf(widget(cell = 5, pageId = 1L)),
        )
        assertEquals(1, layout.cells.size)
        assertTrue(layout.cells[5] is CellContent.WidgetCell)
        // The 4x5 grid: a 2x2 anchored at 5 (row 1, col 1) covers 5, 6, 9, 10.
        for (covered in intArrayOf(5, 6, 9, 10)) {
            assertTrue("Cell $covered must be reserved", layout.reservedCellsMask and (1L shl covered) != 0L)
        }
    }

    @Test
    fun `widget on other page is ignored`() {
        val grid = GridCanvas(columns = 4, rows = 5)
        val layout = WorkspaceResolver.workspaceLayout(
            emptyList(), emptyMap(), emptyList(), pageId = 2L, grid = grid,
            widgets = listOf(widget(cell = 5, pageId = 1L)),
        )
        assertEquals(0, layout.cells.size)
        assertEquals(0L, layout.reservedCellsMask)
    }

    @Test
    fun `widget does not displace existing items`() {
        val items = listOf(
            WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 5, pageId = 1L),
        )
        val apps = mapOf(keyA to app(keyA))
        val grid = GridCanvas(columns = 4, rows = 5)
        val layout = WorkspaceResolver.workspaceLayout(
            items, apps, emptyList(), pageId = 1L, grid = grid,
            widgets = listOf(widget(cell = 5, pageId = 1L)),
        )
        // The app keeps its cell; the covered neighbours are still reserved.
        assertTrue(layout.cells[5] is CellContent.App)
        assertEquals((1L shl 5) or (1L shl 6) or (1L shl 9) or (1L shl 10), layout.reservedCellsMask)
        assertEquals(listOf(widget(cell = 5, pageId = 1L)), layout.widgets)
    }

    @Test
    fun `widget overlapping last row preserves cell 41`() {
        val grid = GridCanvas(columns = 6, rows = 7)
        val layout = WorkspaceResolver.workspaceLayout(
            emptyList(), emptyMap(), emptyList(), pageId = 1L, grid = grid,
            widgets = listOf(widget(cell = 41, pageId = 1L, spanX = 1, spanY = 1)),
        )
        assertTrue(layout.cells[41] is CellContent.WidgetCell)
        assertEquals(1L shl 41, layout.reservedCellsMask)
    }
}
