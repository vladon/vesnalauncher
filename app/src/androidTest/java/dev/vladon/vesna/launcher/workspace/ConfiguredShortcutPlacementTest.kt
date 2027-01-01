package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.toDomain
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConfiguredShortcutPlacementTest {
    private val source = AppKey("example.publisher", "example.publisher.Main", 0)
    private val action = WorkspaceItem(0, source.copy(shortcutId = "configured"), Container.WORKSPACE, 0, shortcutLabel = "Configured")
    private val access = FolderRenameAccess().apply { allowed.set(true) }
    private lateinit var db: LauncherDatabase
    private lateinit var repository: WorkspaceRepository
    private lateinit var preferences: String
    private var sourceId = 0L

    @Before fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preferences = "configured_shortcut_${System.nanoTime()}"
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(preferences, Context.MODE_PRIVATE))
        sourceId = db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = source.packageName, className = source.className, container = "WORKSPACE", cellIndex = 0))
    }

    @After fun tearDown() {
        db.close()
        ApplicationProvider.getApplicationContext<Context>().deleteSharedPreferences(preferences)
    }

    private suspend fun place(
        anchor: ConfiguredShortcutAnchor? = ConfiguredShortcutAnchor(sourceId, 0),
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
        item: WorkspaceItem = action,
        validate: () -> Boolean = { true },
    ) = repository.placeConfiguredShortcut(source, anchor, pageId, item, access, 0, validate)

    private suspend fun preflight(
        anchor: ConfiguredShortcutAnchor? = ConfiguredShortcutAnchor(sourceId, 0),
        pageId: Long = DEFAULT_WORKSPACE_PAGE_ID,
        item: WorkspaceItem = action,
        validate: () -> Boolean = { true },
    ) = repository.checkConfiguredShortcut(source, anchor, pageId, item, access, 0, validate)

    @Test fun preflightDoesNotInsertAndCommitUsesFirstFreeCell() = runBlocking {
        assertEquals(AppActionPinResult.PINNED, preflight())
        assertEquals(listOf(sourceId), db.workspaceItemDao().getAll().map { it.id })
        assertEquals(AppActionPinResult.PINNED, place())
        val rows = db.workspaceItemDao().getAll().filter { it.shortcutId == "configured" }
        assertEquals(1, rows.size)
        assertEquals(1, rows.single().cellIndex)
        assertEquals(setOf("configured"), repository.shortcutIds(source.packageName, 0))
    }

    @Test fun workspaceAnchorRequiresTheSamePageCellAndOrdinaryApp() = runBlocking {
        val page = checkNotNull(repository.createPage())
        assertEquals(AppActionPinResult.UNAVAILABLE, preflight(pageId = page))
        assertEquals(AppActionPinResult.PINNED, preflight())
        val dao = db.workspaceItemDao()
        dao.updateCellIndex(sourceId, 1)
        assertEquals(AppActionPinResult.UNAVAILABLE, place())
        val pin = dao.getAll().single()
        val otherId = dao.insert(pin.copy(id = 0, cellIndex = 0, userSerial = 1))
        assertEquals(AppActionPinResult.UNAVAILABLE, place(ConfiguredShortcutAnchor(otherId, 0)))
        val actionId = dao.insert(pin.copy(id = 0, cellIndex = 2, shortcutId = "existing"))
        val shortcut = source.copy(shortcutId = "existing")
        val before = dao.getAll()
        val result = repository.placeConfiguredShortcut(
            shortcut, ConfiguredShortcutAnchor(actionId, 2), DEFAULT_WORKSPACE_PAGE_ID, action, access, 0,
        ) { true }
        assertEquals(AppActionPinResult.UNAVAILABLE, result)
        assertEquals(before, dao.getAll())
    }

    @Test fun dockAnchorRequiresTheSameSlotAndContainerAndPlacesOnSelectedPage() = runBlocking {
        val page = checkNotNull(repository.createPage())
        assertTrue(repository.selectPage(page))
        val dao = db.workspaceItemDao()
        val anchor = ConfiguredShortcutAnchor(sourceId, 2, Container.DOCK)
        dao.updatePlacement(sourceId, Container.DOCK.name, 2, null)
        assertEquals(AppActionPinResult.PINNED, preflight(anchor, page))
        dao.updatePlacement(sourceId, Container.WORKSPACE.name, 2, page)
        assertEquals(AppActionPinResult.UNAVAILABLE, place(anchor, page))
        dao.updatePlacement(sourceId, Container.DOCK.name, 3, null)
        assertEquals(AppActionPinResult.UNAVAILABLE, place(anchor, page))
        val moved = dao.getAll().single()
        assertEquals(AppActionPinResult.PINNED, place(anchor.copy(cell = 3), page))
        val rows = dao.getAll()
        assertEquals(moved, rows.single { it.id == sourceId })
        val placed = rows.single { it.shortcutId == "configured" }
        assertEquals(Container.WORKSPACE.name, placed.container)
        assertEquals(page, placed.pageId)
        assertEquals(0, placed.cellIndex)
    }

    @Test fun folderAnchorTracksExactFolderPositionInsteadOfMemberRank() = runBlocking {
        val folders = db.folderDao()
        val folderId = folders.insert(FolderEntity(title = "Apps", cellIndex = 0, exactX = 0.25f, exactY = 0.5f))
        val dao = db.workspaceItemDao()
        dao.updateFolder(sourceId, folderId)
        dao.updateCellIndex(sourceId, 1)
        val member = dao.getAll().single()
        dao.insert(member.copy(id = 0, cellIndex = 0, className = "Other"))
        val anchor = ConfiguredShortcutAnchor(sourceId, 0, folderId = folderId, exactX = 0.25f, exactY = 0.5f)
        assertEquals(AppActionPinResult.UNAVAILABLE, preflight(anchor, checkNotNull(repository.createPage())))
        assertEquals(AppActionPinResult.PINNED, preflight(anchor))
        folders.updateWorkspacePosition(folderId, 0, DEFAULT_WORKSPACE_PAGE_ID, 0.75f, 0.5f)
        assertEquals(AppActionPinResult.UNAVAILABLE, place(anchor))
        val current = anchor.copy(exactX = 0.75f)
        assertEquals(AppActionPinResult.UNAVAILABLE, place(current.copy(exactY = 0.75f)))
        assertEquals(AppActionPinResult.PINNED, place(current))
        val rows = dao.getAll()
        assertEquals(member, rows.single { it.id == sourceId })
        val placed = rows.single { it.shortcutId == "configured" }
        assertEquals(null, placed.folderId)
        assertEquals(2, placed.cellIndex)
    }

    @Test fun dockFolderAnchorDoesNotFollowAMemberOrAcceptItsReplacement() = runBlocking {
        val folders = db.folderDao()
        val folder = FolderEntity(title = "Favorites", cellIndex = 2, container = Container.DOCK.name, pageId = null)
        val folderId = folders.insert(folder)
        val dao = db.workspaceItemDao()
        dao.updateFolder(sourceId, folderId)
        val member = dao.getAll().single()
        dao.insert(member.copy(id = 0, cellIndex = 1, className = "Other"))
        val anchor = ConfiguredShortcutAnchor(sourceId, 2, Container.DOCK, folderId)
        assertEquals(AppActionPinResult.PINNED, preflight(anchor))
        folders.update(folder.copy(id = folderId, cellIndex = 3))
        assertEquals(AppActionPinResult.UNAVAILABLE, place(anchor))
        val moved = anchor.copy(cell = 3)
        assertEquals(AppActionPinResult.PINNED, preflight(moved))
        dao.updatePlacement(sourceId, Container.WORKSPACE.name, 3, DEFAULT_WORKSPACE_PAGE_ID)
        val replacement = dao.insert(member.copy(id = 0))
        val before = dao.getAll()
        assertEquals(AppActionPinResult.UNAVAILABLE, place(moved))
        assertEquals(before, dao.getAll())
        assertEquals(AppActionPinResult.PINNED, place(moved.copy(pinId = replacement)))
        val placed = dao.getAll().single { it.shortcutId == "configured" }
        assertEquals(DEFAULT_WORKSPACE_PAGE_ID, placed.pageId)
        assertEquals(0, placed.cellIndex)
    }

    @Test fun fullPageAndRecreatedSourceAreRejected() = runBlocking {
        for (cell in 1 until GridCanvas.DEFAULT.capacity) {
            db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "filler", className = "A$cell", container = "WORKSPACE", cellIndex = cell))
        }
        assertEquals(AppActionPinResult.FULL, preflight())
        assertEquals(AppActionPinResult.FULL, place())
        assertTrue(db.workspaceItemDao().getAll().none { it.shortcutId == "configured" })
        db.workspaceItemDao().deleteById(sourceId)
        db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = source.packageName, className = source.className, container = "WORKSPACE", cellIndex = 0))
        assertEquals(AppActionPinResult.UNAVAILABLE, preflight())
        assertEquals(AppActionPinResult.UNAVAILABLE, place())
        assertTrue(db.workspaceItemDao().getAll().none { it.shortcutId == "configured" })
    }

    @Test fun commitRechecksFreeCellAfterPreflight() = runBlocking {
        assertEquals(AppActionPinResult.PINNED, preflight())
        val otherId = db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "other", className = "Other", container = "WORKSPACE", cellIndex = 1))
        assertEquals(AppActionPinResult.PINNED, place())
        val rows = db.workspaceItemDao().getAll()
        assertEquals(1, rows.single { it.id == otherId }.cellIndex)
        assertEquals(2, rows.single { it.shortcutId == "configured" }.cellIndex)
    }

    @Test fun stalePopupCannotRemoveAReplacementPin() = runBlocking {
        db.workspaceItemDao().deleteById(sourceId)
        val replacementId = db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = source.packageName, className = source.className, container = "WORKSPACE", cellIndex = 0))
        repository.removeFromWorkspace(LauncherApp(source, "App"), 0, DEFAULT_WORKSPACE_PAGE_ID, sourceId)
        assertTrue(db.workspaceItemDao().getAll().any { it.id == replacementId })
    }

    @Test fun profileLossAfterPreflightRejectsCommit() = runBlocking {
        var available = true
        assertEquals(AppActionPinResult.PINNED, preflight(validate = { available }))
        available = false
        assertEquals(AppActionPinResult.UNAVAILABLE, place(validate = { available }))
        assertEquals(listOf(sourceId), db.workspaceItemDao().getAll().map { it.id })
    }

    @Test fun relockingAfterPreflightRejectsCommit() = runBlocking {
        assertEquals(AppActionPinResult.PINNED, preflight())
        access.allowed.set(false)
        access.generation.incrementAndGet()
        assertEquals(AppActionPinResult.UNAVAILABLE, place())
        assertEquals(listOf(sourceId), db.workspaceItemDao().getAll().map { it.id })
    }

    @Test fun failedDatabaseInsertLeavesOnlySource() = runBlocking {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER reject_configured BEFORE INSERT ON workspace_items BEGIN SELECT RAISE(ABORT, 'test'); END")
        try {
            assertEquals(AppActionPinResult.UNAVAILABLE, place())
        } finally {
            sql.execSQL("DROP TRIGGER reject_configured")
        }
        assertEquals(listOf(sourceId), db.workspaceItemDao().getAll().map { it.id })
    }

    @Test fun committedTokenSurvivesRepositoryRecreation() = runBlocking {
        assertEquals(AppActionPinResult.PINNED, place(item = action.copy(configuredToken = "transaction-token")))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recreatedRepository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(preferences, Context.MODE_PRIVATE))
        assertTrue(recreatedRepository.hasConfiguredToken("transaction-token"))
        assertFalse(recreatedRepository.hasConfiguredToken("unrelated-token"))
    }

    @Test fun catalogOriginPlacesShortcutWithoutAppPin() = runBlocking {
        db.workspaceItemDao().deleteById(sourceId)
        val page = checkNotNull(repository.createPage())
        assertTrue(repository.selectPage(page))
        assertEquals(AppActionPinResult.PINNED, preflight(null, page))
        assertEquals(AppActionPinResult.PINNED, place(null, page))
        val placed = db.workspaceItemDao().getAll().single().toDomain()
        assertEquals(page, placed.pageId)
        assertEquals(0, placed.cellIndex)
        assertEquals(action.key, placed.key)
    }

    @Test fun unanchoredCommitDoesNotFallBackWhenTheSelectedPageDisappears() = runBlocking {
        val page = checkNotNull(repository.createPage())
        assertTrue(repository.selectPage(page))
        assertEquals(AppActionPinResult.PINNED, preflight(null, page))
        assertTrue(repository.removeEmptyPage(page))
        assertEquals(AppActionPinResult.UNAVAILABLE, place(null, page))
        assertEquals(listOf(sourceId), db.workspaceItemDao().getAll().map { it.id })
    }

    @Test fun catalogOriginPlacesLegacyShortcutWithoutAppPin() = runBlocking {
        db.workspaceItemDao().deleteById(sourceId)
        val legacy = WorkspaceItem(0, source.copy(legacyId = java.util.UUID.randomUUID().toString()), Container.WORKSPACE, 0)
        assertEquals(AppActionPinResult.PINNED, place(null, item = legacy))
        val restored = db.workspaceItemDao().getAll().single().toDomain()
        assertEquals(legacy.key, restored.key)
        assertEquals(0, restored.cellIndex)
    }

    @Test fun catalogOriginRollsBackWhenAvailabilityChangesDuringInsert() = runBlocking {
        db.workspaceItemDao().deleteById(sourceId)
        var validations = 0
        assertEquals(AppActionPinResult.UNAVAILABLE, place(null) { ++validations <= 2 })
        assertEquals(3, validations)
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    @Test fun catalogOriginRejectsInvalidIdentityAndRechecksAvailability() = runBlocking {
        db.workspaceItemDao().deleteById(sourceId)
        val changedKeys = listOf(
            AppKey("other.publisher", source.className, 0, shortcutId = "configured"),
            AppKey(source.packageName, "other.publisher.Main", 0, shortcutId = "configured"),
            AppKey(source.packageName, source.className, 1, shortcutId = "configured")
        )
        for (key in changedKeys) {
            val changed = action.copy(key = key)
            assertEquals(AppActionPinResult.UNAVAILABLE, preflight(null, item = changed))
            assertEquals(AppActionPinResult.UNAVAILABLE, place(null, item = changed))
        }
        var available = true
        assertEquals(AppActionPinResult.PINNED, preflight(null) { available })
        available = false
        assertEquals(AppActionPinResult.UNAVAILABLE, place(null) { available })
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    @Test fun catalogOriginRejectsFullPageAndChangedAccessGeneration() = runBlocking {
        db.workspaceItemDao().deleteById(sourceId)
        for (cell in 0 until GridCanvas.DEFAULT.capacity) {
            db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "filler", className = "A$cell", container = "WORKSPACE", cellIndex = cell))
        }
        val existing = db.workspaceItemDao().getAll()
        assertEquals(AppActionPinResult.FULL, preflight(null))
        assertEquals(AppActionPinResult.FULL, place(null))
        assertEquals(existing, db.workspaceItemDao().getAll())
        db.workspaceItemDao().deleteById(existing.first().id)
        val remaining = db.workspaceItemDao().getAll()
        assertEquals(AppActionPinResult.PINNED, preflight(null))
        access.generation.incrementAndGet()
        assertEquals(AppActionPinResult.UNAVAILABLE, place(null))
        assertEquals(remaining, db.workspaceItemDao().getAll())
    }


    @Test fun legacyMarkerIdentityRoundTripsThroughRoom() = runBlocking {
        val legacyId = java.util.UUID.randomUUID().toString()
        val legacy = WorkspaceItem(0, source.copy(legacyId = legacyId), Container.WORKSPACE, 0)
        assertEquals(AppActionPinResult.PINNED, place(item = legacy))
        val restored = db.workspaceItemDao().getAll().single { it.legacyId == legacyId }.toDomain()
        assertEquals(legacy.key, restored.key)
        assertFalse(restored.legacyRecreate)
    }
}
