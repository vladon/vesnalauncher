package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.LauncherApp

/**
 * Builds the bootstrap layout for a fresh install: the first apps (alphabetical
 * order, as produced by discovery) fill the dock, the next ones fill the first
 * workspace page.
 */
object SeedPlanner {

    fun plan(
        apps: List<LauncherApp>,
        grid: GridCanvas = GridCanvas.DEFAULT,
        dockCapacity: Int = DockPages.DEFAULT_CAPACITY,
    ): List<WorkspaceItem> = buildList {
        require(dockCapacity in DockPages.MIN_CAPACITY..DockPages.MAX_CAPACITY)
        val dockCount = minOf(apps.size, dockCapacity)
        val workspaceCount = minOf(apps.size - dockCount, grid.capacity)
        repeat(dockCount) { index ->
            val app = apps[index]
            add(WorkspaceItem(id = 0, key = app.key, container = Container.DOCK, cellIndex = DockPages.globalSlot(0, index, dockCapacity)))
        }
        repeat(workspaceCount) { cell ->
            val app = apps[dockCount + cell]
            add(WorkspaceItem(id = 0, key = app.key, container = Container.WORKSPACE, cellIndex = cell))
        }
    }
}
