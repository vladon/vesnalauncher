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
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.toDomain
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.ui.launcherActionPin
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CatalogPlacementTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefsName = "catalog-placement-${UUID.randomUUID()}"
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val page = DEFAULT_WORKSPACE_PAGE_ID
    private val access = FolderRenameAccess { true }.apply { allowed.set(true) }
    private val selection = listOf(AppKey("qa.z", "Main"), AppKey("qa.a", "Main"), AppKey("qa.z", "Main", 12))
    private var personalSerial = 0L
    private lateinit var db: LauncherDatabase
    private lateinit var repo: WorkspaceRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs) { personalSerial }
    }

    @After fun tearDown() {
        db.close()
        context.deleteSharedPreferences(prefsName)
    }

    private suspend fun token(anchor: Int = 0) = requireNotNull(repo.catalogPlacementToken(page, anchor, access, 0))

    private suspend fun place(
        expected: SubgridLayoutToken,
        keys: List<AppKey> = selection,
        anchor: Int = 0,
        asFolder: Boolean = false,
        jumpTarget: PageTarget? = null,
        available: (AppKey) -> Boolean = { true },
    ) = repo.placeCatalogSelection(keys, asFolder, anchor, expected, access, 0, available, jumpTarget)

    private suspend fun addWidget(cell: Int) {
        assertTrue(repo.commitWidget(WidgetEntity(
            appWidgetId = 1, providerPackage = "qa.widget", providerClass = "Widget",
            pageId = page, cellIndex = cell, spanX = 2, spanY = 1,
        )))
    }

    @Test fun separatePinsWrapOnceSkippingFractionalPinsWidgetsFoldersAndHiddenResidents() = runBlocking {
        val dao = db.workspaceItemDao()
        assertTrue(repo.insertWorkspaceAtPosition(LauncherApp(AppKey("qa.pin", "Main"), "Pin"), page, 0.5f, 0f))
        addWidget(2)
        db.folderDao().insert(FolderEntity(title = "Existing", cellIndex = 4))
        dao.insert(WorkspaceItemEntity(packageName = "qa.hidden", className = "Main", userSerial = 10,
            container = Container.WORKSPACE.name, cellIndex = 19))
        val before = dao.getAll()
        val folders = db.folderDao().getAll()
        val widgets = db.widgetDao().all()

        assertTrue(place(token(18), anchor = 18))

        val after = dao.getAll()
        assertTrue(after.containsAll(before))
        assertEquals(before.size + selection.size, after.size)
        assertEquals(selection, listOf(18, 5, 6).map { cell -> after.single { it.cellIndex == cell }.toDomain().key })
        assertEquals(folders, db.folderDao().getAll())
        assertEquals(widgets, db.widgetDao().all())
    }

    @Test fun insufficientSpaceRejectsWholeBatchButFolderKeepsAllRanksEvenForOneMember() = runBlocking {
        assertEquals(GridResizeResult.APPLIED, repo.resizeGrid(GridCanvas(2, 2)))
        addWidget(0)
        val expected = token(3)
        assertFalse(place(expected, anchor = 3))
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
        assertTrue(db.folderDao().getAll().isEmpty())

        assertTrue(place(expected, anchor = 3, asFolder = true))
        assertTrue(place(token(2), selection.take(1), anchor = 2, asFolder = true))
        val folders = db.folderDao().getAll().associateBy { it.cellIndex }
        assertEquals(setOf(2, 3), folders.keys)
        for ((cell, folder) in folders) {
            assertEquals("", folder.title)
            assertEquals(page, folder.pageId)
            val members = db.workspaceItemDao().folderMembersInOrder(folder.id)
            assertEquals(if (cell == 3) selection else selection.take(1), members.map { it.toDomain().key })
            assertEquals(members.indices.toList(), members.map { it.cellIndex })
            assertTrue(members.all { it.pageId == null })
        }
    }

    @Test fun staleHiddenAndWidgetOccupancyAndOccupiedAnchorsNeverDisplaceResidents() = runBlocking {
        val empty = token()
        val dao = db.workspaceItemDao()
        dao.insert(WorkspaceItemEntity(packageName = "qa.hidden", className = "Main", userSerial = 12,
            container = Container.WORKSPACE.name, cellIndex = 4))
        val residents = dao.getAll()
        assertFalse(place(empty))
        val beforeWidget = token()
        addWidget(8)
        assertFalse(place(beforeWidget, asFolder = true))
        val current = token()
        for (anchor in listOf(-1, 4, 9, current.grid.capacity)) {
            assertNull(repo.catalogPlacementToken(page, anchor, access, 0))
            assertFalse(place(current, anchor = anchor))
        }
        assertEquals(residents, dao.getAll())
        assertEquals(current.widgets, db.widgetDao().all())
        assertTrue(db.folderDao().getAll().isEmpty())
    }

    @Test fun staleGridAndInactivePageAreRejectedWithoutChangingTheSelection() = runBlocking {
        val old = token()
        assertTrue(repo.setSubgridEnabled(true))
        assertFalse(place(old))
        val current = token()
        val second = requireNotNull(repo.createPage())
        assertNull(repo.catalogPlacementToken(second, 0, access, 0))
        assertTrue(repo.selectPage(second))
        assertNull(repo.catalogPlacementToken(page, 0, access, 0))
        assertFalse(place(current))
        assertEquals(second, repo.savedActivePageId())
        val active = requireNotNull(repo.catalogPlacementToken(second, 0, access, 0))
        assertTrue(place(active))
        assertTrue(db.workspaceItemDao().getAll().all { it.pageId == second })
    }

    @Test fun lockedSessionRequiresLiveUnlockAndMatchingGenerationAtCaptureAndCommit() = runBlocking {
        val expected = token()
        WorkspacePreferences(prefs).layoutLocked = true
        assertNull(repo.catalogPlacementToken(page, 0, access, 0))
        assertFalse(place(expected))
        access.sessionUnlocked.set(true)
        assertEquals(expected, token())
        access.generation.incrementAndGet()
        assertNull(repo.catalogPlacementToken(page, 0, access, 0))
        assertFalse(place(expected))
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
        val unlocked = requireNotNull(repo.catalogPlacementToken(page, 0, access, 1))
        assertTrue(repo.placeCatalogSelection(selection, false, 0, unlocked, access, 1, { true }))
    }

    @Test fun invalidOrUnavailableKeysNeverCreatePinsOrFolders() = runBlocking {
        val expected = token()
        val key = selection.first()
        assertFalse(place(expected, emptyList()))
        for (bad in listOf(key, key.copy(packageName = " "), key.copy(className = ""),
            key.copy(className = "qa/Main"), key.copy(packageName = "qa..bad"), key.copy(userSerial = -1),
            key.copy(shortcutId = "published"), key.copy(legacyId = "legacy"))) {
            assertFalse(place(expected, listOf(key, bad), asFolder = true))
        }
        assertFalse(place(expected) { it.userSerial != 12L })
        assertTrue(db.workspaceItemDao().getAll().isEmpty())
        assertTrue(db.folderDao().getAll().isEmpty())
    }

    @Test fun pageJumpMustMatchOneStandaloneKeyAndALiveGeneration() = runBlocking {
        val second = requireNotNull(repo.createPage())
        val targets = repo.jumpPageChoices()
        val target = targets.single { it.pageId == second }
        val pin = requireNotNull(context.launcherActionPin(GestureAction.JUMP_TO_PAGE, target)).key
        personalSerial = pin.userSerial
        val keys = listOf(pin)
        val expected = token()
        assertFalse(place(expected, listOf(pin.copy(packageName = " ")), jumpTarget = target))
        assertFalse(place(expected, listOf(pin.copy(packageName = "qa.foreign")), jumpTarget = target))
        assertFalse(place(expected, keys))
        assertFalse(place(expected, keys, jumpTarget = targets.single { it.pageId == page }))
        assertFalse(place(expected, keys, jumpTarget = target.copy(generation = "invalid")))
        assertFalse(place(expected, keys, asFolder = true, jumpTarget = target))
        assertFalse(place(expected, keys + selection, jumpTarget = target))
        db.workspacePageDao().updateTargetGeneration(second, UUID.randomUUID().toString())
        assertFalse(place(expected, keys, jumpTarget = target))
        val live = repo.jumpPageChoices().single { it.pageId == second }
        val refreshed = requireNotNull(context.launcherActionPin(GestureAction.JUMP_TO_PAGE, live)).key
        assertTrue(place(expected, listOf(refreshed), jumpTarget = live))
        assertEquals(refreshed, db.workspaceItemDao().getAll().single().toDomain().key)
        assertEquals(page, repo.savedActivePageId())
        assertTrue(repo.removeEmptyPage(second))
        assertFalse(place(token(1), listOf(refreshed), anchor = 1, jumpTarget = live))
    }

    @Test fun revocationAfterWritesRollsBackBothStandalonePinsAndFolderMembers() = runBlocking {
        val expected = token()
        for (folder in listOf(false, true)) {
            var revoked = false
            assertFalse(place(expected, asFolder = folder) { key ->
                // Same Room transaction: trigger revocation only once every selected pin has been written.
                if (key == selection.last()) {
                    val rows = db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM workspace_items").use {
                        check(it.moveToFirst())
                        it.getInt(0)
                    }
                    if (rows == selection.size) {
                        revoked = true
                        if (folder) access.generation.incrementAndGet() else return@place false
                    }
                }
                true
            })
            assertTrue(revoked)
            assertTrue(db.workspaceItemDao().getAll().isEmpty())
            assertTrue(db.folderDao().getAll().isEmpty())
        }
    }
}
