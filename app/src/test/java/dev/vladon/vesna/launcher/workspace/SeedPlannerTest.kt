package dev.vladon.vesna.launcher.workspace

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import org.junit.Assert.assertEquals
import org.junit.Test

class SeedPlannerTest {

    private fun app(index: Int) = LauncherApp(
        key = AppKey("pkg$index", "pkg$index.MainActivity"),
        label = "App $index",
    )

    @Test
    fun `dock gets the first apps in order`() {
        val items = SeedPlanner.plan((0 until 30).map(::app))
        val dock = items.filter { it.container == Container.DOCK }
        assertEquals(GridCanvas.DOCK_CAPACITY, dock.size)
        assertEquals((0 until GridCanvas.DOCK_CAPACITY).toList(), dock.map { it.cellIndex })
        assertEquals("pkg0", dock.first().key.packageName)
    }

    @Test
    fun `workspace gets the next page worth of apps`() {
        val items = SeedPlanner.plan((0 until 30).map(::app))
        val workspace = items.filter { it.container == Container.WORKSPACE }
        assertEquals(GridCanvas.DEFAULT.capacity, workspace.size)
        assertEquals((0 until GridCanvas.DEFAULT.capacity).toList(), workspace.map { it.cellIndex })
        // Workspace starts after the dock apps.
        assertEquals(GridCanvas.DOCK_CAPACITY, workspace.first().key.packageName.removePrefix("pkg").toInt())
    }

    @Test
    fun `fewer apps than the dock only fill the dock`() {
        val items = SeedPlanner.plan((0 until 3).map(::app))
        assertEquals(3, items.size)
        assertEquals(items, items.filter { it.container == Container.DOCK })
    }

    @Test
    fun `saved dock width controls bootstrap without losing or hiding apps`() {
        val apps = (0 until 6).map(::app)
        val items = SeedPlanner.plan(apps, dockCapacity = 4)
        val dock = items.filter { it.container == Container.DOCK }
        val workspace = items.filter { it.container == Container.WORKSPACE }

        assertEquals(apps.take(4).map { it.key }, dock.map { it.key })
        assertEquals(listOf(0, 1, 2, 3), dock.map { it.cellIndex })
        assertEquals(apps.drop(4).map { it.key }, workspace.map { it.key })
        assertEquals(listOf(0, 1), workspace.map { it.cellIndex })
        assertEquals(apps.map { it.key }.toSet(), items.map { it.key }.toSet())
        assertEquals(6, items.map { it.key }.distinct().size)
    }

    @Test
    fun `fresh default and wider docks use their first physical page`() {
        val apps = (0 until 6).map(::app)
        val defaultItems = SeedPlanner.plan(apps)
        val defaultDock = defaultItems.filter { it.container == Container.DOCK }
        val defaultWorkspace = defaultItems.filter { it.container == Container.WORKSPACE }

        assertEquals(apps.take(5).map { it.key }, defaultDock.map { it.key })
        assertEquals(listOf(0, 1, 2, 3, 4), defaultDock.map { it.cellIndex })
        assertEquals(apps.drop(5).map { it.key }, defaultWorkspace.map { it.key })

        val widerItems = SeedPlanner.plan(apps, dockCapacity = 8)
        val widerDock = widerItems.filter { it.container == Container.DOCK }
        val widerWorkspace = widerItems.filter { it.container == Container.WORKSPACE }

        assertEquals(apps.map { it.key }, widerDock.map { it.key })
        assertEquals(listOf(0, 1, 2, 3, 4, 5), widerDock.map { it.cellIndex })
        assertEquals(0, widerWorkspace.size)
    }

    @Test
    fun `dock plus one page exactly fits the grid`() {
        val total = GridCanvas.DOCK_CAPACITY + GridCanvas.DEFAULT.capacity
        val items = SeedPlanner.plan((0 until total).map(::app))
        assertEquals(total, items.size)
    }
}
