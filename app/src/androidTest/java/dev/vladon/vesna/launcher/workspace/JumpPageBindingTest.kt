package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.ui.FolderEditState
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JumpPageBindingTest {
    private fun database(context: Context, name: String? = null): LauncherDatabase =
        (if (name == null) Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
        else Room.databaseBuilder(context, LauncherDatabase::class.java, name))
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()

    @Test
    fun independentBindingsFollowPagesAcrossReorderAndRejectDeletedTargets() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-bindings-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val db = database(context)
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val first = repo.jumpPageChoices().single()
            val preferences = WorkspacePreferences(prefs)
            assertTrue(repo.bindJumpPage(null, first))
            val secondId = requireNotNull(repo.createPage())
            val thirdId = requireNotNull(repo.createPage())
            val choices = repo.jumpPageChoices()
            val second = choices.single { it.pageId == secondId }
            val third = choices.single { it.pageId == thirdId }
            for (gesture in GestureId.ALL) assertTrue(repo.bindJumpPage(gesture, second))
            assertTrue(repo.bindJumpPage(GestureId.PINCH_OUT, third))
            assertEquals(first, preferences.homeButtonBindingValue().pageTarget)
            assertEquals(second, preferences.gestureBindingValue(GestureId.SWIPE_UP).pageTarget)
            assertEquals(third, preferences.gestureBindingValue(GestureId.PINCH_OUT).pageTarget)

            assertTrue(repo.reorderPage(secondId, 2, choices.map { it.pageId }))
            assertEquals(listOf(first, third, second), repo.jumpPageChoices())
            assertEquals(secondId, repo.selectPageTarget(second))
            assertEquals(secondId, db.workspaceStateDao().get()?.activePageId)
            assertTrue(repo.removeEmptyPage(secondId))
            val replacement = requireNotNull(repo.createPage())
            assertNotEquals(secondId, replacement)
            assertNull(repo.selectPageTarget(second))
            val previous = prefs.getString(GestureId.PINCH_OUT.preferenceKey, null)
            assertFalse(repo.bindJumpPage(GestureId.PINCH_OUT, second))
            assertEquals(previous, prefs.getString(GestureId.PINCH_OUT.preferenceKey, null))
            assertEquals(thirdId, repo.selectPageTarget(third))
            assertTrue(repo.autoRemoveIfEmptied(thirdId))
            val replacementTarget = repo.jumpPageChoices().single { it.pageId == replacement }
            assertEquals(replacement, repo.selectPageTarget(replacementTarget))
            assertNull(repo.selectPageTarget(third, mainPageOnly = true))
            assertEquals(replacement, db.workspaceStateDao().get()?.activePageId)
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun staleChooserCannotOverwriteANewerGestureSelection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-stale-chooser-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val db = database(context)
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val target = repo.jumpPageChoices().single()
            assertTrue(repo.bindJumpPage(null, target))
            val preferences = WorkspacePreferences(prefs)
            val expected = preferences.gestureBindingValue(GestureId.SWIPE_UP)
            preferences.setGestureBinding(GestureId.SWIPE_UP, GestureAction.OPEN_SEARCH)
            assertFalse(repo.bindJumpPage(GestureId.SWIPE_UP, target, expected))
            assertEquals(GestureAction.OPEN_SEARCH, preferences.gestureBinding(GestureId.SWIPE_UP))
            assertEquals(target, preferences.homeButtonBindingValue().pageTarget)
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun bindingsSurviveDatabaseReopenButNotDatabaseReplacement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-recreate-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        var db = database(context, name)
        try {
            var repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val first = repo.jumpPageChoices().single()
            assertTrue(repo.bindJumpPage(null, first))
            assertTrue(repo.bindJumpPage(GestureId.SWIPE_DOWN, first))
            db.close()
            db = database(context, name)
            repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            assertEquals(first, repo.jumpPageChoices().single())
            assertEquals(first.pageId, repo.selectPageTarget(requireNotNull(WorkspacePreferences(prefs).homeButtonBindingValue().pageTarget)))
            db.close()
            context.deleteDatabase(name)
            db = database(context, name)
            repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val replacement = repo.jumpPageChoices().single()
            assertEquals(first.pageId, replacement.pageId)
            assertNotEquals(first.generation, replacement.generation)
            assertNull(repo.selectPageTarget(first))
            assertFalse(repo.bindJumpPage(null, first))
            assertEquals(first, WorkspacePreferences(prefs).gestureBindingValue(GestureId.SWIPE_DOWN).pageTarget)
            assertTrue(repo.bindJumpPage(null, replacement))
            assertEquals(replacement, WorkspacePreferences(prefs).homeButtonBindingValue().pageTarget)
        } finally {
            db.close()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun databaseRollbackCannotReassignAStaleTargetToAReusedNumericId() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-rollback-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val backup = java.io.File.createTempFile("jump-rollback-", ".db", context.cacheDir)
        var db = database(context, name)
        try {
            var repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            repo.jumpPageChoices().single()
            db.close()
            context.getDatabasePath(name).copyTo(backup, overwrite = true)

            db = database(context, name)
            repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val secondId = requireNotNull(repo.createPage())
            val oldTarget = repo.jumpPageChoices().single { it.pageId == secondId }
            assertTrue(repo.bindJumpPage(GestureId.DOUBLE_TAP, oldTarget))
            db.close()

            assertTrue(context.deleteDatabase(name))
            backup.copyTo(context.getDatabasePath(name), overwrite = true)
            db = database(context, name)
            repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val newSecondId = requireNotNull(repo.createPage())
            val newTarget = repo.jumpPageChoices().single { it.pageId == newSecondId }
            assertEquals(secondId, newSecondId)
            assertNotEquals(oldTarget.generation, newTarget.generation)
            assertNull(repo.selectPageTarget(oldTarget))
            assertFalse(repo.bindJumpPage(GestureId.SWIPE_DOWN, oldTarget))
            assertEquals(oldTarget, WorkspacePreferences(prefs).gestureBindingValue(GestureId.DOUBLE_TAP).pageTarget)
        } finally {
            db.close()
            backup.delete()
            context.deleteDatabase(name)
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun restoreQueuedAheadOfChooserCommitInvalidatesItsTarget() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-race-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val db = database(context)
        val release = CompletableDeferred<Unit>()
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs, personalProfileSerial = { 0L })
            val target = repo.jumpPageChoices().single()
            val snapshot = repo.exportLayout()
            val held = CompletableDeferred<Unit>()
            val blocker = async(Dispatchers.IO) { db.withTransaction { held.complete(Unit); release.await() } }
            held.await()
            val restore = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { repo.applyRestore(snapshot) }
            val commit = async(Dispatchers.IO) { repo.bindJumpPage(GestureId.DOUBLE_TAP, target) }
            val selection = async(Dispatchers.IO) { repo.selectPageTarget(target, mainPageOnly = true) }
            release.complete(Unit)
            blocker.await()
            restore.await()
            assertNull(selection.await())
            assertFalse(commit.await())
            assertEquals(GestureAction.NONE, WorkspacePreferences(prefs).gestureBinding(GestureId.DOUBLE_TAP))
            assertNull(repo.selectPageTarget(target, mainPageOnly = true))
            assertNotEquals(target.generation, repo.jumpPageChoices().single().generation)
        } finally {
            release.complete(Unit)
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun failedRestoreRollsBackPageIdentitiesAndKeepsExistingBinding() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-failed-restore-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val db = database(context)
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs, personalProfileSerial = { 0L })
            val target = repo.jumpPageChoices().single()
            assertTrue(repo.bindJumpPage(null, target))
            val snapshot = repo.exportLayout()
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER reject_page_generation BEFORE UPDATE OF pageTargetGeneration ON workspace_pages BEGIN SELECT RAISE(ABORT, 'rejected'); END"
            )
            try {
                repo.applyRestore(snapshot)
                throw AssertionError("Restore should fail")
            } catch (_: android.database.sqlite.SQLiteException) { }
            assertEquals(target, WorkspacePreferences(prefs).homeButtonBindingValue().pageTarget)
            assertEquals(target.pageId, repo.selectPageTarget(target))
            assertEquals(target, repo.jumpPageChoices().single())
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun malformedJumpPreferenceCannotDispatchOrBorrowAnotherTarget() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-malformed-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val db = database(context)
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val home: PageTarget = repo.jumpPageChoices().single()
            val secondId = requireNotNull(repo.createPage())
            val gesture: PageTarget = repo.jumpPageChoices().single { it.pageId == secondId }
            assertNotEquals(home.generation, gesture.generation)
            assertTrue(repo.bindJumpPage(null, home))
            assertTrue(repo.bindJumpPage(GestureId.DOUBLE_TAP, gesture))
            prefs.edit().putString(GestureId.DOUBLE_TAP.preferenceKey, "jump_page:not-a-valid-target").commit()
            val preferences = WorkspacePreferences(prefs)
            assertEquals(GestureAction.NONE, preferences.gestureBinding(GestureId.DOUBLE_TAP))
            assertNull(preferences.gestureBindingValue(GestureId.DOUBLE_TAP).pageTarget)
            assertEquals(home, preferences.homeButtonBindingValue().pageTarget)
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun folderTargetsExportPositionsAndRestoreWithoutWorkProfileLeaks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-backup-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val sourceDb = database(context)
        val destinationDb = database(context)
        try {
            val source = WorkspaceRepository(sourceDb.workspaceItemDao(), sourceDb, sourceDb.folderDao(), prefs, personalProfileSerial = { 0L })
            val sourceSecond = requireNotNull(source.createPage())
            val sourceTargets = source.jumpPageChoices()
            val first = sourceTargets.first()
            val second = sourceTargets.single { it.pageId == sourceSecond }
            val personalId = sourceDb.folderDao().insert(FolderEntity(
                title = "Personal", cellIndex = 2, pageId = first.pageId, swipeToOpen = true,
                swipeUpAction = FolderAction.JumpToPage(second).toFolderActionStorage(),
                swipeDownAction = FolderAction.App(AppKey("private.work", "Main", 10)).toFolderActionStorage(),
                tapAction = FolderAction.JumpToPage(first).toFolderActionStorage(),
            ))
            sourceDb.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "personal", className = "Main", container = "WORKSPACE", cellIndex = 0, folderId = personalId))
            val hiddenId = sourceDb.folderDao().insert(FolderEntity(title = "Secret work folder", cellIndex = 8, pageId = first.pageId))
            sourceDb.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "private.work", className = "Main", userSerial = 10, container = "WORKSPACE", cellIndex = 0, folderId = hiddenId))
            val json = source.exportLayout().toJson()
            assertTrue(json.contains("\"version\":11"))
            assertTrue(source.exportLayout().copy(drawerOverrides = null).toJson().contains("\"version\":10"))
            assertFalse(json.contains(first.generation))
            assertFalse(json.contains(second.generation))
            assertFalse(json.contains("private.work"))
            assertFalse(json.contains("Secret work folder"))
            val snapshot = LayoutSnapshot.fromJson(json)
            assertEquals(FolderAction.SnapshotPage(1), snapshot.folders.single().swipeUpAction)
            assertEquals(FolderAction.None, snapshot.folders.single().swipeDownAction)
            assertEquals(FolderAction.SnapshotPage(0), snapshot.folders.single().tapAction)

            val destination = WorkspaceRepository(destinationDb.workspaceItemDao(), destinationDb, destinationDb.folderDao(), prefs, personalProfileSerial = { 0L })
            val removed = destinationDb.workspacePageDao().insert(WorkspacePageEntity(rank = 1))
            assertEquals(1, destinationDb.workspacePageDao().deleteIfEmpty(removed))
            val differentId = destinationDb.workspacePageDao().insert(WorkspacePageEntity(rank = 1))
            assertNotEquals(second.pageId, differentId)
            val oldTarget = destination.jumpPageChoices().first()
            val workId = destinationDb.folderDao().insert(FolderEntity(
                title = "Retained work", cellIndex = 12, pageId = oldTarget.pageId,
                tapAction = FolderAction.JumpToPage(oldTarget).toFolderActionStorage(),
            ))
            destinationDb.workspaceItemDao().insert(WorkspaceItemEntity(packageName = "work.retained", className = "Main", userSerial = 10, container = "WORKSPACE", cellIndex = 0, folderId = workId))
            destination.applyRestore(snapshot)
            val folders = destinationDb.folderDao().getAll()
            val restored = folders.single { it.title == "Personal" }
            val restoredUp = folderActionFromStorage(restored.swipeUpAction) as FolderAction.JumpToPage
            val restoredTap = folderActionFromStorage(restored.tapAction, FolderAction.FirstItem) as FolderAction.JumpToPage
            assertEquals(differentId, restoredUp.target.pageId)
            assertEquals(oldTarget.pageId, restoredTap.target.pageId)
            assertNotEquals(oldTarget.generation, restoredTap.target.generation)
            assertEquals(differentId, destination.selectPageTarget(restoredUp.target))
            assertNull(destination.selectPageTarget(oldTarget))
            assertEquals(FolderAction.JumpToPage(oldTarget), folderActionFromStorage(folders.single { it.id == workId }.tapAction))
            assertFalse(destination.exportLayout().toJson().contains("work.retained"))

            fun rejected(value: String) {
                try { LayoutSnapshot.fromJson(value); throw AssertionError("Invalid jump target accepted") }
                catch (_: LayoutSnapshotException) { }
            }
            rejected(json.replace("\"page\":1}", "\"page\":99}"))
            rejected(json.replace("\"page\":1}", "\"page\":-1}"))
            rejected(json.replace("\"page\":1}", "\"page\":1.5}"))
            rejected(json.replace("\"jump_position\"", "\"jump\""))
            val downgraded = org.json.JSONObject(json).apply { remove("drawerOverrides"); put("version", 9) }
            rejected(downgraded.toString())
            val legacy = snapshot.copy(drawerOverrides = null, folders = snapshot.folders.map { it.copy(swipeUpAction = FolderAction.None, tapAction = FolderAction.FirstItem) })
            assertEquals(legacy, LayoutSnapshot.fromJson(legacy.toJson()))
            assertEquals(legacy, LayoutSnapshot.fromJson(org.json.JSONObject(legacy.toJson()).put("version", 9).toString()))
        } finally {
            sourceDb.close()
            destinationDb.close()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun folderDraftSurvivesRecreationAndRefusesADeletedPage() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "jump-folder-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val db = database(context)
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val second = requireNotNull(repo.createPage())
            val target = repo.jumpPageChoices().single { it.pageId == second }
            val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 4, pageId = 1))
            val folder = Folder(folderId, "Folder", 4, 1)
            val action = FolderAction.JumpToPage(target)
            val draft = FolderEditState(folder, true, 0).apply { up = action; down = action; tap = action; picker = 2; pagePicker = true }
            val restored = requireNotNull(FolderEditState.fromBundle(draft.toBundle(), 0))
            assertEquals(action, restored.up)
            assertEquals(action, restored.down)
            assertEquals(action, restored.tap)
            assertTrue(restored.pagePicker)
            val access = FolderRenameAccess().apply { allowed.set(true) }
            assertTrue(repo.editFolder(folder, "Folder", true, action, action, action, access, 0) { true })
            val persisted = requireNotNull(db.folderDao().getById(folderId))
            assertEquals(action, folderActionFromStorage(persisted.swipeUpAction))
            assertEquals(action, folderActionFromStorage(persisted.swipeDownAction))
            assertEquals(action, folderActionFromStorage(persisted.tapAction))
            assertTrue(repo.removeEmptyPage(second))
            val edited = folder.copy(swipeToOpen = true, swipeUpAction = action, swipeDownAction = action, tapAction = action)
            assertTrue(repo.editFolder(edited, "Renamed", true, action, action, action, access, 0) { true })
            assertNull(repo.selectPageTarget(target))
            val freshFolderId = db.folderDao().insert(FolderEntity(title = "Other", cellIndex = 5, pageId = 1))
            assertFalse(repo.editFolder(Folder(freshFolderId, "Other", 5, 1), "Other", true, action, action, action, access, 0) { true })
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
        }
    }
}
