package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.AppSearch
import dev.vladon.vesna.launcher.apps.LauncherApp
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

class DrawerEntriesTest {
    private val personal = LauncherApp(AppKey("sample", "Main", 1), "Personal")
    private val work = LauncherApp(personal.key.copy(userSerial = 2), "Work")
    private val hidden = LauncherApp(AppKey("hidden", "Main", 1), "Hidden")
    private val missing = AppKey("missing", "Main", 1)
    private val folder = DrawerFolder(title = "Projects", includedApps = listOf(personal.key, work.key, hidden.key, missing))
    private val tab = DrawerTab(title = "Custom", apps = listOf(work.key), folderIds = listOf(folder.id))
    private val groups = DrawerGroups(tabs = listOf(tab), folders = DrawerGroups().folders + folder)
    private val discovered = DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() }

    private fun entries(tabId: String, query: String = "", paused: Boolean = false, groups: DrawerGroups = this.groups) =
        drawerEntries(groups, tabId, listOf(personal, work), listOf(personal, work, hidden).filter { it.label.contains(query, ignoreCase = true) }, query,
            discovered, 2, paused, setOf(personal.key.userSerial, work.key.userSerial), true) { it.title!! }

    @Test
    fun drawerOverrideChangesOnlyPresentationAndKeepsPublisherSearchAndOrder() {
        val original = personal.copy(label = "Zulu Original")
        val second = hidden.copy(label = "Middle")
        val workTwin = original.copy(key = original.key.copy(userSerial = 2))
        val catalogue = listOf(second, original, workTwin)
        val search = AppSearch(catalogue)
        val projected = mapOf(original.key to original.withVisibleLabel("A Custom Name"))
        fun results(query: String, serials: Set<Long>) = drawerEntries(
            DrawerGroups(), DRAWER_APPS_TAB_ID, search.filter(null), search.filter(query), query,
            discovered, workTwin.key.userSerial, false, serials, true, separateWorkApps = false,
        ) { it.title.orEmpty() }.map { projectDrawerEntry(it, projected) }.filterIsInstance<DrawerEntry.App>()
        assertEquals(listOf("Middle", "A Custom Name", "Zulu Original"), results("", setOf(1L, 2L)).map { it.app.label })
        assertEquals(listOf("A Custom Name", "Zulu Original"), results("Zulu Original", setOf(1L, 2L)).map { it.app.label })
        assertTrue(results("A Custom Name", setOf(1L, 2L)).isEmpty())
        assertEquals(listOf("A Custom Name"), results("Zulu Original", setOf(1L)).map { it.app.label })
        assertEquals("Zulu Original", catalogue[1].label)
        assertEquals("Zulu Original", projected.getValue(original.key).publisherLabel)
    }

    @Test
    fun drawerProjectionUpdatesFolderMembersButNotOtherProfileOrShortcut() {
        val action = personal.copy(key = personal.key.copy(shortcutId = "open"))
        val changed = personal.withVisibleLabel("Custom")
        val projected = mapOf(personal.key to changed)
        val folderEntry = DrawerEntry.Folder("folder", "Folder", listOf(personal, work, action))
        val result = projectDrawerEntry(folderEntry, projected) as DrawerEntry.Folder
        assertEquals(listOf("Custom", "Work", "Personal"), result.members.map { it.label })
        assertEquals(listOf(personal, work, action), folderEntry.members)
    }

    @Test
    fun customTabKeepsFolderAndExactAvailableMembersRatherThanFlattening() {
        val result = entries(tab.id)
        assertEquals(listOf("Projects", "Work"), result.map { it.label })
        assertEquals(listOf(personal, work), (result.first() as DrawerEntry.Folder).members)
        assertEquals(listOf(personal.key, work.key, hidden.key, missing), folder.includedApps)
        assertEquals(listOf(personal), (entries(tab.id, paused = true).single() as DrawerEntry.Folder).members)
    }

    @Test
    fun unreportedProfileNeverAppearsInFolderPreviewsEvenWithoutAWorkTab() {
        val result = drawerEntries(groups, tab.id, listOf(personal, work), listOf(personal, work), "",
            discovered, null, false, setOf(personal.key.userSerial), true) { it.title!! }

        assertEquals(listOf(personal), result.filterIsInstance<DrawerEntry.Folder>().single().members)
        assertEquals(emptyList<AppKey>(), result.filterIsInstance<DrawerEntry.App>()
            .map { it.app.key }.filter { it == work.key })
    }

    @Test
    fun smartOverridesStayProfileAwareAndPausedWorkNeverLeaks() {
        val defaults = DrawerGroups()
        val games = defaults.folders.single { it.smartCategory == DrawerSmartCategory.GAMES }
        val overridden = defaults.copy(folders = defaults.folders.map {
            if (it.id == games.id) it.copy(enabled = true, excludedApps = listOf(personal.key), includedApps = listOf(work.key)) else it
        })
        val smartDiscovered = DrawerSmartCategory.entries.associateWith {
            if (it == DrawerSmartCategory.GAMES) listOf(personal.key, hidden.key) else emptyList()
        }
        val apps = drawerEntries(overridden, DRAWER_APPS_TAB_ID, listOf(personal, work), listOf(personal, work, hidden), "",
            smartDiscovered, 2, false, setOf(personal.key.userSerial, work.key.userSerial), true) { it.title ?: "Games" }
        assertEquals(listOf(work), apps.filterIsInstance<DrawerEntry.Folder>().single().members)
        assertEquals(listOf(personal), apps.filterIsInstance<DrawerEntry.App>().map { it.app })

        val pausedWork = drawerEntries(overridden, DRAWER_WORK_TAB_ID, listOf(personal, work), listOf(personal, work, hidden), "",
            smartDiscovered, 2, true, setOf(personal.key.userSerial, work.key.userSerial), true) { it.title ?: "Games" }
        assertEquals(emptyList<DrawerEntry>(), pausedWork)
    }

    @Test
    fun overlappingKeepAndMoveTabsPreserveFolderReferencesAndProfileKeys() {
        val keepTab = DrawerTab(title = "Keep", folderIds = listOf(folder.id), keepAppsInMain = true)
        val overlapping = groups.addingTab(keepTab)

        for (tabId in listOf(tab.id, keepTab.id)) {
            val projectedFolder = entries(tabId, groups = overlapping).filterIsInstance<DrawerEntry.Folder>().single()
            assertEquals("Projects", projectedFolder.label)
            assertEquals(listOf(personal, work), projectedFolder.members)
        }
        assertEquals(emptyList<DrawerEntry.Folder>(), entries(DRAWER_APPS_TAB_ID, groups = overlapping).filterIsInstance<DrawerEntry.Folder>())
        assertEquals(listOf(folder.id), overlapping.tabs[0].folderIds)
        assertEquals(listOf(folder.id), overlapping.tabs[1].folderIds)
        assertEquals(listOf(personal.key, work.key, hidden.key, missing), overlapping.folders.single { it.id == folder.id }.includedApps)
    }

    @Test
    fun inlineWorkKeepsExactTwinIdentityHiddenSearchAndUnavailableMasking() {
        val personalTwin = personal.copy(label = "Calendar")
        val workTwin = work.copy(label = "Calendar", badgedLabel = "Calendar (Work)")
        val hiddenWork = LauncherApp(AppKey("hidden.work", "Main", 2), "Calendar", badgedLabel = "Calendar (Work hidden)")
        val visible = listOf(personalTwin, workTwin)
        val matching = visible + hiddenWork
        fun project(query: String, unavailable: Boolean = false, serials: Set<Long> = setOf(1L, 2L)) =
            drawerEntries(DrawerGroups(), DRAWER_APPS_TAB_ID, visible, matching, query, discovered,
                workTwin.key.userSerial, unavailable, serials, true, separateWorkApps = false) { it.title!! }
        val browse = project("").filterIsInstance<DrawerEntry.App>()
        assertEquals(listOf(personalTwin.key, workTwin.key), browse.map { it.app.key })
        assertEquals("Calendar (Work)", browse.last().app.accessibilityLabel)
        assertEquals(listOf(personalTwin.key, workTwin.key, hiddenWork.key),
            project("calendar").filterIsInstance<DrawerEntry.App>().map { it.app.key })
        assertEquals(listOf(personalTwin.key),
            project("calendar", unavailable = true).filterIsInstance<DrawerEntry.App>().map { it.app.key })
        assertEquals(listOf(personalTwin.key),
            project("", serials = setOf(1L)).filterIsInstance<DrawerEntry.App>().map { it.app.key })
    }

    @Test
    fun appsSearchFindsMovedPersonalAndWorkTwinsButDoesNotRevealPausedWork() {
        val personalCalendar = personal.copy(label = "Calendar")
        val workCalendar = work.copy(label = "Calendar")
        val calendarApps = listOf(personalCalendar, workCalendar)
        val movedTab = DrawerTab(title = "Moved", apps = listOf(personalCalendar.key), keepAppsInMain = false)
        val calendarGroups = DrawerGroups(tabs = listOf(movedTab))

        fun project(query: String, workUnavailable: Boolean = false,
            availableSerials: Set<Long> = setOf(personal.key.userSerial, work.key.userSerial)) =
            drawerEntries(calendarGroups, DRAWER_APPS_TAB_ID, calendarApps, calendarApps, query,
                discovered, 2, workUnavailable, availableSerials, true) { it.title!! }

        assertEquals(emptyList<DrawerEntry.App>(), project("").filterIsInstance<DrawerEntry.App>())
        assertEquals(listOf(personalCalendar.key, workCalendar.key),
            project("calendar").filterIsInstance<DrawerEntry.App>().map { it.app.key })
        assertEquals(listOf(personalCalendar.key),
            project("calendar", workUnavailable = true).filterIsInstance<DrawerEntry.App>().map { it.app.key })
        assertEquals(listOf(personalCalendar.key),
            project("calendar", workUnavailable = false, availableSerials = setOf(personal.key.userSerial))
                .filterIsInstance<DrawerEntry.App>().map { it.app.key })
    }

    @Test
    fun masterSwitchGatesBrowsingTitleSearchAndCustomTabWithoutRevealingUnavailableProfiles() {
        val defaults = DrawerGroups()
        val gamesId = DrawerSmartCategory.GAMES.folderId
        val foodId = DrawerSmartCategory.FOOD.folderId
        val custom = DrawerFolder(id = "custom:folder", title = "Tools", includedApps = listOf(hidden.key))
        val customTab = DrawerTab(id = "custom:tab", title = "Tab", keepAppsInMain = true, folderIds = listOf(gamesId, foodId, custom.id))
        val configured = defaults.copy(folders = defaults.folders.map {
            when (it.id) {
                gamesId -> it.copy(enabled = true, includedApps = listOf(personal.key, work.key, missing))
                foodId -> it.copy(enabled = true)
                else -> it
            }
        } + custom).addingTab(customTab)
        fun project(state: DrawerGroups, tabId: String, query: String = "", serials: Set<Long> = setOf(1L, 2L), paused: Boolean = false): List<DrawerEntry> =
            drawerEntries(state, tabId, listOf(personal, work, hidden), listOf(personal, work, hidden).filter {
                it.label.contains(query, ignoreCase = true)
            }, query, discovered, 2, paused, serials, true) {
                it.title ?: when (it.smartCategory) {
                    DrawerSmartCategory.GAMES -> "Games"
                    DrawerSmartCategory.FOOD -> "Food"
                    else -> error("Unexpected category")
                }
            }

        assertEquals(listOf("Food", "Games", "Tools"), project(configured, customTab.id).map { it.label })
        assertEquals(listOf("Games"), project(configured, customTab.id, "Games").map { it.label })
        assertEquals(listOf(personal, work), (project(configured, customTab.id).first { it.label == "Games" } as DrawerEntry.Folder).members)
        val off = configured.withSmartFoldersEnabled(false)
        assertEquals(listOf("Tools"), project(off, customTab.id).map { it.label })
        assertEquals(emptyList<DrawerEntry>(), project(off, customTab.id, "Games"))
        assertEquals(emptyList<DrawerEntry>(), project(off, customTab.id, "Personal"))
        assertEquals(listOf(personal), project(off, DRAWER_APPS_TAB_ID).filterIsInstance<DrawerEntry.App>().map { it.app })
        assertEquals(emptyList<DrawerEntry>(), project(off, DRAWER_APPS_TAB_ID, "Games"))
        assertEquals(listOf(personal), project(off, DRAWER_APPS_TAB_ID, "Personal", setOf(1L), paused = true).filterIsInstance<DrawerEntry.App>().map { it.app })
        assertEquals(emptyList<DrawerEntry>(), project(off, customTab.id, "Work", setOf(1L), paused = true))
        assertEquals(listOf(personal.key, work.key, missing), off.folders.single { it.id == gamesId }.includedApps)
        assertEquals(listOf("Tools"), project(off.withSmartFoldersEnabled(true), customTab.id).map { it.label })
    }

    @Test
    fun folderSearchToggleOnlyGatesNormalizedQueriesAndKeepsCurrentEligibleMembers() {
        val first = DrawerFolder(id = "custom:first", title = "Café   Notes", enabled = true,
            includedApps = listOf(personal.key, work.key, hidden.key, missing))
        val second = DrawerFolder(id = "custom:second", title = "Café   Notes", enabled = true,
            includedApps = listOf(work.key))
        val customTab = DrawerTab(id = "custom:search", title = "Search", folderIds = listOf(first.id, second.id))
        val state = DrawerGroups(tabs = listOf(customTab), folders = DrawerGroups().folders + listOf(first, second))

        fun project(groups: DrawerGroups = state, query: String = "", toggle: Boolean = true,
            paused: Boolean = false, serials: Set<Long> = setOf(personal.key.userSerial, work.key.userSerial)) =
            drawerEntries(groups, customTab.id, listOf(personal, work), emptyList(), query,
                discovered, 2, paused, serials, toggle) { it.title!! }.filterIsInstance<DrawerEntry.Folder>()

        assertEquals(listOf(first.id, second.id), project(toggle = false).map { it.id })
        assertEquals(listOf(first.id, second.id), project(query = "   ", toggle = false).map { it.id })
        assertEquals(emptyList<DrawerEntry.Folder>(), project(query = "  CAFE notes ", toggle = false))
        val found = project(query = "  CAFE notes ")
        assertEquals(listOf(first.id, second.id), found.map { it.id })
        assertEquals(listOf(personal, work), found.first { it.id == first.id }.members)
        assertEquals(listOf(personal), project(query = "  CAFE notes ", paused = true)
            .first { it.id == first.id }.members)
        assertEquals(listOf(personal), project(query = "  CAFE notes ", serials = setOf(personal.key.userSerial))
            .first { it.id == first.id }.members)
        val disabled = state.copy(folders = state.folders.map { if (it.id == first.id) it.copy(enabled = false) else it })
        assertEquals(listOf(second.id), project(groups = disabled, query = "  CAFE notes ").map { it.id })
        val removed = state.copy(folders = state.folders.filterNot { it.id == second.id })
        assertEquals(listOf(first.id), project(groups = removed, query = "  CAFE notes ").map { it.id })
    }

    @Test
    fun nestedFoldersExposeDirectEntriesAndSearchSharedDescendantsOnce() {
        val root = DrawerFolder(id = "root", title = "Root", includedApps = listOf(personal.key), folderIds = listOf("left", "right"))
        val left = DrawerFolder(id = "left", title = "Left", includedApps = listOf(work.key), folderIds = listOf("shared"))
        val right = DrawerFolder(id = "right", title = "Right", folderIds = listOf("shared"))
        val shared = DrawerFolder(id = "shared", title = "Shared", includedApps = listOf(personal.key, hidden.key, missing), folderIds = listOf("root"))
        val tab = DrawerTab(id = "nested", title = "Nested", folderIds = listOf(root.id))
        val state = DrawerGroups(tabs = listOf(tab), folders = DrawerGroups().folders + listOf(root, left, right, shared))
        fun project(g: DrawerGroups, q: String) = drawerEntries(g, tab.id, listOf(personal, work),
            listOf(personal, work).filter { it.label.contains(q, true) }, q, discovered, 2, false, setOf(1L, 2L), true) { it.title!! }
        val browsing = project(state, "")
        assertEquals(listOf("Root"), browsing.map { it.label })
        assertEquals(listOf(personal), (browsing.single() as DrawerEntry.Folder).members)
        val rootContents = drawerFolderContents(state, root.id, listOf(personal, work), discovered, setOf(1L, 2L)) { it.title!! }
        assertEquals(listOf(DrawerIdentity.Folder("left"), DrawerIdentity.Folder("right"), DrawerIdentity.App(personal.key)), rootContents.map { it.identity })
        val leftContents = drawerFolderContents(state, left.id, listOf(personal, work), discovered, setOf(1L, 2L)) { it.title!! }
        assertEquals(listOf(DrawerIdentity.Folder("shared"), DrawerIdentity.App(work.key)), leftContents.map { it.identity })
        assertEquals(listOf(personal), (leftContents.first() as DrawerEntry.Folder).members)
        val match = project(state, "Shared").filterIsInstance<DrawerEntry.Folder>().single()
        assertEquals(listOf("root", "left", "shared"), match.path)
        assertEquals(listOf(personal), match.members)
        assertEquals(listOf(work), project(state, "Work").filterIsInstance<DrawerEntry.App>().map { it.app })
        val disabled = state.copy(folders = state.folders.map { if (it.id == left.id) it.copy(enabled = false) else it })
        assertEquals(listOf("root", "right", "shared"), project(disabled, "Shared").filterIsInstance<DrawerEntry.Folder>().single().path)
        assertEquals(emptyList<DrawerEntry>(), project(disabled, "Work"))
    }

    @Test
    fun nestedFolderProjectionMasksUnavailableProfilesWithoutLosingMembership() {
        val child = DrawerFolder(id = "child", title = "Child", includedApps = listOf(personal.key, work.key, hidden.key))
        val root = DrawerFolder(id = "root", title = "Root", folderIds = listOf(child.id))
        val state = DrawerGroups(folders = DrawerGroups().folders + listOf(root, child))
        fun members(serials: Set<Long>) = (drawerFolderContents(state, root.id, listOf(personal, work), discovered, serials) { it.title!! }.single() as DrawerEntry.Folder).members
        assertEquals(listOf(personal, work), members(setOf(1L, 2L)))
        assertEquals(listOf(personal), members(setOf(1L)))
        assertEquals(listOf(personal, work), members(setOf(1L, 2L)))

        fun rootEntry(serials: Set<Long>, paused: Boolean = false) =
            drawerEntries(state, DRAWER_APPS_TAB_ID, listOf(personal, work), listOf(personal, work), "",
                discovered, 2, paused, serials, true) { it.title!! }
                .filterIsInstance<DrawerEntry.Folder>().single { it.id == root.id }
        for (entry in listOf(
            rootEntry(setOf(1L, 2L)),
            rootEntry(setOf(1L)),
            rootEntry(setOf(1L, 2L), paused = true),
            rootEntry(setOf(1L, 2L))
        )) {
            assertEquals(emptyList<LauncherApp>(), entry.members)
            assertEquals(true, entry.hasChildFolders)
        }
        val disabled = state.copy(folders = state.folders.map { if (it.id == child.id) it.copy(enabled = false) else it })
        val disabledRoot = drawerEntries(disabled, DRAWER_APPS_TAB_ID, listOf(personal, work), listOf(personal, work), "",
            discovered, 2, false, setOf(1L, 2L), true) { it.title!! }
            .filterIsInstance<DrawerEntry.Folder>().single { it.id == root.id }
        assertEquals(emptyList<LauncherApp>(), disabledRoot.members)
        assertEquals(false, disabledRoot.hasChildFolders)
        assertEquals(listOf(personal.key, work.key, hidden.key), state.folders.single { it.id == child.id }.includedApps)
    }

    @Test
    fun foldersFirstPartitionsBrowseWithoutChangingSearchIdentityOrProfilePrivacy() {
        val alpha = LauncherApp(AppKey("alpha", "Main", 1), "Alpha")
        val sharedPersonal = LauncherApp(AppKey("shared", "Main", 1), "Shared")
        val sharedWork = LauncherApp(AppKey("shared", "Main", 2), "Shared")
        val saved = listOf(sharedPersonal.key, sharedWork.key, missing)
        val first = DrawerFolder(id = "first-shared", title = "Shared", includedApps = saved)
        val second = DrawerFolder(id = "second-shared", title = "Shared")
        val defaults = DrawerGroups()
        val games = defaults.folders.single { it.smartCategory == DrawerSmartCategory.GAMES }
        val customTab = DrawerTab(title = "Custom", apps = listOf(alpha.key, sharedPersonal.key, sharedWork.key),
            folderIds = listOf(games.id, first.id, second.id))
        val state = defaults.copy(folders = defaults.folders.map {
            if (it.id == games.id) it.copy(enabled = true) else it
        } + listOf(first, second)).addingTab(customTab)
        val allApps = listOf(alpha, sharedPersonal, sharedWork)
        fun project(tabId: String = customTab.id, query: String = "", foldersFirst: Boolean = false,
                    paused: Boolean = false, serials: Set<Long> = setOf(1L, 2L)) =
            drawerEntries(state, tabId, allApps, allApps.filter { it.label.contains(query, ignoreCase = true) },
                query, discovered, 2, paused, serials, foldersEnabled = true, foldersFirst = foldersFirst,
                folderTitle = { it.title ?: "Games" })

        val alphaId = DrawerIdentity.App(alpha.key)
        val personalId = DrawerIdentity.App(sharedPersonal.key)
        val workId = DrawerIdentity.App(sharedWork.key)
        val gamesId = DrawerIdentity.Folder(games.id)
        val firstId = DrawerIdentity.Folder(first.id)
        val secondId = DrawerIdentity.Folder(second.id)
        assertEquals(listOf(alphaId, gamesId, personalId, workId, firstId, secondId),
            project().map { it.identity })
        assertEquals(listOf(gamesId, firstId, secondId, alphaId, personalId, workId),
            project(foldersFirst = true).map { it.identity })
        val search = listOf(personalId, workId, firstId, secondId)
        assertEquals(search, project(query = "Shared").map { it.identity })
        assertEquals(search, project(query = "Shared", foldersFirst = true).map { it.identity })
        for (foldersFirst in listOf(false, true)) {
            for (masked in listOf(project(foldersFirst = foldersFirst, paused = true),
                project(foldersFirst = foldersFirst, serials = setOf(1L)))) {
                assertEquals(false, masked.any { it.identity == workId })
                assertEquals(listOf(sharedPersonal), masked.filterIsInstance<DrawerEntry.Folder>()
                    .single { it.id == first.id }.members)
            }
        }
        val keptState = state.copy(tabs = listOf(customTab.copy(keepAppsInMain = true)))
        fun projectApps(foldersFirst: Boolean) =
            drawerEntries(keptState, DRAWER_APPS_TAB_ID, allApps, allApps, "", discovered, 2, false,
                setOf(1L, 2L), true, foldersFirst) { it.title ?: "Games" }
        assertEquals(listOf(alphaId, gamesId, firstId, secondId), projectApps(false).map { it.identity })
        assertEquals(listOf(gamesId, firstId, secondId, alphaId), projectApps(true).map { it.identity })
        assertEquals(saved, state.folders.single { it.id == first.id }.includedApps)
        assertEquals(listOf(workId), project(tabId = DRAWER_WORK_TAB_ID).map { it.identity })
        assertEquals(emptyList<DrawerEntry>(), project(tabId = DRAWER_WORK_TAB_ID, paused = true))
    }

    @Test
    fun inaccessibleCustomTabsRestoreAppsAndFoldersWithoutChangingMembership() {
        val direct = LauncherApp(AppKey("direct", "Main", 1), "Alpha")
        val member = LauncherApp(AppKey("member", "Main", 1), "Beta")
        val kept = LauncherApp(AppKey("kept", "Main", 1), "Gamma")
        val nested = LauncherApp(AppKey("nested", "Main", 1), "Delta")
        val child = DrawerFolder(id = "child", title = "Nested", includedApps = listOf(nested.key))
        val root = DrawerFolder(id = "root", title = "Café Archive", includedApps = listOf(member.key, hidden.key), folderIds = listOf(child.id))
        val keptFolder = DrawerFolder(id = "kept", title = "Kept", keepAppsInMain = true, includedApps = listOf(kept.key))
        val moved = DrawerTab(id = "moved", title = "Moved", apps = listOf(direct.key, kept.key), folderIds = listOf(root.id, keptFolder.id))
        val shared = DrawerTab(id = "shared", title = "Shared", apps = listOf(direct.key), folderIds = listOf(root.id))
        val state = DrawerGroups(tabs = listOf(moved, shared), folders = listOf(root, keptFolder, child))
        val browsing = listOf(direct, member, kept, nested)
        val catalogue = browsing + hidden
        fun project(visible: Boolean, query: String = "") = drawerEntries(
            state, DRAWER_APPS_TAB_ID, browsing,
            catalogue.filter { it.label.contains(query.trim(), ignoreCase = true) }, query, discovered,
            null, false, setOf(1L), true, customTabsVisible = visible,
        ) { it.title!! }

        val top = project(true)
        assertFalse(top.any { it.identity == DrawerIdentity.App(direct.key) || it.identity == DrawerIdentity.Folder(root.id) })
        val none = project(false)
        assertEquals(listOf(direct.key, kept.key), none.filterIsInstance<DrawerEntry.App>().map { it.app.key })
        assertEquals(setOf(root.id, keptFolder.id, child.id), none.filterIsInstance<DrawerEntry.Folder>().map { it.id }.toSet())
        assertEquals(none.size, none.mapNotNull { it.identity }.toSet().size)
        assertEquals(listOf(member), none.filterIsInstance<DrawerEntry.Folder>().single { it.id == root.id }.members)
        assertEquals(listOf(DrawerIdentity.Folder(root.id)), project(false, "  CAFE archive ").map { it.identity })
        assertEquals(listOf(DrawerIdentity.App(hidden.key)), project(false, "Hidden").map { it.identity })
        assertEquals(listOf(root.id, child.id), project(false, "Nested").filterIsInstance<DrawerEntry.Folder>().single().path)
        assertEquals(top, project(true))
        assertEquals(listOf(direct.key, kept.key), state.tabs.first().apps)
        assertEquals(listOf(member.key, hidden.key), state.folders.first().includedApps)
    }

    @Test
    fun inaccessibleTabsRespectProfileAndHiddenAppMaskingInsideFolders() {
        val privateApp = LauncherApp(AppKey("private", "Main", 3), "Private")
        val root = DrawerFolder(id = "profiles", title = "Profiles", includedApps = listOf(personal.key, work.key, privateApp.key, hidden.key))
        val tab = DrawerTab(id = "exclusive", title = "Exclusive", apps = listOf(personal.key, work.key, privateApp.key), folderIds = listOf(root.id))
        val state = DrawerGroups(tabs = listOf(tab), folders = listOf(root))
        val browsing = listOf(personal, work, privateApp)
        fun project(id: String, serials: Set<Long>, query: String = "", unavailable: Boolean = false) = drawerEntries(
            state, id, browsing, (browsing + hidden).filter { it.label.contains(query, true) }, query,
            discovered, 2L, unavailable, serials, true, separateWorkApps = false, customTabsVisible = false,
        ) { it.title!! }

        val personalOnly = project(DRAWER_APPS_TAB_ID, setOf(1L))
        assertEquals(listOf(personal), personalOnly.filterIsInstance<DrawerEntry.Folder>().single().members)
        assertEquals(emptyList<DrawerEntry.App>(), personalOnly.filterIsInstance<DrawerEntry.App>())
        assertEquals(emptyList<DrawerEntry>(), project(DRAWER_APPS_TAB_ID, setOf(1L), "Work"))
        assertEquals(listOf(hidden), project(DRAWER_APPS_TAB_ID, setOf(1L), "Hidden").filterIsInstance<DrawerEntry.App>().map { it.app })
        assertEquals(listOf(work), project(DRAWER_WORK_TAB_ID, setOf(2L)).filterIsInstance<DrawerEntry.App>().map { it.app })
        assertTrue(project(DRAWER_WORK_TAB_ID, setOf(1L), unavailable = true).isEmpty())
        assertEquals(listOf(DrawerIdentity.App(personal.key)), drawerFolderContents(state, root.id, browsing, discovered, setOf(1L)) { it.title!! }.map { it.identity })
        assertEquals(listOf(personal.key, work.key, privateApp.key, hidden.key), state.folders.single().includedApps)
    }

    @Test
    fun mainExcludesMovedFolderButSearchStillFindsHiddenApps() {
        assertEquals(emptyList<DrawerEntry>(), entries(DRAWER_APPS_TAB_ID))
        assertEquals(listOf(hidden), entries(DRAWER_APPS_TAB_ID, "Hidden").map { (it as DrawerEntry.App).app })
        val kept = groups.copy(tabs = listOf(tab.copy(keepAppsInMain = true)))
        assertEquals(listOf("Projects"), entries(DRAWER_APPS_TAB_ID, groups = kept).map { it.label })
    }

    @Test
    fun fuzzyMatchesRespectHiddenTwinsProfileAvailabilityAndTabs() {
        val personalTwin = personal.copy(label = "Calendar")
        val workTwin = work.copy(label = "Calendar")
        val exact = LauncherApp(AppKey("exact", "Main", 1), "Calnedar Notes")
        val search = AppSearch(listOf(personalTwin, workTwin, exact), setOf(personalTwin.key))

        fun project(tabId: String = DRAWER_APPS_TAB_ID, paused: Boolean = false, serials: Set<Long> = setOf(1L, 2L)) =
            drawerEntries(DrawerGroups(), tabId, search.filter(null), search.filter("calnedar"), "calnedar",
                discovered, 2, paused, serials, foldersEnabled = false) { it.title!! }
                .filterIsInstance<DrawerEntry.App>().map { it.app }

        assertEquals(listOf(workTwin, exact), search.filter(null))
        assertEquals(listOf(exact, personalTwin, workTwin), project())
        assertEquals(listOf(exact, personalTwin), project(paused = true))
        assertEquals(listOf(exact, personalTwin), project(serials = setOf(1L)))
        assertEquals(listOf(workTwin), project(tabId = DRAWER_WORK_TAB_ID))
    }

    @Test
    fun fuzzyAppResultsStayAfterSubstringResultsWhenFoldersAreShown() {
        val fuzzy = LauncherApp(AppKey("fuzzy", "Main", 1), "Calendar")
        val exact = LauncherApp(AppKey("exact", "Main", 1), "Calnedar App")
        val folder = DrawerFolder(id = "matching-folder", title = "Calnedar Folder")
        val state = DrawerGroups(folders = DrawerGroups().folders + folder)
        val search = AppSearch(listOf(fuzzy, exact))
        val result = drawerEntries(state, DRAWER_APPS_TAB_ID, search.filter(null), search.filter("calnedar"),
            "calnedar", discovered, 2, false, setOf(1L, 2L), foldersEnabled = true) { it.title!! }

        assertEquals(listOf("Calnedar App", "Calnedar Folder", "Calendar"), result.map { it.label })
    }

    @Test
    fun injectedLauncherUsesTheSameSearchOrderingAndEligibilityWithoutDuplicateKeys() {
        val self = LauncherApp(AppKey("launcher", "Main", 1), "Vesna Launcher")
        val otherProfile = self.copy(key = self.key.copy(userSerial = 2))
        val exact = DrawerEntry.App(LauncherApp(AppKey("exact", "Main", 1), "Vesan Maps"))
        val fuzzy = DrawerEntry.App(LauncherApp(AppKey("fuzzy", "Main", 1), "Vesnn Notes"))
        val entries = listOf(exact, fuzzy)

        fun inject(query: String, serials: Set<Long> = setOf(1L, 2L), tab: String = DRAWER_APPS_TAB_ID,
            source: List<DrawerEntry> = entries) =
            addOwnLauncherSearchResult(source, self, query, tab, serials)

        assertEquals(listOf(DrawerEntry.App(self), exact, fuzzy), inject("vesna"))
        assertEquals(listOf(exact, DrawerEntry.App(self), fuzzy), inject("vesan"))
        assertEquals(entries, inject("vse"))
        assertEquals(entries, inject(" \u00a0 "))
        assertEquals(entries, inject("vesan", serials = setOf(2L)))
        assertEquals(entries, inject("vesan", tab = DRAWER_WORK_TAB_ID))
        val existing = listOf(exact, DrawerEntry.App(self), DrawerEntry.App(otherProfile))
        assertEquals(existing, inject("vesan", source = existing))
        assertEquals(listOf(exact, DrawerEntry.App(self), DrawerEntry.App(otherProfile)),
            inject("vesan", source = listOf(exact, DrawerEntry.App(otherProfile))))
    }
}
