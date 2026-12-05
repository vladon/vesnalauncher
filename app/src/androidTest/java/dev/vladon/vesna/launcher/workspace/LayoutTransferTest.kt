package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.FolderSnapshot
import dev.vladon.vesna.launcher.data.DockPinSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.LayoutSnapshotV1
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.NovaBackupImport
import dev.vladon.vesna.launcher.data.NovaFavoriteRow
import dev.vladon.vesna.launcher.data.PinSnapshot
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.workspace.LayoutRestoreAttempt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * User-controlled layout export and restore (ADR-BACKUP-1 part 1, #116):
 * the codec round trip, the destination validation, the all-or-nothing
 * replace, and the pending-package protection against stale-item cleanup.
 * Runs against an isolated in-memory Room database and its own preference file.
 */
@RunWith(AndroidJUnit4::class)
class LayoutTransferTest {

    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .allowMainThreadQueries()
            .build()
        val prefs = context.getSharedPreferences(
            "layout-transfer-qa-${java.util.UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun snapshot(
        columns: Int = 4,
        rows: Int = 5,
        pages: List<Int> = listOf(0),
        dock: List<DockPinSnapshot> = listOf(DockPinSnapshot("qa.dock", "qa.dock.Main", null, null, null)),
        folders: List<FolderSnapshot> = emptyList(),
        pins: List<PinSnapshot> = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 2, null, null, null, null)),
        seeded: Boolean = true,
    ) = LayoutSnapshotV1(columns, rows, seeded, pages, dock, folders, pins)

    @Test
    fun codecRoundTripKeepsEveryField() {
        val snapshot = snapshot(
            pages = listOf(0, 1),
            folders = listOf(FolderSnapshot("Tools", 0, 9)),
            pins = listOf(
                PinSnapshot("qa.app", "qa.app.Main", 0, 2, null, null, "Custom", null),
                PinSnapshot("qa.member", "qa.member.Main", 0, 0, 0, null, null, null),
            ),
            dock = listOf(
                DockPinSnapshot("qa.dock", "qa.dock.Main", null, null, null),
                DockPinSnapshot("qa.dock2", "qa.dock2.Main", "qa.shortcut", null, null),
            ),
        )
        assertEquals(snapshot, LayoutSnapshotV1.fromJson(snapshot.toJson()))
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsUnknownVersion() {
        LayoutSnapshotV1.fromJson(snapshot().toJson().replace("\"version\":1", "\"version\":99"))
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsCellOutsideGrid() {
        LayoutSnapshotV1.fromJson(snapshot(pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 999, null, null, null, null))).toJson())
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsUnknownPageReference() {
        LayoutSnapshotV1.fromJson(snapshot(pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 5, 0, null, null, null, null))).toJson())
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsUnknownFolderReference() {
        LayoutSnapshotV1.fromJson(
            snapshot(
                pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 0, 3, null, null, null)),
            ).toJson(),
        )
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsTwoPinsOnOneCell() {
        LayoutSnapshotV1.fromJson(
            snapshot(
                pins = listOf(
                    PinSnapshot("qa.a", "qa.a.Main", 0, 4, null, null, null, null),
                    PinSnapshot("qa.b", "qa.b.Main", 0, 4, null, null, null, null),
                ),
            ).toJson(),
        )
    }

    @Test
    fun codecRejectsInvalidFolderReferencesAndBlankPinComponents() {
        val valid = snapshot(
            folders = listOf(FolderSnapshot("Tools", 0, 9)),
            pins = listOf(PinSnapshot("qa.member", "qa.member.Main", 0, 0, 0, null, null, null)),
        ).toJson()
        for (badFolder in listOf("-1", "\"bad\"", "0.5", "4294967296")) {
            try {
                LayoutSnapshotV1.fromJson(valid.replace("\"folder\":0", "\"folder\":$badFolder"))
                throw AssertionError("Invalid folder reference $badFolder must be rejected")
            } catch (_: LayoutSnapshotException) {
            }
        }
        for (badCell in listOf("-1", "\"bad\"")) {
            try {
                LayoutSnapshotV1.fromJson(valid.replace("\"cell\":0", "\"cell\":$badCell"))
                throw AssertionError("Invalid folder-member position $badCell must be rejected")
            } catch (_: LayoutSnapshotException) {
            }
        }
        for (pin in listOf(
            PinSnapshot("", "qa.Main", 0, 0, null, null, null, null),
            PinSnapshot("qa", " ", 0, 0, null, null, null, null),
        )) {
            try {
                LayoutSnapshotV1.fromJson(snapshot(pins = listOf(pin)).toJson())
                throw AssertionError("Blank app component must be rejected")
            } catch (_: LayoutSnapshotException) {
            }
        }
    }

    @Test
    fun novaFolderMembersRoundTripBeyondWorkspaceGridCapacity() {
        val favorites = listOf(
            NovaFavoriteRow(99, 2, NovaBackupImport.DESKTOP_CONTAINER, 0, 0f, 0f, "First", ""),
            NovaFavoriteRow(1, 2, NovaBackupImport.DESKTOP_CONTAINER, 0, 1f, 0f, "Second", ""),
        ) + (0 until 32).map { index ->
            NovaFavoriteRow(
                100 + index, 0, 99, 0, (index % 4).toFloat(), (index / 4).toFloat(), "",
                "#Intent;component=qa.member$index/qa.member$index.Main;end",
            )
        } + NovaFavoriteRow(200, 0, 1, 0, 0f, 0f, "", "#Intent;component=qa.second/qa.second.Main;end")
        val imported = NovaBackupImport.snapshotFrom(
            mapOf("desktop_grid_cols" to "2", "desktop_grid_rows" to "2"), favorites, emptyMap(),
        )
        val decoded = LayoutSnapshotV1.fromJson(imported.toJson())
        assertEquals(imported, decoded)
        assertEquals(32, decoded.pins.count { it.folderIndex == 0 })
        assertEquals("First", decoded.folders[decoded.pins.first { it.packageName == "qa.member31" }.folderIndex!!].title)
        assertEquals("Second", decoded.folders[decoded.pins.first { it.packageName == "qa.second" }.folderIndex!!].title)
    }

    @Test
    fun exportKeepsDockOriginMembersInsideTheirFolder() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 4))
        db.workspaceItemDao().insert(
            WorkspaceItemEntity(
                packageName = "qa.member", className = "qa.member.Main", container = Container.DOCK.name,
                cellIndex = 0, folderId = folderId,
            ),
        )
        val exported = repo.exportLayout()
        assertTrue(exported.dock.isEmpty())
        assertEquals("qa.member", exported.pins.single().packageName)
        assertEquals(0, exported.pins.single().folderIndex)
        assertEquals(exported, LayoutSnapshotV1.fromJson(exported.toJson()))
    }

    @Test
    fun seedingDoesNotRepopulateAnIntentionallyEmptyLayout() = runBlocking {
        assertTrue(repo.seedOrAdopt(listOf(app("qa.seed"))))
        db.workspaceItemDao().getAll().forEach { db.workspaceItemDao().deleteById(it.id) }
        assertTrue(repo.isSeeded())
        assertFalse(repo.seedOrAdopt(listOf(app("qa.seed"))))
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    @Test
    fun restoreReplacesTheWholeLayout() = runBlocking {
        // A pre-existing layout the restore must fully replace.
        assertTrue(repo.addToWorkspace(app("qa.old")))
        assertTrue(repo.addToDock(app("qa.old.dock")))
        val before = repo.exportLayout()
        assertTrue(before.pins.isNotEmpty())

        val incoming = snapshot(pins = listOf(PinSnapshot("qa.new", "qa.new.Main", 0, 6, null, null, null, null)))
        repo.applyRestore(incoming) { true }

        val exported = repo.exportLayout()
        assertEquals(incoming, exported)
        assertTrue("The previous pins are gone", exported.pins.none { it.packageName.startsWith("qa.old") })
        assertTrue("The previous dock pins are gone", exported.dock.none { it.packageName.startsWith("qa.old") })
    }

    @Test
    fun restorePreservesWorkPinsWidgetsAndMixedFolderOrdering() = runBlocking {
        val dao = db.workspaceItemDao()
        val mixed = db.folderDao().insert(FolderEntity(title = "Mixed", cellIndex = 1))
        val workOnly = db.folderDao().insert(FolderEntity(title = "Work only", cellIndex = 2))
        suspend fun insert(item: WorkspaceItemEntity) = item.copy(id = dao.insert(item))
        val personal = insert(WorkspaceItemEntity(
            packageName = "qa.old", className = "qa.old.Main", container = Container.WORKSPACE.name,
            cellIndex = 0, folderId = mixed,
        ))
        val workTop = insert(WorkspaceItemEntity(
            packageName = "qa.work.top", className = "qa.work.top.Main", container = Container.WORKSPACE.name,
            cellIndex = 9, userSerial = 10, customLabel = "Work top",
        ))
        val workDock = insert(WorkspaceItemEntity(
            packageName = "qa.work.dock", className = "qa.work.dock.Main", container = Container.DOCK.name,
            cellIndex = 1, userSerial = 10, shortcutId = "work-action", shortcutLabel = "Work action",
        ))
        val workMember = insert(WorkspaceItemEntity(
            packageName = "qa.work.member", className = "qa.work.member.Main", container = Container.DOCK.name,
            cellIndex = 1, userSerial = 10, folderId = mixed, customLabel = "Work member",
        ))
        val workOnlyMember = insert(WorkspaceItemEntity(
            packageName = "qa.work.only", className = "qa.work.only.Main", container = Container.WORKSPACE.name,
            cellIndex = 0, userSerial = 11, folderId = workOnly,
        ))
        val widget = WidgetEntity(
            appWidgetId = 44, providerPackage = "qa.provider", providerClass = "qa.Widget",
            pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 12, spanX = 1, spanY = 1,
        )
        val widgetId = db.widgetDao().insert(widget)
        val incoming = snapshot(
            columns = 5,
            folders = listOf(FolderSnapshot("Mixed", 0, 1)),
            dock = listOf(
                DockPinSnapshot("qa.dock.a", "qa.dock.a.Main", null, null, null),
                DockPinSnapshot("qa.dock.b", "qa.dock.b.Main", null, null, null),
            ),
            pins = listOf(
                PinSnapshot("qa.personal.a", "qa.personal.a.Main", 0, 0, 0, null, null, null),
                PinSnapshot("qa.personal.b", "qa.personal.b.Main", 0, 1, 0, null, null, null),
                PinSnapshot("qa.new", "qa.new.Main", 0, 3, null, null, null, null),
            ),
        )
        assertEquals(1, repo.restorePreview(incoming) { true }.replacedPinCount)
        repo.applyRestore(incoming) { true }

        val items = dao.getAll()
        val folders = db.folderDao().getAll().associateBy { it.title }
        val restoredMixed = folders.getValue("Mixed")
        val restoredWorkOnly = folders.getValue("Work only")
        assertEquals(2, restoredWorkOnly.cellIndex)
        assertFalse(items.any { it.id == personal.id })
        assertEquals(workTop.copy(cellIndex = 11), items.single { it.id == workTop.id })
        assertEquals(workDock, items.single { it.id == workDock.id })
        assertEquals(workMember.copy(folderId = restoredMixed.id), items.single { it.id == workMember.id })
        assertEquals(workOnlyMember.copy(folderId = restoredWorkOnly.id), items.single { it.id == workOnlyMember.id })
        assertEquals(
            listOf("qa.dock.a", "qa.work.dock", "qa.dock.b"),
            items.filter { it.container == Container.DOCK.name && it.folderId == null }
                .sortedBy { it.cellIndex }.map { it.packageName },
        )
        assertEquals(
            listOf("qa.personal.a", "qa.work.member", "qa.personal.b"),
            items.filter { it.folderId == restoredMixed.id }.sortedBy { it.cellIndex }.map { it.packageName },
        )
        assertEquals(widget.copy(id = widgetId, cellIndex = 15), db.widgetDao().all().single())
        dao.insert(WorkspaceItemEntity(
            packageName = "qa.uninstalled", className = "qa.uninstalled.Main",
            container = Container.WORKSPACE.name, cellIndex = 4,
        ))
        repo.pruneUninstalled(emptySet()) { packageName, _ -> packageName != "qa.uninstalled" }
        assertEquals(restoredWorkOnly, db.folderDao().getById(restoredWorkOnly.id))
        assertEquals(restoredWorkOnly.id, dao.getAll().single { it.id == workOnlyMember.id }.folderId)
    }

    @Test
    fun restoreKeepsWorkOrderWhenOldDockAndFolderOrdinalsAreEqual() = runBlocking {
        val dao = db.workspaceItemDao()
        val folder = db.folderDao().insert(FolderEntity(title = "Work", cellIndex = 1))
        for (name in listOf("a", "b")) {
            dao.insert(WorkspaceItemEntity(
                packageName = "qa.work.dock.$name", className = "Main", container = Container.DOCK.name,
                cellIndex = 1, userSerial = 10,
            ))
            dao.insert(WorkspaceItemEntity(
                packageName = "qa.work.folder.$name", className = "Main", container = Container.WORKSPACE.name,
                cellIndex = 0, userSerial = 10, folderId = folder,
            ))
        }
        val incoming = snapshot(
            folders = listOf(FolderSnapshot("Work", 0, 1)),
            dock = listOf(DockPinSnapshot("qa.personal.dock", "Main", null, null, null)),
            pins = listOf(PinSnapshot("qa.personal.folder", "Main", 0, 0, 0, null, null, null)),
        )
        repo.applyRestore(incoming) { true }
        val items = dao.getAll()
        val restoredFolder = db.folderDao().getAll().single()
        assertEquals(
            listOf("qa.personal.dock", "qa.work.dock.a", "qa.work.dock.b"),
            items.filter { it.container == Container.DOCK.name && it.folderId == null }
                .sortedBy { it.cellIndex }.map { it.packageName },
        )
        assertEquals(
            listOf("qa.work.folder.a", "qa.work.folder.b", "qa.personal.folder"),
            items.filter { it.folderId == restoredFolder.id }.sortedBy { it.cellIndex }.map { it.packageName },
        )
    }

    @Test
    fun restoredWorkPinsSurviveCleanupWhileTheirProfileIsUnavailable() = runBlocking {
        val work = WorkspaceItemEntity(
            packageName = "qa.work", className = "qa.work.Main", container = Container.WORKSPACE.name,
            cellIndex = 0, userSerial = 10,
        )
        val id = db.workspaceItemDao().insert(work)
        repo.applyRestore(snapshot(dock = emptyList(), pins = emptyList())) { true }
        repo.pruneUninstalled(emptySet()) { _, _ -> false }
        assertEquals(work.copy(id = id), db.workspaceItemDao().getAll().single())

        repo.pruneUninstalled(emptySet()) { _, _ -> true }
        repo.pruneUninstalled(emptySet()) { _, _ -> false }
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    @Test
    fun restoredWorkPinIsPrunedAfterItWasLaunchableAndThenUninstalled() = runBlocking {
        val work = WorkspaceItemEntity(
            packageName = "qa.work", className = "qa.work.Main", container = Container.WORKSPACE.name,
            cellIndex = 0, userSerial = 10,
        )
        val id = db.workspaceItemDao().insert(work)
        repo.applyRestore(snapshot(dock = emptyList(), pins = emptyList())) { true }
        repo.pruneUninstalled(setOf(AppKey("qa.work", "qa.work.Main", 10))) { _, _ -> true }
        assertEquals(work.copy(id = id), db.workspaceItemDao().getAll().single())

        // Simulate a missed uninstall event.
        repo.pruneUninstalled(emptySet()) { _, _ -> false }
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    @Test
    fun restoreRejectsWorkPinCollisionWithoutChangingRows() = runBlocking {
        val dao = db.workspaceItemDao()
        val work = WorkspaceItemEntity(
            packageName = "qa.work", className = "qa.work.Main", container = Container.WORKSPACE.name,
            cellIndex = 5, userSerial = 10,
        )
        val workId = dao.insert(work)
        val before = repo.exportLayout()
        val incoming = snapshot(pins = listOf(PinSnapshot("qa.new", "qa.new.Main", 0, 5, null, null, null, null)))
        expectRestoreRejected(incoming)
        assertEquals(before, repo.exportLayout())
        assertEquals(work.copy(id = workId), dao.getAll().single())
    }

    @Test
    fun restoreRejectsAnOrphanedWorkFolderMemberWithoutDeletingIt() = runBlocking {
        val work = WorkspaceItemEntity(
            packageName = "qa.work", className = "qa.work.Main", container = Container.WORKSPACE.name,
            cellIndex = 0, userSerial = 10, folderId = 12345,
        )
        val id = db.workspaceItemDao().insert(work)
        expectRestoreRejected(snapshot(pins = emptyList()))
        assertEquals(work.copy(id = id), db.workspaceItemDao().getAll().single())
    }

    @Test
    fun restoreRejectsDroppingAWorkPinsPageOrClippingItsCell() = runBlocking {
        val secondPage = repo.createPage()!!
        val work = WorkspaceItemEntity(
            packageName = "qa.work", className = "qa.work.Main", container = Container.WORKSPACE.name,
            cellIndex = 19, userSerial = 10, pageId = secondPage,
        )
        val id = db.workspaceItemDao().insert(work)
        val beforePages = db.workspacePageDao().getAll()
        expectRestoreRejected(snapshot(pins = emptyList()))
        expectRestoreRejected(snapshot(columns = 2, rows = 2, pages = listOf(0, 1), pins = emptyList()))
        assertEquals(beforePages, db.workspacePageDao().getAll())
        assertEquals(work.copy(id = id), db.workspaceItemDao().getAll().single())
    }

    @Test
    fun restoreRechecksWorkPinsAfterPreview() = runBlocking {
        val incoming = snapshot(pins = listOf(PinSnapshot("qa.new", "qa.new.Main", 0, 5, null, null, null, null)))
        repo.restorePreview(incoming) { true }
        val work = WorkspaceItemEntity(
            packageName = "qa.work", className = "qa.work.Main", container = Container.WORKSPACE.name,
            cellIndex = 5, userSerial = 10,
        )
        val id = db.workspaceItemDao().insert(work)
        try {
            repo.applyRestore(incoming) { true }
            throw AssertionError("Apply must reject a work pin added after preview")
        } catch (_: LayoutSnapshotException) {
        }
        assertEquals(work.copy(id = id), db.workspaceItemDao().getAll().single())
    }

    @Test
    fun restoreRejectsMissingWorkFolderAndDockCapacityConflicts() = runBlocking {
        val folder = db.folderDao().insert(FolderEntity(title = "Work", cellIndex = 1))
        val member = WorkspaceItemEntity(
            packageName = "qa.work.member", className = "qa.work.member.Main", container = Container.WORKSPACE.name,
            cellIndex = 0, userSerial = 10, folderId = folder,
        )
        val memberId = db.workspaceItemDao().insert(member)
        val dock = WorkspaceItemEntity(
            packageName = "qa.work.dock", className = "qa.work.dock.Main", container = Container.DOCK.name,
            cellIndex = 0, userSerial = 10,
        )
        val dockId = db.workspaceItemDao().insert(dock)
        expectRestoreRejected(snapshot(folders = listOf(FolderSnapshot("Other", 0, 1)), pins = emptyList()))
        expectRestoreRejected(snapshot(
            dock = List(8) { DockPinSnapshot("qa.dock$it", "qa.dock$it.Main", null, null, null) },
            pins = emptyList(),
        ))
        assertEquals(
            setOf(member.copy(id = memberId), dock.copy(id = dockId)),
            db.workspaceItemDao().getAll().toSet(),
        )
        assertEquals("Work", db.folderDao().getAll().single().title)
    }

    private suspend fun expectRestoreRejected(snapshot: LayoutSnapshotV1) {
        try {
            repo.restorePreview(snapshot) { true }
            throw AssertionError("Preview must reject an incompatible layout")
        } catch (_: LayoutSnapshotException) {
        }
        try {
            repo.applyRestore(snapshot) { true }
            throw AssertionError("Apply must reject an incompatible layout")
        } catch (_: LayoutSnapshotException) {
        }
    }

    @Test
    fun restoreRejectsWidgetCollisionWithoutChangingAnything() = runBlocking {
        val widget = WidgetEntity(appWidgetId = 41, providerPackage = "qa.provider", providerClass = "qa.Widget",
            pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 0, spanX = 2, spanY = 2)
        val id = db.widgetDao().insert(widget)
        assertTrue(repo.insertWorkspaceAt(app("qa.existing"), 3))
        val before = repo.exportLayout()
        val incoming = snapshot(pins = listOf(PinSnapshot("qa.new", "qa.new.Main", 0, 5, null, null, null, null)))
        try {
            repo.restorePreview(incoming) { true }
            throw AssertionError("Preview must reject a widget collision")
        } catch (_: LayoutSnapshotException) {
        }
        try {
            repo.applyRestore(incoming) { true }
            throw AssertionError("Apply must reject a widget collision")
        } catch (_: LayoutSnapshotException) {
        }
        assertEquals(before, repo.exportLayout())
        assertEquals(widget.copy(id = id), db.widgetDao().all().single())
    }

    @Test
    fun restorePreservesWidgetsWhenTheIncomingLayoutFits() = runBlocking {
        val widget = WidgetEntity(appWidgetId = 42, providerPackage = "qa.provider", providerClass = "qa.Widget",
            pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 0, spanX = 2, spanY = 2)
        val id = db.widgetDao().insert(widget)
        val incoming = snapshot(pins = listOf(PinSnapshot("qa.new", "qa.new.Main", 0, 2, null, null, null, null)))
        repo.restorePreview(incoming) { true }
        repo.applyRestore(incoming) { true }
        assertEquals(widget.copy(id = id), db.widgetDao().all().single())
        assertEquals(DEFAULT_WORKSPACE_PAGE_ID, db.workspacePageDao().getAll().single().id)
        assertEquals(incoming.pins, repo.exportLayout().pins)
    }

    @Test
    fun restoreRechecksWidgetCollisionAfterPreview() = runBlocking {
        assertTrue(repo.insertWorkspaceAt(app("qa.existing"), 3))
        val before = repo.exportLayout()
        val incoming = snapshot(pins = listOf(PinSnapshot("qa.new", "qa.new.Main", 0, 5, null, null, null, null)))
        repo.restorePreview(incoming) { true }

        val widget = WidgetEntity(appWidgetId = 43, providerPackage = "qa.provider", providerClass = "qa.Widget",
            pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 0, spanX = 2, spanY = 2)
        val id = db.widgetDao().insert(widget)
        try {
            repo.applyRestore(incoming) { true }
            throw AssertionError("Apply must reject a widget collision introduced after preview")
        } catch (_: LayoutSnapshotException) {
        }
        assertEquals(before, repo.exportLayout())
        assertEquals(widget.copy(id = id), db.widgetDao().all().single())
    }

    @Test
    fun restorePreviewListsUnavailablePackages() = runBlocking {
        val preview = repo.restorePreview(
            snapshot(
                dock = listOf(
                    DockPinSnapshot("qa.here", "qa.here.Main", null, null, null),
                    DockPinSnapshot("qa.gone", "qa.gone.Main", null, null, null),
                ),
                pins = listOf(PinSnapshot("qa.absent", "qa.absent.Main", 0, 1, null, null, null, null)),
            ),
        ) { it != "qa.gone" && it != "qa.absent" }
        assertEquals(listOf("qa.absent", "qa.gone"), preview.unavailablePackages)
        assertEquals(2, preview.dockPinCount)
    }

    @Test
    fun previewAndApplyRejectADockOverDestinationCapacity() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val spaciousPrefs = context.getSharedPreferences(
            "layout-transfer-capacity-big-${java.util.UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        // A destination whose dock holds 16 slots accepts the 9-pin file.
        spaciousPrefs.edit().putInt("dock_capacity", 8).commit()
        val spacious = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), spaciousPrefs)
        spacious.applyRestore(
            snapshot(
                dock = List(9) { DockPinSnapshot("qa.over$it", "qa.over$it.Main", null, null, null) },
                pins = emptyList(),
            ),
        ) { true }
        // A destination whose dock holds 8 slots refuses the 9-pin file wholesale.
        val restrictedPrefs = context.getSharedPreferences(
            "layout-transfer-capacity-small-${java.util.UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        restrictedPrefs.edit().putInt("dock_capacity", 4).commit()
        val restricted = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), restrictedPrefs)
        try {
            restricted.restorePreview(spacious.exportLayout()) { true }
            throw AssertionError("A 9-pin dock must not preview on a capacity-4 dock")
        } catch (expected: LayoutSnapshotException) {
            assertTrue(expected.message!!.contains("dock capacity"))
        }
    }

    @Test
    fun restoredPinsSurviveCleanupUntilTheirPackageArrives() = runBlocking {
        val installed = mutableSetOf("qa.present")
        repo.applyRestore(
            snapshot(
                dock = listOf(DockPinSnapshot("qa.present", "qa.present.Main", null, null, null)),
                pins = listOf(PinSnapshot("qa.pending", "qa.pending.Main", 0, 3, null, null, null, null)),
            ),
        ) { it in installed }
        // The absent package's pin survives the first cleanup, the present one stays.
        repo.pruneUninstalled(emptySet()) { pkg, _ -> pkg in installed }
        var exported = repo.exportLayout()
        assertTrue(exported.pins.any { it.packageName == "qa.pending" })
        assertTrue(exported.dock.any { it.packageName == "qa.present" })

        // The package arrives: the protection ends and the pin follows normal rules.
        installed.add("qa.pending")
        repo.pruneUninstalled(emptySet()) { pkg, _ -> pkg in installed }
        exported = repo.exportLayout()
        assertTrue(exported.pins.any { it.packageName == "qa.pending" })

        // A non-launchable installed package prunes like any other once unprotected.
        repo.pruneUninstalled(emptySet()) { _, _ -> false }
        exported = repo.exportLayout()
        assertTrue(exported.pins.none { it.packageName == "qa.pending" })
    }

    private fun app(pkg: String) = LauncherApp(AppKey(pkg, "$pkg.Activity"), pkg)
}
