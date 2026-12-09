package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherFolderPreviewCleanupTest {
    @Test(timeout = 15_000)
    fun regularFolderMoveKeepsDestinationPreviewWhenSourcePageDisappears() = exerciseFolderMove(subgrid = false)

    @Test(timeout = 15_000)
    fun subgridFolderMoveKeepsDestinationPreviewWhenSourcePageDisappears() = exerciseFolderMove(subgrid = true)

    private fun exerciseFolderMove(subgrid: Boolean) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "folder-preview-${UUID.randomUUID()}"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val discovery = object : AppDiscovery {
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> = emptyList()
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
        }
        try {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            db.workspaceStateDao().set(dev.vladon.vesna.launcher.data.WorkspaceStateEntity(seeded = true, initialized = true))
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            if (subgrid) assertTrue(repo.setSubgridEnabled(true))
            val grid = repo.grid.first()
            val source = requireNotNull(repo.createPage())
            val destination = requireNotNull(repo.createPage())
            val exactX = if (subgrid) 0.5f else null
            val exactY = if (subgrid) 0f else null
            val folderId = db.folderDao().insert(FolderEntity(title = "Test", cellIndex = 0, pageId = source, exactX = exactX, exactY = exactY))
            val folder = Folder(folderId, "Test", 0, source, exactX = exactX, exactY = exactY)
            val controller = LauncherController(scope, discovery, AppLauncher(context), repo, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            controller.state.first { source in it.pageIds && destination in it.pageIds }
            controller.selectWorkspacePage(source)
            controller.state.first { it.activePageId == source }
            controller.previewWorkspacePageForDrag(destination)
            controller.state.first { it.activePageId == destination }

            val moved = if (subgrid) controller.moveFolderToPosition(folder, destination, 1.5f, 0f)
                else controller.moveFolderToCell(folder, destination, 1, grid)
            assertTrue(moved)
            assertFalse(db.workspacePageDao().getAll().any { it.id == source })
            controller.finishWorkspacePagePreview(destination)
            assertEquals(destination, repo.savedActivePageId())
            assertEquals(destination, controller.state.first { it.activePageId == destination }.activePageId)
        } finally {
            scope.cancel()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }
}
