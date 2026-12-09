package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShortcutPinRecoveryTest {
    private val base = ApplicationProvider.getApplicationContext<Context>()
    private val dir = File(base.cacheDir, "pin-recovery-${UUID.randomUUID()}").apply { mkdirs() }
    private val context = object : ContextWrapper(base) {
        override fun getNoBackupFilesDir(): File = dir
    }

    @After fun cleanUp() { dir.deleteRecursively() }

    @Test fun previousPinsSurviveNewRecoveryInstanceUntilExplicitClear() {
        val original = PendingShortcutPinRecovery(ShortcutPublisher("example.publisher", 11), "token", setOf("existing", "feed", " "))
        val first = ShortcutPinRecovery(context)
        assertTrue(first.write(original))
        assertFalse(first.write(original.copy(token = "different")))
        val recreated = ShortcutPinRecovery(context)
        assertEquals(original, recreated.read())
        assertTrue(recreated.clear())
        assertFalse(first.exists())
    }

    @Test fun unmanagedPinsAreRetainedPerProfileAndForgottenOnUninstall() {
        val firstPublisher = ShortcutPublisher("example.publisher", 11)
        val secondPublisher = ShortcutPublisher("example.publisher", 12)
        val firstIds = setOf("existing", "feed")
        val secondIds = setOf("other")
        val retained = ShortcutRetainedPins(context)
        assertTrue(retained.retain(firstPublisher, firstIds))
        assertTrue(retained.retain(secondPublisher, secondIds))

        val recreated = ShortcutRetainedPins(context)
        assertEquals(firstIds, recreated.ids(firstPublisher))
        assertEquals(secondIds, recreated.ids(secondPublisher))
        recreated.forget(firstPublisher)
        assertEquals(emptySet<String>(), recreated.ids(firstPublisher))
        assertEquals(secondIds, recreated.ids(secondPublisher))
    }

    @Test fun corruptRetainedPinStoreFailsClosed() {
        val file = File(dir, "retained-shortcut-pins.json")
        file.writeText("not json")
        val retained = ShortcutRetainedPins(context)
        val publisher = ShortcutPublisher("example.publisher", 11)
        assertNull(retained.ids(publisher))
        assertFalse(retained.retain(publisher, setOf("feed")))
        assertTrue(file.exists())
        assertEquals("not json", file.readText())
    }

    @Test fun corruptJournalStaysPresentRatherThanBeingSilentlyDiscarded() {
        File(dir, "configured-shortcut-pin.json").writeText("not json")
        val recovery = ShortcutPinRecovery(context)
        assertTrue(recovery.exists())
        assertNull(recovery.read())
        assertTrue(recovery.exists())
    }

    @Test fun failedPinVerificationRestoresEarlierPins() {
        val publisher = ShortcutPublisher("example.publisher", 11)
        val fake = FakePinnedShortcutPlatform().apply {
            setProfile(11, true)
            setInstalled(publisher, true)
            put(publisher, "existing", "Existing", pinned = true)
            put(publisher, "new", "New")
            onPin = { _, ids ->
                if ("new" in ids) {
                    onQuery = { _, _, _ ->
                        onQuery = null
                        throw SecurityException("verification denied")
                    }
                }
            }
        }
        assertFalse(AppShortcuts(context, fake).replacePins(publisher, setOf("existing", "new"), "new"))
        assertEquals(
            listOf(publisher to setOf("existing", "new"), publisher to setOf("existing")),
            fake.pinCalls(),
        )
        assertEquals(emptySet<String>(), ShortcutRetainedPins(context, "owned-shortcut-pins.json").ids(publisher))
    }
}
