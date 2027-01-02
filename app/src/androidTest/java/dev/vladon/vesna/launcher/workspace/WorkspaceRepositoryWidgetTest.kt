package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkspaceRepositoryWidgetTest {
    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository
    private lateinit var preferences: SharedPreferences

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        preferences = context.getSharedPreferences("widget-test-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), preferences) { 0L }
    }

    @After fun tearDown() = db.close()

    private fun widget(id: Int, page: Long = DEFAULT_WORKSPACE_PAGE_ID, cell: Int = 0) = WidgetEntity(
        appWidgetId = id, providerPackage = "provider", providerClass = "Widget",
        pageId = page, cellIndex = cell, spanX = 2, spanY = 2,
    )
    private fun app(name: String) = LauncherApp(AppKey(name, "$name.Activity"), name)

    @Test fun commitRechecksRectanglesAndStalePages() = runBlocking {
        val page = requireNotNull(repo.createPage())
        assertTrue(repo.insertWorkspaceAt(app("missing"), 5, page))
        assertFalse(repo.commitWidget(widget(1, page)))
        assertTrue(repo.commitWidget(widget(1, page, 2)))
        assertFalse(repo.commitWidget(widget(2, page, 3)))
        assertFalse(repo.commitWidget(widget(3, page, 19)))
        assertFalse(repo.removeEmptyPage(page))
        val stale = requireNotNull(repo.createPage())
        assertTrue(repo.removeEmptyPage(stale))
        assertFalse(repo.commitWidget(widget(4, stale)))
        assertEquals(1, db.widgetDao().count())
    }

    @Test fun occupiedDestinationRejectsMovesAndFolderRestore() = runBlocking {
        assertTrue(repo.insertWorkspaceAt(app("one"), 8))
        val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 9, pageId = DEFAULT_WORKSPACE_PAGE_ID))
        val folder = Folder(folderId, "Folder", 9, DEFAULT_WORKSPACE_PAGE_ID)
        val removed = requireNotNull(repo.unpinFolder(folder))
        assertTrue(repo.commitWidget(widget(1, cell = 5)))
        assertFalse(repo.moveWithinWorkspace(app("one"), 8, 6))
        assertFalse(repo.insertWorkspaceAt(app("two"), 10))
        assertEquals(FolderRestoreResult.NO_ROOM, repo.restoreFolder(removed))
        assertEquals(8, db.workspaceItemDao().getAll().single().cellIndex)
    }

    @Test fun resizePreservesWidgetRectangleAndReflowsIcons() = runBlocking {
        assertTrue(repo.commitWidget(widget(1, cell = 5)))
        assertTrue(repo.insertWorkspaceAt(app("one"), 3))
        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(3, 5)))
        assertEquals(4, db.widgetDao().all().single().cellIndex)
        assertFalse(db.workspaceItemDao().getAll().single().cellIndex in setOf(4, 5, 7, 8))
        val before = db.widgetDao().all()
        assertEquals(GridResizeResult.TOO_MANY_ITEMS, repo.resizeGrid(GridCanvas(2, 2)))
        assertEquals(before, db.widgetDao().all())
    }

    @Test fun restoreNeverDeletesCommittedWidgets() = runBlocking {
        val page = requireNotNull(repo.createPage())
        val original = widget(1, page, 5).copy(ownerToken = "owner")
        assertTrue(repo.commitWidget(original))
        val stored = db.widgetDao().all().single()
        val snapshot = repo.exportLayout().copy(columns = 5)
        repo.restorePreview(snapshot) { true }
        repo.applyRestore(snapshot)
        assertEquals(stored.copy(cellIndex = 6), db.widgetDao().all().single())
        val beforeItems = db.workspaceItemDao().getAll()
        val beforeFolders = db.folderDao().getAll()
        val beforePages = db.workspacePageDao().getAll()
        val beforeGrid = db.workspaceGridDao().get()
        val conflicting = snapshot.copy(pins = listOf(dev.vladon.vesna.launcher.data.PinSnapshot("incoming", "Main", 1, 7, null, null, null, null)))
        try {
            repo.applyRestore(conflicting)
            throw AssertionError("Overlapping widget must reject restore")
        } catch (_: LayoutSnapshotException) { }
        assertEquals(stored.copy(cellIndex = 6), db.widgetDao().all().single())
        assertEquals(beforeItems, db.workspaceItemDao().getAll())
        assertEquals(beforeFolders, db.folderDao().getAll())
        assertEquals(beforePages, db.workspacePageDao().getAll())
        assertEquals(beforeGrid, db.workspaceGridDao().get())
    }

    @Test fun folderDisplacementSkipsWidgetCells() = runBlocking {
        assertTrue(repo.insertWorkspaceAt(app("one"), 0))
        val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 3, pageId = DEFAULT_WORKSPACE_PAGE_ID))
        val folder = Folder(folderId, "Folder", 3, DEFAULT_WORKSPACE_PAGE_ID)
        assertTrue(repo.commitWidget(widget(1, cell = 1)))
        assertTrue(repo.moveFolderToCell(folder, DEFAULT_WORKSPACE_PAGE_ID, 0, GridCanvas.DEFAULT))
        assertEquals(3, db.workspaceItemDao().getAll().single().cellIndex)
    }

    @Test fun fractionalPlacementAndWidgetFootprintsRejectOverlapWithoutWrites() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        assertTrue(repo.insertWorkspaceAtPosition(app("fractional"), page, 0.5f, 2f))
        val before = db.workspaceItemDao().getAll()
        assertFalse(repo.commitWidget(widget(1, cell = 9)))
        assertTrue(repo.commitWidget(widget(2, cell = 0)))
        assertFalse(repo.insertWorkspaceAtPosition(app("blocked"), page, 0.5f, 1.5f))
        assertEquals(before, db.workspaceItemDao().getAll())
        assertEquals(1, db.widgetDao().count())
    }

    @Test fun integerMovesSnapFractionalSourcesWithoutOverlappingOtherPins() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val a = app("a")
        val b = app("b")
        assertTrue(repo.insertWorkspaceAtPosition(a, page, 0.5f, 0f))
        assertTrue(repo.insertWorkspaceAtPosition(b, page, 2.5f, 0f))
        assertTrue(repo.moveWithinWorkspace(a, 0, 1, page))
        val after = db.workspaceItemDao().getAll()
        assertEquals(null, after.single { it.packageName == "a" }.exactX)
        assertEquals(1, after.single { it.packageName == "a" }.cellIndex)
        assertFalse(repo.moveWithinWorkspace(b, 2, 1, page))
        assertEquals(after, db.workspaceItemDao().getAll())
    }

    @Test fun fractionalFolderMemberRespectsWidgetAndDissolvesAtExactFolderPosition() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 12, exactX = 0f, exactY = 3.5f))
        val first = db.workspaceItemDao().insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
            packageName = "first", className = "Main", container = "WORKSPACE", cellIndex = 0,
            folderId = folderId, pageId = null,
        ))
        val second = db.workspaceItemDao().insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
            packageName = "second", className = "Main", container = "WORKSPACE", cellIndex = 1,
            folderId = folderId, pageId = null,
        ))
        assertTrue(repo.commitWidget(widget(1)))
        val before = db.workspaceItemDao().getAll()
        assertFalse(repo.moveFolderMemberToPosition(first, folderId, page, page, 0.5f, 0.5f))
        assertEquals(before, db.workspaceItemDao().getAll())
        assertTrue(repo.moveFolderMemberToPosition(first, folderId, page, page, 1.5f, 2.5f))
        val after = db.workspaceItemDao().getAll()
        assertEquals(2.5f, after.single { it.id == first }.exactY)
        assertEquals(3.5f, after.single { it.id == second }.exactY)
        assertEquals(null, db.folderDao().getById(folderId))
    }

    @Test fun staleFolderDropTargetsCannotChangeReplacementRows() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val old = app("old")
        val replacement = app("replacement")
        val dragged = app("dragged")
        assertTrue(repo.insertWorkspaceAt(old, 0, page))
        val oldId = db.workspaceItemDao().getAll().single().id
        db.workspaceItemDao().deleteById(oldId)
        assertTrue(repo.insertWorkspaceAt(replacement, 0, page))
        val replacementRow = db.workspaceItemDao().getAll().single()
        assertFalse(repo.createFolderFromDrop(dragged, 0, "Folder", WorkspaceRepository.FolderDropSource.Drawer, page, expectedTarget = old.key))
        assertFalse(repo.createFolderFromDrop(dragged, 0, "Folder", WorkspaceRepository.FolderDropSource.Drawer, page, expectedTargetPinId = oldId))
        assertEquals(listOf(replacementRow), db.workspaceItemDao().getAll())
        assertTrue(db.folderDao().getAll().isEmpty())
        val folderId = db.folderDao().insert(FolderEntity(title = "Existing", cellIndex = 3, pageId = page))
        assertFalse(repo.addToFolder(dragged, folderId, WorkspaceRepository.FolderDropSource.Drawer, expectedPageId = page, expectedCell = 2))
        assertTrue(db.workspaceItemDao().getAll().none { it.folderId == folderId })
        assertTrue(repo.addToFolder(dragged, folderId, WorkspaceRepository.FolderDropSource.Drawer, expectedPageId = page, expectedCell = 3))
        assertEquals(dragged.key.packageName, db.workspaceItemDao().getAll().single { it.folderId == folderId }.packageName)
    }

    @Test fun cancelledPendingPlacementLeavesNoRow() = runBlocking {
        val pending = async(start = CoroutineStart.LAZY) { repo.commitWidget(widget(1)) }
        pending.cancelAndJoin()
        assertEquals(0, db.widgetDao().count())
        assertTrue(repo.insertWorkspaceAt(app("one"), 0))
    }

    @Test fun replayedCommitKeepsExistingWidgetAndRejectsConflictingIdentity() = runBlocking {
        assertTrue(repo.commitWidget(widget(1)))
        assertTrue(repo.commitWidget(widget(1)))
        assertFalse(repo.commitWidget(widget(1, cell = 2)))
        assertFalse(repo.commitWidget(widget(1).copy(providerPackage = "different")))
        assertEquals(1, db.widgetDao().count())
        assertEquals(0, db.widgetDao().all().single().cellIndex)
    }

    @Test fun widgetMoveAndResizeRejectCollisionsAndStaleSource() = runBlocking {
        assertTrue(repo.commitWidget(widget(1)))
        assertTrue(repo.commitWidget(widget(2, cell = 2)))
        val original = db.widgetDao().all().single { it.appWidgetId == 1 }
        assertFalse(repo.updateWidgetPlacement(original, 0, 3, 2))
        assertTrue(repo.updateWidgetPlacement(original, 4, 2, 2))
        assertFalse(repo.updateWidgetPlacement(original, 8, 2, 2))
        val moved = db.widgetDao().all().single { it.appWidgetId == 1 }
        assertFalse(repo.updateWidgetPlacement(moved, 4, 3, 2))
        assertEquals(2, db.widgetDao().all().single { it.appWidgetId == 2 }.cellIndex)
        assertEquals(4, db.widgetDao().all().single { it.appWidgetId == 1 }.cellIndex)
    }

    @Test fun placementAndResizeOverlapPreferencesAreIndependent() = runBlocking {
        val settings = WorkspacePreferences(preferences)
        assertTrue(repo.insertWorkspaceAt(app("pinned"), 0))
        assertTrue(repo.commitWidget(widget(1, cell = 1)))
        assertFalse(settings.widgetOverlapOnPlacement)
        assertFalse(settings.widgetOverlapOnResize)
        var first = db.widgetDao().all().single()
        assertFalse(repo.updateWidgetPlacement(first, 0, 2, 2))
        assertFalse(repo.updateWidgetPlacement(first, 0, 3, 2))

        settings.widgetOverlapOnPlacement = true
        assertTrue(repo.commitWidget(widget(2, cell = 0)))
        first = db.widgetDao().all().single { it.appWidgetId == 1 }
        assertTrue(repo.updateWidgetPlacement(first, 0, 2, 2))
        first = db.widgetDao().all().single { it.appWidgetId == 1 }
        assertFalse(repo.updateWidgetPlacement(first, 0, 3, 2))
        val second = db.widgetDao().all().single { it.appWidgetId == 2 }
        assertTrue(repo.removeWidget(second))

        settings.widgetOverlapOnPlacement = false
        settings.widgetOverlapOnResize = true
        first = db.widgetDao().all().single { it.appWidgetId == 1 }
        assertTrue(repo.updateWidgetPlacement(first, 1, 2, 2))
        first = db.widgetDao().all().single { it.appWidgetId == 1 }
        assertTrue(repo.updateWidgetPlacement(first, 0, 3, 2))

        settings.widgetOverlapOnPlacement = true
        assertTrue(repo.commitWidget(widget(3, cell = 0)))
        first = db.widgetDao().all().single { it.appWidgetId == 1 }
        assertTrue(repo.updateWidgetPlacement(first, 0, 4, 2))
    }

    @Test fun overlappingWidgetsSurviveResizeAndRestoreWithoutChangingGeometry() = runBlocking {
        val settings = WorkspacePreferences(preferences)
        settings.widgetOverlapOnPlacement = true
        assertTrue(repo.commitWidget(widget(1, cell = 5)))
        assertTrue(repo.commitWidget(widget(2, cell = 5)))
        settings.widgetOverlapOnPlacement = false

        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(6, 7)))
        val resized = db.widgetDao().all().sortedBy { it.appWidgetId }
        assertEquals(2, resized.size)
        assertEquals(resized[0].cellIndex, resized[1].cellIndex)
        assertEquals(resized[0].spanX, resized[1].spanX)
        assertEquals(resized[0].spanY, resized[1].spanY)

        val snapshot = repo.exportLayout().copy(columns = 5, pins = emptyList())
        repo.restorePreview(snapshot) { true }
        repo.applyRestore(snapshot)
        val restored = db.widgetDao().all().sortedBy { it.appWidgetId }
        assertEquals(2, restored.size)
        assertEquals(resized[0].copy(cellIndex = 6), restored[0])
        assertEquals(resized[1].copy(cellIndex = 6), restored[1])

        val before = db.widgetDao().all()
        val conflicting = snapshot.copy(pins = listOf(
            dev.vladon.vesna.launcher.data.PinSnapshot("incoming", "Main", 0, 6, null, null, null, null),
        ))
        try {
            repo.applyRestore(conflicting)
            throw AssertionError("Overlapping widget must reject restore")
        } catch (_: LayoutSnapshotException) { }
        assertEquals(before, db.widgetDao().all())
    }

    @Test fun resizeTransactionsRejectLockAndCompetingStaleSources() = runBlocking {
        assertTrue(repo.commitWidget(widget(1, cell = 5)))
        val original = db.widgetDao().all().single()
        preferences.edit().putBoolean(WorkspacePreferences.LAYOUT_LOCKED, true).commit()
        assertFalse(repo.updateWidgetPlacement(original, 4, 3, 2))
        assertEquals(original, db.widgetDao().all().single())
        preferences.edit().putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false).commit()

        val access = FolderRenameAccess().apply { allowed.set(true) }
        val oldGeneration = access.generation.get()
        access.generation.incrementAndGet()
        assertFalse(repo.updateWidgetPlacement(original, 4, 3, 2, access, oldGeneration))
        assertEquals(original, db.widgetDao().all().single())

        val left = async { repo.updateWidgetPlacement(original, 4, 3, 2) }
        val top = async { repo.updateWidgetPlacement(original, 1, 2, 3) }
        assertEquals(1, listOf(left.await(), top.await()).count { it })
        val saved = db.widgetDao().all().single()
        assertTrue(saved == original.copy(cellIndex = 4, spanX = 3) ||
            saved == original.copy(cellIndex = 1, spanY = 3))
        assertFalse(repo.updateWidgetPlacement(original, 0, 3, 3))
        assertEquals(saved, db.widgetDao().all().single())
    }

    @Test fun widgetMutationsAcceptCurrentSessionAuthorization() = runBlocking {
        val access = FolderRenameAccess().apply { allowed.set(true) }
        val generation = access.generation.get()
        assertTrue(repo.commitWidget(widget(1, cell = 5), access, generation))
        val original = db.widgetDao().all().single()

        assertTrue(repo.updateWidgetPlacement(original, 4, 3, 2, access, generation))
        val saved = db.widgetDao().all().single()
        assertEquals(4, saved.cellIndex)
        assertEquals(3, saved.spanX)
        assertEquals(2, saved.spanY)
    }

    @Test fun widgetCommitRejectsAccessRevokedAndAllowedAgain() = runBlocking {
        val access = FolderRenameAccess().apply { allowed.set(true) }
        val oldGeneration = access.generation.get()
        access.allowed.set(false)
        access.generation.incrementAndGet()
        access.allowed.set(true)

        assertFalse(repo.commitWidget(widget(7), access, oldGeneration))
        assertEquals(0, db.widgetDao().count())
    }

    @Test fun widgetRemovalRejectsStaleAndLockedRowsAndUndoRestoresTheSameIdentity() = runBlocking {
        assertTrue(repo.commitWidget(widget(1)))
        val original = db.widgetDao().all().single()
        assertTrue(repo.updateWidgetPlacement(original, 4, 2, 2))
        val moved = db.widgetDao().all().single()
        assertFalse(repo.removeWidget(original))
        assertEquals(moved, db.widgetDao().all().single())

        preferences.edit().putBoolean(WorkspacePreferences.LAYOUT_LOCKED, true).commit()
        assertFalse(repo.removeWidget(moved))
        assertEquals(moved, db.widgetDao().all().single())
        preferences.edit().putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false).commit()
        assertTrue(repo.removeWidget(moved))
        assertEquals(0, db.widgetDao().count())

        assertTrue(repo.commitWidget(moved))
        assertEquals(moved, db.widgetDao().all().single())
    }

    @Test fun competingPlacementsOnlyCommitOne() = runBlocking {
        val first = async { repo.commitWidget(widget(1)) }
        val second = async { repo.commitWidget(widget(2)) }
        assertEquals(1, listOf(first.await(), second.await()).count { it })
        assertEquals(1, db.widgetDao().count())
    }
}
