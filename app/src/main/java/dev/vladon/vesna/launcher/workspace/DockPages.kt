package dev.vladon.vesna.launcher.workspace

/** Stable physical dock coordinates, independent of the current visible width. */
object DockPages {

    const val MAX_PAGES = 5
    const val DEFAULT_PAGE_COUNT = 1
    const val LEGACY_DEFAULT_PAGE_COUNT = 2

    const val MIN_CAPACITY = 2

    const val MAX_CAPACITY = 8

    /** The shipped default: five favorite slots per page. */
    const val DEFAULT_CAPACITY = GridCanvas.DOCK_CAPACITY

    /** Slots a [capacityPerPage]-slot dock offers across all of its pages. */
    fun totalCapacity(capacityPerPage: Int, pageCount: Int = DEFAULT_PAGE_COUNT): Int =
        capacityPerPage * pageCount

    /** Coerces a raw preference value into the supported capacity range. */
    fun coerce(capacity: Int): Int = capacity.coerceIn(MIN_CAPACITY, MAX_CAPACITY)

    fun coercePage(page: Int, pageCount: Int): Int =
        page.coerceIn(0, pageCount.coerceIn(1, MAX_PAGES) - 1)

    /** Stable physical slot behind a page-local column. */
    fun globalSlot(page: Int, localColumn: Int, capacityPerPage: Int): Int {
        require(page in 0 until MAX_PAGES && localColumn in 0 until capacityPerPage)
        return page * MAX_CAPACITY + localColumn
    }

    fun pageOf(slot: Int): Int = slot / MAX_CAPACITY
    fun columnOf(slot: Int): Int = slot % MAX_CAPACITY
}
