package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemDao
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceRepositoryDockCapacityTest {
    private lateinit var db: LauncherDatabase
    private lateinit var dao: WorkspaceItemDao
    private lateinit var repo: WorkspaceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK)
            .allowMainThreadQueries().build()
        dao = db.workspaceItemDao()
        repo = WorkspaceRepository(dao, db, db.folderDao(),
            context.getSharedPreferences("dock-capacity-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    }

    @After fun tearDown() = db.close()
    private fun app(pkg: String) = LauncherApp(AppKey(pkg, "$pkg.Activity"), pkg)
    private suspend fun dockRows() = dao.getAll().filter { it.container == "DOCK" && it.folderId == null }.sortedBy { it.cellIndex }

    @Test fun twoPagesBoundVisibleSlots() = runBlocking {
        repo.setDockGeometry(capacity = 2, pageCount = 2)
        repeat(4) { assertTrue(repo.addToDock(app("app$it"))) }
        assertEquals(listOf(0, 1, 8, 9), dockRows().map { it.cellIndex })
        assertFalse(repo.addToDock(app("overflow")))
    }

    @Test fun shrinkAndExpandKeepsBothPagesPhysicalSlots() = runBlocking {
        repeat(6) { assertTrue(repo.addToDock(app("app$it"))) }
        val before = dockRows()
        assertEquals(listOf(0, 1, 2, 3, 4, 8), before.map { it.cellIndex })
        repo.setDockGeometry(capacity = 4)
        assertEquals(before, dockRows())
        repo.setDockGeometry(capacity = 5)
        assertEquals(before, dockRows())
    }

    @Test fun geometryChangesKeepHiddenPinsAndTheOtherDimension() = runBlocking {
        repo.setDockGeometry(capacity = 3, pageCount = 2)
        repeat(4) { assertTrue(repo.addToDock(app("app$it"))) }
        val before = dockRows()
        assertEquals(listOf(0, 1, 2, 8), before.map { it.cellIndex })

        repo.setDockGeometry(pageCount = 1)
        assertEquals(before, dockRows())
        assertEquals(3, db.workspaceGridDao().get()?.dockCapacity)
        assertEquals(1, db.workspaceGridDao().get()?.dockPageCount)

        repo.setDockGeometry(capacity = 2)
        assertEquals(before, dockRows())
        assertEquals(1, db.workspaceGridDao().get()?.dockPageCount)

        repo.setDockGeometry(capacity = 3, pageCount = 2)
        assertEquals(before, dockRows())
        assertEquals(3, db.workspaceGridDao().get()?.dockCapacity)
        assertEquals(2, db.workspaceGridDao().get()?.dockPageCount)
    }

    @Test fun unavailableAndWorkPinsReserveTheirSlots() = runBlocking {
        val personal = WorkspaceItemEntity(packageName = "unavailable", className = "Main", container = "DOCK", cellIndex = 0, pageId = null)
        val work = WorkspaceItemEntity(packageName = "work", className = "Main", container = "DOCK", cellIndex = 2, userSerial = 10, pageId = null)
        val first = dao.insert(personal)
        val second = dao.insert(work)
        assertTrue(repo.addToDock(app("new")))
        val rows = dao.getAll()
        assertEquals(personal.copy(id = first), rows.single { it.id == first })
        assertEquals(work.copy(id = second), rows.single { it.id == second })
        assertEquals(1, rows.single { it.packageName == "new" }.cellIndex)
    }

    @Test fun fullTargetPageRejectsEvenWhenAnotherPageHasSpace() = runBlocking {
        repo.setDockGeometry(capacity = 3)
        repeat(3) { assertTrue(repo.addToDock(app("app$it"))) }
        val before = dockRows()
        assertFalse(repo.insertIntoDock(app("blocked"), 1))
        assertEquals(before, dockRows())
        assertTrue(repo.insertIntoDock(app("page2"), 8))
        assertEquals(before, dockRows().filter { it.cellIndex < 8 })
    }

    @Test fun staleDockPlacementExpectationRejectsInsert() = runBlocking {
        assertTrue(repo.addToDock(app("original")))
        val before = dockRows()
        val expected = DockPlacementExpectation(1, null, 5, 2)
        repo.setDockGeometry(capacity = 4)
        assertFalse(repo.insertIntoDock(app("stale"), 1, expected))
        assertEquals(before, dockRows())
    }

    @Test fun emptyConfiguredPagesRemainSaved() = runBlocking {
        for (pages in 1..5) {
            repo.setDockGeometry(pageCount = pages)
            assertEquals(pages, db.workspaceGridDao().get()?.dockPageCount)
            assertTrue(dockRows().isEmpty())
        }
    }
}
