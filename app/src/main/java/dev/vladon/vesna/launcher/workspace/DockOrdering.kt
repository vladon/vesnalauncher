package dev.vladon.vesna.launcher.workspace

object DockOrdering {
    fun <T> insertAt(
        slots: Map<Int, T>,
        id: T,
        target: Int,
        capacity: Int,
        pageCount: Int
    ): Map<Int, T>? {
        if (target < 0 || capacity !in 1..DockPages.MAX_CAPACITY || pageCount <= 0) return null
        val page = DockPages.pageOf(target)
        val column = DockPages.columnOf(target)
        if (page !in 0 until pageCount || column !in 0 until capacity) return null

        val result = slots.toMutableMap()
        result.entries.removeAll { it.value == id }
        if (!result.containsKey(target)) {
            result[target] = id
            return result
        }

        val pageStart = target - column
        var nearestVacancy: Int? = null
        var nearestDistance = Int.MAX_VALUE
        for (col in 0 until capacity) {
            if (!result.containsKey(pageStart + col)) {
                val distance = kotlin.math.abs(col - column)
                if (distance < nearestDistance ||
                    (distance == nearestDistance && col > (nearestVacancy ?: -1))
                ) {
                    nearestVacancy = col
                    nearestDistance = distance
                }
            }
        }
        val vacancy = nearestVacancy ?: return null

        if (vacancy > column) {
            for (col in vacancy downTo column + 1) {
                result[pageStart + col] = result.getValue(pageStart + col - 1)
            }
        } else {
            for (col in vacancy until column) {
                result[pageStart + col] = result.getValue(pageStart + col + 1)
            }
        }
        result[target] = id
        return result
    }
}
