package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceStateEntity
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageEffectsPreviewTest {
    @Test(timeout = 15_000)
    fun reversedAndCancelledPreviewsNeverPersistTheTemporaryPage() = withController { controller, repo, pages, writes ->
        val (original, next, other) = pages
        controller.previewWorkspacePageForDrag(next)
        controller.state.first { it.isDragPagePreview && it.activePageId == next }
        assertEquals(original, repo.savedActivePageId())
        controller.previewWorkspacePageForDrag(other)
        controller.state.first { it.isDragPagePreview && it.activePageId == other }
        assertEquals(original, repo.savedActivePageId())
        controller.cancelWorkspacePagePreview()
        val restored = controller.state.first { !it.isDragPagePreview && it.activePageId == original }
        assertFalse(restored.isDragPagePreview)
        assertEquals(original, repo.savedActivePageId())
        assertEquals(0, writes())
    }

    @Test(timeout = 15_000)
    fun releaseBeforePreviewRenderingCommitsOnlyOnce() = withController { controller, repo, pages, writes ->
        val (_, next) = pages
        controller.previewWorkspacePageForDrag(next)
        controller.selectWorkspacePage(next)
        controller.state.first { !it.isDragPagePreview && it.activePageId == next }
        assertEquals(next, repo.savedActivePageId())
        assertEquals(1, writes())
    }

    @Test(timeout = 15_000)
    fun restoreInvalidatesPreviewAndBlocksNewPageSelections() = withController { controller, repo, pages, writes ->
        val (original, next) = pages
        controller.previewWorkspacePageForDrag(next)
        controller.state.first { it.isDragPagePreview && it.activePageId == next }
        val oldEpoch = controller.workspacePageEpoch
        controller.prepareForLayoutRestore()
        try {
            assertTrue(controller.workspaceRestoreInProgress)
            assertTrue(controller.workspacePageEpoch > oldEpoch)
            controller.previewWorkspacePageForDrag(next)
            controller.selectWorkspacePage(next)
            val outcome = CompletableDeferred<Long?>()
            controller.createWorkspacePage { outcome.complete(it) }
            assertNull(withTimeout(5_000) { outcome.await() })
            assertEquals(pages, controller.state.value.pageIds)
            controller.state.first { !it.isDragPagePreview && it.activePageId == original }
            assertEquals(original, repo.savedActivePageId())
            assertEquals(0, writes())
        } finally {
            controller.finishLayoutRestore()
        }
        assertFalse(controller.workspaceRestoreInProgress)
        assertTrue(controller.workspacePageEpoch > oldEpoch + 1)
    }

    @Test(timeout = 15_000)
    fun restoreInvalidatesQueuedPopupShortcutDropBeforePlatformOrWorkspaceWrites() =
        withController { controller, repo, pages, _ ->
            val publisher = LauncherApp(AppKey("qa.publisher", "qa.publisher.Main"), label = "Publisher")
            val action = publisher.copy(key = publisher.key.copy(shortcutId = "open"), label = "Open")
            assertTrue(repo.addToWorkspace(publisher))
            val source = ShortcutDragSource(
                publisher.key, requireNotNull(repo.workspacePinId(publisher.key, 0, pages.first())), 0, pages.first(),
            )
            val epoch = controller.workspacePageEpoch
            val platformCalls = mutableListOf<Set<String>>()
            controller.prepareForLayoutRestore()
            try {
                coroutineScope {
                    val started = CompletableDeferred<Unit>()
                    val drop = async(Dispatchers.Default) {
                        started.complete(Unit)
                        controller.commitWorkspaceGesture(epoch) {
                            repo.pinAppActionAtPosition(action, pages[1], 0f, 0f,
                                { ids -> platformCalls.add(ids); true }, expectedSource = source) == AppActionPinResult.PINNED
                        }
                    }
                    started.await()
                    assertFalse(drop.isCompleted)
                    controller.finishLayoutRestore()
                    assertFalse(drop.await())
                }
            } finally {
                if (controller.workspaceRestoreInProgress) controller.finishLayoutRestore()
            }
            assertTrue(platformCalls.isEmpty())
            assertTrue(repo.shortcutIds(publisher.key.packageName, publisher.key.userSerial).isEmpty())
        }

    @Test(timeout = 15_000)
    fun restoreInvalidatesQueuedPopupMenuAndAccessibilityCopy() =
        withController { controller, repo, pages, _ ->
            val publisher = LauncherApp(AppKey("qa.publisher", "qa.publisher.Main"), label = "Publisher")
            val action = publisher.copy(key = publisher.key.copy(shortcutId = "open"), label = "Open")
            assertTrue(repo.addToWorkspace(publisher))
            val source = ShortcutDragSource(
                publisher.key, requireNotNull(repo.workspacePinId(publisher.key, 0, pages.first())),
                0, pages.first(), FolderRenameAccess { true }.apply { allowed.set(true) },
            )
            val epoch = controller.workspacePageEpoch
            controller.prepareForLayoutRestore()
            try {
                coroutineScope {
                    val pinResult = async(start = CoroutineStart.UNDISPATCHED) {
                        controller.messages.first { it == LauncherMessage.SHORTCUT_UNAVAILABLE }
                    }
                    val copyResult = async(start = CoroutineStart.UNDISPATCHED) {
                        controller.messages.first { it == LauncherMessage.MOVE_UNAVAILABLE }
                    }
                    controller.pinAppAction(action, pages.first(), source, epoch)
                    controller.copyWorkspacePinToDock(publisher, source, epoch)
                    controller.finishLayoutRestore()
                    assertEquals(LauncherMessage.SHORTCUT_UNAVAILABLE, withTimeout(5_000) { pinResult.await() })
                    assertEquals(LauncherMessage.MOVE_UNAVAILABLE, withTimeout(5_000) { copyResult.await() })
                }
            } finally {
                if (controller.workspaceRestoreInProgress) controller.finishLayoutRestore()
            }
            assertTrue(repo.shortcutIds(publisher.key.packageName, publisher.key.userSerial).isEmpty())
            assertTrue(repo.savedLayout.first().items.none { it.container == Container.DOCK })
        }

    private fun withController(
        test: suspend (LauncherController, WorkspaceRepository, List<Long>, () -> Int) -> Unit,
    ) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val name = "page-effects-preview-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val discovery = object : AppDiscovery {
            override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> = emptyList()
            override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
        }
        try {
            db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
            val repo = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), prefs)
            val original = repo.savedActivePageId()
            val next = requireNotNull(repo.createPage())
            val other = requireNotNull(repo.createPage())
            val controller = LauncherController(scope, discovery, AppLauncher(context), repo, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            controller.state.first { it.pageIds.containsAll(listOf(original, next, other)) && it.activePageId == original }
            val sqlite = db.openHelper.writableDatabase
            sqlite.execSQL("CREATE TABLE page_write_count (n INTEGER NOT NULL)")
            sqlite.execSQL("INSERT INTO page_write_count (n) VALUES (0)")
            sqlite.execSQL("CREATE TRIGGER page_write_counter AFTER UPDATE OF activePageId ON workspace_state WHEN OLD.activePageId != NEW.activePageId BEGIN UPDATE page_write_count SET n = n + 1; END")
            val writes = { db.openHelper.writableDatabase.query("SELECT n FROM page_write_count").use { cursor -> check(cursor.moveToFirst()); cursor.getInt(0) } }
            test(controller, repo, listOf(original, next, other), writes)
        } finally {
            scope.cancel()
            db.close()
            context.deleteSharedPreferences(name)
        }
    }
}
