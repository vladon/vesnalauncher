package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemDao
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.UUID

/**
 * Regression for the drawer self-drop: dragging a drawer item onto the workspace
 * cell that holds the same app's only top-level pin routes through
 * [WorkspaceRepository.createFolderFromDrop], where the dragged-row lookup (app
 * key, any container) and the target-row lookup (workspace row at the target
 * cell) resolve to the SAME row. The legacy code then put that lone pin into a
 * freshly inserted folder as its single member, turning the pin into a
 * one-member folder. The repository must refuse before any mutation when the
 * resolved source and target row ids are identical, while a drop of one
 * distinct pin onto another still creates a two-member folder. Runs against an
 * isolated in-memory Room database; the production database is never touched.
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceRepositoryFolderCreationTest {

    private lateinit var db: LauncherDatabase
    private lateinit var dao: WorkspaceItemDao
    private lateinit var prefs: SharedPreferences
    private lateinit var repo: WorkspaceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .build()
        prefs = context.getSharedPreferences(
            "folder-creation-qa-${UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        dao = db.workspaceItemDao()
        repo = WorkspaceRepository(dao, db, db.folderDao(), prefs) { 0L }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun app(pkg: String) = LauncherApp(AppKey(pkg, "$pkg.Activity"), pkg)

    /** Seeds a top-level WORKSPACE pin; [cellIndex] is its grid cell. */
    private suspend fun seedPin(pkg: String, cellIndex: Int) {
        dao.insert(
            WorkspaceItemEntity(
                packageName = pkg,
                className = "$pkg.Activity",
                container = "WORKSPACE",
                cellIndex = cellIndex,
            ),
        )
    }

    /**
     * The drawer item's only top-level row IS the drop target: the drop must
     * return false and leave the row and the folder table unchanged. With the
     * legacy lookups the same row is claimed by both the dragged and the target
     * arm, so a one-member folder appeared at the pin's cell.
     */
    @Test
    fun selfDropOntoSolePinReturnsFalseAndChangesNothing() = runBlocking {
        seedPin("com.example.contacts", cellIndex = 5)
        val rowsBefore = dao.getAll()
        val foldersBefore = db.folderDao().getAll()

        assertFalse(
            "VESNA-BUG-008: a drawer self-drop must be refused without mutating",
            repo.createFolderFromDrop(app("com.example.contacts"), 5, "Folder", WorkspaceRepository.FolderDropSource.Drawer),
        )

        assertEquals("VESNA-BUG-008: the sole pin must stay untouched", rowsBefore, dao.getAll())
        assertEquals("no folder may be created for a self-drop", foldersBefore, db.folderDao().getAll())
    }

    /** Positive control: a distinct pin dropped onto another still creates a two-member folder. */
    @Test
    fun dropOfDistinctRowOntoOccupiedCellStillCreatesTwoMemberFolder() = runBlocking {
        seedPin("com.example.contacts", cellIndex = 5)
        seedPin("com.example.calendar", cellIndex = 6)

        assertTrue(repo.createFolderFromDrop(app("com.example.calendar"), 5, "Folder", WorkspaceRepository.FolderDropSource.Workspace(6)))

        val folder = db.folderDao().getAll().single { it.cellIndex == 5 }
        assertEquals(
            "both distinct pins become members of the one new folder",
            setOf("com.example.contacts", "com.example.calendar"),
            dao.getAll().mapNotNull { if (it.folderId == folder.id) it.packageName else null }.toSet(),
        )
    }

    @Test
    fun offLatticeFolderCreationRejectsStaleAndCollidingPlacements() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "qa.target", className = "Main", container = "WORKSPACE",
            cellIndex = 4, exactX = 0.25f, exactY = 1.5f,
        ))
        val sourceApp = LauncherApp(AppKey("qa.source", "Main", userSerial = 10), "Work")
        val sourceId = dao.insert(WorkspaceItemEntity(
            packageName = "qa.source", className = "Main", container = "WORKSPACE",
            cellIndex = 0, userSerial = 10,
        ))
        val source = WorkspaceRepository.SubgridFolderDropSource.Workspace(sourceId, page, 0, null, null)
        suspend fun group(
            expectedTarget: Long = targetId,
            targetX: Float? = 0.25f,
            dropX: Float = 0.25f,
            expectedSource: WorkspaceRepository.SubgridFolderDropSource = source,
            dragged: LauncherApp = sourceApp,
        ) = repo.createFolderAtPosition(
            dragged, expectedTarget, page, 4, targetX, 1.5f, dropX, 1.5f, "Tools", expectedSource,
        )
        val original = dao.getAll()
        assertFalse(group(expectedTarget = sourceId))
        assertFalse(group(targetX = 0.5f))
        assertFalse(group(dropX = 0.5f))
        assertFalse(group(expectedSource = source.copy(exactX = 0.5f, exactY = 0f)))
        assertFalse(group(dragged = sourceApp.copy(key = sourceApp.key.copy(userSerial = 0))))
        dao.updateWorkspacePosition(targetId, 4, page, 0.375f, 1.5f)
        assertFalse(group())
        dao.updateWorkspacePosition(targetId, 4, page, 0.25f, 1.5f)
        dao.updateWorkspacePosition(sourceId, 1, page, 1f, 0f)
        assertFalse(group())
        dao.updateWorkspacePosition(sourceId, 0, page)
        val originalTarget = original.single { it.id == targetId }
        dao.deleteById(targetId)
        val replacementId = dao.insert(originalTarget.copy(id = 0, packageName = "qa.replacement"))
        val replaced = dao.getAll()
        assertFalse(group())
        assertEquals(replaced, dao.getAll())
        assertTrue(db.folderDao().getAll().isEmpty())
        dao.deleteById(replacementId)
        assertEquals(targetId, dao.insert(originalTarget))
        assertEquals(original, dao.getAll())
        assertTrue(db.folderDao().getAll().isEmpty())
        val hiddenWork = dao.insert(WorkspaceItemEntity(
            packageName = "qa.hidden.work", className = "Main", container = "WORKSPACE",
            cellIndex = 5, userSerial = 11, restoredPending = true, exactX = 1f, exactY = 1.5f,
        ))
        val blocked = dao.getAll()
        assertFalse(group())
        assertEquals(blocked, dao.getAll())
        assertTrue(db.folderDao().getAll().isEmpty())
        dao.deleteById(hiddenWork)
        val widget = WidgetEntity(
            appWidgetId = 42, providerPackage = "qa.widget", providerClass = "Widget",
            pageId = page, cellIndex = 4, spanX = 1, spanY = 1,
        )
        val widgetId = db.widgetDao().insert(widget)
        assertFalse(group())
        assertEquals(original, dao.getAll())
        assertEquals(widget.copy(id = widgetId), db.widgetDao().all().single())
        assertTrue(db.folderDao().getAll().isEmpty())
        db.widgetDao().deleteById(widgetId)
        assertTrue(group())
        val folder = db.folderDao().getAll().single()
        assertEquals(0.25f, folder.exactX)
        assertEquals(1.5f, folder.exactY)
        val after = dao.getAll().associateBy { it.id }
        val before = original.associateBy { it.id }
        assertEquals(before.getValue(targetId).copy(folderId = folder.id, pageId = null, exactX = null, exactY = null), after.getValue(targetId))
        assertEquals(before.getValue(sourceId).copy(folderId = folder.id, pageId = null), after.getValue(sourceId))
        assertEquals(10L, after.getValue(sourceId).userSerial)
    }

    @Test
    fun offLatticeDrawerGroupingDistinguishesPersonalAndWorkCopies() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "qa.same", className = "Main", container = "WORKSPACE",
            cellIndex = 4, exactX = 0.25f, exactY = 1.5f,
        ))
        val personal = LauncherApp(AppKey("qa.same", "Main", userSerial = 0), "Personal")
        val work = personal.copy(key = personal.key.copy(userSerial = 10))
        val drawer = WorkspaceRepository.SubgridFolderDropSource.Drawer
        val before = dao.getAll()
        suspend fun group(app: LauncherApp) = repo.createFolderAtPosition(
            app, targetId, page, 4, 0.25f, 1.5f, 0.25f, 1.5f, "Tools", drawer,
        )
        assertFalse(group(personal))
        assertEquals(before, dao.getAll())
        assertTrue(db.folderDao().getAll().isEmpty())
        assertTrue(group(work))
        val folder = db.folderDao().getAll().single()
        assertEquals(0.25f, folder.exactX)
        assertEquals(1.5f, folder.exactY)
        val members = dao.getAll().filter { it.folderId == folder.id }
        assertEquals(setOf(0L, 10L), members.map { it.userSerial }.toSet())
        assertEquals(targetId, members.single { it.userSerial == 0L }.id)
    }

    @Test
    fun dockPinsCreateAndJoinOffLatticeFolderOnlyFromTheirExpectedSlots() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "qa.target", className = "Main", container = "WORKSPACE",
            cellIndex = 4, exactX = 0.25f, exactY = 1.5f,
        ))
        val first = LauncherApp(AppKey("qa.first", "Main", userSerial = 10), "First")
        val second = LauncherApp(AppKey("qa.second", "Main", userSerial = 11), "Second")
        val firstId = dao.insert(WorkspaceItemEntity(
            packageName = first.key.packageName, className = first.key.className,
            container = "DOCK", cellIndex = 0, userSerial = first.key.userSerial,
        ))
        val secondId = dao.insert(WorkspaceItemEntity(
            packageName = second.key.packageName, className = second.key.className,
            container = "DOCK", cellIndex = 1, userSerial = second.key.userSerial,
        ))
        val before = dao.getAll().associateBy { it.id }
        suspend fun create(slot: Int) = repo.createFolderAtPosition(
            first, targetId, page, 4, 0.25f, 1.5f, 0.25f, 1.5f, "Tools",
            WorkspaceRepository.SubgridFolderDropSource.Dock(firstId, slot),
        )
        assertFalse(create(1))
        assertEquals(before, dao.getAll().associateBy { it.id })
        assertTrue(create(0))
        val saved = db.folderDao().getAll().single()
        val folder = Folder(saved.id, "Tools", 4, page, Container.WORKSPACE, 0.25f, 1.5f)
        val afterCreation = dao.getAll().associateBy { it.id }
        assertEquals(before.getValue(firstId).copy(folderId = saved.id), afterCreation.getValue(firstId))
        assertEquals(before.getValue(secondId), afterCreation.getValue(secondId))
        assertFalse(repo.addToFolderAtPosition(
            second, folder, 0.25f, 1.5f, WorkspaceRepository.SubgridFolderDropSource.Dock(secondId, 0),
        ))
        assertEquals(afterCreation, dao.getAll().associateBy { it.id })
        assertTrue(repo.addToFolderAtPosition(
            second, folder, 0.25f, 1.5f, WorkspaceRepository.SubgridFolderDropSource.Dock(secondId, 1),
        ))
        val members = dao.getAll().filter { it.folderId == saved.id }
        assertEquals(setOf(targetId, firstId, secondId), members.map { it.id }.toSet())
        assertEquals(10L, members.single { it.id == firstId }.userSerial)
        assertEquals(11L, members.single { it.id == secondId }.userSerial)
        assertEquals(saved, db.folderDao().getById(saved.id))
    }

    @Test
    fun unnamedWorkspaceAndDockFoldersPersistAndCanBeRenamed() = runBlocking {
        seedPin("com.example.workspace.target", cellIndex = 5)
        assertTrue(repo.createFolderFromDrop(
            app("com.example.workspace.new"), 5, "", WorkspaceRepository.FolderDropSource.Drawer,
        ))
        val workspaceFolder = db.folderDao().getAll().single()
        assertEquals("", workspaceFolder.title)
        assertEquals(2, dao.folderMembersInOrder(workspaceFolder.id).size)

        val target = app("com.example.dock.target")
        assertTrue(repo.addToDock(target))
        val targetId = dao.getAll().single {
            it.packageName == target.packageName && it.folderId == null
        }.id
        assertTrue(repo.createDockFolder(
            app("com.example.dock.new"), targetId, "", WorkspaceRepository.FolderDropSource.Drawer,
        ))
        val dockFolder = db.folderDao().getAll().single { it.id != workspaceFolder.id }
        assertEquals("", dockFolder.title)
        assertEquals(2, dao.folderMembersInOrder(dockFolder.id).size)

        assertTrue(repo.renameFolder(workspaceFolder.id, "Workspace"))
        assertTrue(repo.renameFolder(dockFolder.id, "Dock"))
        assertEquals("Workspace", db.folderDao().getById(workspaceFolder.id)?.title)
        assertEquals("Dock", db.folderDao().getById(dockFolder.id)?.title)
    }

    @Test
    fun folderRenameSkipsUnchangedWritesAndHonorsLockAndRemoval() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "same", cellIndex = 1))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER folder_rename_no_update BEFORE UPDATE ON folders " +
                "BEGIN SELECT RAISE(ABORT, 'unexpected folder update'); END",
        )

        assertTrue(repo.renameFolder(folderId, "same"))
        WorkspacePreferences(prefs).layoutLocked = true
        assertFalse(repo.renameFolder(folderId, "changed"))
        assertEquals("same", db.folderDao().getById(folderId)?.title)

        db.openHelper.writableDatabase.execSQL("DROP TRIGGER folder_rename_no_update")
        WorkspacePreferences(prefs).layoutLocked = false
        val access = FolderRenameAccess().apply { allowed.set(true) }
        val oldGeneration = access.generation.get()
        access.allowed.set(false)
        access.generation.incrementAndGet()
        access.allowed.set(true)
        repo.renameFolderForEdit(folderId, "stale", access, oldGeneration)
        assertEquals("same", db.folderDao().getById(folderId)?.title)
        assertTrue(repo.renameFolder(folderId, "東京 🪻"))
        assertEquals("東京 🪻", db.folderDao().getById(folderId)?.title)
        db.folderDao().deleteById(folderId)
        assertFalse(repo.renameFolder(folderId, "later"))
        assertEquals(null, db.folderDao().getById(folderId))
    }

    /** VESNA-BUG-009: abort the second membership write and check rollback. */
    @Test
    fun failedMembershipUpdateLeavesNoCommittedFolder() = runBlocking {
        seedPin("com.example.contacts", cellIndex = 5)
        seedPin("com.example.browser", cellIndex = 9)
        val rowsBefore = dao.getAll()
        val foldersBefore = db.folderDao().getAll()

        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER vesna_bug009_failpoint " +
                "BEFORE UPDATE OF folderId ON workspace_items " +
                "WHEN NEW.packageName = 'com.example.browser' " +
                "BEGIN SELECT RAISE(ABORT, 'VESNA-BUG-009 failpoint: dragged membership update'); END",
        )

        val thrown: SQLiteConstraintException = try {
            repo.createFolderFromDrop(
                app("com.example.browser"),
                targetCell = 5,
                defaultTitle = "Folder",
                source = WorkspaceRepository.FolderDropSource.Workspace(9),
            )
            error("VESNA-BUG-009: the aborted membership update must surface to the caller")
        } catch (expected: SQLiteConstraintException) {
            expected
        }
        assertTrue(
            "VESNA-BUG-009: the failure must come from the installed failpoint trigger, got: $thrown",
            thrown.message.orEmpty().contains("VESNA-BUG-009 failpoint"),
        )

        assertEquals(
            "VESNA-BUG-009: the aborted transaction must leave both placements untouched",
            rowsBefore,
            dao.getAll(),
        )
        assertEquals(
            "VESNA-BUG-009: no empty folder may be left behind by the failed drop",
            foldersBefore,
            db.folderDao().getAll(),
        )
    }

    @Test
    fun workspaceDropsUseTheSelectedDuplicateForNewAndExistingFolders() = runBlocking {
        val contacts = app("com.example.contacts")
        seedPin(contacts.packageName, cellIndex = 0)
        seedPin(contacts.packageName, cellIndex = 5)
        seedPin(contacts.packageName, cellIndex = 9)
        seedPin("com.example.calendar", cellIndex = 6)
        val before = dao.getAll().associateBy { it.cellIndex }

        assertFalse(repo.createFolderFromDrop(contacts, 6, "Folder", WorkspaceRepository.FolderDropSource.Workspace(7)))
        assertEquals(before, dao.getAll().associateBy { it.cellIndex })
        assertTrue(db.folderDao().getAll().isEmpty())
        assertTrue(repo.createFolderFromDrop(contacts, 6, "Folder", WorkspaceRepository.FolderDropSource.Workspace(5)))
        val folder = db.folderDao().getAll().single()
        val afterCreation = dao.getAll().associateBy { it.cellIndex }
        assertEquals(before.getValue(0), afterCreation.getValue(0))
        assertEquals(folder.id, afterCreation.getValue(5).folderId)
        assertEquals(folder.id, afterCreation.getValue(6).folderId)
        assertEquals(before.getValue(9), afterCreation.getValue(9))

        assertFalse(repo.addToFolder(contacts, folder.id, WorkspaceRepository.FolderDropSource.Workspace(5)))
        assertEquals(afterCreation, dao.getAll().associateBy { it.cellIndex })
        assertTrue(repo.addToFolder(contacts, folder.id, WorkspaceRepository.FolderDropSource.Workspace(9)))
        val afterExtension = dao.getAll().associateBy { it.cellIndex }
        assertEquals(before.getValue(0), afterExtension.getValue(0))
        assertEquals(before.getValue(9).copy(folderId = folder.id, pageId = null, cellIndex = 7), afterExtension.getValue(7))
    }

    /** An edge-preview drop may move a pin from another page into a folder on the target page. */
    @Test
    fun dropsFromAnotherPageCreateOrExtendFoldersOnTheTargetPage() = runBlocking {
        val source = requireNotNull(repo.createPage())
        val target = requireNotNull(repo.createPage())
        val dragged = app("com.example.calendar")
        val occupant = app("com.example.contacts")
        val joiner = app("com.example.maps")
        val bystander = app("com.example.photos")
        assertTrue(repo.insertWorkspaceAt(dragged, 3, source))
        assertTrue(repo.insertWorkspaceAt(joiner, 5, source))
        assertTrue(repo.insertWorkspaceAt(bystander, 9, source))
        assertTrue(repo.insertWorkspaceAt(occupant, 7, target))
        assertTrue(repo.insertIntoDock(bystander, 0))
        val original = dao.getAll().sortedBy { it.id }
        fun pinId(pkg: String) = original.single { it.packageName == pkg && it.pageId != null }.id
        val draggedId = pinId(dragged.packageName)
        val occupantId = pinId(occupant.packageName)
        val joinerId = pinId(joiner.packageName)
        fun inFolder(rows: List<WorkspaceItemEntity>, ids: Set<Long>, folderId: Long) =
            rows.map { if (it.id in ids) it.copy(folderId = folderId, pageId = null) else it }
        val originalPages = db.workspacePageDao().getAll()

        // The moved pin must still be at the stated cell of the stated page, and the target cell is occupied.
        assertFalse(
            repo.createFolderFromDrop(
                dragged, 7, "Folder", WorkspaceRepository.FolderDropSource.Workspace(4, source), target,
            ),
        )
        assertFalse(
            repo.createFolderFromDrop(
                dragged, 7, "Folder", WorkspaceRepository.FolderDropSource.Workspace(3, target), target,
            ),
        )
        assertFalse(
            repo.createFolderFromDrop(
                dragged, 8, "Folder", WorkspaceRepository.FolderDropSource.Workspace(3, source), target,
            ),
        )
        assertEquals(original, dao.getAll().sortedBy { it.id })
        assertTrue(db.folderDao().getAll().isEmpty())

        assertTrue(
            repo.createFolderFromDrop(
                dragged, 7, "Folder", WorkspaceRepository.FolderDropSource.Workspace(3, source), target,
            ),
        )
        val folder = db.folderDao().getAll().single()
        assertEquals(7, folder.cellIndex)
        assertEquals(target, folder.pageId)
        assertEquals(
            inFolder(original, setOf(draggedId, occupantId), folder.id),
            dao.getAll().sortedBy { it.id },
        )

        val beforeJoin = dao.getAll().sortedBy { it.id }
        assertFalse(
            repo.addToFolder(joiner, folder.id, WorkspaceRepository.FolderDropSource.Workspace(3, source)),
        )
        assertEquals(beforeJoin, dao.getAll().sortedBy { it.id })
        assertTrue(
            repo.addToFolder(joiner, folder.id, WorkspaceRepository.FolderDropSource.Workspace(5, source)),
        )
        assertEquals(
            inFolder(beforeJoin, setOf(joinerId), folder.id).map { if (it.id == joinerId) it.copy(cellIndex = 8) else it },
            dao.getAll().sortedBy { it.id },
        )
        assertEquals(
            setOf(draggedId, occupantId, joinerId),
            dao.folderMembersInOrder(folder.id).map { it.id }.toSet(),
        )
        assertEquals(originalPages, db.workspacePageDao().getAll())
    }

    @Test
    fun drawerDropsCreateNewMembersWithoutRemovingPinsOrDuplicatingAFolderMember() = runBlocking {
        val drawer = WorkspaceRepository.FolderDropSource.Drawer
        val unpinned = app("com.example.unpinned")
        val pinned = app("com.example.pinned")
        seedPin("com.example.target", cellIndex = 6)
        seedPin(pinned.packageName, cellIndex = 11)
        assertTrue(repo.addToDock(pinned))
        val originalPins = dao.getAll().filter { it.packageName == pinned.packageName }

        assertTrue(repo.createFolderFromDrop(unpinned, 6, "Folder", drawer))
        val folder = db.folderDao().getAll().single()
        assertTrue(repo.addToFolder(pinned, folder.id, drawer))
        assertFalse(repo.addToFolder(pinned, folder.id, drawer))

        val all = dao.getAll()
        assertEquals(originalPins, all.filter { it.packageName == pinned.packageName && it.folderId == null })
        val members = all.filter { it.folderId == folder.id }.sortedBy { it.cellIndex }
        assertEquals(listOf("com.example.target", unpinned.packageName, pinned.packageName), members.map { it.packageName })
        assertTrue(members.all { it.pageId == null })
    }

    @Test
    fun dockDropDoesNotClaimAWorkspacePinOfTheSameApp() = runBlocking {
        val pinned = app("com.example.pinned")
        seedPin(pinned.packageName, cellIndex = 0)
        seedPin("com.example.target", cellIndex = 6)
        assertTrue(repo.addToDock(pinned))
        val workspacePin = dao.getAll().first { it.packageName == pinned.packageName && it.container == "WORKSPACE" }
        val originalDock = dao.getAll().single { it.container == Container.DOCK.name }
        assertTrue(repo.addToDock(pinned))
        val dockPin = dao.getAll().single { it.container == Container.DOCK.name && it.id != originalDock.id }

        assertTrue(repo.createFolderFromDrop(pinned, 6, "Folder", WorkspaceRepository.FolderDropSource.Dock(dockPin.id)))

        val folder = db.folderDao().getAll().single()
        val rows = dao.getAll().associateBy { it.id }
        assertEquals(workspacePin, rows.getValue(workspacePin.id))
        assertEquals(originalDock, rows.getValue(originalDock.id))
        assertEquals(folder.id, rows.getValue(dockPin.id).folderId)
    }

    private suspend fun seedMember(key: AppKey, folderId: Long, rank: Int, shortcutLabel: String? = null, restoredPending: Boolean = false): Long =
        dao.insert(WorkspaceItemEntity(
            packageName = key.packageName,
            className = key.className,
            userSerial = key.userSerial,
            shortcutId = key.shortcutId,
            legacyId = key.legacyId,
            shortcutLabel = shortcutLabel,
            restoredPending = restoredPending,
            container = Container.WORKSPACE.name,
            cellIndex = rank,
            folderId = folderId,
        ))

    private fun editAccess() = FolderRenameAccess().apply { allowed.set(true) }

    @Test
    fun mixedEditPreservesUnrepresentedMembersOrderAndProfileIdentity() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10, pageId = DEFAULT_WORKSPACE_PAGE_ID))
        val folder = Folder(id, "Apps", 10)
        val personal = AppKey("qa.dual", "qa.dual.Main")
        val work = personal.copy(userSerial = 12)
        val keep = AppKey("qa.keep", "qa.keep.Main")
        val unavailable = AppKey("qa.missing", "qa.missing.Main", userSerial = 12)
        val shortcut = AppKey("qa.actions", "qa.actions.Main", shortcutId = "saved")
        seedMember(personal, id, 0)
        seedMember(keep, id, 4)
        seedMember(unavailable, id, 7)
        seedMember(shortcut, id, 9, "Saved action")
        dao.insert(
            WorkspaceItemEntity(
                packageName = personal.packageName,
                className = personal.className,
                container = "WORKSPACE",
                cellIndex = 5,
            ),
        )
        val before = dao.folderMembersInOrder(id)
        val topLevel = dao.getAll().single { it.folderId == null }
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(folder, access, 0))

        assertTrue(repo.saveFolderSelection(snapshot, setOf(personal), listOf(LauncherApp(work, "Work")), access, 0, Locale.US, { emptyMap() }) { true })

        val after = dao.folderMembersInOrder(id)
        assertEquals(before.drop(1), after.dropLast(1))
        assertEquals(work.userSerial, after.last().userSerial)
        assertEquals(work.packageName, after.last().packageName)
        assertEquals(10, after.last().cellIndex)
        assertEquals(topLevel, dao.getAll().single { it.folderId == null })
    }

    @Test
    fun editedFolderCollapsesInPlaceForOneOrZeroMembersOnHomeAndDock() = runBlocking {
        for (container in listOf(Container.WORKSPACE, Container.DOCK)) {
            for (remaining in 0..1) {
                val page = if (container == Container.WORKSPACE) DEFAULT_WORKSPACE_PAGE_ID else null
                val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10, pageId = page, container = container.name))
                val folder = Folder(id, "Apps", 10, page, container,
                    if (page != null) 1f else null, if (page != null) 2.5f else null)
                if (page != null) db.folderDao().updateWorkspacePosition(id, 10, page, 1f, 2.5f)
                val first = AppKey("qa.first", "qa.first.Main")
                val last = AppKey("qa.last", "qa.last.Main", if (remaining == 1) 12 else 0, if (remaining == 1) "saved-action" else null)
                seedMember(first, id, 0)
                val lastId = seedMember(last, id, 1)
                val access = editAccess()
                val snapshot = requireNotNull(repo.folderSelectionSnapshot(folder, access, 0))
                val removed = if (remaining == 1) setOf(first) else setOf(first, last)

                assertTrue(repo.saveFolderSelection(snapshot, removed, emptyList(), access, 0, Locale.US, { emptyMap() }) { true })

                assertEquals(null, db.folderDao().getById(id))
                val rows = dao.getAll()
                if (remaining == 0) {
                    assertTrue(rows.none { it.id == lastId })
                } else {
                    val survivor = rows.single { it.id == lastId }
                    assertEquals(container.name, survivor.container)
                    assertEquals(page, survivor.pageId)
                    assertEquals(last.userSerial, survivor.userSerial)
                    assertEquals(last.shortcutId, survivor.shortcutId)
                    assertEquals(null, survivor.folderId)
                    assertEquals(10, survivor.cellIndex)
                    assertEquals(folder.exactX, survivor.exactX)
                    assertEquals(folder.exactY, survivor.exactY)
                    dao.deleteById(lastId)
                }
            }
        }
    }

    @Test
    fun unchangedAndInvalidEditsNeverMutateOrCollapse() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val folder = Folder(id, "Apps", 10)
        val key = AppKey("qa.first", "qa.first.Main")
        seedMember(key, id, 0)
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(folder, access, 0))
        val before = dao.getAll()
        val action = LauncherApp(AppKey("qa.actions", "Main", shortcutId = "saved"), "Action")

        assertFalse(repo.saveFolderSelection(snapshot, emptySet(), emptyList(), access, 0, Locale.US, { emptyMap() }) { true })
        assertFalse(repo.saveFolderSelection(snapshot, emptySet(), listOf(action), access, 0, Locale.US, { emptyMap() }) { true })
        assertFalse(repo.saveFolderSelection(snapshot, emptySet(), listOf(app("qa.new"), app("qa.new")), access, 0, Locale.US, { emptyMap() }) { true })
        assertEquals(before, dao.getAll())
        assertEquals(id, db.folderDao().getById(id)?.id)
    }

    @Test
    fun staleMembersMovedFolderAndUnavailableProfilesRejectTheWholeEdit() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val folder = Folder(id, "Apps", 10)
        val first = AppKey("qa.first", "qa.first.Main")
        val second = AppKey("qa.second", "qa.second.Main")
        val added = LauncherApp(AppKey("qa.added", "qa.added.Main", 12), "Work")
        seedMember(first, id, 0)
        seedMember(second, id, 1)
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(folder, access, 0))
        val before = dao.getAll()
        WorkspacePreferences(prefs).layoutLocked = true
        assertFalse(repo.saveFolderSelection(snapshot, setOf(first), listOf(added), access, 0, Locale.US, { emptyMap() }) { true })
        assertEquals(before, dao.getAll())
        WorkspacePreferences(prefs).layoutLocked = false

        assertFalse(repo.saveFolderSelection(snapshot, setOf(first), listOf(added), access, 0, Locale.US, { emptyMap() }) { it != added.key })
        assertEquals(before, dao.getAll())
        val interloper = seedMember(AppKey("qa.concurrent", "Main"), id, 2)
        val changed = dao.getAll()
        assertFalse(repo.saveFolderSelection(snapshot, setOf(first), listOf(added), access, 0, Locale.US, { emptyMap() }) { true })
        assertEquals(changed, dao.getAll())
        dao.deleteById(interloper)
        val firstId = before.first { it.packageName == first.packageName }.id
        dao.updateCustomLabel(firstId, "Concurrent rename")
        val renamed = dao.getAll()
        assertFalse(repo.saveFolderSelection(snapshot, setOf(first), listOf(added), access, 0, Locale.US, { emptyMap() }) { true })
        assertEquals(renamed, dao.getAll())
        dao.updateCustomLabel(firstId, null)
        db.folderDao().updateWorkspacePosition(id, 11, DEFAULT_WORKSPACE_PAGE_ID)
        assertFalse(repo.saveFolderSelection(snapshot, setOf(first), listOf(added), access, 0, Locale.US, { emptyMap() }) { true })
        assertEquals(before, dao.getAll())
    }

    @Test
    fun profileBecomingUnavailableDuringCommitRollsBackTheWholeEdit() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val first = AppKey("qa.first", "qa.first.Main")
        seedMember(first, id, 0)
        seedMember(AppKey("qa.second", "qa.second.Main"), id, 1)
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))
        val before = dao.getAll()
        val work = LauncherApp(AppKey("qa.work", "qa.work.Main", 12), "Work")
        var checks = 0

        assertFalse(repo.saveFolderSelection(snapshot, setOf(first), listOf(work), access, 0, Locale.US, { emptyMap() }) {
            ++checks < 6
        })

        assertEquals(before, dao.getAll())
        assertEquals(id, db.folderDao().getById(id)?.id)
    }

    @Test
    fun lockRevokedDuringCommitRollsBackBothRemovalAndAddition() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val first = AppKey("qa.first", "qa.first.Main")
        seedMember(first, id, 0)
        seedMember(AppKey("qa.second", "qa.second.Main"), id, 1)
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))
        val before = dao.getAll()
        var checks = 0

        assertFalse(repo.saveFolderSelection(snapshot, setOf(first), listOf(app("qa.added")), access, 0, Locale.US, { emptyMap() }) {
            checks++
            if (checks == 6) access.generation.incrementAndGet()
            true
        })

        assertEquals(before, dao.getAll())
        assertEquals(id, db.folderDao().getById(id)?.id)
    }

    @Test
    fun selectionUsesTheFullCurrentOrderOnHomeAndDock() = runBlocking {
        val nova = LauncherApp(AppKey("qa.nova", "Main"), "Nova Settings")
        val calendar = LauncherApp(AppKey("qa.calendar", "Main"), "Calendar")
        val camera = LauncherApp(AppKey("qa.camera", "Main"), "Camera")
        val gmail = LauncherApp(AppKey("qa.gmail", "Main"), "Gmail")
        val chrome = LauncherApp(AppKey("qa.chrome", "Main"), "Chrome")
        val all = listOf(nova, calendar, camera, gmail, chrome).associate { it.key to it.label }
        val resolve: (Set<AppKey>) -> Map<AppKey, String> = { keys -> all.filterKeys { it in keys } }
        val access = editAccess()
        for (container in listOf(Container.WORKSPACE, Container.DOCK)) {
            val page = if (container == Container.WORKSPACE) DEFAULT_WORKSPACE_PAGE_ID else null
            for (scenario in 0..2) {
                val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10, pageId = page, container = container.name))
                val folder = Folder(id, "Apps", 10, page, container)
                val original = if (scenario == 2) listOf(gmail, nova) else listOf(nova, calendar, camera, gmail)
                val ids = original.mapIndexed { rank, app -> app.key to seedMember(app.key, id, rank) }.toMap()
                if (scenario == 1) {
                    assertTrue(repo.sortFolderMembers(id, page, ids.map { (key, pin) -> pin to all.getValue(key) }.toMap(), Locale.US))
                } else if (scenario == 2) {
                    assertTrue(repo.reorderFolderMember(id, page, ids.getValue(gmail.key), ids.getValue(nova.key)))
                    assertEquals(listOf(nova.key, gmail.key), dao.folderMembersInOrder(id).map { row ->
                        AppKey(row.packageName, row.className, row.userSerial)
                    })
                    assertTrue(repo.reorderFolderMember(id, page, ids.getValue(gmail.key), ids.getValue(nova.key)))
                }
                val added = if (scenario == 2) calendar else chrome
                val snapshot = requireNotNull(repo.folderSelectionSnapshot(folder, access, 0))
                assertTrue(repo.saveFolderSelection(snapshot, emptySet(), listOf(added), access, 0, Locale.US, resolve) { true })
                val expected = when (scenario) {
                    0 -> listOf(nova, calendar, camera, gmail, chrome)
                    1 -> listOf(calendar, camera, chrome, gmail, nova)
                    else -> listOf(calendar, gmail, nova)
                }.map { it.key }
                val reopened = WorkspaceRepository(dao, db, db.folderDao(), prefs)
                assertEquals(expected, requireNotNull(reopened.folderSelectionSnapshot(folder, access, 0)).members.map { it.key })
            }
        }
    }

    @Test
    fun equalLabelsAreStableAndPerPinNamesOverridePublisherNames() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val personal = LauncherApp(AppKey("qa.same", "Main"), "Zulu publisher")
        val work = LauncherApp(personal.key.copy(userSerial = 12), "Work publisher")
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val equal = LauncherApp(AppKey("qa.equal", "Main"), "ALPHA")
        val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
        val personalId = seedMember(personal.key, id, 3)
        val workId = seedMember(work.key, id, 7)
        seedMember(zulu.key, id, 9)
        dao.updateCustomLabel(personalId, "Alpha")
        dao.updateCustomLabel(workId, "alpha")
        val labels = listOf(personal, work, zulu, equal, bravo).associate { it.key to it.label }
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))

        assertTrue(repo.saveFolderSelection(snapshot, emptySet(), listOf(equal, bravo), access, 0, Locale.US,
            { keys -> labels.filterKeys { it in keys } }) { true })

        assertEquals(listOf(personal.key, work.key, equal.key, bravo.key, zulu.key),
            dao.folderMembersInOrder(id).map { AppKey(it.packageName, it.className, it.userSerial) })
    }

    @Test
    fun mergedMemberRanksSurviveBackupAndRestore() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 5))
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        val gamma = LauncherApp(AppKey("qa.gamma", "Main"), "Gamma")
        val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
        seedMember(alpha.key, id, 0)
        seedMember(gamma.key, id, 1)
        val labels = listOf(alpha, gamma, bravo).associate { it.key to it.label }
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 5), access, 0))
        assertTrue(repo.saveFolderSelection(snapshot, emptySet(), listOf(bravo), access, 0, Locale.US,
            { keys -> labels.filterKeys { it in keys } }) { true })

        val backup = LayoutSnapshot.fromJson(repo.exportLayout().toJson())
        repo.applyRestore(backup)

        val restoredId = db.folderDao().getAll().single().id
        assertEquals(listOf(alpha, bravo, gamma).map { it.key.packageName },
            dao.folderMembersInOrder(restoredId).map { it.packageName })
    }

    @Test
    fun selectionUsesTheExplicitSortLocale() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val aland = LauncherApp(AppKey("qa.aland", "Main"), "Åland")
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        seedMember(zulu.key, id, 0)
        seedMember(aland.key, id, 1)
        val labels = listOf(zulu, aland, alpha).associate { it.key to it.label }
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))

        assertTrue(repo.saveFolderSelection(snapshot, emptySet(), listOf(alpha), access, 0,
            Locale.forLanguageTag("sv-SE"), { keys -> labels.filterKeys { it in keys } }) { true })

        assertEquals(listOf(alpha, zulu, aland).map { it.key.packageName },
            dao.folderMembersInOrder(id).map { it.packageName })
    }

    @Test
    fun unavailableRestoredMemberKeepsItsExactRankEvenWithACustomLabel() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        val work = AppKey("qa.work", "Main", 12)
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
        seedMember(alpha.key, id, 3)
        val workId = seedMember(work, id, 7, restoredPending = true)
        dao.updateCustomLabel(workId, "Cached work label")
        seedMember(zulu.key, id, 9, restoredPending = true)
        val before = dao.folderMembersInOrder(id)
        val labels = listOf(alpha, zulu, bravo).associate { it.key to it.label }
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))

        assertTrue(repo.saveFolderSelection(snapshot, emptySet(), listOf(bravo), access, 0, Locale.US,
            { keys -> labels.filterKeys { it in keys } }) { true })

        val after = dao.folderMembersInOrder(id)
        assertEquals(before, after.dropLast(1))
        assertEquals(bravo.key.packageName, after.last().packageName)
        assertEquals(10, after.last().cellIndex)
    }

    @Test
    fun mixedSelectionPreservesAnUnavailableRestoredSurvivor() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val remove = LauncherApp(AppKey("qa.remove", "Main"), "Remove")
        val work = AppKey("qa.work", "Main", 12)
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        seedMember(remove.key, id, 1)
        val workId = seedMember(work, id, 5, restoredPending = true)
        dao.updateCustomLabel(workId, "Private work label")
        seedMember(zulu.key, id, 9)
        val before = dao.folderMembersInOrder(id)
        val labels = listOf(remove, zulu, alpha).associate { it.key to it.label }
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))

        assertTrue(repo.saveFolderSelection(snapshot, setOf(remove.key), listOf(alpha), access, 0, Locale.US,
            { keys -> labels.filterKeys { it in keys } }) { true })

        val after = dao.folderMembersInOrder(id)
        assertEquals(before.drop(1), after.dropLast(1))
        assertEquals(alpha.key.packageName, after.last().packageName)
        assertEquals(10, after.last().cellIndex)
    }

    @Test
    fun mixedEditsInferOrderFromSurvivorsBeforeAdding() = runBlocking {
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
        val gamma = LauncherApp(AppKey("qa.gamma", "Main"), "Gamma")
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val labels = listOf(alpha, bravo, gamma, zulu).associate { it.key to it.label }
        val access = editAccess()
        for (initiallySorted in listOf(false, true)) {
            val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
            val original = if (initiallySorted) listOf(alpha, gamma, zulu) else listOf(zulu, alpha, gamma)
            original.forEachIndexed { rank, app -> seedMember(app.key, id, rank) }
            val removed = if (initiallySorted) alpha else zulu
            val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))

            assertTrue(repo.saveFolderSelection(snapshot, setOf(removed.key), listOf(bravo), access, 0, Locale.US,
                { keys -> labels.filterKeys { it in keys } }) { true })

            val expected = if (initiallySorted) listOf(bravo, gamma, zulu) else listOf(alpha, bravo, gamma)
            assertEquals(expected.map { it.key.packageName }, dao.folderMembersInOrder(id).map { it.packageName })
        }
    }

    @Test
    fun mixedSelectionSortsSurvivorsButDoesNotAssumeAOneMemberOrder() = runBlocking {
        val nova = LauncherApp(AppKey("qa.nova", "Main"), "Nova Settings")
        val calendar = LauncherApp(AppKey("qa.calendar", "Main"), "Calendar")
        val gmail = LauncherApp(AppKey("qa.gmail", "Main"), "Gmail")
        val camera = LauncherApp(AppKey("qa.camera", "Main"), "Camera")
        val labels = listOf(nova, calendar, gmail, camera).associate { it.key to it.label }
        val access = editAccess()
        for (remaining in 1..2) {
            val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
            val original = if (remaining == 2) listOf(nova, calendar, gmail) else listOf(nova, gmail)
            original.forEachIndexed { rank, app -> seedMember(app.key, id, rank) }
            val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))

            assertTrue(repo.saveFolderSelection(snapshot, setOf(nova.key), listOf(camera), access, 0, Locale.US,
                { keys -> labels.filterKeys { it in keys } }) { true })

            val expected = if (remaining == 2) listOf(calendar, camera, gmail) else listOf(gmail, camera)
            assertEquals(expected.map { it.key.packageName }, dao.folderMembersInOrder(id).map { it.packageName })
        }
    }

    @Test
    fun mixedSelectionAppendsWhenSurvivingOrderIsStillManual() = runBlocking {
        val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
        val nova = LauncherApp(AppKey("qa.nova", "Main"), "Nova Settings")
        val gmail = LauncherApp(AppKey("qa.gmail", "Main"), "Gmail")
        val calendar = LauncherApp(AppKey("qa.calendar", "Main"), "Calendar")
        val camera = LauncherApp(AppKey("qa.camera", "Main"), "Camera")
        listOf(nova, gmail, calendar).forEachIndexed { rank, app -> seedMember(app.key, id, rank) }
        val labels = listOf(nova, gmail, calendar, camera).associate { it.key to it.label }
        val access = editAccess()
        val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))

        assertTrue(repo.saveFolderSelection(snapshot, setOf(nova.key), listOf(camera), access, 0, Locale.US,
            { keys -> labels.filterKeys { it in keys } }) { true })

        assertEquals(listOf(gmail, calendar, camera).map { it.key.packageName },
            dao.folderMembersInOrder(id).map { it.packageName })
    }

    @Test
    fun publisherChangeOrProfileLossDuringCommitRollsBackRanksAndMembership() = runBlocking {
        for (profileLost in listOf(false, true)) {
            val id = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 10))
            val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
            val work = LauncherApp(AppKey("qa.work", "Main", 12), "Delta")
            val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
            val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
            listOf(alpha, work, zulu).forEachIndexed { rank, app -> seedMember(app.key, id, rank * 3) }
            val before = dao.folderMembersInOrder(id)
            val labels = listOf(alpha, work, zulu, bravo).associate { it.key to it.label }
            val access = editAccess()
            val snapshot = requireNotNull(repo.folderSelectionSnapshot(Folder(id, "Apps", 10), access, 0))
            var reads = 0
            val resolve: (Set<AppKey>) -> Map<AppKey, String> = { keys ->
                reads++
                val current = when {
                    reads == 1 -> labels
                    profileLost -> labels - work.key
                    else -> labels + (work.key to "Changed by publisher")
                }
                current.filterKeys { it in keys }
            }

            assertFalse(repo.saveFolderSelection(snapshot, setOf(alpha.key), listOf(bravo), access, 0, Locale.US, resolve) { true })
            assertEquals(2, reads)
            assertEquals(before, dao.folderMembersInOrder(id))
            assertEquals(id, db.folderDao().getById(id)?.id)
        }
    }
}

