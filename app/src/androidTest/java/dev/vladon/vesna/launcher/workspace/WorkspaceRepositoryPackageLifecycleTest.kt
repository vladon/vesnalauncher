package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceRepositoryPackageLifecycleTest {
    @Test
    fun disabledPackageKeepsAllItsPinsAndOnlyUninstallDissolvesItsFolder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .build()
        try {
            val dao = db.workspaceItemDao()
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                dao, db, folders, context.getSharedPreferences("package_lifecycle_test", Context.MODE_PRIVATE),
            )
            val packageName = "dev.vladon.qa.disabled"
            val pin = WorkspaceItemEntity(
                packageName = packageName,
                className = "$packageName.MainActivity",
                container = Container.WORKSPACE.name,
                cellIndex = 6,
            )
            val folder = FolderEntity(title = "Pinned apps", cellIndex = 14)
            val folderId = folders.insert(folder)
            listOf(
                pin,
                pin.copy(container = Container.DOCK.name, cellIndex = 2, pageId = null),
                pin.copy(folderId = folderId, cellIndex = 0, pageId = null),
                pin.copy(userSerial = 10, cellIndex = 5),
                pin.copy(packageName = "dev.vladon.qa.other", className = "Other", folderId = folderId, cellIndex = 1, pageId = null),
            ).forEach { dao.insert(it) }
            val before = dao.getAll()

            repository.confirmInstalledPackages { _, _ -> false }

            assertEquals(before, dao.getAll())
            assertEquals(folder.copy(id = folderId), folders.getById(folderId))

            repository.removeAllForPackage(packageName, userSerial = 10)

            assertEquals(before.filter { it.userSerial == 0L }, dao.getAll())
            assertEquals(folder.copy(id = folderId), folders.getById(folderId))

            repository.removeAllForPackage(packageName, userSerial = 0)

            val sibling = before.single { it.packageName != packageName }
            assertEquals(
                listOf(sibling.copy(folderId = null, cellIndex = folder.cellIndex, pageId = DEFAULT_WORKSPACE_PAGE_ID)),
                dao.getAll(),
            )
            assertNull(folders.getById(folderId))
        } finally {
            db.close()
        }
    }

    @Test
    fun removalDoesNotDissolveFolderAroundProtectedMember() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val dao = db.workspaceItemDao()
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                dao, db, folders, context.getSharedPreferences("protected-folder-${java.util.UUID.randomUUID()}", Context.MODE_PRIVATE),
            )
            val folderId = folders.insert(FolderEntity(title = "Mixed", cellIndex = 4, exactX = 0f, exactY = 1.5f))
            dao.insert(WorkspaceItemEntity(packageName = "removed", className = "Main", container = "WORKSPACE",
                cellIndex = 0, folderId = folderId, pageId = null))
            val keptId = dao.insert(WorkspaceItemEntity(packageName = "pending", className = "Main", container = "WORKSPACE",
                cellIndex = 1, userSerial = 10, folderId = folderId, pageId = null, restoredPending = true))
            val kept = dao.getAll().single { it.id == keptId }
            assertTrue(repository.removeAllForPackage("removed", 0))
            assertEquals(kept, dao.getAll().single())
            assertEquals(1.5f, folders.getById(folderId)?.exactY)
            repository.confirmInstalledPackages { pkg, serial -> pkg == "pending" && serial == 10L }
            assertTrue(repository.removeAllForPackage("pending", 10))
            assertTrue(dao.getAll().isEmpty())
            assertNull(folders.getById(folderId))
        } finally {
            db.close()
        }
    }

    @Test
    fun liveUninstallRollsBackPackagePinsWhenFolderDissolutionFails() = runBlocking {
        verifyCleanupRollback { repository, packageName, _ ->
            repository.removeAllForPackage(packageName, userSerial = 10)
        }
    }

    private suspend fun verifyCleanupRollback(
        cleanup: suspend (WorkspaceRepository, String, AppKey) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .build()
        try {
            val dao = db.workspaceItemDao()
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                dao, db, folders, context.getSharedPreferences("package_lifecycle_test", Context.MODE_PRIVATE),
            )
            val pageId = requireNotNull(repository.createPage())
            val folder = FolderEntity(title = "Work tools", cellIndex = 14, pageId = pageId)
            val folderId = folders.insert(folder)
            val packageName = "dev.vladon.qa.bothprofiles"
            val pin = WorkspaceItemEntity(
                packageName = packageName, className = "Main", container = Container.WORKSPACE.name, cellIndex = 6,
            )
            val survivor = AppKey("dev.vladon.qa.survivor", "Main")
            listOf(
                pin,
                pin.copy(userSerial = 10, pageId = pageId),
                pin.copy(userSerial = 10, container = Container.DOCK.name, cellIndex = 2, pageId = null),
                pin.copy(userSerial = 10, folderId = folderId, cellIndex = 0, pageId = null),
                pin.copy(packageName = survivor.packageName, folderId = folderId, cellIndex = 1, pageId = null),
            ).forEach { dao.insert(it) }
            val before = dao.getAll().sortedBy { it.id }
            val sqlite = db.openHelper.writableDatabase
            val failpoint = "package cleanup folder delete interrupted"
            sqlite.execSQL(
                "CREATE TRIGGER fail_package_cleanup BEFORE DELETE ON folders WHEN OLD.id = $folderId " +
                    "BEGIN SELECT RAISE(ABORT, '$failpoint'); END",
            )

            val failure = runCatching { cleanup(repository, packageName, survivor) }.exceptionOrNull()
            assertEquals("Failed cleanup must leave all original pins and folder membership", before, dao.getAll().sortedBy { it.id })
            assertEquals(folder.copy(id = folderId), folders.getById(folderId))
            assertTrue("Expected the installed SQLite failpoint, got $failure", failure is SQLiteConstraintException &&
                failure.message.orEmpty().contains(failpoint))

            sqlite.execSQL("DROP TRIGGER fail_package_cleanup")
            cleanup(repository, packageName, survivor)
            val personalPin = before.single { it.packageName == packageName && it.userSerial == 0L }
            val remainingMember = before.single { it.packageName == survivor.packageName }
            assertEquals(
                listOf(personalPin, remainingMember.copy(folderId = null, cellIndex = folder.cellIndex, pageId = pageId)),
                dao.getAll().sortedBy { it.id },
            )
            assertNull(folders.getById(folderId))
        } finally {
            db.close()
        }
    }
}
