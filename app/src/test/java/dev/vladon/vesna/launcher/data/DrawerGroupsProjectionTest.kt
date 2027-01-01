package dev.vladon.vesna.launcher.data

import dev.vladon.vesna.launcher.apps.AppKey
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerGroupsProjectionTest {
    private val personal = AppKey("example.calendar", "Main", 10)
    private val work = personal.copy(userSerial = 11)
    private val shortcut = personal.copy(shortcutId = "new-event")
    private val unavailable = AppKey("missing.app", "Main", 11)
    private val other = AppKey("other.app", "Main", 10)

    @Test
    fun defaultTabsAndSmartFoldersHaveStableIdentities() {
        val groups = DrawerGroups()
        assertEquals(listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), groups.orderedTabIds)
        assertEquals(DrawerSmartCategory.entries.map { it.folderId }, groups.folders.map { it.id })
        assertEquals(DrawerSmartCategory.entries, groups.folders.map { it.smartCategory })
        assertTrue(groups.smartFoldersEnabled)
        assertFalse(groups.folders.any { it.enabled })
        groups.validate()
    }

    @Test
    fun unnamedTabsKeepDistinctMembershipAndIdentityWhenReorderedOrRemoved() {
        val first = DrawerTab(id = "tab:first", title = "", apps = listOf(personal))
        val second = DrawerTab(id = "tab:second", title = "", apps = listOf(work))
        val groups = DrawerGroups().addingTab(first).addingTab(second)
            .reorderingTabs(listOf(second.id, DRAWER_APPS_TAB_ID, first.id, DRAWER_WORK_TAB_ID))

        assertEquals(listOf(second.id, first.id), groups.tabs.map { it.id })
        assertEquals(listOf(work), groups.tabApps(second.id, emptyMap()))
        assertEquals(listOf(personal), groups.tabApps(first.id, emptyMap()))
        val remaining = groups.removingTab(first.id)
        assertEquals(listOf(second.id, DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), remaining.orderedTabIds)
        assertEquals(listOf(second), remaining.tabs)
        assertEquals(listOf(work), remaining.tabApps(second.id, emptyMap()))
        assertThrows(IllegalArgumentException::class.java) { remaining.addingTab(second) }
        assertThrows(IllegalArgumentException::class.java) {
            remaining.addingTab(DrawerTab(id = DRAWER_APPS_TAB_ID, title = ""))
        }
    }

    @Test
    fun unnamedFoldersKeepNestedMembershipAndRemainIndependentlyEditable() {
        val child = DrawerFolder(id = "folder:child", title = "", includedApps = listOf(work))
        val parent = DrawerFolder(id = "folder:parent", title = "", includedApps = listOf(personal), folderIds = listOf(child.id))
        val tab = DrawerTab(id = "tab:folders", title = "", folderIds = listOf(parent.id))
        val groups = DrawerGroups().addingFolder(child).addingFolder(parent).addingTab(tab)
        assertEquals(listOf(personal, work), groups.tabApps(tab.id, emptyMap()))
        assertEquals(listOf(DrawerFolderMember.Folder(child.id), DrawerFolderMember.App(personal)),
            groups.folderMembers(parent.id, emptyMap()))

        val renamed = groups.copy(folders = groups.folders.map { if (it.id == parent.id) it.copy(title = "Renamed") else it })
        renamed.validate()
        val unnamedAgain = renamed.copy(folders = renamed.folders.map { if (it.id == parent.id) it.copy(title = "") else it })
        unnamedAgain.validate()
        val removed = unnamedAgain.removingFolder(child.id)
        assertEquals(listOf(personal), removed.tabApps(tab.id, emptyMap()))
        assertEquals(emptyList<String>(), removed.folders.first { it.id == parent.id }.folderIds)
        assertThrows(IllegalArgumentException::class.java) {
            groups.addingFolder(DrawerFolder(id = "folder:null", title = null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            groups.copy(folders = groups.folders.map {
                if (it.smartCategory == DrawerSmartCategory.GAMES) it.copy(title = "") else it
            }).validate()
        }
    }

    @Test
    fun masterSwitchProjectsSmartFoldersWithoutDiscardingSavedMembershipOrCustomGroups() {
        val defaults = DrawerGroups()
        val gamesId = DrawerSmartCategory.GAMES.folderId
        val foodId = DrawerSmartCategory.FOOD.folderId
        val custom = DrawerFolder(id = "folder:custom", title = "Custom", includedApps = listOf(other))
        val tab = DrawerTab(id = "tab:custom", title = "Tab", folderIds = listOf(gamesId, foodId, custom.id))
        val initial = defaults.copy(folders = defaults.folders.map {
            when (it.id) {
                gamesId -> it.copy(title = "Arcade", enabled = true, includedApps = listOf(personal, unavailable), excludedApps = listOf(work))
                foodId -> it.copy(enabled = true)
                else -> it
            }
        } + custom).addingTab(tab)
        val discovered = mapOf(
            DrawerSmartCategory.GAMES to listOf(personal, work),
            DrawerSmartCategory.FOOD to emptyList(),
        )
        assertEquals(initial, initial.withSmartFoldersEnabled(true))
        assertEquals(listOf(gamesId, foodId, custom.id), initial.tabContents(tab.id).folders.map { it.id })

        val off = initial.withSmartFoldersEnabled(false)
        assertEquals(initial.copy(smartFoldersEnabled = false), off)
        assertEquals(listOf(custom.id), off.enabledFolders().map { it.id })
        assertEquals(listOf(custom.id), off.tabContents(tab.id).folders.map { it.id })
        assertEquals(listOf(other), off.tabApps(tab.id, emptyMap()))
        assertEquals(listOf(personal, work), off.mainTabApps(listOf(personal, work, other), emptyMap()))
        assertEquals(listOf(personal, unavailable), off.folderApps(gamesId, discovered))
        assertEquals(off, off.withSmartFoldersEnabled(false))

        val on = off.withSmartFoldersEnabled(true)
        assertTrue(on.smartFoldersEnabled)
        assertTrue(on.folders.filter { it.smartCategory != null }.none { it.enabled })
        assertEquals(custom, on.folders.single { it.id == custom.id })
        assertEquals(initial.tabs, on.tabs)
        assertEquals(initial.folders.single { it.id == gamesId }.copy(enabled = false), on.folders.single { it.id == gamesId })
        assertEquals(listOf(personal, work), on.mainTabApps(listOf(personal, work, other), emptyMap()))
        val reenabled = on.copy(folders = on.folders.map { if (it.id == gamesId) it.copy(enabled = true) else it })
        assertEquals(reenabled, reenabled.withSmartFoldersEnabled(true))
    }

    @Test
    fun smartMembershipUsesExactKeysAndExclusionsWin() {
        val category = DrawerSmartCategory.GAMES
        val defaults = DrawerGroups()
        val smart = defaults.folders.first { it.smartCategory == category }.copy(
            enabled = true,
            includedApps = listOf(work, unavailable),
            excludedApps = listOf(work),
        )
        val groups = defaults.copy(folders = defaults.folders.map { if (it.id == smart.id) smart else it })
        val discovered = mapOf(category to listOf(personal, work, shortcut, personal))
        assertThrows(IllegalArgumentException::class.java) { groups.folderApps(smart.id, emptyMap()) }
        assertEquals(listOf(personal, shortcut, unavailable), groups.folderApps(smart.id, discovered))
        assertEquals(listOf(work, other), groups.mainTabApps(listOf(personal, work, shortcut, other), discovered))

        val disabled = groups.copy(folders = groups.folders.map { if (it.id == smart.id) it.copy(enabled = false) else it })
        assertEquals(listOf(personal, shortcut, unavailable), disabled.folderApps(smart.id, discovered))
        assertEquals(listOf(personal, work, shortcut, other), disabled.mainTabApps(listOf(personal, work, shortcut, other), discovered))
    }

    @Test
    fun tabsResolveEnabledFolderReferencesAndDeduplicateWithoutChangingSavedKeys() {
        val folder = DrawerFolder(title = "Selected", includedApps = listOf(personal, work))
        val disabled = DrawerFolder(title = "Off", enabled = false, includedApps = listOf(other))
        val keep = DrawerTab(title = "Keep", keepAppsInMain = true, apps = listOf(personal, unavailable))
        val move = DrawerTab(title = "Move", apps = listOf(personal, shortcut), folderIds = listOf(folder.id, disabled.id))
        val groups = DrawerGroups(tabs = listOf(keep, move), folders = DrawerGroups().folders + listOf(folder, disabled))
        groups.validate()

        assertEquals(listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID, keep.id, move.id), groups.orderedTabIds)
        assertEquals(listOf(folder), groups.tabContents(move.id).folders)
        assertEquals(listOf(personal, shortcut, work), groups.tabApps(move.id, emptyMap()))
        assertEquals(listOf(other), groups.mainTabApps(listOf(personal, work, shortcut, other), emptyMap()))
        assertEquals(listOf(personal, unavailable), groups.tabContents(keep.id).apps)
    }

    @Test
    fun mainTabOverridesUseExactActivityKeysWithoutChangingGroupsOrOrder() {
        val alternate = personal.copy(className = "Other")
        val absent = AppKey("missing.app", "Main", 42)
        val first = DrawerFolder(id = "first", title = "First", includedApps = listOf(personal, work))
        val second = DrawerFolder(id = "second", title = "Second", keepAppsInMain = true, includedApps = listOf(personal, other))
        val tab = DrawerTab(id = "tab", title = "Tab", apps = listOf(personal, alternate), folderIds = listOf(second.id))
        val groups = DrawerGroups(folders = listOf(first, second)).addingTab(tab)
        val available = listOf(other, shortcut, work, alternate, personal)
        assertEquals(listOf(shortcut), groups.mainTabApps(available, emptyMap()))

        val overridden = groups.withMainTabOverride(personal, true)
            .withMainTabOverride(work, true)
            .withMainTabOverride(other, false)
            .withMainTabOverride(absent, true)
        assertEquals(listOf(shortcut, work, personal), overridden.mainTabApps(available, emptyMap()))
        assertEquals(listOf(shortcut, work, alternate, personal), overridden.mainTabApps(available, emptyMap(), customTabsVisible = false))
        assertEquals(groups.tabs, overridden.tabs)
        assertEquals(groups.folders, overridden.folders)
        assertEquals(groups.orderedTabIds, overridden.orderedTabIds)
        assertEquals(listOf(personal, alternate, other), overridden.tabApps(tab.id, emptyMap()))
        assertEquals(setOf(10L, 11L, 42L), overridden.requiredProfileSerials())

        val reset = overridden.withMainTabOverride(personal, null)
            .withMainTabOverride(work, null)
            .withMainTabOverride(other, null)
            .withMainTabOverride(absent, null)
        assertEquals(groups, reset)
        assertEquals(listOf(shortcut), reset.mainTabApps(available, emptyMap()))
    }

    @Test
    fun mainTabOverridesApplyAfterSmartDiscoveryAndKeepShortcutIdentitySeparate() {
        val games = DrawerSmartCategory.GAMES
        val defaults = DrawerGroups()
        val groups = defaults.copy(folders = defaults.folders.map {
            if (it.smartCategory == games) it.copy(enabled = true) else it
        })
        val discovered = mapOf(games to listOf(personal, shortcut))
        val available = listOf(other, personal, shortcut, work)
        val overridden = groups.withMainTabOverride(personal, true).withMainTabOverride(work, false)
        assertEquals(listOf(other, personal), overridden.mainTabApps(available, discovered))
        assertEquals(listOf(personal, shortcut), overridden.folderApps(games.folderId, discovered))
        assertEquals(listOf(other, work), overridden.withMainTabOverride(personal, null)
            .withMainTabOverride(work, null).mainTabApps(available, discovered))
    }

    @Test
    fun mainTabOverridesRejectShortcutsLegacyAndIncompleteActivityKeys() {
        val groups = DrawerGroups()
        val invalid = listOf(
            shortcut, personal.copy(legacyId = "legacy"),
            personal.copy(packageName = ""), personal.copy(className = " "),
            personal.copy(userSerial = -1),
        )
        invalid.forEach { key ->
            for (visible in listOf(true, false, null)) {
                assertThrows(IllegalArgumentException::class.java) { groups.withMainTabOverride(key, visible) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                groups.copy(mainTabOverrides = mapOf(key to true)).validate()
            }
        }
    }

    @Test
    fun selectorMergePreservesUnavailableProfilesAndShortcutIdentities() {
        assertEquals(
            listOf(work, shortcut, unavailable, other),
            mergeVisibleAppSelection(listOf(personal, work, shortcut, unavailable), listOf(personal, other), listOf(other)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            mergeVisibleAppSelection(listOf(personal, work, shortcut, unavailable), listOf(personal, other), listOf(work))
        }
    }

    @Test
    fun conversionPreservesIdOrderUnavailableMembersAndOtherReferences() {
        val folder = DrawerFolder(title = "Projects", keepAppsInMain = true, includedApps = listOf(personal, unavailable, shortcut))
        val remaining = DrawerFolder(title = "Another", includedApps = listOf(other))
        val first = DrawerTab(title = "First", apps = listOf(personal, work), folderIds = listOf(folder.id, remaining.id))
        val second = DrawerTab(title = "Second", folderIds = listOf(folder.id))
        val initial = DrawerGroups(tabs = listOf(first, second), folders = DrawerGroups().folders + listOf(folder, remaining))
        val result = initial.convertingFolderToTab(folder.id, emptyMap())
        result.validate()

        assertEquals(listOf(first.id, second.id, folder.id), result.tabs.map { it.id })
        assertEquals(listOf(personal, work, unavailable, shortcut), result.tabs[0].apps)
        assertEquals(listOf(remaining.id), result.tabs[0].folderIds)
        assertEquals(listOf(personal, unavailable, shortcut), result.tabs[1].apps)
        assertEquals(emptyList<String>(), result.tabs[1].folderIds)
        assertEquals(DrawerTab(title = "Projects", id = folder.id, keepAppsInMain = true, apps = folder.includedApps), result.tabs[2])
        assertFalse(result.folders.any { it.id == folder.id })
        assertEquals(listOf(personal, work, unavailable, shortcut, other), result.tabApps(first.id, emptyMap()))
    }

    @Test
    fun builtinsAndCustomTabsCanBeSafelyReorderedAddedRemovedAndConverted() {
        val folder = DrawerFolder(title = "Folder", id = "folder:one", includedApps = listOf(work))
        val first = DrawerTab(title = "First", id = "tab:first", apps = listOf(personal), folderIds = listOf(folder.id))
        val second = DrawerTab(title = "Second", id = "tab:second", apps = listOf(work), folderIds = listOf(folder.id))
        val third = DrawerTab(title = "Third", id = "tab:third")
        val initial = DrawerGroups().addingFolder(folder).addingTab(first).addingTab(second)
        assertEquals(listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID, first.id, second.id), initial.orderedTabIds)
        val reordered = initial.reorderingTabs(listOf(DRAWER_WORK_TAB_ID, first.id, DRAWER_APPS_TAB_ID, second.id))
        assertEquals(listOf(first.id, second.id), reordered.tabs.map { it.id })
        val inserted = reordered.addingTab(third, 2)
        assertEquals(listOf(DRAWER_WORK_TAB_ID, first.id, third.id, DRAWER_APPS_TAB_ID, second.id), inserted.orderedTabIds)
        assertEquals(listOf(first.id, third.id, second.id), inserted.tabs.map { it.id })
        val removed = inserted.removingTab(first.id)
        assertEquals(listOf(DRAWER_WORK_TAB_ID, third.id, DRAWER_APPS_TAB_ID, second.id), removed.orderedTabIds)
        assertEquals(listOf(third.id, second.id), removed.tabs.map { it.id })
        val converted = removed.convertingFolderToTab(folder.id, emptyMap())
        assertEquals(listOf(DRAWER_WORK_TAB_ID, third.id, DRAWER_APPS_TAB_ID, second.id, folder.id), converted.orderedTabIds)
        assertEquals(listOf(third.id, second.id, folder.id), converted.tabs.map { it.id })
        assertEquals(emptyList<String>(), converted.tabs[1].folderIds)
        assertEquals(listOf(work), converted.tabs[1].apps)
        converted.validate()
        val withoutFolder = reordered.removingFolder(folder.id)
        assertEquals(listOf(personal), withoutFolder.tabs.first().apps)
        assertEquals(emptyList<String>(), withoutFolder.tabs.first().folderIds)
        assertEquals(reordered.orderedTabIds, withoutFolder.orderedTabIds)
        assertThrows(IllegalArgumentException::class.java) { initial.removingTab(DRAWER_APPS_TAB_ID) }
        assertThrows(IllegalArgumentException::class.java) { initial.removingTab(DRAWER_WORK_TAB_ID) }
        assertThrows(IllegalArgumentException::class.java) { initial.reorderingTabs(listOf(DRAWER_WORK_TAB_ID, first.id, second.id)) }
        assertThrows(IllegalArgumentException::class.java) { initial.reorderingTabs(listOf(DRAWER_WORK_TAB_ID, DRAWER_WORK_TAB_ID, first.id, second.id)) }
    }

    @Test
    fun smartConversionSnapshotsDiscoveredAndUnavailableIncludedKeys() {
        val category = DrawerSmartCategory.FINANCE
        val initial = DrawerGroups()
        val smart = initial.folders.first { it.smartCategory == category }.copy(
            includedApps = listOf(unavailable, personal), excludedApps = listOf(personal),
        )
        val referring = DrawerTab(title = "Referring", apps = listOf(work), folderIds = listOf(smart.id))
        val groups = initial.copy(folders = initial.folders.map { if (it.id == smart.id) smart else it }).addingTab(referring)
        assertThrows(IllegalArgumentException::class.java) { groups.convertingFolderToTab(smart.id, emptyMap(), "Finance") }
        val result = groups.convertingFolderToTab(smart.id, mapOf(category to listOf(personal, work, shortcut)), "Finance")
        result.validate()
        assertEquals(listOf(work, shortcut, unavailable), result.tabs.first().apps)
        assertEquals(listOf(work, shortcut, unavailable), result.tabs.last().apps)
        assertEquals("Finance", result.tabs.last().title)
        assertEquals(smart.id, result.tabs.last().id)
        assertFalse(result.folders.any { it.id == smart.id })
    }

    @Test
    fun sortingCustomAndSmartFoldersPreservesUnavailableSlotsAndMembership() {
        val custom = DrawerFolder(title = "Custom", includedApps = listOf(personal, unavailable, other, work))
        val untouched = DrawerFolder(title = "Untouched", includedApps = listOf(work, personal))
        val defaults = DrawerGroups()
        val games = defaults.folders.first { it.smartCategory == DrawerSmartCategory.GAMES }.copy(
            includedApps = listOf(other),
            excludedApps = listOf(shortcut),
        )
        val autoMembers = mapOf(DrawerSmartCategory.GAMES to listOf(personal, unavailable, work))
        val groups = defaults.copy(folders = defaults.folders.map { if (it.id == games.id) games else it } + listOf(custom, untouched), autoMembers = autoMembers)
        val labels = mapOf(personal to "Zulu", other to "alpha", work to "ALPHA")
        val sortedCustom = groups.sortingFolder(custom.id, labels, Locale.US)
        assertEquals(listOf(other, unavailable, work, personal), sortedCustom.folderApps(custom.id, autoMembers))
        assertEquals(untouched, sortedCustom.folders.single { it.id == untouched.id })
        assertEquals(custom.includedApps, sortedCustom.folders.single { it.id == custom.id }.includedApps)

        val sorted = sortedCustom.sortingFolder(games.id, labels, Locale.US)
        assertEquals(listOf(work, unavailable, other, personal), sorted.folderApps(games.id, autoMembers))
        val sortedGames = sorted.folders.single { it.id == games.id }
        assertEquals(games.includedApps, sortedGames.includedApps)
        assertEquals(games.excludedApps, sortedGames.excludedApps)
        assertEquals(groups.folders.map { it.id }, sorted.folders.map { it.id })
        val newlyDiscovered = AppKey("new.app", "Main", 10)
        val updatedAutoMembers = mapOf(DrawerSmartCategory.GAMES to (autoMembers.getValue(DrawerSmartCategory.GAMES) + newlyDiscovered))
        assertEquals(listOf(work, unavailable, other, personal, newlyDiscovered), sorted.folderApps(games.id, updatedAutoMembers))
        assertEquals(sorted, sorted.sortingFolder("missing", labels, Locale.US))
        assertEquals(sorted, sorted.sortingFolder(games.id, mapOf(personal to "Zulu"), Locale.US))
    }
}
