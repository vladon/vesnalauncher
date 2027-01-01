package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.PIN_ICON_MAX_TOTAL_CHARS
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Random
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinIconPersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val source = AppKey("example.personal", "example.personal.Main")
    private val clock = PinIconOverride.BuiltIn("clock").encode()
    private val phone = PinIconOverride.BuiltIn("phone").encode()

    private fun open(): LauncherDatabase = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
        .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()

    private fun item(cell: Int, serial: Long = 0, pkg: String = source.packageName, icon: String? = null) =
        WorkspaceItemEntity(packageName = pkg, className = source.className, container = Container.WORKSPACE.name,
            cellIndex = cell, userSerial = serial, iconOverride = icon)

    @Test
    fun duplicatePinsAreIndependentAndStaleOrLockedEditsRollBack() = runBlocking {
        val db = open()
        val name = "pin-icon-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), preferences)
        val dao = db.workspaceItemDao()
        try {
            val first = dao.insert(item(0))
            val second = dao.insert(item(1))
            assertTrue(repository.editWorkspacePin(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source,
                null, null, false, null, null, null, expectedIcon = null, icon = clock, changeIcon = true))
            assertEquals(clock, dao.getAll().single { it.id == first }.iconOverride)
            assertNull(dao.getAll().single { it.id == second }.iconOverride)
            assertEquals(clock, repository.pinForEdit(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source)?.iconOverride)
            assertNull(repository.pinForEdit(second, 0, DEFAULT_WORKSPACE_PAGE_ID, source))
            val dockId = dao.insert(item(3, icon = phone).copy(container = Container.DOCK.name, pageId = null))
            assertEquals(phone, repository.pinForEdit(dockId, 3, null, source)?.iconOverride)
            assertNull(repository.pinForEdit(dockId, 3, DEFAULT_WORKSPACE_PAGE_ID, source))
            assertFalse(repository.editWorkspacePin(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source,
                null, null, true, "stale", null, null, expectedIcon = null, icon = phone, changeIcon = true))
            assertNull(dao.getAll().single { it.id == first }.customLabel)
            assertEquals(clock, dao.getAll().single { it.id == first }.iconOverride)
            WorkspacePreferences(preferences).layoutLocked = true
            assertFalse(repository.editWorkspacePin(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source,
                null, null, false, null, null, null, expectedIcon = clock, icon = phone, changeIcon = true))
            WorkspacePreferences(preferences).layoutLocked = false
            assertFalse(repository.editWorkspacePin(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source,
                null, null, false, null, null, null, sourceAvailable = { false },
                expectedIcon = clock, icon = phone, changeIcon = true))
            dao.updateWorkspacePosition(first, 2, DEFAULT_WORKSPACE_PAGE_ID)
            assertNull(repository.pinForEdit(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source))
            assertEquals(clock, repository.pinForEdit(first, 2, DEFAULT_WORKSPACE_PAGE_ID, source)?.iconOverride)
            assertFalse(repository.editWorkspacePin(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source,
                null, null, false, null, null, null, expectedIcon = clock, icon = phone, changeIcon = true))
            assertEquals(clock, dao.getAll().single { it.id == first }.iconOverride)
            dao.updateWorkspacePosition(first, 0, DEFAULT_WORKSPACE_PAGE_ID)
            assertTrue(repository.editWorkspacePin(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source,
                null, null, false, null, null, null, expectedIcon = clock, icon = null, changeIcon = true))
            assertNull(dao.getAll().single { it.id == first }.iconOverride)
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun folderMemberEditsRequireExactLiveMembershipAndAreAtomic() = runBlocking {
        val db = open()
        val name = "pin-icon-member-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), preferences,
            GestureTargetStore(context.getSharedPreferences("$name-targets", Context.MODE_PRIVATE)) { it == 0L })
        val dao = db.workspaceItemDao()
        val up = AppKey("example.clock", "example.clock.Main")
        val down = AppKey("example.phone", "example.phone.Main")
        try {
            val folderA = db.folderDao().insert(FolderEntity(title = "A", cellIndex = 3))
            val folderB = db.folderDao().insert(FolderEntity(title = "B", cellIndex = 4, container = Container.DOCK.name, pageId = null))
            val first = dao.insert(item(0))
            val duplicate = dao.insert(item(1))
            val otherFolder = dao.insert(item(2))
            dao.updateFolder(first, folderA); dao.updateFolder(duplicate, folderA); dao.updateFolder(otherFolder, folderB)
            assertNull(repository.pinForEdit(first, 0, null, source))
            assertNull(repository.pinForEdit(first, 0, null, source, folderB))
            assertNull(repository.pinForEdit(first, 0, null, source.copy(userSerial = 10), folderA))
            assertNull(repository.pinForEdit(first, 0, null, source.copy(shortcutId = "different"), folderA))
            assertNull(repository.pinForEdit(first, 0, null, source.copy(legacyId = "different"), folderA))
            assertNull(repository.pinForEdit(first, 0, DEFAULT_WORKSPACE_PAGE_ID, source, folderA))
            assertEquals(first, repository.pinForEdit(first, 0, null, source, folderA)?.id)
            val gestureState = requireNotNull(repository.unresolvedPinGestures(first))
            assertFalse(gestureState.up)
            assertFalse(gestureState.down)
            assertTrue(repository.editWorkspacePin(first, 0, null, source, null, up, true, "Alias", null, down,
                expectedIcon = null, icon = clock, changeIcon = true, folderId = folderA, expectedGestures = gestureState))
            val saved = dao.getAll().single { it.id == first }
            assertEquals("Alias", saved.customLabel)
            assertEquals(clock, saved.iconOverride)
            assertEquals(up, repository.pinForEdit(first, 0, null, source, folderA)?.swipeTarget)
            assertEquals(down, repository.pinForEdit(first, 0, null, source, folderA)?.swipeDownTarget)
            assertNull(dao.getAll().single { it.id == duplicate }.customLabel)
            assertNull(dao.getAll().single { it.id == otherFolder }.iconOverride)
            assertFalse(repository.editWorkspacePin(first, 0, null, source, null, up, true, "Stale", down, down,
                expectedIcon = clock, icon = phone, changeIcon = true, folderId = folderA))
            assertFalse(repository.editWorkspacePin(first, 0, null, source, up, up, true, "Paused", down, down,
                sourceAvailable = { false }, expectedIcon = clock, icon = phone, changeIcon = true, folderId = folderA))
            assertFalse(repository.editWorkspacePin(first, 0, null, source, up, AppKey("example.unavailable", "Main"), true, "Unavailable", down, down,
                available = { false }, folderId = folderA))
            val access = FolderRenameAccess().apply { allowed.set(true) }
            val generation = access.generation.get()
            access.generation.incrementAndGet()
            assertFalse(repository.editWorkspacePin(first, 0, null, source, up, up, true, "Revoked", down, down, access, generation,
                expectedIcon = clock, icon = phone, changeIcon = true, folderId = folderA))
            WorkspacePreferences(preferences).layoutLocked = true
            assertFalse(repository.editWorkspacePin(first, 0, null, source, up, up, true, "Locked", down, down, folderId = folderA))
            WorkspacePreferences(preferences).layoutLocked = false
            assertEquals(saved, dao.getAll().single { it.id == first })
            dao.updateCellIndex(first, 9)
            assertFalse(repository.editWorkspacePin(first, 0, null, source, up, up, true, "Stale cell", down, down, folderId = folderA))
            dao.updateCellIndex(first, 0)
            dao.updateFolder(first, folderB)
            assertNull(repository.pinForEdit(first, 0, null, source, folderA))
            assertFalse(repository.editWorkspacePin(first, 0, null, source, up, up, true, "Moved", down, down, folderId = folderA))
            assertEquals(first, repository.pinForEdit(first, 0, null, source, folderB)?.id)
            dao.deleteById(first)
            assertFalse(repository.editWorkspacePin(first, 0, null, source, up, up, true, "Removed", down, down, folderId = folderB))
            db.folderDao().deleteById(folderB)
            assertNull(repository.pinForEdit(otherFolder, 2, null, source, folderB))
            assertFalse(repository.editWorkspacePin(otherFolder, 2, null, source, null, up, true, "Deleted folder", null, null, folderId = folderB))
            assertNull(dao.getAll().single { it.id == otherFolder }.customLabel)
        } finally { db.close(); context.deleteSharedPreferences(name); context.deleteSharedPreferences("$name-targets") }
    }

    @Test
    fun shortcutMembersRenameWithoutRepinningOrChangingSibling() = runBlocking {
        val db = open()
        val name = "pin-member-shortcut-${UUID.randomUUID()}"
        val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(name, Context.MODE_PRIVATE))
        try {
            val folder = db.folderDao().insert(FolderEntity(title = "Actions", cellIndex = 3))
            val published = source.copy(shortcutId = "published")
            val legacy = source.copy(legacyId = "legacy")
            val id = db.workspaceItemDao().insert(item(0).copy(folderId = folder, pageId = null, shortcutId = published.shortcutId))
            val sibling = db.workspaceItemDao().insert(item(1).copy(folderId = folder, pageId = null, legacyId = legacy.legacyId))
            val publishers = repository.shortcutPublishers()
            val pinned = repository.shortcutIds(source.packageName, source.userSerial)
            assertTrue(repository.editWorkspacePin(id, 0, null, published, null, null, true, "Published alias", null, null, folderId = folder))
            assertTrue(repository.editWorkspacePin(sibling, 1, null, legacy, null, null, true, "Legacy alias", null, null, folderId = folder))
            assertFalse(repository.editWorkspacePin(id, 0, null, published, null, null, false, null, null, null, icon = clock, changeIcon = true, folderId = folder))
            assertEquals(publishers, repository.shortcutPublishers())
            assertEquals(pinned, repository.shortcutIds(source.packageName, source.userSerial))
            assertEquals("Published alias", repository.pinForEdit(id, 0, null, published, folder)?.customLabel)
            assertEquals("Legacy alias", repository.pinForEdit(sibling, 1, null, legacy, folder)?.customLabel)
        } finally { db.close(); context.deleteSharedPreferences(name) }
    }

    @Test
    fun folderUndoRestoresItsIconAndRemovingAnotherPinDoesNotTouchIt() = runBlocking {
        val db = open()
        val name = "pin-icon-folder-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), preferences)
        val dao = db.workspaceItemDao()
        try {
            val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 3))
            val first = dao.insert(item(0, icon = clock))
            val second = dao.insert(item(1, icon = phone))
            dao.updateFolder(first, folderId)
            val removed = requireNotNull(repository.unpinFolder(Folder(folderId, "Folder", 3, DEFAULT_WORKSPACE_PAGE_ID)))
            assertFalse(dao.getAll().any { it.id == first })
            assertEquals(phone, dao.getAll().single { it.id == second }.iconOverride)
            assertEquals(FolderRestoreResult.RESTORED, repository.restoreFolder(removed))
            assertEquals(clock, dao.getAll().single { it.id == first }.iconOverride)
            dao.deleteById(second)
            assertEquals(clock, dao.getAll().single { it.id == first }.iconOverride)
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun aggregateIconQuotaRejectsTheWholeEdit() = runBlocking {
        val db = open()
        val name = "pin-icon-quota-${UUID.randomUUID()}"
        val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(name, Context.MODE_PRIVATE))
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        try {
            val random = Random(1234L)
            val pixels = IntArray(96 * 96) { random.nextInt() or -0x1000000 }
            bitmap.setPixels(pixels, 0, 96, 0, 0, 96, 96)
            val png = ByteArrayOutputStream()
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png))
            val icon = PinIconOverride.Image(Base64.getEncoder().encodeToString(png.toByteArray())).encode()
            val dao = db.workspaceItemDao()
            val target = dao.insert(item(0))
            var total = 0
            var cell = 1
            while (total + icon.length <= PIN_ICON_MAX_TOTAL_CHARS) {
                dao.insert(item(cell++, icon = icon))
                total += icon.length
            }
            assertFalse(repository.editWorkspacePin(target, 0, DEFAULT_WORKSPACE_PAGE_ID, source,
                null, null, true, "Changed", null, null, expectedIcon = null, icon = icon, changeIcon = true))
            val row = dao.getAll().single { it.id == target }
            assertNull(row.customLabel)
            assertNull(row.iconOverride)
        } finally {
            bitmap.recycle()
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun personalSnapshotRoundTripsIconsWithoutWorkOrLegacyData(): Unit = runBlocking {
        val db = open()
        val name = "pin-icon-backup-${UUID.randomUUID()}"
        val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(name, Context.MODE_PRIVATE), personalProfileSerial = { 0L })
        try {
            val dao = db.workspaceItemDao()
            dao.insert(item(0, icon = clock))
            dao.insert(item(1))
            dao.insert(item(2, icon = phone).copy(legacyId = UUID.randomUUID().toString(), configuredToken = "private-fixture-token"))
            dao.insert(item(4, serial = 10, pkg = "private.work", icon = phone))
            val exported = repository.exportLayout()
            val json = exported.toJson()
            assertTrue(json.contains("\"version\":11"))
            assertTrue(exported.copy(drawerOverrides = null).toJson().contains("\"version\":9"))
            assertFalse(json.contains("private.work"))
            assertFalse(json.contains("\"phone\""))
            assertFalse(json.contains("legacyIntentUri"))
            assertFalse(json.contains("private-fixture-token"))
            val older = exported.copy(pins = exported.pins.map { it.copy(iconOverride = null) })
            val decodedOlder = LayoutSnapshot.fromJson(older.toJson())
            assertTrue(decodedOlder.pins.all { it.iconOverride == null })
            val decoded = LayoutSnapshot.fromJson(json)
            assertEquals(clock, decoded.pins.single { it.cell == 0 }.iconOverride)
            repository.applyRestore(decoded)
            val rows = dao.getAll()
            assertEquals(clock, rows.single { it.userSerial == 0L && it.cellIndex == 0 }.iconOverride)
            assertNull(rows.single { it.userSerial == 0L && it.cellIndex == 1 }.iconOverride)
            val legacyRow = rows.single { it.userSerial == 0L && it.cellIndex == 2 }
            assertNull(legacyRow.iconOverride)
            assertNull(legacyRow.configuredToken)
            assertEquals(phone, rows.single { it.userSerial == 10L }.iconOverride)
            val old = org.json.JSONObject(json).apply {
                remove("drawerOverrides")
                put("version", 8)
            }.toString()
            assertThrows(LayoutSnapshotException::class.java) { LayoutSnapshot.fromJson(old) }
            val malformed = json.replace("\"clock\"", "\"not-an-icon\"")
            assertThrows(LayoutSnapshotException::class.java) { LayoutSnapshot.fromJson(malformed) }
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }
}
