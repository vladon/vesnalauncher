package dev.vladon.vesna.launcher.workspace

/** A top-level app or folder placement. Members and dock pins are never reflowed. */
internal class GridPlacement(
    val id: Long,
    val folder: Boolean,
    val oldPage: Int,
    val oldCell: Int,
    val oldX: Float? = null,
    val oldY: Float? = null,
) {
    var page = -1
    var cell = -1
    var exactX: Float? = null
    var exactY: Float? = null
}

/** Plans every destination before Room writes anything. Returns null when it cannot all fit. */
internal fun reflowWorkspaceGrid(
    from: GridCanvas,
    to: GridCanvas,
    pageCount: Int,
    placements: MutableList<GridPlacement>,
    reserved: LongArray = LongArray(MAX_WORKSPACE_PAGES),
    fixed: Map<Int, List<WorkspacePosition>> = emptyMap(),
): Int? {
    if (pageCount !in 1..MAX_WORKSPACE_PAGES) return null
    if (placements.size + reserved.sumOf { it.countOneBits() } + fixed.values.sumOf { it.size } > MAX_WORKSPACE_PAGES * to.capacity) return null
    placements.sortWith(compareBy<GridPlacement> { it.oldPage }.thenBy { it.oldCell }.thenBy { it.folder }.thenBy { it.id })
    val occupied = Array(MAX_WORKSPACE_PAGES) { mutableListOf<WorkspacePosition>() }
    for (page in occupied.indices) {
        val mask = reserved.getOrElse(page) { 0L }
        for (cell in 0 until to.capacity) {
            if (mask and (1L shl cell) != 0L) occupied[page].add(to.position(cell, null, null)!!)
        }
    }
    fun free(page: Int, position: WorkspacePosition): Boolean =
        occupied[page].none { workspaceRectanglesOverlap(it.x, it.y, 1f, 1f, position.x, position.y, 1f, 1f) }

    for ((page, positions) in fixed) {
        if (page !in occupied.indices) return null
        for (position in positions) {
            if (to.cellForPosition(position.x, position.y) == null || !free(page, position)) return null
            occupied[page].add(position)
        }
    }

    fun reserve(placement: GridPlacement, page: Int, cell: Int, x: Float?, y: Float?) {
        val position = to.position(cell, x, y)!!
        occupied[page].add(position)
        placement.page = page
        placement.cell = cell
        placement.exactX = x
        placement.exactY = y
    }

    for (placement in placements) {
        placement.page = -1
        placement.cell = -1
        placement.exactX = null
        placement.exactY = null
        if (placement.oldPage !in occupied.indices) continue
        val position = from.position(placement.oldCell, placement.oldX, placement.oldY) ?: continue
        val cell = to.cellForPosition(position.x, position.y) ?: continue
        if (free(placement.oldPage, position)) {
            reserve(placement, placement.oldPage, cell, placement.oldX, placement.oldY)
        }
    }
    for (placement in placements) {
        if (placement.page >= 0 || placement.oldPage !in occupied.indices) continue
        for (cell in 0 until to.capacity) {
            val position = to.position(cell, null, null)!!
            if (free(placement.oldPage, position)) {
                reserve(placement, placement.oldPage, cell, null, null)
                break
            }
        }
    }
    for (placement in placements) {
        if (placement.page >= 0) continue
        loop@ for (page in occupied.indices) {
            for (cell in 0 until to.capacity) {
                val position = to.position(cell, null, null)!!
                if (free(page, position)) {
                    reserve(placement, page, cell, null, null)
                    break@loop
                }
            }
        }
        if (placement.page < 0) {
            fractional@ for (page in occupied.indices) {
                val xs = (listOf(0f) + occupied[page].flatMap { listOf(it.x - 1f, it.x + 1f) }).distinct().sorted()
                val ys = (listOf(0f) + occupied[page].flatMap { listOf(it.y - 1f, it.y + 1f) }).distinct().sorted()
                for (y in ys) {
                    for (x in xs) {
                        val cell = to.cellForPosition(x, y) ?: continue
                        if (free(page, WorkspacePosition(x, y))) {
                            reserve(placement, page, cell, x, y)
                            break@fractional
                        }
                    }
                }
            }
            if (placement.page >= 0) continue
            if (placements.none { it.oldX != null || it.oldY != null }) return null
            val integerPlacements = placements.map {
                GridPlacement(it.id, it.folder, it.oldPage, it.oldCell)
            }.toMutableList()
            val result = reflowWorkspaceGrid(from, to, pageCount, integerPlacements, reserved, fixed) ?: return null
            for (index in placements.indices) {
                placements[index].page = integerPlacements[index].page
                placements[index].cell = integerPlacements[index].cell
                placements[index].exactX = integerPlacements[index].exactX
                placements[index].exactY = integerPlacements[index].exactY
            }
            return result
        }
    }
    return maxOf(pageCount, (placements.maxOfOrNull { it.page } ?: -1) + 1)
}

