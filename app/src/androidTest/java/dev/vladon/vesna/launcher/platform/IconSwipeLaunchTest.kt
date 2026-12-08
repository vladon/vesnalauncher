package dev.vladon.vesna.launcher.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconSwipeLaunchTest {
    @Test
    fun workProfileDoesNotFallBackToPersonalProfileWhenLauncherAppsUnavailable() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val started = mutableListOf<Intent>()
        val context = object : ContextWrapper(base) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.LAUNCHER_APPS_SERVICE) null else super.getSystemService(name)

            override fun startActivity(intent: Intent) {
                started.add(intent)
            }
        }
        val launcher = AppLauncher(context)
        val workApp = LauncherApp(AppKey("work.app", "work.app.Main", userSerial = Long.MAX_VALUE), "Work")

        assertFalse(launcher.launch(workApp))
        assertTrue(started.isEmpty())
    }

    @Test
    fun missingActivityAndMissingProfileFailWithoutOpeningPermissionSettings() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val started = mutableListOf<Intent>()
        val context = object : ContextWrapper(base) {
            override fun startActivity(intent: Intent) {
                started.add(intent)
                throw ActivityNotFoundException()
            }
        }
        val launcher = AppLauncher(context)
        val missing = LauncherApp(AppKey("missing.app", "missing.app.Main"), "Missing")
        assertFalse(launcher.launch(missing))
        assertEquals(1, started.size)
        assertEquals(Intent.ACTION_MAIN, started.single().action)
        assertEquals("missing.app", started.single().component?.packageName)
        started.clear()
        assertFalse(launcher.launch(missing.copy(key = missing.key.copy(userSerial = Long.MAX_VALUE))))
        assertTrue(started.isEmpty())
    }
}
