package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.DockPinSnapshot
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.PinSnapshot
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.toDomain
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.IconPackResolver
import dev.vladon.vesna.launcher.platform.LauncherAppsAppDiscovery
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureBinding
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.ui.DRAWER_SHORTCUT
import dev.vladon.vesna.launcher.ui.LAUNCHER_ACTION_OWNER
import dev.vladon.vesna.launcher.ui.launcherActionBinding
import dev.vladon.vesna.launcher.ui.launcherActionPin
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherActionPinTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun discovery(owner: Context) = LauncherAppsAppDiscovery(owner, IconPackResolver(owner, AppearancePreferences(owner)))

    @Test
    fun onlyLocalCanonicalKeysResolveAndProfileRevocationStopsDispatch() {
        var revoked = false
        val owner = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (revoked && name == Context.LAUNCHER_APPS_SERVICE) null else super.getSystemService(name)
        }
        val discovery = discovery(owner)
        val page = PageTarget(UUID.randomUUID().toString(), 2)
        assertNull(owner.launcherActionPin(GestureAction.NONE, null))
        assertNull(owner.launcherActionPin(GestureAction.JUMP_TO_PAGE, null))
        assertNull(owner.launcherActionPin(GestureAction.JUMP_TO_PAGE, page.copy(pageId = 0)))
        assertNull(owner.launcherActionPin(GestureAction.OPEN_SEARCH, page))
        val drawer = requireNotNull(owner.launcherActionPin(GestureAction.OPEN_DRAWER, null))
        assertEquals(DRAWER_SHORTCUT, drawer.key.className)
        assertNull(owner.launcherActionBinding(drawer.key))
        val app = requireNotNull(owner.launcherActionPin(GestureAction.OPEN_SEARCH, null))
        val key = app.key
        val invalid = setOf(
            key.copy(packageName = "external.app"), key.copy(userSerial = key.userSerial + 1),
            key.copy(shortcutId = "published"), key.copy(legacyId = UUID.randomUUID().toString()),
            key.copy(className = "@vesna:drawer"), key.copy(className = "@vesna:target:personal:search"),
            key.copy(className = "@vesna:jump_page:${page.generation}:02"), key.copy(className = key.className + " "),
        )
        invalid.forEach { assertNull(owner.launcherActionBinding(it)) }
        assertNull(owner.launcherActionBinding(key.copy(className = SettingsActivity::class.java.name)))
        val resolved = discovery.resolveSavedActivities(invalid + key)
        assertEquals(setOf(key), resolved.keys)
        assertTrue(resolved.getValue(key).isSavedActivity)
        assertNotNull(resolved.getValue(key).icon)
        assertEquals(GestureBinding(GestureAction.OPEN_SEARCH), owner.launcherActionBinding(key))
        assertTrue(discovery.isActivityAvailable(key))
        assertFalse(AppLauncher(owner).launch(app))
        revoked = true
        assertNull(owner.launcherActionBinding(key))
        assertNull(owner.launcherActionPin(GestureAction.OPEN_SEARCH, null))
        assertFalse(discovery.isActivityAvailable(key))
        assertTrue(discovery.resolveSavedActivities(setOf(key)).isEmpty())
    }

    @Test
    fun restoredJumpsFollowPagePositionAndDeletedTargetsStayVisibleButInert() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val name = "action-pins-${UUID.randomUUID()}"
        try {
            val dao = db.workspaceItemDao()
            val repo = WorkspaceRepository(dao, db, db.folderDao(), context.getSharedPreferences(name, Context.MODE_PRIVATE)) { 0L }
            val second = requireNotNull(repo.createPage())
            val target = repo.jumpPageChoices().single { it.pageId == second }
            val key = requireNotNull(context.launcherActionPin(GestureAction.JUMP_TO_PAGE, target)).key
            val folder = db.folderDao().insert(FolderEntity(title = "Tools", pageId = 1, cellIndex = 1))
            val pin = WorkspaceItemEntity(packageName = key.packageName, className = key.className,
                container = "WORKSPACE", cellIndex = 0, customLabel = "Reading")
            dao.insert(pin)
            dao.insert(pin.copy(container = "DOCK", pageId = null, customLabel = "Dock"))
            dao.insert(pin.copy(folderId = folder, pageId = null, customLabel = "Inside"))
            val json = repo.exportLayout().toJson()
            assertFalse(json.contains(target.generation))
            assertTrue(repo.removeEmptyPage(second))
            val replacement = requireNotNull(repo.createPage())
            repo.applyRestore(LayoutSnapshot.fromJson(json))
            assertNull(repo.selectPageTarget(target))
            val restored = repo.jumpPageChoices().single { it.pageId == replacement }
            assertNotEquals(target.generation, restored.generation)
            val rows = dao.getAll().associateBy { it.customLabel }
            assertEquals(setOf("Reading", "Dock", "Inside"), rows.keys)
            assertEquals("DOCK", rows.getValue("Dock").container)
            assertNotNull(rows.getValue("Inside").folderId)
            rows.values.forEach { assertEquals(restored, context.launcherActionBinding(it.toDomain().key)?.pageTarget) }
            assertTrue(repo.removeEmptyPage(replacement))
            assertNotNull(repo.createPage())
            val stale = repo.exportLayout().toJson()
            assertFalse(stale.contains(restored.generation))
            repo.applyRestore(LayoutSnapshot.fromJson(stale))
            val retained = dao.getAll()
            assertEquals(rows.keys, retained.map { it.customLabel }.toSet())
            val orphan = retained.map { it.toDomain().key }.distinct().single()
            assertNull(context.launcherActionBinding(orphan))
            assertNotNull(discovery(context).resolveSavedActivities(setOf(orphan))[orphan]?.icon)
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun snapshotsRejectExternalMixedAndNonportableActionKeys() {
        val pkg = LAUNCHER_ACTION_OWNER
        val pin = PinSnapshot(pkg, "@vesna:page:0", 0, 0, null, null, "Mine", null)
        val layout = LayoutSnapshot(4, 5, true, listOf(0), emptyList(), emptyList(), listOf(pin))
        val original = layout.toJson()
        val simple = LayoutSnapshot.fromJson(original.replace(pin.className, "@vesna:search")).pins.single()
        assertEquals(GestureAction.OPEN_SEARCH, context.launcherActionBinding(AppKey(simple.packageName, simple.className))?.action)
        for (field in listOf("userSerial", "legacyId", "shortcutId", "intent")) {
            val injected = original.replace("\"class\":", "\"$field\":10,\"class\":")
            assertThrows(LayoutSnapshotException::class.java) { LayoutSnapshot.fromJson(injected) }
        }
        for (bad in listOf("@vesna:page:1", "@vesna:page:00", "@vesna:page:-1", "@vesna:none",
            "@vesna:jump_page:${UUID.randomUUID()}:1", "@vesna:target:work:1")) {
            assertThrows(LayoutSnapshotException::class.java) { LayoutSnapshot.fromJson(original.replace(pin.className, bad)) }
        }
        for (bad in listOf(pin.copy(packageName = "foreign"), pin.copy(shortcutId = "published"),
            pin.copy(legacyId = UUID.randomUUID().toString(), customLabel = null), pin.copy(swipeTarget = AppKey(pkg, "@vesna:search")))) {
            assertThrows(LayoutSnapshotException::class.java) { layout.copy(pins = listOf(bad)).validateCollisions() }
        }
        val dock = DockPinSnapshot(pkg, "@vesna:page:1", null, null, null)
        assertThrows(LayoutSnapshotException::class.java) { layout.copy(dock = listOf(dock)).validateCollisions() }
    }
}
