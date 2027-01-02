package dev.vladon.vesna.launcher.search

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalContactsTest {
    @Test
    fun searchRequiresPermissionAndAnUnlockedNonQuietProfile() {
        assertTrue(localContactsSearchAllowed(permissionGranted = true, profileUnlocked = true, profileQuiet = false))
        assertFalse(localContactsSearchAllowed(permissionGranted = false, profileUnlocked = true, profileQuiet = false))
        assertFalse(localContactsSearchAllowed(permissionGranted = true, profileUnlocked = false, profileQuiet = false))
        assertFalse(localContactsSearchAllowed(permissionGranted = true, profileUnlocked = true, profileQuiet = true))
    }
}
