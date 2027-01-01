package dev.vladon.vesna.launcher.data

import android.content.pm.ApplicationInfo
import dev.vladon.vesna.launcher.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DrawerAutoMembershipTest {
    @Test
    fun unclassifiedImagesLoseOnlyAutomaticMembership() {
        val included = AppKey("included.app", "Main", 10)
        val excluded = AppKey("excluded.app", "Main", 10)
        val unavailable = AppKey("unavailable.app", "Main", 10)
        val defaults = DrawerGroups()
        val groups = defaults.copy(
            folders = defaults.folders.map {
                if (it.smartCategory == DrawerSmartCategory.ENTERTAINMENT) {
                    it.copy(enabled = true, includedApps = listOf(included), excludedApps = listOf(excluded))
                } else it
            },
            autoMembers = mapOf(DrawerSmartCategory.ENTERTAINMENT to listOf(included, excluded, unavailable)),
        )
        val observed = listOf(included, excluded)
        val members = DrawerSmartCategory.entries.associateWith { category ->
            observed.filter { drawerSmartCategory(ApplicationInfo.CATEGORY_IMAGE) == category }
        }
        val discovery = DrawerGroupDiscovery(members, true, observed.toSet(), setOf(10L))
        val updated = groups.withAutoDiscovery(discovery)
        val folder = updated.folders.first { it.smartCategory == DrawerSmartCategory.ENTERTAINMENT }

        assertEquals(listOf(unavailable), updated.autoMembers[DrawerSmartCategory.ENTERTAINMENT])
        assertEquals(listOf(included), folder.includedApps)
        assertEquals(listOf(excluded), folder.excludedApps)
        assertEquals(
            listOf(unavailable, included),
            updated.folderApps(DrawerSmartCategory.ENTERTAINMENT.folderId, updated.cachedAutoMembers()),
        )
    }

    @Test
    fun unavailableKeysRemainWhileObservedKeysAreReclassifiedOrUnclassified() {
        val personal = AppKey("example.calendar", "Main", 10)
        val work = personal.copy(userSerial = 11)
        val unavailable = AppKey("missing.app", "Main", 11)
        val other = AppKey("other.app", "Main", 10)
        val defaults = DrawerGroups()
        val groups = defaults.copy(
            folders = defaults.folders.map {
                if (it.smartCategory == DrawerSmartCategory.GAMES) {
                    it.copy(enabled = true, includedApps = listOf(personal), excludedApps = listOf(unavailable))
                } else it
            },
            autoMembers = mapOf(DrawerSmartCategory.GAMES to listOf(unavailable, personal, work, other)),
            knownProfileSerials = listOf(10L, 11L),
        )
        val members = DrawerSmartCategory.entries.associateWith { category ->
            when (category) {
                DrawerSmartCategory.GAMES -> listOf(other)
                DrawerSmartCategory.SOCIAL -> listOf(work)
                else -> emptyList()
            }
        }
        val discovery = DrawerGroupDiscovery(members, true, setOf(personal, work, other), setOf(10L, 11L))
        val updated = groups.withAutoDiscovery(discovery)
        assertEquals(listOf(unavailable, other), updated.autoMembers[DrawerSmartCategory.GAMES])
        assertEquals(listOf(work), updated.autoMembers[DrawerSmartCategory.SOCIAL])
        assertEquals(listOf(other, personal), updated.folderApps(DrawerSmartCategory.GAMES.folderId, updated.cachedAutoMembers()))
        assertEquals(listOf(10L, 11L), updated.knownProfileSerials)
        assertEquals(listOf(unavailable, personal, work, other), groups.autoMembers[DrawerSmartCategory.GAMES])
        val duplicateMembers = members + mapOf(
            DrawerSmartCategory.GAMES to listOf(work),
            DrawerSmartCategory.SOCIAL to listOf(work),
        )
        assertThrows(IllegalArgumentException::class.java) {
            groups.withAutoDiscovery(discovery.copy(members = duplicateMembers))
        }
        assertThrows(IllegalArgumentException::class.java) { groups.withAutoDiscovery(discovery.copy(complete = false)) }
        assertThrows(IllegalArgumentException::class.java) {
            groups.withAutoDiscovery(discovery.copy(profileSerials = setOf(10L)))
        }
    }
}
