package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.core.content.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.WorkspaceRepository.FolderDropSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Data-layer contract for app-published shortcut (action) pins: first-free-cell
 * placement on the selected page under the mutation mutex and workspace lock,
 * source-less pinning deduplicated by publisher package + profile + shortcut ID
 * across containers, while authenticated popup actions can create separate copies,
 * platform pin-set validation before the Room write (with rollback of the
 * previous platform set if the write fails), real `shortcutIds`
 * snapshots, stable per-pin renames, copy-label preservation, and action-aware
 * pruning/auto-pin.
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceRepositoryActionPinTest {

    private val publisherPackage = "dev.vladon.qa.publisher"

    private val shareKey = AppKey(publisherPackage, "$publisherPackage.MainActivity", shortcutId = "share")
    private val share = LauncherApp(shareKey, label = "Share")

    private val openKey = AppKey(publisherPackage, "$publisherPackage.MainActivity", shortcutId = "open")
    private val open = LauncherApp(openKey, label = "Open")

    private lateinit var db: LauncherDatabase
    private lateinit var repository: WorkspaceRepository
    private lateinit var prefsName: String

    private val platformCalls = mutableListOf<Set<String>>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        prefsName = "action_pin_test_${System.nanoTime()}"
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .build()
        repository = WorkspaceRepository(
            db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
            personalProfileSerial = { 0L },
        )
    }

    @After
    fun tearDown() {
        db.close()
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { clear() }
    }

    /** Records the desired platform set and answers [accept]. */
    private fun platform(accept: Boolean = true): suspend (Set<String>) -> Boolean = { desired ->
        platformCalls.add(desired)
        accept
    }

    private fun lockLayout() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, true) }
    }

    private suspend fun pinIds() = db.workspaceItemDao().getAll().map { it.shortcutId }

    private suspend fun publisherSource(
        cell: Int = 0, pageId: Long? = DEFAULT_WORKSPACE_PAGE_ID,
    ): ShortcutDragSource {
        val key = shareKey.copy(shortcutId = null)
        val pinId = db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = key.packageName, className = key.className, userSerial = key.userSerial,
            container = if (pageId == null) Container.DOCK.name else Container.WORKSPACE.name,
            cellIndex = cell, pageId = pageId,
        ))
        return ShortcutDragSource(key, pinId, cell, pageId)
    }

    @Test
    fun drawerAddToHomeHonorsOnlyTheLiveSessionUnlock() = runBlocking {
        val app = LauncherApp(shareKey.copy(shortcutId = null), label = "Publisher")
        lockLayout()
        assertFalse(repository.addToWorkspace(app))
        repository.widgetSessionUnlocked = true
        assertTrue(repository.addToWorkspace(app))
        repository.widgetSessionUnlocked = false
        assertFalse(repository.addToWorkspace(app))
        assertEquals(app.key.packageName, db.workspaceItemDao().getAll().single().packageName)
    }

    @Test
    fun popupActionDockDropDisplacesOnlyItsPageAndCompensatesOnFailure() = runBlocking {
        val dao = db.workspaceItemDao()
        repository.setDockGeometry(capacity = 2, pageCount = 2)
        val source = publisherSource()
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "target", className = "Main", container = Container.DOCK.name, cellIndex = 0,
        ))
        val target = DockPlacementExpectation(0, DockIdentity.App(targetId), 2, 2)
        val before = dao.getAll()
        assertFalse(repository.insertIntoDock(share, 0, target, platform(),
            source.copy(key = source.key.copy(userSerial = source.key.userSerial + 1))))
        assertTrue(platformCalls.isEmpty())
        lockLayout()
        assertFalse(repository.insertIntoDock(share, 0, target, platform(), source))
        assertTrue(platformCalls.isEmpty())
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false) }
        assertFalse(repository.insertIntoDock(share, 0, target, platform(false), source))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertEquals(before, dao.getAll())
        platformCalls.clear()
        assertTrue(repository.insertIntoDock(share, 0, target, platform(), source))
        val inserted = dao.getAll().single { it.shortcutId == "share" }
        assertEquals(Container.DOCK.name, inserted.container)
        assertEquals(0, inserted.cellIndex)
        assertEquals(1, dao.getAll().single { it.id == targetId }.cellIndex)
        assertEquals(before.single { it.id == source.pinId }, dao.getAll().single { it.id == source.pinId })
        platformCalls.clear()
        val fullTarget = DockPlacementExpectation(1, DockIdentity.App(targetId), 2, 2)
        val full = dao.getAll()
        assertFalse(repository.insertIntoDock(open, 1, fullTarget, platform(), source))
        assertEquals(listOf(setOf("share", "open"), setOf("share")), platformCalls)
        assertEquals(full, dao.getAll())
    }

    @Test
    fun popupActionCanCreateAndJoinDockFolderEvenWhenDockIsFull() = runBlocking {
        val dao = db.workspaceItemDao()
        repository.setDockGeometry(capacity = 3, pageCount = 1)
        val source = publisherSource(cell = 2, pageId = null)
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "target", className = "Main", container = Container.DOCK.name, cellIndex = 0,
        ))
        val fillerId = dao.insert(WorkspaceItemEntity(
            packageName = "filler", className = "Main", container = Container.DOCK.name, cellIndex = 1,
        ))
        val target = DockPlacementExpectation(0, DockIdentity.App(targetId), 3, 1)
        assertTrue(repository.createDockFolder(share, targetId, "Tools", FolderDropSource.Drawer,
            target, platform(), source))
        val folder = db.folderDao().getAll().single()
        assertEquals(Container.DOCK.name, folder.container)
        assertEquals(0, folder.cellIndex)
        assertEquals(2, dao.getAll().single { it.id == source.pinId }.cellIndex)
        assertEquals(1, dao.getAll().single { it.id == fillerId }.cellIndex)
        assertEquals(setOf(targetId, dao.getAll().single { it.shortcutId == "share" }.id),
            dao.getAll().filter { it.folderId == folder.id }.map { it.id }.toSet())
        val folderTarget = DockPlacementExpectation(0, DockIdentity.Folder(folder.id), 3, 1)
        assertTrue(repository.addToFolder(open, folder.id, FolderDropSource.Drawer,
            expected = folderTarget, desiredIds = platform(), expectedSource = source))
        assertEquals(setOf("share", "open"), dao.getAll().filter { it.folderId == folder.id }
            .mapNotNull { it.shortcutId }.toSet())
        assertEquals(listOf(setOf("share"), setOf("share", "open")), platformCalls)
    }

    @Test
    fun popupActionCanCreateAndJoinWorkspaceFolderAtOccupiedCell() = runBlocking {
        val dao = db.workspaceItemDao()
        val source = publisherSource()
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "target", className = "Main", container = Container.WORKSPACE.name, cellIndex = 1,
        ))
        val drawer = WorkspaceRepository.SubgridFolderDropSource.Drawer
        assertTrue(repository.createFolderAtPosition(share, targetId, DEFAULT_WORKSPACE_PAGE_ID, 1,
            null, null, 1f, 0f, "Tools", drawer, platform(), source))
        val saved = db.folderDao().getAll().single()
        val folder = Folder(saved.id, "Tools", 1, DEFAULT_WORKSPACE_PAGE_ID, Container.WORKSPACE, null, null)
        assertTrue(repository.addToFolderAtPosition(open, folder, 1f, 0f, drawer, platform(), source))
        val members = dao.getAll().filter { it.folderId == saved.id }
        assertEquals(setOf(targetId, members.single { it.shortcutId == "share" }.id,
            members.single { it.shortcutId == "open" }.id), members.map { it.id }.toSet())
        assertEquals(source.cell, dao.getAll().single { it.id == source.pinId }.cellIndex)
        assertEquals(listOf(setOf("share"), setOf("share", "open")), platformCalls)
    }

    @Test
    fun popupActionPageDropsRequireCurrentSourceAndRollbackWhenItMoves() = runBlocking {
        val dao = db.workspaceItemDao()
        val source = publisherSource()
        val next = requireNotNull(repository.createPage())
        val wrongProfile = source.copy(key = source.key.copy(userSerial = source.key.userSerial + 1))
        assertEquals(AppActionPinResult.UNAVAILABLE, repository.pinAppActionAtPosition(
            share, next, 1f, 0f, platform(), expectedSource = wrongProfile))
        assertTrue(platformCalls.isEmpty())
        val movedDuringPin: suspend (Set<String>) -> Boolean = { desired ->
            platformCalls.add(desired)
            if ("share" in desired) dao.updateCellIndex(source.pinId, 3)
            true
        }
        assertEquals(AppActionPinResult.UNAVAILABLE, repository.pinAppActionAtPosition(
            share, next, 1f, 0f, movedDuringPin, expectedSource = source))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertTrue(dao.getAll().none { it.shortcutId != null })
        val current = source.copy(cell = 3)
        platformCalls.clear()
        assertEquals(AppActionPinResult.PINNED, repository.pinAppActionAtPosition(
            share, next, 1f, 0f, platform(), expectedSource = current))
        val appended = requireNotNull(repository.appendPageWithDrawerAppAtPosition(
            open, next, 0f, 0f, GridCanvas.DEFAULT, platform(), expectedSource = current))
        assertEquals(next, dao.getAll().single { it.shortcutId == "share" }.pageId)
        assertEquals(appended, dao.getAll().single { it.shortcutId == "open" }.pageId)
        assertEquals(3, db.workspacePageDao().getAll().size)
        assertEquals(listOf(setOf("share"), setOf("share", "open")), platformCalls)
    }

    @Test
    fun popupActionCannotDisplaceIntoAFullWorkspace() = runBlocking {
        val source = publisherSource()
        val dao = db.workspaceItemDao()
        val grid = GridCanvas.DEFAULT
        for (cell in 1 until grid.columns * grid.rows) {
            dao.insert(WorkspaceItemEntity(packageName = "app$cell", className = "Main",
                container = Container.WORKSPACE.name, cellIndex = cell))
        }
        val before = dao.getAll()
        assertEquals(AppActionPinResult.FULL, repository.pinAppActionAtPosition(
            share, DEFAULT_WORKSPACE_PAGE_ID, 0f, 0f, platform(), expectedSource = source))
        assertEquals(before, dao.getAll())
        assertTrue(platformCalls.isEmpty())
    }

    @Test
    fun popupDuplicatesWorkOnEverySurfaceAndSurviveExportRestore() = runBlocking {
        val dao = db.workspaceItemDao()
        repository.setDockGeometry(capacity = 3, pageCount = 1)
        val access = FolderRenameAccess { true }.apply {
            allowed.set(true)
            sessionUnlocked.set(true)
        }
        val source = publisherSource().copy(access = access, generation = access.generation.get())
        lockLayout()
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val drawer = WorkspaceRepository.SubgridFolderDropSource.Drawer

        val preview = requireNotNull(repository.previewSubgridPlacement(page, 1f, 0f, expectedSource = source))
        assertEquals(AppActionPinResult.PINNED,
            repository.pinAppActionAtPosition(share, page, 1f, 0f, platform(), preview.token, source))
        val original = dao.getAll().single { it.shortcutId == "share" }
        assertTrue(repository.createFolderAtPosition(share, original.id, page, 1, null, null,
            1f, 0f, "Home", drawer, platform(), source))
        val homeRow = db.folderDao().getAll().single()
        val homeFolder = Folder(homeRow.id, "Home", 1, page, Container.WORKSPACE, null, null)
        assertTrue(repository.addToFolderAtPosition(share, homeFolder, 1f, 0f, drawer, platform(), source))
        assertEquals(AppActionPinResult.PINNED,
            repository.pinAppActionAtPosition(share, page, 2f, 0f, platform(), expectedSource = source))

        val emptyDock = DockPlacementExpectation(0, null, 3, 1)
        assertTrue(repository.insertIntoDock(share, 0, emptyDock, platform(), source))
        val dockPin = dao.getAll().single { it.container == Container.DOCK.name && it.shortcutId == "share" }
        val dockTarget = DockPlacementExpectation(0, DockIdentity.App(dockPin.id), 3, 1)
        assertTrue(repository.createDockFolder(share, dockPin.id, "Dock", FolderDropSource.Drawer,
            dockTarget, platform(), source))
        val dockFolder = db.folderDao().getAll().single { it.container == Container.DOCK.name }
        val folderTarget = DockPlacementExpectation(0, DockIdentity.Folder(dockFolder.id), 3, 1)
        assertTrue(repository.addToFolder(share, dockFolder.id, FolderDropSource.Drawer,
            expected = folderTarget, desiredIds = platform(), expectedSource = source))
        assertTrue(repository.insertIntoDock(share, 1, DockPlacementExpectation(1, null, 3, 1), platform(), source))
        val workspaceCopy = dao.getAll().single { it.shortcutId == "share" && it.folderId == null && it.container == Container.WORKSPACE.name }
        dao.updatePinEdit(workspaceCopy.id, "Custom", "dev.vladon.qa.swipe", "Main", 0,
            "dev.vladon.qa.down", "Main", 0)
        dao.updateIconOverride(workspaceCopy.id, """{"type":"builtin","name":"clock"}""")
        val customized = dao.getAll().single { it.id == workspaceCopy.id }
        val copySource = ShortcutDragSource(share.key, workspaceCopy.id, workspaceCopy.cellIndex, page, access, access.generation.get())
        assertEquals(DockMoveResult.MOVED, repository.copyWorkspacePinToDock(share, copySource))
        val copied = dao.getAll().single { it.container == Container.DOCK.name && it.folderId == null && it.cellIndex == 2 }
        assertEquals(customized.copy(id = copied.id, container = Container.DOCK.name, cellIndex = 2,
            folderId = null, pageId = null, exactX = null, exactY = null), copied)
        assertEquals(customized, dao.getAll().single { it.id == workspaceCopy.id })
        val appended = requireNotNull(repository.appendPageWithDrawerAppAtPosition(
            share, page, 0f, 0f, GridCanvas.DEFAULT, platform(), source))
        assertEquals(10, dao.getAll().count { it.shortcutId == "share" })
        assertEquals(setOf("share"), repository.shortcutIds(publisherPackage, 0))

        val beforeFailure = dao.getAll()
        val pagesBeforeFailure = db.workspacePageDao().getAll()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER fail_duplicate BEFORE INSERT ON workspace_items " +
            "WHEN NEW.shortcutId = 'share' BEGIN SELECT RAISE(ABORT, 'test'); END")
        try {
            assertEquals(AppActionPinResult.UNAVAILABLE,
                repository.pinAppActionAtPosition(share, appended, 1f, 0f, platform(), expectedSource = source))
        } finally {
            sql.execSQL("DROP TRIGGER fail_duplicate")
        }
        assertEquals(listOf(setOf("share"), setOf("share")), platformCalls.takeLast(2))
        assertEquals(beforeFailure, dao.getAll())
        assertEquals(pagesBeforeFailure, db.workspacePageDao().getAll())

        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false) }
        val snapshot = LayoutSnapshot.fromJson(repository.exportLayout().toJson())
        repository.applyRestore(snapshot)
        val restored = dao.getAll().filter { it.shortcutId == "share" }
        val folders = db.folderDao().getAll().associateBy { it.id }
        assertEquals(10, restored.size)
        assertEquals(3, restored.count { it.folderId != null && folders[it.folderId]?.container == Container.WORKSPACE.name })
        assertEquals(3, restored.count { it.folderId != null && folders[it.folderId]?.container == Container.DOCK.name })
        assertEquals(2, restored.count { it.folderId == null && it.container == Container.DOCK.name })
        assertEquals(2, restored.count { it.folderId == null && it.container == Container.WORKSPACE.name })
        assertEquals(2, restored.filter { it.folderId == null && it.container == Container.WORKSPACE.name }.map { it.pageId }.toSet().size)
        assertEquals(setOf("share"), repository.shortcutIds(publisherPackage, 0))
    }

    @Test
    fun temporaryUnlockIsRevokedBeforeEveryPopupDestinationCommits() = runBlocking {
        val dao = db.workspaceItemDao()
        repository.setDockGeometry(3, 1)
        var interactive = true
        val access = FolderRenameAccess { interactive }.apply {
            allowed.set(true)
            sessionUnlocked.set(true)
        }
        val publisher = publisherSource()
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val targetId = dao.insert(WorkspaceItemEntity(packageName = "target", className = "Main",
            container = Container.WORKSPACE.name, cellIndex = 1))
        val homeFolderId = db.folderDao().insert(FolderEntity(title = "Home", cellIndex = 2, pageId = page))
        val homeFolder = Folder(homeFolderId, "Home", 2, page, Container.WORKSPACE, null, null)
        val dockPinId = dao.insert(WorkspaceItemEntity(packageName = "dock", className = "Main",
            container = Container.DOCK.name, cellIndex = 0))
        val dockFolderId = db.folderDao().insert(FolderEntity(title = "Dock", cellIndex = 1,
            pageId = null, container = Container.DOCK.name))
        lockLayout()
        val drawer = WorkspaceRepository.SubgridFolderDropSource.Drawer
        val attempts: List<suspend (ShortcutDragSource, suspend (Set<String>) -> Boolean) -> Boolean> = listOf(
            { s, pins -> repository.pinAppAction(share, page, pins, s) == AppActionPinResult.PINNED },
            { s, pins -> repository.pinAppActionAtPosition(share, page, 3f, 0f, pins, expectedSource = s) == AppActionPinResult.PINNED },
            { s, pins -> repository.insertIntoDock(share, 2, DockPlacementExpectation(2, null, 3, 1), pins, s) },
            { s, pins -> repository.createFolderAtPosition(share, targetId, page, 1, null, null, 1f, 0f, "New", drawer, pins, s) },
            { s, pins -> repository.addToFolderAtPosition(share, homeFolder, 2f, 0f, drawer, pins, s) },
            { s, pins -> repository.createDockFolder(share, dockPinId, "New", FolderDropSource.Drawer,
                DockPlacementExpectation(0, DockIdentity.App(dockPinId), 3, 1), pins, s) },
            { s, pins -> repository.addToFolder(share, dockFolderId, FolderDropSource.Drawer,
                expected = DockPlacementExpectation(1, DockIdentity.Folder(dockFolderId), 3, 1), desiredIds = pins, expectedSource = s) },
            { s, pins -> repository.appendPageWithDrawerAppAtPosition(share, page, 0f, 0f, GridCanvas.DEFAULT, pins, s) != null },
        )
        for (attempt in attempts) {
            val source = publisher.copy(access = access, generation = access.generation.get())
            assertTrue(repository.previewSubgridPlacement(page, 3f, 0f, expectedSource = source) != null)
            val beforeItems = dao.getAll()
            val beforeFolders = db.folderDao().getAll()
            val beforePages = db.workspacePageDao().getAll()
            val calls = mutableListOf<Set<String>>()
            val revoke: suspend (Set<String>) -> Boolean = { ids ->
                calls += ids
                if (calls.size == 1) {
                    access.allowed.set(false)
                    access.generation.incrementAndGet()
                    access.allowed.set(true)
                }
                true
            }
            assertFalse(attempt(source, revoke))
            assertEquals(listOf(setOf("share"), emptySet<String>()), calls)
            assertEquals(beforeItems, dao.getAll())
            assertEquals(beforeFolders, db.folderDao().getAll())
            assertEquals(beforePages, db.workspacePageDao().getAll())
            assertNull(repository.previewSubgridPlacement(page, 3f, 0f, expectedSource = source))
        }

        val screenOff = publisher.copy(access = access, generation = access.generation.get())
        interactive = false
        assertNull(repository.previewSubgridPlacement(page, 3f, 0f, expectedSource = screenOff))
        assertEquals(AppActionPinResult.UNAVAILABLE,
            repository.pinAppActionAtPosition(share, page, 3f, 0f, platform(), expectedSource = screenOff))
        assertTrue(platformCalls.isEmpty())
        interactive = true

        val stale = publisher.copy(access = access, generation = access.generation.get())
        access.sessionUnlocked.set(false)
        assertNull(repository.previewSubgridPlacement(page, 3f, 0f, expectedSource = stale))
        assertEquals(DockMoveResult.SOURCE_MISSING, repository.copyWorkspacePinToDock(
            LauncherApp(publisher.key, "Publisher"), stale))
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false) }
        val destination = requireNotNull(repository.createPage())
        lockLayout()
        assertEquals(PageMoveResult.UNAVAILABLE, repository.movePinToPage(
            publisher.pinId, publisher.cell, page, destination, stale))
    }

    @Test
    fun popupPinRollsBackDisplacementWhenProfileRevokesAfterInsert() = runBlocking {
        val dao = db.workspaceItemDao()
        val access = FolderRenameAccess { true }.apply { allowed.set(true) }
        var checks = 0
        val source = publisherSource().copy(access = access, generation = access.generation.get(),
            profileAvailable = { ++checks < 5 })
        dao.insert(WorkspaceItemEntity(packageName = "neighbor", className = "Main",
            container = Container.WORKSPACE.name, cellIndex = 2))
        val before = dao.getAll()
        assertEquals(AppActionPinResult.UNAVAILABLE,
            repository.pinAppActionAtPosition(share, DEFAULT_WORKSPACE_PAGE_ID, 1.5f, 0f, platform(), expectedSource = source))
        assertEquals(5, checks)
        assertEquals(before, dao.getAll())
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
    }

    // ------------------------------------------------------------------ pinning

    @Test
    fun fractionalActionPinDisplacesNeighborAndDeduplicates() = runBlocking {
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(
            packageName = "photo", className = "Main", container = "WORKSPACE", cellIndex = 2,
        ))
        assertEquals(AppActionPinResult.PINNED,
            repository.pinAppActionAtPosition(share, DEFAULT_WORKSPACE_PAGE_ID, 1.5f, 0f, platform()))
        val rows = dao.getAll()
        val action = rows.single { it.shortcutId == "share" }
        assertEquals(1.5f, action.exactX)
        assertEquals(0f, action.exactY)
        assertEquals("Share", action.shortcutLabel)
        assertEquals(2.5f, rows.single { it.packageName == "photo" }.exactX)
        assertEquals(AppActionPinResult.ALREADY_PINNED,
            repository.pinAppActionAtPosition(share, DEFAULT_WORKSPACE_PAGE_ID, 0f, 0f, platform()))
        assertEquals(listOf(setOf("share")), platformCalls)
    }

    @Test
    fun fractionalActionRefusalOrExceptionCompensatesWithoutMovingIcons() = runBlocking {
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(
            packageName = "photo", className = "Main", container = "WORKSPACE", cellIndex = 2,
        ))
        val before = dao.getAll()
        assertEquals(AppActionPinResult.UNAVAILABLE,
            repository.pinAppActionAtPosition(share, DEFAULT_WORKSPACE_PAGE_ID, 1.5f, 0f, platform(false)))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertEquals(before, dao.getAll())
        platformCalls.clear()
        val throwsAfterPin: suspend (Set<String>) -> Boolean = {
            platformCalls.add(it)
            if ("share" in it) throw IllegalStateException("platform failed")
            true
        }
        assertEquals(AppActionPinResult.UNAVAILABLE,
            repository.pinAppActionAtPosition(share, DEFAULT_WORKSPACE_PAGE_ID, 1.5f, 0f, throwsAfterPin))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertEquals(before, dao.getAll())
    }

    @Test
    fun fractionalActionDatabaseFailureRollsBackDisplacementAndPlatformSet() = runBlocking {
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(
            packageName = "photo", className = "Main", container = "WORKSPACE", cellIndex = 2,
        ))
        val before = dao.getAll()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_fractional_action BEFORE INSERT ON workspace_items " +
                "WHEN NEW.shortcutId IS NOT NULL BEGIN SELECT RAISE(ABORT, 'test'); END",
        )
        assertEquals(AppActionPinResult.UNAVAILABLE,
            repository.pinAppActionAtPosition(share, DEFAULT_WORKSPACE_PAGE_ID, 1.5f, 0f, platform()))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertEquals(before, dao.getAll())
    }

    @Test
    fun drawerActionGroupingPinsPlatformAndPreservesFractionalFolderPosition() = runBlocking {
        val dao = db.workspaceItemDao()
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "photo", className = "Main", container = "WORKSPACE",
            cellIndex = 4, exactX = 0f, exactY = 1.5f,
        ))
        val before = dao.getAll()
        val drawer = WorkspaceRepository.SubgridFolderDropSource.Drawer
        suspend fun group(callback: (suspend (Set<String>) -> Boolean)? = null): Boolean =
            repository.createFolderAtPosition(share, targetId, DEFAULT_WORKSPACE_PAGE_ID, 4,
                0f, 1.5f, 0f, 1.5f, "Tools", drawer, callback)
        lockLayout()
        assertFalse(group(platform()))
        assertTrue(platformCalls.isEmpty())
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false) }
        assertFalse(group())
        assertTrue(platformCalls.isEmpty())
        assertFalse(group(platform(false)))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertEquals(before, dao.getAll())
        platformCalls.clear()
        val throwing: suspend (Set<String>) -> Boolean = {
            platformCalls.add(it)
            if ("share" in it) throw IllegalStateException("platform failed")
            true
        }
        assertFalse(group(throwing))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertEquals(before, dao.getAll())
        platformCalls.clear()
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL(
            "CREATE TRIGGER fail_drawer_action BEFORE INSERT ON workspace_items " +
                "WHEN NEW.shortcutId IS NOT NULL BEGIN SELECT RAISE(ABORT, 'test'); END",
        )
        try {
            assertFalse(group(platform()))
            assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
            assertEquals(before, dao.getAll())
            assertTrue(db.folderDao().getAll().isEmpty())
        } finally {
            sqlite.execSQL("DROP TRIGGER fail_drawer_action")
        }
        platformCalls.clear()
        assertTrue(group(platform()))
        val folder = db.folderDao().getAll().single()
        assertEquals(0f, folder.exactX)
        assertEquals(1.5f, folder.exactY)
        assertEquals(setOf(targetId, dao.getAll().single { it.shortcutId == "share" }.id),
            dao.getAll().filter { it.folderId == folder.id }.map { it.id }.toSet())
        assertEquals(listOf(setOf("share")), platformCalls)
    }

    @Test
    fun drawerActionCanJoinFractionalFolderWithoutLosingItsPosition() = runBlocking {
        val folderId = db.folderDao().insert(dev.vladon.vesna.launcher.data.FolderEntity(
            title = "Tools", cellIndex = 4, exactX = 0f, exactY = 1.5f,
        ))
        val folder = Folder(folderId, "Tools", 4, DEFAULT_WORKSPACE_PAGE_ID, Container.WORKSPACE, 0f, 1.5f)
        assertTrue(repository.addToFolderAtPosition(share, folder, 0f, 1.5f,
            WorkspaceRepository.SubgridFolderDropSource.Drawer, platform()))
        assertEquals(1.5f, db.folderDao().getById(folderId)?.exactY)
        assertEquals(folderId, db.workspaceItemDao().getAll().single().folderId)
        assertEquals(listOf(setOf("share")), platformCalls)
    }

    @Test
    fun drawerActionsCreateAndJoinOffLatticeFolderWithPinRollback() = runBlocking {
        val dao = db.workspaceItemDao()
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = "qa.target", className = "Main", container = "WORKSPACE",
            cellIndex = 4, exactX = 0.25f, exactY = 1.5f,
        ))
        val drawer = WorkspaceRepository.SubgridFolderDropSource.Drawer
        assertTrue(repository.createFolderAtPosition(
            share, targetId, DEFAULT_WORKSPACE_PAGE_ID, 4, 0.25f, 1.5f, 0.25f, 1.5f, "Tools", drawer, platform(),
        ))
        val saved = db.folderDao().getAll().single()
        val folder = Folder(saved.id, "Tools", 4, DEFAULT_WORKSPACE_PAGE_ID, Container.WORKSPACE, 0.25f, 1.5f)
        assertEquals(0.25f, saved.exactX)
        assertEquals(1.5f, saved.exactY)
        assertEquals(listOf(setOf("share")), platformCalls)
        val before = dao.getAll()
        assertFalse(repository.addToFolderAtPosition(open, folder.copy(exactX = 0.5f), 0.25f, 1.5f, drawer, platform()))
        assertEquals(before, dao.getAll())
        assertEquals(listOf(setOf("share"), setOf("share", "open"), setOf("share")), platformCalls)
        assertTrue(repository.addToFolderAtPosition(open, folder, 0.25f, 1.5f, drawer, platform()))
        assertEquals(listOf(setOf("share"), setOf("share", "open"), setOf("share"), setOf("share", "open")), platformCalls)
        val members = dao.getAll().filter { it.folderId == saved.id }
        assertEquals(setOf(targetId, members.single { it.shortcutId == "share" }.id, members.single { it.shortcutId == "open" }.id),
            members.map { it.id }.toSet())
        assertEquals(saved, db.folderDao().getById(saved.id))
        assertFalse(repository.addToFolderAtPosition(share, folder, 0.25f, 1.5f, drawer, platform()))
        assertEquals(4, platformCalls.size)
    }

    @Test
    fun appendDrawerActionPinsPlatformAndRollsBackPageOnFailure() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val grid = GridCanvas.DEFAULT
        assertNull(repository.appendPageWithDrawerAppAtPosition(share, page, 0.5f, 1.5f, grid))
        assertTrue(platformCalls.isEmpty())
        assertNull(repository.appendPageWithDrawerAppAtPosition(share, page, 0.5f, 1.5f, grid, platform(false)))
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertEquals(1, db.workspacePageDao().getAll().size)
        platformCalls.clear()
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL(
            "CREATE TRIGGER fail_append_action BEFORE INSERT ON workspace_items " +
                "WHEN NEW.shortcutId IS NOT NULL BEGIN SELECT RAISE(ABORT, 'test'); END",
        )
        try {
            assertNull(repository.appendPageWithDrawerAppAtPosition(share, page, 0.5f, 1.5f, grid, platform()))
            assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
            assertEquals(1, db.workspacePageDao().getAll().size)
            assertTrue(db.workspaceItemDao().getAll().isEmpty())
        } finally {
            sqlite.execSQL("DROP TRIGGER fail_append_action")
        }
        platformCalls.clear()
        val newPage = requireNotNull(repository.appendPageWithDrawerAppAtPosition(share, page, 0.5f, 1.5f, grid, platform()))
        val row = db.workspaceItemDao().getAll().single()
        assertEquals(newPage, row.pageId)
        assertEquals(0.5f, row.exactX)
        assertEquals(1.5f, row.exactY)
        assertEquals("share", row.shortcutId)
        assertEquals(listOf(setOf("share")), platformCalls)
    }

    @Test
    fun pinActionWritesRowOnSelectedPageAndCachesPublisherLabel() = runBlocking {
        assertEquals(AppActionPinResult.PINNED, repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform()))

        val row = db.workspaceItemDao().getAll().single()
        assertEquals(shareKey.packageName, row.packageName)
        assertEquals(shareKey.shortcutId, row.shortcutId)
        assertEquals("The publisher label is cached for role-loss rendering", "Share", row.shortcutLabel)
        assertNull(row.customLabel)
        assertEquals("The first free cell of the selected page", 0, row.cellIndex)
        assertEquals(DEFAULT_WORKSPACE_PAGE_ID, row.pageId)
        assertEquals(Container.WORKSPACE.name, row.container)
        assertEquals(listOf(setOf("share")), platformCalls)
        assertEquals(setOf("share"), repository.shortcutIds(publisherPackage, userSerial = 0))
    }

    @Test
    fun pinActionDesiredSetSpansContainersAndProfilesAreSeparate() = runBlocking {
        val dao = db.workspaceItemDao()
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.DOCK.name, cellIndex = 0, shortcutId = "existing",
            ),
        )
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className, userSerial = 11,
                container = Container.WORKSPACE.name, cellIndex = 3, shortcutId = "other-profile",
            ),
        )

        assertEquals(AppActionPinResult.PINNED, repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform()))

        // Desired IDs include all same package/profile action IDs across
        // containers, but never another profile's.
        assertEquals(listOf(setOf("existing", "share")), platformCalls)
        assertEquals(setOf("existing", "share"), repository.shortcutIds(publisherPackage, userSerial = 0))
        assertEquals(setOf("other-profile"), repository.shortcutIds(publisherPackage, userSerial = 11))
    }

    @Test
    fun pinActionIsDedupedAcrossContainersWithoutTouchingPlatform() = runBlocking {
        val dao = db.workspaceItemDao()
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.DOCK.name, cellIndex = 1, shortcutId = "share", shortcutLabel = "Share",
            ),
        )
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.WORKSPACE.name, cellIndex = 4, folderId = 1, pageId = null,
                shortcutId = "open", shortcutLabel = "Open",
            ),
        )

        assertEquals(AppActionPinResult.ALREADY_PINNED, repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform()))
        assertEquals(AppActionPinResult.ALREADY_PINNED, repository.pinAppAction(open, DEFAULT_WORKSPACE_PAGE_ID, platform()))

        assertTrue("No platform contact and no Room row for a duplicate", platformCalls.isEmpty())
        assertEquals(listOf("share", "open"), pinIds())
    }

    @Test
    fun pinActionReportsFullPageWithoutTouchingPlatform() = runBlocking {
        val dao = db.workspaceItemDao()
        val capacity = GridCanvas.DEFAULT.capacity
        for (cell in 0 until capacity) {
            dao.insert(
                WorkspaceItemEntity(
                    packageName = "dev.vladon.qa.filler", className = "Filler$cell",
                    container = Container.WORKSPACE.name, cellIndex = cell, pageId = DEFAULT_WORKSPACE_PAGE_ID,
                ),
            )
        }

        assertEquals(AppActionPinResult.FULL, repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform()))
        assertTrue(platformCalls.isEmpty())
        assertEquals(capacity, dao.getAll().size)
    }

    @Test
    fun pinActionWritesNoRowWhenPlatformRejects() = runBlocking {
        assertEquals(
            AppActionPinResult.UNAVAILABLE,
            repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform(accept = false)),
        )
        assertEquals(listOf(setOf("share"), emptySet<String>()), platformCalls)
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    @Test
    fun pinActionRollsBackPlatformSetWhenRowWriteFails() = runBlocking {
        val dao = db.workspaceItemDao()
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.WORKSPACE.name, cellIndex = 2, shortcutId = "existing",
            ),
        )
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL(
            "CREATE TRIGGER fail_action_insert BEFORE INSERT ON workspace_items " +
                "BEGIN SELECT RAISE(ABORT, 'action row write interrupted'); END",
        )
        try {
            assertEquals(
                AppActionPinResult.UNAVAILABLE,
                repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform()),
            )
        } finally {
            sqlite.execSQL("DROP TRIGGER fail_action_insert")
        }

        assertEquals(
            listOf(setOf("existing", "share"), setOf("existing")),
            platformCalls,
        )
        assertEquals(listOf("existing"), pinIds())
    }

    @Test
    fun pinActionUnavailableWhenLockedMissingPageOrNotAnAction() = runBlocking {
        lockLayout()
        assertEquals(AppActionPinResult.UNAVAILABLE, repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform()))

        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false) }
        assertEquals(
            AppActionPinResult.UNAVAILABLE,
            repository.pinAppAction(share, pageId = 999, desiredIds = platform()),
        )

        val plainApp = LauncherApp(AppKey(publisherPackage, "$publisherPackage.MainActivity"), label = "Publisher")
        assertEquals(AppActionPinResult.UNAVAILABLE, repository.pinAppAction(plainApp, DEFAULT_WORKSPACE_PAGE_ID, platform()))

        assertTrue(platformCalls.isEmpty())
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    // ------------------------------------------------------------------ renames

    @Test
    fun renameOverridesSinglePinOnlyAndClears() = runBlocking {
        val dao = db.workspaceItemDao()
        val appRow = WorkspaceItemEntity(
            packageName = publisherPackage, className = shareKey.className,
            container = Container.WORKSPACE.name, cellIndex = 0,
        )
        dao.insert(appRow)
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.WORKSPACE.name, cellIndex = 1,
                shortcutId = "share", shortcutLabel = "Share",
            ),
        )

        val actionPinId = repository.workspacePinId(shareKey, cell = 1, pageId = DEFAULT_WORKSPACE_PAGE_ID)!!
        val appPinId = repository.workspacePinId(shareKey.copy(shortcutId = null), cell = 0, pageId = DEFAULT_WORKSPACE_PAGE_ID)!!

        assertTrue(repository.editWorkspacePin(actionPinId, cell = 1, pageId = DEFAULT_WORKSPACE_PAGE_ID, label = "Send it", source = shareKey, expectedTarget = null, target = null, expectedDownTarget = null, downTarget = null, changeLabel = true))
        val renamed = dao.getAll().single { it.id == actionPinId }
        assertEquals("Send it", renamed.customLabel)
        assertEquals("Cached publisher label survives the override write", "Share", renamed.shortcutLabel)
        assertNull("The sibling app pin keeps its own (null) label", dao.getAll().single { it.id == appPinId }.customLabel)

        assertTrue(repository.editWorkspacePin(actionPinId, cell = 1, pageId = DEFAULT_WORKSPACE_PAGE_ID, label = null, source = shareKey, expectedTarget = null, target = null, expectedDownTarget = null, downTarget = null, changeLabel = true))
        assertNull(dao.getAll().single { it.id == actionPinId }.customLabel)
    }

    @Test
    fun renameFailsAfterPinMovesOrWhenLocked() = runBlocking {
        repository.pinAppAction(share, DEFAULT_WORKSPACE_PAGE_ID, platform())
        val pinId = repository.workspacePinId(shareKey, cell = 0, pageId = DEFAULT_WORKSPACE_PAGE_ID)!!

        lockLayout()
        assertFalse(
            "A submitted or stale editor must not save after the lock",
            repository.editWorkspacePin(pinId, cell = 0, pageId = DEFAULT_WORKSPACE_PAGE_ID, label = "Late", source = shareKey, expectedTarget = null, target = null, expectedDownTarget = null, downTarget = null, changeLabel = true),
        )
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false) }

        assertTrue(repository.moveWithinWorkspace(share, fromCell = 0, toCell = 5))
        assertFalse(repository.editWorkspacePin(pinId, cell = 0, pageId = DEFAULT_WORKSPACE_PAGE_ID, label = "Stale", source = shareKey, expectedTarget = null, target = null, expectedDownTarget = null, downTarget = null, changeLabel = true))
        assertTrue(
            repository.editWorkspacePin(pinId, cell = 5, pageId = DEFAULT_WORKSPACE_PAGE_ID, label = "Fresh", source = shareKey, expectedTarget = null, target = null, expectedDownTarget = null, downTarget = null, changeLabel = true),
        )
        val moved = db.workspaceItemDao().getAll().single()
        assertEquals("The override follows the pin through moves", "Fresh", moved.customLabel)
        assertEquals(5, moved.cellIndex)
        assertEquals(
            "The old cell no longer resolves the pin",
            null,
            repository.workspacePinId(shareKey, cell = 0, pageId = DEFAULT_WORKSPACE_PAGE_ID),
        )
        assertEquals(repository.workspacePinId(shareKey, cell = 5, pageId = DEFAULT_WORKSPACE_PAGE_ID), pinId)
    }

    // ------------------------------------------------------- lifecycle policies

    @Test
    fun autoPinDedupsOnlyOrdinaryAppRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit { putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false) }
        WorkspacePreferences(prefs).pinNewApps = true

        val dao = db.workspaceItemDao()
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.WORKSPACE.name, cellIndex = 3,
                shortcutId = "share", shortcutLabel = "Share",
            ),
        )

        repository.pinNewlyInstalledApp(share.copy(key = shareKey.copy(shortcutId = null), label = "Publisher"))

        val rows = dao.getAll()
        assertEquals("The saved action must not block the fresh app's auto-pin", 2, rows.size)
        assertEquals("The app takes the first free cell, not the action's cell", 0, rows.single { it.shortcutId == null }.cellIndex)

        dao.deleteByPackage(publisherPackage, userSerial = 0)
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.WORKSPACE.name, cellIndex = 4,
            ),
        )
        repository.pinNewlyInstalledApp(share.copy(key = shareKey.copy(shortcutId = null), label = "Publisher"))
        assertEquals("An existing ordinary app row still blocks the auto-pin", 1, dao.getAll().size)
    }

    @Test
    fun copiedActionPinsCacheTheirLabelWhileAppPinsStayBare() = runBlocking {
        val plainApp = LauncherApp(AppKey(publisherPackage, "$publisherPackage.MainActivity"), label = "Publisher")

        assertTrue(repository.addToWorkspace(share))
        assertTrue(repository.addToDock(share))
        assertTrue(repository.insertWorkspaceAt(open, cell = 7))
        assertTrue(repository.insertIntoDock(open, slot = 0))
        assertTrue(
            repository.createFolderFromDrop(
                dragged = share,
                targetCell = 7,
                defaultTitle = "Work",
                source = FolderDropSource.Drawer,
            ),
        )
        val folderId = db.folderDao().getAll().single().id
        assertTrue(repository.addToFolder(plainApp, folderId, FolderDropSource.Drawer))

        val rows = db.workspaceItemDao().getAll()
        val actionRows = rows.filter { it.shortcutId != null }
        val appRows = rows.filter { it.shortcutId == null }
        assertTrue(actionRows.isNotEmpty() && appRows.isNotEmpty())
        assertEquals("Every copied action row caches its publisher label", actionRows.size, actionRows.count { it.shortcutLabel == "Share" || it.shortcutLabel == "Open" })
        assertEquals("Ordinary app pins keep no cached label", 0, appRows.count { it.shortcutLabel != null })
    }

    @Test
    fun renamedActionCopyCachesCanonicalPublisherLabel() = runBlocking {
        // A rendered pin whose rename was already projected onto the app object.
        val renamedShare = share.withVisibleLabel("Send it")
        assertEquals("Send it", renamedShare.label)

        assertTrue(repository.addToDock(renamedShare))

        val row = db.workspaceItemDao().getAll().single()
        assertEquals("The canonical publisher name is cached, never the override", "Share", row.shortcutLabel)
    }

    @Test
    fun unknownStatusRetainsActionPinsUntilGenuineRemoval() = runBlocking {
        // Unknown package status retains action pins; genuine package removal deletes them.
        val dao = db.workspaceItemDao()
        dao.insert(
            WorkspaceItemEntity(
                packageName = publisherPackage, className = shareKey.className,
                container = Container.WORKSPACE.name, cellIndex = 0,
                shortcutId = "share", shortcutLabel = "Share",
            ),
        )
        dao.insert(
            WorkspaceItemEntity(
                packageName = "dev.vladon.qa.gone", className = "Gone",
                container = Container.WORKSPACE.name, cellIndex = 1,
            ),
        )

        repository.confirmInstalledPackages { _, _ -> false }

        val rows = dao.getAll()
        assertEquals(setOf(publisherPackage, "dev.vladon.qa.gone"), rows.map { it.packageName }.toSet())
        assertEquals("share", rows.single { it.packageName == publisherPackage }.shortcutId)
        assertNull(rows.single { it.packageName == "dev.vladon.qa.gone" }.shortcutId)

        repository.removeAllForPackage(publisherPackage, userSerial = 0)
        assertEquals(listOf("dev.vladon.qa.gone"), dao.getAll().map { it.packageName })
        assertTrue(repository.shortcutIds(publisherPackage, userSerial = 0).isEmpty())
    }
}
