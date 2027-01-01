package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.data.DrawerTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerAppGroupsTest {
    private val app = AppKey("example.app", "example.app.Main", 1)
    private val work = app.copy(userSerial = 2)
    private val other = AppKey("example.other", "example.other.Main", 1)

    @Test
    fun choosingAppsDoesNotRemoveFolderMembershipOrChangeAnotherProfile() {
        val folder = DrawerFolder(id = "projects", title = "Projects", includedApps = listOf(app, work))
        val original = DrawerGroups(folders = DrawerGroups().folders + folder)
            .withMainTabOverride(work, false)
        val updated = requireNotNull(applyDrawerGroupDraft(original, app, emptyList(),
            mainTouched = true, mainInitialOverride = null, mainDesired = true))
        assertEquals(listOf(app, work), updated.folders.single { it.id == folder.id }.includedApps)
        assertEquals(mapOf(app to true, work to false), updated.mainTabOverrides)
        assertEquals(listOf(app), updated.mainTabApps(listOf(app, work), updated.cachedAutoMembers()))
    }

    @Test
    fun appsCanBeUncheckedWithoutAnyOtherGroup() {
        val original = DrawerGroups()
        val updated = requireNotNull(applyDrawerGroupDraft(original, app, emptyList(),
            mainTouched = true, mainInitialOverride = null, mainDesired = false))
        assertTrue(updated.mainTabApps(listOf(app), updated.cachedAutoMembers()).isEmpty())
        assertTrue(updated.enabledFolders().isEmpty())
        assertTrue(updated.tabs.isEmpty())
    }

    @Test
    fun smartFolderEditPreservesOtherInclusionsAndExclusions() {
        val defaults = DrawerGroups()
        val category = DrawerSmartCategory.GAMES
        val smart = defaults.folders.single { it.smartCategory == category }
            .copy(enabled = true, includedApps = listOf(other), excludedApps = listOf(work))
        val original = defaults.copy(
            folders = defaults.folders.map { if (it.id == smart.id) smart else it },
            autoMembers = mapOf(category to listOf(app, work)),
        )
        val choice = DrawerGroupChoice(smart.id, "Games", tab = false, initial = true,
            automatic = true, selected = false)
        val updated = requireNotNull(applyDrawerGroupDraft(original, app, listOf(choice)))
        val folder = updated.folders.single { it.id == smart.id }
        assertEquals(listOf(other), folder.includedApps)
        assertEquals(listOf(work, app), folder.excludedApps)
        assertEquals(original.autoMembers, updated.autoMembers)
    }

    @Test
    fun pendingCreationAndMembershipAreOneTransformationAndCancelChangesNothing() {
        val original = DrawerGroups()
        val pending = DrawerGroupChoice("new-folder", "Projects", tab = false, created = true,
            keep = false, selected = true)
        assertTrue(original.folders.none { it.id == pending.id })
        val updated = requireNotNull(applyDrawerGroupDraft(original, app, listOf(pending)))
        val created = updated.folders.single { it.id == pending.id }
        assertEquals(listOf(app), created.includedApps)
        assertFalse(created.keepAppsInMain)
        assertTrue(updated.mainTabApps(listOf(app), updated.cachedAutoMembers()).isEmpty())
        assertTrue(original.folders.none { it.id == pending.id })
    }

    @Test
    fun newTabKeepsTheActivityInMainWhenRequested() {
        val original = DrawerGroups()
        val pending = DrawerGroupChoice("new-tab", "Work", tab = true, created = true,
            keep = true, selected = true)
        val updated = requireNotNull(applyDrawerGroupDraft(original, app, listOf(pending)))
        val tab = updated.tabs.single { it.id == pending.id }
        assertEquals(listOf(app), tab.apps)
        assertTrue(tab.keepAppsInMain)
        assertEquals(listOf(app), updated.mainTabApps(listOf(app), updated.cachedAutoMembers()))
        assertTrue(original.tabs.isEmpty())
    }

    @Test
    fun exclusiveTabBlocksOnlyItsOwnActivityUntilRemoved() {
        val exclusive = DrawerTab(id = "exclusive", title = "Exclusive", keepAppsInMain = false, apps = listOf(app))
        val shared = DrawerTab(id = "shared", title = "Shared", keepAppsInMain = true, apps = listOf(app, work))
        val groups = DrawerGroups(tabs = listOf(exclusive, shared))
        assertFalse(groups.canAddToAnotherTab(app))
        assertTrue(groups.canAddToAnotherTab(work))
        val remove = DrawerGroupChoice(exclusive.id, exclusive.title, tab = true, initial = true, selected = false)
        val updated = requireNotNull(applyDrawerGroupDraft(groups, app, listOf(remove)))
        assertTrue(updated.canAddToAnotherTab(app))
        assertEquals(shared, updated.tabs.single { it.id == shared.id })
    }

    @Test
    fun staleMembershipOrMainOverrideIsRejectedWithoutOverwriting() {
        val tab = DrawerTab(id = "tab", title = "Tab", apps = listOf(app))
        val current = DrawerGroups(tabs = listOf(tab)).withMainTabOverride(app, false)
        val staleChoice = DrawerGroupChoice(tab.id, tab.title, tab = true, initial = false, selected = true)
        assertNull(applyDrawerGroupDraft(current, app, listOf(staleChoice)))
        assertNull(applyDrawerGroupDraft(current, app, emptyList(), mainTouched = true,
            mainInitialOverride = null, mainDesired = true))
        assertEquals(listOf(app), current.tabs.single().apps)
        assertEquals(false, current.mainTabOverrides[app])
    }

    @Test
    fun shortcutCannotBeAddedAsAnActivityOverride() {
        assertNull(applyDrawerGroupDraft(DrawerGroups(), app.copy(shortcutId = "action"), emptyList(),
            mainTouched = true, mainDesired = false))
    }
}
