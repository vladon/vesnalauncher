package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WidgetWorkspaceTest {
    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(),
            context.getSharedPreferences("widget-workspace-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    }

    @After
    fun tearDown() = db.close()

    private fun widget(page: Long, cell: Int = 0) = WidgetEntity(
        appWidgetId = 41, providerPackage = "qa.provider", providerClass = "qa.Widget",
        pageId = page, cellIndex = cell, spanX = 2, spanY = 2,
    )

    @Test
    fun widgetCellsBlockPinsAndPageRemovalAndAllowOverlappingItsOwnOldCells() = runBlocking {
        val page = requireNotNull(repo.createPage())
        val row = widget(page)
        val id = db.widgetDao().insert(row)
        val saved = row.copy(id = id)
        val app = LauncherApp(AppKey("qa.pin", "Main"), "Pin", null)
        assertFalse(repo.removeEmptyPage(page))
        assertFalse(repo.insertWorkspaceAt(app, 5, page))
        assertTrue(repo.insertWorkspaceAt(app, 2, page))
        assertFalse(repo.moveOrResizeWidget(saved, 1, 2, 2))
        assertTrue(repo.moveOrResizeWidget(saved, 4, 2, 2))
        assertEquals(4, db.widgetDao().all().single().cellIndex)
        assertFalse(repo.insertWorkspaceAt(app, 9, page))
    }

    @Test
    fun confirmedRemovalUsesOwnerRatherThanStalePlacement() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val id = db.widgetDao().insert(widget(page).copy(ownerToken = "owned"))
        val original = db.widgetDao().all().single()

        assertTrue(repo.moveOrResizeWidget(original, 1, 2, 2))
        assertTrue(repo.removeConfirmedWidget(original))
        assertTrue(db.widgetDao().all().isEmpty())

        val replacement = original.copy(id = id, ownerToken = UUID.randomUUID().toString())
        db.widgetDao().insert(replacement)
        assertFalse(repo.removeConfirmedWidget(original))
        assertEquals(replacement, db.widgetDao().all().single())
    }

    @Test
    fun finalPlacementRechecksCellsAndGridResizeKeepsWidgetRectangle() = runBlocking {
        val page = DEFAULT_WORKSPACE_PAGE_ID
        val app = LauncherApp(AppKey("qa.pin", "Main"), "Pin", null)
        val cell = requireNotNull(repo.findWidgetCell(page, 2, 2))
        assertTrue(repo.insertWorkspaceAt(app, cell, page))
        assertFalse(repo.commitWidget(widget(page, cell)))
        assertTrue(db.widgetDao().all().isEmpty())
        val placed = widget(page, 5)
        val id = db.widgetDao().insert(placed)
        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(5, 5)))
        assertEquals(6, db.widgetDao().all().single().cellIndex)
        val before = db.widgetDao().all().single()
        assertEquals(GridResizeResult.TOO_MANY_ITEMS, repo.resizeGrid(GridCanvas(2, 2)))
        assertEquals(before, db.widgetDao().all().single())
        assertEquals(id, before.id)
    }
}
