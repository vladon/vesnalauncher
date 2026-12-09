package dev.vladon.vesna.launcher.settings

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.DRAWER_APPS_TAB_ID
import dev.vladon.vesna.launcher.data.DRAWER_WORK_TAB_ID
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerSmartCategory
import dev.vladon.vesna.launcher.data.DrawerTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerGroupsEditingTest {
    private val personal = AppKey("example.calendar", "Main", 10)
    private val work = personal.copy(userSerial = 11)
    private val unavailable = AppKey("missing.app", "Main", 11)
    private val other = AppKey("example.other", "Main", 10)

    @Test
    fun editingVisibleSelectionsPreservesUnavailableAndOtherProfileKeys() {
        val folder = DrawerFolder(title = "Empty")
        val tab = DrawerTab(title = "Team", apps = listOf(personal, work, unavailable), folderIds = listOf(folder.id))
        val groups = DrawerGroups().addingFolder(folder).addingTab(tab)
            .withTabApp(tab.id, personal, false)
            .withTabApp(tab.id, other, true)
        assertEquals(listOf(work, unavailable, other), groups.tabs.single().apps)
        assertEquals(listOf(folder.id), groups.tabs.single().folderIds)
        val withoutFolder = groups.withTabFolder(tab.id, folder.id, false)
        assertTrue(withoutFolder.tabs.single().folderIds.isEmpty())
        assertEquals(groups.tabs.single().apps, withoutFolder.tabs.single().apps)
        assertEquals(emptyList<AppKey>(), groups.folders.first { it.id == folder.id }.includedApps)
    }

    @Test
    fun exclusiveTabClaimsHideOnlyThatProfileWhileExistingSelectionsRemainEditable() {
        val first = DrawerTab(title = "Exclusive", apps = listOf(personal, unavailable))
        val second = DrawerTab(title = "Other", apps = listOf(work))
        val groups = DrawerGroups().addingTab(first).addingTab(second)
        assertEquals(listOf(work), groups.withTabApp(second.id, personal, true).tabs.last().apps)
        assertEquals(listOf(work), groups.withTabApp(second.id, unavailable, true).tabs.last().apps)

        val previouslySelected = groups.copy(tabs = groups.tabs.map {
            if (it.id == second.id) it.copy(apps = it.apps + personal) else it
        })
        assertEquals(listOf(work), previouslySelected.withTabApp(second.id, personal, false).tabs.last().apps)
        assertEquals(listOf(personal, unavailable), previouslySelected.tabs.first().apps)
    }

    @Test
    fun keepInMainTabCanBeSelectedAgainButExclusiveGroupRemovesItFromMain() {
        val keeping = DrawerTab(title = "Keeping", keepAppsInMain = true, apps = listOf(personal))
        val exclusive = DrawerTab(title = "Exclusive")
        val groups = DrawerGroups().addingTab(keeping).addingTab(exclusive)
            .withTabApp(exclusive.id, personal, true)
        assertEquals(listOf(personal), groups.tabs.first().apps)
        assertEquals(listOf(personal), groups.tabs.last().apps)
        assertEquals(listOf(work), groups.mainTabApps(listOf(personal, work), emptyMap()))
    }

    @Test
    fun smartOverridesRemainExplicitAcrossCatalogueChangesAndConversion() {
        val category = DrawerSmartCategory.GAMES
        val folderId = category.folderId
        val tab = DrawerTab(title = "Team", apps = listOf(unavailable), folderIds = listOf(folderId))
        val groups = DrawerGroups().addingTab(tab)
            .withFolderApp(folderId, personal, false)
            .withFolderApp(folderId, work, true)
        val baseline = mapOf(category to listOf(personal, work))
        assertEquals(listOf(work), groups.folderApps(folderId, baseline))
        assertEquals(listOf(work), groups.folderApps(folderId, mapOf(category to emptyList())))
        val converted = groups.convertingFolderToTab(folderId, baseline, "Games")
        assertEquals(listOf(unavailable, work), converted.tabs.first().apps)
        assertTrue(converted.tabs.first().folderIds.isEmpty())
        assertEquals(listOf(work), converted.tabs.last().apps)
        assertFalse(converted.folders.any { it.id == folderId })
    }

    @Test
    fun smartFolderEditsKeepUnavailableExplicitOverrides() {
        val id = DrawerSmartCategory.SOCIAL.folderId
        val groups = DrawerGroups().let { current ->
            current.copy(folders = current.folders.map {
                if (it.id == id) it.copy(includedApps = listOf(unavailable), excludedApps = listOf(work)) else it
            })
        }.withFolderApp(id, personal, false).withFolderApp(id, other, true)
        val folder = groups.folders.first { it.id == id }
        assertEquals(listOf(unavailable, other), folder.includedApps)
        assertEquals(listOf(work, personal), folder.excludedApps)
        assertEquals(listOf(unavailable, other), groups.folderApps(id, mapOf(DrawerSmartCategory.SOCIAL to listOf(personal, work))))
    }

    @Test
    fun removingAReferencedFolderAndReorderingTabsPreservesRemainingSelections() {
        val folder = DrawerFolder(title = "Tools", includedApps = listOf(work))
        val tab = DrawerTab(title = "Team", apps = listOf(personal, unavailable), folderIds = listOf(folder.id))
        val groups = DrawerGroups().addingFolder(folder).addingTab(tab)
            .reorderingTabs(listOf(tab.id, DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID))
            .removingFolder(folder.id)
        assertEquals(listOf(tab.id, DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), groups.orderedTabIds)
        assertEquals(listOf(personal, unavailable), groups.tabs.single().apps)
        assertTrue(groups.tabs.single().folderIds.isEmpty())
        assertTrue(groups.withTabFolder(tab.id, folder.id, true).tabs.single().folderIds.isEmpty())
        assertEquals(listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), groups.removingTab(tab.id).orderedTabIds)
    }
}
