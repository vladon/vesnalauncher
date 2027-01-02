package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceResolverTest {

    private fun app(key: AppKey) = LauncherApp(key = key, label = key.packageName)

    private val keyA = AppKey("com.a", "com.a.Main")
    private val keyB = AppKey("com.b", "com.b.Main")
    private val keyC = AppKey("com.c", "com.c.Main")

    @Test
    fun `workspace joins persisted cells with live apps`() {
        val items = listOf(
            WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 0),
            WorkspaceItem(2, keyB, Container.WORKSPACE, cellIndex = 5),
        )
        val apps = listOf(app(keyA), app(keyB)).associateBy { it.key }
        assertEquals(
            mapOf(0 to CellContent.App(apps.getValue(keyA), pinId = 1L), 5 to CellContent.App(apps.getValue(keyB), pinId = 2L)),
            WorkspaceResolver.workspaceLayout(items, apps, emptyList()).cells,
        )
    }

    @Test
    fun `unavailable pins reserve only valid top level cells on their page`() {
        val items = listOf(
            WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 0),
            WorkspaceItem(2, keyC, Container.WORKSPACE, cellIndex = 3),
            WorkspaceItem(3, keyC, Container.WORKSPACE, cellIndex = 4, pageId = 2),
            WorkspaceItem(4, keyC, Container.WORKSPACE, cellIndex = 5, folderId = 7),
            WorkspaceItem(5, keyC, Container.DOCK, cellIndex = 1),
            WorkspaceItem(6, keyC, Container.WORKSPACE, cellIndex = -1, folderId = 7),
            WorkspaceItem(7, keyC, Container.DOCK, cellIndex = -1),
            WorkspaceItem(8, keyC, Container.WORKSPACE, cellIndex = -1, pageId = 3),
        )
        val available = mapOf(keyA to app(keyA))
        val first = WorkspaceResolver.workspaceLayout(items, available, emptyList())
        assertEquals(mapOf(0 to CellContent.App(app(keyA), pinId = 1L)), first.cells)
        assertEquals(1L shl 3, first.reservedCellsMask)
        val second = WorkspaceResolver.workspaceLayout(items, available, emptyList(), pageId = 2)
        assertTrue(second.cells.isEmpty())
        assertEquals(1L shl 4, second.reservedCellsMask)
    }

    @Test
    fun `invalid top level pins reserve their page without hiding valid pins`() {
        val grid = GridCanvas(columns = 3, rows = 4)
        val visible = WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 0)
        val expected = mapOf(0 to CellContent.App(app(keyA), pinId = 1L))
        for (cell in listOf(-1, grid.capacity)) {
            val invalid = WorkspaceItem(2, keyB, Container.WORKSPACE, cellIndex = cell)
            for (apps in listOf(mapOf(keyA to app(keyA)), mapOf(keyA to app(keyA), keyB to app(keyB)))) {
                val layout = WorkspaceResolver.workspaceLayout(listOf(visible, invalid), apps, emptyList(), grid = grid)
                assertEquals(expected, layout.cells)
                assertEquals(-1L, layout.reservedCellsMask)
            }
            val otherPage = WorkspaceResolver.workspaceLayout(
                listOf(visible, invalid), mapOf(keyA to app(keyA)), emptyList(), pageId = 2, grid = grid,
            )
            assertTrue(otherPage.cells.isEmpty())
            assertEquals(0L, otherPage.reservedCellsMask)
        }
    }

    @Test
    fun `invalid folders reserve their page without hiding valid pins`() {
        val grid = GridCanvas(columns = 3, rows = 4)
        val visible = WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 0)
        val apps = mapOf(keyA to app(keyA))
        val expected = mapOf(0 to CellContent.App(app(keyA), pinId = 1L))
        for (cell in listOf(-1, grid.capacity)) {
            val folder = Folder(id = 7, title = "Tools", cellIndex = cell)
            val layout = WorkspaceResolver.workspaceLayout(listOf(visible), apps, listOf(folder), grid = grid)
            assertEquals(expected, layout.cells)
            assertEquals(-1L, layout.reservedCellsMask)

            val otherPage = WorkspaceResolver.workspaceLayout(listOf(visible), apps, listOf(folder.copy(pageId = 2)), grid = grid)
            assertEquals(expected, otherPage.cells)
            assertEquals(0L, otherPage.reservedCellsMask)
            val dock = WorkspaceResolver.workspaceLayout(listOf(visible), apps, listOf(folder.copy(container = Container.DOCK)), grid = grid)
            assertEquals(expected, dock.cells)
            assertEquals(0L, dock.reservedCellsMask)
        }
    }

    @Test
    fun `invalid fractional positions reserve the page even when a cell is already drawn`() {
        val visible = WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 2)
        val invalid = WorkspaceItem(2, keyB, Container.WORKSPACE, cellIndex = 2, exactX = 2f, exactY = null)
        val folder = Folder(id = 7, title = "Tools", cellIndex = 2, exactX = 2f, exactY = null)
        val apps = mapOf(keyA to app(keyA), keyB to app(keyB))
        val expected = mapOf(2 to CellContent.App(app(keyA), pinId = 1L))
        val pinLayout = WorkspaceResolver.workspaceLayout(listOf(visible, invalid), apps, emptyList())
        assertEquals(expected, pinLayout.cells)
        assertEquals(-1L, pinLayout.reservedCellsMask)
        val folderLayout = WorkspaceResolver.workspaceLayout(listOf(visible), apps, listOf(folder))
        assertEquals(expected, folderLayout.cells)
        assertEquals(-1L, folderLayout.reservedCellsMask)
    }

    @Test
    fun `fractional hidden pins reserve every covered cell`() {
        val hidden = WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 4, exactX = 0f, exactY = 1.5f)
        val hiddenLayout = WorkspaceResolver.workspaceLayout(listOf(hidden), emptyMap(), emptyList())
        assertEquals((1L shl 4) or (1L shl 8), hiddenLayout.reservedCellsMask)

        val visible = WorkspaceItem(2, keyB, Container.WORKSPACE, cellIndex = 6, exactX = 2f, exactY = 1.5f)
        val layout = WorkspaceResolver.workspaceLayout(listOf(hidden, visible), mapOf(keyB to app(keyB)), emptyList())
        assertTrue(layout.reservedCellsMask and (1L shl 10) != 0L)
        assertEquals(CellContent.App(app(keyB), 2f, 1.5f, pinId = 2L), layout.cells[6])
    }

    @Test
    fun `unavailable dock identity reserves its physical slot until restored`() {
        val items = listOf(
            WorkspaceItem(1, keyA, Container.DOCK, cellIndex = 0),
            WorkspaceItem(2, keyC, Container.DOCK, cellIndex = 1),
            WorkspaceItem(3, keyB, Container.DOCK, cellIndex = 3),
        )
        val dock = WorkspaceResolver.dockLayout(items, mapOf(keyA to app(keyA), keyB to app(keyB)))
        assertEquals(1, dock.slotOf(DockIdentity.App(2)))
        assertNull(dock.entryAt(1))
        assertNull(dock.entryAt(2))
        assertEquals(DockIdentity.App(1), dock.entryAt(0)?.identity)
        assertEquals(DockIdentity.App(3), dock.entryAt(3)?.identity)

        val restored = WorkspaceResolver.dockLayout(items, mapOf(keyA to app(keyA), keyB to app(keyB), keyC to app(keyC)))
        assertEquals(DockIdentity.App(1), restored.entryAt(0)?.identity)
        assertEquals(DockIdentity.App(2), restored.entryAt(1)?.identity)
        assertNull(restored.entryAt(2))
        assertEquals(DockIdentity.App(3), restored.entryAt(3)?.identity)
    }

    @Test
    fun `dock ordering distinguishes app and folder identities with the same id`() {
        val items = listOf(
            WorkspaceItem(1, keyC, Container.DOCK, cellIndex = 0),
            WorkspaceItem(2, keyA, Container.DOCK, cellIndex = 2),
        )
        val folder = Folder(id = 1L, title = "Work", cellIndex = 1, container = Container.DOCK)
        val dock = WorkspaceResolver.dockLayout(items, mapOf(keyA to app(keyA)), listOf(folder))

        assertEquals(listOf(DockIdentity.App(1), DockIdentity.Folder(1), DockIdentity.App(2)), dock.savedOrder)
        assertEquals(listOf(DockIdentity.Folder(1), DockIdentity.App(2)), dock.entries.map { it.identity })
        assertEquals(1, dock.slotOf(DockIdentity.Folder(1)))
        assertNull(dock.entryAt(0))
        assertEquals(DockIdentity.Folder(1), dock.entryAt(1)?.identity)
    }

    @Test
    fun `fractional app and folder positions reach the workspace projection`() {
        val item = WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 4, exactX = 0f, exactY = 1.5f)
        val folder = Folder(id = 7, title = "Tools", cellIndex = 6, exactX = 2f, exactY = 1.5f)
        val result = WorkspaceResolver.workspaceLayout(listOf(item), mapOf(keyA to app(keyA)), listOf(folder))
        assertEquals(CellContent.App(app(keyA), 0f, 1.5f, pinId = 1L), result.cells[4])
        assertEquals(CellContent.FolderCell(folder, 0), result.cells[6])
    }

    @Test
    fun `duplicate cells keep the first persisted item`() {
        val items = listOf(
            WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 2),
            WorkspaceItem(2, keyB, Container.WORKSPACE, cellIndex = 2),
        )
        val resolved = WorkspaceResolver.workspaceLayout(items, mapOf(keyA to app(keyA), keyB to app(keyB)), emptyList()).cells
        assertEquals(CellContent.App(app(keyA), pinId = 1L), resolved.getValue(2))
    }

    @Test
    fun `drop columns respect configured page capacity and count`() {
        val dock = WorkspaceResolver.dockLayout(emptyList(), emptyMap())
        for (slot in 8..12) {
            assertEquals(slot, dock.dropColumn(slot, capacityPerPage = 5, pageCount = 2))
        }
        assertNull(dock.dropColumn(13, capacityPerPage = 5, pageCount = 2))
        assertNull(dock.dropColumn(16, capacityPerPage = 5, pageCount = 2))
    }

    @Test
    fun `invalid cells are never rendered`() {
        val items = listOf(WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = GridCanvas.DEFAULT.capacity))
        assertTrue(WorkspaceResolver.workspaceLayout(items, mapOf(keyA to app(keyA)), emptyList()).cells.isEmpty())
    }

    @Test
    fun `custom label projects onto workspace dock and folder pins`() {
        val items = listOf(
            WorkspaceItem(1, keyA, Container.WORKSPACE, cellIndex = 0, customLabel = "Grid alias"),
            WorkspaceItem(2, keyB, Container.DOCK, cellIndex = 0, customLabel = "Dock alias"),
            WorkspaceItem(3, keyC, Container.WORKSPACE, cellIndex = 0, folderId = 7L, customLabel = "Folder alias"),
            WorkspaceItem(4, keyA, Container.DOCK, cellIndex = 1),
        )
        val apps = listOf(app(keyA), app(keyB), app(keyC)).associateBy { it.key }
        val folder = Folder(id = 7L, title = "Work", cellIndex = 3)

        assertEquals(
            CellContent.App(app(keyA).copy(label = "Grid alias", canonicalLabel = "com.a"), pinId = 1L),
            WorkspaceResolver.workspaceLayout(items, apps, listOf(folder)).cells.getValue(0),
        )
        assertEquals(
            listOf(
                DockPin(2, app(keyB).copy(label = "Dock alias", canonicalLabel = "com.b")),
                DockPin(4, app(keyA)),
            ),
            WorkspaceResolver.dockLayout(items, apps).pins,
        )
        assertEquals(
            listOf(FolderPin(3, app(keyC).copy(label = "Folder alias", canonicalLabel = "com.c"))),
            WorkspaceResolver.folderContents(items, apps).getValue(7L),
        )
    }

    @Test
    fun `renamed pin keeps canonical name and badged accessibility`() {
        val badged = LauncherApp(key = keyA, label = "Original", badgedLabel = "Original (work)")

        // Without a rename nothing changes: badged name only.
        assertEquals("Original (work)", badged.accessibilityLabel)

        val renamed = badged.withVisibleLabel("Renamed")
        assertEquals("Renamed", renamed.label)
        assertEquals("The canonical publisher name survives the projection", "Original", renamed.publisherLabel)
        assertEquals("Visible custom name first, badged app name second", "Renamed, Original (work)", renamed.accessibilityLabel)

        // A renamed pin without a badge announces just the visible name.
        val renamedNoBadge = LauncherApp(key = keyB, label = "Plain").withVisibleLabel("Custom")
        assertEquals("Custom", renamedNoBadge.accessibilityLabel)
        assertEquals("Plain", renamedNoBadge.publisherLabel)

        // Unlabelled apps keep the plain catalogue label for accessibility.
        assertEquals("Original", LauncherApp(key = keyC, label = "Original").accessibilityLabel)
    }

    @Test
    fun `canonical name survives chained projections`() {
        val once = LauncherApp(key = keyA, label = "Share").withVisibleLabel("Send it")
        assertEquals("Send it", once.label)
        assertEquals("Share", once.publisherLabel)

        val twice = once.withVisibleLabel("Again")
        assertEquals("Again", twice.label)
        assertEquals("The first canonical name wins across re-projections", "Share", twice.publisherLabel)

        // A null override leaves the already-projected app untouched.
        assertEquals(once, once.withVisibleLabel(null))
    }
}
