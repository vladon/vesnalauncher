package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemDao
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Regression for VESNA-BUG-003: dock rows that are folder members (folderId set,
 * container kept DOCK after a folder drag) must not count toward
 * [WorkspaceRepository.addToDock] capacity or append order — the dock renders and
 * inserts top-level entries only, so a hidden member must not consume a slot.
 * Runs against an isolated in-memory Room database; the production database is
 * never touched.
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceRepositoryDockFolderTest {

    private lateinit var db: LauncherDatabase
    private lateinit var dao: WorkspaceItemDao
    private lateinit var repo: WorkspaceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .allowMainThreadQueries()
            .build()
        val prefs = context.getSharedPreferences(
            "dock-folder-qa-${UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        dao = db.workspaceItemDao()
        repo = WorkspaceRepository(dao, db, db.folderDao(), prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun app(pkg: String) = LauncherApp(AppKey(pkg, "$pkg.Activity"), pkg)

    private suspend fun seedDockRow(pkg: String, cellIndex: Int, folderId: Long? = null) {
        dao.insert(
            WorkspaceItemEntity(
                packageName = pkg,
                className = "$pkg.Activity",
                container = "DOCK",
                cellIndex = cellIndex,
                folderId = folderId,
            ),
        )
    }

    /** Three visible dock icons plus a folder member must leave room to append at slot 3. */
    @Test
    fun folderMemberDoesNotConsumeCapacityOrAppendOrder() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 14))
        seedDockRow("com.google.android.calendar", 0)
        seedDockRow("com.android.camera2", 1)
        seedDockRow("com.android.chrome", 2)
        // DeskClock was dragged into a workspace folder: its row keeps container
        // DOCK and the original slot, but it is no longer visible in the dock.
        seedDockRow("com.google.android.deskclock", 3, folderId)

        assertTrue(repo.addToDock(app("dev.vladon.qa.lifecyclefixture")))

        val dock = dao.getAll().filter { it.container == "DOCK" }
        val topLevel = dock.filter { it.folderId == null }.sortedBy { it.cellIndex }
        assertEquals(listOf(0, 1, 2, 3), topLevel.map { it.cellIndex })
        assertEquals(
            listOf(
                "com.google.android.calendar",
                "com.android.camera2",
                "com.android.chrome",
                "dev.vladon.qa.lifecyclefixture",
            ),
            topLevel.map { it.packageName },
        )
        // The folder-member row is preserved untouched.
        val clock = dock.first { it.packageName == "com.google.android.deskclock" }
        assertEquals(folderId, clock.folderId)
        assertEquals(3, clock.cellIndex)
    }

    /** A dock with both pages' top-level entries is genuinely full and rejects appends. */
    @Test
    fun fullDockStillRejectsAddToDock() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 14))
        repeat(DockPages.totalCapacity(DockPages.DEFAULT_CAPACITY)) { index ->
            seedDockRow("dev.vladon.qa.dock$index", DockPages.globalSlot(index / 5, index % 5, 5))
        }
        // A hidden folder member never counts toward the two-page capacity.
        seedDockRow("com.google.android.deskclock", 8, folderId)

        assertFalse(repo.addToDock(app("com.other.app")))
        assertEquals(DockPages.totalCapacity(DockPages.DEFAULT_CAPACITY) + 1, dao.getAll().count { it.container == "DOCK" })
    }

    @Test
    fun dockInsertRollsBackTheNewPinAndSlotShiftsTogether() = runBlocking {
        seedDockRow("com.example.first", 0)
        seedDockRow("com.example.middle", 1)
        seedDockRow("com.example.last", 2)
        val incoming = app("com.example.incoming")
        val before = dao.getAll().sortedBy { it.id }
        val failpoint = "dock slot shift interrupted"
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL(
            "CREATE TRIGGER fail_dock_slot_shift BEFORE UPDATE OF cellIndex ON workspace_items " +
                "WHEN OLD.packageName = 'com.example.last' AND NEW.cellIndex = 3 " +
                "BEGIN SELECT RAISE(ABORT, '$failpoint'); END",
        )
        val failure = try {
            repo.insertIntoDock(incoming, slot = 1)
            error("Expected the dock slot shift to abort")
        } catch (expected: SQLiteConstraintException) {
            expected
        }
        assertTrue(failure.message.orEmpty().contains(failpoint))
        assertEquals("A rejected drop must not leave a saved pin or shift other pins", before, dao.getAll().sortedBy { it.id })

        sqlite.execSQL("DROP TRIGGER fail_dock_slot_shift")
        assertTrue(repo.insertIntoDock(incoming, slot = 1))
        val dock = dao.getAll().sortedBy { it.cellIndex }
        assertEquals(listOf(0, 1, 2, 3), dock.map { it.cellIndex })
        assertEquals(listOf("com.example.first", incoming.packageName, "com.example.middle", "com.example.last"), dock.map { it.packageName })
        assertEquals(before.map { it.id }, dock.filterNot { it.packageName == incoming.packageName }.map { it.id })
    }

    /**
     * Regression for VESNA-BUG-006: when the same app has a hidden dock row that is
     * a folder member (its dock icon was dragged into a folder) plus a visible
     * top-level dock row (re-pinned from the drawer), a dock-to-workspace drag must
     * move the visible row. The hidden member is seeded first so the pre-fix
     * first-match lookup without a folderId filter picked it.
     */
    @Test
    fun moveDockToWorkspaceMovesVisibleRowNotHiddenFolderMember() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 14))
        seedDockRow("com.google.android.deskclock", 3, folderId)
        seedDockRow("com.google.android.deskclock", 3)

        val rows = dao.getAll()
        val hidden = rows.single { it.folderId == folderId }
        val visible = rows.single { it.packageName == "com.google.android.deskclock" && it.folderId == null }
        assertTrue("hidden row must precede the visible row", hidden.id < visible.id)

        assertFalse(repo.moveDockToWorkspace(hidden.id, 15))
        assertTrue(repo.moveDockToWorkspace(visible.id, 15))

        val after = dao.getAll()
        val moved = after.single { it.id == visible.id }
        assertEquals("WORKSPACE", moved.container)
        assertEquals(15, moved.cellIndex)
        assertNull(moved.folderId)
        val member = after.single { it.id == hidden.id }
        assertEquals("DOCK", member.container)
        assertEquals(3, member.cellIndex)
        assertEquals(folderId, member.folderId)
        assertEquals(14, db.folderDao().getById(folderId)?.cellIndex)
    }

    @Test
    fun dockFolderCreationRollsBackOnMembershipFailure() = runBlocking {
        seedDockRow("target", 0)
        seedDockRow("source", 1)
        val before = dao.getAll().sortedBy { it.id }
        val targetId = before.single { it.packageName == "target" }.id
        val sourceId = before.single { it.packageName == "source" }.id
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL(
            "CREATE TRIGGER fail_folder_membership BEFORE UPDATE OF folderId ON workspace_items " +
                "WHEN OLD.packageName = 'source' " +
                "BEGIN SELECT RAISE(ABORT, 'membership interrupted'); END",
        )
        try {
            repo.createDockFolder(app("source"), targetId, "Folder", WorkspaceRepository.FolderDropSource.Dock(sourceId))
            error("Expected folder membership update to abort")
        } catch (expected: SQLiteConstraintException) {
            assertTrue(expected.message.orEmpty().contains("membership interrupted"))
        }
        assertEquals(before, dao.getAll().sortedBy { it.id })
        assertTrue(db.folderDao().getAll().isEmpty())
        sqlite.execSQL("DROP TRIGGER fail_folder_membership")
    }

    @Test
    fun dockFolderUndoDoesNotReplaceNewerDockContent() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 0, pageId = null, container = "DOCK"))
        seedDockRow("member", 0, folderId)
        val folder = Folder(folderId, "Folder", 0, null, Container.DOCK)
        val undo = requireNotNull(repo.unpinFolder(folder))
        seedDockRow("new", 0)

        assertEquals(FolderRestoreResult.NO_ROOM, repo.restoreFolder(undo))
        assertEquals("new", dao.getAll().single { it.folderId == null && it.container == "DOCK" }.packageName)
        assertNull(db.folderDao().getById(folderId))
    }

    @Test
    fun dockFolderCreationAndDissolutionPreserveTargetSlot() = runBlocking {
        seedDockRow("first", 0)
        seedDockRow("target", 1)
        seedDockRow("last", 2)
        val targetId = dao.getAll().single { it.packageName == "target" }.id

        assertTrue(repo.createDockFolder(app("camera"), targetId, "Folder", WorkspaceRepository.FolderDropSource.Drawer))
        val folder = db.folderDao().getAll().single()
        assertEquals("DOCK", folder.container)
        assertNull(folder.pageId)
        assertEquals(1, folder.cellIndex)
        val members = dao.getAll().filter { it.folderId == folder.id }.sortedBy { it.cellIndex }
        assertEquals(listOf("target", "camera"), members.map { it.packageName })
        val cameraId = members.single { it.packageName == "camera" }.id
        assertEquals(FolderRemovalResult.REMOVED, repo.removeFromFolder(cameraId, folder.id, 1))
        assertNull(db.folderDao().getById(folder.id))
        val rows = dao.getAll()
        val target = rows.single { it.id == targetId }
        assertEquals("DOCK", target.container)
        assertNull(target.folderId)
        assertEquals(1, target.cellIndex)
        assertEquals(2, rows.single { it.packageName == "last" }.cellIndex)
    }

    @Test
    fun mixedDockInsertionReordersFolderAndCountsCapacity() = runBlocking {
        val capacity = DockPages.totalCapacity(DockPages.DEFAULT_CAPACITY)
        repeat(capacity - 1) { seedDockRow("app$it", DockPages.globalSlot(it / 5, it % 5, 5)) }
        val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 12, pageId = null, container = "DOCK"))
        assertFalse(repo.insertIntoDock(app("new"), 1))
        val first = dao.getAll().single { it.packageName == "app0" }
        dao.deleteById(first.id)
        assertTrue(repo.insertIntoDock(app("new"), 1))
        val folder = db.folderDao().getById(folderId)!!
        assertEquals(12, folder.cellIndex)
        val ranks = dao.getAll().filter { it.container == "DOCK" && it.folderId == null }.map { it.cellIndex } + folder.cellIndex
        assertEquals((0..4).toList() + (8..12).toList(), ranks.sorted())
    }

    @Test
    fun dockFolderCreationLeavesSourceGap() = runBlocking {
        listOf("first", "target", "source", "maps", "chrome").forEachIndexed { index, pkg ->
            seedDockRow(pkg, index)
        }
        val rows = dao.getAll()
        val targetId = rows.single { it.packageName == "target" }.id
        val sourceId = rows.single { it.packageName == "source" }.id

        assertTrue(repo.createDockFolder(app("source"), targetId, "", WorkspaceRepository.FolderDropSource.Dock(sourceId, 2)))

        val folder = db.folderDao().getAll().single()
        assertEquals(1, folder.cellIndex)
        val topLevel = dao.getAll().filter { it.container == "DOCK" && it.folderId == null }
        assertEquals(0, topLevel.single { it.packageName == "first" }.cellIndex)
        assertEquals(3, topLevel.single { it.packageName == "maps" }.cellIndex)
        assertEquals(4, topLevel.single { it.packageName == "chrome" }.cellIndex)
        assertTrue(topLevel.none { it.cellIndex == 2 })
        assertTrue(db.folderDao().getAll().none { it.container == "DOCK" && it.cellIndex == 2 })
    }

    @Test
    fun staleDockTargetRollsBack() = runBlocking {
        seedDockRow("old", 1)
        val oldId = dao.getAll().single().id
        val expected = DockPlacementExpectation(1, DockIdentity.App(oldId))
        dao.deleteById(oldId)
        seedDockRow("replacement", 1)
        val before = dao.getAll().sortedBy { it.id }

        assertFalse(repo.insertIntoDock(app("incoming"), 1, expected))
        assertFalse(repo.createDockFolder(app("incoming"), oldId, "", WorkspaceRepository.FolderDropSource.Drawer, expected))
        assertEquals(before, dao.getAll().sortedBy { it.id })
        assertTrue(db.folderDao().getAll().isEmpty())
    }

    @Test
    fun folderInsertionAndFolderOntoFolderKeepDistinctMemberships() = runBlocking {
        listOf("phone", "messages", "maps", "chrome").forEachIndexed { index, pkg ->
            seedDockRow(pkg, index)
        }
        val folderId = db.folderDao().insert(FolderEntity(title = "F", cellIndex = 7, pageId = 1, container = "WORKSPACE"))
        val folder = Folder(folderId, "F", 7, 1, Container.WORKSPACE)
        assertTrue(repo.moveFolderToDock(folder, 0))
        assertEquals(0, db.folderDao().getById(folderId)?.cellIndex)
        assertEquals(listOf(1, 2, 3, 4), dao.getAll().sortedBy { it.cellIndex }.map { it.cellIndex })
        val fMember = dao.insert(WorkspaceItemEntity(packageName = "f.member", className = "Main", container = "WORKSPACE", cellIndex = 0, folderId = folderId))

        dao.deleteById(dao.getAll().single { it.cellIndex == 2 }.id)
        val otherId = db.folderDao().insert(FolderEntity(title = "G", cellIndex = 2, pageId = null, container = "DOCK"))
        val gMember = dao.insert(WorkspaceItemEntity(packageName = "g.member", className = "Main", container = "WORKSPACE", cellIndex = 0, folderId = otherId))
        dao.deleteById(dao.getAll().single { it.cellIndex == 1 }.id)
        assertTrue(repo.reorderDockEntry(DockIdentity.Folder(folderId), 2, DockPlacementExpectation(2, DockIdentity.Folder(otherId)), 0))

        val moved = requireNotNull(db.folderDao().getById(folderId))
        val other = requireNotNull(db.folderDao().getById(otherId))
        assertEquals(2, moved.cellIndex)
        assertEquals(1, other.cellIndex)
        assertEquals(folderId, dao.getAll().single { it.id == fMember }.folderId)
        assertEquals(otherId, dao.getAll().single { it.id == gMember }.folderId)
        assertTrue(dao.getAll().none { it.container == "DOCK" && it.folderId == null && it.cellIndex == 0 })
        assertTrue(db.folderDao().getAll().none { it.container == "DOCK" && it.cellIndex == 0 })
    }

    @Test
    fun fullDockPageRejectsWorkspaceFolderWithoutChangingAnything() = runBlocking {
        repeat(5) { seedDockRow("app$it", it) }
        val folderId = db.folderDao().insert(FolderEntity(title = "F", cellIndex = 7, pageId = 1, container = "WORKSPACE"))
        dao.insert(WorkspaceItemEntity(packageName = "member", className = "member.Activity", container = "WORKSPACE", cellIndex = 0, folderId = folderId))
        val beforeItems = dao.getAll().sortedBy { it.id }
        val beforeFolders = db.folderDao().getAll().sortedBy { it.id }

        assertFalse(repo.moveFolderToDock(Folder(folderId, "F", 7, 1, Container.WORKSPACE), 0))
        assertEquals(beforeItems, dao.getAll().sortedBy { it.id })
        assertEquals(beforeFolders, db.folderDao().getAll().sortedBy { it.id })
    }

    @Test
    fun dockFolderMoveRejectsWidgetOccupiedCell() = runBlocking {
        val saved = FolderEntity(title = "Folder", cellIndex = 0, pageId = null, container = "DOCK")
        val folderId = db.folderDao().insert(saved)
        db.widgetDao().insert(
            WidgetEntity(appWidgetId = 1, providerPackage = "widget", providerClass = "widget.Provider", pageId = 1, cellIndex = 2, spanX = 2, spanY = 1),
        )
        val before = db.folderDao().getById(folderId)
        assertFalse(repo.moveDockFolderToWorkspace(Folder(folderId, "Folder", 0, null, Container.DOCK), 1, 3))
        assertEquals(before, db.folderDao().getById(folderId))
    }

    @Test
    fun movingFolderMemberToDockDissolvesAtOriginalSlot() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "F", cellIndex = 1, pageId = null, container = "DOCK"))
        seedDockRow("remaining", 0, folderId)
        seedDockRow("moved", 1, folderId)
        val rows = dao.getAll()
        val remainingId = rows.single { it.packageName == "remaining" }.id
        val movedId = rows.single { it.packageName == "moved" }.id

        assertTrue(repo.moveFolderMemberToDock(movedId, Folder(folderId, "F", 1, null, Container.DOCK), 4, DockPlacementExpectation(4, null), false))

        assertNull(db.folderDao().getById(folderId))
        val after = dao.getAll().associateBy { it.id }
        assertEquals(setOf(remainingId, movedId), after.keys)
        assertEquals("DOCK", after.getValue(remainingId).container)
        assertNull(after.getValue(remainingId).folderId)
        assertEquals(1, after.getValue(remainingId).cellIndex)
        assertEquals("DOCK", after.getValue(movedId).container)
        assertNull(after.getValue(movedId).folderId)
        assertEquals(4, after.getValue(movedId).cellIndex)
    }

    @Test
    fun movingFolderMemberToFullDockPageRollsBack() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "F", cellIndex = 7, pageId = 1, container = "WORKSPACE"))
        val memberId = dao.insert(WorkspaceItemEntity(packageName = "member", className = "member.Activity", container = "WORKSPACE", cellIndex = 0, folderId = folderId))
        dao.insert(WorkspaceItemEntity(packageName = "other", className = "other.Activity", container = "WORKSPACE", cellIndex = 1, folderId = folderId))
        repeat(5) { seedDockRow("app$it", it) }
        val beforeItems = dao.getAll().sortedBy { it.id }
        val beforeFolders = db.folderDao().getAll().sortedBy { it.id }
        val targetId = beforeItems.single { it.packageName == "app1" }.id

        assertFalse(repo.moveFolderMemberToDock(memberId, Folder(folderId, "F", 7, 1, Container.WORKSPACE), 1, DockPlacementExpectation(1, DockIdentity.App(targetId)), false))
        assertEquals(beforeItems, dao.getAll().sortedBy { it.id })
        assertEquals(beforeFolders, db.folderDao().getAll().sortedBy { it.id })
    }

    @Test
    fun folderMemberOntoDockAppCreatesFolderInTargetCell() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "F", cellIndex = 7, pageId = 1, container = "WORKSPACE"))
        val movedId = dao.insert(WorkspaceItemEntity(packageName = "moved", className = "moved.Activity", container = "WORKSPACE", cellIndex = 0, folderId = folderId))
        val remainingId = dao.insert(WorkspaceItemEntity(packageName = "remaining", className = "remaining.Activity", container = "WORKSPACE", cellIndex = 1, folderId = folderId))
        seedDockRow("target", 3)
        val targetId = dao.getAll().single { it.packageName == "target" }.id

        assertTrue(repo.moveFolderMemberToDock(movedId, Folder(folderId, "F", 7, 1, Container.WORKSPACE), 3, DockPlacementExpectation(3, DockIdentity.App(targetId)), true))

        assertNull(db.folderDao().getById(folderId))
        val newFolder = db.folderDao().getAll().single()
        assertEquals("DOCK", newFolder.container)
        assertNull(newFolder.pageId)
        assertEquals(3, newFolder.cellIndex)
        val rows = dao.getAll()
        assertEquals(setOf(movedId, targetId), rows.filter { it.folderId == newFolder.id }.map { it.id }.toSet())
        val remaining = rows.single { it.id == remainingId }
        assertEquals("WORKSPACE", remaining.container)
        assertEquals(1L, remaining.pageId)
        assertEquals(7, remaining.cellIndex)
        assertNull(remaining.folderId)
    }

    @Test
    fun staleDockSourceCannotMoveOrGroup() = runBlocking {
        seedDockRow("dock", 0)
        val id = dao.getAll().single().id
        db.openHelper.writableDatabase.execSQL(
            "UPDATE workspace_items SET cellIndex = 3 WHERE id = ?",
            arrayOf(id),
        )
        val before = dao.getAll().sortedBy { it.id }

        assertFalse(repo.moveDockToWorkspace(id, 7, 1, 0))
        assertFalse(repo.reorderDockEntry(DockIdentity.App(id), 1, DockPlacementExpectation(1, null), 0))
        assertEquals(before, dao.getAll().sortedBy { it.id })
    }

    @Test
    fun staleWorkspaceTargetCannotFormFolderFromDockPin() = runBlocking {
        seedDockRow("dock", 0)
        val dockId = dao.getAll().single().id
        val oldTargetId = dao.insert(
            WorkspaceItemEntity(packageName = "old", className = "old.Activity", container = "WORKSPACE", cellIndex = 7, pageId = 1),
        )
        dao.deleteById(oldTargetId)
        dao.insert(
            WorkspaceItemEntity(packageName = "new", className = "new.Activity", container = "WORKSPACE", cellIndex = 7, pageId = 1),
        )
        val before = dao.getAll().sortedBy { it.id }
        val foldersBefore = db.folderDao().getAll()

        assertFalse(repo.createFolderFromDrop(app("dock"), 7, "", WorkspaceRepository.FolderDropSource.Dock(dockId, 0), 1, oldTargetId))
        assertEquals(before, dao.getAll().sortedBy { it.id })
        assertEquals(foldersBefore, db.folderDao().getAll())
        assertTrue(db.folderDao().getAll().isEmpty())
    }

    @Test
    fun duplicateDockPinsReorderAndMoveByTheirOwnIds() = runBlocking {
        seedDockRow("com.example.contacts", 0)
        seedDockRow("com.example.calendar", 1)
        seedDockRow("com.example.contacts", 2)
        val before = dao.getAll().sortedBy { it.cellIndex }
        val (first, middle, dragged) = before

        assertTrue(repo.reorderDock(dragged.id, 0))
        assertEquals(
            listOf(dragged.id, first.id, middle.id),
            dao.getAll().sortedBy { it.cellIndex }.map { it.id },
        )
        assertTrue(repo.moveDockToWorkspace(dragged.id, 7))
        val after = dao.getAll().associateBy { it.id }
        assertEquals(dragged.copy(container = "WORKSPACE", cellIndex = 7, pageId = DEFAULT_WORKSPACE_PAGE_ID), after.getValue(dragged.id))
        assertEquals(first.copy(cellIndex = 1), after.getValue(first.id))
        assertFalse(repo.reorderDock(dragged.id, 1))
        assertFalse(repo.moveDockToWorkspace(dragged.id, 8))
        assertEquals(after, dao.getAll().associateBy { it.id })
    }
}
