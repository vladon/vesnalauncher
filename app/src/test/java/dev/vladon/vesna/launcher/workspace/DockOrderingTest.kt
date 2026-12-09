package dev.vladon.vesna.launcher.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class DockOrderingTest {

    @Test
    fun `workspace folder insertion shifts occupants into vacancy`() {
        val dock = mapOf(0 to 100L, 1 to 200L, 2 to 300L, 3 to 400L)
        assertEquals(mapOf(0 to 7L, 1 to 100L, 2 to 200L, 3 to 300L, 4 to 400L),
            DockOrdering.insertAt(dock, 7L, 0, 5, 1))
    }

    @Test
    fun `moving folder onto folder shifts rather than merges`() {
        val dock = mapOf(0 to 7L, 1 to 8L)
        assertEquals(mapOf(1 to 7L, 2 to 8L), DockOrdering.insertAt(dock, 7L, 1, 5, 1))
    }

    @Test
    fun `full target page rejects insertion without changing input`() {
        val dock = mutableMapOf(0 to 1L, 1 to 2L, 2 to 3L, 3 to 4L, 4 to 5L)
        val original = dock.toMap()
        assertEquals(null, DockOrdering.insertAt(dock, 7L, 0, 5, 1))
        assertEquals(original, dock)
    }

    @Test
    fun `reserved unavailable identity remains present`() {
        val dock = mapOf(0 to 100L, 1 to 999L, 2 to 200L)
        assertEquals(mapOf(0 to 7L, 1 to 100L, 2 to 999L, 3 to 200L),
            DockOrdering.insertAt(dock, 7L, 0, 5, 1))
    }

    @Test
    fun `moving to vacant slot leaves source vacant`() {
        val dock = mapOf(0 to 7L, 1 to 8L)
        assertEquals(mapOf(1 to 8L, 4 to 7L), DockOrdering.insertAt(dock, 7L, 4, 5, 1))
    }

    @Test
    fun `invalid and hidden targets are rejected`() {
        val dock = mapOf(0 to 1L)
        assertEquals(null, DockOrdering.insertAt(dock, 7L, -1, 5, 1))
        assertEquals(null, DockOrdering.insertAt(dock, 7L, 5, 5, 1))
        assertEquals(null, DockOrdering.insertAt(dock, 7L, 8, 5, 1))
    }
}
