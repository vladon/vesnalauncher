package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderEditPersistenceTest {
    @Test
    fun editsAreAtomicStaleSafeAndKeepMembershipsThroughMovesAndCollapse() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefName = "folder-edit-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val protectedPrefs = context.getSharedPreferences("$prefName-targets", Context.MODE_PRIVATE)
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs, GestureTargetStore(protectedPrefs) { it == 0L })
            val folderId = db.folderDao().insert(FolderEntity(title = "Before", cellIndex = 6, pageId = 1))
            val ids = listOf(0L, 10L, 0L).mapIndexed { rank, user ->
                db.workspaceItemDao().insert(WorkspaceItemEntity(
                    packageName = "same.app", className = "same.app.Main", userSerial = user,
                    container = "WORKSPACE", cellIndex = rank, folderId = folderId, pageId = null,
                ))
            }
            val original = Folder(folderId, "Before", 6, 1)
            val access = FolderRenameAccess().apply { allowed.set(true) }
            val up = FolderAction.Global(GestureAction.OPEN_DRAWER)
            val down = FolderAction.App(AppKey("work.app", "work.app.Main", 10))
            val tap = FolderAction.Global(GestureAction.OPEN_SEARCH)
            assertTrue(repo.editFolder(original, "After", true, up, down, tap, access, 0) { true })
            assertFalse(repo.editFolder(original, "Stale", false, FolderAction.None, FolderAction.None, FolderAction.FirstItem, access, 0) { true })
            val edited = original.copy(title = "After", swipeToOpen = true, swipeUpAction = up, swipeDownAction = down, tapAction = tap)
            assertTrue(repo.editFolder(edited, "After", false, up, down, tap, access, 0) { true })
            val disabled = requireNotNull(db.folderDao().getById(folderId))
            assertEquals(up, folderActionFromStorage(disabled.swipeUpAction))
            assertEquals(tap, folderActionFromStorage(disabled.tapAction, FolderAction.FirstItem))
            assertTrue(repo.editFolder(edited.copy(swipeToOpen = false), "After", true, up, down, tap, access, 0) { true })
            val changed = FolderAction.App(AppKey("other.work", "other.work.Main", 10))
            assertFalse(repo.editFolder(edited, "Blocked", true, up, changed, tap, access, 0) { false })
            access.generation.incrementAndGet()
            assertFalse(repo.editFolder(edited, "Locked", false, up, down, tap, access, 0) { true })
            assertEquals("After", db.folderDao().getById(folderId)?.title)
            WorkspacePreferences(prefs).layoutLocked = true
            assertFalse(repo.moveFolderToDock(edited, 0))
            WorkspacePreferences(prefs).layoutLocked = false
            assertTrue(repo.moveFolderToDock(edited, 0))
            val dockFolder = edited.copy(pageId = null, container = Container.DOCK, cellIndex = 0)
            val row = requireNotNull(db.folderDao().getById(folderId))
            assertEquals(up, folderActionFromStorage(row.swipeUpAction))
            assertTrue(requireNotNull(row.swipeDownAction).startsWith(GestureTargetStore.TOKEN_PREFIX))
            assertFalse(requireNotNull(row.swipeDownAction).contains("work.app"))
            assertEquals(down, repo.savedLayout.first().folders.single { it.id == folderId }.swipeDownAction)
            assertEquals(tap, folderActionFromStorage(row.tapAction, FolderAction.FirstItem))
            assertTrue(row.swipeToOpen)
            val defaultPage = FolderAction.Global(GestureAction.DEFAULT_PAGE)
            val dockAccess = FolderRenameAccess().apply { allowed.set(true) }
            assertTrue(repo.editFolder(dockFolder, "After", true, defaultPage, defaultPage, defaultPage, dockAccess, 0) { true })
            val updatedRow = requireNotNull(db.folderDao().getById(folderId))
            assertEquals(defaultPage, folderActionFromStorage(updatedRow.swipeUpAction))
            assertEquals(defaultPage, folderActionFromStorage(updatedRow.swipeDownAction))
            assertEquals(defaultPage, folderActionFromStorage(updatedRow.tapAction, FolderAction.FirstItem))
            val updatedDockFolder = dockFolder.copy(swipeUpAction = defaultPage, swipeDownAction = defaultPage, tapAction = defaultPage)
            val removed = requireNotNull(repo.unpinFolder(updatedDockFolder))
            assertEquals(FolderRestoreResult.RESTORED, repo.restoreFolder(removed))
            assertEquals(ids, db.workspaceItemDao().folderMembersInOrder(folderId).map { it.id })
            assertEquals(FolderRemovalResult.REMOVED, repo.removeFromFolder(ids[0], folderId, 1))
            assertEquals(FolderRemovalResult.REMOVED, repo.removeFromFolder(ids[1], folderId, 1))
            assertNull(db.folderDao().getById(folderId))
            val after = db.workspaceItemDao().getAll()
            assertEquals(ids.toSet(), after.map { it.id }.toSet())
            assertTrue(after.all { it.folderId == null })
            assertEquals(10L, after.single { it.id == ids[1] }.userSerial)
        } finally {
            db.close()
            context.deleteSharedPreferences(prefName)
            context.deleteSharedPreferences("$prefName-targets")
        }
    }

    @Test
    fun systemGestureActionsRoundTripInEveryFolderBinding() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefName = "system-folder-actions-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val folderId = db.folderDao().insert(FolderEntity(title = "System", cellIndex = 6, pageId = 1))
            var folder = Folder(folderId, "System", 6, 1)
            val access = FolderRenameAccess().apply { allowed.set(true) }
            for (gesture in listOf(GestureAction.EXPAND_QUICK_SETTINGS, GestureAction.RECENT_APPS, GestureAction.SCREEN_LOCK, GestureAction.TOGGLE_NOTIFICATION_BAR)) {
                val action = FolderAction.Global(gesture)
                assertTrue(repo.editFolder(folder, "System", true, action, action, action, access, 0) { true })
                val row = requireNotNull(db.folderDao().getById(folderId))
                assertEquals(action, folderActionFromStorage(row.swipeUpAction))
                assertEquals(action, folderActionFromStorage(row.swipeDownAction))
                assertEquals(action, folderActionFromStorage(row.tapAction, FolderAction.FirstItem))
                for (stored in listOf(row.swipeUpAction, row.swipeDownAction, row.tapAction)) {
                    val json = JSONObject(requireNotNull(stored))
                    assertEquals(2, json.length())
                    assertEquals("global", json.getString("kind"))
                    assertEquals(gesture.preferenceValue, json.getString("action"))
                }
                folder = folder.copy(swipeToOpen = true, swipeUpAction = action, swipeDownAction = action, tapAction = action)
            }
        } finally {
            db.close()
            context.deleteSharedPreferences(prefName)
        }
    }

    @Test
    fun queuedFolderEditRollsBackWhenAccessIsRevoked() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefName = "queued-folder-edit-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val release = CompletableDeferred<Unit>()
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val folderId = db.folderDao().insert(FolderEntity(title = "Original", cellIndex = 6, pageId = 1))
            val folder = Folder(folderId, "Original", 6, 1)
            val access = FolderRenameAccess().apply { allowed.set(true) }
            val held = CompletableDeferred<Unit>()
            val transaction = async(Dispatchers.IO) {
                db.withTransaction {
                    held.complete(Unit)
                    release.await()
                }
            }
            held.await()
            val edit = async(Dispatchers.IO) {
                repo.editFolder(
                    folder, "Changed", true,
                    FolderAction.Global(GestureAction.OPEN_DRAWER),
                    FolderAction.Global(GestureAction.OPEN_SEARCH),
                    FolderAction.FirstItem, access, 0,
                ) { true }
            }
            access.generation.incrementAndGet()
            release.complete(Unit)
            transaction.await()
            assertFalse(edit.await())
            val row = requireNotNull(db.folderDao().getById(folderId))
            assertEquals("Original", row.title)
            assertFalse(row.swipeToOpen)
            assertNull(row.swipeUpAction)
            assertNull(row.swipeDownAction)
        } finally {
            release.complete(Unit)
            db.close()
            context.deleteSharedPreferences(prefName)
        }
    }
}
