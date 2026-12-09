package dev.vladon.vesna.launcher.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.Container
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PopupAppActionsTest {
    private val base = ApplicationProvider.getApplicationContext<Context>()
    private val serial = base.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    private val key = AppKey(base.packageName, HomeActivity::class.java.name, serial)
    private val started = mutableListOf<Intent>()
    private var launcherAvailable = true
    private var keyguardAvailable = true
    private var policyAllowed = true
    private var failure: RuntimeException? = null
    private val context = object : ContextWrapper(base) {
        override fun getSystemService(name: String): Any? = when {
            name == Context.KEYGUARD_SERVICE && !keyguardAvailable -> null
            name == Context.DEVICE_POLICY_SERVICE && !policyAllowed -> throw SecurityException()
            name == Context.LAUNCHER_APPS_SERVICE && !launcherAvailable -> null
            else -> super.getSystemService(name)
        }

        override fun startActivity(intent: Intent) {
            failure?.let { throw it }
            started.add(Intent(intent))
        }
    }
    private val installer = ComponentName("android.fixture.installer", "ConfirmUninstall")
    private val store = ComponentName("com.android.vending", "Details")
    private val actions = PopupAppActions(context) { intent, systemOnly ->
        when {
            intent.action == Intent.ACTION_DELETE && systemOnly -> installer
            intent.action == Intent.ACTION_VIEW && intent.`package` == "com.android.vending" && !systemOnly -> store
            else -> null
        }
    }

    @Test
    fun uninstallRequestIsInterceptedAndCancellationKeepsWorkspacePins() = runBlocking {
        val target = requireNotNull(actions.target(key))
        assertFalse(target.systemApp)
        val db = VesnaApplication.graph(base).database
        var pageId: Long? = null
        var pinId: Long? = null
        try {
            db.withTransaction {
                val pages = db.workspacePageDao()
                val page = pages.insert(WorkspacePageEntity(rank = (pages.getAll().maxOfOrNull { it.rank } ?: -1) + 1))
                pageId = page
                pinId = db.workspaceItemDao().insert(WorkspaceItemEntity(
                    packageName = key.packageName, className = key.className, userSerial = key.userSerial,
                    container = Container.WORKSPACE.name, cellIndex = 0, pageId = page,
                ))
            }
            val before = db.workspaceItemDao().getAll().single { it.id == pinId }
            assertTrue(actions.canUninstall(target))
            assertTrue(started.isEmpty())
            assertTrue(actions.uninstall(target))
            val request = started.single()
            assertEquals(Intent.ACTION_DELETE, request.action)
            assertEquals("package", request.data?.scheme)
            assertEquals(key.packageName, request.data?.schemeSpecificPart)
            assertEquals(installer, request.component)
            assertTrue(request.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            // The intercepted request is cancelled: no package-removal event has occurred.
            assertEquals(before, db.workspaceItemDao().getAll().single { it.id == pinId })
        } finally {
            db.withTransaction {
                pinId?.let { db.workspaceItemDao().deleteById(it) }
                pageId?.let { db.workspacePageDao().deleteIfEmpty(it) }
            }
        }
    }

    @Test
    fun storeTargetsSelectedPackageAndNeverStartsWhenHandlerDisappears() {
        val target = requireNotNull(actions.target(key))
        assertTrue(actions.canOpenStore(target))
        assertTrue(started.isEmpty())
        assertTrue(actions.openStore(target))
        val request = started.single()
        assertEquals(Intent.ACTION_VIEW, request.action)
        assertEquals("market", request.data?.scheme)
        assertEquals("details", request.data?.authority)
        assertEquals(key.packageName, request.data?.getQueryParameter("id"))
        assertEquals("com.android.vending", request.`package`)
        assertEquals(store, request.component)
        started.clear()

        val missing = PopupAppActions(context) { _, _ -> null }
        assertFalse(missing.canUninstall(target))
        assertFalse(missing.canOpenStore(target))
        assertFalse(missing.uninstall(target))
        assertFalse(missing.openStore(target))
        assertTrue(started.isEmpty())

        var present = true
        val removedHandler = PopupAppActions(context) { _, _ -> if (present) store else null }
        assertTrue(removedHandler.canOpenStore(target))
        present = false
        assertFalse(removedHandler.openStore(target))
        assertTrue(started.isEmpty())

        failure = ActivityNotFoundException()
        assertFalse(actions.openStore(target))
        failure = SecurityException()
        assertFalse(actions.uninstall(target))
        assertTrue(started.isEmpty())
    }

    @Test
    fun workAndStaleTargetsNeverFallBackToPersonalOrAnotherActivity() {
        val target = requireNotNull(actions.target(key))
        assertNull(actions.target(key.copy(shortcutId = "shortcut")))
        assertNull(actions.target(key.copy(legacyId = "legacy")))
        assertNull(actions.target(key.copy(className = SettingsActivity::class.java.name)))
        assertNull(actions.target(key.copy(userSerial = Long.MAX_VALUE)))
        assertFalse(actions.canUninstall(target.copy(systemApp = true)))
        val work = target.copy(key = key.copy(userSerial = Long.MAX_VALUE),
            profile = UserHandle.getUserHandleForUid(100_000))
        assertFalse(actions.canUninstall(work))
        assertFalse(actions.canOpenStore(work))
        assertFalse(actions.uninstall(work))
        assertFalse(actions.openStore(work))
        assertFalse(actions.uninstall(target.copy(firstInstallTime = target.firstInstallTime + 1)))
        policyAllowed = false
        assertFalse(actions.canUninstall(target))
        assertFalse(actions.uninstall(target))
        policyAllowed = true
        keyguardAvailable = false
        assertNull(actions.target(key))
        assertFalse(actions.uninstall(target))
        assertFalse(actions.openStore(target))
        keyguardAvailable = true
        launcherAvailable = false
        assertFalse(actions.uninstall(target))
        assertFalse(actions.openStore(target))
        assertTrue(started.isEmpty())
    }
}
