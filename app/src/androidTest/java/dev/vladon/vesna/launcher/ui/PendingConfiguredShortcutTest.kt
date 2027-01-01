package dev.vladon.vesna.launcher.ui

import android.content.ComponentName
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.workspace.ConfiguredShortcutAnchor
import dev.vladon.vesna.launcher.workspace.Container
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingConfiguredShortcutTest {
    private val pin = PendingConfiguredShortcut(
        AppKey("example.app", "example.app.Main", 42), ConfiguredShortcutAnchor(123, 7), 12,
        ComponentName("example.app", "example.app.Config"), 98765, 3, 10123, "/data/app/example/base.apk",
    )
    private val catalog = pin.copy(source = AppKey("example.app", "example.app.Config", 42), anchor = null)
    private val drawer = pin.copy(anchor = null, fromDrawer = true, direct = true)
    private val folder = pin.copy(anchor = ConfiguredShortcutAnchor(123, 7, folderId = 56, exactX = 2.5f, exactY = 1f))

    @Test fun recreationPreservesSourceProfileLocationAndLaunchRoute() {
        val dock = ConfiguredShortcutAnchor(123, 35, Container.DOCK)
        for (pending in listOf(
            pin, pin.copy(anchor = dock), folder, pin.copy(anchor = dock.copy(folderId = 56)),
            catalog, drawer, catalog.copy(direct = true), pin.copy(direct = true), drawer.copy(direct = false),
        )) {
            assertEquals(pending, PendingConfiguredShortcut.fromBundle(pending.toBundle()))
        }
    }

    @Test fun legacyWorkspaceAndCatalogRequestsRemainUnambiguous() {
        val workspace = pin.toBundle().apply {
            remove("version")
            remove("direct")
            remove("container")
        }
        assertEquals(pin, PendingConfiguredShortcut.fromBundle(workspace))
        workspace.remove("origin")
        assertEquals(pin, PendingConfiguredShortcut.fromBundle(workspace))
        val oldCatalog = catalog.toBundle().apply {
            remove("version")
            remove("direct")
        }
        assertEquals(catalog, PendingConfiguredShortcut.fromBundle(oldCatalog))
        oldCatalog.remove("origin")
        assertNull(PendingConfiguredShortcut.fromBundle(oldCatalog))
        assertNull(PendingConfiguredShortcut.fromBundle(drawer.toBundle().apply { remove("version") }))
    }

    @Test fun unanchoredRequestsRejectStaleOrContradictorySourceFields() {
        assertNull(PendingConfiguredShortcut.fromBundle(catalog.toBundle().apply { putString("origin", "unknown") }))
        assertNull(PendingConfiguredShortcut.fromBundle(catalog.toBundle().apply { putLong("pinId", 123) }))
        assertNull(PendingConfiguredShortcut.fromBundle(catalog.toBundle().apply { putInt("cell", 7) }))
        assertNull(PendingConfiguredShortcut.fromBundle(catalog.toBundle().apply { putString("class", "example.app.Other") }))
        assertNull(PendingConfiguredShortcut.fromBundle(drawer.toBundle().apply { putLong("folderId", 56) }))
        assertNull(PendingConfiguredShortcut.fromBundle(drawer.toBundle().apply { putString("container", "DOCK") }))
        assertNull(PendingConfiguredShortcut.fromBundle(drawer.toBundle().apply { putString("component", "other.app/.Config") }))
    }

    @Test fun missingOrMistypedFieldsCannotDefaultToValidRequests() {
        for (key in listOf("origin", "direct", "container", "pinId", "cell", "generation", "serial", "applicationUid")) {
            assertNull(key, PendingConfiguredShortcut.fromBundle(pin.toBundle().apply { remove(key) }))
        }
        assertNull(PendingConfiguredShortcut.fromBundle(pin.toBundle().apply { putString("direct", "true") }))
        assertNull(PendingConfiguredShortcut.fromBundle(pin.toBundle().apply { putInt("serial", 42) }))
        assertNull(PendingConfiguredShortcut.fromBundle(pin.toBundle().apply { putLong("cell", 7) }))
        assertNull(PendingConfiguredShortcut.fromBundle(pin.toBundle().apply { putString("container", "unknown") }))
        assertNull(PendingConfiguredShortcut.fromBundle(pin.toBundle().apply { putInt("cell", -1) }))
        assertNull(PendingConfiguredShortcut.fromBundle(pin.toBundle().apply { putLong("pinId", 0) }))
    }

    @Test fun folderIdentityAndPositionCannotSilentlyBecomeOrdinaryPins() {
        assertNull(PendingConfiguredShortcut.fromBundle(folder.toBundle().apply { remove("folderId") }))
        assertNull(PendingConfiguredShortcut.fromBundle(folder.toBundle().apply { putLong("folderId", -1) }))
        assertNull(PendingConfiguredShortcut.fromBundle(folder.toBundle().apply { remove("exactY") }))
        assertNull(PendingConfiguredShortcut.fromBundle(folder.toBundle().apply { putFloat("exactX", Float.NaN) }))
        assertNull(PendingConfiguredShortcut.fromBundle(folder.toBundle().apply { putString("container", "DOCK") }))
        assertNull(PendingConfiguredShortcut.fromBundle(pin.toBundle().apply {
            putFloat("exactX", 2.5f)
            putFloat("exactY", 1f)
        }))
    }
}
