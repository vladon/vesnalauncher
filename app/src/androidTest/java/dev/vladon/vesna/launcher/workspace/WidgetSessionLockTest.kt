package dev.vladon.vesna.launcher.workspace

import android.content.ComponentName
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WidgetSessionLockTest {
    private lateinit var context: Context
    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository
    private lateinit var preferences: WorkspacePreferences
    private lateinit var stateName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        stateName = "widget-session-lock-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(stateName, Context.MODE_PRIVATE)
        preferences = WorkspacePreferences(prefs)
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteSharedPreferences(stateName)
        context.deleteSharedPreferences("$stateName-host")
    }

    private fun widget(appWidgetId: Int, cell: Int) = WidgetEntity(
        appWidgetId = appWidgetId, providerPackage = "qa.widget", providerClass = "qa.widget.Provider",
        pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = cell, spanX = 1, spanY = 1,
    )

    @Test
    fun sessionUnlockAllowsWidgetEditsWithoutUnlockingOtherLayoutOperations() = runBlocking {
        preferences.layoutLocked = true
        val existing = widget(41, 0).let { it.copy(id = db.widgetDao().insert(it)) }
        val addition = widget(42, 0)
        assertNull(repo.findWidgetCell(DEFAULT_WORKSPACE_PAGE_ID, 1, 1))
        assertFalse(repo.canReplaceWidget(existing))
        assertFalse(repo.commitWidget(addition))
        assertFalse(repo.moveOrResizeWidget(existing, 1, 1, 1))
        assertFalse(repo.removeWidget(existing))
        assertFalse(repo.restoreWidget(widget(43, 2)))

        repo.widgetSessionUnlocked = true
        assertTrue(preferences.layoutLocked)
        assertEquals(GridResizeResult.LOCKED, repo.resizeGrid(GridCanvas(5, 5)))
        assertEquals(1, repo.findWidgetCell(DEFAULT_WORKSPACE_PAGE_ID, 1, 1))
        assertTrue(repo.canReplaceWidget(existing))
        assertFalse(repo.commitWidget(addition))
        assertTrue(repo.moveOrResizeWidget(existing, 1, 1, 1))
        val moved = existing.copy(cellIndex = 1)
        assertTrue(repo.commitWidget(addition))
        assertTrue(repo.removeWidget(moved))
        assertTrue(repo.restoreWidget(moved))
        val replacement = widget(43, 1)
        assertTrue(repo.commitWidget(replacement, moved))
        val replaced = db.widgetDao().all().single { it.appWidgetId == replacement.appWidgetId }

        repo.widgetSessionUnlocked = false
        assertNull(repo.findWidgetCell(DEFAULT_WORKSPACE_PAGE_ID, 1, 1))
        assertFalse(repo.commitWidget(widget(44, 2)))
        assertFalse(repo.restoreWidget(widget(44, 2)))
        assertFalse(repo.canReplaceWidget(replaced))
        assertFalse(repo.moveOrResizeWidget(replaced, 2, 1, 1))
        assertFalse(repo.removeWidget(replaced))
        assertEquals(2, db.widgetDao().all().size)
        preferences.layoutLocked = false
        assertTrue(repo.removeWidget(replaced))
    }

    @Test
    fun pendingPlacementAndRemovalUndoHonorSessionUnlock() = runBlocking {
        preferences.layoutLocked = true
        repo.widgetSessionUnlocked = true
        val hostId = (UUID.randomUUID().hashCode() and 0x3fffffff) + 20_000
        val manager = WidgetHostManager(context, db.widgetDao(), repo, hostId, "$stateName-host")
        val pending = requireNotNull(manager.begin(ComponentName("qa.widget", "qa.widget.Provider"),
            DEFAULT_WORKSPACE_PAGE_ID, 0, 1, 1, 0))
        try {
            requireNotNull(manager.advance(pending.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.READY))
            assertTrue(manager.complete(pending.token))
            val row = db.widgetDao().all().single()
            assertTrue(manager.remove(row))
            assertTrue(db.widgetDao().all().isEmpty())
            assertTrue(manager.finishRemoval(row, undo = true))
            assertEquals(row, db.widgetDao().all().single())
            assertTrue(preferences.layoutLocked)
            val second = requireNotNull(manager.begin(ComponentName("qa.widget", "qa.widget.Provider"),
                DEFAULT_WORKSPACE_PAGE_ID, 2, 1, 1, 0))
            try {
                requireNotNull(manager.advance(second.token, WidgetPlacementPhase.BIND, WidgetPlacementPhase.READY))
                repo.widgetSessionUnlocked = false
                assertFalse(manager.complete(second.token))
                assertNull(manager.pending())
                assertFalse(second.appWidgetId in manager.host().appWidgetIds)
            } finally {
                manager.cancel(second.token)
            }
        } finally {
            val row = db.widgetDao().all().firstOrNull { it.appWidgetId == pending.appWidgetId }
            if (row != null) {
                db.widgetDao().deleteById(row.id)
                manager.release(row)
            } else {
                manager.cancel(pending.token)
                manager.finishRemoval(pending.row(), undo = false)
            }
        }
    }
}
