package dev.vladon.vesna.launcher.workspace

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.platform.isVerifiedNewPin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConfiguredPinFinalizationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferenceName = "configured-finalization-${java.util.UUID.randomUUID()}"
    private val source = AppKey("example.publisher", "example.publisher.Main", 0)
    private val action = WorkspaceItem(0, source.copy(shortcutId = "configured"), Container.WORKSPACE, 0)
    private val access = FolderRenameAccess().apply { allowed.set(true) }
    private lateinit var db: LauncherDatabase
    private lateinit var repository: WorkspaceRepository
    private lateinit var anchor: ConfiguredShortcutAnchor

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE))
        val sourceId = db.workspaceItemDao().insert(WorkspaceItemEntity(packageName = source.packageName, className = source.className, container = "WORKSPACE", cellIndex = 0))
        anchor = ConfiguredShortcutAnchor(sourceId, 0)
    }

    @After fun tearDown() {
        db.close()
        context.deleteSharedPreferences(preferenceName)
    }

    @Test fun verifiedAcceptanceCommitsLabelAndPreservesEveryOldPin() = runBlocking {
        val previous = setOf("existing", "feed", "undo")
        val platform = (previous + "configured").toMutableSet()
        var journalExists = true
        val result = finalizeConfiguredPin(
            accepted = true,
            confirmedLabel = { if (isVerifiedNewPin(previous, "configured", platform)) "System label" else null },
            commit = { label -> repository.placeConfiguredShortcut(source, anchor, DEFAULT_WORKSPACE_PAGE_ID,
                action.copy(shortcutLabel = label, configuredToken = "commit-token"), access, 0) { true } },
            rollback = { platform.clear(); platform.addAll(previous); journalExists = false },
            complete = { journalExists = false },
        )
        assertEquals(AppActionPinResult.PINNED, result)
        assertEquals(previous + "configured", platform)
        assertFalse(journalExists)
        val row = db.workspaceItemDao().getAll().single { it.shortcutId == "configured" }
        assertEquals("System label", row.shortcutLabel)
        assertEquals("commit-token", row.configuredToken)
        val reopened = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE))
        assertTrue(reopened.hasConfiguredToken("commit-token"))
    }

    @Test fun forgedSuccessWithoutPlatformPinDoesNotCreatePlacement() = runBlocking {
        val previous = setOf("existing", "feed", "undo")
        val platform = previous.toMutableSet()
        var journalExists = true
        val result = finalizeConfiguredPin(
            accepted = true,
            confirmedLabel = { if (isVerifiedNewPin(previous, "configured", platform)) "System label" else null },
            commit = { label -> repository.placeConfiguredShortcut(source, anchor, DEFAULT_WORKSPACE_PAGE_ID,
                action.copy(shortcutLabel = label, configuredToken = "commit-token"), access, 0) { true } },
            rollback = { platform.clear(); platform.addAll(previous); journalExists = false },
            complete = { journalExists = false },
        )
        assertEquals(AppActionPinResult.UNAVAILABLE, result)
        assertEquals(previous, platform)
        assertFalse(journalExists)
        assertTrue(db.workspaceItemDao().getAll().none { it.shortcutId == "configured" })
    }

    @Test fun profileLossAfterAcceptanceRestoresThePreviousPlatformSet() = runBlocking {
        val previous = setOf("existing", "feed", "undo")
        val platform = (previous + "configured").toMutableSet()
        var journalExists = true
        val result = finalizeConfiguredPin(
            accepted = true,
            confirmedLabel = { if (isVerifiedNewPin(previous, "configured", platform)) "System label" else null },
            commit = { label -> repository.placeConfiguredShortcut(source, anchor, DEFAULT_WORKSPACE_PAGE_ID,
                action.copy(shortcutLabel = label, configuredToken = "commit-token"), access, 0) { false } },
            rollback = { platform.clear(); platform.addAll(previous); journalExists = false },
            complete = { journalExists = false },
        )
        assertEquals(AppActionPinResult.UNAVAILABLE, result)
        assertEquals(previous, platform)
        assertFalse(journalExists)
        assertTrue(db.workspaceItemDao().getAll().none { it.shortcutId == "configured" })
    }

    @Test fun catalogValidatorFailureRestoresPreviousPlatformSet() = runBlocking {
        db.workspaceItemDao().deleteById(anchor.pinId)
        val previous = setOf("existing", "feed", "undo")
        val platform = (previous + "configured").toMutableSet()
        val result = finalizeConfiguredPin(
            accepted = true,
            confirmedLabel = { if (isVerifiedNewPin(previous, "configured", platform)) "System label" else null },
            commit = { label -> repository.placeConfiguredShortcut(source, null, DEFAULT_WORKSPACE_PAGE_ID,
                action.copy(shortcutLabel = label, configuredToken = "commit-token"), access, 0) { false } },
            rollback = { platform.clear(); platform.addAll(previous) },
            complete = { throw AssertionError("Failed validation must not complete") },
        )
        assertEquals(AppActionPinResult.UNAVAILABLE, result)
        assertEquals(previous, platform)
        assertTrue(db.workspaceItemDao().getAll().none { it.shortcutId == "configured" })
    }

    @Test fun rejectedAcceptanceRestoresPreviousPlatformSet() = runBlocking {
        val previous = setOf("existing", "feed", "undo")
        val platform = (previous + "configured").toMutableSet()
        val result = finalizeConfiguredPin(
            accepted = false,
            confirmedLabel = { throw AssertionError("Rejected pin must not be confirmed") },
            commit = { throw AssertionError("Rejected pin must not be committed") },
            rollback = { platform.clear(); platform.addAll(previous) },
            complete = { throw AssertionError("Rejected pin must not complete") },
        )
        assertEquals(AppActionPinResult.UNAVAILABLE, result)
        assertEquals(previous, platform)
        assertTrue(db.workspaceItemDao().getAll().none { it.shortcutId == "configured" })
    }

    @Test fun databaseFailureRollsBackTheAcceptedPin() = runBlocking {
        val previous = setOf("existing", "feed", "undo")
        val platform = (previous + "configured").toMutableSet()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER reject_configured BEFORE INSERT ON workspace_items BEGIN SELECT RAISE(ABORT, 'test'); END")
        try {
            val result = finalizeConfiguredPin(
                accepted = true,
                confirmedLabel = { if (isVerifiedNewPin(previous, "configured", platform)) "System label" else null },
                commit = { label -> repository.placeConfiguredShortcut(source, anchor, DEFAULT_WORKSPACE_PAGE_ID,
                    action.copy(shortcutLabel = label, configuredToken = "commit-token"), access, 0) { true } },
                rollback = { platform.clear(); platform.addAll(previous) },
                complete = { throw AssertionError("Failed transaction must not complete") },
            )
            assertEquals(AppActionPinResult.UNAVAILABLE, result)
            assertEquals(previous, platform)
            assertTrue(db.workspaceItemDao().getAll().none { it.shortcutId == "configured" })
        } finally {
            sql.execSQL("DROP TRIGGER reject_configured")
        }
    }
}
