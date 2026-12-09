package dev.vladon.vesna.launcher.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
class ConfiguredShortcutWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    private val source = AppKey(context.packageName, HomeActivity::class.java.name, serial)

    @Test fun privateWorkerNormalizesLegacyResultWithoutInitializingLauncherGraph() = runBlocking {
        val service = context.packageManager.getServiceInfo(ComponentName(context, ConfiguredShortcutWorkerService::class.java), 0)
        assertFalse(service.exported)
        assertEquals("${context.packageName}:shortcut_worker", service.processName)
        val target = Intent(Settings.ACTION_SETTINGS).putExtra("fixture", "value")
        val recipient = requireNotNull(target.resolveActivity(context.packageManager))
        val data = Intent().putExtra(Intent.EXTRA_SHORTCUT_NAME, "Settings")
            .putExtra(Intent.EXTRA_SHORTCUT_INTENT, target)
        val call = ConfiguredShortcutCallGate.call(timeoutMillis = 10_000) {
            decodeConfiguredShortcutInWorker(context, source, data)
        }
        assertTrue(call is ConfiguredCallResult.Completed)
        val result = when (call) { is ConfiguredCallResult.Completed -> call.result.getOrThrow(); else -> throw AssertionError("Worker did not complete") }
        assertTrue(result is ConfiguredShortcutWorkerResult.Success)
        val (decoded) = result as ConfiguredShortcutWorkerResult.Success
        assertNull(decoded.request)
        assertEquals(recipient, decoded.legacy?.recipient)
        assertNotNull(decoded.item.key.legacyId)
        assertNull(decoded.item.key.shortcutId)
    }

    @Test fun crossProfileLegacyResultIsUnsupportedThroughWorker() = runBlocking {
        val target = Intent(Settings.ACTION_SETTINGS).putExtra("fixture", "value")
        val data = Intent().putExtra(Intent.EXTRA_SHORTCUT_NAME, "Settings")
            .putExtra(Intent.EXTRA_SHORTCUT_INTENT, target)
        val call = ConfiguredShortcutCallGate.call(timeoutMillis = 10_000) {
            decodeConfiguredShortcutInWorker(context, source.copy(userSerial = serial + 1000), data)
        }
        assertTrue(call is ConfiguredCallResult.Completed)
        val result = when (call) { is ConfiguredCallResult.Completed -> call.result.getOrThrow(); else -> throw AssertionError("Worker did not complete") }
        assertEquals(ConfiguredShortcutWorkerResult.UnsupportedCrossProfileLegacy, result)
    }

    @Test fun malformedResultFailsClosedThroughWorker() = runBlocking {
        val call = ConfiguredShortcutCallGate.call(timeoutMillis = 10_000) {
            decodeConfiguredShortcutInWorker(context, source, Intent())
        }
        assertTrue(call is ConfiguredCallResult.Completed)
        assertNull(when (call) { is ConfiguredCallResult.Completed -> call.result.getOrThrow(); else -> throw AssertionError("Worker did not complete") })
    }
}
