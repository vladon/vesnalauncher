package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspaceStateEntity
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.FakePinnedShortcutPlatform
import dev.vladon.vesna.launcher.platform.PackageEvent
import dev.vladon.vesna.launcher.platform.readLegacyShortcut
import dev.vladon.vesna.launcher.ui.ShortcutCatalogFixtureActivity
import java.io.File
import java.util.Collections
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
class LegacyCatalogShortcutProjectionTest {
    @Test(timeout = 15_000)
    fun shortcutOnlyPublisherRendersAndLaunchesItsValidatedExplicitRecipient() = runBlocking {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val token = UUID.randomUUID().toString()
        val directory = File(base.cacheDir, "legacy-catalog-$token").apply { mkdirs() }
        val preferenceNames = Collections.synchronizedSet(mutableSetOf<String>())
        val context = object : ContextWrapper(base) {
            var launched: Intent? = null
            override fun getNoBackupFilesDir(): File = directory
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences("legacy-catalog-$token-$name".also { preferenceNames.add(it) }, mode)
            override fun startActivity(intent: Intent) { launched = intent }
        }
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        val db = Room.inMemoryDatabaseBuilder(base, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val publisher = InstrumentationRegistry.getInstrumentation().context.packageName
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(publisher)
            assertTrue(base.packageManager.queryIntentActivities(main, 0).none { it.activityInfo.name == ShortcutCatalogFixtureActivity::class.java.name })
            val serial = base.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
            val key = AppKey(publisher, ShortcutCatalogFixtureActivity::class.java.name, serial, legacyId = UUID.randomUUID().toString())
            val target = Intent(Settings.ACTION_SETTINGS)
            val result = Intent().putExtra(Intent.EXTRA_SHORTCUT_NAME, "Fixture action")
                .putExtra(Intent.EXTRA_SHORTCUT_INTENT, target)
            val record = requireNotNull(readLegacyShortcut(context, result, publisher, serial))
            val platform = FakePinnedShortcutPlatform().apply { setProfile(serial, true) }
            val launcher = AppLauncher(context, platform)
            assertTrue(launcher.legacyShortcuts.prepare(key, record))
            launcher.legacyShortcuts.finish(key, true)
            db.workspaceStateDao().set(WorkspaceStateEntity(seeded = true, initialized = true))
            db.workspaceItemDao().insert(WorkspaceItemEntity(
                packageName = key.packageName, className = key.className, userSerial = serial,
                container = "WORKSPACE", cellIndex = 0, legacyId = key.legacyId,
            ))
            val repository = WorkspaceRepository(db.workspaceItemDao(), db, db.folderDao(),
                context.getSharedPreferences("workspace", Context.MODE_PRIVATE))
            val discovery = object : AppDiscovery {
                override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> = emptyList()
                override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
            }
            val controller = LauncherController(scope, discovery, launcher, repository, testWorkspaceIconCache(context), db.widgetDao(), MutableSharedFlow<PackageEvent>())
            val app = withTimeout(10_000) {
                controller.state.first { (it.workspaceCells[0] as? CellContent.App)?.app?.key == key }
                    .workspaceCells.getValue(0).let { (it as CellContent.App).app }
            }
            assertEquals("Fixture action", app.label)
            assertTrue(app.legacyReady)
            assertNotNull(app.icon)
            assertTrue(launcher.launch(app))
            assertEquals(record.recipient, context.launched?.component)
            assertEquals(Settings.ACTION_SETTINGS, context.launched?.action)
            platform.setProfile(serial, false)
            assertNull(launcher.shortcuts.publisherApp(key))
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
            preferenceNames.forEach { base.deleteSharedPreferences(it) }
            directory.deleteRecursively()
        }
    }
}
