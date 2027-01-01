package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.data.DrawerAppOverrideEntity
import dev.vladon.vesna.launcher.data.DrawerAppOverrideSnapshot
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LAYOUT_MAX_JSON_BYTES
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutBackupReader
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.PIN_ICON_MAX_TOTAL_CHARS
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.PinSnapshot
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.ui.LAUNCHER_ACTION_OWNER
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Random
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerOverrideBackupTest {
    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository
    private lateinit var preferencesName: String
    private var profile: Long? = 42L
    private var resolveProfile: () -> Long? = { profile }
    private val icon = PinIconOverride.BuiltIn("clock").encode()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preferencesName = "drawer-backup-${UUID.randomUUID()}"
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(),
            context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)) { resolveProfile() }
    }

    @After
    fun tearDown() {
        db.close()
        ApplicationProvider.getApplicationContext<Context>().deleteSharedPreferences(preferencesName)
    }

    private fun snapshot(overrides: List<DrawerAppOverrideSnapshot>?) = LayoutSnapshot(
        columns = 4, rows = 5, seeded = true, pages = listOf(0),
        dock = emptyList(), folders = emptyList(),
        pins = listOf(PinSnapshot("incoming.pkg", "Main", 0, 2, null, null, null, null)),
        dockCapacity = 5, dockPageCount = 2, drawerOverrides = overrides,
    )

    private suspend fun rejected(block: suspend () -> Unit) {
        try {
            block()
            throw AssertionError("Expected snapshot rejection")
        } catch (_: LayoutSnapshotException) {
        }
    }

    @Test
    fun v10RestorePreservesEveryProfilesDrawerOverrides() = runBlocking {
        val dao = db.drawerAppOverrideDao()
        val saved = listOf(
            DrawerAppOverrideEntity("personal.pkg", "Main", 42, "Personal", icon),
            DrawerAppOverrideEntity("work.pkg", "Main", 7, "Work", null),
            DrawerAppOverrideEntity("zero.pkg", "Main", 0, "Zero", null),
        )
        saved.forEach { dao.put(it) }
        val legacy = JSONObject(snapshot(null).toJson()).put("version", 10).toString()
        val decoded = LayoutSnapshot.fromJson(legacy)
        assertNull(decoded.drawerOverrides)
        profile = null
        repo.applyRestore(decoded)
        assertEquals(saved.toSet(), dao.getAll().toSet())
        val pin = db.workspaceItemDao().getAll().single()
        assertEquals("incoming.pkg", pin.packageName)
        assertEquals(0L, pin.userSerial)
    }

    @Test
    fun v11TransfersOnlyCurrentProfileAndEmptyListClearsOnlyThatProfile() = runBlocking {
        val dao = db.drawerAppOverrideDao()
        val source = DrawerAppOverrideEntity("missing.pkg", "missing.pkg.Main", 42, "Saved name", icon)
        val missingIcon = PinIconOverride.App("missing.icon.source", "missing.icon.source.Main").encode()
        val sourceWithMissingIcon = DrawerAppOverrideEntity("another.pkg", "another.pkg.Main", 42, null, missingIcon)
        val other = DrawerAppOverrideEntity("secret.work", "Main", 7, "Work secret", null)
        val zero = DrawerAppOverrideEntity("zero.pkg", "Main", 0, "Zero", null)
        val targetOld = DrawerAppOverrideEntity("old.pkg", "Main", 73, "Old", null)
        listOf(source, sourceWithMissingIcon, other, zero, targetOld).forEach { dao.put(it) }

        val exported = repo.exportLayout()
        val json = exported.toJson()
        assertEquals(11, JSONObject(json).getInt("version"))
        assertFalse(json.contains("secret.work"))
        assertFalse(json.contains("Work secret"))
        assertFalse(json.contains("old.pkg"))
        assertFalse(json.contains("userSerial"))
        val decoded = LayoutSnapshot.fromJson(json)
        assertEquals(decoded, LayoutBackupReader.readJson { json.byteInputStream() })
        assertEquals(
            setOf(
                DrawerAppOverrideSnapshot(source.packageName, source.className, source.customLabel, source.iconOverride),
                DrawerAppOverrideSnapshot(sourceWithMissingIcon.packageName, sourceWithMissingIcon.className, sourceWithMissingIcon.customLabel, sourceWithMissingIcon.iconOverride),
            ),
            decoded.drawerOverrides?.toSet(),
        )

        profile = 73
        val preview = repo.restorePreview(decoded) { true }
        assertEquals(73L, preview.drawerOverrideProfileSerial)
        repo.applyRestore(decoded, preview.drawerOverrideProfileSerial, preview.drawerOverridesBefore)
        val imported = source.copy(userSerial = 73)
        assertEquals(setOf(source, sourceWithMissingIcon, other, zero, imported, sourceWithMissingIcon.copy(userSerial = 73)), dao.observeAll().first().toSet())
        assertEquals(icon, dao.get("missing.pkg", "missing.pkg.Main", 73)?.iconOverride)
        assertEquals(missingIcon, dao.get("another.pkg", "another.pkg.Main", 73)?.iconOverride)

        val empty = decoded.copy(drawerOverrides = emptyList())
        assertTrue(JSONObject(empty.toJson()).getJSONArray("drawerOverrides").length() == 0)
        repo.applyRestore(LayoutSnapshot.fromJson(empty.toJson()), 73)
        assertEquals(setOf(source, sourceWithMissingIcon, other, zero), dao.getAll().toSet())
    }

    @Test
    fun v11RemapsOnlyPersonalWorkspaceDockAndFolderPins() = runBlocking {
        val items = db.workspaceItemDao()
        val folder = db.folderDao().insert(FolderEntity(title = "Shared", cellIndex = 1))
        val action = WorkspaceItemEntity(
            packageName = LAUNCHER_ACTION_OWNER, className = "@vesna:search",
            container = "WORKSPACE", cellIndex = 0, userSerial = 42, customLabel = "Search",
        )
        val home = items.insert(action)
        val dock = items.insert(action.copy(container = "DOCK", pageId = null, customLabel = "Dock"))
        val member = items.insert(action.copy(packageName = "personal.app", className = "Main", folderId = folder, pageId = null, customLabel = "Member"))
        items.insert(action.copy(userSerial = 0, cellIndex = 2, customLabel = "Other user"))
        items.insert(action.copy(userSerial = 7, container = "DOCK", pageId = null, cellIndex = 1, customLabel = "Work dock"))
        items.insert(action.copy(userSerial = 7, folderId = folder, pageId = null, cellIndex = 1, customLabel = "Work member"))
        val retained = items.getAll().filter { it.userSerial != 42L }.toSet()
        val json = repo.exportLayout().toJson()
        assertFalse(json.contains("Other user"))
        assertFalse(json.contains("Work dock"))
        assertFalse(json.contains("Work member"))
        val incoming = LayoutSnapshot.fromJson(json)
        assertEquals(setOf("Search", "Member"), incoming.pins.map { it.customLabel }.toSet())
        assertEquals(1, incoming.dock.size)
        items.deleteById(home)
        items.deleteById(dock)
        items.deleteById(member)
        profile = 73
        items.insert(action.copy(userSerial = 73, customLabel = "Old"))
        items.insert(action.copy(userSerial = 73, container = "DOCK", pageId = null, customLabel = "Old dock"))
        val preview = repo.restorePreview(incoming) { true }
        assertEquals(2, preview.replacedPinCount)
        val beforeRestore = android.os.SystemClock.elapsedRealtimeNanos()
        repo.applyRestore(incoming, preview.drawerOverrideProfileSerial, preview.drawerOverridesBefore)
        val rows = items.getAll()
        assertEquals(retained, rows.filter { it.userSerial != 73L }.toSet())
        val restored = rows.filter { it.userSerial == 73L }.associateBy { it.customLabel }
        assertEquals(setOf("Search", "Dock", "Member"), restored.keys)
        assertEquals(action.className, restored.getValue("Search").className)
        assertEquals("DOCK", restored.getValue("Dock").container)
        assertEquals(action.className, restored.getValue("Dock").className)
        assertEquals(folder, restored.getValue("Member").folderId)
        repo.confirmInstalledPackages { _, _ -> true }
        assertFalse(repo.removeAllForPackage("personal.app", 73, beforeRestore))
        assertTrue(items.getAll().any { it.packageName == "personal.app" && it.userSerial == 73L })
    }

    @Test
    fun legacyActionPreviewAndRestoreRequireVerifiedSerialZero() = runBlocking {
        val legacy = snapshot(null).copy(
            pins = listOf(PinSnapshot(LAUNCHER_ACTION_OWNER, "@vesna:search", 0, 0, null, null, null, null)),
        )
        for (serial in listOf(42L, null)) {
            profile = serial
            rejected { repo.restorePreview(legacy) { true } }
            rejected { repo.applyRestore(legacy) }
        }
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
        profile = 0
        val preview = repo.restorePreview(legacy) { true }
        assertNull(preview.drawerOverrideProfileSerial)
        repo.applyRestore(legacy)
        assertEquals(0L, db.workspaceItemDao().getAll().single().userSerial)
    }

    @Test
    fun unknownChangedOrRevokedProfileNeverCommitsPartialRestore() = runBlocking {
        val dao = db.drawerAppOverrideDao()
        val prior = DrawerAppOverrideEntity("old.pkg", "Main", 42, "Old", null)
        dao.put(prior)
        db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "before.pkg", className = "Main", container = "WORKSPACE", cellIndex = 1))
        val incoming = snapshot(listOf(DrawerAppOverrideSnapshot("new.pkg", "Main", "New", icon)))
        val beforeItems = db.workspaceItemDao().getAll()
        val beforePages = db.workspacePageDao().getAll()
        val preview = repo.restorePreview(incoming) { true }

        profile = null
        rejected { repo.exportLayout() }
        rejected { repo.restorePreview(incoming) { true } }
        rejected { repo.applyRestore(incoming, preview.drawerOverrideProfileSerial) }
        profile = -1
        rejected { repo.exportLayout() }
        var exportCalls = 0
        resolveProfile = { if (++exportCalls == 1) 42 else null }
        rejected { repo.exportLayout() }
        resolveProfile = { profile }
        profile = 7
        rejected { repo.applyRestore(incoming, preview.drawerOverrideProfileSerial) }
        var calls = 0
        resolveProfile = { if (++calls == 1) 42 else null }
        rejected { repo.applyRestore(incoming, 42) }
        assertEquals(beforeItems, db.workspaceItemDao().getAll())
        assertEquals(beforePages, db.workspacePageDao().getAll())
        assertEquals(listOf(prior), dao.getAll())
    }

    @Test
    fun stalePreviewCannotOverwriteANewerDrawerEdit() = runBlocking {
        val dao = db.drawerAppOverrideDao()
        val original = DrawerAppOverrideEntity("old.pkg", "Main", 42, "Old", null)
        dao.put(original)
        db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "before.pkg", className = "Main", container = "WORKSPACE", cellIndex = 1))
        val beforeItems = db.workspaceItemDao().getAll()
        val snapshot = snapshot(listOf(DrawerAppOverrideSnapshot("new.pkg", "Main", "New", icon)))
        val preview = repo.restorePreview(snapshot) { true }

        val changed = original.copy(customLabel = "Changed")
        dao.put(changed)
        rejected { repo.applyRestore(snapshot, preview.drawerOverrideProfileSerial, preview.drawerOverridesBefore) }
        assertEquals(listOf(changed), dao.getAll())
        assertEquals(beforeItems, db.workspaceItemDao().getAll())
    }

    @Test
    fun insertionFailureRollsBackDrawerAndWorkspaceTogether() = runBlocking {
        val dao = db.drawerAppOverrideDao()
        val prior = DrawerAppOverrideEntity("old.pkg", "Main", 42, "Old", null)
        dao.put(prior)
        db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "before.pkg", className = "Main", container = "WORKSPACE", cellIndex = 1))
        val beforeItems = db.workspaceItemDao().getAll()
        val beforePages = db.workspacePageDao().getAll()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_drawer_insert BEFORE INSERT ON drawer_app_overrides BEGIN SELECT RAISE(ABORT, 'fixture'); END")
        try {
            repo.applyRestore(snapshot(listOf(DrawerAppOverrideSnapshot("new.pkg", "Main", "New", null))), 42)
            throw AssertionError("Expected insertion failure")
        } catch (_: SQLiteException) {
        }
        assertEquals(beforeItems, db.workspaceItemDao().getAll())
        assertEquals(beforePages, db.workspacePageDao().getAll())
        assertEquals(listOf(prior), dao.getAll())
    }

    @Test
    fun v11RejectsMalformedDuplicateOversizedAndProfileBearingEntries() = runBlocking {
        val unicode = snapshot(listOf(DrawerAppOverrideSnapshot("valid.pkg", "Главная", "Имя", null)))
        assertEquals(unicode, LayoutSnapshot.fromJson(unicode.toJson()))

        fun entry() = JSONObject().put("package", "valid.pkg").put("class", "Main").put("customLabel", "Name")
        fun json(array: Any?) = JSONObject(snapshot(emptyList()).toJson()).put("drawerOverrides", array).toString()
        suspend fun bad(array: Any?) = rejected { LayoutSnapshot.fromJson(json(array)) }
        rejected { LayoutSnapshot.fromJson(JSONObject(snapshot(emptyList()).toJson()).apply { remove("drawerOverrides") }.toString()) }
        bad(JSONObject.NULL)
        bad("not an array")
        bad(JSONArray().put(entry().put("userSerial", 7)))
        bad(JSONArray().put(entry().put("shortcutId", "shortcut")))
        bad(JSONArray().put(entry().put("package", "")))
        bad(JSONArray().put(entry().put("package", "a".repeat(256))))
        bad(JSONArray().put(entry().put("class", "invalid/class")))
        bad(JSONArray().put(entry().put("customLabel", 10)))
        bad(JSONArray().put(entry().put("customLabel", "  ")))
        val limit = "\uD801\uDC00".repeat(512)
        fun labeled(label: String) = snapshot(listOf(DrawerAppOverrideSnapshot("valid.pkg", "Main", label, null)))
        assertEquals(labeled(limit), LayoutSnapshot.fromJson(labeled(limit).toJson()))
        bad(JSONArray().put(entry().put("customLabel", limit + "x")))
        rejected { labeled(limit + "x").validateCollisions() }
        bad(JSONArray().put(entry().put("icon", JSONArray())))
        bad(JSONArray().put(entry().put("icon", JSONObject().put("type", "builtin").put("name", "unknown"))))
        bad(JSONArray().put(entry()).put(entry().put("customLabel", "Duplicate")))
        val many = JSONArray()
        repeat(1025) { many.put(JSONObject().put("package", "valid.pkg").put("class", "Main$it")) }
        bad(many)
        val rawJson = snapshot(emptyList()).toJson()
        rejected {
            LayoutSnapshot.fromJson(rawJson.replace("\"drawerOverrides\":[]", "\"drawerOverrides\":[{\"package\":\"valid.pkg\",\"package\":\"other.pkg\",\"class\":\"Main\"}]"))
        }
        rejected {
            LayoutSnapshot.fromJson(rawJson.replace("\"drawerOverrides\":[]", "\"drawerOverrides\":[{\"package\":\"valid.pkg\",\"class\":\"Main\",\"icon\":{\"type\":\"builtin\",\"type\":\"builtin\",\"name\":\"clock\"}}]"))
        }
        rejected {
            LayoutSnapshot.fromJson(rawJson.replace("\"version\":11", "\"version\":11,\"version\":11"))
        }
        rejected { LayoutSnapshot.fromJson(JSONObject(snapshot(emptyList()).toJson()).put("version", 10).toString()) }
        rejected { LayoutSnapshot.fromJson(json(JSONArray().put(entry().put("customLabel", "é".repeat(LAYOUT_MAX_JSON_BYTES / 2 + 1))))) }
        rejected { snapshot(listOf(DrawerAppOverrideSnapshot("valid.pkg", "Main", "x".repeat(LAYOUT_MAX_JSON_BYTES + 1), null))).toJson() }
    }

    @Test
    fun drawerIconBudgetIsEnforcedBeforeRestore() = runBlocking {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        try {
            val random = Random(1234L)
            bitmap.setPixels(IntArray(96 * 96) { random.nextInt() or -0x1000000 }, 0, 96, 0, 0, 96, 96)
            val png = ByteArrayOutputStream()
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png))
            val encoded = PinIconOverride.Image(Base64.getEncoder().encodeToString(png.toByteArray())).encode()
            val array = JSONArray()
            repeat(PIN_ICON_MAX_TOTAL_CHARS / encoded.length + 1) { index ->
                array.put(JSONObject().put("package", "valid.pkg").put("class", "Main$index").put("icon", JSONObject(encoded)))
            }
            val json = JSONObject(snapshot(emptyList()).toJson()).put("drawerOverrides", array).toString()
            rejected { LayoutSnapshot.fromJson(json) }
            assertTrue(db.drawerAppOverrideDao().getAll().isEmpty())
            assertTrue(db.workspaceItemDao().getAll().isEmpty())
        } finally { bitmap.recycle() }
    }
}
