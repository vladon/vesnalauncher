package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Folder semantics of [WorkspaceResolver]: folder members must not appear at the
 * top level, folder cells must render with member counts, and stale members
 * (uninstalled apps) must not surface.
 */
class WorkspaceResolverFolderTest {

    private fun app(key: AppKey) = LauncherApp(key = key, label = key.packageName)

    private val keyA = AppKey("com.a", "com.a.Main")
    private val keyB = AppKey("com.b", "com.b.Main")
    private val keyC = AppKey("com.c", "com.c.Main")
    private val keyD = AppKey("com.d", "com.d.Main")

    private fun item(key: AppKey, cell: Int, folderId: Long? = null, id: Long = 0) =
        WorkspaceItem(id = id, key = key, container = Container.WORKSPACE, cellIndex = cell, folderId = folderId)

    @Test
    fun `folder members are excluded from top level cells`() {
        val items = listOf(
            item(keyA, cell = 0),
            item(keyB, cell = 1, folderId = 7L),
        )
        val resolved = WorkspaceResolver.workspaceLayout(items, mapOf(keyA to app(keyA), keyB to app(keyB)), emptyList()).cells
        assertEquals(mapOf(0 to CellContent.App(app(keyA), pinId = 0L)), resolved)
    }

    @Test
    fun `folder cell renders with member count`() {
        val folder = Folder(id = 7L, title = "Work", cellIndex = 3)
        val items = listOf(
            item(keyA, cell = 3, folderId = 7L),
            item(keyB, cell = 5, folderId = 7L),
        )
        val cells = WorkspaceResolver.workspaceLayout(items, mapOf(keyA to app(keyA), keyB to app(keyB)), listOf(folder)).cells
        val content = cells[3]
        assertTrue(content is CellContent.FolderCell)
        assertEquals(2, (content as CellContent.FolderCell).memberCount)
        assertEquals(folder, content.folder)
    }

    @Test
    fun `folder at invalid cell is skipped`() {
        val folder = Folder(id = 7L, title = "Work", cellIndex = GridCanvas.DEFAULT.capacity)
        val cells = WorkspaceResolver.workspaceLayout(emptyList(), emptyMap(), listOf(folder)).cells
        assertTrue(cells.isEmpty())
    }

    @Test
    fun `folder does not override an app already at its cell`() {
        val folder = Folder(id = 7L, title = "Work", cellIndex = 0)
        val items = listOf(item(keyA, cell = 0))
        val cells = WorkspaceResolver.workspaceLayout(items, mapOf(keyA to app(keyA)), listOf(folder)).cells
        assertEquals(CellContent.App::class, cells.getValue(0)::class)
    }

    @Test
    fun `folderContents keeps each copy of an app in saved position order`() {
        val items = listOf(
            item(keyA, cell = 5, folderId = 7L, id = 17L),
            item(keyC, cell = 3, folderId = 7L, id = 25L),
            item(keyA, cell = 1, folderId = 7L, id = 30L),
        )
        val apps = mapOf(keyA to app(keyA), keyC to app(keyC))
        val contents = WorkspaceResolver.folderContents(items, apps)
        assertEquals(
            listOf(FolderPin(30L, app(keyA)), FolderPin(25L, app(keyC)), FolderPin(17L, app(keyA))),
            contents.getValue(7L),
        )
    }

    @Test
    fun `folderContents drops stale members`() {
        val items = listOf(
            item(keyA, cell = 1, folderId = 7L),
            item(keyD, cell = 2, folderId = 7L),
        )
        val contents = WorkspaceResolver.folderContents(items, mapOf(keyA to app(keyA)))
        assertEquals(listOf(keyA), contents.getValue(7L).map { it.app.key })
    }

    @Test
    fun `folder projection keeps swipe bindings on the exact duplicate member`() {
        val first = item(keyA, 0, folderId = 42, id = 1).copy(swipeTarget = keyB, swipeDownTarget = keyC)
        val second = item(keyA, 1, folderId = 42, id = 2)
        val members = requireNotNull(WorkspaceResolver.folderContents(listOf(first, second), mapOf(keyA to app(keyA)))[42])
        assertEquals(FolderPin(1, app(keyA), keyB, keyC), members[0])
        assertEquals(FolderPin(2, app(keyA)), members[1])
    }

    @Test
    fun `folderContents is empty without folders`() {
        assertTrue(WorkspaceResolver.folderContents(emptyList(), emptyMap()).isEmpty())
    }

    @Test
    fun `first persisted member is independent of visible members and breaks ties by id`() {
        val work = keyA.copy(userSerial = 10)
        val items = listOf(
            item(keyA, cell = 1, folderId = 7L, id = 20),
            item(work, cell = 0, folderId = 7L, id = 12),
            item(keyA, cell = 0, folderId = 7L, id = 19),
            item(keyB, cell = 0, folderId = 8L, id = 30),
        )
        assertEquals(12L, WorkspaceResolver.firstFolderMemberIds(items).getValue(7L))
        assertEquals(listOf(19L, 20L), WorkspaceResolver.folderContents(items, mapOf(keyA to app(keyA))).getValue(7L).map { it.id })
        val reordered = items.map { if (it.id == 20L) it.copy(cellIndex = -1) else it }
        assertEquals(20L, WorkspaceResolver.firstFolderMemberIds(reordered).getValue(7L))
        assertEquals(30L, WorkspaceResolver.firstFolderMemberIds(items).getValue(8L))
    }
}
