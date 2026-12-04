package dev.vladon.vesna.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppGridColumnsTest {
    @Test
    fun narrowViewportsStillHaveOneColumn() {
        assertEquals(1, appGridColumnCount(0, 1f))
        assertEquals(1, appGridColumnCount(63, 1f))
        assertEquals(1, appGridColumnCount(127, 1f))
        assertEquals(2, appGridColumnCount(128, 1f))
        assertEquals(4, appGridColumnCount(320, 1f))
        assertEquals(1, appGridColumnCount(191, 1.5f))
        assertEquals(2, appGridColumnCount(192, 1.5f))
    }
}
