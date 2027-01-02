package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.data.WorkspaceGridEntity
import dev.vladon.vesna.launcher.data.toDomain
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceRepositoryPagesTest {
    @Test(timeout = 15_000)
    fun queuedPageCreationReportsCapRejectionWithoutChangingSelection(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_queued_page_creation_${UUID.randomUUID()}"
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(),
                context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
            )
            val controller = LauncherController(
                scope, CountingDiscovery(emptyList()), AppLauncher(context), repository,
                testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>(),
            )
            val initial = withTimeout(5_000) { controller.state.first { it.pageIds.isNotEmpty() } }
            val selected = initial.activePageId
            scope.launch {
                entered.countDown()
                release.await()
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val result = CompletableDeferred<Long?>()
            controller.createWorkspacePage { result.complete(it) }
            val pages = db.workspacePageDao()
            val existing = pages.getAll()
            var rank = existing.maxOf { it.rank } + 1
            repeat(MAX_WORKSPACE_PAGES - existing.size) {
                pages.insert(WorkspacePageEntity(rank = rank++))
            }
            assertFalse(result.isCompleted)
            release.countDown()
            assertNull(withTimeout(5_000) { result.await() })
            assertEquals(MAX_WORKSPACE_PAGES, pages.getAll().size)
            assertEquals(selected, repository.savedActivePageId())
        } finally {
            release.countDown()
            scope.cancel()
            dispatcher.close()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun refreshCatalogueDoesNotBlockLaterPackageRefreshes(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_refresh_catalogue"
        context.deleteSharedPreferences(prefsName)
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            val initial = listOf(LauncherApp(AppKey("qa.initial", "Main"), "Initial"))
            val resumed = listOf(LauncherApp(AppKey("qa.resumed", "Main"), "Resumed"))
            val changed = listOf(LauncherApp(AppKey("qa.changed", "Main"), "Changed"))
            val calls = Channel<List<LauncherApp>>(Channel.UNLIMITED)
            val discovery = object : AppDiscovery {
                @Volatile var apps = initial

                override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
                    val captured = apps
                    calls.trySend(captured)
                    return captured
                }

                override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
            }
            val events = MutableSharedFlow<PackageEvent>()
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val controller = LauncherController(
                scope, discovery, AppLauncher(context), repository, testWorkspaceIconCache(context), db.widgetDao(), events,
            )
            assertEquals(initial, calls.receive())
            assertEquals(initial, calls.receive())
            discovery.apps = resumed
            controller.refreshCatalogue()
            controller.state.first { it.apps == resumed }

            discovery.apps = changed
            events.subscriptionCount.first { it > 0 }
            events.emit(PackageEvent.CatalogueChanged)
            controller.state.first { it.apps == changed }
        } finally {
            scope.cancel()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun controllerRepairsMissingAndStaleMainPageSelections() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_controller_main_page_repair"
        context.deleteSharedPreferences(prefsName)
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            val pages = db.workspacePageDao()
            db.openHelper.writableDatabase.execSQL("DELETE FROM workspace_pages")
            val first = pages.insert(WorkspacePageEntity(rank = 0))
            val second = pages.insert(WorkspacePageEntity(rank = 1))
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true, activePageId = second, mainPageId = DEFAULT_WORKSPACE_PAGE_ID))
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val controller = LauncherController(
                scope, CountingDiscovery(emptyList()), AppLauncher(context), repository,
                testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>(),
            )
            controller.state.first { it.pageIds == listOf(first, second) && it.activePageId == second }
            assertEquals(first, db.workspaceStateDao().get()?.mainPageId)
            assertEquals(second, db.workspaceStateDao().get()?.activePageId)
            controller.selectWorkspacePage(first)
            val firstState = controller.state.first { it.activePageId == first }
            assertFalse(firstState.canRemoveActivePage)

            db.workspaceStateDao().set(requireNotNull(db.workspaceStateDao().get()).copy(mainPageId = DEFAULT_WORKSPACE_PAGE_ID))
            controller.selectWorkspacePage(second)
            controller.state.first { it.activePageId == second }
            controller.selectMainPage()
            controller.state.first { it.activePageId == first }
            assertEquals(first, db.workspaceStateDao().get()?.mainPageId)
            assertEquals(first, db.workspaceStateDao().get()?.activePageId)

            db.workspaceStateDao().set(requireNotNull(db.workspaceStateDao().get()).copy(mainPageId = second))
            controller.selectMainPage()
            controller.state.first { it.activePageId == second }
            assertTrue(repository.autoRemoveIfEmptied(second))
            val remaining = controller.state.first { it.pageIds == listOf(first) && it.activePageId == first }
            assertEquals(first, db.workspaceStateDao().get()?.mainPageId)
            assertEquals(first, db.workspaceStateDao().get()?.activePageId)
            assertFalse(remaining.canRemoveActivePage)
            assertFalse(repository.removeEmptyPage(first))
        } finally {
            scope.cancel()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun repositoryRepairsSelectionsWithoutLayoutCollection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_repository_main_page_repair_without_collection"
        context.deleteSharedPreferences(prefsName)
        try {
            val pages = db.workspacePageDao()
            db.openHelper.writableDatabase.execSQL("DELETE FROM workspace_pages")
            val first = pages.insert(WorkspacePageEntity(rank = 0))
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            suspend fun staleSelections() {
                db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(
                    activePageId = DEFAULT_WORKSPACE_PAGE_ID,
                    mainPageId = DEFAULT_WORKSPACE_PAGE_ID,
                ))
            }
            staleSelections()
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            assertEquals(first, repository.selectMainPage())
            assertEquals(first, db.workspaceStateDao().get()?.mainPageId)
            assertEquals(first, db.workspaceStateDao().get()?.activePageId)

            staleSelections()
            WorkspacePreferences(prefs).pinNewApps = true
            val app = LauncherApp(AppKey("qa.newly.installed", "Main"), "New app", null)
            repository.pinNewlyInstalledApp(app)
            val row = db.workspaceItemDao().getAll().single { it.packageName == app.packageName }
            assertEquals(first, row.pageId)
            assertEquals(first, db.workspaceStateDao().get()?.mainPageId)
            assertEquals(first, db.workspaceStateDao().get()?.activePageId)

            db.workspaceItemDao().deleteById(row.id)
            val apps = List(6) { n -> LauncherApp(AppKey("qa.seed$n", "Main"), "Seed $n", null) }
            assertTrue(repository.seedOrAdopt(apps))
            assertEquals(DockPages.DEFAULT_PAGE_COUNT, db.workspaceGridDao().get()?.dockPageCount)
            val items = db.workspaceItemDao().getAll().map { it.toDomain() }
            val workspaceItems = items.filter { it.container == Container.WORKSPACE }
            val dockItems = items.filter { it.container == Container.DOCK }
            assertEquals(1, workspaceItems.size)
            assertTrue(workspaceItems.all { it.pageId == first })
            assertEquals(5, dockItems.size)
            assertTrue(dockItems.all { it.pageId == null })
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun reorderingShiftsPagesAndKeepsSelectionAndSavedContentsOnTheirOriginalIds() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_workspace_page_reorder"
        context.deleteSharedPreferences(prefsName)
        try {
            val pages = db.workspacePageDao()
            val first = pages.getAll().single().id
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val second = requireNotNull(repository.createPage())
            val removed = requireNotNull(repository.createPage())
            val third = requireNotNull(repository.createPage())
            val fourth = requireNotNull(repository.createPage())
            assertTrue(repository.removeEmptyPage(removed))
            assertTrue(repository.selectPage(second))
            val app = LauncherApp(AppKey("qa.pin", "Main"), "Pin", null)
            val other = LauncherApp(AppKey("qa.other", "Main"), "Other", null)
            assertTrue(repository.insertWorkspaceAt(app, 0, first))
            assertTrue(repository.insertWorkspaceAt(app, 0, second))
            assertFalse(repository.insertWorkspaceAt(other, 0, second))
            assertFalse(repository.insertWorkspaceAt(other, 1, Long.MAX_VALUE))
            assertTrue(repository.insertWorkspaceAt(other, 1, first))
            assertTrue(repository.moveWithinWorkspace(app, 0, 1, second))
            assertTrue(repository.insertIntoDock(other, 0))
            db.folderDao().insert(FolderEntity(title = "Saved folder", cellIndex = 5, pageId = second))
            val before = repository.savedLayout.first().items.sortedBy { it.id }

            val savedFolders = db.folderDao().getAll()
            val initial = listOf(first, second, third, fourth)
            val reordered = listOf(first, third, fourth, second)
            assertTrue(repository.reorderPage(second, destinationIndex = 3, displayedOrder = initial))
            val recreated = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            assertEquals(reordered, recreated.savedLayout.first().pageIds)
            assertEquals(second, recreated.savedActivePageId())
            assertEquals(savedFolders, db.folderDao().getAll())
            assertEquals(before, repository.savedLayout.first().items.sortedBy { it.id })
            val apps = listOf(app, other).associateBy { it.key }
            assertEquals(
                mapOf(0 to app, 1 to other),
                WorkspaceResolver.workspaceLayout(before, apps, emptyList(), first).cells
                    .mapValues { (_, content) -> (content as CellContent.App).app },
            )
            assertEquals(
                mapOf(1 to app),
                WorkspaceResolver.workspaceLayout(before, apps, emptyList(), second).cells
                    .mapValues { (_, content) -> (content as CellContent.App).app },
            )
            repository.removeFromWorkspace(app, cell = 1, pageId = second)
            assertEquals(before.filterNot { it.pageId == second }, repository.savedLayout.first().items.sortedBy { it.id })
            assertTrue(repository.reorderPage(second, destinationIndex = 1, displayedOrder = reordered))
            assertEquals(initial, recreated.savedLayout.first().pageIds)
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun reorderingRejectsTheFixedFirstPageAndOutdatedPositions() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(),
                context.getSharedPreferences("qa_workspace_page_reorder", Context.MODE_PRIVATE),
            )
            val first = DEFAULT_WORKSPACE_PAGE_ID
            val second = requireNotNull(repository.createPage())
            val third = requireNotNull(repository.createPage())
            val initial = listOf(first, second, third)
            assertFalse(repository.reorderPage(first, destinationIndex = 1, displayedOrder = initial))
            assertFalse(repository.reorderPage(second, destinationIndex = 0, displayedOrder = initial))
            assertEquals(initial, repository.savedLayout.first().pageIds)

            assertTrue(repository.reorderPage(third, destinationIndex = 1, displayedOrder = initial))
            val reordered = listOf(first, third, second)
            assertFalse(repository.reorderPage(second, destinationIndex = 2, displayedOrder = initial))
            assertEquals(reordered, repository.savedLayout.first().pageIds)

            assertTrue(repository.removeEmptyPage(second))
            assertFalse(repository.reorderPage(third, destinationIndex = 2, displayedOrder = reordered))
            assertEquals(listOf(first, third), repository.savedLayout.first().pageIds)
        } finally {
            db.close()
        }
    }

    @Test
    fun folderDissolutionReturnsMembersToItsOwnPageAndDockStaysGlobal() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val pages = db.workspacePageDao()
            val first = pages.getAll().single().id
            val second = pages.insert(WorkspacePageEntity(rank = 1))
            val dao = db.workspaceItemDao()
            val repository = WorkspaceRepository(
                dao, db, db.folderDao(), context.getSharedPreferences("qa_workspace_pages", Context.MODE_PRIVATE),
            )
            val target = LauncherApp(AppKey("qa.target", "Main"), "Target", null)
            val dock = LauncherApp(AppKey("qa.dock", "Main"), "Dock", null)
            val other = LauncherApp(AppKey("qa.other", "Main"), "Other", null)
            assertTrue(repository.insertWorkspaceAt(other, 0, first))
            assertTrue(repository.insertWorkspaceAt(target, 3, second))
            assertTrue(repository.insertIntoDock(dock, 0))
            val dockPinId = dao.getAll().single { it.container == Container.DOCK.name }.id
            assertTrue(repository.createFolderFromDrop(dock, 3, "Folder", WorkspaceRepository.FolderDropSource.Dock(dockPinId), pageId = second))
            val folder = db.folderDao().getAll().single()
            assertEquals(second, folder.pageId)
            assertFalse(repository.insertWorkspaceAt(other, 3, second))
            assertTrue(repository.insertWorkspaceAt(other, 3, first))
            val members = dao.getAll().filter { it.folderId == folder.id }
            assertEquals(setOf(target.packageName, dock.packageName), members.map { it.packageName }.toSet())
            assertTrue(members.all { it.pageId == null })

            assertEquals(FolderRemovalResult.REMOVED, repository.removeFromFolder(dockPinId, folder.id))

            assertNull(db.folderDao().getById(folder.id))
            val items = dao.getAll().map { it.toDomain() }
            val apps = listOf(target, dock, other).associateBy { it.key }
            assertEquals(
                mapOf(0 to dock, 3 to target),
                WorkspaceResolver.workspaceLayout(items, apps, emptyList(), second).cells
                    .mapValues { (_, content) -> (content as CellContent.App).app },
            )
            assertEquals(DockMoveResult.MOVED, repository.moveWorkspaceToDock(dock, fromCell = 0, slot = 0, pageId = second))
            assertNull(dao.getAll().single { it.packageName == dock.packageName }.pageId)
            val pins = WorkspaceResolver.dockLayout(repository.savedLayout.first().items, apps).pins
            assertEquals(listOf(DockPin(dockPinId, dock)), pins)
        } finally {
            db.close()
        }
    }

    @Test
    fun pageCreationIsCappedAndRanksContinueFromTheExistingMaximum() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(),
                context.getSharedPreferences("qa_page_controls_create", Context.MODE_PRIVATE),
            )
            val defaultId = db.workspacePageDao().getAll().single().id
            val created = List(MAX_WORKSPACE_PAGES - 1) { checkNotNull(repository.createPage()) }

            val pages = db.workspacePageDao().getAll()
            assertEquals(9, MAX_WORKSPACE_PAGES)
            assertEquals(9, pages.size)
            // Display order: the default page (rank 0) first, then creations in order.
            assertEquals(listOf(defaultId) + created, pages.map { it.id })
            assertEquals(List(MAX_WORKSPACE_PAGES) { it }, pages.map { it.rank })

            // The cap refuses without side effects: count and ranks stay untouched.
            assertNull(repository.createPage())
            assertEquals(pages, db.workspacePageDao().getAll())
        } finally {
            db.close()
        }
    }

    @Test
    fun onlyAnEmptyExtraPageCanBeRemoved() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_remove_empty_page"
        context.deleteSharedPreferences(prefsName)
        try {
            val dao = db.workspaceItemDao()
            val folders = db.folderDao()
            val repository = WorkspaceRepository(dao, db, folders, context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
            val occupied = checkNotNull(repository.createPage())
            val empty = checkNotNull(repository.createPage())
            val folderPage = checkNotNull(repository.createPage())
            val app = LauncherApp(AppKey("qa.saved", "Main"), "Saved", null)
            assertTrue(repository.insertWorkspaceAt(app, 0, occupied))
            assertTrue(repository.insertIntoDock(app, 1))
            folders.insert(FolderEntity(title = "Saved folder", cellIndex = 0, pageId = folderPage))
            val savedItems = dao.getAll()
            val savedFolders = folders.getAll()
            val initialPages = db.workspacePageDao().getAll()

            assertFalse(repository.removeEmptyPage(DEFAULT_WORKSPACE_PAGE_ID))
            assertFalse(repository.removeEmptyPage(occupied))
            assertFalse(repository.removeEmptyPage(folderPage))
            assertEquals(initialPages, db.workspacePageDao().getAll())

            assertTrue(repository.selectPage(empty))
            assertTrue(repository.removeEmptyPage(empty))
            assertEquals(DEFAULT_WORKSPACE_PAGE_ID, repository.savedActivePageId())
            // Removing a middle page must not reassign any ID, rank, or saved content.
            assertEquals(initialPages.filterNot { it.id == empty }, db.workspacePageDao().getAll())
            assertEquals(savedItems, dao.getAll())
            assertEquals(savedFolders, folders.getAll())
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun removingLastRegularPinPrunesOnlyItsPageAndClearsItsSelection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_prune_home_after_unpin"
        context.deleteSharedPreferences(prefsName)
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val dao = db.workspaceItemDao()
            val repo = WorkspaceRepository(dao, db, db.folderDao(), prefs)
            val first = DEFAULT_WORKSPACE_PAGE_ID
            val target = requireNotNull(repo.createPage())
            val untouched = requireNotNull(repo.createPage())
            val app = LauncherApp(AppKey("qa.app", "Main"), "App", null)
            assertTrue(repo.insertWorkspaceAt(app, cell = 4, pageId = first))
            assertTrue(repo.insertWorkspaceAt(app, cell = 4, pageId = target))
            assertTrue(repo.insertIntoDock(app, 0))
            assertTrue(repo.selectPage(target))
            val originalPages = db.workspacePageDao().getAll()
            val originalPins = dao.getAll()

            WorkspacePreferences(prefs).layoutLocked = true
            repo.removeFromWorkspace(app, cell = 4, pageId = target)
            assertEquals(originalPins, dao.getAll())
            assertEquals(originalPages, db.workspacePageDao().getAll())
            assertEquals(target, repo.savedActivePageId())
            WorkspacePreferences(prefs).layoutLocked = false

            // A stale menu action on a manually created blank page is not a removal.
            repo.removeFromWorkspace(app, cell = 4, pageId = untouched)
            assertEquals(originalPages, db.workspacePageDao().getAll())

            repo.removeFromWorkspace(app, cell = 4, pageId = target)
            val reopened = WorkspaceRepository(dao, db, db.folderDao(), prefs)
            assertEquals(originalPages.filterNot { it.id == target }, db.workspacePageDao().getAll())
            assertEquals(originalPins.filterNot { it.pageId == target }, dao.getAll())
            assertEquals(first, reopened.savedActivePageId())

            // A regular pin can leave the first page empty without deleting it.
            reopened.removeFromWorkspace(app, cell = 4, pageId = first)
            assertEquals(listOf(first, untouched), reopened.savedLayout.first().pageIds)
            assertEquals(originalPins.filter { it.container == Container.DOCK.name }, dao.getAll())
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun removingAnAppActionDoesNotPruneItsPageOrResetItsSelection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_keep_home_after_action_unpin"
        context.deleteSharedPreferences(prefsName)
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val dao = db.workspaceItemDao()
            val repo = WorkspaceRepository(dao, db, db.folderDao(), prefs)
            val page = requireNotNull(repo.createPage())
            val action = LauncherApp(AppKey("qa.app", "Main", shortcutId = "compose"), "Compose", null)
            assertTrue(repo.insertWorkspaceAt(action, cell = 4, pageId = page))
            assertTrue(repo.selectPage(page))
            repo.removeFromWorkspace(action, cell = 4, pageId = page)
            assertEquals(emptyList<WorkspaceItem>(), repo.savedLayout.first().items)
            assertEquals(listOf(DEFAULT_WORKSPACE_PAGE_ID, page), repo.savedLayout.first().pageIds)
            assertEquals(page, repo.savedActivePageId())
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun selectionUsesItsOwnPreferenceKeyAndSurvivesRepositoryRecreation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            context.deleteSharedPreferences("qa_page_controls_select")
            val prefs = context.getSharedPreferences("qa_page_controls_select", Context.MODE_PRIVATE)
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            assertEquals(DEFAULT_WORKSPACE_PAGE_ID, repository.savedActivePageId())
            val second = repository.createPage()!!

            assertTrue(repository.selectPage(second))
            assertEquals(second, repository.savedActivePageId())
            // Unknown pages are refused and leave the saved selection untouched.
            assertFalse(repository.selectPage(99L))
            assertEquals(second, repository.savedActivePageId())
            // A fresh repository (next process) reads the same stable ID.
            val recreated = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            assertEquals(second, recreated.savedActivePageId())

            // Seeding and the seeded flag must not touch the selection key.
            val apps = List(6) { n -> LauncherApp(AppKey("qa.sel$n", "Main"), "Sel $n", null) }
            assertTrue(repository.seedOrAdopt(apps))
            assertTrue(repository.isSeeded())
            assertEquals(second, repository.savedActivePageId())
        } finally {
            db.close()
        }
    }

    @Test
    fun firstRunSeedTargetsTheDefaultPageEvenWhenAPageWasCreatedFirst() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            context.deleteSharedPreferences("qa_page_controls_seed")
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(),
                context.getSharedPreferences("qa_page_controls_seed", Context.MODE_PRIVATE),
            )
            val earlyPage = repository.createPage()!!
            val apps = List(6) { n -> LauncherApp(AppKey("qa.seed$n", "Main"), "Seed $n", null) }

            assertTrue(repository.seedOrAdopt(apps))
            assertTrue(repository.isSeeded())
            // The seed targeted the default page; the early page survived untouched.
            assertEquals(listOf(DEFAULT_WORKSPACE_PAGE_ID, earlyPage), db.workspacePageDao().getAll().map { it.id })
            assertEquals(listOf(0, 1), db.workspacePageDao().getAll().map { it.rank })
            val workspaceItems = db.workspaceItemDao().getAll().map { it.toDomain() }
                .filter { it.container == Container.WORKSPACE }
            assertEquals(listOf(DEFAULT_WORKSPACE_PAGE_ID), workspaceItems.map { it.pageId })
            assertEquals(listOf(0), workspaceItems.map { it.cellIndex }.sorted())
            assertEquals(setOf(apps[5].key), workspaceItems.map { it.key }.toSet())
            assertTrue(db.workspaceItemDao().getAll().map { it.toDomain() }
                .filter { it.container == Container.DOCK }.all { it.pageId == null })
            // Creating a page before seeding did not touch the selection preference.
            assertEquals(DEFAULT_WORKSPACE_PAGE_ID, repository.savedActivePageId())
        } finally {
            db.close()
        }
    }

    @Test
    fun seedHonorsSavedDockWidthAndFreshDefaults() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (width in listOf(4, 5)) {
            val prefsName = "qa_seed_dock_width_${width}_${UUID.randomUUID()}"
            val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
                .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
            try {
                val repository = WorkspaceRepository(
                    db.workspaceItemDao(), db, db.folderDao(),
                    context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
                )
                if (width == 4) repository.setDockGeometry(capacity = 4, pageCount = 2)
                val firstPage = db.workspacePageDao().getAll().first().id
                val apps = List(6) { n -> LauncherApp(AppKey("qa.width$width.app$n", "Main"), "App $n", null) }

                assertTrue(repository.seedOrAdopt(apps))
                val rows = db.workspaceItemDao().getAll()
                val items = rows.map { it.toDomain() }
                val dock = items.filter { it.container == Container.DOCK }.sortedBy { it.cellIndex }
                val workspace = items.filter { it.container == Container.WORKSPACE }.sortedBy { it.cellIndex }
                assertEquals((0 until width).toList(), dock.map { it.cellIndex })
                assertEquals(apps.take(width).map { it.key }, dock.map { it.key })
                assertEquals(apps.drop(width).map { it.key }, workspace.map { it.key })
                assertTrue(workspace.all { it.pageId == firstPage })
                assertEquals(6, items.size)
                assertEquals(apps.map { it.key }.toSet(), items.map { it.key }.toSet())
                assertTrue(dock.all { DockPages.pageOf(it.cellIndex) == 0 })
                assertTrue(repository.isSeeded())
                assertEquals(true, db.workspaceStateDao().get()?.initialized)
                var supplierCalls = 0
                assertFalse(repository.seedOrAdopt(apps) {
                    supplierCalls++
                    emptyList()
                })
                assertEquals(0, supplierCalls)
                assertEquals(rows.toSet(), db.workspaceItemDao().getAll().toSet())
            } finally {
                db.close()
                context.deleteSharedPreferences(prefsName)
            }
        }
    }

    @Test
    fun seedOrAdoptAdoptsAnEarlyPinInsteadOfWipingIt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            context.deleteSharedPreferences("qa_page_controls_adopt")
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(),
                context.getSharedPreferences("qa_page_controls_adopt", Context.MODE_PRIVATE),
            )
            val pageId = repository.createPage()!!
            val app = LauncherApp(AppKey("qa.early", "Main"), "Early", null)
            assertTrue(repository.insertWorkspaceAt(app, cell = 2, pageId = pageId))
            val apps = List(6) { n -> LauncherApp(AppKey("qa.n$n", "Main"), "N$n", null) }

            // A pin landed before the first seed finished: adopt it, never wipe it.
            assertFalse(repository.seedOrAdopt(apps))
            assertTrue(repository.isSeeded())
            val items = db.workspaceItemDao().getAll().map { it.toDomain() }
            assertEquals(listOf(app.key), items.map { it.key })
            assertEquals(pageId, items.single().pageId)
            assertEquals(2, items.single().cellIndex)
            // No seed items were inserted; the default page stayed empty.
            assertEquals(listOf(DEFAULT_WORKSPACE_PAGE_ID, pageId), db.workspacePageDao().getAll().map { it.id })
        } finally {
            db.close()
        }
    }

    @Test(timeout = 15_000)
    fun controllerProjectsCellsAndScopesActionsToTheSuppliedPage() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        context.deleteSharedPreferences("qa_page_controls_controller")
        val prefs = context.getSharedPreferences("qa_page_controls_controller", Context.MODE_PRIVATE)
        val apps = List(6) { n -> LauncherApp(AppKey("qa.app$n", "Main"), "App $n", null) }
        val discovery = CountingDiscovery(apps)
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            db.workspaceGridDao().set(WorkspaceGridEntity(columnCount = 4, rowCount = 5, dockCapacity = 4, dockPageCount = 2))
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val controller = LauncherController(
                scope,
                discovery,
                AppLauncher(context),
                repository,
                testWorkspaceIconCache(context),
                db.widgetDao(),
                MutableSharedFlow<PackageEvent>(),
            )
            // First run: the seed lands on the default page and page metadata emits.
            val seeded = controller.state.first { it.pageIds.isNotEmpty() && it.workspaceCells.isNotEmpty() }
            assertEquals(listOf(DEFAULT_WORKSPACE_PAGE_ID), seeded.pageIds)
            assertEquals(DEFAULT_WORKSPACE_PAGE_ID, seeded.activePageId)
            assertEquals(apps[4], (seeded.workspaceCells.getValue(0) as CellContent.App).app)
            assertEquals(apps[5], (seeded.workspaceCells.getValue(1) as CellContent.App).app)

            // Create appends after the default page and selects it in one snapshot.
            val outcome = CompletableDeferred<Long?>()
            controller.createWorkspacePage { outcome.complete(it) }
            val second = controller.state.first { it.pageIds.size == 2 && it.activePageId == it.pageIds.last() }
            val secondPageId = second.pageIds.last()
            assertEquals(secondPageId, withTimeout(5_000) { outcome.await() })
            assertTrue(second.workspaceCells.isEmpty())
            assertTrue(second.canRemoveActivePage)

            // A drawer insert lands on the rendered page only.
            controller.insertWorkspaceAt(apps[5], cell = 0, pageId = secondPageId)
            val placed = controller.state.first { it.workspaceCells.isNotEmpty() }
            assertEquals(secondPageId, placed.activePageId)
            assertEquals(mapOf(0 to apps[5]), placed.workspaceCells.mapValues { (_, content) -> (content as CellContent.App).app })
            assertFalse(placed.canRemoveActivePage)

            // Selecting another page re-projects that page's own cells.
            // Page selection re-projects from the same catalogue without a
            // rediscovery; the two cold-start phases (#195) own the two calls.
            val callsBeforePageSwitch = discovery.calls
            controller.selectWorkspacePage(DEFAULT_WORKSPACE_PAGE_ID)
            val backOnDefault = controller.state.first {
                it.activePageId == DEFAULT_WORKSPACE_PAGE_ID &&
                    (it.workspaceCells.getValue(1) as? CellContent.App)?.app == apps[5]
            }
            assertEquals(apps[4], (backOnDefault.workspaceCells.getValue(0) as CellContent.App).app)
            assertEquals(callsBeforePageSwitch, discovery.calls)

            // Removal is scoped to the supplied page and does not discard a hidden pin.
            val unavailable = LauncherApp(AppKey("qa.unavailable", "Main"), "Unavailable", null)
            assertTrue(repository.insertWorkspaceAt(unavailable, cell = 1, pageId = secondPageId))
            controller.removeFromWorkspace(apps[5], cell = 0, pageId = secondPageId)
            repository.savedLayout.first { saved ->
                saved.items.none { it.pageId == secondPageId && it.cellIndex == 0 }
            }
            assertEquals(apps[5], (controller.state.value.workspaceCells.getValue(1) as CellContent.App).app)
            assertEquals(apps[4], (controller.state.value.workspaceCells.getValue(0) as CellContent.App).app)

            // A disabled or undiscovered app still reserves its saved cell.
            controller.selectWorkspacePage(secondPageId)
            val hidden = controller.state.first {
                it.activePageId == secondPageId && it.isWorkspaceEmpty && !it.canRemoveActivePage
            }
            assertEquals(1L shl 1, hidden.reservedWorkspaceCellsMask)
            assertFalse(repository.insertWorkspaceAt(apps[5], cell = 1, pageId = secondPageId))

            repository.removeAllForPackage(unavailable.key.packageName, unavailable.key.userSerial)
            val freed = controller.state.first { it.activePageId == secondPageId && it.canRemoveActivePage }
            assertEquals(0L, freed.reservedWorkspaceCellsMask)
            controller.removeEmptyWorkspacePage(secondPageId)
            val afterRemoval = controller.state.first { it.pageIds == listOf(DEFAULT_WORKSPACE_PAGE_ID) }
            assertEquals(DEFAULT_WORKSPACE_PAGE_ID, afterRemoval.activePageId)
            assertEquals(backOnDefault.workspaceCells, afterRemoval.workspaceCells)
            assertEquals(backOnDefault.dock, afterRemoval.dock)
            assertEquals(callsBeforePageSwitch, discovery.calls)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test(timeout = 15_000)
    fun catalogueRefreshKeepsPersonalAndWorkPinsDistinctAcrossSurfaces() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_page_catalogue_refresh"
        context.deleteSharedPreferences(prefsName)
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
            )
            val personal = LauncherApp(AppKey("qa.dual", "Main"), "Personal")
            val work = LauncherApp(personal.key.copy(userSerial = 10), "Work")
            val second = requireNotNull(repository.createPage())
            assertTrue(repository.insertWorkspaceAt(personal, cell = 0, pageId = DEFAULT_WORKSPACE_PAGE_ID))
            assertTrue(repository.insertWorkspaceAt(work, cell = 0, pageId = second))
            assertTrue(repository.insertWorkspaceAt(personal, cell = 2, pageId = second))
            assertTrue(repository.insertIntoDock(work, slot = 0))
            assertTrue(repository.createFolderFromDrop(work, 2, "Both", WorkspaceRepository.FolderDropSource.Drawer, second))
            val folder = db.folderDao().getAll().single().id
            val savedItems = db.workspaceItemDao().getAll().sortedBy { it.id }
            val personalMemberId = savedItems.single { it.folderId == folder && it.userSerial == 0L }.id
            val workMemberId = savedItems.single { it.folderId == folder && it.userSerial == 10L }.id

            val discovery = CountingDiscovery(listOf(work, personal))
            val events = MutableSharedFlow<PackageEvent>()
            val controller = LauncherController(scope, discovery, AppLauncher(context), repository, testWorkspaceIconCache(context), db.widgetDao(), events)
            events.subscriptionCount.first { it > 0 }
            controller.selectWorkspacePage(second)
            val both = controller.state.first { it.activePageId == second && it.folderContents[folder]?.size == 2 }
            assertEquals(listOf(work, personal), both.apps)
            assertEquals(work, (both.workspaceCells[0] as CellContent.App).app)
            assertEquals(work, both.dock.pins.single().app)
            assertEquals(listOf(FolderPin(personalMemberId, personal), FolderPin(workMemberId, work)), both.folderContents[folder])

            discovery.apps = listOf(personal)
            events.emit(PackageEvent.CatalogueChanged)
            val personalOnly = controller.state.first { it.apps == listOf(personal) }
            assertFalse(personalOnly.workspaceCells.containsKey(0))
            assertTrue(personalOnly.dock.pins.isEmpty())
            assertEquals(listOf(FolderPin(personalMemberId, personal)), personalOnly.folderContents[folder])
            assertEquals(savedItems, db.workspaceItemDao().getAll().sortedBy { it.id })

            val updatedWork = work.copy(label = "Updated Work")
            discovery.apps = listOf(personal, updatedWork)
            events.emit(PackageEvent.CatalogueChanged)
            val restored = controller.state.first { it.apps == discovery.apps }
            assertEquals(updatedWork, (restored.workspaceCells[0] as CellContent.App).app)
            assertEquals(updatedWork, restored.dock.pins.single().app)
            assertEquals(
                listOf(FolderPin(personalMemberId, personal), FolderPin(workMemberId, updatedWork)),
                restored.folderContents[folder],
            )
            controller.selectWorkspacePage(DEFAULT_WORKSPACE_PAGE_ID)
            val first = controller.state.first { it.activePageId == DEFAULT_WORKSPACE_PAGE_ID }
            assertEquals(personal, (first.workspaceCells[0] as CellContent.App).app)
            assertEquals(savedItems, db.workspaceItemDao().getAll().sortedBy { it.id })
        } finally {
            scope.cancel()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 15_000)
    fun homeNeverShowsAnEmptyFolderOrLosesBothShortcutsDuringFolderChanges() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_folder_layout_observation"
        context.deleteSharedPreferences(prefsName)
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, folders, context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
            )
            val first = LauncherApp(AppKey("qa.first", "Main"), "First")
            val second = LauncherApp(AppKey("qa.second", "Main"), "Second")
            assertTrue(repository.insertWorkspaceAt(first, cell = 0))
            assertTrue(repository.insertWorkspaceAt(second, cell = 1))
            assertFalse(repository.seedOrAdopt(emptyList()))
            val controller = LauncherController(
                scope, CountingDiscovery(listOf(first, second)), AppLauncher(context),
                repository, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>(),
            )
            val inserted = db.workspaceItemDao().getAll()
            val separate = mapOf(
                0 to CellContent.App(first, pinId = inserted.single { it.cellIndex == 0 }.id),
                1 to CellContent.App(second, pinId = inserted.single { it.cellIndex == 1 }.id),
            )
            controller.state.first { it.workspaceCells == separate }
            val frames = Channel<LauncherUiState>(Channel.UNLIMITED)
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                controller.state.collect { frames.send(it) }
            }

            suspend fun observeUntil(grouped: Boolean) {
                do {
                    val frame = frames.receive()
                    val folder = frame.folders.values.singleOrNull()
                    if (folder == null) {
                        assertEquals("Without a folder, Home must show both shortcuts", separate, frame.workspaceCells)
                        assertTrue("Folder contents must not outlive the folder", frame.folderContents.isEmpty())
                    } else {
                        assertEquals(
                            "Home must show the folder with both shortcuts in a single cell",
                            mapOf(0 to CellContent.FolderCell(folder, memberCount = 2)),
                            frame.workspaceCells,
                        )
                        assertEquals(
                            listOf(first, second), frame.folderContents.getValue(folder.id).map { it.app },
                        )
                    }
                } while ((folder != null) != grouped)
            }

            repeat(12) {
                assertTrue(repository.createFolderFromDrop(second, 0, "Both", WorkspaceRepository.FolderDropSource.Workspace(1)))
                observeUntil(grouped = true)
                assertEquals(FolderRemovalResult.REMOVED, repository.removeFolder(folders.getAll().single().id))
                observeUntil(grouped = false)
            }
        } finally {
            scope.cancel()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun pageMoveUsesTheExactPinAndTheFirstUnoccupiedCell() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val dao = db.workspaceItemDao()
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                dao, db, folders, context.getSharedPreferences("qa_workspace_page_moves", Context.MODE_PRIVATE),
            )
            val source = DEFAULT_WORKSPACE_PAGE_ID
            val full = db.workspacePageDao().insert(WorkspacePageEntity(rank = 1))
            val destination = db.workspacePageDao().insert(WorkspacePageEntity(rank = 9))
            val app = LauncherApp(AppKey("qa.duplicate", "Main"), "Duplicate", null)
            assertTrue(repository.insertWorkspaceAt(app, 0, source))
            assertTrue(repository.insertWorkspaceAt(app, 3, source))
            assertTrue(repository.insertWorkspaceAt(app, 0, destination))
            assertTrue(repository.addToDock(app))
            folders.insert(FolderEntity(title = "Reserved", pageId = destination, cellIndex = 1))
            for (cell in 0 until GridCanvas.DEFAULT.capacity) {
                assertTrue(repository.insertWorkspaceAt(app, cell, full))
            }
            val before = dao.getAll().sortedBy { it.id }
            val savedFolders = folders.getAll()
            val selectedId = before.single { it.pageId == source && it.cellIndex == 3 }.id

            val choices = requireNotNull(repository.pageMoveOptions(app.key, cell = 3, pageId = source))
            assertEquals(selectedId, choices.sourceId)
            assertEquals(listOf(PageMoveTarget(destination, number = 3)), choices.pages)
            assertEquals(PageMoveResult.MOVED, repository.movePinToPage(selectedId, 3, source, destination))
            assertEquals(
                before.map { if (it.id == selectedId) it.copy(pageId = destination, cellIndex = 2) else it },
                dao.getAll().sortedBy { it.id },
            )
            assertEquals(savedFolders, folders.getAll())
        } finally {
            db.close()
        }
    }

    @Test
    fun pageMoveRevalidatesCapacityAndDoesNotMoveAReplacementPin() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val dao = db.workspaceItemDao()
            val repository = WorkspaceRepository(
                dao, db, db.folderDao(), context.getSharedPreferences("qa_workspace_page_moves", Context.MODE_PRIVATE),
            )
            val origin = DEFAULT_WORKSPACE_PAGE_ID
            val target = requireNotNull(repository.createPage())
            val retiredTarget = requireNotNull(repository.createPage())
            val app = LauncherApp(AppKey("qa.move", "Main"), "Move", null)
            assertTrue(repository.insertWorkspaceAt(app, 0, origin))
            for (cell in 0 until GridCanvas.DEFAULT.capacity - 1) {
                assertTrue(repository.insertWorkspaceAt(app, cell, target))
            }
            val choice = requireNotNull(repository.pageMoveOptions(app.key, 0, origin))
            assertTrue(choice.pages.any { it.id == target })
            assertTrue(repository.insertWorkspaceAt(app, GridCanvas.DEFAULT.capacity - 1, target))
            assertTrue(repository.removeEmptyPage(retiredTarget))
            val fullLayout = dao.getAll().sortedBy { it.id }

            assertEquals(PageMoveResult.FULL, repository.movePinToPage(choice.sourceId, 0, origin, target))
            assertEquals(PageMoveResult.UNAVAILABLE, repository.movePinToPage(choice.sourceId, 0, origin, retiredTarget))
            assertEquals(fullLayout, dao.getAll().sortedBy { it.id })

            repository.removeFromWorkspace(app, cell = 0, pageId = target)
            repository.removeFromWorkspace(app, cell = 0, pageId = origin)
            assertTrue(repository.insertWorkspaceAt(app, 0, origin))
            val replacementLayout = dao.getAll().sortedBy { it.id }
            assertEquals(PageMoveResult.UNAVAILABLE, repository.movePinToPage(choice.sourceId, 0, origin, target))
            assertEquals(replacementLayout, dao.getAll().sortedBy { it.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun edgeAppendMovesTheExactRegularPinAndNeverLeavesAnEmptyPageOnRefusal() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_workspace_edge_append"
        context.deleteSharedPreferences(prefsName)
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val dao = db.workspaceItemDao()
            val pages = db.workspacePageDao()
            val repository = WorkspaceRepository(dao, db, db.folderDao(), prefs)
            val first = DEFAULT_WORKSPACE_PAGE_ID
            val source = requireNotNull(repository.createPage())
            val app = LauncherApp(AppKey("qa.append", "Main"), "Append", null)
            val action = LauncherApp(app.key.copy(shortcutId = "compose"), "Compose", null)
            assertTrue(repository.insertWorkspaceAt(app, 3, first))
            assertTrue(repository.insertWorkspaceAt(app, 3, source))
            assertTrue(repository.insertWorkspaceAt(action, 4, source))
            assertTrue(repository.insertIntoDock(app, 0))
            val original = dao.getAll().sortedBy { it.id }
            val originalPages = pages.getAll()
            val pin = original.single { it.pageId == source && it.cellIndex == 3 }
            val actionPin = original.single { it.shortcutId == "compose" }
            val grid = GridCanvas.DEFAULT

            assertNull(repository.appendPageWithWorkspacePin(pin.id, source, 3, first, 7, grid))
            assertNull(repository.appendPageWithWorkspacePin(pin.id, first, 3, source, 7, grid))
            assertNull(repository.appendPageWithWorkspacePin(pin.id, source, 3, source, grid.capacity, grid))
            assertNull(repository.appendPageWithWorkspacePin(pin.id, source, 3, source, 7, grid.copy(columns = 3)))
            assertNull(repository.appendPageWithWorkspacePin(actionPin.id, source, 4, source, 7, grid))
            WorkspacePreferences(prefs).layoutLocked = true
            assertNull(repository.appendPageWithWorkspacePin(pin.id, source, 3, source, 7, grid))
            WorkspacePreferences(prefs).layoutLocked = false
            assertEquals(originalPages, pages.getAll())
            assertEquals(original, dao.getAll().sortedBy { it.id })

            val target = requireNotNull(repository.appendPageWithWorkspacePin(pin.id, source, 3, source, 7, grid))
            val moved = original.map { if (it.id == pin.id) it.copy(pageId = target, cellIndex = 7) else it }
            assertEquals(originalPages + WorkspacePageEntity(id = target, rank = 2), pages.getAll())
            assertEquals(moved, dao.getAll().sortedBy { it.id })
            repeat(MAX_WORKSPACE_PAGES - 3) { requireNotNull(repository.createPage()) }
            val capped = pages.getAll()
            assertNull(repository.appendPageWithWorkspacePin(pin.id, target, 7, capped.last().id, 8, grid))
            assertEquals(capped, pages.getAll())
            assertEquals(moved, dao.getAll().sortedBy { it.id })
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun folderMoveSkipsFullPagesAndOnlyUpdatesTheSelectedFoldersPlacement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val dao = db.workspaceItemDao()
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                dao, db, folders, context.getSharedPreferences("qa_workspace_page_moves", Context.MODE_PRIVATE),
            )
            val source = DEFAULT_WORKSPACE_PAGE_ID
            val full = requireNotNull(repository.createPage())
            val destination = requireNotNull(repository.createPage())
            val one = LauncherApp(AppKey("qa.folder.one", "Main"), "One", null)
            val two = LauncherApp(AppKey("qa.folder.two", "Main"), "Two", null)
            assertTrue(repository.insertWorkspaceAt(one, 7, source))
            assertTrue(repository.insertWorkspaceAt(two, 8, source))
            assertTrue(repository.createFolderFromDrop(
                two, 7, "Tools", WorkspaceRepository.FolderDropSource.Workspace(8), source,
            ))
            val selected = folders.getAll().single()
            val folder = Folder(selected.id, selected.title, selected.cellIndex, source)
            for (cell in 0 until GridCanvas.DEFAULT.capacity) {
                assertTrue(repository.insertWorkspaceAt(one, cell, full))
            }
            assertTrue(repository.insertWorkspaceAt(two, 0, destination))
            folders.insert(FolderEntity(title = "Tools", cellIndex = 1, pageId = destination))
            val savedItems = dao.getAll().sortedBy { it.id }
            val savedFolders = folders.getAll().sortedBy { it.id }

            assertEquals(listOf(PageMoveTarget(destination, number = 3)), repository.folderPageMoveOptions(folder)?.pages)
            assertEquals(PageMoveResult.MOVED, repository.moveFolderToPage(folder, destination))
            assertEquals(
                savedFolders.map { if (it.id == selected.id) it.copy(pageId = destination, cellIndex = 2) else it },
                folders.getAll().sortedBy { it.id },
            )
            assertEquals(savedItems, dao.getAll().sortedBy { it.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun folderMoveRejectsStalePlacementsAndDestinations() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, folders, context.getSharedPreferences("qa_workspace_page_moves", Context.MODE_PRIVATE),
            )
            val source = DEFAULT_WORKSPACE_PAGE_ID
            val target = requireNotNull(repository.createPage())
            val retired = requireNotNull(repository.createPage())
            val id = folders.insert(FolderEntity(title = "Tools", cellIndex = 0, pageId = source))
            val folder = Folder(id, "Tools", 0, source)
            val pin = LauncherApp(AppKey("qa.folder.pin", "Main"), "Pin", null)
            val choices = requireNotNull(repository.folderPageMoveOptions(folder))
            assertEquals(listOf(target, retired), choices.pages.map { it.id })
            assertTrue(repository.removeEmptyPage(retired))
            for (cell in 0 until GridCanvas.DEFAULT.capacity) {
                assertTrue(repository.insertWorkspaceAt(pin, cell, target))
            }
            val snapshot = folders.getAll()
            assertEquals(PageMoveResult.FULL, repository.moveFolderToPage(folder, target))
            assertEquals(PageMoveResult.UNAVAILABLE, repository.moveFolderToPage(folder, retired))
            assertEquals(snapshot, folders.getAll())

            repository.removeFromWorkspace(pin, cell = 0, pageId = target)
            assertEquals(PageMoveResult.MOVED, repository.moveFolderToPage(folder, target))
            val moved = folders.getAll()
            val anotherPage = requireNotNull(repository.createPage())
            assertNull(repository.folderPageMoveOptions(folder))
            assertEquals(PageMoveResult.UNAVAILABLE, repository.moveFolderToPage(folder, anotherPage))
            assertEquals(moved, folders.getAll())
        } finally {
            db.close()
        }
    }

    @Test
    fun folderDragChangesOnlyTheFolderCellAndRejectsInvalidOrStaleDrops() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val items = db.workspaceItemDao()
            val folders = db.folderDao()
            val repository = WorkspaceRepository(
                items, db, folders, context.getSharedPreferences("qa_workspace_page_moves", Context.MODE_PRIVATE),
            )
            val page = requireNotNull(repository.createPage())
            val one = LauncherApp(AppKey("qa.folder.one", "Main"), "One", null)
            val two = LauncherApp(AppKey("qa.folder.two", "Main"), "Two", null)
            assertTrue(repository.insertWorkspaceAt(one, 0, page))
            assertTrue(repository.insertWorkspaceAt(two, 1, page))
            assertTrue(repository.createFolderFromDrop(
                two, 0, "Tools", WorkspaceRepository.FolderDropSource.Workspace(1, page), page,
            ))
            val source = folders.getAll().single()
            val folder = Folder(source.id, source.title, source.cellIndex, page)
            assertTrue(repository.insertWorkspaceAt(one, 4, page))
            folders.insert(FolderEntity(title = "Tools", cellIndex = 5, pageId = page))
            assertTrue(repository.insertWorkspaceAt(two, 7, DEFAULT_WORKSPACE_PAGE_ID))
            val beforeItems = items.getAll().sortedBy { it.id }
            val beforeFolders = folders.getAll().sortedBy { it.id }

            for (invalid in listOf(-1, 0, 5, GridCanvas.DEFAULT.capacity)) {
                assertFalse(repository.moveFolderToCell(folder, page, invalid, GridCanvas.DEFAULT))
            }
            assertEquals(beforeFolders, folders.getAll().sortedBy { it.id })
            assertTrue(repository.moveFolderToCell(folder, page, 7, GridCanvas.DEFAULT))
            assertFalse(repository.moveFolderToCell(folder, page, 6, GridCanvas.DEFAULT))
            assertEquals(
                beforeFolders.map { if (it.id == folder.id) it.copy(cellIndex = 7) else it },
                folders.getAll().sortedBy { it.id },
            )
            assertEquals(beforeItems, items.getAll().sortedBy { it.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun exactFolderDropAcrossPagesPreservesNameMemberRowsAndOtherPlacements() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_folder_edge_exact"
        context.deleteSharedPreferences(prefsName)
        try {
            val items = db.workspaceItemDao()
            val folders = db.folderDao()
            val pages = db.workspacePageDao()
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val repository = WorkspaceRepository(items, db, folders, prefs)
            val source = DEFAULT_WORKSPACE_PAGE_ID
            val destination = requireNotNull(repository.createPage())
            val grid = GridCanvas.DEFAULT
            val first = LauncherApp(AppKey("qa.folder.first", "Main"), "First")
            val second = LauncherApp(AppKey("qa.folder.second", "Main"), "Second")
            assertTrue(repository.insertWorkspaceAt(first, 0, source))
            assertTrue(repository.insertWorkspaceAt(second, 1, source))
            assertTrue(repository.createFolderFromDrop(
                second, 0, "Pinned tools", WorkspaceRepository.FolderDropSource.Workspace(1), source,
            ))
            val row = folders.getAll().single()
            val folder = Folder(row.id, row.title, row.cellIndex, source)
            assertTrue(repository.insertWorkspaceAt(first, 4, destination))
            folders.insert(FolderEntity(title = "Other folder", cellIndex = 5, pageId = destination))
            assertTrue(repository.insertIntoDock(second, 0))
            val originalItems = items.getAll().sortedBy { it.id }
            val originalFolders = folders.getAll().sortedBy { it.id }
            val originalPages = pages.getAll()

            assertFalse(repository.moveFolderToCell(folder, destination, 5, grid))
            assertFalse(repository.moveFolderToCell(folder, destination, 19, grid.copy(columns = 5)))
            assertFalse(repository.moveFolderToCell(folder.copy(cellIndex = 1), destination, 19, grid))
            assertFalse(repository.moveFolderToCell(folder, destination + 500, 19, grid))
            val settings = WorkspacePreferences(prefs)
            settings.layoutLocked = true
            assertFalse(repository.moveFolderToCell(folder, destination, 19, grid))
            assertEquals(originalFolders, folders.getAll().sortedBy { it.id })
            assertEquals(originalItems, items.getAll().sortedBy { it.id })
            assertEquals(originalPages, pages.getAll())

            settings.layoutLocked = false
            assertTrue(repository.moveFolderToCell(folder, destination, 19, grid))
            assertEquals(
                originalFolders.map { if (it.id == folder.id) it.copy(pageId = destination, cellIndex = 19) else it },
                folders.getAll().sortedBy { it.id },
            )
            assertEquals(originalItems, items.getAll().sortedBy { it.id })
            assertEquals(originalPages, pages.getAll())
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun occupiedCrossPageFolderDropDisplacesTheExactPinAndPreservesOtherRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_folder_edge_occupied"
        context.deleteSharedPreferences(prefsName)
        try {
            val items = db.workspaceItemDao()
            val folders = db.folderDao()
            val pages = db.workspacePageDao()
            val widgets = db.widgetDao()
            val repository = WorkspaceRepository(items, db, folders, context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
            val source = DEFAULT_WORKSPACE_PAGE_ID
            val destination = requireNotNull(repository.createPage())
            val grid = GridCanvas.DEFAULT
            val first = LauncherApp(AppKey("qa.folder.first", "Main"), "First")
            val second = LauncherApp(AppKey("qa.folder.second", "Main"), "Second")
            assertTrue(repository.insertWorkspaceAt(first, 0, source))
            assertTrue(repository.insertWorkspaceAt(second, 1, source))
            assertTrue(repository.createFolderFromDrop(
                second, 0, "Pinned tools", WorkspaceRepository.FolderDropSource.Workspace(1), source,
            ))
            val row = folders.getAll().single()
            val folder = Folder(row.id, row.title, row.cellIndex, source)
            assertTrue(repository.insertWorkspaceAt(first, 7, source))
            assertTrue(repository.insertWorkspaceAt(first, 4, destination))
            folders.insert(FolderEntity(title = "Other folder", cellIndex = 5, pageId = destination))
            assertTrue(repository.insertIntoDock(second, 0))
            widgets.insert(WidgetEntity(
                appWidgetId = 42, providerPackage = "qa", providerClass = "qa.Widget",
                pageId = destination, cellIndex = 9, spanX = 1, spanY = 1,
            ))
            val originalItems = items.getAll().sortedBy { it.id }
            val originalFolders = folders.getAll().sortedBy { it.id }
            val originalPages = pages.getAll()
            val originalWidgets = widgets.all()
            val originalGrid = db.workspaceGridDao().get()
            val displaced = originalItems.single {
                it.pageId == destination && it.cellIndex == 4 && it.folderId == null
            }
            assertEquals("qa.folder.first", displaced.packageName)
            assertEquals(2, originalItems.count { it.folderId == folder.id })
            assertTrue(originalItems.any { it.pageId == source && it.cellIndex == 7 && it.folderId == null })
            assertTrue(originalItems.any { it.container == Container.DOCK.name && it.folderId == null })

            assertFalse(repository.moveFolderToCell(folder.copy(cellIndex = 1), destination, 4, grid))
            assertFalse(repository.moveFolderToCell(folder.copy(pageId = destination), destination, 4, grid))
            assertFalse(repository.moveFolderToCell(folder.copy(id = folder.id + 500), destination, 4, grid))
            assertEquals(originalItems, items.getAll().sortedBy { it.id })
            assertEquals(originalFolders, folders.getAll().sortedBy { it.id })
            assertEquals(originalPages, pages.getAll())
            assertEquals(originalWidgets, widgets.all())
            assertEquals(originalGrid, db.workspaceGridDao().get())

            assertTrue(repository.moveFolderToCell(folder, destination, 4, grid))
            assertEquals(
                originalItems.map { if (it.id == displaced.id) it.copy(cellIndex = 6) else it },
                items.getAll().sortedBy { it.id },
            )
            assertEquals(
                originalFolders.map { if (it.id == folder.id) it.copy(pageId = destination, cellIndex = 4) else it },
                folders.getAll().sortedBy { it.id },
            )
            assertEquals(originalPages, pages.getAll())
            assertEquals(originalWidgets, widgets.all())
            assertEquals(originalGrid, db.workspaceGridDao().get())
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun edgeAppendMovesTheExactClosedFolderAndNeverLeavesAnEmptyPageOnRefusal() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa_folder_edge_append"
        context.deleteSharedPreferences(prefsName)
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val items = db.workspaceItemDao()
            val folders = db.folderDao()
            val pages = db.workspacePageDao()
            val repository = WorkspaceRepository(items, db, folders, prefs)
            val source = DEFAULT_WORKSPACE_PAGE_ID
            val grid = GridCanvas.DEFAULT
            val first = LauncherApp(AppKey("qa.folder.first", "Main"), "First")
            val second = LauncherApp(AppKey("qa.folder.second", "Main"), "Second")
            assertTrue(repository.insertWorkspaceAt(first, 0, source))
            assertTrue(repository.insertWorkspaceAt(second, 1, source))
            assertTrue(repository.createFolderFromDrop(
                second, 0, "Pinned tools", WorkspaceRepository.FolderDropSource.Workspace(1), source,
            ))
            val row = folders.getAll().single()
            assertTrue(repository.insertWorkspaceAt(second, 5, source))
            assertTrue(repository.insertIntoDock(first, 0))
            val originalItems = items.getAll().sortedBy { it.id }
            val originalFolders = folders.getAll().sortedBy { it.id }
            val originalPages = pages.getAll()
            val settings = WorkspacePreferences(prefs)

            assertNull(repository.appendPageWithFolder(row.id, source, 1, source, 7, grid))
            assertNull(repository.appendPageWithFolder(row.id + 500, source, 0, source, 7, grid))
            assertNull(repository.appendPageWithFolder(row.id, source, 0, source, grid.capacity, grid))
            assertNull(repository.appendPageWithFolder(row.id, source, 0, source, 7, grid.copy(columns = 3)))
            settings.layoutLocked = true
            assertNull(repository.appendPageWithFolder(row.id, source, 0, source, 7, grid))
            settings.layoutLocked = false
            // Only the trailing page can be extended.
            val later = requireNotNull(repository.createPage())
            assertNull(repository.appendPageWithFolder(row.id, source, 0, source, 7, grid))
            assertNull(repository.appendPageWithFolder(row.id, later, 0, later, 7, grid))
            assertTrue(repository.removeEmptyPage(later))
            assertEquals(originalPages, pages.getAll())
            assertEquals(originalFolders, folders.getAll().sortedBy { it.id })
            assertEquals(originalItems, items.getAll().sortedBy { it.id })

            val target = requireNotNull(repository.appendPageWithFolder(row.id, source, 0, source, 7, grid))
            assertEquals(
                originalPages + WorkspacePageEntity(id = target, rank = originalPages.last().rank + 1),
                pages.getAll(),
            )
            assertEquals(
                originalFolders.map { if (it.id == row.id) it.copy(pageId = target, cellIndex = 7) else it },
                folders.getAll().sortedBy { it.id },
            )
            assertEquals(originalItems, items.getAll().sortedBy { it.id })

            repeat(MAX_WORKSPACE_PAGES - 2) { requireNotNull(repository.createPage()) }
            val capped = pages.getAll()
            assertNull(repository.appendPageWithFolder(row.id, target, 7, capped.last().id, 8, grid))
            assertEquals(capped, pages.getAll())
        } finally {
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    private class CountingDiscovery(@Volatile var apps: List<LauncherApp>) : AppDiscovery {
        var calls = 0
            private set

        override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
            calls++
            return apps
        }

        override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
    }
}
