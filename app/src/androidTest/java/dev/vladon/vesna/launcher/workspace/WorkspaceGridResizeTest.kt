package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkspaceGridResizeTest {
    @Test
    fun shrinkKeepsTheSamePinsAndFolderAndReusesAnExistingPageBeforeAppending() = withLayout { db, repo, prefs ->
        val second = checkNotNull(repo.createPage())
        assertTrue(repo.selectPage(second))
        for (cell in listOf(0, 1, 4, 5, 15, 17)) {
            assertTrue(repo.insertWorkspaceAt(app(cell), cell))
        }
        assertTrue(repo.createFolderFromDrop(app(99), 17, "Saved folder", WorkspaceRepository.FolderDropSource.Drawer))
        for (cell in listOf(0, 1, 4)) assertTrue(repo.insertWorkspaceAt(app(20 + cell), cell, second))
        assertTrue(repo.insertIntoDock(app(70), 0))
        val itemsBefore = db.workspaceItemDao().getAll().associateBy { it.id }
        val folderBefore = db.folderDao().getAll().single()

        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(2, 2)))

        val saved = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs).savedLayout.first()
        assertEquals(GridCanvas(2, 2), saved.grid)
        val first = DEFAULT_WORKSPACE_PAGE_ID
        val third = saved.pageIds.last()
        assertEquals(3, saved.pageIds.distinct().size)
        assertEquals(listOf(first, second), saved.pageIds.take(2))
        val itemsAfter = db.workspaceItemDao().getAll().associateBy { it.id }
        assertEquals(itemsBefore.keys, itemsAfter.keys)
        val expected = mapOf(0 to (first to 0), 1 to (first to 1), 4 to (first to 2), 5 to (first to 3),
            15 to (second to 3), 20 to (second to 0), 21 to (second to 1), 24 to (second to 2))
        for ((id, old) in itemsBefore) {
            val destination = expected[old.packageName.substringAfterLast('.').toInt()]
            val wanted = if (destination == null) old else old.copy(pageId = destination.first, cellIndex = destination.second)
            assertEquals(wanted, itemsAfter[id])
        }
        assertEquals(folderBefore.copy(pageId = third, cellIndex = 0), db.folderDao().getAll().single())
        assertEquals(second, repo.savedActivePageId())

        // The selected page is full and an index only valid in the old grid must not be accepted.
        WorkspacePreferences(prefs).pinNewApps = true
        repo.pinNewlyInstalledApp(app(98))
        assertFalse(repo.insertWorkspaceAt(app(98), 4, third))
        assertEquals(itemsAfter, db.workspaceItemDao().getAll().associateBy { it.id })
        assertTrue(repo.insertWorkspaceAt(app(98), 3, third))
    }

    @Test
    fun resizePreservesFittingFractionalPositionsAndAllRowsWhenShrinking() = withLayout { db, repo, _ ->
        val itemId = db.workspaceItemDao().insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
            packageName = "work", className = "Main", container = "WORKSPACE",
            cellIndex = 4, userSerial = 10, pageId = DEFAULT_WORKSPACE_PAGE_ID, exactX = 0f, exactY = 1.5f,
        ))
        val folderId = db.folderDao().insert(dev.vladon.vesna.launcher.data.FolderEntity(
            title = "Folder", cellIndex = 6, exactX = 2f, exactY = 1.5f,
        ))
        assertTrue(repo.commitWidget(dev.vladon.vesna.launcher.data.WidgetEntity(
            appWidgetId = 1, providerPackage = "provider", providerClass = "Widget",
            pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 1, spanX = 1, spanY = 1,
        )))
        val widgetId = db.widgetDao().all().single().id
        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(3, 4)))
        var item = db.workspaceItemDao().getAll().single { it.id == itemId }
        var folder = requireNotNull(db.folderDao().getById(folderId))
        assertEquals(1.5f, item.exactY)
        assertEquals(1.5f, folder.exactY)
        assertEquals(10L, item.userSerial)
        assertEquals(widgetId, db.widgetDao().all().single().id)

        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(2, 2)))
        item = db.workspaceItemDao().getAll().single { it.id == itemId }
        folder = requireNotNull(db.folderDao().getById(folderId))
        val widget = db.widgetDao().all().single()
        assertEquals(widgetId, widget.id)
        assertEquals(10L, item.userSerial)
        val grid = GridCanvas(2, 2)
        val a = requireNotNull(grid.position(item.cellIndex, item.exactX, item.exactY))
        val b = requireNotNull(grid.position(folder.cellIndex, folder.exactX, folder.exactY))
        val wx = grid.columnOf(widget.cellIndex).toFloat()
        val wy = grid.rowOf(widget.cellIndex).toFloat()
        assertFalse(workspaceRectanglesOverlap(a.x, a.y, 1f, 1f, b.x, b.y, 1f, 1f))
        assertFalse(workspaceRectanglesOverlap(a.x, a.y, 1f, 1f, wx, wy, 1f, 1f))
        assertFalse(workspaceRectanglesOverlap(b.x, b.y, 1f, 1f, wx, wy, 1f, 1f))
    }

    @Test
    fun resizeToSixBySevenKeepsLastRowContentAndFullSecondPage() = withLayout { db, repo, prefs ->
        assertTrue(repo.setSubgridEnabled(true))
        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(6, 7, subgrid = true)))
        val second = checkNotNull(repo.createPage())

        assertTrue(repo.insertWorkspaceAtPosition(app(1), DEFAULT_WORKSPACE_PAGE_ID, 3.5f, 5.5f))
        assertTrue(repo.insertWorkspaceAt(app(4), 36))
        assertTrue(repo.createFolderFromDrop(app(2), 36, "Last row folder", WorkspaceRepository.FolderDropSource.Drawer))
        assertTrue(repo.commitWidget(dev.vladon.vesna.launcher.data.WidgetEntity(
            appWidgetId = 81, providerPackage = "provider", providerClass = "WideWidget",
            pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 37, spanX = 2, spanY = 1,
        )))
        assertFalse(repo.insertWorkspaceAt(app(5), 38)) // The widget's 2×1 footprint covers cells 37 and 38.
        assertTrue(repo.insertWorkspaceAt(app(3), 41))
        assertFalse(repo.insertWorkspaceAt(app(6), 36))
        for (cell in 0 until 42) assertTrue(repo.insertWorkspaceAt(app(100 + cell), cell, second))
        val occupied = setOf(33, 34, 36, 37, 38, 39, 40, 41)
        for (cell in 0 until 42) {
            if (cell !in occupied) assertTrue(repo.insertWorkspaceAt(app(200 + cell), cell))
        }
        assertFalse(repo.insertWorkspaceAt(app(300), 32))

        val grid = repo.savedLayout.first().grid
        assertEquals(GridCanvas(6, 7, subgrid = true), grid)
        val item = db.workspaceItemDao().getAll().single { it.packageName == "qa.resize.1" }
        assertEquals(DEFAULT_WORKSPACE_PAGE_ID, item.pageId)
        assertEquals(3.5f, item.exactX)
        assertEquals(5.5f, item.exactY)
        val folder = db.folderDao().getAll().single()
        assertEquals(36, folder.cellIndex)
        assertEquals(41, db.workspaceItemDao().getAll().single { it.packageName == "qa.resize.3" }.cellIndex)
        val widget = db.widgetDao().all().single()
        assertEquals(37, widget.cellIndex)
        assertEquals(2, widget.spanX)
        assertEquals(1, widget.spanY)
        assertEquals(42, db.workspaceItemDao().getAll().count { it.pageId == second })
        val exported = repo.exportLayout()
        assertTrue(exported.pins.any { it.packageName == "qa.resize.1" })
        assertTrue(exported.folders.any { it.title == "Last row folder" })
        val reopened = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
        assertEquals(GridCanvas(6, 7, subgrid = true), reopened.savedLayout.first().grid)
    }

    @Test
    fun resizePreservesOrExplicitlyUpdatesSubgridMode() = withLayout { db, repo, prefs ->
        repo.setSubgridEnabled(true)
        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(3, 4)))
        assertEquals(GridCanvas(3, 4, subgrid = true), repo.savedLayout.first().grid)

        assertEquals(
            GridResizeResult.APPLIED,
            repo.resizeGrid(GridCanvas(4, 4, subgrid = false), updateSubgrid = true),
        )
        assertEquals(GridCanvas(4, 4, subgrid = false), repo.savedLayout.first().grid)

        val reopened = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
        assertEquals(GridCanvas(4, 4, subgrid = false), reopened.savedLayout.first().grid)
    }

    @Test
    fun togglingSubgridNeverRoundsExistingFractionalPins() = withLayout { db, repo, prefs ->
        assertTrue(repo.setSubgridEnabled(true))
        assertTrue(repo.insertWorkspaceAtPosition(app(42), DEFAULT_WORKSPACE_PAGE_ID, 0.5f, 1.5f))
        val before = db.workspaceItemDao().getAll()
        assertTrue(repo.setSubgridEnabled(false))
        assertEquals(before, db.workspaceItemDao().getAll())
        val reopened = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs) { 0L }
        assertEquals(false, reopened.grid.first().subgrid)
        assertTrue(reopened.setSubgridEnabled(true))
        assertEquals(before, db.workspaceItemDao().getAll())
        assertEquals(true, reopened.exportLayout().subgrid)
    }

    @Test
    fun overCapacityAndLockedResizesLeaveEveryRowUntouched() = withLayout { db, repo, prefs ->
        val second = checkNotNull(repo.createPage())
        for (cell in 0 until GridCanvas.DEFAULT.capacity) assertTrue(repo.insertWorkspaceAt(app(cell), cell))
        for (cell in 0 until (MAX_WORKSPACE_PAGES * GridCanvas(2, 2).capacity + 1 - GridCanvas.DEFAULT.capacity)) {
            assertTrue(repo.insertWorkspaceAt(app(GridCanvas.DEFAULT.capacity + cell), cell, second))
        }
        repo.setSubgridEnabled(true)
        val before = db.workspaceItemDao().getAll().associateBy { it.id }
        val pages = db.workspacePageDao().getAll()

        assertEquals(GridResizeResult.TOO_MANY_ITEMS, repo.resizeGrid(GridCanvas(2, 2, subgrid = false), updateSubgrid = true))
        WorkspacePreferences(prefs).layoutLocked = true
        assertEquals(GridResizeResult.LOCKED, repo.resizeGrid(GridCanvas(5, 6)))

        assertEquals(GridCanvas.DEFAULT.copy(subgrid = true), repo.grid.first())
        assertEquals(pages, db.workspacePageDao().getAll())
        assertEquals(before, db.workspaceItemDao().getAll().associateBy { it.id })
    }

    @Test
    fun aFailedFinalWriteRollsBackNewPagesAndRelocations() = withLayout { db, repo, _ ->
        for (cell in listOf(0, 1, 4, 5, 19)) assertTrue(repo.insertWorkspaceAt(app(cell), cell))
        val before = db.workspaceItemDao().getAll().associateBy { it.id }
        val pages = db.workspacePageDao().getAll()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_grid_change BEFORE INSERT ON workspace_grid " +
                "BEGIN SELECT RAISE(ABORT, 'resize test failure'); END",
        )

        val failure = try {
            repo.resizeGrid(GridCanvas(2, 2))
            error("Expected the final grid write to fail")
        } catch (expected: SQLiteConstraintException) {
            expected
        }

        assertTrue(failure.message.orEmpty().contains("resize test failure"))
        assertEquals(GridCanvas.DEFAULT, repo.grid.first())
        assertEquals(pages, db.workspacePageDao().getAll())
        assertEquals(before, db.workspaceItemDao().getAll().associateBy { it.id })
    }

    private fun app(id: Int) = LauncherApp(AppKey("qa.resize.$id", "Main"), "App $id")

    private fun withLayout(
        block: suspend (LauncherDatabase, WorkspaceRepository, android.content.SharedPreferences) -> Unit,
    ) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "qa_workspace_resize_${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            block(db, WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs) { 0L }, prefs)
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }
}
