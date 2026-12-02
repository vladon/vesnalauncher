package dev.vladon.vesna.launcher.ui

/**
 * Pure page arithmetic for the horizontal folder pager (#133). Pages are
 * [itemsPerPage]-sized runs of adapter positions; a fling advances one page in
 * the fling direction and a settling gesture snaps to the nearest page start.
 */
internal object FolderPaging {

    /**
     * The visual left edge of a page cell. LTR lays pages left-to-right and
     * reads each row left-to-right; RTL mirrors both — page 0 fills the right
     * edge of the viewport and each row reads right-to-left (#133 RTL follow-up).
     */
    fun cellLeft(
        page: Int,
        within: Int,
        columns: Int,
        cellWidth: Int,
        offset: Int,
        viewport: Int,
        rtl: Boolean,
    ): Int = if (rtl) {
        viewport - page * viewport + offset - (within % columns + 1) * cellWidth
    } else {
        page * viewport + (within % columns) * cellWidth - offset
    }

    /** The adapter position a page advance lands on, clamped inside the list. */
    fun targetPosition(firstVisible: Int, itemsPerPage: Int, forward: Boolean, itemCount: Int): Int {
        if (itemsPerPage <= 0 || itemCount <= 0) return 0
        val page = firstVisible / itemsPerPage + if (forward) 1 else -1
        val lastPage = (itemCount - 1) / itemsPerPage
        return (page.coerceIn(0, lastPage)) * itemsPerPage
    }

    /** The nearest page-start position to settle on, or null when already aligned. */
    fun snapPosition(firstVisible: Int, itemsPerPage: Int, itemCount: Int): Int? {
        if (itemsPerPage <= 0 || itemCount <= 0) return null
        val aligned = (Math.round(firstVisible.toFloat() / itemsPerPage) * itemsPerPage)
            .coerceIn(0, itemCount - 1)
        return aligned.takeIf { it != firstVisible }
    }
}
