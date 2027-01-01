package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPickerFilterTest {

    private data class Row(val widget: String, val provider: String)

    private val labels: (Row) -> Pair<String, String> = { it.widget to it.provider }

    @Test
    fun `recovery requires a verified unavailable work profile and a current personal profile`() {
        val locked = DrawerProfileAccess(
            availableSerials = setOf(0L), complete = false, reportedSerials = setOf(0L, 11L),
            personalSerial = 0L, inventoryComplete = true, workSerial = 11L,
        )
        assertEquals(11L, locked.unavailableWidgetWorkSerial())
        assertEquals(11L, locked.copy(quietSerials = setOf(11L)).unavailableWidgetWorkSerial())
        assertNull(locked.copy(availableSerials = setOf(0L, 11L)).unavailableWidgetWorkSerial())
        assertNull(locked.copy(reportedSerials = setOf(0L)).unavailableWidgetWorkSerial())
        assertNull(locked.copy(inventoryComplete = false).unavailableWidgetWorkSerial())
        assertNull(locked.copy(personalSerial = null).unavailableWidgetWorkSerial())
        assertNull(locked.copy(nonWorkSerials = setOf(11L)).unavailableWidgetWorkSerial())
        assertNull(locked.copy(unidentifiedSerials = setOf(11L)).unavailableWidgetWorkSerial())
        assertNull(locked.copy(legacyOtherSerials = setOf(11L)).unavailableWidgetWorkSerial())
    }

    @Test
    fun `empty query keeps everything`() {
        val all = listOf(Row("Clock", "Google"), Row("Date", "Calendar"))
        assertEquals(all, filterByLabels(all, "", labels))
        assertEquals(all, filterByLabels(all, "   ", labels))
    }

    @Test
    fun `query matches widget or provider case insensitively`() {
        val all = listOf(Row("Clock", "Google"), Row("Date", "Calendar"))
        assertEquals(listOf(all[0]), filterByLabels(all, "clock", labels))
        assertEquals(listOf(all[1]), filterByLabels(all, "CALENDAR", labels))
        assertTrue(filterByLabels(all, "oogle", labels).isEmpty())
    }

    @Test
    fun `a phrase can start at a later word but cannot skip letters`() {
        val rows = listOf(Row("Calendar month view", "Calendar"), Row("Schedule", "Calendar"))
        assertEquals(rows.take(1), filterByLabels(rows, "  MoNtH v ", labels))
        assertEquals(rows.take(1), filterByLabels(rows, "view", labels))
        assertTrue(filterByLabels(rows, "onth", labels).isEmpty())
        assertTrue(filterByLabels(rows, "cal mon", labels).isEmpty())
    }

    @Test
    fun `provider search keeps its differently named widgets and excludes other apps`() {
        val rows = listOf(Row("Clock", "Example Calendar"), Row("Date", "Example Calendar"), Row("Clock", "Other"))
        assertEquals(rows.take(2), filterByLabels(rows, "  example calendar  ", labels))
    }

    @Test
    fun `nonmatching query yields explicit empty list`() {
        val all = listOf(Row("Clock", "Google"))
        assertTrue(filterByLabels(all, "zzOneNoWidgetQA", labels).isEmpty())
    }

    @Test
    fun `provider keys distinguish profiles with the same package`() {
        val personal = WidgetProviderKey(0L, "com.example")
        val work = WidgetProviderKey(10L, "com.example")
        assertTrue(personal != work)
        assertEquals(personal, WidgetProviderKey(0L, "com.example"))
    }

    @Test
    fun `profile filtering isolates duplicate labels across multiple work profiles`() {
        data class ProfileRow(val row: Row, val serial: Long)

        val rows = listOf(
            ProfileRow(Row("Clock", "Example"), 0L),
            ProfileRow(Row("Clock", "Example"), 10L),
            ProfileRow(Row("Clock", "Example"), 11L),
        )
        val personal = filterWidgetProfile(rows, 0L, false) { it.serial }
        val work = filterWidgetProfile(rows, 0L, true) { it.serial }
        assertEquals(listOf(rows[0]), personal)
        assertEquals(rows.drop(1), work)
        assertEquals(personal, filterByLabels(personal, "clock") { it.row.widget to it.row.provider })
        assertEquals(work, filterByLabels(work, "clock") { it.row.widget to it.row.provider })
    }

    @Test
    fun `catalog grouping separates widgets and shortcuts by provider and profile`() {
        val personal = WidgetProviderKey(0L, "com.example")
        val shortcutsOnly = WidgetProviderKey(0L, "com.shortcuts")
        val work = WidgetProviderKey(10L, "com.example")
        val widgets = listOf(personal to "personal widget", work to "work widget")
        val shortcuts = listOf(
            personal to "personal shortcut",
            shortcutsOnly to "shortcut only",
            work to "work shortcut",
        )
        val groups = groupWidgetCatalogEntries(widgets, shortcuts, { it.first }, { it.first })
        assertEquals(listOf(widgets[0]), groups[personal]?.first)
        assertEquals(listOf(shortcuts[0]), groups[personal]?.second)
        assertEquals(emptyList<Pair<WidgetProviderKey, String>>(), groups[shortcutsOnly]?.first)
        assertEquals(listOf(shortcuts[1]), groups[shortcutsOnly]?.second)
        assertEquals(listOf(widgets[1]), groups[work]?.first)
        assertEquals(listOf(shortcuts[2]), groups[work]?.second)
        assertEquals(3, groups.size)
    }

    @Test
    fun `local shortcuts keep one personal provider even without platform entries`() {
        val own = WidgetProviderKey(4L, "example.launcher")
        val work = own.copy(userSerial = 7L)
        fun groups(widgets: List<WidgetProviderKey>) = groupWidgetCatalogEntries(
            widgets, emptyList<WidgetProviderKey>(), { it }, { it }, own,
        )
        assertEquals(setOf(own), groups(emptyList()).keys)
        val mixed = groups(listOf(own, work))
        assertEquals(setOf(own, work), mixed.keys)
        assertEquals(listOf(own), mixed.getValue(own).first)
        assertEquals(listOf(work), mixed.getValue(work).first)
    }

    @Test
    fun `local shortcut search counts only personal matches and never leaks to a same-name provider`() {
        val own = WidgetProviderKey(4L, "example.launcher")
        val screen = LocalShortcutEntry(LocalShortcut.ACTIVITY, "App screen")
        val provider = WidgetCatalogProvider(
            own.packageName, own.userSerial, "Launcher", lazy { null }, emptyList(),
            localShortcuts = listOf(LocalShortcutEntry(LocalShortcut.ACTION, "Action"), screen),
        )
        val providers = listOf(provider, provider.copy(userSerial = 7L), provider.copy(packageName = "other"))
        assertEquals(listOf(provider), filterWidgetCatalog(providers, "", own))
        assertEquals(2, filterWidgetCatalog(providers, "launcher", own).single().shortcutCount)
        val result = filterWidgetCatalog(providers, " SCRe ", own).single()
        assertEquals(listOf(screen), result.localShortcuts)
        assertEquals(1, result.shortcutCount)
        assertTrue(filterWidgetCatalog(providers, "screen", null).isEmpty())
    }

    @Test
    fun `configurable shortcut profile gate fails closed for work and invalid serials`() {
        assertTrue(shortcutConfigProfileAllowed(0, 0))
        assertTrue(shortcutConfigProfileAllowed(4, 4))
        assertTrue(!shortcutConfigProfileAllowed(10, 0))
        assertTrue(!shortcutConfigProfileAllowed(0, 10))
        assertTrue(!shortcutConfigProfileAllowed(-1, -1))
        assertTrue(!shortcutConfigProfileAllowed(Long.MAX_VALUE, 0))
    }

    @Test
    fun `widget binding matches component and profile serial`() {
        assertTrue(widgetBindingMatches("com.example/.Clock", 0L, "com.example/.Clock", 0L))
        assertTrue(!widgetBindingMatches("com.example/.Clock", 0L, "com.example/.Clock", 10L))
        assertTrue(!widgetBindingMatches("com.example/.Clock", 0L, "com.example/.Date", 0L))
    }
}
