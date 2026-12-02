package dev.vladon.vesna.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Page arithmetic of the horizontal folder pager (#133). */
class FolderPagingTest {
    @Test
    fun `fling advances one page and clamps at both ends`() {
        // 24 members, 8 per page: pages start at 0, 8, 16.
        assertEquals(8, FolderPaging.targetPosition(0, 8, forward = true, itemCount = 24))
        assertEquals(16, FolderPaging.targetPosition(8, 8, forward = true, itemCount = 24))
        // Forward from the last page stays on it (never leaves the folder).
        assertEquals(16, FolderPaging.targetPosition(16, 8, forward = true, itemCount = 24))
        // Backward from the first page stays on it.
        assertEquals(0, FolderPaging.targetPosition(0, 8, forward = false, itemCount = 24))
        assertEquals(8, FolderPaging.targetPosition(16, 8, forward = false, itemCount = 24))
    }

    @Test
    fun `partial last page clamps inside the list`() {
        // 20 members, 8 per page: last page starts at 16 and holds 4 members.
        assertEquals(16, FolderPaging.targetPosition(12, 8, forward = true, itemCount = 20))
        assertEquals(16, FolderPaging.snapPosition(19, 8, itemCount = 20)!!)
    }

    @Test
    fun `settling snaps to the nearest page start`() {
        assertEquals(8, FolderPaging.snapPosition(11, 8, itemCount = 24))
        assertEquals(16, FolderPaging.snapPosition(12, 8, itemCount = 24))
        assertEquals(0, FolderPaging.snapPosition(3, 8, itemCount = 24))
        assertNull(FolderPaging.snapPosition(16, 8, itemCount = 24))
        assertNull(FolderPaging.snapPosition(0, 8, itemCount = 24))
    }

    @Test
    fun `ltr rows read left-to-right`() {
        // 2 columns, 100 px cells, 400 px viewport.
        assertEquals(0, FolderPaging.cellLeft(0, 0, 2, 100, 0, 400, rtl = false))
        assertEquals(100, FolderPaging.cellLeft(0, 1, 2, 100, 0, 400, rtl = false))
        assertEquals(300, FolderPaging.cellLeft(1, 2, 2, 100, 100, 400, rtl = false))
    }

    @Test
    fun `rtl rows read right-to-left and pages advance from the left`() {
        assertEquals(300, FolderPaging.cellLeft(0, 0, 2, 100, 0, 400, rtl = true))
        assertEquals(200, FolderPaging.cellLeft(0, 1, 2, 100, 0, 400, rtl = true))
        // The second row wraps back to the right edge.
        assertEquals(300, FolderPaging.cellLeft(0, 2, 2, 100, 0, 400, rtl = true))
        // Page 1 fills the viewport once scrolled into it.
        assertEquals(100, FolderPaging.cellLeft(1, 0, 2, 100, 200, 400, rtl = true))
        assertEquals(0, FolderPaging.cellLeft(1, 1, 2, 100, 200, 400, rtl = true))
    }

    @Test
    fun `degenerate geometry is safe`() {
        assertEquals(0, FolderPaging.targetPosition(5, 0, forward = true, itemCount = 24))
        assertEquals(0, FolderPaging.targetPosition(5, 8, forward = true, itemCount = 0))
        assertNull(FolderPaging.snapPosition(5, 0, itemCount = 24))
    }
}
