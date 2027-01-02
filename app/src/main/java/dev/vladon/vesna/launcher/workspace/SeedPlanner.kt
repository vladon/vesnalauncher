package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.LauncherApp

/**
 * Builds the bootstrap layout for a fresh install: the first apps (alphabetical
 * order, as produced by discovery) fill the dock, and selected personal Home apps
 * seed the final workspace row.
 */
object SeedPlanner {

    fun planFresh(
        apps: List<LauncherApp>,
        dockPackageOrder: List<String>,
        grid: GridCanvas = GridCanvas.FIRST_RUN_DEFAULT,
        dockCapacity: Int = DockPages.DEFAULT_CAPACITY,
        personalProfileSerial: Long,
    ): List<WorkspaceItem> = buildList {
        require(dockCapacity in DockPages.MIN_CAPACITY..DockPages.MAX_CAPACITY)
        val personalApps = apps.filter { it.key.userSerial == personalProfileSerial }
        val byPackage = personalApps.associateBy { it.packageName }
        val dockApps = dockPackageOrder.mapNotNull { byPackage[it] }
            .distinctBy { it.packageName }
            .take(dockCapacity)
        dockApps.forEachIndexed { index, app ->
            add(WorkspaceItem(id = 0, key = app.key, container = Container.DOCK, cellIndex = DockPages.globalSlot(0, index, dockCapacity)))
        }
        val dockPackages = dockApps.mapTo(mutableSetOf()) { it.packageName }
        val workspaceApps = listOf("com.google.android.gm", "com.google.android.apps.photos")
            .mapNotNull { byPackage[it] }
            .filterNot { it.packageName in dockPackages }
            .take(grid.capacity)
        workspaceApps.forEachIndexed { cell, app ->
            add(WorkspaceItem(id = 0, key = app.key, container = Container.WORKSPACE, cellIndex = grid.capacity - grid.columns + cell))
        }
    }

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
