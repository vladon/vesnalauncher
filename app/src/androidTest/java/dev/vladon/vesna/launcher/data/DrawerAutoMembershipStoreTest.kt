package dev.vladon.vesna.launcher.data

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import java.io.File
import java.io.IOException
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerAutoMembershipStoreTest {
    private fun discovery(
        observed: Set<AppKey>,
        profiles: Set<Long>,
        members: Map<DrawerSmartCategory, List<AppKey>>,
        complete: Boolean = true,
    ) = DrawerGroupDiscovery(
        DrawerSmartCategory.entries.associateWith { members[it].orEmpty() }, complete, observed, profiles,
    )

    @Test
    fun restartLossAndConversionKeepUnresolvedAutomaticMembers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "drawer-auto-${UUID.randomUUID()}")
        check(directory.mkdirs())
        try {
            val file = File(directory, "groups.json")
            val store = DrawerGroupsStore(file)
            val personal = AppKey("example.calendar", "Main", 10)
            val work = personal.copy(userSerial = 11)
            val unavailable = AppKey("missing.app", "Main", 11)
            val other = AppKey("other.app", "Main", 10)
            val category = DrawerSmartCategory.GAMES
            val folderId = category.folderId
            val custom = DrawerFolder(id = "folder:custom", title = "Custom", includedApps = listOf(work))
            val tab = DrawerTab(id = "tab:ref", title = "Referring", apps = listOf(personal), folderIds = listOf(folderId))
            store.update { groups ->
                groups.copy(folders = groups.folders.map {
                    if (it.id == folderId) it.copy(enabled = true, includedApps = listOf(other), excludedApps = listOf(work)) else it
                } + custom).addingTab(tab)
            }
            store.recordAutoDiscovery(discovery(setOf(personal, work, unavailable, other), setOf(10L, 11L),
                mapOf(category to listOf(personal, work, unavailable))))
            val restartedFile = File(directory, "restarted.json")
            file.copyTo(restartedFile)
            val restarted = DrawerGroupsStore(restartedFile)
            val saved = restarted.state.value
            assertEquals(listOf(personal, work, unavailable), saved.autoMembers[category])
            assertEquals(listOf(10L, 11L), saved.knownProfileSerials)
            val bytes = restartedFile.readBytes()

            val incomplete = discovery(setOf(personal), setOf(10L, 11L), emptyMap(), complete = false)
            assertEquals(saved, restarted.recordAutoDiscovery(incomplete))
            assertThrows(DrawerGroupIncompleteException::class.java) {
                restarted.convertWithDiscovery(folderId, incomplete, "Games")
            }
            assertThrows(DrawerGroupIncompleteException::class.java) {
                restarted.convertWithDiscovery(custom.id, incomplete, "Custom")
            }
            assertTrue(bytes.contentEquals(restartedFile.readBytes()))
            val omittedProfile = discovery(setOf(personal), setOf(10L), emptyMap())
            assertEquals(saved, restarted.recordAutoDiscovery(omittedProfile))
            assertThrows(DrawerGroupIncompleteException::class.java) {
                restarted.convertWithDiscovery(folderId, omittedProfile, "Games")
            }
            assertTrue(bytes.contentEquals(restartedFile.readBytes()))

            val refreshed = discovery(setOf(personal, work, other), setOf(10L, 11L), mapOf(category to listOf(work)))
            val blocker = File(restartedFile.path + ".new")
            check(blocker.mkdirs())
            try {
                File(blocker, "block").writeText("block")
                assertThrows(IOException::class.java) {
                    restarted.recordAutoDiscovery(refreshed)
                }
                assertEquals(saved, restarted.state.value)
                assertTrue(bytes.contentEquals(restartedFile.readBytes()))
            } finally {
                blocker.deleteRecursively()
            }
            val converted = restarted.convertWithDiscovery(folderId, refreshed, "Games")
            assertEquals(listOf(unavailable, other), converted.tabs.first { it.id == folderId }.apps)
            assertEquals(listOf(personal, unavailable, other), converted.tabs.first { it.id == tab.id }.apps)
            assertTrue(converted.tabs.first { it.id == tab.id }.folderIds.isEmpty())
            assertEquals(listOf(work, unavailable), converted.autoMembers[category])
            assertEquals(listOf(work), converted.folders.first { it.id == custom.id }.includedApps)
            val reopenedFile = File(directory, "after-conversion.json")
            restartedFile.copyTo(reopenedFile)
            assertEquals(converted, DrawerGroupsStore(reopenedFile).state.value)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun publicExactAssignmentsPersistWithExclusionAndFolderToggle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "drawer-auto-exact-${UUID.randomUUID()}")
        check(directory.mkdirs())
        try {
            val file = File(directory, "groups.json")
            val store = DrawerGroupsStore(file)
            val resolver = DrawerCategoryResolver(10L, null, null)
            val samples = linkedMapOf(
                DrawerSmartCategory.FINANCE to AppKey("com.google.android.apps.walletnfcrel", "Main", 10L),
                DrawerSmartCategory.FOOD to AppKey("com.mcdonalds.app", "Main", 10L),
                DrawerSmartCategory.SHOPPING to AppKey("com.amazon.mShop.android.shopping", "Main", 10L),
            )
            val unknown = AppKey("com.example.unclassified", "Main", 10L)
            for ((category, key) in samples) {
                assertEquals(category, resolver.resolve(key, ApplicationInfo.CATEGORY_UNDEFINED, ApplicationInfo.FLAG_HAS_CODE))
            }
            assertNull(resolver.resolve(unknown, ApplicationInfo.CATEGORY_UNDEFINED, ApplicationInfo.FLAG_HAS_CODE))

            val members = DrawerSmartCategory.entries.associateWith { category ->
                samples[category]?.let(::listOf).orEmpty()
            }
            val observed = samples.values.toSet() + unknown
            store.recordAutoDiscovery(discovery(observed, setOf(10L), members))
            val food = samples.getValue(DrawerSmartCategory.FOOD)
            store.update { groups ->
                groups.copy(folders = groups.folders.map { folder ->
                    val category = folder.smartCategory
                    if (category != null && category in samples.keys) {
                        folder.copy(
                            enabled = true,
                            excludedApps = if (category == DrawerSmartCategory.FOOD) listOf(food) else folder.excludedApps,
                        )
                    } else folder
                })
            }

            val available = samples.values.toList() + unknown
            var saved = store.state.value
            for ((category, key) in samples) assertEquals(listOf(key), saved.autoMembers[category])
            assertEquals(listOf(food), saved.folders.first { it.id == DrawerSmartCategory.FOOD.folderId }.excludedApps)
            assertEquals(setOf(food, unknown), saved.mainTabApps(available, saved.cachedAutoMembers()).toSet())

            store.update { groups ->
                groups.copy(folders = groups.folders.map {
                    if (it.smartCategory == DrawerSmartCategory.FINANCE) it.copy(enabled = false) else it
                })
            }
            saved = store.state.value
            assertEquals(setOf(samples.getValue(DrawerSmartCategory.FINANCE), food, unknown),
                saved.mainTabApps(available, saved.cachedAutoMembers()).toSet())

            store.update { groups ->
                groups.copy(folders = groups.folders.map {
                    if (it.smartCategory == DrawerSmartCategory.FINANCE) it.copy(enabled = true) else it
                })
            }
            saved = store.state.value
            assertEquals(setOf(food, unknown), saved.mainTabApps(available, saved.cachedAutoMembers()).toSet())

            val reopenedFile = File(directory, "reopened.json")
            file.copyTo(reopenedFile)
            val reopened = DrawerGroupsStore(reopenedFile).state.value
            for ((category, key) in samples) assertEquals(listOf(key), reopened.autoMembers[category])
            assertEquals(listOf(food), reopened.folders.first { it.id == DrawerSmartCategory.FOOD.folderId }.excludedApps)
            assertTrue(samples.keys.all { category ->
                reopened.folders.first { it.id == category.folderId }.enabled
            })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun previouslyReportedQuietProfileBlocksConversionEvenWithoutCachedApps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "drawer-auto-quiet-${UUID.randomUUID()}")
        check(directory.mkdirs())
        try {
            val file = File(directory, "groups.json")
            val store = DrawerGroupsStore(file)
            val custom = DrawerFolder(id = "folder:custom", title = "Custom")
            store.update { groups -> groups.copy(folders = groups.folders + custom) }
            val personal = AppKey("example.game", "Main", 10)
            val personalDiscovery = discovery(
                setOf(personal), setOf(10L), mapOf(DrawerSmartCategory.GAMES to listOf(personal)),
            )
            store.recordAutoDiscovery(personalDiscovery)
            store.rememberProfileSerials(setOf(10L, 11L))
            assertEquals(listOf(personal), store.state.value.autoMembers[DrawerSmartCategory.GAMES])

            val reopenedFile = File(directory, "reopened.json")
            file.copyTo(reopenedFile)
            val reopened = DrawerGroupsStore(reopenedFile)
            val saved = reopened.state.value
            assertEquals(listOf(10L, 11L), saved.knownProfileSerials)
            assertEquals(listOf(personal), saved.autoMembers[DrawerSmartCategory.GAMES])
            assertEquals(saved, reopened.recordAutoDiscovery(personalDiscovery))
            assertThrows(DrawerGroupIncompleteException::class.java) {
                reopened.convertWithDiscovery(custom.id, personalDiscovery, "Custom")
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun versionTwoMigratesWithoutInventingAutomaticMembers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "drawer-auto-v2-${UUID.randomUUID()}")
        check(directory.mkdirs())
        try {
            val file = File(directory, "groups.json")
            file.writeText("""{"version":2,"tabs":[],"orderedTabIds":["builtin:work","builtin:apps"],"folders":[]}""")
            val store = DrawerGroupsStore(file)
            assertTrue(store.state.value.smartFoldersEnabled)
            assertEquals("""{"version":2,"tabs":[],"orderedTabIds":["builtin:work","builtin:apps"],"folders":[]}""", file.readText())
            assertTrue(store.state.value.autoMembers.isEmpty())
            assertTrue(store.state.value.knownProfileSerials.isEmpty())
            val personal = AppKey("example.calendar", "Main", 10)
            store.recordAutoDiscovery(discovery(setOf(personal), setOf(10L), mapOf(DrawerSmartCategory.GAMES to listOf(personal))))
            val copy = File(directory, "migrated.json")
            file.copyTo(copy)
            val migrated = DrawerGroupsStore(copy).state.value
            assertEquals(listOf(personal), migrated.autoMembers[DrawerSmartCategory.GAMES])
            assertEquals(listOf(10L), migrated.knownProfileSerials)
            assertEquals(listOf(DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID), migrated.orderedTabIds)
        } finally {
            directory.deleteRecursively()
        }
    }
}
