package dev.vladon.vesna.launcher.ui

import android.content.ComponentName
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingConfiguredShortcutTest {
    @Test fun recreationPreservesExactSourceProfileAndActivity() {
        val pending = PendingConfiguredShortcut(
            AppKey("example.app", "example.app.Main", 42), 123, 7, 12,
            ComponentName("example.app", "example.app.Config"), 98765, 3, 10123, "/data/app/example/base.apk",
        )
        assertEquals(pending, PendingConfiguredShortcut.fromBundle(pending.toBundle()))
        assertEquals(pending, PendingConfiguredShortcut.fromBundle(pending.toBundle().apply { remove("origin") }))
    }

    @Test fun unanchoredRequestRoundTripsAndRejectsMalformedBundles() {
        val pending = PendingConfiguredShortcut(
            AppKey("example.app", "example.app.Config", 42), null, null, 12,
            ComponentName("example.app", "example.app.Config"), 98765, 3, 10123, "/data/app/example/base.apk",
        )
        assertEquals(pending, PendingConfiguredShortcut.fromBundle(pending.toBundle()))
        assertNull(PendingConfiguredShortcut.fromBundle(pending.toBundle().apply { putString("origin", "unknown") }))
        assertNull(PendingConfiguredShortcut.fromBundle(pending.toBundle().apply { putInt("pinId", 123) }))
        assertNull(PendingConfiguredShortcut.fromBundle(pending.toBundle().apply { putInt("cell", 7) }))
        assertNull(PendingConfiguredShortcut.fromBundle(pending.toBundle().apply { putString("class", "example.app.Other") }))
    }

    @Test fun malformedOrMismatchedRestoredRequestsAreDiscarded() {
        val pending = PendingConfiguredShortcut(
            AppKey("example.app", "example.app.Main", 42), 123, 7, 12,
            ComponentName("example.app", "example.app.Config"), 98765, 3, 10123, "/data/app/example/base.apk",
        )
        assertNull(PendingConfiguredShortcut.fromBundle(pending.toBundle().apply { remove("pinId") }))
        assertNull(PendingConfiguredShortcut.fromBundle(pending.toBundle().apply { putString("component", "other.app/.Config") }))
    }
}
