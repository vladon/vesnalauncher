package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Process
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SavedActivityTest {
    @Test
    fun resolvesAndLaunchesOnlyTheSavedVisibleActivityInCurrentProfile() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        var started: Intent? = null
        val context = object : ContextWrapper(base) {
            override fun startActivity(intent: Intent) { started = intent }
        }
        val serial = base.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val key = AppKey(base.packageName, SettingsActivity::class.java.name, serial)
        val missing = key.copy(className = "${base.packageName}.MissingActivity")
        val otherProfile = key.copy(userSerial = serial + 1)
        val discovery = LauncherAppsAppDiscovery(context, IconPackResolver(context, AppearancePreferences(context)))

        val resolved = discovery.resolveSavedActivities(setOf(key, missing, otherProfile))
        assertEquals(setOf(key), resolved.keys)
        val app = resolved.getValue(key)
        assertNotNull(app.icon)
        assertTrue(discovery.discover().none { it.key == key })
        assertTrue(AppLauncher(context).launch(app))
        assertEquals(key.className, started?.component?.className)
        assertEquals(key.packageName, started?.component?.packageName)
        assertFalse(AppLauncher(context).launch(app.copy(key = otherProfile)))
        assertFalse(AppLauncher(context).launch(app.copy(key = missing)))
    }

    @Test
    fun unknownProfileIsNotTreatedAsAnUninstalledPackage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val discovery = LauncherAppsAppDiscovery(context, IconPackResolver(context, AppearancePreferences(context)))
        assertFalse(discovery.isPackageConfirmedInstalled("unavailable.profile.package", Long.MAX_VALUE))
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context, dev.vladon.vesna.launcher.data.LauncherDatabase::class.java,
        ).addCallback(dev.vladon.vesna.launcher.data.LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        try {
            val dao = db.workspaceItemDao()
            val repo = dev.vladon.vesna.launcher.workspace.WorkspaceRepository(
                dao, db, db.folderDao(),
                context.getSharedPreferences("unknown-profile-${java.util.UUID.randomUUID()}", Context.MODE_PRIVATE),
            )
            kotlinx.coroutines.runBlocking {
                dao.insert(dev.vladon.vesna.launcher.data.WorkspaceItemEntity(
                    packageName = "unavailable.profile.package", className = "Main",
                    container = "WORKSPACE", cellIndex = 0, userSerial = Long.MAX_VALUE,
                    restoredPending = true,
                ))
                repo.confirmInstalledPackages(discovery::isPackageConfirmedInstalled)
                assertEquals(Long.MAX_VALUE, dao.getAll().single().userSerial)
                assertTrue(dao.getAll().single().restoredPending)
            }
        } finally {
            db.close()
        }
    }
}
