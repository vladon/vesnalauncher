package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.SharedPreferences
import android.os.Process
import android.os.UserManager
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconSwipePersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val source = AppKey("example.mail", "example.mail.Main")
    private val clock = AppKey("example.clock", "example.clock.Main")
    private val workClock = AppKey("example.clock", "example.clock.Main", 10)
    private val page = DEFAULT_WORKSPACE_PAGE_ID

    private fun open(name: String): LauncherDatabase =
        Room.databaseBuilder(context, LauncherDatabase::class.java, name)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()

    private fun repo(db: LauncherDatabase, name: String) = WorkspaceRepository(
        db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(name, Context.MODE_PRIVATE),
        GestureTargetStore(context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE)) { it == 0L },
        personalProfileSerial = { 0L },
    )

    private suspend fun resolved(repository: WorkspaceRepository, row: WorkspaceItemEntity): WorkspaceItem =
        requireNotNull(repository.pinForEdit(row.id, row.cellIndex, row.pageId, AppKey(row.packageName, row.className, row.userSerial, row.shortcutId, row.legacyId), row.folderId))

    private fun pin(cell: Int) = WorkspaceItemEntity(
        packageName = source.packageName, className = source.className, container = "WORKSPACE", cellIndex = cell,
    )

    @Test
    fun independentBindingsSurviveReopenMovesFolderUndoAndClear() = runBlocking {
        val name = "icon-swipe-${UUID.randomUUID()}"
        var db = open(name)
        try {
            var repository = repo(db, name)
            var dao = db.workspaceItemDao()
            val first = dao.insert(pin(0))
            val second = dao.insert(pin(1))
            assertTrue(repository.editWorkspacePin(first, 0, page, source, null, clock, false, null, null, workClock))
            assertTrue(repository.editWorkspacePin(second, 1, page, source, null, workClock, false, null, null, null))
            db.close()

            db = open(name)
            repository = repo(db, name)
            dao = db.workspaceItemDao()
            suspend fun target(id: Long) = resolved(repository, dao.getAll().single { it.id == id }).swipeTarget
            suspend fun downTarget(id: Long) = resolved(repository, dao.getAll().single { it.id == id }).swipeDownTarget
            assertEquals(clock, target(first))
            assertEquals(workClock, downTarget(first))
            assertEquals(workClock, target(second))
            assertTrue(repository.moveWithinWorkspace(LauncherApp(source, "Mail"), 0, 4, page))
            assertEquals(DockMoveResult.MOVED, repository.moveWorkspaceToDock(LauncherApp(source, "Mail"), 4, 0, page, sourcePinId = first))
            assertEquals(clock, target(first))
            assertEquals(workClock, downTarget(first))
            assertTrue(repository.moveDockToWorkspace(first, 0, page))
            val other = LauncherApp(AppKey("example.notes", "example.notes.Main"), "Notes")
            val otherId = dao.insert(WorkspaceItemEntity(packageName = other.key.packageName, className = other.key.className, container = "WORKSPACE", cellIndex = 2))
            assertTrue(repository.createFolderFromDrop(other, 0, "Tools", WorkspaceRepository.FolderDropSource.Workspace(2, page, otherId), page, first))
            val folder = db.folderDao().getAll().single()
            assertEquals(clock, target(first))
            assertEquals(workClock, downTarget(first))
            val removed = requireNotNull(repository.unpinFolder(Folder(folder.id, folder.title, folder.cellIndex, folder.pageId, Container.WORKSPACE, folder.exactX, folder.exactY)))
            assertEquals(FolderRestoreResult.RESTORED, repository.restoreFolder(removed))
            assertEquals(clock, target(first))
            assertEquals(workClock, downTarget(first))
            assertEquals(FolderRemovalResult.REMOVED, repository.removeFromFolder(first, folder.id, page))
            val moved = dao.getAll().single { it.id == first }
            assertEquals(clock, resolved(repository, moved).swipeTarget)
            assertTrue(repository.editWorkspacePin(first, moved.cellIndex, page, source, clock, null, false, null, workClock, workClock))
            db.close()
            db = open(name)
            repository = repo(db, name)
            assertNull(resolved(repository, db.workspaceItemDao().getAll().single { it.id == first }).swipeTarget)
            assertEquals(workClock, resolved(repository, db.workspaceItemDao().getAll().single { it.id == first }).swipeDownTarget)
            assertEquals(workClock, resolved(repository, db.workspaceItemDao().getAll().single { it.id == second }).swipeTarget)
        } finally {
            db.close()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun folderMemberLabelIconAndBothTargetsSurviveDatabaseReopen() = runBlocking {
        val name = "member-swipe-${UUID.randomUUID()}"
        var db = open(name)
        try {
            val folder = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 3))
            val id = db.workspaceItemDao().insert(pin(0))
            val duplicate = db.workspaceItemDao().insert(pin(1))
            db.workspaceItemDao().updateFolder(id, folder)
            db.workspaceItemDao().updateFolder(duplicate, folder)
            val icon = PinIconOverride.BuiltIn("clock").encode()
            assertTrue(repo(db, name).editWorkspacePin(id, 0, null, source, null, clock, true, "Alias", null, workClock,
                expectedIcon = null, icon = icon, changeIcon = true, folderId = folder))
            db.close()
            db = open(name)
            val member = requireNotNull(repo(db, name).pinForEdit(id, 0, null, source, folder))
            assertEquals("Alias", member.customLabel)
            assertEquals(icon, member.iconOverride)
            assertEquals(clock, member.swipeTarget)
            assertEquals(workClock, member.swipeDownTarget)
            val other = requireNotNull(repo(db, name).pinForEdit(duplicate, 1, null, source, folder))
            assertNull(other.customLabel); assertNull(other.iconOverride); assertNull(other.swipeTarget); assertNull(other.swipeDownTarget)
        } finally { db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets") }
    }

    @Test
    fun quarantinedTargetCanBeReplacedAndRequiresProtectedPreferences() = runBlocking {
        val name = "icon-swipe-quarantine-${UUID.randomUUID()}"
        val emptyName = "$name-empty"
        var db = open(name)
        try {
            var repository = repo(db, name)
            val protected = context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE)
            val token = "layout:work:${UUID.randomUUID()}"
            protected.edit().putString(token, "{\"kind\":\"legacy_quarantined\",\"payload\":\"private\"}").commit()
            val id = db.workspaceItemDao().insert(pin(0).copy(swipePackage = token, swipeClass = null, swipeUserSerial = null))
            assertTrue(repository.hasUnresolvedLegacyGestureTargets())
            assertNull(resolved(repository, db.workspaceItemDao().getAll().single { it.id == id }).swipeTarget)
            assertFalse(repository.editWorkspacePin(id, 0, page, source, null, workClock, false, null, null, null))
            val captured = requireNotNull(repository.unresolvedPinGestures(id))
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, workClock, false, null, null, null, expectedGestures = captured))
            assertFalse(repository.hasUnresolvedLegacyGestureTargets())
            val saved = db.workspaceItemDao().getAll().single { it.id == id }
            assertTrue(requireNotNull(saved.swipePackage).startsWith("layout:work:"))
            assertNull(saved.swipeClass)
            assertNull(saved.swipeUserSerial)
            db.close()
            db = open(name)
            repository = repo(db, name)
            val reopened = db.workspaceItemDao().getAll().single { it.id == id }
            assertEquals(workClock, resolved(repository, reopened).swipeTarget)
            val emptyRepository = repo(db, emptyName)
            assertNull(resolved(emptyRepository, reopened).swipeTarget)
            assertTrue(emptyRepository.hasUnresolvedLegacyGestureTargets())
            assertEquals(reopened, db.workspaceItemDao().getAll().single { it.id == id })
        } finally {
            db.close()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences("$name-targets")
            context.deleteSharedPreferences(emptyName)
            context.deleteSharedPreferences("$emptyName-targets")
        }
    }

    @Test
    fun staleReplacementAndLockDoNotModifyAnyPin() = runBlocking {
        val name = "icon-swipe-lock-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val dao = db.workspaceItemDao()
            val id = dao.insert(pin(0))
            val preferences = WorkspacePreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            preferences.layoutLocked = true
            assertFalse(repository.editWorkspacePin(id, 0, page, source, null, clock, false, null, null, null))
            preferences.layoutLocked = false
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, clock, false, null, null, null))
            assertFalse(repository.editWorkspacePin(id, 0, page, source, null, workClock, false, null, null, null))
            assertTrue(repository.moveWithinWorkspace(LauncherApp(source, "Mail"), 0, 3, page))
            val replacement = dao.insert(pin(0))
            assertFalse(repository.editWorkspacePin(id, 0, page, source, clock, null, false, null, null, null))
            assertFalse(repository.editWorkspacePin(replacement, 0, page, AppKey("different", "Main"), null, clock, false, null, null, null))
            assertEquals(clock, resolved(repository, dao.getAll().single { it.id == id }).swipeTarget)
            assertNull(resolved(repository, dao.getAll().single { it.id == replacement }).swipeTarget)
            val access = FolderRenameAccess().apply { allowed.set(true) }
            val generation = access.generation.get()
            access.generation.incrementAndGet()
            assertFalse(repository.editWorkspacePin(id, 3, page, source, clock, null, false, null, null, null, access, generation))
            assertEquals(clock, resolved(repository, dao.getAll().single { it.id == id }).swipeTarget)
        } finally {
            db.close()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun directionsSaveIndependentlyAndStaleEditsCannotOverwriteEither() = runBlocking {
        val name = "icon-swipe-directions-${UUID.randomUUID()}"
        var db = open(name)
        try {
            var repository = repo(db, name)
            val id = db.workspaceItemDao().insert(pin(0))
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, clock, false, null, null, workClock))
            assertFalse(repository.editWorkspacePin(id, 0, page, source, clock, null, true, "Stale", null, null))
            assertFalse(repository.editWorkspacePin(id, 0, page, source, null, null, true, "Stale", workClock, null))
            var row = resolved(repository, db.workspaceItemDao().getAll().single { it.id == id })
            assertNull(row.customLabel)
            assertEquals(clock, row.swipeTarget)
            assertEquals(workClock, row.swipeDownTarget)
            assertTrue(repository.editWorkspacePin(id, 0, page, source, clock, clock, true, "Renamed", workClock, workClock))
            assertTrue(repository.editWorkspacePin(id, 0, page, source, clock, null, false, null, workClock, workClock))
            db.close()
            db = open(name)
            repository = repo(db, name)
            row = resolved(repository, db.workspaceItemDao().getAll().single { it.id == id })
            assertEquals("Renamed", row.customLabel)
            assertNull(row.swipeTarget)
            assertEquals(workClock, row.swipeDownTarget)
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, null, false, null, workClock, null))
            for (invalid in listOf(clock.copy(userSerial = -1), clock.copy(packageName = ""), clock.copy(shortcutId = "action"), clock.copy(legacyId = "legacy"))) {
                assertFalse(repository.editWorkspacePin(id, 0, page, source, null, null, false, null, null, invalid))
            }
            row = resolved(repository, db.workspaceItemDao().getAll().single { it.id == id })
            assertNull(row.swipeTarget)
            assertNull(row.swipeDownTarget)
            assertEquals("Renamed", row.customLabel)
        } finally {
            db.close()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun realDockTargetsPersistAndStaleOrRevokedEditsCannotOverwriteThem() = runBlocking {
        val serial = requireNotNull(context.getSystemService(UserManager::class.java))
            .getSerialNumberForUser(Process.myUserHandle())
        assumeTrue("The portable-layout test needs the personal profile", serial == 0L)
        val component = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)?.component)
        val realApp = AppKey(component.packageName, component.className, serial)
        val name = "dock-swipe-real-${UUID.randomUUID()}"
        var db = open(name)
        try {
            var repository = repo(db, name)
            var dao = db.workspaceItemDao()
            val slot = DockPages.MAX_CAPACITY
            val id = dao.insert(WorkspaceItemEntity(packageName = realApp.packageName,
                className = realApp.className, userSerial = serial, container = Container.DOCK.name,
                cellIndex = slot))
            assertFalse(repository.editWorkspacePin(id, slot, page, realApp, null, realApp, true, "Wrong page", null, realApp))
            val unchanged = resolved(repository, dao.getAll().single { it.id == id })
            assertNull(unchanged.customLabel)
            assertNull(unchanged.swipeTarget)
            assertNull(unchanged.swipeDownTarget)
            assertTrue(repository.editWorkspacePin(id, slot, null, realApp, null, realApp, true, "Dock name", null, realApp))
            assertTrue(repository.editWorkspacePin(id, slot, null, realApp, realApp, realApp, true, "Offline rename", realApp, realApp, available = { false }))
            assertFalse(repository.editWorkspacePin(id, slot, null, realApp, realApp, null, true, "Stale", null, null))
            dao.updateCellIndex(id, slot + 1)
            assertFalse(repository.editWorkspacePin(id, slot, null, realApp, realApp, null, true, "Moved", realApp, realApp))
            dao.updateCellIndex(id, slot)
            val preferences = WorkspacePreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            preferences.layoutLocked = true
            assertFalse(repository.editWorkspacePin(id, slot, null, realApp, realApp, null, true, "Locked", realApp, realApp))
            preferences.layoutLocked = false
            assertTrue(repository.editWorkspacePin(id, slot, null, realApp, realApp, null, false, null, realApp, realApp))
            var calls = 0
            assertFalse(repository.editWorkspacePin(id, slot, null, realApp, null, realApp, true, "Revoked",
                realApp, realApp, available = { ++calls < 3 }))
            var sourceChecks = 0
            assertFalse(repository.editWorkspacePin(id, slot, null, realApp, null, realApp, true, "Source revoked",
                realApp, realApp, sourceAvailable = { ++sourceChecks < 3 }))
            db.close()
            db = open(name)
            repository = repo(db, name)
            dao = db.workspaceItemDao()
            val saved = resolved(repository, dao.getAll().single { it.id == id })
            assertEquals("Offline rename", saved.customLabel)
            assertNull(saved.swipeTarget)
            assertEquals(realApp, saved.swipeDownTarget)
            val exported = repository.exportLayout().dock.single() as dev.vladon.vesna.launcher.data.DockPinSnapshot
            assertNull(exported.swipeTarget)
            assertNull(exported.swipeDownTarget)
        } finally {
            db.close()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun queuedEditCannotCommitAfterTheLayoutLocks() = runBlocking {
        val name = "icon-swipe-queued-lock-${UUID.randomUUID()}"
        val db = open(name)
        val release = CompletableDeferred<Unit>()
        try {
            val repository = repo(db, name)
            val dao = db.workspaceItemDao()
            val id = dao.insert(pin(0))
            val preferences = WorkspacePreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            val entered = CompletableDeferred<Unit>()
            val transaction = async(Dispatchers.IO) {
                db.withTransaction {
                    entered.complete(Unit)
                    release.await()
                }
            }
            entered.await()
            val edit = async(Dispatchers.IO) {
                repository.editWorkspacePin(id, 0, page, source, null, clock, false, null, null, null)
            }
            preferences.layoutLocked = true
            release.complete(Unit)
            transaction.await()
            assertFalse(edit.await())
            assertNull(resolved(repository, dao.getAll().single { it.id == id }).swipeTarget)
        } finally {
            release.complete(Unit)
            db.close()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun legacySwipeBackupIsQuarantinedUntilBothDirectionsAreReconfigured() = runBlocking {
        val name = "icon-swipe-legacy-backup-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val dao = db.workspaceItemDao()
            dao.insert(pin(0))
            val base = repository.exportLayout().copy(drawerOverrides = null)
            val upOnly = base.copy(pins = base.pins.map { it.copy(swipeTarget = clock) })
            assertEquals(5, org.json.JSONObject(upOnly.toJson()).getInt("version"))
            val legacy = upOnly.copy(pins = upOnly.pins.map { it.copy(swipeDownTarget = clock) })
            val json = legacy.toJson()
            assertEquals(7, org.json.JSONObject(json).getInt("version"))
            val invalid = org.json.JSONObject(json)
            invalid.getJSONArray("pins").getJSONObject(0).getJSONObject("swipeDownApp").put("profile", 10)
            try { LayoutSnapshot.fromJson(invalid.toString()); throw AssertionError("Profile-bearing target accepted") } catch (_: LayoutSnapshotException) { }
            try { LayoutSnapshot.fromJson(org.json.JSONObject(json).put("version", 6).toString()); throw AssertionError("Down target in old version accepted") } catch (_: LayoutSnapshotException) { }
            repository.applyRestore(LayoutSnapshot.fromJson(json))
            val row = dao.getAll().single()
            assertTrue(requireNotNull(row.swipePackage).startsWith(GestureTargetStore.TOKEN_PREFIX))
            assertTrue(requireNotNull(row.swipeDownPackage).startsWith(GestureTargetStore.TOKEN_PREFIX))
            assertNull(row.swipeClass); assertNull(row.swipeUserSerial)
            assertNull(row.swipeDownClass); assertNull(row.swipeDownUserSerial)
            assertNull(resolved(repository, row).swipeTarget)
            assertNull(resolved(repository, row).swipeDownTarget)
            assertTrue(repository.hasUnresolvedLegacyGestureTargets())
            assertFalse(repository.exportLayout().toJson().contains("example.clock"))
            val firstState = requireNotNull(repository.unresolvedPinGestures(row.id))
            assertTrue(repository.editWorkspacePin(row.id, 0, page, source, null, clock, false, null, null, null, expectedGestures = firstState))
            assertTrue(repository.hasUnresolvedLegacyGestureTargets())
            val secondState = requireNotNull(repository.unresolvedPinGestures(row.id))
            assertTrue(repository.editWorkspacePin(row.id, 0, page, source, clock, clock, false, null, null, workClock, expectedGestures = secondState))
            val configured = resolved(repository, dao.getAll().single())
            assertEquals(clock, configured.swipeTarget)
            assertEquals(workClock, configured.swipeDownTarget)
            assertFalse(repository.hasUnresolvedLegacyGestureTargets())
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun portableBackupExcludesEverySwipeTargetButPreservesWorkRows() = runBlocking {
        val name = "icon-swipe-private-backup-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val dao = db.workspaceItemDao()
            val first = dao.insert(pin(0))
            assertTrue(repository.editWorkspacePin(first, 0, page, source, null, clock, false, null, null, workClock))
            val folder = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 3, pageId = page))
            val memberKey = source.copy(packageName = "example.member")
            val member = dao.insert(pin(0).copy(packageName = memberKey.packageName, folderId = folder, pageId = null))
            assertTrue(repository.editWorkspacePin(member, 0, null, memberKey, null, clock, false, null, null, clock, folderId = folder))
            val dockKey = source.copy(packageName = "example.dock")
            val dock = dao.insert(pin(0).copy(packageName = dockKey.packageName, container = "DOCK", pageId = null))
            assertTrue(repository.editWorkspacePin(dock, 0, null, dockKey, null, clock, false, null, null, workClock))
            val work = dao.insert(pin(15).copy(packageName = "example.work", userSerial = 10))
            val workBefore = dao.getAll().single { it.id == work }
            val json = repository.exportLayout().toJson()
            assertFalse(json.contains("example.clock"))
            assertEquals(11, org.json.JSONObject(json).getInt("version"))
            assertFalse(json.contains("example.work"))
            val portable = LayoutSnapshot.fromJson(json)
            assertTrue(portable.pins.all { it.swipeTarget == null && it.swipeDownTarget == null })
            assertTrue(portable.dock.filterIsInstance<dev.vladon.vesna.launcher.data.DockPinSnapshot>().all { it.swipeTarget == null && it.swipeDownTarget == null })
            repository.applyRestore(portable)
            val restored = dao.getAll()
            assertEquals(workBefore, restored.single { it.id == work })
            assertTrue(restored.filter { it.userSerial == 0L }.all { resolved(repository, it).swipeTarget == null && resolved(repository, it).swipeDownTarget == null })
            assertFalse(repository.hasUnresolvedLegacyGestureTargets())
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun unresolvedPinDraftsAreOpaqueStaleSafeAndExplicitlyClearable() = runBlocking {
        val name = "icon-swipe-draft-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val secrets = context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE)
            val token = "layout:work:${UUID.randomUUID()}"
            secrets.edit().putString(token, "{\"kind\":\"legacy_quarantined\",\"payload\":\"private.work\"}").commit()
            val id = db.workspaceItemDao().insert(pin(0).copy(swipePackage = token, swipeDownPackage = token))
            val captured = requireNotNull(repository.unresolvedPinGestures(id))
            assertTrue(captured.up); assertTrue(captured.down); assertFalse(captured.tap)
            assertFalse(captured.fingerprint.contains("private.work"))
            assertEquals(captured.fingerprint, requireNotNull(repo(db, name).unresolvedPinGestures(id)).fingerprint)
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, null, true, "Renamed", null, null, expectedGestures = captured))
            assertEquals(token, db.workspaceItemDao().getAll().single().swipePackage)
            secrets.edit().putString(token, "{\"kind\":\"legacy_quarantined\",\"payload\":\"changed.work\"}").commit()
            assertFalse(repository.editWorkspacePin(id, 0, page, source, null, null, false, null, null, null, expectedGestures = captured, clearUnresolvedUp = true))
            assertEquals(token, db.workspaceItemDao().getAll().single().swipePackage)
            val fresh = requireNotNull(repository.unresolvedPinGestures(id))
            assertFalse(captured.fingerprint == fresh.fingerprint)
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, null, false, null, null, null, expectedGestures = fresh, clearUnresolvedUp = true))
            val partial = requireNotNull(repository.unresolvedPinGestures(id))
            assertFalse(partial.up); assertTrue(partial.down)
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, null, false, null, null, null, expectedGestures = partial, clearUnresolvedDown = true))
            assertFalse(repository.hasUnresolvedLegacyGestureTargets())
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun disabledLegacyShortcutShowsAndClearsItsProtectedTargetWithoutLaunchingIt() = runBlocking {
        val name = "icon-swipe-disabled-legacy-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val token = "layout:work:${UUID.randomUUID()}"
            context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE).edit().putString(token, requireNotNull(FolderAction.App(clock).toFolderActionStorage())).commit()
            val legacyId = UUID.randomUUID().toString()
            val key = source.copy(legacyId = legacyId)
            val id = db.workspaceItemDao().insert(pin(0).copy(legacyId = legacyId, legacyRecreate = true, swipePackage = token))
            val captured = requireNotNull(repository.unresolvedPinGestures(id))
            assertTrue(captured.up)
            assertNull(resolved(repository, db.workspaceItemDao().getAll().single()).swipeTarget)
            assertFalse(repository.editWorkspacePin(id, 0, page, key, null, clock, false, null, null, null, expectedGestures = captured))
            assertTrue(repository.editWorkspacePin(id, 0, page, key, null, null, false, null, null, null, expectedGestures = captured, clearUnresolvedUp = true))
            val saved = db.workspaceItemDao().getAll().single()
            assertTrue(saved.legacyRecreate); assertEquals(legacyId, saved.legacyId); assertNull(saved.swipePackage)
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun concurrentEditorsShareTheSameDurableFingerprintKey() = runBlocking {
        val name = "icon-swipe-concurrent-key-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val id = db.workspaceItemDao().insert(pin(0))
            val first = async(Dispatchers.IO) { requireNotNull(repo(db, name).unresolvedPinGestures(id)) }
            val second = async(Dispatchers.IO) { requireNotNull(repo(db, name).unresolvedPinGestures(id)) }
            val expected = first.await().fingerprint
            assertEquals(expected, second.await().fingerprint)
            assertEquals(expected, requireNotNull(repo(db, name).unresolvedPinGestures(id)).fingerprint)
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun corruptDraftFingerprintKeyRejectsSavedEdits() = runBlocking {
        val name = "icon-swipe-corrupt-key-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val id = db.workspaceItemDao().insert(pin(0))
            val captured = requireNotNull(repository.unresolvedPinGestures(id))
            context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE).edit().putString("gesture-state-fingerprint-key", "corrupt").commit()
            assertNull(repository.unresolvedPinGestures(id))
            assertFalse(repository.editWorkspacePin(id, 0, page, source, null, clock, false, null, null, null, expectedGestures = captured))
            assertNull(db.workspaceItemDao().getAll().single().swipePackage)
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun failedProtectedWriteLeavesPinAndFolderUntouched() = runBlocking {
        val name = "icon-swipe-failed-secret-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val secrets = context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE)
            val failing = object : SharedPreferences by secrets {
                override fun edit(): SharedPreferences.Editor {
                    val editor = secrets.edit()
                    return object : SharedPreferences.Editor by editor {
                        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                            editor.putString(key, value)
                            return this
                        }

                        override fun commit(): Boolean {
                            editor.apply()
                            return false
                        }
                    }
                }
            }
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs, GestureTargetStore(failing) { it == 0L })
            val id = db.workspaceItemDao().insert(pin(0))
            assertNull(repository.unresolvedPinGestures(id))
            val recovered = requireNotNull(repo(db, name).unresolvedPinGestures(id))
            assertEquals(recovered.fingerprint, requireNotNull(repo(db, name).unresolvedPinGestures(id)).fingerprint)
            val before = db.workspaceItemDao().getAll().single()
            assertFalse(repository.editWorkspacePin(id, 0, page, source, null, clock, true, "Changed", null, null))
            assertEquals(before, db.workspaceItemDao().getAll().single())
            val folderId = db.folderDao().insert(FolderEntity(title = "Old", cellIndex = 3, pageId = page))
            val folderBefore = requireNotNull(db.folderDao().getById(folderId))
            val access = FolderRenameAccess().apply { allowed.set(true) }
            assertFalse(repository.editFolder(Folder(folderId, "Old", 3, page), "Changed", true, FolderAction.App(clock), FolderAction.None, FolderAction.FirstItem, access, 0) { true })
            assertEquals(folderBefore, db.folderDao().getById(folderId))
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun copyingQuarantinedPinPreservesBothCopiesUntilIndividuallyResolved() = runBlocking {
        val name = "icon-swipe-copy-quarantine-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val token = "layout:work:${UUID.randomUUID()}"
            context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE).edit().putString(token, "{\"kind\":\"legacy_quarantined\",\"payload\":\"private\"}").commit()
            val dao = db.workspaceItemDao()
            val id = dao.insert(pin(0).copy(swipePackage = token))
            assertEquals(DockMoveResult.MOVED, repository.copyWorkspacePinToDock(LauncherApp(source, "Mail"), ShortcutDragSource(source, id, 0, page)))
            val copy = dao.getAll().single { it.container == "DOCK" }
            assertEquals(token, copy.swipePackage)
            val originalState = requireNotNull(repository.unresolvedPinGestures(id))
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, null, false, null, null, null, expectedGestures = originalState, clearUnresolvedUp = true))
            assertTrue(repository.hasUnresolvedLegacyGestureTargets())
            val copyState = requireNotNull(repository.unresolvedPinGestures(copy.id))
            assertTrue(copyState.up)
            assertTrue(repository.editWorkspacePin(copy.id, copy.cellIndex, null, source, null, clock, false, null, null, null, expectedGestures = copyState))
            assertEquals(clock, resolved(repository, dao.getAll().single { it.id == copy.id }).swipeTarget)
            assertFalse(repository.hasUnresolvedLegacyGestureTargets())
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }

    @Test
    fun workspaceCopyPreservesPrivateTargetsAndCanBeEditedIndependently() = runBlocking {
        val name = "icon-swipe-copy-${UUID.randomUUID()}"
        val db = open(name)
        try {
            val repository = repo(db, name)
            val dao = db.workspaceItemDao()
            val id = dao.insert(pin(0))
            assertTrue(repository.editWorkspacePin(id, 0, page, source, null, clock, false, null, null, workClock))
            assertEquals(DockMoveResult.MOVED, repository.copyWorkspacePinToDock(LauncherApp(source, "Mail"), ShortcutDragSource(source, id, 0, page)))
            val original = dao.getAll().single { it.id == id }
            val copy = dao.getAll().single { it.container == "DOCK" }
            assertEquals(original.swipePackage, copy.swipePackage)
            assertEquals(clock, resolved(repository, copy).swipeTarget)
            assertEquals(workClock, resolved(repository, copy).swipeDownTarget)
            assertTrue(repository.editWorkspacePin(copy.id, copy.cellIndex, null, source, clock, null, false, null, workClock, workClock))
            assertNull(resolved(repository, dao.getAll().single { it.id == copy.id }).swipeTarget)
            assertEquals(clock, resolved(repository, dao.getAll().single { it.id == id }).swipeTarget)
        } finally {
            db.close(); context.deleteDatabase(name); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets")
        }
    }
}
