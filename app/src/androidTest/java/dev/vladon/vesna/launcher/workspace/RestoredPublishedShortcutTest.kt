package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Process
import android.os.UserManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.FolderSnapshot
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.data.NovaBackupImport
import dev.vladon.vesna.launcher.data.NovaFavoriteRow
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspaceStateEntity
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.AppShortcuts
import dev.vladon.vesna.launcher.platform.FakePinnedShortcutPlatform
import dev.vladon.vesna.launcher.platform.PackageChangeMonitor
import dev.vladon.vesna.launcher.platform.PackageEvent
import dev.vladon.vesna.launcher.platform.ShortcutPublisher
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.ui.FeedCard
import java.io.File
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoredPublishedShortcutTest {
    private val base = ApplicationProvider.getApplicationContext<Context>()
    private val token = UUID.randomUUID().toString()
    private val directory = File(base.cacheDir, "restored-shortcuts-$token").apply { mkdirs() }
    private val preferenceNames = Collections.synchronizedSet(mutableSetOf<String>())
    private val context = object : ContextWrapper(base) {
        override fun getNoBackupFilesDir(): File = directory
        override fun getSharedPreferences(name: String, mode: Int) =
            base.getSharedPreferences("restored-$token-$name".also { preferenceNames.add(it) }, mode)
    }
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val events = MutableSharedFlow<PackageEvent>()
    private val platform = FakePinnedShortcutPlatform()
    private val icon = ColorDrawable(Color.RED)
    private val publisher = ShortcutPublisher("qa.publisher", 0)
    private val parent = LauncherApp(AppKey(publisher.packageName, "qa.publisher.Main"), "Publisher", icon)
    private lateinit var db: LauncherDatabase
    private lateinit var repository: WorkspaceRepository
    private lateinit var targetStore: GestureTargetStore
    private lateinit var launcher: AppLauncher

    private val discovery = object : AppDiscovery {
        @Volatile var apps = emptyList<LauncherApp>()
        @Volatile var unavailable = emptySet<AppKey>()
        @Volatile var selectionLabels: List<LauncherApp>? = null
        @Volatile var selectionDenied = false
        override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
            if (decodeIconsFor != null && decodeIconsFor.isEmpty()) {
                if (selectionDenied) throw SecurityException("Profile became unavailable")
                return selectionLabels ?: apps
            }
            return apps
        }
        override fun isActivityAvailable(key: AppKey): Boolean = key !in unavailable && apps.any { it.key == key }
        override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long): Boolean =
            apps.any { it.key.packageName == packageName && it.key.userSerial == userSerial }
    }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(base, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        targetStore = GestureTargetStore(context.getSharedPreferences("private-targets", Context.MODE_PRIVATE)) { it == 0L }
        repository = WorkspaceRepository(
            db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE),
            targetStore,
            personalProfileSerial = { 0L },
        )
        launcher = AppLauncher(context, platform)
        platform.setProfile(0, true)
    }

    @After fun tearDown() = runBlocking {
        scope.coroutineContext[Job]!!.cancelAndJoin()
        db.close()
        preferenceNames.forEach { base.deleteSharedPreferences(it) }
        directory.deleteRecursively()
        Unit
    }

    private fun action(id: String, serial: Long = 0) = parent.key.copy(userSerial = serial, shortcutId = id)

    private fun novaAction(id: Int, container: Int, cellX: Float, title: String, shortcut: String) = NovaFavoriteRow(
        id, 6, container, 0, cellX, 0f, title,
        "#Intent;component=qa.publisher/.Main;S.shortcut_id=$shortcut;end", -1L,
    )

    private suspend fun startController(): LauncherController {
        val controller = LauncherController(scope, discovery, launcher, repository, testWorkspaceIconCache(context), db.widgetDao(), events)
        withTimeout(10_000) {
            controller.state.first { it.catalogueReady }
            platform.publisherQueries.receive()
            sendAndDrain()
        }
        return controller
    }

    // A rendezvous emission of the barrier starts only after preceding package events have completed.
    private suspend fun sendAndDrain(vararg changes: PackageEvent) {
        for (change in changes) events.emit(change)
        events.emit(PackageEvent.Available(setOf("qa.no.saved.shortcuts"), Long.MAX_VALUE))
    }

    @Test fun novaImportedActionsRenderAndLaunchOnAllSurfaces() = runBlocking {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val folder = NovaFavoriteRow(2, 2, desktop, 0, 2f, 0f, "Tools", "", -1L)
        val snapshot = NovaBackupImport.snapshotFrom(
            mapOf("desktop_grid_cols" to "4", "desktop_grid_rows" to "5"),
            listOf(
                novaAction(1, desktop, 0f, "My workspace", "workspace"),
                folder,
                novaAction(3, 2, 0f, "My folder", "folder"),
                novaAction(4, NovaBackupImport.HOTSEAT_CONTAINER, 0f, "", "dock"),
            ), emptyMap(),
        )
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        platform.setInstalled(publisher, true)
        platform.put(publisher, "workspace", "Published workspace")
        platform.put(publisher, "folder", "Published folder")
        platform.put(publisher, "dock", "Published dock")
        discovery.apps = listOf(parent)
        val controller = startController()
        controller.prepareForLayoutRestore()
        try {
            val firstPage = repository.applyRestore(snapshot)
            controller.onLayoutRestored(firstPage)
        } finally {
            controller.finishLayoutRestore()
        }
        assertTrue(db.workspaceItemDao().getAll().all { it.shortcutLabel == null })
        assertEquals(listOf(publisher to setOf("workspace", "folder", "dock")), platform.pinCalls())
        val folderId = db.folderDao().getAll().single().id
        val state = withTimeout(10_000) {
            controller.state.first {
                it.workspaceCells[0] is CellContent.App && it.dock.pins.size == 1 && it.folderContents[folderId]?.size == 1
            }
        }
        val workspace = (state.workspaceCells.getValue(0) as CellContent.App).app
        val dock = state.dock.pins.single().app
        val member = state.folderContents.getValue(folderId).single().app
        assertEquals("My workspace", workspace.label)
        assertEquals("Published workspace", workspace.publisherLabel)
        assertEquals("Published dock", dock.label)
        assertEquals("My folder", member.label)
        assertEquals("Published folder", member.publisherLabel)
        assertSame(icon, workspace.icon)
        assertEquals(listOf(action("workspace"), action("dock"), action("folder")), listOf(workspace.key, dock.key, member.key))
        assertTrue(controller.launch(workspace))
        assertTrue(controller.launch(dock))
        assertTrue(controller.launch(member))
        assertEquals(listOf(workspace.key, dock.key, member.key), platform.launched())
    }

    @Test fun versionOneSnapshotWithoutPublisherLabelResolvesActualPinnedAction() = runBlocking {
        val json = """{"version":1,"columns":4,"rows":5,"seeded":true,"pages":[0],"dock":[{"package":"qa.publisher","class":"qa.publisher.Main","shortcutId":"old","customLabel":"Old name"}],"folders":[],"pins":[]}"""
        repository.applyRestore(LayoutSnapshot.fromJson(json))
        assertNull(db.workspaceItemDao().getAll().single().shortcutLabel)
        platform.setInstalled(publisher, true)
        platform.put(publisher, "old", "Current name", pinned = true)
        discovery.apps = listOf(parent)
        val controller = startController()
        val dock = withTimeout(10_000) { controller.state.first { it.dock.pins.size == 1 }.dock.pins.single().app }
        assertEquals("Old name", dock.label)
        assertEquals("Current name", dock.publisherLabel)
        assertTrue(controller.launch(dock))
        assertEquals(listOf(action("old")), platform.launched())
    }

    @Test fun roleLossNeverMakesAnUnlabelledImportActionable() {
        val shortcuts = AppShortcuts(context, platform)
        platform.setInstalled(publisher, true)
        platform.put(publisher, "known", "Publisher label", pinned = true)
        platform.put(publisher, "imported", "Actual label", pinned = true)
        platform.host = false
        val work = action("known", 10)
        val parents = mapOf(parent.key to parent, parent.key.copy(userSerial = 10) to parent.copy(key = parent.key.copy(userSerial = 10)))
        val labels = mapOf(action("known") to "Cached", action("imported") to null, work to "Work cached")
        val fallback = shortcuts.resolvePinned(labels, parents)
        assertEquals(setOf(action("known")), fallback.keys)
        assertEquals("Cached", fallback.getValue(action("known")).label)
        assertTrue(shortcuts.launch(action("known")))
        assertFalse(shortcuts.launch(work))
        platform.host = true
        platform.put(publisher, "disabled", "Disabled", pinned = true, enabled = false)
        platform.put(publisher, "unpinned", "Unpinned", pinned = false)
        val other = ShortcutPublisher("other.publisher", 0)
        platform.setInstalled(other, true)
        platform.put(other, "other-only", "Other", pinned = true)
        val resolved = shortcuts.resolvePinned(labels + mapOf(action("disabled") to "Old", action("unpinned") to "Old", action("other-only") to "Old"), parents)
        assertEquals("Actual label", resolved.getValue(action("imported")).label)
        assertFalse(work in resolved)
        assertFalse(action("disabled") in resolved)
        assertFalse(action("unpinned") in resolved)
        assertFalse(action("other-only") in resolved)
    }

    @Test fun quietAndUnavailableWorkActionsNeverBorrowThePersonalAction() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val dao = db.workspaceItemDao()
        val folderId = db.folderDao().insert(FolderEntity(title = "Work", cellIndex = 2))
        dao.insert(WorkspaceItemEntity(packageName = publisher.packageName, className = parent.key.className, container = "WORKSPACE", cellIndex = 0, shortcutId = "same"))
        dao.insert(WorkspaceItemEntity(packageName = publisher.packageName, className = parent.key.className, container = "WORKSPACE", cellIndex = 1, userSerial = 10, shortcutId = "same"))
        dao.insert(WorkspaceItemEntity(packageName = publisher.packageName, className = parent.key.className, container = "DOCK", cellIndex = 0, userSerial = 10, shortcutId = "disabled"))
        dao.insert(WorkspaceItemEntity(packageName = publisher.packageName, className = parent.key.className, container = "WORKSPACE", cellIndex = 0, userSerial = 10, folderId = folderId, shortcutId = "unpublished"))
        dao.insert(WorkspaceItemEntity(packageName = publisher.packageName, className = parent.key.className, container = "WORKSPACE", cellIndex = 4, userSerial = 99, shortcutId = "same"))
        val before = dao.getAll()
        val work = ShortcutPublisher(publisher.packageName, 10)
        platform.setInstalled(publisher, true)
        platform.put(publisher, "same", "Personal action", pinned = true)
        platform.setInstalled(work, true)
        platform.put(work, "same", "Work action")
        platform.put(work, "disabled", "Disabled", enabled = false, pinned = true)
        platform.put(work, "unpublished", "Not published", dynamic = false)
        discovery.apps = listOf(parent, parent.copy(key = parent.key.copy(userSerial = 10), label = "Work publisher"))
        val controller = startController()
        val quiet = withTimeout(10_000) { controller.state.first { (it.workspaceCells[0] as? CellContent.App)?.app?.label == "Personal action" } }
        assertFalse(quiet.workspaceCells.containsKey(1))
        assertFalse(quiet.workspaceCells.containsKey(4))
        assertTrue(quiet.dock.pins.isEmpty())
        assertTrue(quiet.folderContents[folderId].orEmpty().isEmpty())
        assertEquals(before, dao.getAll())

        platform.setProfile(10, true)
        sendAndDrain(PackageEvent.Available(setOf(publisher.packageName), 10))
        val active = withTimeout(10_000) { controller.state.first { (it.workspaceCells[1] as? CellContent.App)?.app?.label == "Work action" } }
        val workAction = (active.workspaceCells.getValue(1) as CellContent.App).app
        assertEquals(action("same", 10), workAction.key)
        assertTrue(active.dock.pins.isEmpty())
        assertTrue(active.folderContents[folderId].orEmpty().isEmpty())
        assertFalse(active.workspaceCells.containsKey(4))
        assertTrue(controller.launch(workAction))
        assertEquals(listOf(action("same", 10)), platform.launched())
        platform.setProfile(10, false)
        assertFalse(controller.launch(workAction))
        sendAndDrain(PackageEvent.ShortcutsChanged(publisher.packageName, 10, emptySet()))
        withTimeout(10_000) { controller.state.first { !it.workspaceCells.containsKey(1) } }
        assertEquals(before, dao.getAll())
    }

    @Test fun folderBindingsPinLaunchAndReleaseOnlyTheirExactProfiles() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 2, pageId = 1))
        repeat(2) { index ->
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = "qa.member$index", className = "qa.member$index.Main",
                container = "WORKSPACE", cellIndex = index, folderId = folderId,
            ))
        }
        val work = ShortcutPublisher(publisher.packageName, 10)
        platform.setProfile(10, true)
        platform.setInstalled(publisher, true)
        platform.setInstalled(work, true)
        platform.put(publisher, "same", "Personal action")
        platform.put(work, "same", "Work action")
        platform.put(publisher, "unmanaged", "Unmanaged", pinned = true)
        discovery.apps = listOf(parent, parent.copy(key = parent.key.copy(userSerial = 10), label = "Work publisher"))
        val controller = startController()
        val original = withTimeout(10_000) { controller.state.first { folderId in it.folders }.folders.getValue(folderId) }
        val personalAction = FolderAction.App(action("same"))
        val workAction = FolderAction.App(action("same", 10))
        val access = FolderRenameAccess().apply { allowed.set(true) }

        assertTrue(controller.editFolder(original, "Tools", true, personalAction, workAction, personalAction, access, 0))
        val saved = withTimeout(10_000) {
            controller.state.first { it.folders[folderId]?.tapAction == personalAction }.folders.getValue(folderId)
        }
        assertEquals(setOf("same"), repository.shortcutIds(publisher.packageName, 0))
        assertEquals(setOf("same"), repository.shortcutIds(publisher.packageName, 10))
        assertEquals(action("same"), requireNotNull(controller.folderActionApp(action("same"))).key)
        assertEquals(action("same", 10), requireNotNull(controller.folderActionApp(action("same", 10))).key)
        assertTrue(controller.launchFolderShortcut(action("same")))
        assertTrue(controller.launchFolderShortcut(action("same", 10)))
        platform.setFolderVisibility(10, false)
        val callsWhileVisible = platform.pinCalls()
        assertFalse(controller.editFolder(saved, "Tools", true, workAction, personalAction, personalAction, access, 0))
        assertEquals(callsWhileVisible, platform.pinCalls())
        assertNull(controller.folderActionApp(action("same", 10)))
        assertTrue(controller.resolveFolderActions(setOf(action("same", 10))).isEmpty())
        assertFalse(controller.launchFolderShortcut(action("same", 10)))
        assertEquals(listOf(action("same"), action("same", 10)), platform.launched())
        platform.setFolderVisibility(10, true)
        platform.host = false
        assertFalse(controller.launchFolderShortcut(action("same")))
        platform.host = true
        platform.setProfile(10, false)
        assertFalse(controller.launchFolderShortcut(action("same", 10)))
        assertEquals(listOf(action("same"), action("same", 10)), platform.launched())
        platform.setProfile(10, true)

        assertTrue(controller.editFolder(saved, "Tools", true, FolderAction.None, FolderAction.None, FolderAction.None, access, 0))
        assertEquals(setOf("unmanaged"), launcher.shortcuts.pinnedIds(publisher))
        assertEquals(emptySet<String>(), launcher.shortcuts.pinnedIds(work))
    }

    @Test fun folderShortcutWithoutActivityIsPinnedAndLaunchedByPublisherIdentity() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 2, pageId = 1))
        platform.setInstalled(publisher, true)
        platform.put(publisher, "no-activity", "Native shortcut")
        discovery.apps = listOf(parent)
        val controller = startController()
        val folder = withTimeout(10_000) { controller.state.first { folderId in it.folders }.folders.getValue(folderId) }
        val key = AppKey(publisher.packageName, "", 0, shortcutId = "no-activity")
        val target = FolderAction.App(key)
        val access = FolderRenameAccess().apply { allowed.set(true) }
        assertTrue(controller.editFolder(folder, "Tools", true, FolderAction.None, FolderAction.None, target, access, 0))
        withTimeout(10_000) { controller.state.first { it.folders[folderId]?.tapAction == target } }
        assertEquals(key, requireNotNull(controller.folderActionApp(key)).key)
        assertTrue(controller.launchFolderShortcut(key))
        assertEquals(listOf(key), platform.launched())
        val token = requireNotNull(db.folderDao().getById(folderId)?.tapAction)
        assertTrue(token.startsWith(GestureTargetStore.TOKEN_PREFIX))
        assertEquals(target, folderActionFromStorage(targetStore.resolve(token), FolderAction.FirstItem))
    }

    @Test fun duplicatePopupPlacementsRestoreAndKeepPlatformPinUntilLastRemoval() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val firstPage = DEFAULT_WORKSPACE_PAGE_ID
        val secondPage = requireNotNull(repository.createPage())
        repository.setDockGeometry(3, 1)
        val dao = db.workspaceItemDao()
        val sourceId = dao.insert(WorkspaceItemEntity(
            packageName = parent.key.packageName, className = parent.key.className,
            container = "WORKSPACE", cellIndex = 0, pageId = firstPage,
        ))
        val targetId = dao.insert(WorkspaceItemEntity(
            packageName = parent.key.packageName, className = parent.key.className,
            container = "WORKSPACE", cellIndex = 2, pageId = firstPage,
        ))
        platform.setInstalled(publisher, true)
        platform.put(publisher, "shared", "Shared action")
        val work = ShortcutPublisher(publisher.packageName, 10)
        platform.setProfile(10, true)
        platform.setInstalled(work, true)
        platform.put(work, "shared", "Work action", pinned = true)
        val workId = dao.insert(WorkspaceItemEntity(
            packageName = parent.key.packageName, className = parent.key.className, userSerial = 10,
            container = "WORKSPACE", cellIndex = 4, pageId = firstPage, shortcutId = "shared",
        ))
        discovery.apps = listOf(parent, parent.copy(key = parent.key.copy(userSerial = 10), label = "Work publisher"))
        val controller = startController()
        val access = FolderRenameAccess { true }.apply { allowed.set(true) }
        val source = ShortcutDragSource(parent.key, sourceId, 0, firstPage, access, access.generation.get())
        val shortcut = LauncherApp(action("shared"), "Shared action", icon)
        val epoch = controller.workspacePageEpoch

        assertTrue(controller.commitWorkspaceGesture(epoch) {
            controller.insertWorkspaceAtPosition(shortcut, firstPage, 1f, 0f, expectedSource = source)
        })
        assertTrue(controller.commitWorkspaceGesture(epoch) {
            controller.insertWorkspaceAtPosition(shortcut, secondPage, 0f, 0f, expectedSource = source)
        })
        assertTrue(controller.commitWorkspaceGesture(epoch) {
            controller.dropShortcutIntoDock(shortcut, source, DockPlacementExpectation(0, null, 3, 1), null)
        })
        assertTrue(controller.commitWorkspaceGesture(epoch) {
            controller.createFolderAtPosition(shortcut, targetId, firstPage, 2, null, null, 2f, 0f, "Tools",
                WorkspaceRepository.SubgridFolderDropSource.Drawer, source)
        })
        assertEquals(4, dao.getAll().count { it.shortcutId == "shared" && it.userSerial == 0L })
        assertEquals(setOf("shared"), launcher.shortcuts.pinnedIds(publisher))

        val snapshot = LayoutSnapshot.fromJson(repository.exportLayout().toJson())
        controller.prepareForLayoutRestore()
        try {
            controller.onLayoutRestored(repository.applyRestore(snapshot))
        } finally {
            controller.finishLayoutRestore()
        }
        val restored = dao.getAll().filter { it.shortcutId == "shared" && it.userSerial == 0L }
        assertEquals(4, restored.size)
        val dockPin = restored.single { it.container == Container.DOCK.name }
        val homePins = restored.filter { it.folderId == null && it.container == Container.WORKSPACE.name }
        assertEquals(2, homePins.size)
        val folderId = requireNotNull(restored.single { it.folderId != null }.folderId)
        val visible = withTimeout(10_000) {
            controller.state.first { state ->
                state.dock.pins.any { it.id == dockPin.id } &&
                    state.folderContents[folderId].orEmpty().any { it.app.key == shortcut.key }
            }
        }
        assertEquals(setOf("shared"), launcher.shortcuts.pinnedIds(publisher))
        controller.removeFromDock(dockPin.id)
        withTimeout(10_000) { repository.savedLayout.first { layout -> layout.items.none { it.id == dockPin.id } } }
        val removed = requireNotNull(controller.unpinFolderWithUndo(visible.folders.getValue(folderId)))
        assertEquals(setOf("shared"), launcher.shortcuts.pinnedIds(publisher))
        assertTrue(controller.launch(shortcut))
        assertEquals(FolderRestoreResult.RESTORED, controller.finishFolderUnpin(removed, undo = true))
        val folder = withTimeout(10_000) {
            controller.state.first { it.folders.containsKey(folderId) }.folders.getValue(folderId)
        }
        assertEquals(setOf("shared"), launcher.shortcuts.pinnedIds(publisher))

        for (pin in homePins) {
            controller.removeFromWorkspace(shortcut, pin.cellIndex, requireNotNull(pin.pageId), pin.id)
        }
        withTimeout(10_000) {
            repository.savedLayout.first { layout -> layout.items.none { item -> homePins.any { it.id == item.id } } }
        }
        val removedAgain = requireNotNull(controller.unpinFolderWithUndo(folder))
        assertEquals(setOf("shared"), launcher.shortcuts.pinnedIds(publisher))
        controller.finishFolderUnpin(removedAgain, undo = false)
        assertEquals(emptySet<String>(), launcher.shortcuts.pinnedIds(publisher))
        assertFalse(controller.launch(shortcut))
        assertTrue(dao.getAll().any { it.id == workId && it.userSerial == 10L && it.shortcutId == "shared" })
        assertEquals(setOf("shared"), launcher.shortcuts.pinnedIds(work))
    }

    @Test fun folderUnpinRetainsShortcutForUndoThenReleasesIt() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 2, pageId = 1))
        repeat(2) { index ->
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = "qa.member$index", className = "qa.member$index.Main",
                container = "WORKSPACE", cellIndex = index, folderId = folderId,
            ))
        }
        platform.setInstalled(publisher, true)
        platform.put(publisher, "folder", "Folder action")
        discovery.apps = listOf(parent)
        val controller = startController()
        val original = withTimeout(10_000) { controller.state.first { folderId in it.folders }.folders.getValue(folderId) }
        val target = FolderAction.App(action("folder"))
        val access = FolderRenameAccess().apply { allowed.set(true) }
        assertTrue(controller.editFolder(original, "Tools", true, FolderAction.None, FolderAction.None, target, access, 0))
        val saved = withTimeout(10_000) {
            controller.state.first { it.folders[folderId]?.tapAction == target }.folders.getValue(folderId)
        }

        val removed = requireNotNull(controller.unpinFolderWithUndo(saved))
        assertEquals(setOf("folder"), launcher.shortcuts.pinnedIds(publisher))
        assertEquals(FolderRestoreResult.RESTORED, controller.finishFolderUnpin(removed, undo = true))
        val restored = withTimeout(10_000) {
            controller.state.first { it.folders[folderId]?.tapAction == target }.folders.getValue(folderId)
        }
        assertTrue(controller.launchFolderShortcut(action("folder")))
        val removedAgain = requireNotNull(controller.unpinFolderWithUndo(restored))
        controller.finishFolderUnpin(removedAgain, undo = false)
        assertEquals(emptySet<String>(), launcher.shortcuts.pinnedIds(publisher))
    }

    @Test fun unavailableRestoredFolderShortcutIsRetriedWhenItsPublisherReturns() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val target = FolderAction.App(action("restored"))
        val protectedTarget = requireNotNull(targetStore.protect(requireNotNull(target.toFolderActionStorage())))
        val folderId = db.folderDao().insert(FolderEntity(
            title = "Restored", cellIndex = 2, pageId = 1, swipeToOpen = true,
            tapAction = protectedTarget,
        ))
        val controller = startController()
        assertEquals(protectedTarget, db.folderDao().getById(folderId)?.tapAction)
        assertFalse(controller.launchFolderShortcut(action("restored")))
        platform.setInstalled(publisher, true)
        platform.put(publisher, "restored", "Restored action")
        discovery.apps = listOf(parent)
        sendAndDrain(PackageEvent.Added(publisher.packageName, 0))
        assertEquals(setOf("restored"), launcher.shortcuts.pinnedIds(publisher))
        assertEquals(protectedTarget, db.folderDao().getById(folderId)?.tapAction)
        assertTrue(controller.launchFolderShortcut(action("restored")))
    }

    @Test fun unresolvedLegacyGestureKeepsOwnedPinsUntilExplicitlyReplaced() = runBlocking {
        platform.setInstalled(publisher, true)
        assertTrue(launcher.shortcuts.preparePinOwnership(publisher, emptySet()))
        platform.put(publisher, "private", "Existing action", pinned = true)
        assertTrue(launcher.shortcuts.retainOwnedPins(publisher, setOf("private")))
        discovery.apps = listOf(parent)
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        assertTrue(raw.edit().putString(WorkspacePreferences.HOME_BUTTON_ACTION,
            "target:personal:{\"kind\":\"shortcut\",\"package\":\"qa.publisher\",\"class\":\"qa.publisher.Main\",\"user\":0,\"id\":\"private\"}").commit())
        val preferences = WorkspacePreferences(context)
        assertTrue(preferences.hasUnresolvedLegacyGestureTargets())
        val controller = startController()
        assertEquals(setOf("private"), launcher.shortcuts.pinnedIds(publisher))
        assertTrue(controller.saveFeedCards(emptyList()))
        assertEquals(setOf("private"), launcher.shortcuts.pinnedIds(publisher))
        val expected = preferences.homeButtonBindingValue()
        assertTrue(controller.saveGestureBinding(null, GestureAction.OPEN_SEARCH, null, expected))
        assertFalse(preferences.hasUnresolvedLegacyGestureTargets())
        assertEquals(emptySet<String>(), launcher.shortcuts.pinnedIds(publisher))
    }

    @Test fun unresolvedPinKeepsOwnedShortcutAfterGlobalGestureIsCleared() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        platform.setInstalled(publisher, true)
        assertTrue(launcher.shortcuts.preparePinOwnership(publisher, emptySet()))
        platform.put(publisher, "private", "Existing action", pinned = true)
        assertTrue(launcher.shortcuts.retainOwnedPins(publisher, setOf("private")))
        discovery.apps = listOf(parent)
        val token = requireNotNull(targetStore.protect("""{"kind":"legacy_quarantined","payload":"private"}"""))
        val pinId = db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = parent.key.packageName, className = parent.key.className, container = "WORKSPACE", cellIndex = 0, swipePackage = token))
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        assertTrue(raw.edit().putString(WorkspacePreferences.HOME_BUTTON_ACTION, """target:personal:{"kind":"shortcut","package":"qa.publisher","class":"qa.publisher.Main","user":0,"id":"private"}""").commit())
        val preferences = WorkspacePreferences(context)
        val controller = startController()
        assertEquals(setOf("private"), launcher.shortcuts.pinnedIds(publisher))
        assertTrue(controller.saveGestureBinding(null, GestureAction.OPEN_SEARCH, null, preferences.homeButtonBindingValue()))
        assertEquals(setOf("private"), launcher.shortcuts.pinnedIds(publisher))
        val state = requireNotNull(controller.unresolvedPinGestures(pinId))
        assertTrue(state.up)
        val access = FolderRenameAccess().apply { allowed.set(true) }
        assertTrue(controller.editWorkspacePin(pinId, 0, 1, parent.key, null, null, false, null, null, null, access, 0, sourceAvailable = { true }, expectedGestures = state, clearUnresolvedUp = true))
        assertEquals(emptySet<String>(), launcher.shortcuts.pinnedIds(publisher))
    }

    @Test fun uncertainFeedSaveKeepsBothShortcutPinsUntilFreshProcessReload() = runBlocking {
        platform.setInstalled(publisher, true)
        platform.put(publisher, "old-feed", "Old feed")
        platform.put(publisher, "new-feed", "New feed")
        discovery.apps = listOf(parent)
        val durable = context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE)
        var failures = 0
        val faultyPreferences = object : SharedPreferences by durable {
            override fun edit(): SharedPreferences.Editor {
                val editor = durable.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                        editor.putString(key, value)
                        return this
                    }
                    override fun remove(key: String?): SharedPreferences.Editor {
                        editor.remove(key)
                        return this
                    }
                    override fun commit(): Boolean {
                        val result = editor.commit()
                        if (failures > 0) {
                            failures--
                            return false
                        }
                        return result
                    }
                }
            }
        }
        val faultContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "feed_cards") faultyPreferences else super.getSharedPreferences(name, mode)
        }
        launcher = AppLauncher(faultContext, platform)
        val controller = startController()
        val oldCards = listOf(FeedCard("Old", listOf(action("old-feed"))))
        val newCards = listOf(FeedCard("New", listOf(action("new-feed"))))
        assertTrue(controller.saveFeedCards(oldCards))
        assertEquals(setOf("old-feed"), launcher.shortcuts.pinnedIds(publisher))
        failures = 2
        assertFalse(controller.saveFeedCards(newCards))
        assertEquals(setOf("old-feed", "new-feed"), launcher.shortcuts.pinnedIds(publisher))
        assertTrue(controller.saveFeedCards(oldCards))
        assertEquals(setOf("old-feed", "new-feed"), launcher.shortcuts.pinnedIds(publisher))

        val freshName = "fresh-feed-${UUID.randomUUID()}"
        val freshPreferences = base.getSharedPreferences(freshName, Context.MODE_PRIVATE)
        val freshScope = CoroutineScope(Job() + Dispatchers.Default)
        try {
            assertTrue(freshPreferences.edit().putString("cards", durable.getString("cards", null)).commit())
            val freshContext = object : ContextWrapper(context) {
                override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                    if (name == "feed_cards") freshPreferences else super.getSharedPreferences(name, mode)
            }
            val freshLauncher = AppLauncher(freshContext, platform)
            LauncherController(freshScope, discovery, freshLauncher, repository, testWorkspaceIconCache(context), db.widgetDao(), kotlinx.coroutines.flow.emptyFlow())
            withTimeout(10_000) {
                while (freshLauncher.shortcuts.pinnedIds(publisher) != setOf("old-feed")) {
                    kotlinx.coroutines.delay(10)
                }
            }
            assertFalse("new-feed" in requireNotNull(freshLauncher.shortcuts.pinnedIds(publisher)))
        } finally {
            freshScope.coroutineContext[Job]!!.cancelAndJoin()
            base.deleteSharedPreferences(freshName)
        }
    }

    @Test fun resettingSettingsKeepsPagesFolderMembersWidgetsAndDockGeometry() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val secondPage = requireNotNull(repository.createPage())
        repository.setDockGeometry(3, 1)
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 2, pageId = secondPage))
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(
            packageName = parent.key.packageName, className = parent.key.className,
            container = "WORKSPACE", cellIndex = 0, folderId = folderId, pageId = secondPage,
        ))
        dao.insert(WorkspaceItemEntity(
            packageName = parent.key.packageName, className = parent.key.className,
            container = "DOCK", cellIndex = 1,
        ))
        assertTrue(repository.commitWidget(dev.vladon.vesna.launcher.data.WidgetEntity(
            appWidgetId = 99, providerPackage = "provider", providerClass = "Widget",
            pageId = secondPage, cellIndex = 19, spanX = 1, spanY = 1,
        )))
        discovery.apps = listOf(parent)
        val controller = startController()
        val pages = db.workspacePageDao().getAll()
        val state = db.workspaceStateDao().get()
        val folders = db.folderDao().getAll()
        val items = dao.getAll()
        val widgets = db.widgetDao().observeAll().first()

        assertTrue(controller.resetSettings())
        assertEquals(pages, db.workspacePageDao().getAll())
        assertEquals(state, db.workspaceStateDao().get())
        assertEquals(folders, db.folderDao().getAll())
        assertEquals(items, dao.getAll())
        assertEquals(widgets, db.widgetDao().observeAll().first())
    }

    @Test fun resettingSettingsReleasesGestureOnlyShortcutsButKeepsFeedAndExternalPins() = runBlocking {
        platform.setInstalled(publisher, true)
        platform.put(publisher, "external", "External", pinned = true, dynamic = false)
        platform.put(publisher, "gesture", "Gesture")
        platform.put(publisher, "shared", "Shared")
        discovery.apps = listOf(parent)
        val controller = startController()
        val preferences = WorkspacePreferences(context)
        assertTrue(controller.saveFeedCards(listOf(FeedCard("Saved", listOf(action("shared"))))))
        assertTrue(controller.saveGestureBinding(null, GestureAction.NONE, action("gesture"), preferences.homeButtonBindingValue()))
        assertTrue(controller.saveGestureBinding(
            GestureId.PINCH_IN, GestureAction.NONE, action("shared"), preferences.gestureBindingValue(GestureId.PINCH_IN),
        ))
        assertEquals(setOf("external", "gesture", "shared"), launcher.shortcuts.pinnedIds(publisher))

        assertTrue(controller.resetSettings())
        assertFalse(preferences.homeButtonBindingValue().isTarget)
        assertEquals(GestureAction.DESKTOP_PREVIEWS, preferences.gestureBinding(GestureId.PINCH_IN))
        assertEquals(setOf("external", "shared"), launcher.shortcuts.pinnedIds(publisher))
    }

    @Test fun gestureShortcutsSharePinsAndReleaseOnlyOwnedUnusedPins() = runBlocking {
        platform.setInstalled(publisher, true)
        platform.put(publisher, "external", "External", pinned = true, dynamic = false)
        platform.put(publisher, "first", "First")
        platform.put(publisher, "second", "Second")
        platform.put(publisher, "feed", "Feed")
        discovery.apps = listOf(parent)
        val controller = startController()
        val preferences = WorkspacePreferences(context)
        val initial = preferences.homeButtonBindingValue()
        assertTrue(controller.saveGestureBinding(null, GestureAction.NONE, action("first"), initial))
        assertEquals(setOf("external", "first"), launcher.shortcuts.pinnedIds(publisher))
        val firstHome = preferences.homeButtonBindingValue()
        val swipe = preferences.gestureBindingValue(GestureId.SWIPE_UP)
        assertTrue(controller.saveGestureBinding(GestureId.SWIPE_UP, GestureAction.NONE, action("first"), swipe))
        assertTrue(controller.saveGestureBinding(null, GestureAction.NONE, action("second"), firstHome))
        assertEquals(setOf("external", "first", "second"), launcher.shortcuts.pinnedIds(publisher))
        assertTrue(controller.saveFeedCards(listOf(FeedCard("Test", listOf(action("feed"))))))
        assertEquals(setOf("external", "first", "second", "feed"), launcher.shortcuts.pinnedIds(publisher))
        assertTrue(controller.saveFeedCards(emptyList()))
        assertEquals(setOf("external", "first", "second"), launcher.shortcuts.pinnedIds(publisher))
        assertFalse(controller.saveGestureBinding(null, GestureAction.NONE, action("first"), firstHome))
        assertEquals(action("second"), preferences.homeButtonBindingValue().target)
        assertFalse(controller.saveGestureBinding(null, GestureAction.NONE, action("external"), preferences.homeButtonBindingValue()))
        assertEquals(action("second"), preferences.homeButtonBindingValue().target)
        assertTrue(controller.saveGestureBinding(
            GestureId.SWIPE_UP, GestureAction.OPEN_DRAWER, null, preferences.gestureBindingValue(GestureId.SWIPE_UP),
        ))
        assertEquals(setOf("external", "second"), launcher.shortcuts.pinnedIds(publisher))
        val current = preferences.homeButtonBindingValue()
        platform.host = false
        assertFalse(controller.saveGestureBinding(null, GestureAction.NONE, action("first"), current))
        assertEquals(current, preferences.homeButtonBindingValue())
        platform.host = true
        val page = repository.jumpPageChoices().first()
        assertTrue(controller.bindGesturePage(null, page, current))
        assertEquals(page, preferences.homeButtonBindingValue().pageTarget)
        assertEquals(setOf("external"), launcher.shortcuts.pinnedIds(publisher))
    }

    @Test fun gestureTargetsKeepTheirProfileAndFailClosedWhenItLocks() = runBlocking {
        val work = ShortcutPublisher(publisher.packageName, 10)
        platform.setProfile(10, true)
        platform.setInstalled(publisher, true)
        platform.setInstalled(work, true)
        platform.put(publisher, "same", "Personal", pinned = true)
        platform.put(work, "same", "Work")
        val workApp = parent.copy(key = parent.key.copy(userSerial = 10))
        discovery.apps = listOf(parent, workApp)
        val controller = startController()
        val preferences = WorkspacePreferences(context)
        assertTrue(controller.saveGestureBinding(
            GestureId.PINCH_IN, GestureAction.NONE, parent.key, preferences.gestureBindingValue(GestureId.PINCH_IN),
        ))
        assertTrue(controller.saveGestureBinding(
            GestureId.PINCH_OUT, GestureAction.NONE, workApp.key, preferences.gestureBindingValue(GestureId.PINCH_OUT),
        ))
        assertEquals(parent.key, preferences.gestureBindingValue(GestureId.PINCH_IN).target)
        assertEquals(workApp.key, preferences.gestureBindingValue(GestureId.PINCH_OUT).target)
        assertEquals(parent.key, controller.gestureTargetApp(parent.key)?.key)
        assertEquals(workApp.key, controller.gestureTargetApp(workApp.key)?.key)
        val workAction = action("same", 10)
        assertTrue(controller.saveGestureBinding(
            GestureId.DOUBLE_TAP, GestureAction.NONE, workAction, preferences.gestureBindingValue(GestureId.DOUBLE_TAP),
        ))
        assertEquals(workAction, preferences.gestureBindingValue(GestureId.DOUBLE_TAP).target)
        assertTrue(controller.launchFolderShortcut(workAction))
        assertEquals(listOf(workAction), platform.launched())
        platform.setFolderVisibility(10, false)
        assertNull(controller.gestureTargetApp(workApp.key))
        assertEquals(parent.key, controller.gestureTargetApp(parent.key)?.key)
        assertFalse(controller.gestureAppAvailable(workApp.key))
        assertFalse(controller.launchFolderShortcut(workAction))
        assertTrue(controller.resolveFolderActions(setOf(workAction)).isEmpty())
        assertEquals(listOf(workAction), platform.launched())
        assertEquals(setOf("same"), launcher.shortcuts.pinnedIds(publisher))
        assertFalse(controller.saveGestureBinding(
            GestureId.SWIPE_UP, GestureAction.NONE, workApp.key, preferences.gestureBindingValue(GestureId.SWIPE_UP),
        ))
        discovery.apps = listOf(workApp)
        assertNull(controller.gestureTargetApp(parent.key))
        platform.setInstalled(work, false)
        assertEquals(workAction, preferences.gestureBindingValue(GestureId.DOUBLE_TAP).target)
        assertFalse(controller.launchFolderShortcut(workAction))
        assertEquals(listOf(workAction), platform.launched())
    }

    @Test fun restoringAnExistingUnmanagedShortcutDoesNotTakeOwnership() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        platform.setInstalled(publisher, true)
        platform.put(publisher, "external", "Existing shortcut", pinned = true)
        discovery.apps = listOf(parent)
        val controller = startController()
        val binding = FolderAction.App(action("external"))
        val snapshot = LayoutSnapshot(
            4, 5, true, listOf(0), emptyList(),
            listOf(FolderSnapshot("Tools", 0, 2, swipeToOpen = true, tapAction = binding)),
            emptyList(),
        )
        controller.prepareForLayoutRestore()
        try {
            controller.onLayoutRestored(repository.applyRestore(snapshot))
        } finally {
            controller.finishLayoutRestore()
        }
        val folder = withTimeout(10_000) {
            controller.state.first { it.folders.values.any { folder -> folder.title == "Tools" } }
                .folders.values.single { it.title == "Tools" }
        }
        val unresolved = requireNotNull(controller.unresolvedFolderGestures(folder.id))
        assertTrue(unresolved.tap)
        val access = FolderRenameAccess().apply { allowed.set(true) }
        assertTrue(controller.editFolder(
            folder, "Tools", true, FolderAction.None, FolderAction.None, FolderAction.None, access, 0,
            expectedGestures = unresolved, clearUnresolvedTap = true,
        ))
        assertEquals(setOf("external"), launcher.shortcuts.pinnedIds(publisher))
    }

    @Test fun unmanagedPinRemainsUnmanagedEvenWhenSelectedAndAcrossManagerRecreation() {
        platform.setInstalled(publisher, true)
        platform.put(publisher, "unmanaged", "Unmanaged", pinned = true, dynamic = false)
        platform.put(publisher, "owned", "Owned")
        val first = AppShortcuts(context, platform)
        assertTrue(first.replacePins(publisher, emptySet()))
        assertTrue(first.replacePins(publisher, setOf("unmanaged"), "unmanaged"))
        assertTrue(first.replacePins(publisher, setOf("unmanaged", "owned"), "owned"))
        val restarted = AppShortcuts(context, platform)
        assertTrue(restarted.replacePins(publisher, emptySet()))
        assertEquals(setOf("unmanaged"), restarted.pinnedIds(publisher))
    }

    @Test fun corruptOwnershipMetadataNeverReplacesExistingPlatformPins() {
        platform.setInstalled(publisher, true)
        platform.put(publisher, "unmanaged", "Unmanaged", pinned = true)
        platform.put(publisher, "candidate", "Candidate")
        File(directory, "owned-shortcut-pins.json").writeText("not-json")
        val shortcuts = AppShortcuts(context, platform)
        assertFalse(shortcuts.replacePins(publisher, setOf("candidate"), "candidate"))
        assertEquals(setOf("unmanaged"), shortcuts.pinnedIds(publisher))
        assertTrue(platform.pinCalls().isEmpty())
    }

    @Test fun preexistingManagedReferenceDoesNotProvePinOwnership() {
        platform.setInstalled(publisher, true)
        platform.put(publisher, "shared", "Shared", pinned = true)
        val shortcuts = AppShortcuts(context, platform)
        assertTrue(shortcuts.replacePins(publisher, setOf("shared")))
        assertTrue(shortcuts.replacePins(publisher, emptySet()))
        assertEquals(setOf("shared"), shortcuts.pinnedIds(publisher))
    }

    @Test fun externallyAcceptedConfiguredPinIsOwnedWithoutTakingAnUnmanagedPin() {
        platform.setInstalled(publisher, true)
        platform.put(publisher, "unmanaged", "Unmanaged", pinned = true)
        val shortcuts = AppShortcuts(context, platform)
        val before = requireNotNull(shortcuts.pinnedIds(publisher))
        assertTrue(shortcuts.preparePinOwnership(publisher, before))
        platform.put(publisher, "configured", "Configured", pinned = true)
        assertTrue(shortcuts.retainOwnedPins(publisher, setOf("configured")))
        assertTrue(shortcuts.replacePins(publisher, emptySet()))
        assertEquals(setOf("unmanaged"), shortcuts.pinnedIds(publisher))
    }

    @Test fun folderSelectionUsesFreshPublisherLabelsRatherThanTheRenderedCatalogue() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val folderId = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 2, pageId = 1))
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
        for ((rank, app) in listOf(alpha, zulu).withIndex()) {
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = app.key.packageName, className = app.key.className,
                container = "WORKSPACE", cellIndex = rank, folderId = folderId,
            ))
        }
        discovery.apps = listOf(alpha, zulu, bravo)
        val controller = startController()
        val folder = withTimeout(10_000) {
            controller.state.first { it.folderContents[folderId]?.map { pin -> pin.app.key } == listOf(alpha.key, zulu.key) }
                .folders.getValue(folderId)
        }
        val access = FolderRenameAccess().apply { allowed.set(true) }
        val snapshot = requireNotNull(controller.folderSelectionSnapshot(folder, access, 0))
        discovery.selectionLabels = listOf(alpha.copy(label = "Zulu Two"), zulu, bravo)

        controller.saveFolderSelection(snapshot, emptySet(), listOf(bravo.key), access, 0)
        withTimeout(10_000) {
            controller.state.first { it.folderContents[folderId]?.any { pin -> pin.app.key == bravo.key } == true }
        }

        assertEquals(listOf(alpha, zulu, bravo).map { it.key.packageName },
            db.workspaceItemDao().folderMembersInOrder(folderId).map { it.packageName })
    }

    @Test fun folderSelectionDoesNotUseCachedLabelsFromAnUnavailableWorkProfile() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val folderId = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 2, pageId = 1))
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        val work = LauncherApp(AppKey("qa.work", "Main", 12), "Cached work label")
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
        for ((rank, app) in listOf(alpha, work, zulu).withIndex()) {
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = app.key.packageName, className = app.key.className, userSerial = app.key.userSerial,
                container = "WORKSPACE", cellIndex = rank * 3, folderId = folderId,
                customLabel = if (app == work) "Private work name" else null,
                restoredPending = app == work,
            ))
        }
        discovery.apps = listOf(alpha, zulu, bravo)
        discovery.unavailable = setOf(work.key)
        val controller = startController()
        val folder = withTimeout(10_000) {
            controller.state.first {
                it.folderContents[folderId]?.map { pin -> pin.app.key } == listOf(alpha.key, zulu.key)
            }.folders.getValue(folderId)
        }
        val access = FolderRenameAccess().apply { allowed.set(true) }
        val snapshot = requireNotNull(controller.folderSelectionSnapshot(folder, access, 0))
        assertEquals(listOf(alpha.key, work.key, zulu.key), snapshot.members.map { it.key })
        val before = db.workspaceItemDao().folderMembersInOrder(folderId)
        assertTrue(before.single { it.userSerial == work.key.userSerial }.restoredPending)
        discovery.selectionLabels = listOf(alpha, work, zulu, bravo)

        controller.saveFolderSelection(snapshot, emptySet(), listOf(bravo.key), access, 0)
        val rendered = withTimeout(10_000) {
            controller.state.first {
                it.folderContents[folderId]?.map { pin -> pin.app.key } == listOf(alpha.key, zulu.key, bravo.key)
            }
        }
        assertFalse(rendered.folderContents.getValue(folderId).any {
            it.app.key == work.key || it.app.label == work.label || it.app.label == "Private work name"
        })

        val after = db.workspaceItemDao().folderMembersInOrder(folderId)
        assertEquals(before, after.dropLast(1))
        assertEquals(bravo.key.packageName, after.last().packageName)
    }

    @Test fun folderSelectionAppendsIfProfileLookupLosesAccess() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val folderId = db.folderDao().insert(FolderEntity(title = "Apps", cellIndex = 2, pageId = 1))
        val alpha = LauncherApp(AppKey("qa.alpha", "Main"), "Alpha")
        val zulu = LauncherApp(AppKey("qa.zulu", "Main"), "Zulu")
        val bravo = LauncherApp(AppKey("qa.bravo", "Main"), "Bravo")
        for ((rank, app) in listOf(alpha, zulu).withIndex()) {
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = app.key.packageName, className = app.key.className,
                container = "WORKSPACE", cellIndex = rank * 4, folderId = folderId,
            ))
        }
        discovery.apps = listOf(alpha, zulu, bravo)
        val controller = startController()
        val folder = withTimeout(10_000) {
            controller.state.first { it.folderContents[folderId]?.size == 2 }.folders.getValue(folderId)
        }
        val access = FolderRenameAccess().apply { allowed.set(true) }
        val snapshot = requireNotNull(controller.folderSelectionSnapshot(folder, access, 0))
        val before = db.workspaceItemDao().folderMembersInOrder(folderId)
        discovery.selectionDenied = true

        controller.saveFolderSelection(snapshot, emptySet(), listOf(bravo.key), access, 0)
        withTimeout(10_000) {
            controller.state.first { it.folderContents[folderId]?.any { pin -> pin.app.key == bravo.key } == true }
        }

        val after = db.workspaceItemDao().folderMembersInOrder(folderId)
        assertEquals(before, after.dropLast(1))
        assertEquals(bravo.key.packageName, after.last().packageName)
    }

    @Test fun unavailableFolderShortcutSelectionDoesNotChangeTheFolder() = runBlocking {
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        val folderId = db.folderDao().insert(FolderEntity(title = "Tools", cellIndex = 2, pageId = 1))
        platform.setInstalled(publisher, true)
        platform.put(publisher, "disabled", "Disabled", enabled = false)
        platform.put(publisher, "enabled", "Enabled")
        discovery.apps = listOf(parent)
        val controller = startController()
        val folder = withTimeout(10_000) { controller.state.first { folderId in it.folders }.folders.getValue(folderId) }
        val access = FolderRenameAccess().apply { allowed.set(true) }
        val enabled = FolderAction.App(action("enabled"))
        assertFalse(controller.editFolder(folder.copy(title = "stale"), "Tools", true, FolderAction.None, FolderAction.None, enabled, access, 0))
        access.allowed.set(false)
        assertFalse(controller.editFolder(folder, "Tools", true, FolderAction.None, FolderAction.None, enabled, access, 0))
        access.allowed.set(true)
        assertTrue(platform.pinCalls().isEmpty())
        val target = FolderAction.App(action("disabled"))
        assertFalse(controller.editFolder(folder, "Tools", true, FolderAction.None, FolderAction.None, target, access, 0))
        assertEquals(FolderAction.FirstItem, folderActionFromStorage(db.folderDao().getById(folderId)?.tapAction, FolderAction.FirstItem))
        platform.host = false
        assertFalse(controller.editFolder(folder, "Tools", true, FolderAction.None, FolderAction.None, target, access, 0))
        assertTrue(platform.launched().isEmpty())
    }

    @Test fun delayedPublicationCallbacksReconcileSavedProfilesWithoutRepinLoops() = runBlocking {
        val serial = base.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val workSerial = serial + 10_000
        val personal = ShortcutPublisher(publisher.packageName, serial)
        val work = ShortcutPublisher(publisher.packageName, workSerial)
        val other = ShortcutPublisher("qa.other", serial)
        val personalParent = parent.copy(key = parent.key.copy(userSerial = serial))
        val workParent = parent.copy(key = parent.key.copy(userSerial = workSerial))
        val otherParent = LauncherApp(AppKey(other.packageName, "qa.other.Main", serial), "Other", icon)
        val monitor = PackageChangeMonitor(context)
        val incoming = Channel<PackageEvent>(Channel.UNLIMITED)
        val processed = Channel<PackageEvent>(Channel.UNLIMITED)
        val pinTrace = ConcurrentLinkedQueue<Pair<ShortcutPublisher, Set<String>>>()
        val feedbackId = AtomicReference<String?>(null)
        val forwarded = AtomicReference<PackageEvent?>(null)
        val handled = AtomicReference<PackageEvent?>(null)
        var observedController: LauncherController? = null
        platform.onPin = { target, ids ->
            pinTrace.add(target to ids)
            if (target == personal && feedbackId.get()?.let { it in ids } == true) {
                monitor.callback.onShortcutsChanged(target.packageName, mutableListOf(), Process.myUserHandle())
            }
        }
        val monitorJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            monitor.events.collect {
                forwarded.set(it)
                incoming.send(it)
            }
        }
        val packageEvents = flow {
            for (event in incoming) {
                emit(event)
                handled.set(event)
                processed.send(event)
            }
        }
        fun diagnostics(): String {
            val state = observedController?.state?.value
            return "scopeActive=${scope.coroutineContext[Job]?.isActive}, monitorActive=${monitorJob.isActive}, " +
                "forwarded=${forwarded.get()}, handled=${handled.get()}, pins=${pinTrace.toList()}, " +
                "catalogueReady=${state?.catalogueReady}, page=${state?.activePageId}, pages=${state?.pageIds}, " +
                "grid=${state?.grid}, cells=${state?.workspaceCells?.keys}, dock=${state?.dock?.pins?.map { it.app.key }}, " +
                "folders=${state?.folderContents?.mapValues { entry -> entry.value.map { it.app.key } }}"
        }
        suspend fun <T : Any> await(stage: String, block: suspend () -> T): T =
            withTimeoutOrNull(10_000) { block() }
                ?: throw AssertionError("Timed out waiting for $stage; ${diagnostics()}")
        suspend fun awaitEvent(stage: String, expected: PackageEvent) {
            val actual = await(stage) { processed.receive() }
            if (actual != expected) throw AssertionError("$stage: expected $expected, got $actual; ${diagnostics()}")
        }
        suspend fun callback(stage: String, packageName: String) {
            monitor.callback.onShortcutsChanged(packageName, mutableListOf(), Process.myUserHandle())
            awaitEvent(stage, PackageEvent.ShortcutsChanged(packageName, serial, emptySet()))
        }
        suspend fun send(stage: String, event: PackageEvent) {
            incoming.send(event)
            awaitEvent(stage, event)
        }

        platform.setProfile(serial, true)
        platform.setProfile(workSerial, true)
        for (target in listOf(personal, work, other)) {
            platform.setInstalled(target, true)
            platform.put(target, "unmanaged", "Existing", pinned = true, dynamic = false)
        }
        db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
        discovery.apps = listOf(personalParent, workParent, otherParent)
        val controller = LauncherController(scope, discovery, launcher, repository, testWorkspaceIconCache(context), db.widgetDao(), packageEvents)
        observedController = controller
        await("initial catalogue") { controller.state.first { it.catalogueReady } }
        await("startup pinned-publisher query") { platform.publisherQueries.receive() }
        send("startup refresh barrier", PackageEvent.Available(setOf("qa.no.saved.shortcuts"), Long.MAX_VALUE))
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val snapshot = NovaBackupImport.snapshotFrom(
            mapOf("desktop_grid_cols" to "5", "desktop_grid_rows" to "5"),
            listOf(
                novaAction(1, desktop, 0f, "My workspace", "workspace"),
                NovaFavoriteRow(2, 2, desktop, 0, 2f, 0f, "Tools", "", -1L),
                novaAction(3, 2, 0f, "My folder", "folder"),
                novaAction(4, NovaBackupImport.HOTSEAT_CONTAINER, 0f, "", "dock"),
                novaAction(5, desktop, 1f, "Disabled", "disabled"),
                novaAction(6, desktop, 4f, "Unpublished", "unpublished"),
            ), emptyMap(),
        )
        controller.prepareForLayoutRestore()
        val firstPage: Long
        try {
            firstPage = repository.applyRestore(snapshot)
            if (serial != 0L) {
                for (item in db.workspaceItemDao().getAll()) {
                    db.workspaceItemDao().deleteById(item.id)
                    db.workspaceItemDao().insert(item.copy(userSerial = serial))
                }
            }
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = work.packageName, className = parent.key.className, userSerial = workSerial,
                container = "WORKSPACE", cellIndex = 5, pageId = firstPage, shortcutId = "workspace",
            ))
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = other.packageName, className = otherParent.key.className, userSerial = serial,
                container = "WORKSPACE", cellIndex = 3, pageId = firstPage, shortcutId = "other",
            ))
            controller.onLayoutRestored(firstPage)
        } finally {
            controller.finishLayoutRestore()
        }
        assertTrue(platform.pinCalls().isEmpty())
        platform.put(personal, "workspace", "Published workspace")
        platform.put(personal, "folder", "Published folder")
        platform.put(personal, "dock", "Published dock")
        platform.put(personal, "disabled", "Disabled", enabled = false)
        platform.put(personal, "unpublished", "Unpublished", dynamic = false)
        platform.put(work, "workspace", "Work action")
        platform.put(other, "other", "Other action")

        callback("other publisher callback", other.packageName)
        assertEquals(listOf(other to setOf("other", "unmanaged")), platform.pinCalls())
        platform.setProfile(workSerial, false)
        val workEvent = PackageEvent.ShortcutsChanged(work.packageName, workSerial, emptySet())
        send("locked work callback", workEvent)
        assertEquals("locked work callback; ${diagnostics()}", 1, platform.pinCalls().size)
        platform.host = false
        callback("permission-lost personal callback", personal.packageName)
        assertEquals("permission-lost personal callback; ${diagnostics()}", 1, platform.pinCalls().size)
        platform.host = true
        platform.setProfile(workSerial, true)
        send("unlocked work callback", workEvent)
        assertEquals(work to setOf("workspace", "unmanaged"), platform.pinCalls().last())

        feedbackId.set("workspace")
        callback("published personal callback", personal.packageName)
        val personalEvent = PackageEvent.ShortcutsChanged(personal.packageName, serial, emptySet())
        assertEquals("published callback must pin before emitting feedback; ${diagnostics()}", 3, platform.pinCalls().size)
        awaitEvent("successful pin feedback", personalEvent)
        assertEquals(3, platform.pinCalls().size)
        assertEquals(personal to setOf("workspace", "folder", "dock", "unmanaged"), platform.pinCalls().last())
        val folderId = db.folderDao().getAll().single().id
        val state = await("restored workspace, dock and folder") {
            controller.state.first {
                it.workspaceCells[0] is CellContent.App && it.dock.pins.size == 1 && it.folderContents[folderId]?.size == 1
            }
        }
        val workspace = (state.workspaceCells.getValue(0) as CellContent.App).app
        val dock = state.dock.pins.single().app
        val member = state.folderContents.getValue(folderId).single().app
        assertEquals("My workspace", workspace.label)
        assertEquals("Published workspace", workspace.publisherLabel)
        assertEquals("Published dock", dock.label)
        assertEquals("My folder", member.label)
        assertEquals("Published folder", member.publisherLabel)
        assertSame(icon, workspace.icon)
        assertEquals(listOf(action("workspace", serial), action("dock", serial), action("folder", serial)), listOf(workspace.key, dock.key, member.key))
        assertTrue(controller.launch(workspace))
        assertTrue(controller.launch(dock))
        assertTrue(controller.launch(member))
        assertFalse(state.workspaceCells.containsKey(1))
        assertFalse(state.workspaceCells.containsKey(4))

        val lateId = db.workspaceItemDao().insert(WorkspaceItemEntity(
            packageName = personal.packageName, className = personalParent.key.className, userSerial = serial,
            container = "WORKSPACE", cellIndex = 6, pageId = firstPage, shortcutId = "late", restoredPending = true,
        ))
        platform.put(personal, "late", "Late action")
        platform.ignorePinUpdates = true
        feedbackId.set("late")
        callback("failed late callback", personal.packageName)
        assertEquals("failed pin must attempt and roll back before feedback; ${diagnostics()}", 5, platform.pinCalls().size)
        awaitEvent("failed pin feedback", personalEvent)
        assertEquals(5, platform.pinCalls().size)
        assertEquals(setOf("workspace", "folder", "dock", "unmanaged"), launcher.shortcuts.pinnedIds(personal))

        platform.ignorePinUpdates = false
        send("changed publication callback", PackageEvent.ShortcutsChanged(personal.packageName, serial, setOf("late")))
        assertEquals("changed publication must pin before feedback; ${diagnostics()}", 6, platform.pinCalls().size)
        awaitEvent("recovered pin feedback", personalEvent)
        assertEquals(6, platform.pinCalls().size)
        val recovered = await("late shortcut on workspace") {
            controller.state.first { (it.workspaceCells[6] as? CellContent.App)?.app?.key == action("late", serial) }
        }
        assertEquals("Late action", (recovered.workspaceCells.getValue(6) as CellContent.App).app.label)
        assertTrue("unmanaged" in requireNotNull(launcher.shortcuts.pinnedIds(personal)))
        assertEquals(setOf("workspace", "unmanaged"), launcher.shortcuts.pinnedIds(work))
        assertEquals(setOf("other", "unmanaged"), launcher.shortcuts.pinnedIds(other))
        assertTrue(db.workspaceItemDao().getAll().any { it.shortcutId == "disabled" })
        assertTrue(db.workspaceItemDao().getAll().any { it.shortcutId == "unpublished" })

        db.workspaceItemDao().deleteById(lateId)
        callback("stale removed-item callback", personal.packageName)
        assertFalse("late" in requireNotNull(launcher.shortcuts.pinnedIds(personal)))
        assertTrue("unmanaged" in requireNotNull(launcher.shortcuts.pinnedIds(personal)))
    }

    @Test fun installationRetriesOnlyItsPublisherAndRetainsUndoFeedAndUnmanagedPins() = runBlocking {
        val desktop = NovaBackupImport.DESKTOP_CONTAINER
        val snapshot = NovaBackupImport.snapshotFrom(
            mapOf("desktop_grid_cols" to "4", "desktop_grid_rows" to "5"),
            listOf(
                novaAction(1, desktop, 0f, "Main action", "main"),
                novaAction(3, desktop, 1f, "Missing action", "missing"),
                NovaFavoriteRow(4, 2, desktop, 0, 2f, 0f, "Undo", "", -1L),
                novaAction(5, 4, 0f, "Undo action", "undo"),
                novaAction(6, desktop, 3f, "Disabled action", "disabled"),
            ), emptyMap(),
        )
        repository.applyRestore(snapshot)
        launcher.feedCards.save(listOf(FeedCard("Test", listOf(action("feed")))))
        assertTrue(launcher.shortcuts.retainUnmanagedPins(publisher, setOf("unmanaged")))
        val controller = startController()
        val initial = withTimeout(10_000) { controller.state.first { it.folders.isNotEmpty() } }
        assertTrue(initial.workspaceCells[0] == null)
        val removed = requireNotNull(controller.unpinFolderWithUndo(initial.folders.values.single()))
        assertTrue(platform.pinCalls().isEmpty())

        val work = ShortcutPublisher(publisher.packageName, 10)
        platform.setProfile(10, true)
        platform.setInstalled(work, true)
        platform.put(work, "main", "Wrong profile")
        platform.setInstalled(publisher, true)
        platform.put(publisher, "main", "Live main")
        platform.put(publisher, "missing", "Unpublished", dynamic = false)
        platform.put(publisher, "disabled", "Disabled", enabled = false)
        platform.put(publisher, "undo", "Undo", pinned = true, dynamic = false)
        platform.put(publisher, "feed", "Feed", pinned = true, dynamic = false)
        platform.put(publisher, "unmanaged", "Unmanaged", pinned = true, dynamic = false)
        discovery.apps = listOf(parent)
        sendAndDrain(PackageEvent.Available(setOf("qa.other"), 0), PackageEvent.Available(setOf(publisher.packageName), 10))
        assertTrue(platform.pinCalls().isEmpty())
        sendAndDrain(PackageEvent.Added(publisher.packageName, 0))
        assertEquals(listOf(publisher to setOf("main", "undo", "feed", "unmanaged")), platform.pinCalls())
        val visible = withTimeout(10_000) { controller.state.first { (it.workspaceCells[0] as? CellContent.App)?.app?.key == action("main") } }
        assertEquals("Main action", (visible.workspaceCells.getValue(0) as CellContent.App).app.label)
        assertFalse(visible.workspaceCells.containsKey(1))
        assertFalse(visible.workspaceCells.containsKey(3))
        assertEquals(setOf("main", "missing", "disabled"), db.workspaceItemDao().getAll().mapNotNull { it.shortcutId }.toSet())
        assertNotNull(controller.finishFolderUnpin(removed, undo = true))
        val restored = withTimeout(10_000) { controller.state.first { state -> state.folderContents.values.any { members -> members.any { it.app.key == action("undo") } } } }
        assertEquals("Undo action", restored.folderContents.values.flatten().single { it.app.key == action("undo") }.app.label)
        sendAndDrain(PackageEvent.ShortcutsChanged(publisher.packageName, 0, emptySet()), PackageEvent.Available(setOf(publisher.packageName), 0))
        assertEquals(1, platform.pinCalls().size)
        assertTrue(db.workspaceItemDao().getAll().any { it.shortcutId == "missing" })
        assertTrue(db.workspaceItemDao().getAll().any { it.shortcutId == "disabled" })
    }
}
