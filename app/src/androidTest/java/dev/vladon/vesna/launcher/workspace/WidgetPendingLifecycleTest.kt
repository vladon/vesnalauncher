package dev.vladon.vesna.launcher.workspace

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.platform.PackageChangeMonitor
import dev.vladon.vesna.launcher.platform.PackageEvent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WidgetPendingLifecycleTest {
    private lateinit var context: Context
    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository
    private lateinit var manager: WidgetHostManager
    private lateinit var stateName: String
    private var hostId: Int = 0
    private val allocated = mutableListOf<Int>()
    private val provider = ComponentName("qa.widget", "qa.widget.Provider")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        stateName = "widget-test-${UUID.randomUUID()}"
        hostId = (UUID.randomUUID().hashCode() and 0x3fffffff) + 20_000
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(),
            context.getSharedPreferences("$stateName-layout", Context.MODE_PRIVATE))
        manager = WidgetHostManager(context, db.widgetDao(), repo, hostId, stateName)
    }

    @After
    fun tearDown() {
        allocated.forEach { manager.host().deleteAppWidgetId(it) }
        db.close()
        context.deleteSharedPreferences(stateName)
        context.deleteSharedPreferences("$stateName-layout")
    }

    @Test
    fun pendingConfigurationSurvivesRecreationAndStaleResultsCannotCancelIt() = runBlocking {
        val first = requireNotNull(manager.begin(provider, 1, 3, 1, 2, 0))
        allocated.add(first.appWidgetId)
        val configuring = requireNotNull(manager.advance(first.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.CONFIGURE))
        val recreated = WidgetHostManager(context, db.widgetDao(), repo, hostId, stateName)
        assertEquals(configuring, recreated.pending())
        recreated.reconcile()
        assertTrue(first.appWidgetId in recreated.host().appWidgetIds)
        assertNull(recreated.begin(provider, 1, 0, 1, 1, 0))
        assertNull(recreated.advance("old-operation", WidgetPlacementPhase.CONFIGURE, WidgetPlacementPhase.READY))
        recreated.cancel("old-operation")
        assertEquals(configuring, recreated.pending())
        recreated.cancel(first.token)
        assertNull(recreated.pending())
        assertFalse(first.appWidgetId in recreated.host().appWidgetIds)
        assertTrue(db.widgetDao().all().isEmpty())
    }

    @Test
    fun unverifiedLegacyRowsNeverAttachOrLoseTheirBindingOnReconcile() = runBlocking {
        val id = manager.host().allocateAppWidgetId()
        allocated.add(id)
        val legacy = WidgetEntity(appWidgetId = id, providerPackage = provider.packageName,
            providerClass = provider.className, pageId = 1, cellIndex = 0, spanX = 1, spanY = 1)
        val rowId = db.widgetDao().insert(legacy)
        val row = legacy.copy(id = rowId)
        assertTrue(manager.isQuarantined(row))
        assertFalse(manager.canAttach(row))
        assertFalse(manager.owns(row.copy(ownerToken = "foreign:token")))
        assertNull(manager.createHostView(row))
        manager.reconcile()
        manager.providerRemoved(provider.packageName, 0)
        assertEquals(row, db.widgetDao().all().single())
        assertTrue(id in manager.host().appWidgetIds)
        assertTrue(manager.protectUnverified(row))
        db.widgetDao().deleteById(rowId)
        manager.reconcile()
        assertTrue(id in manager.host().appWidgetIds)
    }

    @Test
    fun finalCollisionCancelsOnlyTheNewPendingBinding() = runBlocking {
        val oldId = manager.host().allocateAppWidgetId()
        allocated.add(oldId)
        val legacy = WidgetEntity(appWidgetId = oldId, providerPackage = provider.packageName,
            providerClass = provider.className, pageId = 1, cellIndex = 0, spanX = 1, spanY = 1)
        val rowId = db.widgetDao().insert(legacy)
        val pending = requireNotNull(manager.begin(provider, 1, 2, 1, 1, 0))
        allocated.add(pending.appWidgetId)
        requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.CONFIGURE))
        requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.CONFIGURE, WidgetPlacementPhase.READY))
        val pin = LauncherApp(AppKey("qa.pin", "Main"), "Pin", null)
        assertTrue(repo.insertWorkspaceAt(pin, 2, 1))
        assertFalse(manager.complete(pending.token))
        assertNull(manager.pending())
        assertFalse(pending.appWidgetId in manager.host().appWidgetIds)
        assertTrue(oldId in manager.host().appWidgetIds)
        assertEquals(legacy.copy(id = rowId), db.widgetDao().all().single())
    }

    @Test
    fun removingPendingWidgetPagePreventsCompletion() = runBlocking {
        val pageId = requireNotNull(repo.createPage())
        val pending = requireNotNull(manager.begin(provider, pageId, 0, 1, 1, 0))
        allocated.add(pending.appWidgetId)
        requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.CONFIGURE))
        requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.CONFIGURE, WidgetPlacementPhase.READY))
        assertTrue(repo.removeEmptyPage(pageId))
        assertFalse(manager.complete(pending.token))
        assertFalse(pending.appWidgetId in manager.host().appWidgetIds)
        assertTrue(db.widgetDao().all().isEmpty())
    }

    @Test
    fun reconciliationReleasesOrphanedOwnedBindingAfterRemoval() = runBlocking {
        val pending = requireNotNull(manager.begin(provider, 1, 0, 1, 1, 0))
        allocated.add(pending.appWidgetId)
        val rowId = db.widgetDao().insert(pending.row())
        manager.reconcile()
        assertNull(manager.pending())
        assertTrue(pending.appWidgetId in manager.host().appWidgetIds)
        db.widgetDao().deleteById(rowId)
        val recreated = WidgetHostManager(context, db.widgetDao(), repo, hostId, stateName)
        recreated.reconcile()
        assertFalse(pending.appWidgetId in recreated.host().appWidgetIds)
    }

    @Test
    fun changingGridWhileConfiguringRejectsTheOriginalRectangle() = runBlocking {
        val pending = requireNotNull(manager.begin(provider, 1, 4, 1, 1, 0))
        allocated.add(pending.appWidgetId)
        requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.CONFIGURE))
        requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.CONFIGURE, WidgetPlacementPhase.READY))
        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(5, 5)))
        assertFalse(manager.complete(pending.token))
        assertFalse(pending.appWidgetId in manager.host().appWidgetIds)
        assertTrue(db.widgetDao().all().isEmpty())
    }

    @Test
    fun restoredOwnershipCannotAttachAnIntegerFromAnotherInstall() = runBlocking {
        val root = File(context.cacheDir, "widget-install-${UUID.randomUUID()}")
        fun install(name: String): Context = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = File(root, name).apply { mkdirs() }
        }
        try {
            val original = WidgetHostManager(install("old"), db.widgetDao(), repo, hostId, stateName)
            val pending = requireNotNull(original.begin(provider, 1, 0, 1, 1, 0))
            allocated.add(pending.appWidgetId)
            val rowId = db.widgetDao().insert(pending.row())
            val restored = WidgetHostManager(install("new"), db.widgetDao(), repo, hostId, stateName)
            val row = pending.row().copy(id = rowId)
            assertFalse(restored.owns(row))
            assertTrue(restored.isQuarantined(row))
            assertNull(restored.createHostView(row))
            assertNull(restored.pending())
            restored.reconcile()
            assertEquals(row, db.widgetDao().all().single())
            assertTrue(pending.appWidgetId in restored.host().appWidgetIds)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun undoDoesNotRestoreAnOwnedRowAfterItsBindingDisappears() = runBlocking {
        val pending = requireNotNull(manager.begin(provider, 1, 0, 1, 1, 0))
        allocated.add(pending.appWidgetId)
        val rowId = db.widgetDao().insert(pending.row())
        manager.reconcile()
        val row = pending.row().copy(id = rowId)
        assertTrue(manager.remove(row))
        manager.host().deleteAppWidgetId(pending.appWidgetId)
        assertFalse(manager.finishRemoval(row, undo = true))
        assertTrue(db.widgetDao().all().isEmpty())
    }

    @Test
    fun providerReplacementKeepsTheOwnedPlacement() = runBlocking {
        val pending = requireNotNull(manager.begin(provider, 1, 0, 1, 1, 0))
        allocated.add(pending.appWidgetId)
        val rowId = db.widgetDao().insert(pending.row())
        manager.reconcile()
        val monitor = PackageChangeMonitor(context)
        val event = async(start = CoroutineStart.UNDISPATCHED) { monitor.events.first() }
        monitor.callback.onPackagesUnavailable(arrayOf(provider.packageName), android.os.Process.myUserHandle(), true)
        assertEquals(PackageEvent.CatalogueChanged, event.await())
        manager.reconcile()
        assertEquals(pending.row().copy(id = rowId), db.widgetDao().all().single())
        assertTrue(pending.appWidgetId in manager.host().appWidgetIds)
    }

    @Test
    fun confirmedRemovalDeletesOnlyOwnedRowsNotQuarantinedRows() = runBlocking {
        val pending = requireNotNull(manager.begin(provider, 1, 0, 1, 1, 0))
        allocated.add(pending.appWidgetId)
        val row = pending.row()
        val rowId = db.widgetDao().insert(row)
        manager.reconcile()
        assertEquals(row.copy(id = rowId), db.widgetDao().all().single())
        assertTrue(pending.appWidgetId in manager.host().appWidgetIds)
        manager.providerRemoved("qa.other", 0)
        assertEquals(1, db.widgetDao().all().size)
        manager.providerRemoved(provider.packageName, 0)
        assertTrue(db.widgetDao().all().isEmpty())
        assertFalse(pending.appWidgetId in manager.host().appWidgetIds)
    }
}
