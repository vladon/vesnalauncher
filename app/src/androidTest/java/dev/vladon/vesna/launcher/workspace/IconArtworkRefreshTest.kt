package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspaceStateEntity
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconArtworkRefreshTest {
    @Test(timeout = 15_000)
    fun refreshReprojectsWorkspaceDockDrawerAndFolderWithoutChangingPins() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "artwork-refresh-${UUID.randomUUID()}"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val keys = listOf(AppKey("fixture.workspace", "Main"), AppKey("fixture.dock", "Main"), AppKey("fixture.folder", "Main"))
        val discovery = object : AppDiscovery {
            @Volatile var color = Color.RED
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> = keys.map { key ->
                LauncherApp(key, key.packageName, if (decodeIconsFor == null || key in decodeIconsFor) ColorDrawable(color) else null)
            }
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
        }
        try {
            db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
            val folderId = db.folderDao().insert(FolderEntity(title = "Folder", cellIndex = 1))
            val dao = db.workspaceItemDao()
            dao.insert(WorkspaceItemEntity(packageName = keys[0].packageName, className = keys[0].className, container = "WORKSPACE", cellIndex = 0))
            dao.insert(WorkspaceItemEntity(packageName = keys[1].packageName, className = keys[1].className, container = "DOCK", cellIndex = 0))
            dao.insert(WorkspaceItemEntity(packageName = keys[2].packageName, className = keys[2].className, container = "WORKSPACE", cellIndex = 0, folderId = folderId))
            val saved = dao.getAll().sortedBy { it.id }
            val repository = WorkspaceRepository(dao, db, db.folderDao(), context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
            val controller = LauncherController(scope, discovery, AppLauncher(context), repository, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            fun LauncherApp?.hasColor(color: Int) = ((this?.icon as? ColorDrawable)?.color == color)
            fun LauncherUiState.hasColor(color: Int) =
                (workspaceCells[0] as? CellContent.App)?.app.hasColor(color) &&
                    dock.pins.singleOrNull()?.app.hasColor(color) &&
                    folderContents[folderId]?.singleOrNull()?.app.hasColor(color) &&
                    apps.size == keys.size && apps.all { it.hasColor(color) }
            withTimeout(10_000) { controller.state.first { it.hasColor(Color.RED) } }
            discovery.color = Color.BLUE
            controller.refreshAppArtwork()
            withTimeout(10_000) { controller.state.first { it.hasColor(Color.BLUE) } }
            withTimeout(10_000) { controller.drawerApps.first { it.size == keys.size && it.all { app -> app.hasColor(Color.BLUE) } } }
            assertEquals(saved, dao.getAll().sortedBy { it.id })
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }
}
