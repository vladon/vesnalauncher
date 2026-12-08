package dev.vladon.vesna.launcher.workspace

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.PinSnapshot
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspaceIconCache
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the same preview, drop, and finish calls as Home's edge routes. */
@RunWith(AndroidJUnit4::class)
class PageEdgeAutoRemovalControllerTest {
    private lateinit var context: Context
    private lateinit var db: LauncherDatabase
    private lateinit var prefs: SharedPreferences
    private lateinit var prefsName: String
    private lateinit var repo: WorkspaceRepository
    private lateinit var cacheRoot: File
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Default)
    private val grid = GridCanvas.DEFAULT

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        prefsName = "edge-cleanup-${UUID.randomUUID()}"
        prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().putBoolean("workspace_seeded", true).apply()
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
        cacheRoot = File(context.cacheDir, prefsName)
    }

    @After
    fun tearDown() {
        runBlocking { job.cancelAndJoin() }
        db.close()
        context.deleteSharedPreferences(prefsName)
        cacheRoot.deleteRecursively()
    }

    private fun app(name: String) = LauncherApp(AppKey("qa.edge.$name", "Main"), name)

    private suspend fun pin(app: LauncherApp, page: Long, cell: Int): Long =
        db.workspaceItemDao().insert(
            WorkspaceItemEntity(
                packageName = app.key.packageName, className = app.key.className,
                container = "WORKSPACE", cellIndex = cell, userSerial = app.key.userSerial,
                pageId = page, customLabel = "custom ${app.label}",
            ),
        )

    private suspend fun member(app: LauncherApp, folder: Long, rank: Int): Long =
        db.workspaceItemDao().insert(
            WorkspaceItemEntity(
                packageName = app.key.packageName, className = app.key.className,
                container = "WORKSPACE", cellIndex = rank, userSerial = app.key.userSerial,
                folderId = folder, customLabel = "custom ${app.label}",
            ),
        )

    private suspend fun pages() = db.workspacePageDao().getAll().map { it.id }

    private suspend fun controller(vararg apps: LauncherApp): LauncherController {
        val controllerCache = File(cacheRoot, UUID.randomUUID().toString())
        val cacheContext = object : ContextWrapper(context) {
            override fun getFilesDir(): File = File(controllerCache, "files").apply { mkdirs() }
            override fun getNoBackupFilesDir(): File = File(controllerCache, "no-backup").apply { mkdirs() }
        }
        val discovery = object : AppDiscovery {
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> = apps.toList()
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
        }
        return LauncherController(
            scope, discovery, AppLauncher(context), repo, WorkspaceIconCache(cacheContext), db.widgetDao(),
            MutableSharedFlow<PackageEvent>(),
        ).also { c ->
            withTimeout(10_000) { c.state.first { it.pageIds.isNotEmpty() && it.apps.size == apps.size } }
        }
    }

    private suspend fun select(c: LauncherController, page: Long) {
        if (c.state.value.activePageId == page && !c.state.value.isDragPagePreview) {
            assertTrue(repo.selectPage(page))
            return
        }
        c.selectWorkspacePage(page)
        withTimeout(10_000) { c.state.first { it.activePageId == page && !it.isDragPagePreview } }
    }

    private suspend fun preview(c: LauncherController, page: Long) {
        c.previewWorkspacePageForDrag(page)
        withTimeout(10_000) { c.state.first { it.activePageId == page && it.isDragPagePreview } }
    }

    private suspend fun finish(c: LauncherController, page: Long) {
        c.finishWorkspacePagePreview(page)
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == page && !it.isDragPagePreview } }
    }

    @Test(timeout = 20_000)
    fun existingPinDropRemovesSourceAndCommitsSelectionWhileMainRecovers(): Unit = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("moving")
        val pinId = pin(moving, source, 3)
        val before = db.workspaceItemDao().getAll().single()
        assertTrue(repo.setMainPage(source))
        assertTrue(repo.selectPage(source))
        val c = controller(moving)
        select(c, source)
        preview(c, first)

        assertTrue(c.moveWorkspacePinToCell(pinId, source, 3, first, 7))
        finish(c, first)

        assertEquals(listOf(first), pages())
        assertEquals(before.copy(pageId = first, cellIndex = 7), db.workspaceItemDao().getAll().single())
        assertEquals(first, repo.savedActivePageId())
        assertEquals(first, repo.mainPageId())
        assertTrue(c.selectMainPage())
        withTimeout(10_000) { c.state.first { it.activePageId == first && !it.isDragPagePreview } }
    }

    @Test(timeout = 20_000)
    fun survivingMainPageAndCommittedActivePagePersistAcrossControllerRecreation() = runBlocking {
        val first = pages().single()
        val main = requireNotNull(repo.createPage())
        val source = requireNotNull(repo.createPage())
        val moving = app("recreate")
        val pinId = pin(moving, source, 3)
        assertTrue(repo.setMainPage(main))
        assertTrue(repo.selectPage(source))
        val c = controller(moving)
        select(c, source)
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(pinId, source, 3, first, 6))
        finish(c, first)
        assertEquals(first, repo.savedActivePageId())
        assertEquals(main, repo.mainPageId())
        val reopened = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
        assertEquals(first, reopened.savedActivePageId())
        assertEquals(main, reopened.mainPageId())
        val recreated = controller(moving)
        assertTrue(recreated.selectMainPage())
        withTimeout(10_000) { recreated.state.first { it.activePageId == main && !it.isDragPagePreview } }
        assertEquals(main, reopened.savedActivePageId())
        assertEquals(listOf(first, main), pages())
    }

    @Test(timeout = 20_000)
    fun appendPinKeepsPreviewUntilNewPageCanRenderAndSelectsIt() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("append")
        val pinId = pin(moving, source, 2)
        val before = db.workspaceItemDao().getAll().single()
        assertTrue(repo.setMainPage(source))
        assertTrue(repo.selectPage(source))
        val c = controller(moving)
        select(c, source)
        c.previewNewWorkspacePageForDrag(source)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == source } }

        assertTrue(c.finishNewWorkspacePagePreview(pinId, source, 2, 8, grid))
        val during = c.state.first { source !in it.pageIds && it.pageIds.size == 2 }
        val destination = during.pageIds.last()
        assertTrue(during.isDragPagePreview)
        assertEquals(NEW_WORKSPACE_PAGE_PREVIEW_ID, during.activePageId)
        assertEquals(source, during.newPagePreviewAfter)
        assertEquals(destination, repo.savedActivePageId())
        assertEquals(first, repo.mainPageId())
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == destination && !it.isDragPagePreview } }
        assertEquals(before.copy(pageId = destination, cellIndex = 8), db.workspaceItemDao().getAll().single())
        assertEquals(listOf(first, destination), pages())
    }

    @Test(timeout = 20_000)
    fun existingAndAppendedFolderDropsKeepMembersAndDisplacedPin() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val a = app("folder-a")
        val b = app("folder-b")
        val displaced = app("displaced")
        val destinationPin = pin(displaced, first, 4)
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", pageId = source, cellIndex = 2))
        member(a, folderId, 1)
        member(b, folderId, 4)
        val members = db.workspaceItemDao().folderMembersInOrder(folderId)
        val c = controller(a, b, displaced)
        select(c, source)
        preview(c, first)

        assertTrue(c.moveFolderToCell(Folder(folderId, "Tools", 2, source), first, 4, grid))
        finish(c, first)
        assertEquals(listOf(first), pages())
        assertEquals(first, db.folderDao().getById(folderId)!!.pageId)
        assertEquals(4, db.folderDao().getById(folderId)!!.cellIndex)
        assertEquals(members, db.workspaceItemDao().folderMembersInOrder(folderId))
        assertEquals(5, db.workspaceItemDao().getAll().single { it.id == destinationPin }.cellIndex)

        val trailing = requireNotNull(repo.createPage())
        val secondId = db.withTransaction {
            val id = db.folderDao().insert(FolderEntity(title = "Other", pageId = trailing, cellIndex = 3))
            member(a, id, 0)
            member(b, id, 1)
            id
        }
        val secondMembers = db.workspaceItemDao().folderMembersInOrder(secondId)
        select(c, trailing)
        c.previewNewWorkspacePageForDrag(trailing)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == trailing } }
        assertTrue(c.finishNewWorkspacePagePreviewWithFolder(secondId, trailing, 3, 6, grid))
        val appended = pages().last()
        assertFalse(trailing in pages())
        assertEquals(secondMembers, db.workspaceItemDao().folderMembersInOrder(secondId))
        assertEquals(appended, db.folderDao().getById(secondId)!!.pageId)
        assertEquals(6, db.folderDao().getById(secondId)!!.cellIndex)
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == appended && !it.isDragPagePreview } }
        assertEquals(appended, repo.savedActivePageId())
    }

    @Test(timeout = 20_000)
    fun crossPageGroupAndJoinDeleteOnlyTheirEmptiedSources() = runBlocking {
        val first = pages().single()
        val groupSource = requireNotNull(repo.createPage())
        val joinSource = requireNotNull(repo.createPage())
        val target = app("target")
        val grouped = app("grouped")
        val joined = app("joined")
        val targetId = pin(target, first, 4)
        val groupedId = pin(grouped, groupSource, 2)
        val joinedId = pin(joined, joinSource, 6)
        val original = db.workspaceItemDao().getAll().associateBy { it.id }
        val c = controller(target, grouped, joined)
        select(c, groupSource)
        preview(c, first)
        val groupDrag = WorkspaceRepository.FolderDropSource.Workspace(2, groupSource, groupedId)

        assertTrue(c.groupWithCell(grouped, 4, "Grouped", groupDrag, first, target.key))
        finish(c, first)
        val folder = db.folderDao().getAll().single()
        assertEquals(first, folder.pageId)
        assertFalse(groupSource in pages())
        assertEquals(original.getValue(targetId).copy(pageId = null, folderId = folder.id), db.workspaceItemDao().getAll().single { it.id == targetId })
        assertEquals(original.getValue(groupedId).copy(pageId = null, folderId = folder.id), db.workspaceItemDao().getAll().single { it.id == groupedId })
        val existingMembers = db.workspaceItemDao().folderMembersInOrder(folder.id)

        select(c, joinSource)
        preview(c, first)
        val joinDrag = WorkspaceRepository.FolderDropSource.Workspace(6, joinSource, joinedId)
        assertTrue(c.joinFolder(joined, folder.id, joinDrag, first, 4))
        finish(c, first)
        assertEquals(listOf(first), pages())
        assertEquals(original.getValue(joinedId).copy(pageId = null, folderId = folder.id), db.workspaceItemDao().getAll().single { it.id == joinedId })
        assertEquals(existingMembers, db.workspaceItemDao().folderMembersInOrder(folder.id).filter { it.id != joinedId })
        assertEquals(first, repo.savedActivePageId())
    }

    @Test(timeout = 20_000)
    fun nonemptySourcesAndQuarantinedWidgetRowsArePreserved() = runBlocking {
        val first = pages().single()
        val moving = app("kept")
        val extra = app("extra")
        val pinPage = requireNotNull(repo.createPage())
        val folderPage = requireNotNull(repo.createPage())
        val widgetPage = requireNotNull(repo.createPage())
        val pinOne = pin(moving, pinPage, 1)
        pin(extra, pinPage, 2)
        val pinTwo = pin(moving, folderPage, 1)
        val folder = db.folderDao().insert(FolderEntity(title = "Keep", pageId = folderPage, cellIndex = 2))
        member(moving, folder, 0)
        member(extra, folder, 1)
        val folderMembers = db.workspaceItemDao().folderMembersInOrder(folder)
        val pinThree = pin(moving, widgetPage, 1)
        val widget = WidgetEntity(appWidgetId = 706, providerPackage = "qa.widget", providerClass = "Widget",
            pageId = widgetPage, cellIndex = 2, spanX = 1, spanY = 1, ownerToken = null)
        val widgetId = db.widgetDao().insert(widget)
        val c = controller(moving, extra)

        for ((source, id, targetCell) in listOf(Triple(pinPage, pinOne, 5), Triple(folderPage, pinTwo, 6), Triple(widgetPage, pinThree, 7))) {
            select(c, source)
            preview(c, first)
            assertTrue(c.moveWorkspacePinToCell(id, source, 1, first, targetCell))
            finish(c, first)
            assertTrue("Source page $source should be preserved", source in pages())
        }
        assertEquals(folderPage, db.folderDao().getById(folder)!!.pageId)
        assertEquals(folderMembers, db.workspaceItemDao().folderMembersInOrder(folder))
        assertEquals(widget.copy(id = widgetId), db.widgetDao().all().single())
    }

    @Test(timeout = 20_000)
    fun cancelledStaleLockedAndInvalidDropsDoNotMutateEitherPage() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("guard-moving")
        val target = app("guard-target")
        val movingId = pin(moving, source, 3)
        pin(target, first, 5)
        val memberOne = app("guard-member-one")
        val memberTwo = app("guard-member-two")
        val folder = db.folderDao().insert(FolderEntity(title = "Target", pageId = first, cellIndex = 7))
        val sourceFolder = db.folderDao().insert(FolderEntity(title = "Source", pageId = source, cellIndex = 9))
        member(memberOne, folder, 0)
        member(memberTwo, folder, 1)
        member(memberOne, sourceFolder, 0)
        member(memberTwo, sourceFolder, 1)
        assertTrue(repo.selectPage(source))
        val c = controller(moving, target, memberOne, memberTwo)
        select(c, source)
        val beforeItems = db.workspaceItemDao().getAll()
        val beforeFolders = db.folderDao().getAll()
        val beforePages = pages()
        preview(c, first)
        val drag = WorkspaceRepository.FolderDropSource.Workspace(3, source, movingId)
        assertFalse(c.moveWorkspacePinToCell(movingId + 1000, source, 3, first, 1))
        assertFalse(c.moveWorkspacePinToCell(movingId, source, 4, first, 1))
        assertFalse(c.moveWorkspacePinToCell(movingId, source, 3, first, grid.capacity))
        assertFalse(c.moveWorkspacePinToCell(movingId, source, 3, first, 5))
        assertFalse(c.groupWithCell(moving, 5, "Wrong", drag, first, moving.key))
        assertFalse(c.groupWithCell(moving, 5, "Wrong", drag.copy(pinId = movingId + 1), first, target.key))
        assertFalse(c.joinFolder(moving, folder, drag, first, 8))
        assertFalse(c.moveFolderToCell(Folder(sourceFolder, "Source", 8, source), first, 1, grid))
        assertFalse(c.moveFolderToCell(Folder(sourceFolder, "Source", 9, source), first, grid.capacity, grid))
        WorkspacePreferences(prefs).layoutLocked = true
        assertFalse(c.moveWorkspacePinToCell(movingId, source, 3, first, 1))
        assertFalse(c.groupWithCell(moving, 5, "Locked", drag, first, target.key))
        assertFalse(c.joinFolder(moving, folder, drag, first, 7))
        assertFalse(c.moveFolderToCell(Folder(sourceFolder, "Source", 9, source), first, 1, grid))
        WorkspacePreferences(prefs).layoutLocked = false
        c.cancelWorkspacePagePreview()
        assertFalse(c.moveWorkspacePinToCell(movingId, source, 3, first, 1))
        assertEquals(beforeItems, db.workspaceItemDao().getAll())
        assertEquals(beforeFolders, db.folderDao().getAll())
        assertEquals(beforePages, pages())
        assertEquals(source, repo.savedActivePageId())
    }

    @Test(timeout = 20_000)
    fun appendRefusalsIncludingPageCapLeaveSourceAndSelectionsUntouched() = runBlocking {
        val moving = app("capped")
        val folderMember = app("capped-member")
        val source = requireNotNull(repo.createPage())
        val pinId = pin(moving, source, 1)
        val folder = db.folderDao().insert(FolderEntity(title = "Capped", pageId = source, cellIndex = 4))
        member(moving, folder, 0)
        member(folderMember, folder, 1)
        repeat(MAX_WORKSPACE_PAGES - 2) { requireNotNull(repo.createPage()) }
        val tail = pages().last()
        assertTrue(repo.selectPage(source))
        val c = controller(moving, folderMember)
        select(c, source)
        c.previewNewWorkspacePageForDrag(tail)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == tail } }
        val beforePages = pages()
        val before = db.workspaceItemDao().getAll()
        val beforeFolders = db.folderDao().getAll()
        assertFalse(c.finishNewWorkspacePagePreviewWithFolder(folder, source, 4, 2, grid))
        assertFalse(c.finishNewWorkspacePagePreviewWithFolder(folder, source, 5, 2, grid))
        assertFalse(c.finishNewWorkspacePagePreview(pinId, source, 1, 2, grid))
        assertFalse(c.finishNewWorkspacePagePreview(pinId, source, 8, 2, grid))
        assertFalse(c.finishNewWorkspacePagePreview(pinId, source, 1, grid.capacity, grid))
        WorkspacePreferences(prefs).layoutLocked = true
        assertFalse(c.finishNewWorkspacePagePreviewWithFolder(folder, source, 4, 2, grid))
        assertFalse(c.finishNewWorkspacePagePreview(pinId, source, 1, 2, grid))
        WorkspacePreferences(prefs).layoutLocked = false
        c.cancelWorkspacePagePreview()
        assertEquals(beforePages, pages())
        assertEquals(before, db.workspaceItemDao().getAll())
        assertEquals(beforeFolders, db.folderDao().getAll())
        assertEquals(source, repo.savedActivePageId())
    }

    @Test(timeout = 20_000)
    fun restoredFirstPageAndStaleMainAndActiveIdsRecoverWithoutAssumingIdOne() = runBlocking {
        val firstApp = app("restored-first")
        val secondApp = app("restored-second")
        val snapshot = LayoutSnapshot(4, 5, true, listOf(0, 1), emptyList(), emptyList(), listOf(
            PinSnapshot(firstApp.key.packageName, firstApp.key.className, 0, 1, null, null, null, null),
            PinSnapshot(secondApp.key.packageName, secondApp.key.className, 1, 2, null, null, null, null),
        ))
        val original = pages().single()
        val newMain = requireNotNull(repo.createPage())
        assertTrue(repo.setMainPage(newMain))
        assertTrue(repo.selectPage(newMain))
        db.workspacePageDao().deleteIfEmpty(original)
        repo.applyRestore(snapshot)
        val first = pages().first()
        val second = pages().last()
        assertEquals(newMain, first)
        assertNotEquals(DEFAULT_WORKSPACE_PAGE_ID, first)
        db.workspaceStateDao().set(requireNotNull(db.workspaceStateDao().get()).copy(activePageId = 999999, mainPageId = 999999))
        WorkspacePreferences(prefs).pinNewApps = true
        val newApp = app("restored-new")
        repo.pinNewlyInstalledApp(newApp)
        assertEquals(first, db.workspaceItemDao().getAll().single { it.packageName == newApp.key.packageName }.pageId)
        assertEquals(first, repo.mainPageId())
        assertEquals(first, repo.savedActivePageId())
        val c = controller(firstApp, secondApp)
        assertTrue(c.selectMainPage())
        assertEquals(first, repo.mainPageId())
        assertEquals(first, repo.savedActivePageId())
        val firstPin = db.workspaceItemDao().getAll().single { it.pageId == first && it.packageName == firstApp.key.packageName }
        preview(c, second)
        assertTrue(c.moveWorkspacePinToCell(firstPin.id, first, 1, second, 3))
        finish(c, second)
        assertTrue(first in pages())
        assertFalse(repo.removeEmptyPage(first))
        val secondPin = db.workspaceItemDao().getAll().single { it.packageName == secondApp.key.packageName }
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(secondPin.id, second, 2, first, 5))
        finish(c, first)
        assertTrue(second in pages()) // The first moved pin is still there.
        select(c, second)
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(firstPin.id, second, 3, first, 6))
        finish(c, first)
        assertEquals(listOf(first), pages())
        assertEquals(first, repo.savedActivePageId())
        assertEquals(first, repo.mainPageId())
    }

    @Test(timeout = 20_000)
    fun extractingFromTwoMemberFolderLeavesSurvivorAndSourcePage() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val a = app("extract-a")
        val b = app("extract-b")
        val folder = db.folderDao().insert(FolderEntity(title = "Pair", pageId = source, cellIndex = 2))
        val leaving = member(a, folder, 0)
        val survivor = member(b, folder, 1)
        val c = controller(a, b)
        select(c, source)
        preview(c, first)
        assertTrue(c.moveFolderMemberToCell(leaving, folder, source, 8, first))
        finish(c, first)
        assertTrue(source in pages())
        assertNull(db.folderDao().getById(folder))
        val items = db.workspaceItemDao().getAll().associateBy { it.id }
        assertEquals(first, items.getValue(leaving).pageId)
        assertEquals(source, items.getValue(survivor).pageId)
        assertEquals(2, items.getValue(survivor).cellIndex)
    }

    @Test(timeout = 20_000)
    fun groupingAndJoiningRejectReplacementOfTheCapturedSourcePin() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("replaced")
        val target = app("replacement-target")
        val memberOne = app("replacement-member-one")
        val memberTwo = app("replacement-member-two")
        val oldId = pin(moving, source, 2)
        pin(target, first, 4)
        val folder = db.folderDao().insert(FolderEntity(title = "Target", pageId = first, cellIndex = 7))
        member(memberOne, folder, 0)
        member(memberTwo, folder, 1)
        val c = controller(moving, target, memberOne, memberTwo)
        select(c, source)
        preview(c, first)
        db.workspaceItemDao().deleteById(oldId)
        val replacement = pin(moving, source, 2)
        assertNotEquals(oldId, replacement)
        val before = db.workspaceItemDao().getAll()
        val beforePages = pages()
        val stale = WorkspaceRepository.FolderDropSource.Workspace(2, source, oldId)
        assertFalse(c.groupWithCell(moving, 4, "Wrong", stale, first, target.key))
        assertFalse(c.joinFolder(moving, folder, stale, first, 7))
        assertEquals(before, db.workspaceItemDao().getAll())
        assertEquals(beforePages, pages())
        c.cancelWorkspacePagePreview()
    }

    @Test(timeout = 20_000)
    fun groupingRejectsReplacementOfTheCapturedTargetPin() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("target-replacement-moving")
        val target = app("target-replacement-target")
        val movingId = pin(moving, source, 2)
        val targetId = pin(target, first, 4)
        val c = controller(moving, target)
        select(c, source)
        preview(c, first)
        db.workspaceItemDao().deleteById(targetId)
        val replacementId = pin(target, first, 4)
        assertNotEquals(targetId, replacementId)
        val before = db.workspaceItemDao().getAll()
        val drag = WorkspaceRepository.FolderDropSource.Workspace(2, source, movingId)
        assertFalse(c.groupWithCell(moving, 4, "Wrong", drag, first, target.key, targetId))
        assertEquals(before, db.workspaceItemDao().getAll())
        assertTrue(db.folderDao().getAll().isEmpty())
        c.cancelWorkspacePagePreview()
    }

    @Test(timeout = 20_000)
    fun appendingFolderMemberKeepsTheSurvivorOnItsOriginalPage() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val leavingApp = app("append-member")
        val survivorApp = app("append-survivor")
        val folder = db.folderDao().insert(FolderEntity(title = "Pair", pageId = source, cellIndex = 4))
        val leaving = member(leavingApp, folder, 0)
        val survivor = member(survivorApp, folder, 1)
        val c = controller(leavingApp, survivorApp)
        select(c, source)
        c.previewNewWorkspacePageForDrag(source)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == source } }
        assertTrue(c.finishNewWorkspacePagePreviewFromFolder(leaving, folder, source, 6, grid))
        val destination = pages().last()
        assertEquals(listOf(first, source, destination), pages())
        assertNull(db.folderDao().getById(folder))
        val items = db.workspaceItemDao().getAll().associateBy { it.id }
        assertEquals(destination, items.getValue(leaving).pageId)
        assertEquals(6, items.getValue(leaving).cellIndex)
        assertEquals(source, items.getValue(survivor).pageId)
        assertEquals(4, items.getValue(survivor).cellIndex)
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == destination && !it.isDragPagePreview } }
        assertEquals(destination, repo.savedActivePageId())
    }

    @Test(timeout = 20_000)
    fun cancellationBeforeTransactionLeavesMoveAndPageUntouched() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("cancel-wait")
        val pinId = pin(moving, source, 3)
        assertTrue(repo.selectPage(source))
        val c = controller(moving)
        select(c, source)
        preview(c, first)
        val beforeItems = db.workspaceItemDao().getAll()
        val beforePages = pages()
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blocker = async(Dispatchers.IO) {
            db.withTransaction {
                held.complete(Unit)
                release.await()
            }
        }
        held.await()
        val move = async(start = CoroutineStart.UNDISPATCHED) {
            c.moveWorkspacePinToCell(pinId, source, 3, first, 6)
        }
        move.cancel()
        release.complete(Unit)
        move.join()
        blocker.await()
        assertEquals(beforeItems, db.workspaceItemDao().getAll())
        assertEquals(beforePages, pages())
        assertEquals(source, repo.savedActivePageId())
        c.cancelWorkspacePagePreview()
    }

    @Test(timeout = 20_000)
    fun pageDeletionFailureRollsBackThePinMove() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("rollback")
        val pinId = pin(moving, source, 3)
        assertTrue(repo.selectPage(source))
        val c = controller(moving)
        select(c, source)
        preview(c, first)
        val beforeItems = db.workspaceItemDao().getAll()
        val beforePages = pages()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER edge_cleanup_failpoint BEFORE DELETE ON workspace_pages " +
                "WHEN OLD.id = $source BEGIN SELECT RAISE(ABORT, 'edge cleanup failpoint'); END",
        )
        val thrown = try {
            c.moveWorkspacePinToCell(pinId, source, 3, first, 7)
            error("Expected the page deletion failpoint")
        } catch (expected: SQLiteConstraintException) {
            expected
        }
        assertTrue(thrown.message.orEmpty().contains("edge cleanup failpoint"))
        assertEquals(beforeItems, db.workspaceItemDao().getAll())
        assertEquals(beforePages, pages())
        assertEquals(source, repo.savedActivePageId())
        c.cancelWorkspacePagePreview()
    }

    @Test(timeout = 20_000)
    fun sessionUnlockPermitsGroupJoinAndEdgeMoveButRelockRejectsThem(): Unit = runBlocking {
        val first = pages().single()
        val groupSource = requireNotNull(repo.createPage())
        val joinSource = requireNotNull(repo.createPage())
        val movingSource = requireNotNull(repo.createPage())
        val target = app("unlock-target")
        val group = app("unlock-group")
        val join = app("unlock-join")
        val moving = app("unlock-moving")
        val blocked = app("relocked-moving")
        val otherTarget = app("relocked-target")
        pin(target, first, 4)
        pin(otherTarget, first, 9)
        val groupId = pin(group, groupSource, 1)
        val joinId = pin(join, joinSource, 2)
        val movingId = pin(moving, movingSource, 3)
        val preferences = WorkspacePreferences(prefs)
        preferences.layoutLocked = true
        repo.widgetSessionUnlocked = true
        val c = controller(target, group, join, moving, blocked, otherTarget)
        select(c, groupSource)
        preview(c, first)
        assertTrue(c.groupWithCell(group, 4, "Unlocked", WorkspaceRepository.FolderDropSource.Workspace(1, groupSource, groupId), first, target.key))
        finish(c, first)
        val folder = db.folderDao().getAll().single()
        select(c, joinSource)
        preview(c, first)
        assertTrue(c.joinFolder(join, folder.id, WorkspaceRepository.FolderDropSource.Workspace(2, joinSource, joinId), first, 4))
        finish(c, first)
        select(c, movingSource)
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(movingId, movingSource, 3, first, 7))
        finish(c, first)
        assertTrue(preferences.layoutLocked)
        assertFalse(groupSource in pages())
        assertFalse(joinSource in pages())
        assertFalse(movingSource in pages())

        val blockedSource = requireNotNull(repo.createPage())
        val blockedId = pin(blocked, blockedSource, 3)
        select(c, blockedSource)
        preview(c, first)
        repo.widgetSessionUnlocked = false
        val before = db.workspaceItemDao().getAll()
        val blockedDrag = WorkspaceRepository.FolderDropSource.Workspace(3, blockedSource, blockedId)
        assertFalse(c.moveWorkspacePinToCell(blockedId, blockedSource, 3, first, 8))
        assertFalse(c.groupWithCell(blocked, 9, "Locked", blockedDrag, first, otherTarget.key))
        assertFalse(c.joinFolder(blocked, folder.id, blockedDrag, first, 4))
        assertEquals(before, db.workspaceItemDao().getAll())
        assertTrue(blockedSource in pages())
        assertTrue(preferences.layoutLocked)
        c.cancelWorkspacePagePreview()
    }

    @Test(timeout = 20_000)
    fun sessionUnlockPermitsMenuAndAppendRoutesButRelockKeepsPersistentLock(): Unit = runBlocking {
        val first = pages().single()
        val pinSource = requireNotNull(repo.createPage())
        val folderSource = requireNotNull(repo.createPage())
        val appendSource = requireNotNull(repo.createPage())
        val moving = app("unlock-menu-pin")
        val memberA = app("unlock-menu-a")
        val memberB = app("unlock-menu-b")
        val appended = app("unlock-append")
        val pinId = pin(moving, pinSource, 3)
        val folderId = db.folderDao().insert(FolderEntity(title = "Menu", pageId = folderSource, cellIndex = 1))
        member(memberA, folderId, 0)
        member(memberB, folderId, 1)
        val appendId = pin(appended, appendSource, 2)
        val preferences = WorkspacePreferences(prefs)
        preferences.layoutLocked = true
        repo.widgetSessionUnlocked = true
        assertEquals(PageMoveResult.MOVED, repo.movePinToPage(pinId, 3, pinSource, first))
        assertEquals(PageMoveResult.MOVED, repo.moveFolderToPage(Folder(folderId, "Menu", 1, folderSource), first))
        val c = controller(moving, memberA, memberB, appended)
        select(c, appendSource)
        c.previewNewWorkspacePageForDrag(appendSource)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == appendSource } }
        assertTrue(c.finishNewWorkspacePagePreview(appendId, appendSource, 2, 4, grid))
        val appendedPage = pages().last()
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == appendedPage && !it.isDragPagePreview } }

        val folderAppendSource = requireNotNull(repo.createPage())
        val appendFolderId = db.withTransaction {
            val id = db.folderDao().insert(FolderEntity(title = "Append", pageId = folderAppendSource, cellIndex = 5))
            member(memberA, id, 0)
            member(memberB, id, 1)
            id
        }
        select(c, folderAppendSource)
        c.previewNewWorkspacePageForDrag(folderAppendSource)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == folderAppendSource } }
        assertTrue(c.finishNewWorkspacePagePreviewWithFolder(appendFolderId, folderAppendSource, 5, 6, grid))
        val folderDestination = pages().last()
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == folderDestination && !it.isDragPagePreview } }

        val memberSource = requireNotNull(repo.createPage())
        val (memberFolder, leaving, survivor) = db.withTransaction {
            val folder = db.folderDao().insert(FolderEntity(title = "Pair", pageId = memberSource, cellIndex = 4))
            val leavingId = member(memberA, folder, 0)
            val survivorId = member(memberB, folder, 1)
            Triple(folder, leavingId, survivorId)
        }
        select(c, memberSource)
        c.previewNewWorkspacePageForDrag(memberSource)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == memberSource } }
        assertTrue(c.finishNewWorkspacePagePreviewFromFolder(leaving, memberFolder, memberSource, 7, grid))
        val memberDestination = pages().last()
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == memberDestination && !it.isDragPagePreview } }
        assertEquals(memberSource, db.workspaceItemDao().getAll().single { it.id == survivor }.pageId)
        assertTrue(preferences.layoutLocked)

        val blockedSource = requireNotNull(repo.createPage())
        val blockedPin = pin(appended, blockedSource, 3)
        val (blockedFolderId, blockedMember) = db.withTransaction {
            val folder = db.folderDao().insert(FolderEntity(title = "Blocked", pageId = blockedSource, cellIndex = 4))
            val memberId = member(memberA, folder, 0)
            member(memberB, folder, 1)
            Pair(folder, memberId)
        }
        val blockedFolder = Folder(blockedFolderId, "Blocked", 4, blockedSource)
        repo.widgetSessionUnlocked = false
        val before = db.workspaceItemDao().getAll()
        assertEquals(PageMoveResult.UNAVAILABLE, repo.movePinToPage(blockedPin, 3, blockedSource, first))
        assertEquals(PageMoveResult.UNAVAILABLE, repo.moveFolderToPage(blockedFolder, first))
        select(c, blockedSource)
        preview(c, first)
        assertFalse(c.moveFolderToCell(blockedFolder, first, 10, grid))
        assertFalse(c.moveFolderMemberToCell(blockedMember, blockedFolderId, blockedSource, 11, first))
        c.cancelWorkspacePagePreview()
        c.previewNewWorkspacePageForDrag(blockedSource)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == blockedSource } }
        assertFalse(c.finishNewWorkspacePagePreview(blockedPin, blockedSource, 3, 8, grid))
        assertFalse(c.finishNewWorkspacePagePreviewWithFolder(blockedFolderId, blockedSource, 4, 8, grid))
        assertFalse(c.finishNewWorkspacePagePreviewFromFolder(blockedMember, blockedFolderId, blockedSource, 8, grid))
        c.cancelWorkspacePagePreview()
        assertEquals(before, db.workspaceItemDao().getAll())
        assertTrue(blockedSource in pages())
        assertTrue(preferences.layoutLocked)
    }

    @Test(timeout = 20_000)
    fun folderUndoRetainsTheSourcePageAndRestoresItsExactRows(): Unit = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("folder-undo-moving")
        val a = app("folder-undo-a")
        val b = app("folder-undo-b")
        val pinId = pin(moving, source, 1)
        val folderId = db.folderDao().insert(FolderEntity(title = "Undo", pageId = source, cellIndex = 4))
        member(a, folderId, 0)
        member(b, folderId, 2)
        val folderRow = db.folderDao().getById(folderId)!!
        val members = db.workspaceItemDao().folderMembersInOrder(folderId)
        assertTrue(repo.setMainPage(source))
        WorkspacePreferences(prefs).layoutLocked = true
        repo.widgetSessionUnlocked = true
        val c = controller(moving, a, b)
        select(c, source)
        val removed = requireNotNull(c.unpinFolderWithUndo(Folder(folderId, "Undo", 4, source)))
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(pinId, source, 1, first, 7))
        finish(c, first)
        assertTrue(source in pages())
        assertFalse(repo.removeEmptyPage(source))
        assertEquals(source, repo.mainPageId())
        assertEquals(FolderRestoreResult.RESTORED, c.finishFolderUnpin(removed, undo = true))
        assertEquals(folderRow, db.folderDao().getById(folderId))
        assertEquals(members, db.workspaceItemDao().folderMembersInOrder(folderId))
        assertTrue(source in pages())
        assertTrue(WorkspacePreferences(prefs).layoutLocked)
        repo.widgetSessionUnlocked = false
        assertTrue(WorkspacePreferences(prefs).layoutLocked)
    }

    @Test(timeout = 20_000)
    fun folderUndoAlsoProtectsTheSourceDuringAnAppendedPageDrop(): Unit = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("undo-append-moving")
        val a = app("undo-append-a")
        val b = app("undo-append-b")
        val pinId = pin(moving, source, 1)
        val folderId = db.folderDao().insert(FolderEntity(title = "Undo", pageId = source, cellIndex = 4))
        member(a, folderId, 0)
        member(b, folderId, 1)
        val originalMembers = db.workspaceItemDao().folderMembersInOrder(folderId)
        val c = controller(moving, a, b)
        select(c, source)
        val removed = requireNotNull(c.unpinFolderWithUndo(Folder(folderId, "Undo", 4, source)))
        c.previewNewWorkspacePageForDrag(source)
        withTimeout(10_000) { c.state.first { it.newPagePreviewAfter == source } }
        assertTrue(c.finishNewWorkspacePagePreview(pinId, source, 1, 6, grid))
        val destination = pages().last()
        assertEquals(listOf(first, source, destination), pages())
        c.cancelWorkspacePagePreview()
        withTimeout(10_000) { c.state.first { it.activePageId == destination && !it.isDragPagePreview } }
        assertEquals(FolderRestoreResult.RESTORED, c.finishFolderUnpin(removed, undo = true))
        assertEquals(source, db.folderDao().getById(folderId)!!.pageId)
        assertEquals(originalMembers, db.workspaceItemDao().folderMembersInOrder(folderId))
        assertEquals(destination, repo.savedActivePageId())
    }

    @Test(timeout = 20_000)
    fun failedFolderUndoKeepsTheReplacementAndReleasesItsPageReservation(): Unit = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("undo-collision-moving")
        val replacement = app("undo-collision-replacement")
        val a = app("undo-collision-a")
        val b = app("undo-collision-b")
        val pinId = pin(moving, source, 1)
        val folderId = db.folderDao().insert(FolderEntity(title = "Undo", pageId = source, cellIndex = 4))
        member(a, folderId, 0)
        member(b, folderId, 1)
        val c = controller(moving, replacement, a, b)
        select(c, source)
        val removed = requireNotNull(c.unpinFolderWithUndo(Folder(folderId, "Undo", 4, source)))
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(pinId, source, 1, first, 7))
        finish(c, first)
        val replacementId = pin(replacement, source, 4)
        val replacementRow = db.workspaceItemDao().getAll().single { it.id == replacementId }
        assertEquals(FolderRestoreResult.NO_ROOM, c.finishFolderUnpin(removed, undo = true))
        assertEquals(replacementRow, db.workspaceItemDao().getAll().single { it.id == replacementId })
        assertTrue(source in pages())
        select(c, source)
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(replacementId, source, 4, first, 8))
        finish(c, first)
        assertFalse(source in pages())
        assertEquals(replacementRow.copy(pageId = first, cellIndex = 8), db.workspaceItemDao().getAll().single { it.id == replacementId })
    }

    @Test(timeout = 20_000)
    fun decliningFolderUndoRunsDeferredCleanupAndRepairsSelection(): Unit = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("folder-decline-moving")
        val a = app("folder-decline-a")
        val b = app("folder-decline-b")
        val pinId = pin(moving, source, 1)
        val folderId = db.folderDao().insert(FolderEntity(title = "Undo", pageId = source, cellIndex = 4))
        member(a, folderId, 0)
        member(b, folderId, 1)
        assertTrue(repo.setMainPage(source))
        val c = controller(moving, a, b)
        select(c, source)
        val removed = requireNotNull(c.unpinFolderWithUndo(Folder(folderId, "Undo", 4, source)))
        preview(c, first)
        assertTrue(c.moveWorkspacePinToCell(pinId, source, 1, first, 7))
        finish(c, first)
        assertTrue(source in pages())
        select(c, source)
        assertNull(c.finishFolderUnpin(removed, undo = false))
        assertEquals(listOf(first), pages())
        assertEquals(first, repo.savedActivePageId())
        assertEquals(first, repo.mainPageId())
        withTimeout(10_000) { c.state.first { it.pageIds == listOf(first) && it.activePageId == first } }
    }

    @Test(timeout = 20_000)
    fun pendingFolderAndWidgetUndoBothProtectTheirPageAndWidgetBinding(): Unit = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("dual-undo-moving")
        val a = app("dual-undo-a")
        val b = app("dual-undo-b")
        val pinId = pin(moving, source, 1)
        val folderId = db.folderDao().insert(FolderEntity(title = "Undo", pageId = source, cellIndex = 4))
        member(a, folderId, 0)
        member(b, folderId, 1)
        val name = "dual-undo-${UUID.randomUUID()}"
        val hostId = (UUID.randomUUID().hashCode() and 0x3fffffff) + 20_000
        val manager = WidgetHostManager(context, db.widgetDao(), repo, hostId, name)
        val pending = requireNotNull(manager.begin(ComponentName("qa.widget", "qa.widget.Provider"), source, 7, 1, 1, 0))
        try {
            requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.READY))
            assertTrue(manager.complete(pending.token))
            val widget = db.widgetDao().all().single()
            val c = controller(moving, a, b)
            select(c, source)
            assertTrue(manager.remove(widget))
            val removed = requireNotNull(c.unpinFolderWithUndo(Folder(folderId, "Undo", 4, source)))
            preview(c, first)
            assertTrue(c.moveWorkspacePinToCell(pinId, source, 1, first, 8))
            finish(c, first)
            assertTrue(source in pages())
            assertFalse(repo.removeEmptyPage(source))
            manager.reconcile()
            assertTrue(widget.appWidgetId in manager.host().appWidgetIds)
            assertNull(c.finishFolderUnpin(removed, undo = false))
            assertTrue(source in pages())
            assertTrue(manager.finishRemoval(widget, undo = true))
            assertEquals(widget, db.widgetDao().all().single())
            assertTrue(widget.appWidgetId in manager.host().appWidgetIds)
            assertTrue(source in pages())
        } finally {
            manager.cancel(pending.token)
            manager.host().deleteAppWidgetId(pending.appWidgetId)
            context.deleteSharedPreferences(name)
        }
    }

    @Test(timeout = 20_000)
    fun decliningBothPendingUndosReleasesWidgetAndThenRemovesEmptyPage(): Unit = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("dual-decline-moving")
        val a = app("dual-decline-a")
        val b = app("dual-decline-b")
        val pinId = pin(moving, source, 1)
        val folderId = db.folderDao().insert(FolderEntity(title = "Undo", pageId = source, cellIndex = 4))
        member(a, folderId, 0)
        member(b, folderId, 1)
        assertTrue(repo.setMainPage(source))
        val name = "dual-decline-${UUID.randomUUID()}"
        val hostId = (UUID.randomUUID().hashCode() and 0x3fffffff) + 20_000
        val manager = WidgetHostManager(context, db.widgetDao(), repo, hostId, name)
        val pending = requireNotNull(manager.begin(ComponentName("qa.widget", "qa.widget.Provider"), source, 7, 1, 1, 0))
        try {
            requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.READY))
            assertTrue(manager.complete(pending.token))
            val widget = db.widgetDao().all().single()
            val c = controller(moving, a, b)
            select(c, source)
            assertTrue(manager.remove(widget))
            val removed = requireNotNull(c.unpinFolderWithUndo(Folder(folderId, "Undo", 4, source)))
            preview(c, first)
            assertTrue(c.moveWorkspacePinToCell(pinId, source, 1, first, 8))
            finish(c, first)
            assertTrue(source in pages())
            assertFalse(manager.finishRemoval(widget, undo = false))
            assertFalse(widget.appWidgetId in manager.host().appWidgetIds)
            assertTrue(source in pages())
            assertNull(c.finishFolderUnpin(removed, undo = false))
            assertEquals(listOf(first), pages())
            assertEquals(first, repo.mainPageId())
            assertEquals(first, repo.savedActivePageId())
        } finally {
            manager.cancel(pending.token)
            manager.host().deleteAppWidgetId(pending.appWidgetId)
            context.deleteSharedPreferences(name)
        }
    }

    @Test(timeout = 20_000)
    fun pendingWidgetOnRemovedSourceCannotCommitAndReleasesItsId() = runBlocking {
        val first = pages().single()
        val source = requireNotNull(repo.createPage())
        val moving = app("pending-widget")
        val pinId = pin(moving, source, 3)
        val stateName = "edge-pending-${UUID.randomUUID()}"
        val hostId = (UUID.randomUUID().hashCode() and 0x3fffffff) + 20_000
        val manager = WidgetHostManager(context, db.widgetDao(), repo, hostId, stateName)
        val pending = requireNotNull(manager.begin(ComponentName("qa.widget", "qa.widget.Provider"), source, 0, 1, 1, 0))
        try {
            requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.CONFIGURE))
            requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.CONFIGURE, WidgetPlacementPhase.READY))
            val c = controller(moving)
            select(c, source)
            preview(c, first)
            assertTrue(c.moveWorkspacePinToCell(pinId, source, 3, first, 8))
            finish(c, first)
            assertFalse(source in pages())
            assertFalse(manager.complete(pending.token))
            assertNull(manager.pending())
            assertFalse(pending.appWidgetId in manager.host().appWidgetIds)
            assertTrue(db.widgetDao().all().isEmpty())
        } finally {
            manager.host().deleteAppWidgetId(pending.appWidgetId)
            context.deleteSharedPreferences(stateName)
        }
    }
}
