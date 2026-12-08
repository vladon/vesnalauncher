package dev.vladon.vesna.launcher.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutPackageIdentityTest {
    @Test fun signerRotationRequiresVerifiedLineageAndSameInstallation() {
        val original = ShortcutPackageIdentity(100, listOf("old"))
        assertTrue(matchesShortcutIdentity(original, original) { false })
        assertTrue(matchesShortcutIdentity(original, ShortcutPackageIdentity(100, listOf("new"))) { it == "old" })
        assertFalse(matchesShortcutIdentity(original, ShortcutPackageIdentity(100, listOf("new"))) { false })
        assertFalse(matchesShortcutIdentity(original, ShortcutPackageIdentity(101, listOf("old"))) { true })
        assertFalse(matchesShortcutIdentity(original, ShortcutPackageIdentity(100, emptyList())) { true })
    }

    @Test fun multipleSignersMustAllMatchExactly() {
        val original = ShortcutPackageIdentity(100, listOf("one", "two"))
        assertTrue(matchesShortcutIdentity(original, original) { false })
        assertFalse(matchesShortcutIdentity(original, ShortcutPackageIdentity(100, listOf("one", "three"))) { true })
        assertFalse(matchesShortcutIdentity(original, ShortcutPackageIdentity(100, listOf("one"))) { true })
    }
}
