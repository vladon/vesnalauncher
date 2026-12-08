package dev.vladon.vesna.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutWorkerProcessTest {
    @Test fun onlyTheExactPrivateWorkerSkipsLauncherInitialization() {
        assertTrue(isShortcutWorkerProcess("example.launcher", "example.launcher:shortcut_worker"))
        assertFalse(isShortcutWorkerProcess("example.launcher", "example.launcher"))
        assertFalse(isShortcutWorkerProcess("example.launcher", "example.launcher:other"))
        assertFalse(isShortcutWorkerProcess("example.launcher", "other.launcher:shortcut_worker"))
        assertFalse(isShortcutWorkerProcess("example.launcher", null))
    }
}
