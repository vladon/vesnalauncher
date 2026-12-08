package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshotException
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherCatalogueReadyTest {
    @Test(timeout = 15_000)
    fun emptyCatalogueBecomesReadyOnlyAfterDiscoveryFinishes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "catalogue-ready-${UUID.randomUUID()}"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val discovery = object : AppDiscovery {
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
                started.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                return emptyList()
            }
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
        }
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val controller = LauncherController(scope, discovery, AppLauncher(context), repository, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            assertTrue(started.await(10, TimeUnit.SECONDS))
            assertFalse(controller.state.value.catalogueReady)
            release.countDown()
            val loaded = controller.state.first { it.catalogueReady }
            assertTrue(loaded.apps.isEmpty())
        } finally {
            release.countDown()
            scope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun resumeRefreshKeepsIconsInTheDrawerAndWorkspace() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "catalogue-resume-${UUID.randomUUID()}"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val key = AppKey("qa.icon", "Main")
        val icon = ColorDrawable(Color.RED)
        val discovery = object : AppDiscovery {
            @Volatile var label = "Before"
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> =
                listOf(LauncherApp(key, label, if (decodeIconsFor == null || key in decodeIconsFor) icon else null))
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
        }
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            assertTrue(repository.insertWorkspaceAt(LauncherApp(key, "Before", icon), 0))
            val controller = LauncherController(scope, discovery, AppLauncher(context), repository, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            withTimeout(10_000) {
                controller.state.first {
                    val app = (it.workspaceCells[0] as? CellContent.App)?.app
                    app?.label == "Before" && app.icon != null
                }
            }
            discovery.label = "After"
            controller.refreshCatalogue()
            val refreshed = withTimeout(10_000) {
                controller.state.first {
                    it.apps.singleOrNull()?.label == "After" &&
                        (it.workspaceCells[0] as? CellContent.App)?.app?.label == "After"
                }
            }
            assertTrue("Drawer icon disappeared after resume", refreshed.apps.single().icon != null)
            assertTrue("Workspace icon disappeared after resume", (refreshed.workspaceCells[0] as CellContent.App).app.icon != null)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun emptyCatalogueAndTransientRefreshFailureDoNotLosePinsOrLiveRemoval() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "catalogue-retention-${UUID.randomUUID()}"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val events = MutableSharedFlow<PackageEvent>()
        val initialPasses = CountDownLatch(1)
        val failure = CountDownLatch(1)
        val retryStarted = CountDownLatch(1)
        val releaseRetry = CountDownLatch(1)
        val discovery = object : AppDiscovery {
            @Volatile var failNext = false
            @Volatile var blockNext = false
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
                if (failNext) {
                    failNext = false
                    failure.countDown()
                    throw IllegalStateException("profile temporarily unavailable")
                }
                if (blockNext) {
                    blockNext = false
                    retryStarted.countDown()
                    releaseRetry.await(10, TimeUnit.SECONDS)
                }
                initialPasses.countDown()
                return emptyList()
            }
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = false
        }
        try {
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            val dao = db.workspaceItemDao()
            val folderId = db.folderDao().insert(dev.vladon.vesna.launcher.data.FolderEntity(title = "Mixed", cellIndex = 8))
            val workId = dao.insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                packageName = "shared", className = "Main", container = "WORKSPACE", cellIndex = 4,
                userSerial = 10, exactX = 0f, exactY = 1.5f,
            ))
            dao.insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                packageName = "shared", className = "Main", container = "WORKSPACE", cellIndex = 2,
            ))
            dao.insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                packageName = "work.dock", className = "Main", container = "DOCK", cellIndex = 0, userSerial = 10,
            ))
            dao.insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                packageName = "work.member", className = "Main", container = "WORKSPACE", cellIndex = 0, userSerial = 10, folderId = folderId,
            ))
            dao.insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                packageName = "personal.member", className = "Main", container = "WORKSPACE", cellIndex = 1, folderId = folderId,
            ))
            val before = dao.getAll()
            val folder = db.folderDao().getById(folderId)
            val repo = WorkspaceRepository(dao, db, db.folderDao(), context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
            val controller = LauncherController(scope, discovery, AppLauncher(context), repo, testWorkspaceIconCache(context), db.widgetDao(), events)
            withTimeout(10_000) { controller.state.first { it.catalogueReady } }
            assertTrue(initialPasses.await(10, TimeUnit.SECONDS))
            assertEquals(before, dao.getAll())
            assertEquals(folder, db.folderDao().getById(folderId))
            discovery.failNext = true
            events.emit(PackageEvent.Added("new.install", 0))
            assertTrue(failure.await(10, TimeUnit.SECONDS))
            discovery.blockNext = true
            events.emit(PackageEvent.Removed("shared", 10, Long.MAX_VALUE))
            assertTrue(retryStarted.await(10, TimeUnit.SECONDS))
            assertTrue(dao.getAll().any { it.id == workId })
            releaseRetry.countDown()
            withTimeout(10_000) {
                while (dao.getAll().any { it.id == workId }) kotlinx.coroutines.delay(10)
            }
            assertEquals(before.filterNot { it.id == workId }, dao.getAll())
            assertEquals(folder, db.folderDao().getById(folderId))
        } finally {
            releaseRetry.countDown()
            scope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun queuedOldPageSelectionCannotOverrideRestoredSelection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "restore-page-epoch-${UUID.randomUUID()}"
        val dispatcher = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(Job() + dispatcher)
        val blocked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val discovery = object : AppDiscovery {
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> = emptyList()
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = false
        }
        try {
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            db.workspacePageDao().insert(dev.vladon.vesna.launcher.data.WorkspacePageEntity(rank = 1))
            val folderId = db.folderDao().insert(dev.vladon.vesna.launcher.data.FolderEntity(title = "Work", cellIndex = 4))
            for (index in 0..1) db.workspaceItemDao().insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                packageName = "work.$index", className = "Main", container = "WORKSPACE",
                cellIndex = index, userSerial = 10, folderId = folderId,
            ))
            val workFolder = Folder(folderId, "Work", 4, DEFAULT_WORKSPACE_PAGE_ID)
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val controller = LauncherController(scope, discovery, AppLauncher(context), repo, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            withTimeout(10_000) { controller.state.first { it.catalogueReady && it.pageIds.size == 2 } }
            val oldEpoch = controller.workspacePageEpoch
            scope.launch {
                blocked.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            assertTrue(blocked.await(10, TimeUnit.SECONDS))
            // Restore reuses the existing page IDs; a stale selection must not select page 2.
            controller.selectWorkspacePage(2L)
            controller.moveFolderToDock(workFolder, 0)
            controller.previewWorkspacePageForDrag(2L)
            controller.prepareForLayoutRestore()
            val firstPage = repo.applyRestore(dev.vladon.vesna.launcher.data.LayoutSnapshot(
                4, 5, true, listOf(0, 1), emptyList(), emptyList(), emptyList(),
            ))
            controller.onLayoutRestored(firstPage)
            controller.finishLayoutRestore()
            val requiredRevision = controller.workspacePageGestureState.value.requiredLayoutRevision
            assertTrue(requiredRevision > 0)
            assertTrue(controller.state.value.layoutRestoreRevision != requiredRevision)
            assertFalse(controller.commitWorkspaceGesture(oldEpoch) { repo.moveFolderToDock(workFolder, 0) })
            val retainedFolder = db.folderDao().getById(folderId)
            controller.finishWorkspacePagePreview(2L)
            release.countDown()
            withTimeout(10_000) { withContext(dispatcher) { } }
            val pages = db.workspacePageDao().getAll().sortedBy { it.rank }
            assertEquals(listOf(1L, 2L), pages.map { it.id })
            assertEquals(1L, db.workspaceStateDao().get()?.activePageId)
            val shown = withTimeout(10_000) {
                controller.state.first { it.layoutRestoreRevision == requiredRevision }
            }
            assertEquals(1L, shown.activePageId)
            assertEquals(retainedFolder, db.folderDao().getById(folderId))
            assertEquals("WORKSPACE", retainedFolder?.container)
            assertEquals(2, db.workspaceItemDao().getAll().count { it.folderId == folderId && it.userSerial == 10L })

            val beforeFailedRestore = controller.workspacePageGestureState.value
            controller.prepareForLayoutRestore()
            val duringFailedRestore = controller.workspacePageGestureState.value
            assertTrue(duringFailedRestore.restoreInProgress)
            assertTrue(duringFailedRestore.epoch > beforeFailedRestore.epoch)
            try {
                var failed = false
                try {
                    repo.applyRestore(dev.vladon.vesna.launcher.data.LayoutSnapshot(
                        4, 5, true, emptyList(), emptyList(), emptyList(), emptyList(),
                    ))
                } catch (_: LayoutSnapshotException) {
                    failed = true
                }
                assertTrue("Expected LayoutSnapshotException", failed)
            } finally {
                controller.finishLayoutRestore()
            }
            val afterFailedRestore = controller.workspacePageGestureState.value
            assertFalse(afterFailedRestore.restoreInProgress)
            assertEquals(requiredRevision, afterFailedRestore.requiredLayoutRevision)
            assertTrue(afterFailedRestore.epoch > duringFailedRestore.epoch)
            assertEquals(listOf(1L, 2L), db.workspacePageDao().getAll().sortedBy { it.rank }.map { it.id })
        } finally {
            release.countDown()
            scope.coroutineContext[Job]!!.cancelAndJoin()
            dispatcher.close()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun restoreWaitsForAnAlreadyStartedWorkFolderDrop() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "restore-drop-lock-${UUID.randomUUID()}"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val discovery = object : AppDiscovery {
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> = emptyList()
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = false
        }
        try {
            val folderId = db.folderDao().insert(dev.vladon.vesna.launcher.data.FolderEntity(title = "Work", cellIndex = 4))
            for (index in 0..1) db.workspaceItemDao().insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                packageName = "work.$index", className = "Main", container = "WORKSPACE",
                cellIndex = index, userSerial = 10, folderId = folderId,
            ))
            val folder = Folder(folderId, "Work", 4, DEFAULT_WORKSPACE_PAGE_ID)
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
            val controller = LauncherController(scope, discovery, AppLauncher(context), repo, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            withTimeout(10_000) { controller.state.first { it.catalogueReady } }
            val epoch = controller.workspacePageEpoch
            val drop = async(Dispatchers.Default) {
                controller.commitWorkspaceGesture(epoch) {
                    started.complete(Unit)
                    release.await()
                    repo.moveFolderToDock(folder, 0)
                }
            }
            withTimeout(10_000) { started.await() }
            val prepare = async(start = CoroutineStart.UNDISPATCHED) { controller.prepareForLayoutRestore() }
            assertFalse(prepare.isCompleted)
            release.complete(Unit)
            assertTrue(withTimeout(10_000) { drop.await() })
            withTimeout(10_000) { prepare.await() }
            try {
                val first = repo.applyRestore(dev.vladon.vesna.launcher.data.LayoutSnapshot(
                    4, 5, true, listOf(0), emptyList(), emptyList(), emptyList(),
                ))
                controller.onLayoutRestored(first)
            } finally {
                controller.finishLayoutRestore()
            }
            assertEquals("DOCK", db.folderDao().getById(folderId)?.container)
            assertEquals(2, db.workspaceItemDao().getAll().count { it.folderId == folderId && it.userSerial == 10L })
        } finally {
            release.complete(Unit)
            scope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun conversionUsesFreshMembershipWithoutPublishingTemporaryIconlessApps() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "catalogue-snapshot-${UUID.randomUUID()}"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val initial = listOf(LauncherApp(AppKey("old.app", "Main"), "Old"))
        val updated = listOf(LauncherApp(AppKey("new.app", "Main"), "New"))
        val initialPasses = CountDownLatch(2)
        val discovery = object : AppDiscovery {
            @Volatile var apps = initial
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
                val snapshot = apps
                initialPasses.countDown()
                return snapshot
            }
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
        }
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val controller = LauncherController(scope, discovery, AppLauncher(context), repository, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            controller.state.first { it.catalogueReady && it.apps == initial }
            assertTrue(initialPasses.await(10, TimeUnit.SECONDS))
            discovery.apps = updated
            assertEquals(updated, controller.catalogueForDrawerGroupConversion())
            assertEquals(initial, controller.state.value.apps)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }
}
