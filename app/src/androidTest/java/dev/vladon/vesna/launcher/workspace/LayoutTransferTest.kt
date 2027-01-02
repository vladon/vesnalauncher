package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.data.DrawerAppOverrideEntity
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspaceStateEntity
import dev.vladon.vesna.launcher.data.NovaBackupReader
import dev.vladon.vesna.launcher.data.NovaBackupImport
import dev.vladon.vesna.launcher.data.NovaFavoriteRow
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderSnapshot
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.DockPinSnapshot
import dev.vladon.vesna.launcher.data.DockFolderSnapshot
import dev.vladon.vesna.launcher.data.DockSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.PinSnapshot
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.LayoutRestoreAttempt
import kotlinx.coroutines.flow.first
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
 * User-controlled layout export and restore (ADR-BACKUP-1 part 1, #116):
 * the codec round trip, the destination validation, the all-or-nothing
 * replace, and the pending-package protection against stale-item cleanup.
 * Runs against an isolated in-memory Room database and its own preference file.
 */
@RunWith(AndroidJUnit4::class)
class LayoutTransferTest {

    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository
    private val prefsName = "layout-transfer-qa-${java.util.UUID.randomUUID()}"
    private lateinit var workspace: WorkspacePreferences
    private lateinit var secretName: String
    private lateinit var targetStore: GestureTargetStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .allowMainThreadQueries()
            .build()
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        workspace = WorkspacePreferences(prefs)
        secretName = "layout-targets-${java.util.UUID.randomUUID()}"
        targetStore = GestureTargetStore(context.getSharedPreferences(secretName, Context.MODE_PRIVATE)) { it == 0L }
        repo = WorkspaceRepository(
            db.workspaceItemDao(), db, db.folderDao(), prefs,
            targetStore, personalProfileSerial = { 0L },
        )
    }

    @After
    fun tearDown() {
        db.close()
        ApplicationProvider.getApplicationContext<Context>().deleteSharedPreferences(secretName)
        ApplicationProvider.getApplicationContext<Context>().deleteSharedPreferences(prefsName)
    }

    private fun protectedAction(action: FolderAction): String = requireNotNull(targetStore.protect(requireNotNull(action.toFolderActionStorage())))

    private fun snapshot(
        columns: Int = 4,
        rows: Int = 5,
        pages: List<Int> = listOf(0),
        dock: List<DockSnapshot> = listOf(DockPinSnapshot("qa.dock", "qa.dock.Main", null, null, null)),
        folders: List<FolderSnapshot> = emptyList(),
        pins: List<PinSnapshot> = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 2, null, null, null, null)),
        seeded: Boolean = true,
    ) = LayoutSnapshot(columns, rows, seeded, pages, dock.mapIndexed { index, item ->
        val slot = index / 5 * DockPages.MAX_CAPACITY + index % 5
        when (item) {
            is DockPinSnapshot -> item.copy(slot = item.slot ?: slot)
            is DockFolderSnapshot -> item.copy(slot = item.slot ?: slot)
        }
    }, folders, pins, dockCapacity = 5, dockPageCount = 2)

    @Test
    fun legacyMissingDockGeometryKeepsPageTwoPinsAcrossRestartAndExport() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "legacy-dock-${java.util.UUID.randomUUID()}.db"
        val prefsKey = "legacy-dock-${java.util.UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(prefsKey, Context.MODE_PRIVATE)
        try {
            val first = Room.databaseBuilder(context, LauncherDatabase::class.java, databaseName)
                .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
                .allowMainThreadQueries()
                .build()
            val folderId: Long
            try {
                first.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
                first.workspaceItemDao().insert(WorkspaceItemEntity(
                    packageName = "qa.dock", className = "qa.dock.Main", container = "DOCK", cellIndex = 8,
                ))
                folderId = first.folderDao().insert(FolderEntity(title = "Empty", container = "DOCK", pageId = null, cellIndex = 9))
                assertNull(first.workspaceGridDao().get())
            } finally {
                first.close()
            }

            val reopened = Room.databaseBuilder(context, LauncherDatabase::class.java, databaseName)
                .allowMainThreadQueries()
                .build()
            try {
                assertNull(reopened.workspaceGridDao().get())
                val reopenedRepo = WorkspaceRepository(
                    reopened.workspaceItemDao(), reopened, reopened.folderDao(), prefs,
                    targetStore, personalProfileSerial = { 0L },
                )
                val exported = reopenedRepo.exportLayout()
                assertEquals(2, exported.dockPageCount)
                assertTrue(exported.dock.mapNotNull { it.slot }.containsAll(listOf(8, 9)))
                assertTrue(exported.dock.any { it is DockFolderSnapshot && it.folderIndex == 0 })
                assertTrue(exported.dock.any { it is DockPinSnapshot && it.slot == 8 })
                assertEquals(folderId, reopened.folderDao().getAll().single().id)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(databaseName)
            context.deleteSharedPreferences(prefsKey)
        }
    }

    @Test
    fun folderActionsRoundTripAndWorkTargetsDoNotLeaveTheDevice() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Tools", cellIndex = 9, pageId = 1, swipeToOpen = true,
            swipeUpAction = FolderAction.Global(GestureAction.OPEN_DRAWER).toFolderActionStorage(),
            swipeDownAction = protectedAction(FolderAction.App(AppKey("private.work", "private.work.Main", 10))),
            tapAction = protectedAction(FolderAction.App(AppKey("personal.app", "personal.app.Main"))),
        ))
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "member", className = "member.Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId, pageId = null,
        ))
        val exported = repo.exportLayout()
        val json = exported.toJson()
        assertTrue(json.contains("\"version\":11"))
        assertTrue(exported.copy(drawerOverrides = null).toJson().contains("\"version\":8"))
        assertFalse(json.contains("private.work"))
        assertFalse(json.contains("personal.app"))
        val decoded = LayoutSnapshot.fromJson(json)
        assertEquals(FolderAction.Global(GestureAction.OPEN_DRAWER), decoded.folders.single().swipeUpAction)
        assertEquals(FolderAction.None, decoded.folders.single().swipeDownAction)
        assertEquals(FolderAction.None, decoded.folders.single().tapAction)
        val originalFolder = db.folderDao().getAll().single { it.id == folderId }
        db.folderDao().update(originalFolder.copy(
            tapAction = protectedAction(FolderAction.App(AppKey("private.work", "private.work.Main", 10))),
        ))
        val workTapJson = repo.exportLayout().toJson()
        assertFalse(workTapJson.contains("private.work"))
        assertEquals(FolderAction.None, LayoutSnapshot.fromJson(workTapJson).folders.single().tapAction)
        repo.applyRestore(decoded)
        val restored = db.folderDao().getAll().single()
        assertTrue(restored.swipeToOpen)
        assertEquals(decoded.folders.single().swipeUpAction, folderActionFromStorage(restored.swipeUpAction))
        assertEquals(decoded.folders.single().tapAction, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
        assertEquals(1, db.workspaceItemDao().getAll().count { it.folderId == restored.id })
    }

    @Test
    fun folderShortcutTargetsStayPrivateInPortableLayouts() = runBlocking {
        val personal = FolderAction.App(AppKey("personal.publisher", "personal.publisher.Main", 0, shortcutId = "personal-id"))
        val work = FolderAction.App(AppKey("secret.work.publisher", "secret.work.publisher.Main", 10, shortcutId = "secret-work-id"))
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Tools", cellIndex = 9, pageId = 1, swipeToOpen = true,
            swipeUpAction = protectedAction(personal),
            swipeDownAction = protectedAction(work),
            tapAction = protectedAction(personal),
        ))
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "qa.member", className = "qa.member.Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId,
        ))

        val json = repo.exportLayout().toJson()
        assertFalse(json.contains("personal.publisher"))
        assertFalse(json.contains("personal-id"))
        assertFalse(json.contains("secret.work.publisher"))
        assertFalse(json.contains("secret-work-id"))
        val decoded = LayoutSnapshot.fromJson(json)
        assertFalse(decoded.packages().contains("personal.publisher"))
        assertFalse(decoded.packages().contains("secret.work.publisher"))
        assertEquals(FolderAction.None, decoded.folders.single().swipeUpAction)
        assertEquals(FolderAction.None, decoded.folders.single().swipeDownAction)
        assertEquals(FolderAction.None, decoded.folders.single().tapAction)
        repo.applyRestore(decoded)
        val restored = db.folderDao().getAll().single()
        assertEquals(FolderAction.None, folderActionFromStorage(restored.swipeUpAction))
        assertEquals(FolderAction.None, folderActionFromStorage(restored.swipeDownAction))
        assertEquals(FolderAction.None, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
        assertTrue(repo.shortcutIds("personal.publisher", 0).isEmpty())
    }

    @Test
    fun legacyFolderShortcutIsQuarantinedAcrossUndoUntilReconfigured() = runBlocking {
        val action = FolderAction.App(AppKey("old.publisher", "old.publisher.Main", 0, shortcutId = "old-id"))
        val incoming = snapshot(dock = emptyList(), folders = listOf(FolderSnapshot("Old", 0, 9, swipeToOpen = true, swipeUpAction = action, swipeDownAction = action)), pins = listOf(PinSnapshot("member", "Main", 0, 0, 0, null, null, null)))
        repo.applyRestore(LayoutSnapshot.fromJson(incoming.toJson()))
        val row = db.folderDao().getAll().single()
        val token = requireNotNull(row.swipeUpAction)
        assertTrue(token.startsWith(GestureTargetStore.TOKEN_PREFIX))
        assertEquals("legacy_quarantined", org.json.JSONObject(requireNotNull(targetStore.resolve(token))).getString("kind"))
        assertEquals(FolderAction.None, repo.savedLayout.first().folders.single().swipeUpAction)
        assertTrue(repo.hasUnresolvedLegacyGestureTargets())
        assertTrue(repo.shortcutIds("old.publisher", 0).isEmpty())
        val removed = requireNotNull(repo.unpinFolder(repo.savedLayout.first().folders.single()))
        assertTrue(repo.hasUnresolvedLegacyGestureTargets())
        assertEquals(FolderRestoreResult.RESTORED, repo.restoreFolder(removed))
        val newer = requireNotNull(repo.unpinFolder(repo.savedLayout.first().folders.single()))
        repo.finishFolderUndo(removed)
        assertTrue(repo.hasUnresolvedLegacyGestureTargets())
        assertEquals(FolderRestoreResult.UNAVAILABLE, repo.restoreFolder(removed))
        assertEquals(FolderRestoreResult.RESTORED, repo.restoreFolder(newer))
        var restored = repo.savedLayout.first().folders.single()
        val access = FolderRenameAccess().apply { allowed.set(true) }
        assertFalse(repo.editFolder(restored, restored.title, true, FolderAction.Global(GestureAction.OPEN_DRAWER), restored.swipeDownAction, restored.tapAction, access, 0) { true })
        val captured = requireNotNull(repo.unresolvedFolderGestures(restored.id))
        assertTrue(captured.up); assertTrue(captured.down); assertFalse(captured.tap)
        assertFalse(captured.fingerprint.contains("old.publisher"))
        assertTrue(repo.editFolder(restored, "Renamed", true, restored.swipeUpAction, restored.swipeDownAction, restored.tapAction, access, 0, expectedGestures = captured) { true })
        assertEquals(token, requireNotNull(db.folderDao().getById(restored.id)).swipeUpAction)
        restored = repo.savedLayout.first().folders.single()
        val secrets = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(secretName, Context.MODE_PRIVATE)
        secrets.edit().putString(token, "{\"kind\":\"legacy_quarantined\",\"payload\":\"changed\"}").commit()
        assertFalse(repo.editFolder(restored, restored.title, true, FolderAction.None, FolderAction.None, restored.tapAction, access, 0, expectedGestures = captured, clearUnresolvedUp = true) { true })
        val fresh = requireNotNull(repo.unresolvedFolderGestures(restored.id))
        assertFalse(captured.fingerprint == fresh.fingerprint)
        assertTrue(repo.editFolder(restored, restored.title, true, FolderAction.None, FolderAction.None, restored.tapAction, access, 0, expectedGestures = fresh, clearUnresolvedUp = true, beforeSave = { assertTrue(repo.hasUnresolvedLegacyGestureTargets()); true }) { true })
        assertTrue(repo.hasUnresolvedLegacyGestureTargets())
        restored = repo.savedLayout.first().folders.single()
        val partial = requireNotNull(repo.unresolvedFolderGestures(restored.id))
        assertFalse(partial.up); assertTrue(partial.down)
        assertTrue(repo.editFolder(restored, restored.title, true, FolderAction.None, FolderAction.Global(GestureAction.OPEN_DRAWER), restored.tapAction, access, 0, expectedGestures = partial) { true })
        assertFalse(repo.hasUnresolvedLegacyGestureTargets())
        assertFalse(repo.exportLayout().toJson().contains("old.publisher"))
    }

    @Test
    fun legacyGestureRestoreWithoutProtectedStoreRollsBackAllRows() = runBlocking {
        assertTrue(repo.insertWorkspaceAt(app("existing"), 1))
        val items = db.workspaceItemDao().getAll()
        val folders = db.folderDao().getAll()
        val pages = db.workspacePageDao().getAll()
        val grid = db.workspaceGridDao().get()
        val state = db.workspaceStateDao().get()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val otherName = "missing-target-store-${java.util.UUID.randomUUID()}"
        val other = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(otherName, Context.MODE_PRIVATE))
        val incoming = snapshot(dock = emptyList(), folders = listOf(FolderSnapshot("Old", 0, 9, tapAction = FolderAction.App(AppKey("old.app", "Main")))), pins = emptyList())
        try {
            try { other.applyRestore(incoming); throw AssertionError("Restore must reject an unprotected target") } catch (_: LayoutSnapshotException) { }
            assertEquals(items, db.workspaceItemDao().getAll())
            assertEquals(folders, db.folderDao().getAll())
            assertEquals(pages, db.workspacePageDao().getAll())
            assertEquals(grid, db.workspaceGridDao().get())
            assertEquals(state, db.workspaceStateDao().get())
        } finally {
            context.deleteSharedPreferences(otherName)
        }
    }

    @Test
    fun shortcutWithoutAssociatedActivitySurvivesBackup() {
        val action = FolderAction.App(AppKey("qa.publisher", "", 0, shortcutId = "without-activity"))
        val json = snapshot(
            dock = emptyList(), pins = emptyList(),
            folders = listOf(FolderSnapshot("Tools", 0, 9, tapAction = action)),
        ).toJson()
        assertEquals(action, LayoutSnapshot.fromJson(json).folders.single().tapAction)
    }

    @Test
    fun shortcutFolderActionRejectsMalformedOrCrossProfileBackup() {
        val action = FolderAction.App(AppKey("personal.publisher", "personal.publisher.Main", 0, shortcutId = "personal-id"))
        val json = snapshot(
            dock = emptyList(), pins = emptyList(),
            folders = listOf(FolderSnapshot("Tools", 0, 9, tapAction = action)),
        ).toJson()
        fun rejected(value: String) {
            try {
                LayoutSnapshot.fromJson(value)
                throw AssertionError("Invalid shortcut folder action was accepted")
            } catch (_: LayoutSnapshotException) {
            }
        }
        rejected(json.replace("\"id\":\"personal-id\"", "\"id\":\"\""))
        rejected(json.replace(",\"id\":\"personal-id\"", ""))
        rejected(json.replace("\"id\":\"personal-id\"", "\"id\":\"personal-id\",\"extra\":1"))
        rejected(json.replace("\"user\":0", "\"user\":10"))
    }

    @Test
    fun removingPublisherClearsOnlyTheMatchingProfileShortcutBindings() = runBlocking {
        val personal = FolderAction.App(AppKey("same.publisher", "same.publisher.Main", 0, shortcutId = "same"))
        val work = FolderAction.App(AppKey("same.publisher", "same.publisher.Main", 10, shortcutId = "same"))
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Tools", cellIndex = 9, pageId = 1,
            swipeUpAction = protectedAction(personal),
            swipeDownAction = protectedAction(work),
            tapAction = protectedAction(personal),
        ))
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "qa.member", className = "qa.member.Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId,
        ))
        assertTrue(repo.removeAllForPackage("same.publisher", 10))
        val afterWork = requireNotNull(db.folderDao().getById(folderId))
        assertEquals(personal, folderActionFromStorage(targetStore.resolve(requireNotNull(afterWork.swipeUpAction))))
        assertEquals(FolderAction.None, folderActionFromStorage(afterWork.swipeDownAction))
        assertEquals(personal, folderActionFromStorage(targetStore.resolve(requireNotNull(afterWork.tapAction))))
        assertEquals(setOf("same"), repo.shortcutIds("same.publisher", 0))
        assertTrue(repo.removeAllForPackage("same.publisher", 0))
        val afterPersonal = requireNotNull(db.folderDao().getById(folderId))
        assertEquals(FolderAction.None, folderActionFromStorage(afterPersonal.swipeUpAction))
        assertEquals(FolderAction.None, folderActionFromStorage(afterPersonal.tapAction, FolderAction.FirstItem))
    }

    @Test
    fun feedFolderActionSurvivesLayoutBackupAndRestore() = runBlocking {
        val action = FolderAction.Global(GestureAction.OPEN_FEED)
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Feed", cellIndex = 9, pageId = 1, swipeToOpen = true,
            swipeUpAction = action.toFolderActionStorage(),
            swipeDownAction = action.toFolderActionStorage(),
            tapAction = action.toFolderActionStorage(),
        ))
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "member", className = "member.Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId, pageId = null,
        ))
        val json = repo.exportLayout().toJson()
        assertTrue(json.contains("\"action\":\"feed\""))
        val decoded = LayoutSnapshot.fromJson(json)
        val exported = decoded.folders.single()
        assertEquals(action, exported.swipeUpAction)
        assertEquals(action, exported.swipeDownAction)
        assertEquals(action, exported.tapAction)
        repo.applyRestore(decoded)
        val restored = db.folderDao().getAll().single()
        assertEquals(action, folderActionFromStorage(restored.swipeUpAction))
        assertEquals(action, folderActionFromStorage(restored.swipeDownAction))
        assertEquals(action, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
    }

    @Test
    fun desktopPreviewsFolderActionSurvivesLayoutBackupAndRestore() = runBlocking {
        val action = FolderAction.Global(GestureAction.DESKTOP_PREVIEWS)
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Desktop previews", cellIndex = 9, pageId = 1, swipeToOpen = true,
            swipeUpAction = action.toFolderActionStorage(),
            swipeDownAction = action.toFolderActionStorage(),
            tapAction = action.toFolderActionStorage(),
        ))
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "member", className = "member.Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId, pageId = null,
        ))
        val json = repo.exportLayout().toJson()
        assertTrue(json.contains("\"action\":\"desktop_previews\""))
        val decoded = LayoutSnapshot.fromJson(json)
        val exported = decoded.folders.single()
        assertEquals(action, exported.swipeUpAction)
        assertEquals(action, exported.swipeDownAction)
        assertEquals(action, exported.tapAction)
        repo.applyRestore(decoded)
        val restored = db.folderDao().getAll().single()
        assertEquals(action, folderActionFromStorage(restored.swipeUpAction))
        assertEquals(action, folderActionFromStorage(restored.swipeDownAction))
        assertEquals(action, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
    }

    @Test
    fun notificationBarFolderActionSurvivesLayoutBackupAndRestore() = runBlocking {
        val action = FolderAction.Global(GestureAction.TOGGLE_NOTIFICATION_BAR)
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Notification bar", cellIndex = 9, pageId = 1, swipeToOpen = true,
            swipeUpAction = action.toFolderActionStorage(),
            swipeDownAction = action.toFolderActionStorage(),
            tapAction = action.toFolderActionStorage(),
        ))
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "member", className = "member.Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId, pageId = null,
        ))

        val json = repo.exportLayout().toJson()
        assertTrue(json.contains("\"action\":\"toggle_notification_bar\""))
        val decoded = LayoutSnapshot.fromJson(json)
        val exported = decoded.folders.single()
        assertEquals(action, exported.swipeUpAction)
        assertEquals(action, exported.swipeDownAction)
        assertEquals(action, exported.tapAction)

        repo.applyRestore(decoded)
        val restored = db.folderDao().getAll().single()
        assertEquals(action, folderActionFromStorage(restored.swipeUpAction))
        assertEquals(action, folderActionFromStorage(restored.swipeDownAction))
        assertEquals(action, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
    }

    @Test
    fun defaultPageAndAssistantFolderActionsSurviveLayoutBackupAndRestore() = runBlocking {
        val action = FolderAction.Global(GestureAction.DEFAULT_PAGE)
        val assistant = FolderAction.Global(GestureAction.OPEN_ASSISTANT)
        val dock = FolderAction.Global(GestureAction.TOGGLE_DOCK)
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Default page", cellIndex = 9, pageId = 1, swipeToOpen = true,
            swipeUpAction = action.toFolderActionStorage(),
            swipeDownAction = assistant.toFolderActionStorage(),
            tapAction = dock.toFolderActionStorage(),
        ))
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "member", className = "member.Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId, pageId = null,
        ))

        val json = repo.exportLayout().toJson()
        assertTrue(json.contains("\"action\":\"assistant\""))
        assertTrue(json.contains("\"action\":\"toggle_dock\""))
        val decoded = LayoutSnapshot.fromJson(json)
        val exported = decoded.folders.single()
        assertEquals(action, exported.swipeUpAction)
        assertEquals(assistant, exported.swipeDownAction)
        assertEquals(dock, exported.tapAction)

        repo.applyRestore(decoded)
        val restored = db.folderDao().getAll().single()
        assertEquals(action, folderActionFromStorage(restored.swipeUpAction))
        assertEquals(assistant, folderActionFromStorage(restored.swipeDownAction))
        assertEquals(dock, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
    }

    @Test
    fun snapshotRejectsCrossProfileAndUnknownFolderActions() {
        val folder = FolderSnapshot("Tools", 0, 9, tapAction = FolderAction.App(AppKey("work", "Main", 10)))
        try {
            snapshot(folders = listOf(folder), pins = emptyList()).toJson()
            throw AssertionError("Work target was exported")
        } catch (_: LayoutSnapshotException) {
        }
        val valid = snapshot(folders = listOf(folder.copy(tapAction = FolderAction.Global(GestureAction.OPEN_SEARCH))), pins = emptyList()).toJson()
        try {
            LayoutSnapshot.fromJson(valid.replace("\"search\"", "\"unsupported\""))
            throw AssertionError("Unsupported action was accepted")
        } catch (_: LayoutSnapshotException) {
        }
    }

    @Test
    fun restoreSelectsTheNewFirstPageInsteadOfDeletedPages() = runBlocking {
        val secondPageId = db.workspacePageDao().insert(dev.vladon.vesna.launcher.data.WorkspacePageEntity(rank = 1))
        repo.setMainPage(secondPageId)
        repo.selectPage(secondPageId)

        repo.applyRestore(snapshot())

        val restoredPage = db.workspacePageDao().getAll().single()
        assertEquals(restoredPage.id, repo.mainPageId())
        assertEquals(restoredPage.id, repo.savedActivePageId())
    }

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
        assertEquals(snapshot, LayoutSnapshot.fromJson(snapshot.toJson()))
    }

    @Test
    fun legacyShortcutMarkerSurvivesExportRestore() = runBlocking {
        val id = java.util.UUID.randomUUID().toString()
        val pin = PinSnapshot("qa.app", "qa.app.Main", 0, 2, null, null, null, null, legacyId = id)
        val json = snapshot(pins = listOf(pin)).toJson()
        assertFalse(json.contains("legacyIntentUri"))
        assertFalse(json.contains("legacyIcon"))
        val decoded = LayoutSnapshot.fromJson(json)
        assertEquals(pin, decoded.pins.single())
        repo.applyRestore(decoded)
        assertEquals(id, repo.exportLayout().pins.single().legacyId)
        assertTrue(db.workspaceItemDao().getAll().single { it.legacyId == id }.legacyRecreate)
        val exportedJson = repo.exportLayout().toJson()
        assertFalse(exportedJson.contains("legacyIntentUri"))
        assertFalse(exportedJson.contains("legacyIcon"))
    }

    @Test
    fun liveLegacyExportOmitsLabelsAndPayloads() = runBlocking {
        val id = java.util.UUID.randomUUID().toString()
        val customLabel = "private-custom-label-qa"
        val shortcutLabel = "private-shortcut-label-qa"
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "qa.app", className = "qa.app.Main", container = "WORKSPACE",
            cellIndex = 2, pageId = db.workspacePageDao().getAll().first().id,
            legacyId = id, customLabel = customLabel, shortcutLabel = shortcutLabel,
        ))

        val json = repo.exportLayout().toJson()
        assertEquals(id, LayoutSnapshot.fromJson(json).pins.single().legacyId)
        assertTrue(json.contains("\"legacyId\":\"$id\""))
        assertFalse(json.contains(customLabel))
        assertFalse(json.contains(shortcutLabel))
        for (key in listOf("legacyIntentUri", "legacyIcon", "intentUri", "icon")) {
            assertFalse("Portable export contains $key", json.contains("\"$key\""))
        }
    }

    @Test(expected = LayoutSnapshotException::class)
    fun noncanonicalLegacyIdIsRejected() {
        snapshot(pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 2, null, null, null, null, legacyId = "one"))).toJson()
    }

    @Test
    fun legacyPayloadFieldsAreRejectedBeforeRestore() {
        val id = java.util.UUID.randomUUID().toString()
        val json = snapshot(pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 2, null, null, null, null, legacyId = id))).toJson()
        for (field in listOf("legacyIntentUri", "legacyIcon")) {
            val injected = json.replace("\"legacyId\":\"$id\"", "\"legacyId\":\"$id\",\"$field\":\"payload\"")
            assertTrue(injected != json)
            try {
                LayoutSnapshot.fromJson(injected)
                throw AssertionError("Legacy payload field $field must be rejected")
            } catch (_: LayoutSnapshotException) { }
        }
    }

    @Test
    fun restoreDoesNotTrustMatchingLocalLegacyShortcut() = runBlocking {
        val id = java.util.UUID.randomUUID().toString()
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "qa.app", className = "qa.app.Main", container = "WORKSPACE",
            cellIndex = 2, pageId = db.workspacePageDao().getAll().first().id,
            legacyId = id,
        ))
        val incoming = snapshot(pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 2, null, null, null, null, legacyId = id)))
        repo.applyRestore(LayoutSnapshot.fromJson(incoming.toJson()))
        val restored = db.workspaceItemDao().getAll().single { it.legacyId == id }
        assertEquals(id, restored.legacyId)
        assertTrue(restored.legacyRecreate)
    }

    @Test
    fun legacyDenseSnapshotsRestoreUsingDestinationWidth() = runBlocking {
        repo.setDockGeometry(capacity = 4, pageCount = 2)
        val legacy = LayoutSnapshot(
            4, 5, true, listOf(0),
            List(6) { DockPinSnapshot("legacy$it", "Main", null, null, null) },
            emptyList(), emptyList(),
        )
        repo.applyRestore(LayoutSnapshot.fromJson(legacy.toJson()))

        val exported = repo.exportLayout()
        assertEquals(listOf(0, 1, 2, 3, 8, 9), exported.dock.map { it.slot })
        assertEquals(4, exported.dockCapacity)
        assertEquals(2, exported.dockPageCount)
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsUnknownVersion() {
        LayoutSnapshot.fromJson(snapshot().toJson().replace("\"version\":4", "\"version\":99"))
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsCellOutsideGrid() {
        LayoutSnapshot.fromJson(snapshot(pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 999, null, null, null, null))).toJson())
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsUnknownPageReference() {
        LayoutSnapshot.fromJson(snapshot(pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 5, 0, null, null, null, null))).toJson())
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsUnknownFolderReference() {
        LayoutSnapshot.fromJson(
            snapshot(
                pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 0, 3, null, null, null)),
            ).toJson(),
        )
    }

    @Test(expected = LayoutSnapshotException::class)
    fun codecRejectsTwoPinsOnOneCell() {
        LayoutSnapshot.fromJson(
            snapshot(
                pins = listOf(
                    PinSnapshot("qa.a", "qa.a.Main", 0, 4, null, null, null, null),
                    PinSnapshot("qa.b", "qa.b.Main", 0, 4, null, null, null, null),
                ),
            ).toJson(),
        )
    }

    @Test
    fun v1Compatibility() {
        val json = """{"version":1,"columns":4,"rows":5,"seeded":true,"pages":[0],"dock":[{"package":"dock","class":"dock.Main","shortcutId":"id","customLabel":"label"}],"folders":[{"title":"Tools","page":0,"cell":3}],"pins":[{"package":"member","class":"member.Main","page":0,"cell":0,"folder":0,"shortcutLabel":"shortcut"}]}"""
        val decoded = LayoutSnapshot.fromJson(json)
        assertEquals(false, decoded.subgrid)
        assertEquals(DockPinSnapshot("dock", "dock.Main", "id", "label", null), decoded.dock.single())
        assertEquals("shortcut", decoded.pins.single().shortcutLabel)
        assertEquals(decoded, LayoutSnapshot.fromJson(decoded.toJson()))
    }

    @Test
    fun v2Compatibility() {
        val json = """{"version":2,"columns":4,"rows":5,"seeded":true,"pages":[0],"dock":[{"type":"app","package":"dock","class":"dock.Main"}],"folders":[{"title":"Tools","page":0,"cell":6}],"pins":[{"package":"app","class":"app.Main","page":0,"cell":4}]}"""
        val decoded = LayoutSnapshot.fromJson(json)
        assertEquals(false, decoded.subgrid)
        assertEquals(null, decoded.pins.single().exactX)
        assertEquals(null, decoded.pins.single().exactY)
        assertEquals(null, decoded.folders.single().exactX)
        assertEquals(null, decoded.folders.single().exactY)
        val encoded = decoded.toJson()
        assertTrue(encoded.contains("\"version\":3"))
        assertEquals(decoded, LayoutSnapshot.fromJson(encoded))
    }

    @Test
    fun v3FractionalSnapshotRoundTripAndRestore() = runBlocking {
        val expectedExport = snapshot(
            folders = listOf(FolderSnapshot("Tools", 0, 6, exactX = 2f, exactY = 1.5f)),
            pins = listOf(PinSnapshot("qa.app", "qa.app.Main", 0, 4, null, null, null, null, exactX = 0f, exactY = 1.5f)),
        ).copy(subgrid = true)
        val original = expectedExport.copy(
            dock = expectedExport.dock.map { entry ->
                when (entry) {
                    is DockPinSnapshot -> entry.copy(slot = null)
                    is DockFolderSnapshot -> entry.copy(slot = null)
                }
            },
            dockCapacity = null,
            dockPageCount = null,
        )
        val json = original.toJson()
        assertTrue(json.contains("\"version\":3"))
        val decoded = LayoutSnapshot.fromJson(json)
        assertEquals(original, decoded)
        repo.applyRestore(decoded)
        assertEquals(true, db.workspaceGridDao().get()?.subgrid)
        assertEquals(expectedExport.copy(drawerOverrides = emptyList()), repo.exportLayout())
    }

    @Test
    fun invalidFractionalCoordinatesDoNotChangeLayout() = runBlocking {
        assertTrue(repo.addToWorkspace(app("qa.old")))
        val before = repo.exportLayout()
        fun pin(cell: Int, x: Float?, y: Float?) =
            PinSnapshot("qa.app", "qa.app.Main", 0, cell, null, null, null, null, exactX = x, exactY = y)
        val invalidSnapshots = listOf(
            snapshot(
                folders = listOf(FolderSnapshot("Tools", 0, 5, exactX = 1f, exactY = 1.5f)),
                pins = listOf(pin(4, 0.5f, 1.5f)),
            ),
            snapshot(pins = listOf(pin(4, 0f, null))),
            snapshot(pins = listOf(pin(4, Float.NaN, 1.5f))),
            snapshot(pins = listOf(pin(4, 0f, Float.POSITIVE_INFINITY))),
            snapshot(pins = listOf(pin(7, 3.5f, 1.5f))),
            snapshot(pins = listOf(pin(4, 1f, 1.5f))),
        )
        for (invalid in invalidSnapshots) {
            try {
                invalid.validateCollisions()
                throw AssertionError("Invalid fractional coordinates must be rejected")
            } catch (_: LayoutSnapshotException) {
                assertEquals(before, repo.exportLayout())
            }
        }
    }

    @Test
    fun fractionalPageMovesKeepCoordinatesAndOtherProfiles() = runBlocking {
        val incoming = snapshot(
            folders = listOf(FolderSnapshot("Tools", 0, 6, 2f, 1.5f)),
            pins = listOf(PinSnapshot("personal", "personal.Main", 0, 4, null, null, null, null, 0f, 1.5f)),
        )
        repo.applyRestore(incoming)
        val firstPage = db.workspacePageDao().getAll().single().id
        val pin = db.workspaceItemDao().getAll().single { it.packageName == "personal" }
        val storedFolder = db.folderDao().getAll().single()
        val workId = db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "work", className = "work.Main", container = "WORKSPACE",
            cellIndex = 3, userSerial = 10, pageId = firstPage,
        ))
        val work = db.workspaceItemDao().getAll().single { it.id == workId }
        val secondPage = requireNotNull(repo.createPage())
        assertEquals(PageMoveResult.MOVED, repo.movePinToPage(pin.id, 4, firstPage, secondPage))
        val folder = Folder(storedFolder.id, storedFolder.title, storedFolder.cellIndex,
            storedFolder.pageId, Container.WORKSPACE, storedFolder.exactX, storedFolder.exactY)
        assertEquals(PageMoveResult.MOVED, repo.moveFolderToPage(folder, secondPage))
        assertTrue(repo.editWorkspacePin(pin.id, 4, secondPage, AppKey("personal", "personal.Main"), null, null, true, "Renamed", null, null))
        assertTrue(repo.renameFolder(folder.id, "Renamed folder"))
        val moved = db.workspaceItemDao().getAll().single { it.id == pin.id }
        val movedFolder = requireNotNull(db.folderDao().getById(folder.id))
        assertEquals(secondPage, moved.pageId)
        assertEquals(0f, moved.exactX)
        assertEquals(1.5f, moved.exactY)
        assertEquals(secondPage, movedFolder.pageId)
        assertEquals(2f, movedFolder.exactX)
        assertEquals(1.5f, movedFolder.exactY)
        assertEquals(work, db.workspaceItemDao().getAll().single { it.id == workId })
        val exported = repo.exportLayout()
        assertEquals(listOf("personal"), exported.pins.map { it.packageName })
        assertEquals("Renamed", exported.pins.single().customLabel)
        assertEquals(1.5f, exported.pins.single().exactY)
        assertEquals("Renamed folder", exported.folders.single().title)
        assertEquals(1.5f, exported.folders.single().exactY)
    }

    @Test
    fun halfCellAppInsertionMovesAnExistingPinWithoutLosingItsProfile() = runBlocking {
        val workId = db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "work", className = "work.Main", container = "WORKSPACE",
            cellIndex = 2, userSerial = 10, pageId = DEFAULT_WORKSPACE_PAGE_ID,
        ))
        assertTrue(repo.insertWorkspaceAtPosition(app("camera"), DEFAULT_WORKSPACE_PAGE_ID, 1.5f, 0f))
        val items = db.workspaceItemDao().getAll()
        val work = items.single { it.id == workId }
        assertEquals(10L, work.userSerial)
        assertEquals(2.5f, work.exactX)
        assertEquals(0f, work.exactY)
        val camera = items.single { it.packageName == "camera" }
        assertEquals(1.5f, camera.exactX)
        assertEquals(0f, camera.exactY)
    }

    @Test
    fun fractionalPinMoveRejectsStaleSourceAndPushesNeighbor() = runBlocking {
        assertTrue(repo.insertWorkspaceAt(app("camera"), 0))
        assertTrue(repo.insertWorkspaceAt(app("photos"), 2))
        val camera = db.workspaceItemDao().getAll().single { it.packageName == "camera" }
        val page = DEFAULT_WORKSPACE_PAGE_ID
        assertTrue(repo.moveWorkspacePinToPosition(camera.id, page, 0, null, null, page, 0.5f, 0f))
        assertFalse(repo.moveWorkspacePinToPosition(camera.id, page, 0, null, null, page, 1f, 0f))
        assertTrue(repo.moveWorkspacePinToPosition(camera.id, page, 0, 0.5f, 0f, page, 1.5f, 0f))
        val rows = db.workspaceItemDao().getAll()
        assertEquals(1.5f, rows.single { it.id == camera.id }.exactX)
        assertEquals(2.5f, rows.single { it.packageName == "photos" }.exactX)
        assertFalse(repo.moveWorkspacePinToPosition(camera.id, page, 1, 1.5f, 0f, page, Float.NaN, 0f))
        assertEquals(rows, db.workspaceItemDao().getAll())
    }

    @Test
    fun failedSubgridInsertionRollsBackDisplacements() = runBlocking {
        assertTrue(repo.insertWorkspaceAt(app("photos"), 2))
        val before = db.workspaceItemDao().getAll()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_camera BEFORE INSERT ON workspace_items " +
                "WHEN NEW.packageName = 'camera' BEGIN SELECT RAISE(ABORT, 'test'); END",
        )
        try {
            repo.insertWorkspaceAtPosition(app("camera"), DEFAULT_WORKSPACE_PAGE_ID, 1.5f, 0f)
            throw AssertionError("Expected insert failure")
        } catch (_: android.database.sqlite.SQLiteConstraintException) {
            assertEquals(before, db.workspaceItemDao().getAll())
        }
    }

    @Test
    fun restoreRejectsPlacementsOverProtectedWorkItems() = runBlocking {
        val dao = db.workspaceItemDao()
        val folders = db.folderDao()
        dao.insert(WorkspaceItemEntity(
            packageName = "work.dock", className = "Main", container = "DOCK",
            cellIndex = 0, userSerial = 10, pageId = null,
        ))
        val folderId = folders.insert(FolderEntity(title = "Mixed", cellIndex = 6, pageId = DEFAULT_WORKSPACE_PAGE_ID))
        dao.insert(WorkspaceItemEntity(
            packageName = "work.member", className = "Main", container = "WORKSPACE",
            cellIndex = 0, userSerial = 10, folderId = folderId, pageId = null,
        ))
        dao.insert(WorkspaceItemEntity(
            packageName = "personal.member", className = "Main", container = "WORKSPACE",
            cellIndex = 1, userSerial = 0, folderId = folderId, pageId = null,
        ))
        val items = dao.getAll()
        val folderRows = folders.getAll()
        val pages = db.workspacePageDao().getAll()
        val state = db.workspaceStateDao().get()
        val grid = db.workspaceGridDao().get()
        val conflicts = listOf(
            snapshot(dock = listOf(DockPinSnapshot("personal", "Main", null, null, null)), pins = emptyList()),
            snapshot(dock = emptyList(), pins = listOf(PinSnapshot("personal", "Main", 0, 6, null, null, null, null))),
        )
        for (incoming in conflicts) {
            try {
                repo.restorePreview(incoming) { true }
                throw AssertionError("Expected preview to reject protected placement")
            } catch (_: LayoutSnapshotException) { }
            try {
                repo.applyRestore(incoming)
                throw AssertionError("Expected restore to reject protected placement")
            } catch (_: LayoutSnapshotException) { }
            assertEquals(items, dao.getAll())
            assertEquals(folderRows, folders.getAll())
            assertEquals(pages, db.workspacePageDao().getAll())
            assertEquals(state, db.workspaceStateDao().get())
            assertEquals(grid, db.workspaceGridDao().get())
        }
    }

    @Test
    fun impossibleWorkPreservingRestoreLeavesAllStateUntouched() = runBlocking {
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(
            packageName = "work", className = "Main", container = "WORKSPACE",
            cellIndex = 0, userSerial = 10, pageId = DEFAULT_WORKSPACE_PAGE_ID,
        ))
        assertTrue(repo.insertWorkspaceAt(app("old.personal"), 1))
        val beforeItems = dao.getAll()
        val beforeFolders = db.folderDao().getAll()
        val beforePages = db.workspacePageDao().getAll()
        val beforeGrid = db.workspaceGridDao().get()
        val crowded = snapshot(
            columns = 2, rows = 2, pages = (0 until MAX_WORKSPACE_PAGES).toList(),
            pins = List(MAX_WORKSPACE_PAGES * 4) { index ->
                PinSnapshot("incoming$index", "Main", index / 4, index % 4, null, null, null, null)
            },
        )
        try {
            repo.applyRestore(crowded)
            throw AssertionError("Expected restore to reject an overfull workspace")
        } catch (_: LayoutSnapshotException) {
            assertEquals(beforeItems, dao.getAll())
            assertEquals(beforeFolders, db.folderDao().getAll())
            assertEquals(beforePages, db.workspacePageDao().getAll())
            assertEquals(beforeGrid, db.workspaceGridDao().get())
        }
    }

    @Test
    fun workPreservingRestoreRollsBackIfAtomicSeedWriteFails() = runBlocking {
        val dao = db.workspaceItemDao()
        val folderId = db.folderDao().insert(FolderEntity(title = "Mixed", cellIndex = 2))
        dao.insert(WorkspaceItemEntity(
            packageName = "work.member", className = "Main", container = "WORKSPACE",
            cellIndex = 0, userSerial = 10, folderId = folderId, pageId = null,
        ))
        dao.insert(WorkspaceItemEntity(
            packageName = "old.personal", className = "Main", container = "WORKSPACE",
            cellIndex = 1, userSerial = 0, folderId = folderId, pageId = null,
        ))
        db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
        val secondPageId = db.workspacePageDao().insert(dev.vladon.vesna.launcher.data.WorkspacePageEntity(rank = 1))
        repo.setMainPage(secondPageId)
        repo.selectPage(secondPageId)
        val beforeState = db.workspaceStateDao().get()
        val beforeGrid = db.workspaceGridDao().get()
        val beforeItems = dao.getAll()
        val beforeFolders = db.folderDao().getAll()
        val beforePages = db.workspacePageDao().getAll()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_restore BEFORE INSERT ON workspace_state BEGIN SELECT RAISE(ABORT, 'test'); END",
        )
        try {
            repo.applyRestore(snapshot(pins = listOf(
                PinSnapshot("incoming", "Main", 0, 3, null, null, null, null),
            )))
            throw AssertionError("Expected restore seed-state write failure")
        } catch (_: android.database.sqlite.SQLiteConstraintException) {
            assertEquals(secondPageId, repo.mainPageId())
            assertEquals(secondPageId, repo.savedActivePageId())
            assertEquals(beforeState, db.workspaceStateDao().get())
            assertEquals(beforeGrid, db.workspaceGridDao().get())
            assertEquals(beforeItems, dao.getAll())
            assertEquals(beforeFolders, db.folderDao().getAll())
            assertEquals(beforePages, db.workspacePageDao().getAll())
        }
    }

    @Test
    fun staleSubgridPreviewRejectsNewHiddenPinsAndWidgets() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        assertTrue(repo.insertWorkspaceAt(app("photos"), 2))
        val photo = db.workspaceItemDao().getAll().single()
        val first = requireNotNull(repo.previewSubgridPlacement(page, 1.5f, 0f))
        assertEquals(listOf(SubgridPreviewMove(photo.id, false, 2, 2, 2.5f, 0f)), first.moves)
        assertTrue(repo.insertWorkspaceAt(app("hidden"), 8))
        val afterHidden = db.workspaceItemDao().getAll()
        assertFalse(repo.insertWorkspaceAtPosition(app("camera"), page, 1.5f, 0f, first.token))
        assertEquals(afterHidden, db.workspaceItemDao().getAll())
        val second = requireNotNull(repo.previewSubgridPlacement(page, 1.5f, 0f))
        assertTrue(repo.commitWidget(dev.vladon.vesna.launcher.data.WidgetEntity(
            appWidgetId = 99, providerPackage = "provider", providerClass = "Widget",
            pageId = page, cellIndex = 19, spanX = 1, spanY = 1,
        )))
        assertFalse(repo.insertWorkspaceAtPosition(app("camera"), page, 1.5f, 0f, second.token))
        assertEquals(afterHidden, db.workspaceItemDao().getAll())
        val current = requireNotNull(repo.previewSubgridPlacement(page, 1.5f, 0f))
        assertTrue(repo.insertWorkspaceAtPosition(app("camera"), page, 1.5f, 0f, current.token))
        assertEquals(2.5f, db.workspaceItemDao().getAll().single { it.id == photo.id }.exactX)
    }

    @Test
    fun fractionalAppendPreviewMovesExactPinAndRejectsStaleSource() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        assertTrue(repo.insertWorkspaceAtPosition(app("pin"), page, 0.5f, 0.5f))
        val pin = db.workspaceItemDao().getAll().single()
        val grid = GridCanvas.DEFAULT
        assertEquals(null, repo.appendPageWithWorkspacePinAtPosition(
            pin.id, page, pin.cellIndex, null, null, page, 1.5f, 1.5f, grid,
        ))
        assertEquals(1, db.workspacePageDao().getAll().size)
        val appended = requireNotNull(repo.appendPageWithWorkspacePinAtPosition(
            pin.id, page, pin.cellIndex, 0.5f, 0.5f, page, 1.5f, 1.5f, grid,
        ))
        val moved = db.workspaceItemDao().getAll().single()
        assertEquals(appended, moved.pageId)
        assertEquals(1.5f, moved.exactX)
        assertEquals(1.5f, moved.exactY)
        assertEquals(5, moved.cellIndex)
    }

    @Test
    fun fractionalAppendPreviewSupportsDockFoldersAndMembers() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 12))
        val firstId = db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "first", className = "Main", container = "WORKSPACE", cellIndex = 0,
            folderId = folderId, pageId = null,
        ))
        val secondId = db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "second", className = "Main", container = "WORKSPACE", cellIndex = 1,
            folderId = folderId, pageId = null,
        ))
        assertTrue(repo.addToDock(app("dock")))
        val dock = db.workspaceItemDao().getAll().single { it.packageName == "dock" }
        val grid = GridCanvas.DEFAULT
        val secondPage = requireNotNull(repo.appendPageWithDockPinAtPosition(dock.id, page, 0.5f, 1.5f, grid))
        val folder = Folder(folderId, "Tools", 12)
        val thirdPage = requireNotNull(repo.appendPageWithFolderAtPosition(folder, secondPage, 1.5f, 1.5f, grid))
        val fourthPage = requireNotNull(repo.appendPageWithFolderMemberAtPosition(
            firstId, folderId, thirdPage, thirdPage, 0.5f, 0.5f, grid,
        ))
        val rows = db.workspaceItemDao().getAll()
        assertEquals(secondPage, rows.single { it.id == dock.id }.pageId)
        assertEquals(1.5f, rows.single { it.id == dock.id }.exactY)
        assertEquals(fourthPage, rows.single { it.id == firstId }.pageId)
        assertEquals(0.5f, rows.single { it.id == firstId }.exactY)
        assertEquals(thirdPage, rows.single { it.id == secondId }.pageId)
        assertEquals(1.5f, rows.single { it.id == secondId }.exactY)
        assertEquals(null, db.folderDao().getById(folderId))
    }

    @Test
    fun fractionalDockPinAndFolderMovesPreserveIdentity() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        assertTrue(repo.insertWorkspaceAt(app("photo"), 2))
        assertTrue(repo.addToDock(app("dock")))
        val dockPin = db.workspaceItemDao().getAll().single { it.packageName == "dock" }
        assertTrue(repo.moveDockPinToPosition(dockPin.id, page, 1.5f, 0f))
        var rows = db.workspaceItemDao().getAll()
        assertEquals(1.5f, rows.single { it.id == dockPin.id }.exactX)
        assertEquals(2.5f, rows.single { it.packageName == "photo" }.exactX)
        val dockFolderId = db.folderDao().insert(FolderEntity(
            title = "Dock folder", cellIndex = 0, pageId = null, container = "DOCK",
        ))
        val folder = Folder(dockFolderId, "Dock folder", 0, null, Container.DOCK)
        assertTrue(repo.moveDockFolderToPosition(folder, page, 0.5f, 2f))
        val movedFolder = requireNotNull(db.folderDao().getById(dockFolderId))
        assertEquals(page, movedFolder.pageId)
        assertEquals(0.5f, movedFolder.exactX)
        assertEquals(2f, movedFolder.exactY)
        rows = db.workspaceItemDao().getAll()
        assertEquals(dockPin.id, rows.single { it.packageName == "dock" }.id)
    }

    @Test
    fun fractionalWorkspaceToDockChecksSourceIdentityAndClearsPosition() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        assertTrue(repo.insertWorkspaceAtPosition(app("source"), page, 0.5f, 1.5f))
        val before = db.workspaceItemDao().getAll().single()
        assertEquals(DockMoveResult.SOURCE_MISSING,
            repo.moveWorkspacePinToDockAtPosition(before.id, page, before.cellIndex, null, null, 0))
        assertEquals(before, db.workspaceItemDao().getAll().single())
        assertEquals(DockMoveResult.MOVED,
            repo.moveWorkspacePinToDockAtPosition(before.id, page, before.cellIndex, 0.5f, 1.5f, 0))
        val moved = db.workspaceItemDao().getAll().single()
        assertEquals(before.id, moved.id)
        assertEquals("DOCK", moved.container)
        assertEquals(null, moved.exactX)
        assertEquals(null, moved.exactY)
    }

    @Test
    fun appendDrawerAppKeepsFractionalCoordinatesAndRejectsStalePreview() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val created = requireNotNull(repo.appendPageWithDrawerAppAtPosition(app("drawer"), page, 0.5f, 1.5f, GridCanvas.DEFAULT))
        val pin = db.workspaceItemDao().getAll().single()
        assertEquals(created, pin.pageId)
        assertEquals(0.5f, pin.exactX)
        assertEquals(1.5f, pin.exactY)
        assertEquals(null, repo.appendPageWithDrawerAppAtPosition(app("stale"), page, 1f, 1f, GridCanvas.DEFAULT))
        assertEquals(listOf(pin), db.workspaceItemDao().getAll())
        assertEquals(2, db.workspacePageDao().getAll().size)
    }

    @Test
    fun mixedDockFoldersRoundTripAndRestore() = runBlocking {
        val defaultPage = FolderAction.Global(GestureAction.DEFAULT_PAGE)
        val incoming = snapshot(
            dock = listOf(DockPinSnapshot("one", "one.Main", null, "One", null), DockFolderSnapshot(0), DockPinSnapshot("two", "two.Main", "shortcut", null, "Two"), DockFolderSnapshot(1)),
            folders = listOf(
                FolderSnapshot("Tools", -1, -1, swipeToOpen = true, swipeUpAction = defaultPage, swipeDownAction = defaultPage, tapAction = defaultPage),
                FolderSnapshot("More", -1, -1),
            ),
            pins = listOf(PinSnapshot("member", "member.Main", 0, 0, 0, "member-id", "Member", "Shortcut"), PinSnapshot("other", "other.Main", 0, 0, 1, null, null, null)),
        )
        assertEquals(incoming, LayoutSnapshot.fromJson(incoming.toJson()))
        assertEquals(listOf("member"), repo.restorePreview(incoming) { it != "member" }.unavailablePackages)
        repo.applyRestore(incoming)
        assertEquals(incoming.copy(drawerOverrides = emptyList()), repo.exportLayout())
    }

    @Test
    fun invalidDockFolderReferencesDoNotReplaceLayout() = runBlocking {
        assertTrue(repo.addToWorkspace(app("qa.old")))
        val before = repo.exportLayout()
        val bad = snapshot(dock = listOf(DockFolderSnapshot(0), DockFolderSnapshot(0)), folders = listOf(FolderSnapshot("Tools", -1, -1)), pins = emptyList())
        try {
            repo.applyRestore(bad)
            throw AssertionError("Duplicate folder must be rejected")
        } catch (_: LayoutSnapshotException) {
            assertEquals(before, repo.exportLayout())
        }
        for (invalid in listOf(
            bad.copy(dock = emptyList()),
            bad.copy(dock = List(100) { DockPinSnapshot("app$it", "app.Main", null, null, null) }, folders = emptyList()),
            bad.copy(dock = listOf(DockFolderSnapshot(1))),
            bad.copy(dock = listOf(DockFolderSnapshot(0)), pins = listOf(PinSnapshot("a", "a.Main", 0, 0, 0, null, null, null), PinSnapshot("b", "b.Main", 0, 0, 0, null, null, null))),
        )) {
            try {
                LayoutSnapshot.fromJson(invalid.toJson())
                throw AssertionError("Invalid snapshot must be rejected")
            } catch (_: LayoutSnapshotException) { }
        }
    }

    @Test
    fun restoreReplacesTheWholeLayout() = runBlocking {
        // A pre-existing layout the restore must fully replace.
        assertTrue(repo.addToWorkspace(app("qa.old")))
        assertTrue(repo.addToDock(app("qa.old.dock")))
        val before = repo.exportLayout()
        assertTrue(before.pins.isNotEmpty())

        val incoming = snapshot(pins = listOf(PinSnapshot("qa.new", "qa.new.SettingsActivity", 0, 6, null, null, null, null)))
        repo.applyRestore(incoming)

        val exported = repo.exportLayout()
        assertEquals(incoming.copy(drawerOverrides = emptyList()), exported)
        assertTrue("The previous pins are gone", exported.pins.none { it.packageName.startsWith("qa.old") })
        assertTrue("The previous dock pins are gone", exported.dock.filterIsInstance<DockPinSnapshot>().none { it.packageName.startsWith("qa.old") })
    }

    @Test
    fun exportKeepsDockOriginFolderMemberInFolder() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 3, pageId = 1))
        db.workspaceItemDao().insert(
            WorkspaceItemEntity(
                packageName = "qa.member",
                className = "qa.member.Main",
                container = "DOCK",
                cellIndex = 0,
                folderId = folderId,
                pageId = null,
            ),
        )
        val exported = repo.exportLayout()
        assertTrue(exported.dock.isEmpty())
        assertEquals("qa.member", exported.pins.single().packageName)
        assertEquals(0, exported.pins.single().folderIndex)
        repo.applyRestore(LayoutSnapshot.fromJson(exported.toJson()))
        assertEquals(exported, repo.exportLayout())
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
    fun v4RestoreUsesSourceDockGeometry() = runBlocking {
        repo.setDockGeometry(capacity = 4, pageCount = 2)
        val incoming = snapshot(
            dock = List(9) { index ->
                DockPinSnapshot("qa.over$index", "qa.over$index.Main", null, null, null, slot = index)
            },
            pins = emptyList(),
        ).copy(dockCapacity = 8, dockPageCount = 2)

        repo.restorePreview(incoming) { true }
        repo.applyRestore(incoming)

        val exported = repo.exportLayout()
        assertEquals(incoming.copy(drawerOverrides = emptyList()), exported)
        assertEquals(incoming.dockCapacity, exported.dockCapacity)
        assertEquals(incoming.dockPageCount, exported.dockPageCount)
    }

    @Test
    fun legacyRestoreRejectsInsufficientDestinationGeometry() = runBlocking {
        repo.setDockGeometry(capacity = 4, pageCount = 2)
        val incoming = LayoutSnapshot(
            4, 5, true, listOf(0),
            List(9) { DockPinSnapshot("qa.over$it", "qa.over$it.Main", null, null, null) },
            emptyList(), emptyList(),
        )
        val before = repo.exportLayout()
        try {
            repo.restorePreview(incoming) { true }
            throw AssertionError("A 9-pin legacy dock must not preview on a capacity-4 dock")
        } catch (_: LayoutSnapshotException) { }
        assertEquals(before, repo.exportLayout())
        try {
            repo.applyRestore(incoming)
            throw AssertionError("A 9-pin legacy dock must not restore on a capacity-4 dock")
        } catch (_: LayoutSnapshotException) { }
        assertEquals(before, repo.exportLayout())
    }

    @Test
    fun restoredPinsSurviveCleanupUntilTheirPackageArrives() = runBlocking {
        repo.applyRestore(
            snapshot(
                dock = listOf(DockPinSnapshot("qa.present", "qa.present.Main", null, null, null)),
                pins = listOf(PinSnapshot("qa.pending", "qa.pending.Main", 0, 3, null, null, null, null)),
            ),
        )
        val dao = db.workspaceItemDao()
        var rows = dao.getAll()
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.userSerial == 0L && it.restoredPending })

        // A queued removal and a negative installation check cannot remove protection.
        repo.removeAllForPackage("qa.pending", userSerial = 0L)
        repo.confirmInstalledPackages { _, _ -> false }
        rows = dao.getAll()
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.restoredPending })

        // Only a positive confirmation clears that package's protection.
        repo.confirmInstalledPackages { pkg, _ -> pkg == "qa.pending" }
        rows = dao.getAll()
        assertFalse(rows.single { it.packageName == "qa.pending" }.restoredPending)
        assertTrue(rows.single { it.packageName == "qa.present" }.restoredPending)
        repo.removeAllForPackage("qa.pending", userSerial = 0L)
        rows = dao.getAll()
        assertTrue(rows.none { it.packageName == "qa.pending" && it.userSerial == 0L })
        assertTrue(rows.single { it.packageName == "qa.present" }.restoredPending)
    }

    @Test
    fun restoredFolderMembersStayProtectedAndKeepFractionalFolder() = runBlocking {
        val incoming = snapshot(
            dock = listOf(DockPinSnapshot("dock", "Main", null, null, null)),
            folders = listOf(FolderSnapshot("Tools", 0, 6, 2f, 1.5f)),
            pins = listOf(
                PinSnapshot("workspace", "Main", 0, 0, null, null, null, null),
                PinSnapshot("member.a", "Main", 0, 0, 0, null, null, null),
                PinSnapshot("member.b", "Main", 0, 1, 0, null, null, null),
            ),
        )
        repo.applyRestore(incoming)
        val dao = db.workspaceItemDao()
        val initial = dao.getAll()
        val folder = db.folderDao().getAll().single()
        assertTrue(initial.all { it.restoredPending })
        repo.removeAllForPackage("member.a", 0)
        assertEquals(initial, dao.getAll())
        repo.confirmInstalledPackages { pkg, _ -> pkg == "member.a" }
        repo.removeAllForPackage("member.a", 0)
        assertEquals(initial.single { it.packageName == "member.b" }, dao.getAll().single { it.packageName == "member.b" })
        assertEquals(folder, db.folderDao().getById(folder.id))
        repo.confirmInstalledPackages { pkg, _ -> pkg == "member.b" }
        repo.removeAllForPackage("member.b", 0)
        assertNull(db.folderDao().getById(folder.id))
        assertTrue(dao.getAll().all { it.restoredPending })
        assertEquals(setOf("workspace", "dock"), dao.getAll().map { it.packageName }.toSet())
    }

    @Test
    fun pendingSetupDefersSeedingAndNewAppPlacementUntilFinished() = runBlocking {
        workspace.initializeDefaults(upgradedInstall = false)
        workspace.pinNewApps = true
        val apps = listOf(
            app("dialer"),
            app("com.google.android.gm"),
            app("com.google.android.apps.photos"),
            app("unrelated.candidate"),
        )
        assertFalse(repo.seedOrAdopt(apps))
        repo.pinNewlyInstalledApp(app("new"))
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
        assertTrue(repo.canOfferSetup())
        assertTrue(repo.initializeFreshSetupDefaults())
        assertEquals(GridCanvas.FIRST_RUN_DEFAULT, repo.savedLayout.first().grid)
        assertFalse(repo.initializeFreshSetupDefaults())
        workspace.finishSetup()
        assertFalse(repo.canOfferSetup())
        var dialerSupplierCalls = 0
        assertTrue(repo.seedOrAdopt(apps) {
            dialerSupplierCalls++
            listOf("dialer")
        })
        assertEquals(1, dialerSupplierCalls)
        val seededItems = db.workspaceItemDao().getAll()
        assertEquals(listOf("dialer"), seededItems.filter { it.container == Container.DOCK.name }.map { it.packageName })
        val workspaceItems = seededItems.filter { it.container == Container.WORKSPACE.name }.sortedBy { it.cellIndex }
        assertEquals(listOf("com.google.android.gm", "com.google.android.apps.photos"), workspaceItems.map { it.packageName })
        val firstCell = GridCanvas.FIRST_RUN_DEFAULT.capacity - GridCanvas.FIRST_RUN_DEFAULT.columns
        assertEquals(listOf(firstCell, firstCell + 1), workspaceItems.map { it.cellIndex })
    }

    @Test
    fun confirmedFirstRunRestorePreventsAnotherRestoreAndSeedingEvenWhenEmpty() = runBlocking {
        workspace.initializeDefaults(upgradedInstall = false)
        val empty = snapshot(dock = emptyList(), pins = emptyList(), seeded = false)
        repo.applyRestore(empty, firstRun = true)
        assertFalse(repo.initializeFreshSetupDefaults())
        assertSetupBlocked()
        workspace.finishSetup()
        assertFalse(repo.seedOrAdopt(listOf(app("candidate"))))
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
        assertFalse(repo.isSeeded())
    }

    @Test
    fun staleSetupCannotReplaceAnEarlyPinAndThePinIsAdopted() = runBlocking {
        workspace.initializeDefaults(upgradedInstall = false)
        assertTrue(repo.canOfferSetup())
        assertTrue(repo.insertWorkspaceAt(app("early"), cell = 2, pageId = DEFAULT_WORKSPACE_PAGE_ID))
        assertFalse(repo.initializeFreshSetupDefaults())
        assertSetupBlocked()
        assertFalse(repo.seedOrAdopt(listOf(app("candidate"))))
        assertTrue(repo.isSeeded())
        assertEquals("early", db.workspaceItemDao().getAll().single().packageName)
    }

    @Test
    fun existingLayoutEditsBlockSetupEvenWithoutPins() = runBlocking {
        workspace.initializeDefaults(upgradedInstall = false)
        val folder = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 2))
        assertSetupBlocked()
        db.folderDao().deleteById(folder)
        val widget = db.widgetDao().insert(WidgetEntity(appWidgetId = 1, providerPackage = "test",
            providerClass = "Widget", pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 0))
        assertSetupBlocked()
        db.widgetDao().deleteById(widget)
        val drawer = db.drawerAppOverrideDao()
        drawer.put(DrawerAppOverrideEntity("test", "Main", 10L, "Custom", null))
        assertSetupBlocked()
        drawer.deleteForUser(10L)
        assertTrue(repo.canOfferSetup())
        repo.setDockGeometry(capacity = 4)
        assertSetupBlocked()
    }

    @Test
    fun seededOrInitializedStateAndExtraPagesBlockSetupEvenWhenEmpty() = runBlocking {
        workspace.initializeDefaults(upgradedInstall = false)
        val state = db.workspaceStateDao()
        state.set(WorkspaceStateEntity(seeded = true))
        assertSetupBlocked()
        state.set(WorkspaceStateEntity(initialized = true))
        assertSetupBlocked()
        state.set(WorkspaceStateEntity())
        assertTrue(repo.canOfferSetup())
        requireNotNull(repo.createPage())
        assertSetupBlocked()
    }

    private suspend fun assertSetupBlocked() {
        assertFalse(repo.canOfferSetup())
        try {
            repo.applyRestore(snapshot(), firstRun = true)
            throw AssertionError("Stale setup replaced the layout")
        } catch (_: LayoutSnapshotException) { }
    }

    @Test
    fun emptyRestoreWithSeededFalseNeverReseeds() = runBlocking {
        val empty = snapshot(dock = emptyList(), folders = emptyList(), pins = emptyList(), seeded = false)
        repo.applyRestore(empty)
        assertFalse(repo.isSeeded())
        assertFalse(repo.seedOrAdopt(listOf(app("would.seed"))))
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
        assertFalse(repo.exportLayout().seeded)
    }

    @Test
    fun removalQueuedBeforeRestoreCannotDeleteAfterPositiveConfirmation() = runBlocking {
        val observedBeforeRestore = android.os.SystemClock.elapsedRealtimeNanos()
        repo.applyRestore(snapshot(dock = emptyList()))
        val original = db.workspaceItemDao().getAll().single()
        repo.confirmInstalledPackages { _, _ -> true }
        assertFalse(db.workspaceItemDao().getAll().single().restoredPending)
        assertFalse(repo.removeAllForPackage(original.packageName, original.userSerial, observedBeforeRestore))
        assertEquals(original.id, db.workspaceItemDao().getAll().single().id)
        assertTrue(repo.removeAllForPackage(original.packageName, original.userSerial, Long.MAX_VALUE))
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
    }

    @Test
    fun novaArchiveRestorePreservesGridPositionsLabelsAndActivities() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("nova-fixture", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
                database.execSQL("CREATE TABLE favorites (_id INTEGER, itemType INTEGER, container INTEGER, screen INTEGER, cellX REAL, cellY REAL, title TEXT, intent TEXT, profileId INTEGER)")
                database.execSQL("INSERT INTO favorites VALUES (1, 0, -100, 0, 2, 0, 'Photos', '#Intent;component=photo/.Main;end', -1)")
                database.execSQL("INSERT INTO favorites VALUES (2, 0, -100, 0, 0, 1.5, 'Nova Settings', '#Intent;component=nova/.Settings;end', -1)")
                database.execSQL("INSERT INTO favorites VALUES (4, 0, -100, 0, 1, 1.5, 'Gmail', '#Intent;component=gmail/.Main;end', -1)")
                database.execSQL("INSERT INTO favorites VALUES (3, 0, -101, 0, 0, 0, 'My phone', '#Intent;component=phone/.Dial;end', -1)")
            }
            val bytes = ByteArrayOutputStream()
            ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(ZipEntry("nova.xml"))
                zip.write("<map><string name=\"desktop_grid\">4x4 subgrid</string></map>".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("nova.db"))
                zip.write(file.readBytes())
                zip.closeEntry()
            }
            val imported = NovaBackupReader.read(context.cacheDir) { bytes.toByteArray().inputStream() }
            repo.applyRestore(imported)
            val restored = repo.exportLayout()
            assertEquals(4 to 4, restored.columns to restored.rows)
            assertTrue(restored.subgrid)
            val pins = restored.pins.associateBy { it.packageName }
            assertEquals(2, pins.getValue("photo").cell)
            assertEquals(4, pins.getValue("nova").cell)
            assertEquals(0f, pins.getValue("nova").exactX)
            assertEquals(1.5f, pins.getValue("nova").exactY)
            assertEquals(5, pins.getValue("gmail").cell)
            assertEquals(1f, pins.getValue("gmail").exactX)
            assertEquals(1.5f, pins.getValue("gmail").exactY)
            assertEquals("nova.Settings", pins.getValue("nova").className)
            assertEquals("Nova Settings", pins.getValue("nova").customLabel)
            assertEquals("phone.Dial", (restored.dock.single() as DockPinSnapshot).className)
            assertEquals("My phone", (restored.dock.single() as DockPinSnapshot).customLabel)
        } finally {
            file.delete()
        }
    }

    @Test
    fun novaSparseDockV4RoundTrip() {
        fun row(id: Int, page: Int, column: Float, profile: Long?) = NovaFavoriteRow(
            id = id,
            itemType = 0,
            container = NovaBackupImport.HOTSEAT_CONTAINER,
            screen = page,
            cellX = column,
            cellY = 0f,
            title = "",
            intent = "#Intent;action=android.intent.action.MAIN;component=pkg$id/pkg$id.activity.Main;end",
            profileId = profile,
        )
        val rows = listOf(
            row(1, 0, 0f, -1),
            row(2, 0, 4f, -1),
            row(3, 1, 2f, -1),
            row(4, 1, 3f, 10),
            row(5, 1, 4f, null),
        )
        val imported = NovaBackupImport.snapshotFrom(
            mapOf("dock_grid_cols" to "5", "dock_pages_count" to "2"), rows, emptyMap(),
        )
        assertEquals(listOf(0, 4, 10), imported.dock.map { it.slot })
        assertEquals(5, imported.dockCapacity)
        assertEquals(2, imported.dockPageCount)
        val json = imported.toJson()
        assertTrue(json.contains("\"version\":4"))
        assertEquals(imported, LayoutSnapshot.fromJson(json))
    }

    @Test
    fun v4DockPhysicalSlotsAndGeometryRoundTrip() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val incoming = snapshot(
            dock = listOf(
                DockPinSnapshot("hidden", "Main", null, null, null, slot = 4),
                DockPinSnapshot("personal", "Main", null, null, null, slot = 10),
                DockFolderSnapshot(0, slot = 17),
            ),
            folders = listOf(FolderSnapshot("Dock folder", -1, -1)),
            pins = emptyList(),
        ).copy(dockCapacity = 4, dockPageCount = 3)
        repo.applyRestore(incoming)
        db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = "work", className = "Main", container = "DOCK",
            cellIndex = 8, userSerial = 10, pageId = null,
        ))
        val exported = repo.exportLayout()
        assertEquals(listOf(4, 10, 17), exported.dock.map { it.slot })
        assertTrue(exported.dock.filterIsInstance<DockPinSnapshot>().none { it.packageName == "work" })
        assertEquals(4, exported.dockCapacity)
        assertEquals(3, exported.dockPageCount)
        val decoded = LayoutSnapshot.fromJson(exported.toJson())
        assertEquals(exported, decoded)
        val otherDb = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .allowMainThreadQueries().build()
        try {
            val prefs = context.getSharedPreferences("layout-transfer-roundtrip-${java.util.UUID.randomUUID()}", Context.MODE_PRIVATE)
            val other = WorkspaceRepository(otherDb.workspaceItemDao(), otherDb, otherDb.folderDao(), prefs, personalProfileSerial = { 0L })
            other.applyRestore(decoded)
            val restored = other.exportLayout()
            assertEquals(listOf(4, 10, 17), restored.dock.map { it.slot })
            assertEquals(4, restored.dockCapacity)
            assertEquals(3, restored.dockPageCount)
        } finally {
            otherDb.close()
        }
    }

    @Test
    fun duplicateV4DockSlotsLeaveRowsAndGeometryUntouched() = runBlocking {
        assertTrue(repo.addToWorkspace(app("existing")))
        val items = db.workspaceItemDao().getAll()
        val folders = db.folderDao().getAll()
        val pages = db.workspacePageDao().getAll()
        val state = db.workspaceStateDao().get()
        val grid = db.workspaceGridDao().get()
        val before = repo.exportLayout()
        val duplicate = snapshot(dock = listOf(
            DockPinSnapshot("one", "Main", null, null, null, slot = 0),
            DockPinSnapshot("two", "Main", null, null, null, slot = 0),
        ), pins = emptyList())
        try {
            repo.applyRestore(duplicate)
            throw AssertionError("Duplicate slots must be rejected")
        } catch (_: LayoutSnapshotException) { }
        assertEquals(items, db.workspaceItemDao().getAll())
        assertEquals(folders, db.folderDao().getAll())
        assertEquals(pages, db.workspacePageDao().getAll())
        assertEquals(state, db.workspaceStateDao().get())
        assertEquals(grid, db.workspaceGridDao().get())
        assertEquals(before, repo.exportLayout())
    }

    private fun widgetRows(): List<List<String?>> {
        val sql = db.openHelper.readableDatabase
        val tables = mutableListOf<String>()
        sql.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            while (cursor.moveToNext()) tables.add(cursor.getString(0))
        }
        val table = tables.single { name ->
            sql.query("PRAGMA table_info(`$name`)").use { cursor ->
                var found = false
                while (cursor.moveToNext()) if (cursor.getString(1) == "appWidgetId") found = true
                found
            }
        }
        return sql.query("SELECT * FROM `$table` ORDER BY rowid").use { cursor ->
            val rows = mutableListOf<List<String?>>()
            while (cursor.moveToNext()) {
                rows.add((0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) })
            }
            rows
        }
    }

    @Test
    fun mixedWorkFolderAndWidgetSurvivePortableRestore() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Mixed", cellIndex = 5, pageId = page, exactX = 1.5f, exactY = 1f,
        ))
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(
            packageName = "personal.member", className = "Main", container = "WORKSPACE",
            cellIndex = 0, folderId = folderId, pageId = null,
        ))
        val workMemberId = dao.insert(WorkspaceItemEntity(
            packageName = "private.work", className = "Member", container = "WORKSPACE",
            cellIndex = 1, userSerial = 10, folderId = folderId, pageId = null,
        ))
        val workPinId = dao.insert(WorkspaceItemEntity(
            packageName = "private.work", className = "Pin", container = "WORKSPACE",
            cellIndex = 3, userSerial = 10, pageId = page,
        ))
        assertTrue(repo.commitWidget(dev.vladon.vesna.launcher.data.WidgetEntity(
            appWidgetId = 812, providerPackage = "private.provider", providerClass = "Widget",
            pageId = page, cellIndex = 12, spanX = 1, spanY = 1, ownerToken = "private-owner",
        )))
        val work = dao.getAll().filter { it.id == workMemberId || it.id == workPinId }
        val widgets = widgetRows()
        assertEquals(1, widgets.size)
        val exported = repo.exportLayout()
        val json = exported.toJson()
        assertFalse(json.contains("private-owner"))
        assertFalse(json.contains("private.provider"))
        assertFalse(json.contains("private.work"))
        val portable = LayoutSnapshot.fromJson(json)
        repo.restorePreview(portable) { true }
        repo.applyRestore(portable)
        val folder = requireNotNull(db.folderDao().getById(folderId))
        assertEquals("Mixed", folder.title)
        assertEquals(1.5f, folder.exactX)
        assertEquals(1f, folder.exactY)
        val rows = dao.getAll()
        assertEquals(work, rows.filter { it.id == workMemberId || it.id == workPinId })
        val members = rows.filter { it.folderId == folderId }.sortedBy { it.cellIndex }
        assertEquals(listOf("personal.member", "private.work"), members.map { it.packageName })
        assertEquals(workMemberId, members[1].id)
        assertEquals(widgets, widgetRows())
    }

    @Test
    fun mixedDockFolderRestoreKeepsWorkIdentityAndFolderActions() = runBlocking {
        val workAction = FolderAction.App(AppKey("private.work", "private.work.Main", 10))
        val globalAction = FolderAction.Global(GestureAction.OPEN_DRAWER)
        val folderId = db.folderDao().insert(FolderEntity(title = "Mixed dock", container = "DOCK", pageId = null, cellIndex = 0, swipeToOpen = true, swipeUpAction = protectedAction(workAction), tapAction = globalAction.toFolderActionStorage()))
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(packageName = "personal.member", className = "Main", container = "WORKSPACE", cellIndex = 0, folderId = folderId, pageId = null))
        val workId = dao.insert(WorkspaceItemEntity(packageName = "private.work", className = "Main", container = "WORKSPACE", cellIndex = 1, userSerial = 10, folderId = folderId, pageId = null))
        val oldFolder = requireNotNull(db.folderDao().getById(folderId))
        val oldWork = dao.getAll().single { it.id == workId }
        val backup = repo.exportLayout()
        assertFalse(backup.toJson().contains("private.work"))
        val items = dao.getAll()
        val folders = db.folderDao().getAll()
        val pages = db.workspacePageDao().getAll()
        val widgets = widgetRows()
        val grid = db.workspaceGridDao().get()
        val state = db.workspaceStateDao().get()
        val backupFolder = backup.folders.single()
        val conflicts = listOf(
            backupFolder.copy(swipeToOpen = false),
            backupFolder.copy(tapAction = FolderAction.Global(GestureAction.OPEN_SEARCH)),
            backupFolder.copy(swipeUpAction = FolderAction.App(AppKey("imported", "Main"))),
        ).map { backup.copy(folders = listOf(it)) }
        for (conflict in conflicts) {
            try {
                repo.restorePreview(conflict) { true }
                throw AssertionError("Conflicting folder must not preview")
            } catch (_: LayoutSnapshotException) { }
            try {
                repo.applyRestore(conflict)
                throw AssertionError("Conflicting folder must not restore")
            } catch (_: LayoutSnapshotException) { }
            assertEquals(items, dao.getAll())
            assertEquals(folders, db.folderDao().getAll())
            assertEquals(pages, db.workspacePageDao().getAll())
            assertEquals(widgets, widgetRows())
            assertEquals(grid, db.workspaceGridDao().get())
            assertEquals(state, db.workspaceStateDao().get())
        }
        val redacted = backup.copy(folders = listOf(backupFolder.copy(tapAction = FolderAction.None)))
        repo.restorePreview(redacted) { true }
        repo.applyRestore(redacted)
        assertEquals(oldFolder, db.folderDao().getById(folderId))
        repo.applyRestore(LayoutSnapshot.fromJson(backup.toJson()))
        assertEquals(oldFolder, db.folderDao().getById(folderId))
        assertEquals(oldWork, dao.getAll().single { it.id == workId })
        assertEquals(listOf("personal.member", "private.work"), dao.folderMembersInOrder(folderId).map { it.packageName })
        val visible = repo.savedLayout.first().folders.single { it.id == folderId }
        assertEquals(workAction, visible.swipeUpAction)
        assertEquals(globalAction, visible.tapAction)

        val downAction = FolderAction.Global(GestureAction.OPEN_SEARCH)
        val withDownAction = backup.copy(folders = listOf(backupFolder.copy(swipeDownAction = downAction)))
        repo.restorePreview(withDownAction) { true }
        repo.applyRestore(withDownAction)
        val updated = repo.savedLayout.first().folders.single { it.id == folderId }
        assertEquals(workAction, updated.swipeUpAction)
        assertEquals(downAction, updated.swipeDownAction)
        assertEquals(globalAction, updated.tapAction)
        assertEquals(oldWork, dao.getAll().single { it.id == workId })
    }

    @Test
    fun legacyAppCanFillAnEmptyMixedFolderDirectionOnlyAsQuarantine() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val folderId = db.folderDao().insert(FolderEntity(title = "Mixed", cellIndex = 6, pageId = page, swipeToOpen = true))
        val workId = db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "private.work", className = "Main", container = "WORKSPACE", cellIndex = 0, userSerial = 10, folderId = folderId, pageId = null))
        val work = db.workspaceItemDao().getAll().single { it.id == workId }
        val imported = FolderAction.App(AppKey("old.publisher", "Main", 0, shortcutId = "old-id"))
        val incoming = snapshot(dock = emptyList(), folders = listOf(FolderSnapshot("Mixed", 0, 6, swipeToOpen = true, swipeUpAction = imported)), pins = listOf(PinSnapshot("personal", "Main", 0, 0, 0, null, null, null)))
        repo.restorePreview(incoming) { true }
        repo.applyRestore(incoming)
        val folder = requireNotNull(db.folderDao().getById(folderId))
        val token = requireNotNull(folder.swipeUpAction)
        assertTrue(token.startsWith(GestureTargetStore.TOKEN_PREFIX))
        assertEquals("legacy_quarantined", org.json.JSONObject(requireNotNull(targetStore.resolve(token))).getString("kind"))
        assertTrue(requireNotNull(repo.unresolvedFolderGestures(folderId)).up)
        assertEquals(FolderAction.None, repo.savedLayout.first().folders.single { it.id == folderId }.swipeUpAction)
        assertEquals(work, db.workspaceItemDao().getAll().single { it.id == workId })
    }

    @Test
    fun widgetAddedAfterPreviewRejectsFractionalCollisionWithoutWrites() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val incoming = snapshot(dock = emptyList(), pins = listOf(
            PinSnapshot("personal", "Main", 0, 0, null, null, null, null, exactX = 0.5f, exactY = 0f),
        )).copy(subgrid = true)
        repo.restorePreview(incoming) { true }
        assertTrue(repo.commitWidget(dev.vladon.vesna.launcher.data.WidgetEntity(
            appWidgetId = 813, providerPackage = "provider", providerClass = "Widget",
            pageId = page, cellIndex = 1, spanX = 1, spanY = 1, ownerToken = "owner",
        )))
        val items = db.workspaceItemDao().getAll()
        val folders = db.folderDao().getAll()
        val pages = db.workspacePageDao().getAll()
        val widgets = widgetRows()
        val grid = db.workspaceGridDao().get()
        val state = db.workspaceStateDao().get()
        try {
            repo.applyRestore(incoming)
            throw AssertionError("Fractional collision must be rejected")
        } catch (_: LayoutSnapshotException) { }
        assertEquals(items, db.workspaceItemDao().getAll())
        assertEquals(folders, db.folderDao().getAll())
        assertEquals(pages, db.workspacePageDao().getAll())
        assertEquals(widgets, widgetRows())
        assertEquals(grid, db.workspaceGridDao().get())
        assertEquals(state, db.workspaceStateDao().get())
    }

    @Test
    fun snapshotRejectsUnsupportedFeatureVersions() {
        val json = snapshot().toJson()
        assertTrue(json.contains("\"version\":4"))
        val v1 = json.replace("\"version\":4", "\"version\":1")
        val malformed = listOf(
            json.replace("\"version\":4", "\"version\":99"),
            v1,
            v1.replace("\"package\":\"qa.app\"", "\"x\":0.5,\"package\":\"qa.app\""),
        )
        for (value in malformed) {
            try {
                LayoutSnapshot.fromJson(value)
                throw AssertionError("Unsupported snapshot version or feature accepted")
            } catch (_: LayoutSnapshotException) { }
        }
    }

    private fun app(pkg: String) = LauncherApp(AppKey(pkg, "$pkg.Activity"), pkg)
}
