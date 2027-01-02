package dev.vladon.vesna.launcher.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

/** Paging arithmetic behind the dock geometry settings. */
class DockPagesTest {

    @Test
    fun defaultGeometryStartsWithOnePageAndCanExpand() {
        assertEquals(1, DockPages.DEFAULT_PAGE_COUNT)
        assertEquals(4, DockPages.totalCapacity(4))
        assertEquals(8, DockPages.totalCapacity(4, 2))
        assertEquals(20, DockPages.totalCapacity(4, 5))
        for (pages in 1..5) {
            assertEquals(4 * pages, DockPages.totalCapacity(4, pages))
        }
    }

    @Test
    fun capacityClampsFromTwoThroughEight() {
        assertEquals(2, DockPages.coerce(Int.MIN_VALUE))
        for (capacity in 2..8) {
            assertEquals(capacity, DockPages.coerce(capacity))
        }
        assertEquals(8, DockPages.coerce(Int.MAX_VALUE))
    }

    @Test
    fun savedSlotIsStableAcrossVisibleCapacityChanges() {
        val slot = DockPages.globalSlot(1, 2, 5)
        assertEquals(10, slot)
        for (capacity in listOf(5, 4, 5)) {
            assertEquals(slot, DockPages.globalSlot(1, 2, capacity))
            assertEquals(1, slot / 8)
            assertEquals(2, slot % 8)
        }
    }

    @Test
    fun coercePageRespectsConfiguredEmptyPages() {
        assertEquals(0, DockPages.coercePage(-1, 5))
        assertEquals(4, DockPages.coercePage(4, 5))
        assertEquals(4, DockPages.coercePage(5, 5))
        assertEquals(0, DockPages.coercePage(4, 1))
    }
}
