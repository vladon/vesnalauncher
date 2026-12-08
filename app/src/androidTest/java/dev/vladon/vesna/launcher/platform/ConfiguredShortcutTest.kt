package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.HomeActivity
import dev.vladon.vesna.launcher.ui.configuredShortcutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
class ConfiguredShortcutTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())

    private fun result(target: Intent): Intent = Intent()
        .putExtra(Intent.EXTRA_SHORTCUT_NAME, "Configured settings")
        .putExtra(Intent.EXTRA_SHORTCUT_INTENT, target)
        .putExtra(Intent.EXTRA_SHORTCUT_ICON, Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))

    @Test fun legacyResultPersistsAndLaunchesItsOriginalIntent() {
        val target = Intent(Settings.ACTION_SETTINGS).putExtra("source", "shortcut-test")
        val component = requireNotNull(target.resolveActivity(context.packageManager))
        val saved = requireNotNull(readLegacyShortcut(context, result(target), context.packageName, serial))
        assertEquals("Configured settings", saved.label)
        assertNotNull(saved.icon)
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "legacy-shortcut-").toFile()
        val recording = object : ContextWrapper(context) {
            var launched: Intent? = null
            override fun getNoBackupFilesDir() = directory
            override fun startActivity(intent: Intent) { launched = intent }
        }
        try {
            val key = AppKey(context.packageName, HomeActivity::class.java.name, serial, legacyId = java.util.UUID.randomUUID().toString())
            val store = LegacyShortcutStore(recording)
            assertTrue(store.prepare(key, saved))
            store.finish(key, true)
            val app = LauncherApp(key, saved.label, legacyReady = true)
            assertTrue(AppLauncher(recording).launch(app))
            assertEquals(Settings.ACTION_SETTINGS, recording.launched?.action)
            assertEquals(component, recording.launched?.component)
            assertEquals("shortcut-test", recording.launched?.getStringExtra("source"))
            assertNotNull(legacyIcon(context, saved.icon, null))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun legacyResultIsNotMistakenForAModernPinRequest() {
        val data = result(Intent(Settings.ACTION_SETTINGS))
        val saved = requireNotNull(configuredShortcutResult(context, AppKey(context.packageName, HomeActivity::class.java.name, serial), data))
        assertNull(saved.item.key.shortcutId)
        assertNotNull(saved.item.key.legacyId)
        assertNull(saved.request)
        assertNotNull(saved.legacy)
        assertNotNull(saved.legacy?.icon)
    }

    @Test fun legacyResourceDecodingIsBoundedAndRejectsInvalidImages() {
        val bitmap = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        val output = java.io.ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        val bytes = output.toByteArray()
        val decoded = requireNotNull(decodeBoundedLegacyResource { bytes.inputStream() })
        assertTrue(decoded.width <= 192)
        assertTrue(decoded.height <= 192)
        assertTrue(decoded.allocationByteCount <= 256 * 1024)

        val oversized = Bitmap.createBitmap(8193, 1, Bitmap.Config.ARGB_8888)
        val oversizedOutput = java.io.ByteArrayOutputStream()
        assertTrue(oversized.compress(Bitmap.CompressFormat.PNG, 100, oversizedOutput))
        val oversizedBytes = oversizedOutput.toByteArray()
        assertNull(decodeBoundedLegacyResource { oversizedBytes.inputStream() })
        assertNull(decodeBoundedLegacyResource { byteArrayOf(1, 2, 3).inputStream() })
    }

    @Test fun storedCompressedIconWithLargeDimensionsUsesFallback() {
        val bitmap = Bitmap.createBitmap(1024, 1, Bitmap.Config.ARGB_8888)
        val output = java.io.ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        val encoded = android.util.Base64.encodeToString(output.toByteArray(), android.util.Base64.NO_WRAP)
        val fallback = android.graphics.drawable.ColorDrawable(android.graphics.Color.MAGENTA)
        assertSame(fallback, legacyIcon(context, encoded, fallback))
    }

    @Test fun oversizedLegacyBitmapIsNotStored() {
        val data = result(Intent(Settings.ACTION_SETTINGS))
        data.putExtra(Intent.EXTRA_SHORTCUT_ICON, Bitmap.createBitmap(2049, 1, Bitmap.Config.ARGB_8888))
        val saved = requireNotNull(readLegacyShortcut(context, data, context.packageName, serial))
        assertNull(saved.icon)
    }

    @Test fun legacyIntentFromAnEarlierInstallDoesNotLaunch() {
        val target = Intent(Settings.ACTION_SETTINGS).putExtra("source", "shortcut-test")
        val saved = requireNotNull(readLegacyShortcut(context, result(target), context.packageName, serial))
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "legacy-shortcut-").toFile()
        val recording = object : ContextWrapper(context) {
            var launched: Intent? = null
            override fun getNoBackupFilesDir() = directory
            override fun startActivity(intent: Intent) { launched = intent }
        }
        try {
            val key = AppKey(context.packageName, HomeActivity::class.java.name, serial, legacyId = java.util.UUID.randomUUID().toString())
            val store = LegacyShortcutStore(recording)
            val stale = saved.copy(sourceIdentity = saved.sourceIdentity.copy(installTime = saved.sourceIdentity.installTime + 1))
            assertTrue(store.prepare(key, stale))
            store.finish(key, true)
            assertNull(store.load(key))
            assertFalse(AppLauncher(recording).launch(LauncherApp(key, saved.label, legacyReady = true)))
            assertNull(recording.launched)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun legacyPlacementsHaveIndependentCommitAndRollback() {
        val saved = requireNotNull(readLegacyShortcut(context, result(Intent(Settings.ACTION_SETTINGS)), context.packageName, serial))
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "legacy-shortcut-").toFile()
        val recording = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir() = directory
        }
        try {
            val first = AppKey(context.packageName, HomeActivity::class.java.name, serial, legacyId = java.util.UUID.randomUUID().toString())
            val second = AppKey(context.packageName, HomeActivity::class.java.name, serial, legacyId = java.util.UUID.randomUUID().toString())
            val store = LegacyShortcutStore(recording)
            assertTrue(store.prepare(first, saved))
            assertTrue(store.prepare(second, saved))
            store.finish(first, false)
            store.finish(second, true)
            assertNull(store.load(first))
            assertEquals(saved, store.load(second))
            assertNull(store.load(second.copy(className = second.className + ".other")))
            assertNull(store.load(second.copy(userSerial = serial + 1)))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun changedRecipientSignerDoesNotLaunch() {
        val saved = requireNotNull(readLegacyShortcut(context, result(Intent(Settings.ACTION_SETTINGS)), context.packageName, serial))
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "legacy-shortcut-").toFile()
        val recording = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir() = directory
        }
        try {
            val key = AppKey(context.packageName, HomeActivity::class.java.name, serial, legacyId = java.util.UUID.randomUUID().toString())
            val store = LegacyShortcutStore(recording)
            val signer = if ("a".repeat(64) in saved.recipientIdentity.signers) "b".repeat(64) else "a".repeat(64)
            val stale = saved.copy(recipientIdentity = saved.recipientIdentity.copy(signers = listOf(signer)))
            assertTrue(store.prepare(key, stale))
            store.finish(key, true)
            assertNull(store.load(key))
            assertFalse(AppLauncher(recording).launch(LauncherApp(key, saved.label, legacyReady = true)))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun rejectsCrossProfileAndUnsafeLegacyResults() {
        val target = Intent(Settings.ACTION_SETTINGS)
        assertNull(readLegacyShortcut(context, result(target), context.packageName, serial + 1000))
        assertNull(readLegacyShortcut(context, result(target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)), context.packageName, serial))
        assertNull(readLegacyShortcut(context, result(Intent(Settings.ACTION_SETTINGS).putExtra("nested", Intent("example.NESTED"))), context.packageName, serial))
    }
}
