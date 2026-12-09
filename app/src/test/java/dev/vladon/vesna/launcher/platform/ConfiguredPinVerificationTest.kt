package dev.vladon.vesna.launcher.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfiguredPinVerificationTest {
    @Test fun forgedAcceptanceCannotReplacePlatformEvidence() {
        val before = setOf("existing", "feed", "undo")
        assertTrue(isVerifiedNewPin(before, "new", before + "new"))
        assertFalse(isVerifiedNewPin(before, "new", before))
        assertFalse(isVerifiedNewPin(before, "new", null))
        assertFalse(isVerifiedNewPin(before, "new", (before - "undo") + "new"))
        assertFalse(isVerifiedNewPin(before, "new", before + setOf("new", "unexpected")))
        assertFalse(isVerifiedNewPin(before, "existing", before))
    }
}
