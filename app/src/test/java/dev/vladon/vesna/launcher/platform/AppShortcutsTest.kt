package dev.vladon.vesna.launcher.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppShortcutsTest {
    @Test
    fun `failed or throwing post-check restores the previous pins`() {
        val previous = setOf("existing")
        val desired = previous + "new"
        var pins = desired

        assertFalse(verifyOrRollback(check = { false }, rollback = { pins = previous }))
        assertEquals(previous, pins)

        pins = desired
        assertThrows(SecurityException::class.java) {
            verifyOrRollback(
                check = { throw SecurityException("profile became inaccessible") },
                rollback = { pins = previous },
            )
        }
        assertEquals(previous, pins)
    }

    @Test
    fun `successful post-check keeps the replacement pins`() {
        val desired = setOf("existing", "new")
        var pins = desired

        assertTrue(verifyOrRollback(check = { true }, rollback = { pins = setOf("existing") }))
        assertEquals(desired, pins)
    }
}
