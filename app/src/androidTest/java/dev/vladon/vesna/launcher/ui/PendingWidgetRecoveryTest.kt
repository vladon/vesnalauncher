package dev.vladon.vesna.launcher.ui

import android.content.ComponentName
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.workspace.DEFAULT_WORKSPACE_PAGE_ID
import dev.vladon.vesna.launcher.workspace.WorkspaceRepository
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingWidgetRecoveryTest {
    @Test
    fun externalResultPersistsBeforeCommitAndReplayDoesNotDuplicateOrReplaceOtherWidgets() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "widget-recovery-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val operationFile = File(context.cacheDir, "$name.json")
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val other = WidgetEntity(appWidgetId = 19, providerPackage = "other", providerClass = "Other",
                pageId = DEFAULT_WORKSPACE_PAGE_ID, cellIndex = 2)
            assertTrue(repo.commitWidget(other))
            val waiting = PendingWidget(23, ComponentName("example", "example.Widget"), 10,
                DEFAULT_WORKSPACE_PAGE_ID, 8, 2, 2, configuring = true)
            val store = PendingWidgetStore(operationFile)
            store.write(waiting)
            val accepted = waiting.copy(committing = true)
            store.write(accepted)
            val recovered = requireNotNull(PendingWidgetStore(operationFile).read())
            assertEquals(accepted, recovered)
            val widget = WidgetEntity(appWidgetId = recovered.id,
                providerPackage = recovered.provider.packageName, providerClass = recovered.provider.className,
                userSerial = recovered.userSerial, pageId = recovered.pageId, cellIndex = recovered.cell,
                spanX = recovered.spanX, spanY = recovered.spanY)
            assertTrue(repo.commitWidget(widget))
            assertTrue(repo.commitWidget(widget))
            assertEquals(setOf(19, 23), db.widgetDao().all().map { it.appWidgetId }.toSet())
            store.write(null)
            assertNull(PendingWidgetStore(operationFile).read())
        } finally {
            db.close()
            PendingWidgetStore(operationFile).write(null)
            context.deleteSharedPreferences(name)
        }
    }
}