internal data class SubgridObstacle(val x: Float, val y: Float, val width: Float, val height: Float)

internal fun planSubgridMove(
    grid: GridCanvas,
    target: WorkspacePosition,
    existing: List<WorkspacePosition>,
    obstacles: List<SubgridObstacle>,
): List<WorkspacePosition>? {
    fun valid(position: WorkspacePosition): Boolean =
        position.x.isFinite() && position.y.isFinite() && grid.cellForPosition(position.x, position.y) != null

    fun overlapsObstacle(position: WorkspacePosition): Boolean = obstacles.any {
        workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, it.x, it.y, it.width, it.height)
    }

    if (!valid(target)) return null
    for (obstacle in obstacles) {
        if (!obstacle.x.isFinite() || !obstacle.y.isFinite() ||
            !obstacle.width.isFinite() || !obstacle.height.isFinite() ||
            obstacle.width <= 0f || obstacle.height <= 0f ||
            obstacle.x < 0f || obstacle.y < 0f ||
            !((obstacle.x + obstacle.width).isFinite()) || !((obstacle.y + obstacle.height).isFinite()) ||
            grid.cellForPosition(maxOf(0f, obstacle.x + obstacle.width - 1f), maxOf(0f, obstacle.y + obstacle.height - 1f)) == null
        ) return null
    }
    for (i in existing.indices) {
        val position = existing[i]
        if (!valid(position) || overlapsObstacle(position)) return null
        for (j in 0 until i) {
            val other = existing[j]
            if (workspaceRectanglesOverlap(position.x, position.y, 1f, 1f, other.x, other.y, 1f, 1f)) return null
        }
    }

    val directions = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1).sortedBy { (dx, dy) ->
        existing.sumOf { position ->
            if (!workspaceRectanglesOverlap(target.x, target.y, 1f, 1f, position.x, position.y, 1f, 1f)) {
                0.0
            } else {
                val displacement = when {
                    dx > 0 -> target.x + 1f - position.x
                    dx < 0 -> target.x - 1f - position.x
                    dy > 0 -> target.y + 1f - position.y
                    else -> target.y - 1f - position.y
                }
                kotlin.math.abs(displacement).toDouble()
            }
        }
    }
    for ((dx, dy) in directions) {
        val positions = (listOf(target) + existing).toMutableList()
        val queue = ArrayDeque<Int>()
        val queued = BooleanArray(positions.size)
        queue.addLast(0)
        queued[0] = true
        var success = true
        while (queue.isNotEmpty() && success) {
            val index = queue.removeFirst()
            queued[index] = false
            val changed = positions[index]
            if (overlapsObstacle(changed)) {
                success = false
                break
            }
            for (otherIndex in positions.indices) {
                if (otherIndex == index) continue
                val other = positions[otherIndex]
                if (!workspaceRectanglesOverlap(changed.x, changed.y, 1f, 1f, other.x, other.y, 1f, 1f)) continue
                if (otherIndex == 0) {
                    success = false
                    break
                }
                val x = when {
                    dx > 0 -> changed.x + 1f
                    dx < 0 -> changed.x - 1f
                    else -> other.x
                }
                val y = when {
                    dy > 0 -> changed.y + 1f
                    dy < 0 -> changed.y - 1f
                    else -> other.y
                }
                val cell = grid.cellForPosition(x, y)
                if (cell == null) {
                    success = false
                    break
                }
                positions[otherIndex] = grid.position(cell, x, y)!!
                if (!queued[otherIndex]) {
                    queue.addLast(otherIndex)
                    queued[otherIndex] = true
                }
            }
        }
        if (success) return positions.drop(1)
    }
    return null
}
