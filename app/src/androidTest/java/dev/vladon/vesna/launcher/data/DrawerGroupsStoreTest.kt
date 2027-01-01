package dev.vladon.vesna.launcher.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerGroupsStoreTest {
    private lateinit var directory: File
    private lateinit var file: File
    private val personal = AppKey("example.calendar", "Main", 10)
    private val work = personal.copy(userSerial = 11)
    private val shortcut = personal.copy(shortcutId = "new-event")
    private val unavailable = AppKey("missing.app", "Main", 11, "saved-action")
    private val other = AppKey("other.app", "Main", 10)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        directory = File(context.cacheDir, "drawer-groups-${UUID.randomUUID()}")
        check(directory.mkdirs())
        file = File(directory, "groups.json")
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    private fun reopen(name: String): DrawerGroups {
        val copy = File(directory, name)
        file.copyTo(copy)
        return DrawerGroupsStore(copy).state.value
    }

    @Test
    fun roundTripPreservesOrderProfilesShortcutsEmptyFoldersAndOverridesBeforePublishing() = runBlocking {
        val store = DrawerGroupsStore(file)
        val mutableMembers = mutableListOf(personal, work, shortcut, unavailable)
        val empty = DrawerFolder(title = "Empty", enabled = false)
        val folder = DrawerFolder(title = "Utilities", includedApps = mutableMembers, keepAppsInMain = true)
        val first = DrawerTab(title = "First", keepAppsInMain = true, apps = listOf(work), folderIds = listOf(folder.id, empty.id))
        val second = DrawerTab(title = "Second", apps = listOf(unavailable, shortcut))
        val category = DrawerSmartCategory.SOCIAL
        val observer = launch(Dispatchers.Unconfined) {
            val published = store.state.drop(1).first()
            assertEquals(published, reopen("published.json"))
        }
        val saved = store.update { current ->
            current.copy(
                folders = current.folders.map {
                    if (it.smartCategory == category) it.copy(enabled = true, includedApps = listOf(work, unavailable), excludedApps = listOf(personal)) else it
                } + listOf(empty, folder),
            ).addingTab(second).addingTab(first)
        }
        observer.join()
        mutableMembers.clear()
        assertEquals(listOf(personal, work, shortcut, unavailable), store.state.value.folders.last().includedApps)
        assertEquals(saved, reopen("round-trip.json"))
        assertEquals(listOf(second.id, first.id), saved.tabs.map { it.id })
        assertTrue(saved.folders.first { it.smartCategory == category }.enabled)
        assertFalse(saved.folders.first { it.id == empty.id }.enabled)
        assertThrows(UnsupportedOperationException::class.java) { (saved.tabs as MutableList<DrawerTab>).clear() }
        Unit
    }

    @Test
    fun mainTabOverridesRoundTripFreezeAndKeepUnavailableActivities() {
        val store = DrawerGroupsStore(file)
        val missing = AppKey("missing.app", "Main", 42)
        val alternate = personal.copy(className = "Other")
        val overrides = linkedMapOf(personal to true, work to false, alternate to false, missing to true)
        val folder = DrawerFolder(id = "folder", title = "Folder", includedApps = listOf(personal, work))
        val tab = DrawerTab(id = "tab", title = "Tab", keepAppsInMain = true, apps = listOf(alternate), folderIds = listOf(folder.id))
        val saved = store.update { it.addingFolder(folder).addingTab(tab).copy(mainTabOverrides = overrides) }
        overrides.clear()
        assertEquals(mapOf(personal to true, work to false, alternate to false, missing to true), saved.mainTabOverrides)
        assertThrows(UnsupportedOperationException::class.java) {
            (saved.mainTabOverrides as MutableMap<AppKey, Boolean>).clear()
        }
        assertEquals(saved, reopen("overrides-roundtrip.json"))
        assertEquals(listOf(personal), saved.mainTabApps(listOf(personal, work, alternate), emptyMap()))
        assertEquals(setOf(10L, 11L, 42L), saved.requiredProfileSerials())

        val updated = store.update { it.withMainTabOverride(personal, null).withMainTabOverride(other, false) }
        assertEquals(mapOf(work to false, alternate to false, missing to true, other to false), updated.mainTabOverrides)
        assertEquals(folder, updated.folders.single { it.id == folder.id })
        assertEquals(tab, updated.tabs.single())
        assertEquals(updated, reopen("overrides-after-clear.json"))
        val partial = DrawerGroupDiscovery(
            DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() },
            complete = true,
            observedKeys = setOf(personal, work),
            profileSerials = setOf(10L, 11L),
        )
        assertEquals(updated, store.recordAutoDiscovery(partial))
        val complete = partial.copy(profileSerials = setOf(10L, 11L, 42L))
        val discovered = store.recordAutoDiscovery(complete)
        assertEquals(updated.mainTabOverrides, discovered.mainTabOverrides)
        assertEquals(discovered, reopen("overrides-after-discovery.json"))
    }

    @Test
    fun versionTenMigratesOverridesWithoutLosingExistingData() {
        val legacy = """
            {"version":10,"smartFoldersEnabled":true,"appsTabTitle":"Personal","appsTabColor":-65536,
             "tabs":[{"id":"tab","title":"Tab","keepAppsInMain":false,"color":null,
               "apps":[{"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null}],
               "folderIds":["folder"]}],
             "orderedTabIds":["builtin:work","tab","builtin:apps"],
             "folders":[{"id":"folder","title":"Folder","enabled":true,"keepAppsInMain":false,"color":null,
               "smartCategory":null,"includedApps":[{"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}],
               "excludedApps":[],"memberOrder":[],"folderIds":[]}],
             "autoMembers":[{"category":"GAMES","apps":[{"packageName":"missing.app","className":"Main","userSerial":11,"shortcutId":"saved-action"}]}],
             "knownProfileSerials":[10,11],"knownWorkProfileSerials":[11]}
        """.trimIndent()
        file.writeText(legacy)
        val store = DrawerGroupsStore(file)
        val original = store.state.value
        assertTrue(original.mainTabOverrides.isEmpty())
        assertEquals(legacy, file.readText())
        assertEquals(original, store.update { it })
        assertEquals(legacy, file.readText())
        val migrated = store.update { it.withMainTabOverride(personal, true).withMainTabOverride(work, false) }
        assertEquals(original.copy(mainTabOverrides = mapOf(personal to true, work to false)), migrated)
        assertTrue(file.readText().contains("\"version\":11"))
        assertEquals(migrated, reopen("overrides-v10-migrated.json"))
        val cleared = store.update { it.withMainTabOverride(personal, null).withMainTabOverride(work, null) }
        assertEquals(original, cleared)
        assertEquals(original, reopen("overrides-v10-cleared.json"))
    }

    @Test
    fun malformedMainTabOverridesNeverOverwriteFiles() {
        val key = """{"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null}"""
        val entry = """{"key":$key,"visible":true}"""
        val valid = """{"version":11,"smartFoldersEnabled":true,"tabs":[],"orderedTabIds":["builtin:apps","builtin:work"],"folders":[],"autoMembers":[],"knownProfileSerials":[],"knownWorkProfileSerials":[],"appsTabTitle":null,"appsTabColor":null,"mainTabOverrides":[$entry]}"""
        val invalid = listOf(
            valid.replace(",\"mainTabOverrides\":[$entry]", ""),
            valid.replace("[$entry]", "null"),
            valid.replace("[$entry]", "[true]"),
            valid.replace(entry, """{"visible":true}"""),
            valid.replace(entry, """{"key":$key}"""),
            valid.replace(entry, """{"key":$key,"visible":null}"""),
            valid.replace(entry, """{"key":$key,"visible":"true"}"""),
            valid.replace(entry, """{"key":$key,"visible":true,"visible":false}"""),
            valid.replace(entry, """{"key":$key,"visible":true,"extra":1}"""),
            valid.replace("[$entry]", "[$entry,$entry]"),
            valid.replace("[$entry]", """[$entry,{"key":$key,"visible":false}]"""),
            valid.replace("\"mainTabOverrides\":[$entry]", "\"mainTabOverrides\":[$entry],\"mainTabOverrides\":[]"),
            valid.replace("\"packageName\":\"example.calendar\"", "\"packageName\":\"\""),
            valid.replace("\"className\":\"Main\"", "\"className\":\" \""),
            valid.replace("\"userSerial\":10", "\"userSerial\":-1"),
            valid.replace("\"userSerial\":10", "\"userSerial\":1.5"),
            valid.replace("\"userSerial\":10", "\"userSerial\":\"10\""),
            valid.replace("\"shortcutId\":null", "\"shortcutId\":\"action\""),
            valid.replace("\"shortcutId\":null", "\"shortcutId\":null,\"legacyId\":\"legacy\""),
            valid.replace("\"className\":\"Main\"", "\"className\":\"Main\",\"className\":\"Other\""),
            valid.replace("\"version\":11", "\"version\":10"),
        )
        invalid.forEachIndexed { index, json ->
            val invalidFile = File(directory, "invalid-override-$index.json")
            invalidFile.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalidFile) }
            assertEquals(json, invalidFile.readText())
        }
    }

    @Test
    fun versionElevenRejectsMalformedUtf8WithoutOverwritingIt() {
        val corrupt = byteArrayOf(0x7b, 0xc3.toByte(), 0x28, 0x7d)
        file.writeBytes(corrupt)
        assertThrows(IOException::class.java) { DrawerGroupsStore(file) }
        assertTrue(corrupt.contentEquals(file.readBytes()))
    }

    @Test
    fun failedOverrideUpdatesLeaveStateAndFileUntouched() {
        val store = DrawerGroupsStore(file)
        val before = store.update { it.withMainTabOverride(personal, true).withMainTabOverride(work, false) }
        val bytes = file.readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            store.update { it.copy(mainTabOverrides = mapOf(shortcut to true)) }
        }
        assertEquals(before, store.state.value)
        assertTrue(bytes.contentEquals(file.readBytes()))

        val blocker = File(file.path + ".new")
        check(blocker.mkdir())
        File(blocker, "blocker").writeText("occupied")
        try {
            assertThrows(IOException::class.java) { store.update { it.withMainTabOverride(personal, null) } }
            assertEquals(before, store.state.value)
            assertTrue(bytes.contentEquals(file.readBytes()))
        } finally {
            blocker.deleteRecursively()
        }
        assertEquals(before, reopen("override-after-failure.json"))
        val foreign = """{"version":99,"foreign":true}"""
        file.writeText(foreign)
        assertThrows(IOException::class.java) { store.update { it.withMainTabOverride(personal, false) } }
        assertEquals(before, store.state.value)
        assertEquals(foreign, file.readText())
    }

    @Test
    fun editingVisibleSelectionsDoesNotRemoveUnavailableProfileMembers() {
        val store = DrawerGroupsStore(file)
        val folder = DrawerFolder(title = "People", includedApps = listOf(personal, work, unavailable))
        val tab = DrawerTab(title = "People", apps = listOf(personal, work, shortcut, unavailable), folderIds = listOf(folder.id))
        store.update { it.addingFolder(folder).addingTab(tab) }
        store.update { current ->
            current.copy(
                tabs = current.tabs.map { it.copy(apps = mergeVisibleAppSelection(it.apps, listOf(personal, other), listOf(other))) },
                folders = current.folders.map {
                    if (it.id == folder.id) it.copy(includedApps = mergeVisibleAppSelection(it.includedApps, listOf(personal, other), listOf(other))) else it
                },
            )
        }
        val saved = reopen("unavailable.json")
        assertEquals(listOf(work, shortcut, unavailable, other), saved.tabs.single().apps)
        assertEquals(listOf(work, unavailable, other), saved.folders.first { it.id == folder.id }.includedApps)
        assertEquals(listOf(folder.id), saved.tabs.single().folderIds)
    }

    @Test
    fun reorderingRenamingAndEnablingKeepStableIdsAndEmptyFolders() {
        val store = DrawerGroupsStore(file)
        val folder = DrawerFolder(title = "Empty", enabled = false)
        val first = DrawerTab(title = "First", folderIds = listOf(folder.id), color = 0xFFFF0000.toInt())
        val second = DrawerTab(title = "Second")
        store.update { it.addingFolder(folder).addingTab(first).addingTab(second) }
        store.update { current ->
            current.copy(
                tabs = current.tabs.map {
                    when (it.id) {
                        first.id -> it.copy(title = "Renamed first")
                        second.id -> it.copy(title = "Renamed second", keepAppsInMain = true)
                        else -> it
                    }
                },
                folders = current.folders.map {
                    if (it.id == folder.id) it.copy(title = "Renamed folder", enabled = true) else it
                },
            ).reorderingTabs(listOf(DRAWER_WORK_TAB_ID, second.id, DRAWER_APPS_TAB_ID, first.id))
        }
        val saved = reopen("reordered.json")
        assertEquals(listOf(DRAWER_WORK_TAB_ID, second.id, DRAWER_APPS_TAB_ID, first.id), saved.orderedTabIds)
        val customTabs = saved.tabs.filter { it.id == first.id || it.id == second.id }
        assertEquals(listOf(second.id, first.id), customTabs.map { it.id })
        assertEquals(listOf("Renamed second", "Renamed first"), customTabs.map { it.title })
        assertNull(customTabs.first().color)
        assertEquals(0xFFFF0000.toInt(), customTabs.last().color)
        assertTrue(customTabs.first().keepAppsInMain)
        assertEquals(listOf(folder.id), customTabs.last().folderIds)
        val savedFolder = saved.folders.first { it.id == folder.id }
        assertEquals(folder.id, savedFolder.id)
        assertEquals("Renamed folder", savedFolder.title)
        assertTrue(savedFolder.enabled)
        assertTrue(savedFolder.includedApps.isEmpty())
        assertTrue(savedFolder.excludedApps.isEmpty())
    }

    @Test
    fun smartConversionPersistsEffectiveSnapshotAndAllReferencingTabs() {
        val store = DrawerGroupsStore(file)
        val category = DrawerSmartCategory.GAMES
        val id = category.folderId
        val referring = DrawerTab(title = "Mixed", apps = listOf(work), folderIds = listOf(id))
        store.update { groups ->
            groups.copy(
                folders = groups.folders.map {
                    if (it.id == id) it.copy(enabled = true, keepAppsInMain = true, includedApps = listOf(unavailable), excludedApps = listOf(personal), color = 0xFFFF0000.toInt()) else it
                },
            ).addingTab(referring)
        }
        store.convertWithDiscovery(
            id,
            DrawerGroupDiscovery(
                members = DrawerSmartCategory.entries.associateWith {
                    if (it == category) listOf(personal, work, shortcut) else emptyList()
                },
                complete = true,
                observedKeys = setOf(personal, work, shortcut),
                profileSerials = setOf(10L, 11L),
            ),
            "Games",
        )
        val saved = reopen("converted.json")
        assertEquals(listOf(referring.id, id), saved.tabs.map { it.id })
        assertEquals(listOf(work, shortcut, unavailable), saved.tabs.first().apps)
        assertEquals(emptyList<String>(), saved.tabs.first().folderIds)
        assertEquals(listOf(work, shortcut, unavailable), saved.tabs.last().apps)
        assertTrue(saved.tabs.last().keepAppsInMain)
        assertEquals(0xFFFF0000.toInt(), saved.tabs.last().color)
        assertFalse(saved.folders.any { it.id == id })
    }

    @Test
    fun failedWriteDoesNotPublishOrReplaceTheLastGoodFile() {
        val store = DrawerGroupsStore(file)
        val folder = DrawerFolder(title = "Saved folder", includedApps = listOf(work, unavailable))
        val before = store.update { it.addingFolder(folder).addingTab(DrawerTab(title = "Saved", folderIds = listOf(folder.id))) }
        val bytes = file.readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            store.update { current ->
                current.copy(tabs = current.tabs.map { it.copy(folderIds = it.folderIds + "nonexistent-folder") })
            }
        }
        assertEquals(before, store.state.value)
        assertTrue(bytes.contentEquals(file.readBytes()))
        val stagingBlocker = File(file.path + ".new")
        check(stagingBlocker.mkdir())
        File(stagingBlocker, "blocker").writeText("occupied")
        try {
            assertThrows(IOException::class.java) {
                store.convertWithDiscovery(folder.id, DrawerGroupDiscovery(DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() }, true, emptySet(), setOf(11L)))
            }
            assertEquals(before, store.state.value)
            assertTrue(bytes.contentEquals(file.readBytes()))
        } finally {
            stagingBlocker.deleteRecursively()
        }
        assertEquals(before, reopen("after-failure.json"))
    }

    @Test
    fun moveTabUsesLatestOrderAndMissingOrBoundaryMovesDoNotWrite() {
        val store = DrawerGroupsStore(file)
        val first = DrawerTab(id = "custom:first", title = "First")
        val last = DrawerTab(id = "custom:last", title = "Last")
        val before = store.update { it.addingTab(first).addingTab(last) }
        val bytes = file.readBytes()

        store.moveTab("missing", -1)
        store.moveTab(DRAWER_APPS_TAB_ID, -1)
        store.moveTab(last.id, 1)
        assertEquals(before, store.state.value)
        assertTrue(bytes.contentEquals(file.readBytes()))

        store.moveTab(DRAWER_WORK_TAB_ID, -1)
        store.moveTab(last.id, -1)
        val expected = listOf(DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID, last.id, first.id)
        assertEquals(expected, store.state.value.orderedTabIds)
        assertEquals(expected, reopen("moved.json").orderedTabIds)
        assertThrows(IllegalArgumentException::class.java) { store.moveTab(first.id, 0) }
        assertThrows(IllegalArgumentException::class.java) { store.moveTab(first.id, 2) }
    }

    @Test
    fun concurrentMoveAndInsertBothSurvive() {
        val first = DrawerGroupsStore(file)
        val second = DrawerGroupsStore(file)
        val originalTab = DrawerTab(id = "custom:original", title = "Original")
        val newTab = DrawerTab(id = "custom:new", title = "New")
        first.addTab(originalTab)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val move = executor.submit {
                start.await()
                first.moveTab(DRAWER_WORK_TAB_ID, -1)
            }
            val insert = executor.submit {
                start.await()
                second.addTab(newTab, 0)
            }
            start.countDown()
            move.get(30, TimeUnit.SECONDS)
            insert.get(30, TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
        }
        val expected = listOf(newTab.id, DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID, originalTab.id)
        assertEquals(expected, first.state.value.orderedTabIds)
        assertEquals(expected, second.state.value.orderedTabIds)
        assertEquals(expected, reopen("concurrent-move-insert.json").orderedTabIds)
    }

    @Test
    fun freshMasterIsOnWithIndividualFoldersOffWithoutWritingOnReadOrRepeatedOn() {
        val store = DrawerGroupsStore(file)
        assertTrue(store.state.value.smartFoldersEnabled)
        assertTrue(store.state.value.folders.none { it.enabled })
        assertFalse(file.exists())
        store.setSmartFoldersEnabled(true)
        assertFalse(file.exists())
    }

    @Test
    fun masterAndIndividualResetAreOnePersistedSnapshotAndFailuresLeaveItUntouched() = runBlocking {
        val store = DrawerGroupsStore(file)
        val games = DrawerSmartCategory.GAMES
        val food = DrawerSmartCategory.FOOD
        val custom = DrawerFolder(id = "custom:folder", title = "Projects", enabled = true, includedApps = listOf(other))
        val tab = DrawerTab(id = "custom:tab", title = "Saved tab", folderIds = listOf(games.folderId, food.folderId, custom.id))
        val before = store.update { current ->
            current.copy(
                folders = current.folders.map {
                    when (it.smartCategory) {
                        games -> it.copy(title = "Arcade", enabled = true, keepAppsInMain = true, includedApps = listOf(work, unavailable), excludedApps = listOf(personal))
                        food -> it.copy(enabled = true)
                        else -> it
                    }
                } + custom,
                autoMembers = mapOf(games to listOf(personal, work)),
                knownProfileSerials = listOf(10L, 11L),
            ).addingTab(tab)
        }
        val initialBytes = file.readBytes()
        assertEquals(before, store.setSmartFoldersEnabled(true))
        assertTrue(initialBytes.contentEquals(file.readBytes()))
        assertEquals(before, reopen("before-master.json"))

        val published = mutableListOf<DrawerGroups>()
        val observer = launch(Dispatchers.Unconfined) {
            store.state.drop(1).take(2).collect { snapshot ->
                published += snapshot
                assertEquals(snapshot, reopen("master-published-${published.size}.json"))
            }
        }
        val off = store.setSmartFoldersEnabled(false)
        assertEquals(before.copy(smartFoldersEnabled = false), off)
        assertEquals(off, reopen("master-off.json"))
        val offBytes = file.readBytes()
        assertEquals(off, store.setSmartFoldersEnabled(false))
        assertTrue(offBytes.contentEquals(file.readBytes()))
        val blocker = File(file.path + ".new")
        check(blocker.mkdir())
        File(blocker, "blocker").writeText("occupied")
        try {
            assertThrows(IOException::class.java) { store.setSmartFoldersEnabled(true) }
            assertEquals(off, store.state.value)
            assertTrue(offBytes.contentEquals(file.readBytes()))
        } finally {
            blocker.deleteRecursively()
        }
        val on = store.setSmartFoldersEnabled(true)
        observer.join()
        assertEquals(listOf(off, on), published)
        val expected = before.copy(folders = before.folders.map {
            if (it.smartCategory != null) it.copy(enabled = false) else it
        })
        assertEquals(expected, on)
        assertEquals(on, reopen("master-on.json"))
        assertEquals(custom, on.folders.single { it.id == custom.id })
        val reenabled = store.update { current -> current.copy(folders = current.folders.map {
            if (it.id == games.folderId) it.copy(enabled = true) else it
        }) }
        val reenabledBytes = file.readBytes()
        assertEquals(reenabled, store.setSmartFoldersEnabled(true))
        assertTrue(reenabledBytes.contentEquals(file.readBytes()))
        assertEquals(reenabled, reopen("master-reenabled.json"))
    }

    @Test
    fun versionThreeLoadsEnabledSmartFoldersWithoutWritingOrResettingThem() {
        val legacy = """
            {"version":3,"tabs":[],"orderedTabIds":["builtin:apps","builtin:work"],
             "folders":[{"id":"smart:games","title":null,"enabled":true,"keepAppsInMain":false,
               "smartCategory":"GAMES","includedApps":[
                 {"packageName":"missing.app","className":"Main","userSerial":11,"shortcutId":"saved-action"}
               ],"excludedApps":[]}],
             "autoMembers":[],"knownProfileSerials":[11]}
        """.trimIndent()
        file.writeText(legacy)
        val store = DrawerGroupsStore(file)
        assertTrue(store.state.value.smartFoldersEnabled)
        assertTrue(store.state.value.folders.single().enabled)
        assertEquals(listOf(unavailable), store.state.value.folders.single().includedApps)
        assertEquals(legacy, file.readText())
        store.setSmartFoldersEnabled(true)
        assertEquals(legacy, file.readText())
        store.setSmartFoldersEnabled(false)
        assertTrue(reopen("legacy-off.json").folders.single().enabled)
        val on = store.setSmartFoldersEnabled(true)
        assertFalse(on.folders.single().enabled)
        assertEquals(listOf(unavailable), on.folders.single().includedApps)
        assertEquals(on, reopen("legacy-on.json"))
    }

    @Test
    fun versionOneReadsAndMigratesFullTabOrderWithoutLosingMembers() {
        val legacy = """
            {
              "version": 1,
              "tabs": [
                {"id":"legacy:first","title":"First","keepAppsInMain":false,"apps":[
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null},
                  {"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null},
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":"new-event"}
                ],"folderIds":["legacy:folder"]},
                {"id":"legacy:second","title":"Second","keepAppsInMain":true,"apps":[],"folderIds":[]}
              ],
              "folders": [
                {"id":"legacy:folder","title":"Folder","enabled":true,"keepAppsInMain":true,
                 "smartCategory":null,"includedApps":[
                   {"packageName":"missing.app","className":"Main","userSerial":11,"shortcutId":"saved-action"}
                 ],"excludedApps":[]}
              ]
            }
        """.trimIndent()
        file.writeText(legacy)
        val store = DrawerGroupsStore(file)
        assertTrue(store.state.value.smartFoldersEnabled)
        assertEquals(listOf(DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID, "legacy:first", "legacy:second"), store.state.value.orderedTabIds)
        assertEquals(listOf(personal, work, shortcut), store.state.value.tabs.first().apps)
        assertTrue(store.state.value.tabs.all { it.color == null })
        store.update { it }
        assertEquals(legacy, file.readText())
        store.reorderTabs(listOf("legacy:first", DRAWER_WORK_TAB_ID, "legacy:second", DRAWER_APPS_TAB_ID))
        store.addTab(DrawerTab(title = "Third", id = "legacy:third"), 2)
        store.removeTab("legacy:second")
        val converted = store.convertWithDiscovery("legacy:folder", DrawerGroupDiscovery(DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() }, true, emptySet(), setOf(10L, 11L)))
        assertEquals(listOf("legacy:first", DRAWER_WORK_TAB_ID, "legacy:third", DRAWER_APPS_TAB_ID, "legacy:folder"), converted.orderedTabIds)
        assertEquals(listOf(personal, work, shortcut, unavailable), converted.tabs.first().apps)
        assertEquals(emptyList<String>(), converted.tabs.first().folderIds)
        assertEquals(converted, reopen("migrated-v2.json"))
        val bytes = file.readBytes()
        assertThrows(IllegalArgumentException::class.java) { store.removeTab(DRAWER_APPS_TAB_ID) }
        assertThrows(IllegalArgumentException::class.java) {
            store.reorderTabs(listOf(DRAWER_WORK_TAB_ID, "legacy:first", "legacy:third", DRAWER_APPS_TAB_ID, DRAWER_APPS_TAB_ID))
        }
        assertEquals(converted, store.state.value)
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    @Test
    fun versionNineMigratesAppsTabMetadataWithoutLosingGroups() {
        val legacy = """
            {"version":9,"smartFoldersEnabled":true,
             "tabs":[
               {"id":"tab:first","title":"First","keepAppsInMain":false,"color":-65536,
                "apps":[
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null},
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":"new-event"}
                ],"folderIds":["folder:parent"]},
               {"id":"tab:second","title":"Second","keepAppsInMain":true,"color":null,
                "apps":[{"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}],
                "folderIds":[]}
             ],
             "orderedTabIds":["tab:first","builtin:work","builtin:apps","tab:second"],
             "folders":[
               {"id":"folder:child","title":"Child","enabled":true,"keepAppsInMain":true,"color":-16776961,
                "smartCategory":null,"includedApps":[
                  {"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}
                ],"excludedApps":[],"memberOrder":[],"folderIds":[]},
               {"id":"folder:parent","title":"Parent","enabled":true,"keepAppsInMain":false,"color":null,
                "smartCategory":null,"includedApps":[
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null},
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":"new-event"}
                ],"excludedApps":[],"memberOrder":[
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":"new-event"},
                  {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null}
                ],"folderIds":["folder:child"]}
             ],
             "autoMembers":[{"category":"GAMES","apps":[
               {"packageName":"missing.app","className":"Main","userSerial":11,"shortcutId":"saved-action"}
             ]}],"knownProfileSerials":[10,11],"knownWorkProfileSerials":[11]}
        """.trimIndent()
        file.writeText(legacy)
        val store = DrawerGroupsStore(file)
        val original = store.state.value
        assertNull(original.appsTabTitle)
        assertNull(original.appsTabColor)
        assertEquals(listOf("tab:first", DRAWER_WORK_TAB_ID, DRAWER_APPS_TAB_ID, "tab:second"), original.orderedTabIds)
        assertEquals(listOf(personal, shortcut), original.tabs.first().apps)
        assertEquals(listOf(work), original.tabs.last().apps)
        assertEquals(0xFFFF0000.toInt(), original.tabs.first().color)
        assertEquals(listOf("folder:parent"), original.tabs.first().folderIds)
        assertEquals(listOf("folder:child"), original.folders.last().folderIds)
        assertEquals(listOf(shortcut, personal), original.folders.last().memberOrder)
        assertEquals(listOf(unavailable), original.autoMembers[DrawerSmartCategory.GAMES])
        assertEquals(listOf(10L, 11L), original.knownProfileSerials)
        assertEquals(listOf(11L), original.knownWorkProfileSerials)
        assertEquals(legacy, file.readText())
        assertEquals(original, store.update { it })
        assertEquals(legacy, file.readText())

        val migrated = store.update { it.copy(smartFoldersEnabled = false) }
        assertEquals(original.copy(smartFoldersEnabled = false), migrated)
        assertEquals(migrated, reopen("apps-v9-migrated.json"))
        val migratedJson = file.readText()
        assertTrue(migratedJson.contains("\"version\":11"))
        assertTrue(migratedJson.contains("\"appsTabTitle\":null"))
        assertTrue(migratedJson.contains("\"appsTabColor\":null"))

        val unnamed = store.update { it.copy(appsTabTitle = "", appsTabColor = 0xFF123456.toInt()) }
        assertEquals(migrated.copy(appsTabTitle = "", appsTabColor = 0xFF123456.toInt()), unnamed)
        assertEquals(unnamed, reopen("apps-unnamed.json"))
        val named = store.update { it.copy(appsTabTitle = "Personal", appsTabColor = null) }
        assertEquals(unnamed.copy(appsTabTitle = "Personal", appsTabColor = null), named)
        assertEquals(named, reopen("apps-named.json"))
        val reset = store.update { it.copy(appsTabTitle = null, appsTabColor = null) }
        assertEquals(migrated, reset)
        assertEquals(reset, reopen("apps-reset.json"))

        val before = file.readBytes()
        for (color in listOf(0x00123456, 0xFE123456.toInt())) {
            assertThrows(IllegalArgumentException::class.java) {
                store.update { it.copy(appsTabTitle = "Not saved", appsTabColor = color) }
            }
            assertEquals(reset, store.state.value)
            assertTrue(before.contentEquals(file.readBytes()))
        }
        assertEquals(reset, reopen("apps-after-invalid.json"))
    }

    @Test
    fun malformedAppsTabFieldsAndLegacyExtrasNeverOverwriteData() {
        val valid = """{"version":10,"smartFoldersEnabled":true,"tabs":[],"orderedTabIds":["builtin:apps","builtin:work"],"folders":[],"autoMembers":[],"knownProfileSerials":[],"knownWorkProfileSerials":[],"appsTabTitle":null,"appsTabColor":null}"""
        val old = valid.replace("\"version\":10", "\"version\":9")
        val invalid = listOf(
            valid.replace(",\"appsTabTitle\":null", ""),
            valid.replace(",\"appsTabColor\":null", ""),
            valid.replace("\"appsTabTitle\":null", "\"appsTabTitle\":false"),
            valid.replace("\"appsTabTitle\":null", "\"appsTabTitle\":42"),
            valid.replace("\"appsTabTitle\":null", "\"appsTabTitle\":null,\"appsTabTitle\":\"duplicate\""),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":0"),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":-2147483648"),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":2147483648"),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":-2147483649"),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":1.5"),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":\"red\""),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":true"),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":null,\"appsTabColor\":-65536"),
            valid.replace("\"appsTabColor\":null", "\"appsTabColor\":null,\"extra\":true"),
            old,
            old.replace(",\"appsTabTitle\":null", ""),
            old.replace(",\"appsTabColor\":null", ""),
        )
        invalid.forEachIndexed { index, json ->
            val invalidFile = File(directory, "invalid-apps-tab-$index.json")
            invalidFile.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalidFile) }
            assertEquals(json, invalidFile.readText())
        }
    }

    @Test
    fun unnamedGroupsSurviveEverySchemaMigrationAndIndependentRemoval() {
        for (version in 1..10) {
            val legacy = File(directory, "unnamed-v$version.json")
            val order = if (version >= 2) {
                """, "orderedTabIds":["builtin:apps","builtin:work","legacy:first","legacy:second"]"""
            } else ""
            val discovery = if (version >= 3) """, "autoMembers":[],"knownProfileSerials":[11]""" else ""
            val smart = if (version >= 4) """, "smartFoldersEnabled":true""" else ""
            val members = if (version >= 5) """, "memberOrder":[]""" else ""
            val children = if (version >= 6) """, "folderIds":[]""" else ""
            val color = if (version >= 7) """, "color":null""" else ""
            val identities = if (version >= 8) """, "knownWorkProfileSerials":[11]""" else ""
            val folderColor = if (version >= 9) """, "color":null""" else ""
            val apps = if (version >= 10) """, "appsTabTitle":null,"appsTabColor":null""" else ""
            val json = """
                {"version":$version,
                 "tabs":[
                   {"id":"legacy:first","title":"","keepAppsInMain":true,
                    "apps":[{"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}],
                    "folderIds":[]$color},
                   {"id":"legacy:second","title":"","keepAppsInMain":false,
                    "apps":[{"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null}],
                    "folderIds":[]$color}],
                 "folders":[{"id":"legacy:folder","title":"","enabled":true,"keepAppsInMain":false,"smartCategory":null,"includedApps":[],"excludedApps":[]$members$children$folderColor}]$order$discovery$smart$identities$apps}
            """.trimIndent()
            legacy.writeText(json)
            val store = DrawerGroupsStore(legacy)
            val original = store.state.value
            assertTrue(original.mainTabOverrides.isEmpty())
            assertNull(original.appsTabTitle)
            assertNull(original.appsTabColor)
            assertEquals(listOf("", ""), original.tabs.map { it.title })
            assertEquals(listOf("legacy:first", "legacy:second"), original.tabs.map { it.id })
            assertEquals("", original.folders.single().title)
            assertEquals(listOf(work), original.tabs.first().apps)
            assertEquals(if (version >= 8) listOf(11L) else emptyList<Long>(), original.knownWorkProfileSerials)
            assertEquals(json, legacy.readText())

            store.reorderTabs(listOf("legacy:second", DRAWER_APPS_TAB_ID, "legacy:first", DRAWER_WORK_TAB_ID))
            val copy = File(directory, "unnamed-v$version-reopened.json")
            legacy.copyTo(copy)
            val reopened = DrawerGroupsStore(copy)
            assertEquals(listOf("legacy:second", DRAWER_APPS_TAB_ID, "legacy:first", DRAWER_WORK_TAB_ID), reopened.state.value.orderedTabIds)
            assertEquals(listOf("", ""), reopened.state.value.tabs.map { it.title })
            assertEquals(original.folders, reopened.state.value.folders)
            assertEquals(original.knownProfileSerials, reopened.state.value.knownProfileSerials)
            assertEquals(original.knownWorkProfileSerials, reopened.state.value.knownWorkProfileSerials)
            reopened.removeTab("legacy:first")
            val afterRemove = File(directory, "unnamed-v$version-removed.json")
            copy.copyTo(afterRemove)
            val saved = DrawerGroupsStore(afterRemove).state.value
            assertEquals(listOf("legacy:second", DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), saved.orderedTabIds)
            assertEquals(listOf(DrawerTab(id = "legacy:second", title = "", apps = listOf(personal))), saved.tabs)
            assertEquals(original.folders, saved.folders)
            assertEquals(original.knownWorkProfileSerials, saved.knownWorkProfileSerials)
        }
    }

    @Test
    fun unnamedFoldersRoundTripWithNestedMembershipAndCanBeEditedOrRemoved() {
        val store = DrawerGroupsStore(file)
        val child = DrawerFolder(id = "folder:child", title = "", includedApps = listOf(work))
        val parent = DrawerFolder(id = "folder:parent", title = "", includedApps = listOf(personal), folderIds = listOf(child.id))
        val tab = DrawerTab(id = "tab:folders", title = "", folderIds = listOf(parent.id))
        store.update { it.addingFolder(child).addingFolder(parent).addingTab(tab) }
        store.rememberProfileSerials(setOf(10L, 11L), setOf(11L))
        val before = reopen("unnamed-folder-before.json")
        assertEquals(parent, before.folders.first { it.id == parent.id })
        assertEquals(child, before.folders.first { it.id == child.id })
        assertEquals(listOf(personal, work), before.tabApps(tab.id, emptyMap()))
        assertEquals(listOf(11L), before.knownWorkProfileSerials)

        store.update { groups -> groups.copy(folders = groups.folders.map {
            if (it.id == parent.id) it.copy(title = "Renamed") else it
        }) }
        assertEquals("Renamed", reopen("unnamed-folder-renamed.json").folders.first { it.id == parent.id }.title)
        store.update { groups -> groups.copy(folders = groups.folders.map {
            if (it.id == parent.id) it.copy(title = "") else it
        }) }
        store.removeFolder(child.id)
        val after = reopen("unnamed-folder-after.json")
        assertEquals("", after.folders.first { it.id == parent.id }.title)
        assertEquals(emptyList<String>(), after.folders.first { it.id == parent.id }.folderIds)
        assertEquals(listOf(parent.id), after.tabs.single().folderIds)
        assertEquals(listOf(personal), after.tabApps(tab.id, emptyMap()))
        assertEquals(listOf(11L), after.knownWorkProfileSerials)
    }

    @Test
    fun malformedCustomOrSmartFolderNamesDoNotOverwriteSavedData() {
        val invalidFolders = listOf(
            """{"id":"folder","title":null,"enabled":true,"keepAppsInMain":false,"smartCategory":null,"includedApps":[],"excludedApps":[]}""",
            """{"id":"folder","title":42,"enabled":true,"keepAppsInMain":false,"smartCategory":null,"includedApps":[],"excludedApps":[]}""",
            """{"id":"smart:games","title":"","enabled":true,"keepAppsInMain":false,"smartCategory":"GAMES","includedApps":[],"excludedApps":[]}""",
        )
        invalidFolders.forEachIndexed { index, folder ->
            val invalid = File(directory, "invalid-folder-title-$index.json")
            val json = """{"version":1,"tabs":[],"folders":[$folder]}"""
            invalid.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalid) }
            assertEquals(json, invalid.readText())
        }
    }

    @Test
    fun missingNullNonStringOrDuplicateTabTitlesRemainCorrupt() {
        val titles = listOf("", ",\"title\":null", ",\"title\":42", ",\"title\":\"\",\"title\":\"duplicate\"")
        titles.forEachIndexed { index, title ->
            val invalid = File(directory, "invalid-tab-title-$index.json")
            val json = """
                {"version":1,"tabs":[{"id":"tab"$title,"keepAppsInMain":false,"apps":[],"folderIds":[]}],
                 "folders":[]}
            """.trimIndent()
            invalid.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalid) }
            assertEquals(json, invalid.readText())
        }
    }

    @Test
    fun legacyFolderColorsMigrateWithoutLosingProfilesOrNestedMembership() {
        for (version in 1..8) {
            val legacy = File(directory, "folder-color-v$version.json")
            val order = if (version >= 2) """, "orderedTabIds":["builtin:apps","builtin:work","legacy:tab"]""" else ""
            val discovery = if (version >= 3) """, "autoMembers":[],"knownProfileSerials":[10,11]""" else ""
            val smart = if (version >= 4) """, "smartFoldersEnabled":true""" else ""
            val members = if (version >= 5) """, "memberOrder":[]""" else ""
            val parentChildren = if (version >= 6) """, "folderIds":["smart:games"]""" else ""
            val childChildren = if (version >= 6) """, "folderIds":[]""" else ""
            val tabColor = if (version >= 7) """, "color":-16776961""" else ""
            val identities = if (version >= 8) """, "knownWorkProfileSerials":[11]""" else ""
            val json = """
                {"version":$version,
                 "tabs":[{"id":"legacy:tab","title":"Tab","keepAppsInMain":true,
                   "apps":[{"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}],
                   "folderIds":["legacy:folder"]$tabColor}],
                 "folders":[
                   {"id":"legacy:folder","title":"Folder","enabled":true,"keepAppsInMain":false,
                    "smartCategory":null,"includedApps":[{"packageName":"missing.app","className":"Main","userSerial":11,"shortcutId":"saved-action"}],
                    "excludedApps":[]$members$parentChildren},
                   {"id":"smart:games","title":null,"enabled":true,"keepAppsInMain":true,
                    "smartCategory":"GAMES","includedApps":[{"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null}],
                    "excludedApps":[{"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}]$members$childChildren}
                 ]$order$discovery$smart$identities}
            """.trimIndent()
            legacy.writeText(json)
            val store = DrawerGroupsStore(legacy)
            val original = store.state.value
            assertTrue(original.folders.all { it.color == null })
            assertEquals(json, legacy.readText())
            assertEquals(listOf(unavailable), original.folders.first().includedApps)
            assertEquals(listOf(personal), original.folders.last().includedApps)
            assertEquals(listOf(work), original.folders.last().excludedApps)
            assertEquals(if (version >= 6) listOf("smart:games") else emptyList<String>(), original.folders.first().folderIds)
            assertEquals(if (version >= 8) listOf(11L) else emptyList<Long>(), original.knownWorkProfileSerials)

            val saved = store.update { current -> current.copy(folders = current.folders.map {
                it.copy(color = if (it.smartCategory == null) 0xFFFF0000.toInt() else 0xFF009688.toInt())
            }) }
            assertEquals(original.copy(folders = original.folders.map {
                it.copy(color = if (it.smartCategory == null) 0xFFFF0000.toInt() else 0xFF009688.toInt())
            }), saved)
            assertTrue(legacy.readText().contains("\"version\":11"))
            val copy = File(directory, "folder-color-v$version-reopened.json")
            legacy.copyTo(copy)
            assertEquals(saved, DrawerGroupsStore(copy).state.value)
        }
    }

    @Test
    fun folderColorsAreOpaqueAndFailedWritesDoNotPublish() {
        val store = DrawerGroupsStore(file)
        val folder = DrawerFolder(title = "Saved", includedApps = listOf(work, unavailable), color = 0xFFFF0000.toInt())
        val before = store.addFolder(folder)
        val bytes = file.readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            store.update { groups -> groups.copy(folders = groups.folders.map {
                if (it.id == folder.id) it.copy(color = 0x00123456) else it
            }) }
        }
        assertEquals(before, store.state.value)
        assertTrue(bytes.contentEquals(file.readBytes()))
        val blocker = File(file.path + ".new")
        check(blocker.mkdir())
        File(blocker, "blocker").writeText("occupied")
        try {
            assertThrows(IOException::class.java) {
                store.update { groups -> groups.copy(folders = groups.folders.map {
                    if (it.id == folder.id) it.copy(color = null) else it
                }) }
            }
            assertEquals(before, store.state.value)
            assertTrue(bytes.contentEquals(file.readBytes()))
        } finally {
            blocker.deleteRecursively()
        }
        assertEquals(before, reopen("folder-color-after-failure.json"))
    }

    @Test
    fun malformedFolderColorsAndLegacyColorFieldsAreNeverOverwritten() {
        val colors = listOf("", ",\"color\":1193046", ",\"color\":2147483648",
            ",\"color\":\"red\"", ",\"color\":-65536,\"color\":-1",
            ",\"color\":-2147483649", ",\"color\":-2147483648", ",\"color\":1.5")
        colors.forEachIndexed { index, color ->
            val invalid = File(directory, "invalid-folder-color-$index.json")
            val json = """
                {"version":9,"smartFoldersEnabled":true,"tabs":[],
                 "orderedTabIds":["builtin:apps","builtin:work"],
                 "folders":[{"id":"folder","title":"Folder","enabled":true,"keepAppsInMain":false,
                   "smartCategory":null,"includedApps":[],"excludedApps":[],"memberOrder":[],"folderIds":[]$color}],
                 "autoMembers":[],"knownProfileSerials":[],"knownWorkProfileSerials":[]}
            """.trimIndent()
            invalid.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalid) }
            assertEquals(json, invalid.readText())
        }
        val legacy = File(directory, "unexpected-v8-folder-color.json")
        val json = """
            {"version":8,"smartFoldersEnabled":true,"tabs":[],
             "orderedTabIds":["builtin:apps","builtin:work"],
             "folders":[{"id":"folder","title":"Folder","enabled":true,"keepAppsInMain":false,
               "smartCategory":null,"includedApps":[],"excludedApps":[],"memberOrder":[],"folderIds":[],"color":null}],
             "autoMembers":[],"knownProfileSerials":[],"knownWorkProfileSerials":[]}
        """.trimIndent()
        legacy.writeText(json)
        assertThrows(IOException::class.java) { DrawerGroupsStore(legacy) }
        assertEquals(json, legacy.readText())
    }

    @Test
    fun legacyTabColorsMigrateWithoutLosingProfilesOrFolders() {
        for (version in 1..7) {
            val legacy = File(directory, "color-v$version.json")
            val order = if (version >= 2) """, "orderedTabIds":["builtin:apps","builtin:work","legacy:tab"]""" else ""
            val discovery = if (version >= 3) """, "autoMembers":[],"knownProfileSerials":[11]""" else ""
            val smart = if (version >= 4) """, "smartFoldersEnabled":true""" else ""
            val members = if (version >= 5) """, "memberOrder":[]""" else ""
            val children = if (version >= 6) """, "folderIds":[]""" else ""
            val color = if (version >= 7) """, "color":null""" else ""
            val json = """
                {"version":$version,
                 "tabs":[{"id":"legacy:tab","title":"Legacy","keepAppsInMain":true,
                   "apps":[{"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}],
                   "folderIds":["legacy:folder"]$color}],
                 "folders":[{"id":"legacy:folder","title":"Folder","enabled":true,"keepAppsInMain":false,
                   "smartCategory":null,"includedApps":[{"packageName":"missing.app","className":"Main","userSerial":11,"shortcutId":"saved-action"}],
                   "excludedApps":[]$members$children}]$order$discovery$smart}
            """.trimIndent()
            legacy.writeText(json)
            val store = DrawerGroupsStore(legacy)
            val original = store.state.value
            assertNull(original.tabs.single().color)
            assertTrue(original.knownWorkProfileSerials.isEmpty())
            assertEquals(json, legacy.readText())
            assertEquals(listOf(work), original.tabs.single().apps)
            assertEquals(listOf(unavailable), original.folders.single().includedApps)
            store.update { current ->
                current.copy(tabs = current.tabs.map { it.copy(title = "Renamed", color = 0xFFFF0000.toInt()) })
                    .reorderingTabs(listOf("legacy:tab", DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID))
            }
            val copy = File(directory, "color-v$version-reopened.json")
            legacy.copyTo(copy)
            val saved = DrawerGroupsStore(copy).state.value
            assertEquals(0xFFFF0000.toInt(), saved.tabs.single().color)
            assertEquals("Renamed", saved.tabs.single().title)
            assertEquals(listOf(work), saved.tabs.single().apps)
            assertEquals(listOf("legacy:folder"), saved.tabs.single().folderIds)
            assertEquals(original.folders, saved.folders)
            assertEquals(original.knownProfileSerials, saved.knownProfileSerials)
            assertTrue(saved.knownWorkProfileSerials.isEmpty())
            assertEquals(listOf("legacy:tab", DRAWER_APPS_TAB_ID, DRAWER_WORK_TAB_ID), saved.orderedTabIds)
            val bytes = legacy.readBytes()
            assertThrows(IllegalArgumentException::class.java) {
                store.update { current -> current.copy(tabs = current.tabs.map { it.copy(color = 0x00123456) }) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                store.addTab(DrawerTab(id = "legacy:tab", title = "Duplicate"))
            }
            assertEquals(saved, store.state.value)
            assertTrue(bytes.contentEquals(legacy.readBytes()))
            store.update { current -> current.copy(tabs = current.tabs.map { it.copy(color = null) }) }
            val reset = File(directory, "color-v$version-reset.json")
            legacy.copyTo(reset)
            assertNull(DrawerGroupsStore(reset).state.value.tabs.single().color)
        }
    }

    @Test
    fun verifiedWorkProfilesPersistAtomicallyWithoutClassifyingUnknownProfiles() = runBlocking {
        val store = DrawerGroupsStore(file)
        val tab = DrawerTab(title = "Saved", apps = listOf(work, unavailable))
        store.addTab(tab)
        val access = DrawerProfileAccess(
            availableSerials = setOf(10L, 11L), complete = false,
            reportedSerials = setOf(10L, 11L, 12L, 13L, 14L), personalSerial = 10L,
            workSerial = 11L, nonWorkSerials = setOf(12L), unidentifiedSerials = setOf(13L),
            managedWorkSerials = setOf(11L, 12L, 13L, 14L),
        )
        assertEquals(setOf(11L, 14L), access.verifiedWorkProfileSerials())
        assertTrue(access.copy(workSerial = null).verifiedWorkProfileSerials().isEmpty())
        val observer = launch(Dispatchers.Unconfined) {
            val published = store.state.drop(1).first()
            assertEquals(published, reopen("work-published.json"))
        }
        val saved = store.rememberProfileSerials(access.reportedSerials, access.verifiedWorkProfileSerials())
        observer.join()
        assertEquals(listOf(10L, 11L, 12L, 13L, 14L), saved.knownProfileSerials)
        assertEquals(listOf(11L, 14L), saved.knownWorkProfileSerials)
        assertEquals(listOf(work, unavailable), saved.tabs.single().apps)
        assertEquals(saved, reopen("work-saved.json"))
        assertThrows(UnsupportedOperationException::class.java) { (saved.knownWorkProfileSerials as MutableList<Long>).clear() }

        val bytes = file.readBytes()
        assertEquals(saved, store.rememberProfileSerials(setOf(10L)))
        assertTrue(bytes.contentEquals(file.readBytes()))
        assertThrows(IllegalArgumentException::class.java) {
            store.rememberProfileSerials(setOf(10L), setOf(12L))
        }
        val blocker = File(file.path + ".new")
        check(blocker.mkdir())
        File(blocker, "blocker").writeText("occupied")
        try {
            assertThrows(IOException::class.java) { store.rememberProfileSerials(setOf(10L, 22L), setOf(22L)) }
            assertEquals(saved, store.state.value)
            assertTrue(bytes.contentEquals(file.readBytes()))
        } finally {
            blocker.deleteRecursively()
        }
        assertEquals(saved, reopen("work-after-failure.json"))
    }

    @Test
    fun malformedWorkProfileIdentityNeverOverwritesGroupData() {
        val fields = listOf(
            "",
            """, "knownWorkProfileSerials":[-1]""",
            """, "knownWorkProfileSerials":[11,11]""",
            """, "knownWorkProfileSerials":[12]""",
            """, "knownWorkProfileSerials":["11"]""",
        )
        fields.forEachIndexed { index, identities ->
            val invalid = File(directory, "invalid-work-$index.json")
            val json = """
                {"version":8,"smartFoldersEnabled":true,"tabs":[],
                 "orderedTabIds":["builtin:apps","builtin:work"],"folders":[],
                 "autoMembers":[],"knownProfileSerials":[10,11]$identities}
            """.trimIndent()
            invalid.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalid) }
            assertEquals(json, invalid.readText())
        }
        val invalidVersion7 = File(directory, "invalid-work-version-7.json")
        val version7Json = """
            {"version":7,"smartFoldersEnabled":true,"tabs":[],
             "orderedTabIds":["builtin:apps","builtin:work"],"folders":[],
             "autoMembers":[],"knownProfileSerials":[],"knownWorkProfileSerials":[]}
        """.trimIndent()
        invalidVersion7.writeText(version7Json)
        assertThrows(IOException::class.java) { DrawerGroupsStore(invalidVersion7) }
        assertEquals(version7Json, invalidVersion7.readText())
    }

    @Test
    fun malformedTabColorsNeverOverwriteSavedFiles() {
        val colors = listOf("", ",\"color\":1193046", ",\"color\":2147483648",
            ",\"color\":\"red\"", ",\"color\":-65536,\"color\":-1")
        colors.forEachIndexed { index, color ->
            val invalid = File(directory, "invalid-color-$index.json")
            val json = """
                {"version":7,"smartFoldersEnabled":true,
                 "tabs":[{"id":"tab","title":"Tab","keepAppsInMain":false,"apps":[],"folderIds":[]$color}],
                 "orderedTabIds":["builtin:apps","builtin:work","tab"],"folders":[],
                 "autoMembers":[],"knownProfileSerials":[]}
            """.trimIndent()
            invalid.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalid) }
            assertEquals(json, invalid.readText())
        }
    }

    @Test
    fun unknownCorruptAndExternallyChangedFilesAreNeverOverwritten() {
        val invalidFiles = listOf(
            "{\"version\":3,\"tabs\":[],\"folders\":[]}",
            "{\"version\":12,\"smartFoldersEnabled\":true,\"tabs\":[],\"orderedTabIds\":[\"builtin:apps\",\"builtin:work\"],\"folders\":[],\"autoMembers\":[],\"knownProfileSerials\":[],\"knownWorkProfileSerials\":[],\"appsTabTitle\":null,\"appsTabColor\":null,\"mainTabOverrides\":[]}",
            "{\"version\":4,\"tabs\":[],\"orderedTabIds\":[\"builtin:apps\",\"builtin:work\"],\"folders\":[],\"autoMembers\":[],\"knownProfileSerials\":[]}",
            "{\"version\":4,\"smartFoldersEnabled\":\"true\",\"tabs\":[],\"orderedTabIds\":[\"builtin:apps\",\"builtin:work\"],\"folders\":[],\"autoMembers\":[],\"knownProfileSerials\":[]}",
            "{\"version\":3,\"smartFoldersEnabled\":true,\"tabs\":[],\"orderedTabIds\":[\"builtin:apps\",\"builtin:work\"],\"folders\":[],\"autoMembers\":[],\"knownProfileSerials\":[]}",
            "{\"version\":2,\"tabs\":[],\"orderedTabIds\":[\"builtin:apps\",\"builtin:apps\"],\"folders\":[]}",
            "{\"version\":1,\"tabs\":[],\"folders\":[],\"future\":true}",
            "{\"version\":1,\"version\":1,\"tabs\":[],\"folders\":[]}",
            "{\"version\":5,\"smartFoldersEnabled\":true,\"tabs\":[],\"orderedTabIds\":[\"builtin:apps\",\"builtin:work\"],\"folders\":[{\"id\":\"custom:folder\",\"title\":\"Folder\",\"enabled\":true,\"keepAppsInMain\":false,\"smartCategory\":null,\"includedApps\":[],\"excludedApps\":[]}],\"autoMembers\":[],\"knownProfileSerials\":[]}",
            "{\"version\":4,\"smartFoldersEnabled\":true,\"tabs\":[],\"orderedTabIds\":[\"builtin:apps\",\"builtin:work\"],\"folders\":[{\"id\":\"custom:folder\",\"title\":\"Folder\",\"enabled\":true,\"keepAppsInMain\":false,\"smartCategory\":null,\"includedApps\":[],\"excludedApps\":[],\"memberOrder\":[]}],\"autoMembers\":[],\"knownProfileSerials\":[]}",
            "{not valid json",
        )
        invalidFiles.forEachIndexed { index, value ->
            val invalid = File(directory, "invalid-$index.json")
            invalid.writeText(value)
            assertThrows(IOException::class.java) { DrawerGroupsStore(invalid) }
            assertEquals(value, invalid.readText())
        }
        val store = DrawerGroupsStore(file)
        val before = store.update { it.addingTab(DrawerTab(title = "Saved")) }
        val unknown = invalidFiles.first()
        file.writeText(unknown)
        assertThrows(IOException::class.java) { store.update { it.removingTab(before.tabs.single().id) } }
        assertEquals(before, store.state.value)
        assertEquals(unknown, file.readText())
    }

    @Test
    fun versionFourFolderLoadsWithoutAnOrderAndMigratesOnSort() {
        file.writeText("""
            {"version":4,"smartFoldersEnabled":true,"tabs":[],
             "orderedTabIds":["builtin:apps","builtin:work"],
             "folders":[{"id":"legacy:folder","title":"Legacy","enabled":true,
               "keepAppsInMain":false,"smartCategory":null,"includedApps":[
                 {"packageName":"example.calendar","className":"Main","userSerial":10,"shortcutId":null},
                 {"packageName":"example.calendar","className":"Main","userSerial":11,"shortcutId":null}
               ],"excludedApps":[]}],
             "autoMembers":[],"knownProfileSerials":[]}
        """.trimIndent())
        val store = DrawerGroupsStore(file)
        val folder = store.state.value.folders.single()
        assertTrue(folder.memberOrder.isEmpty())
        assertEquals(listOf(personal, work), folder.includedApps)
        assertEquals(listOf(personal, work), store.state.value.folderApps(folder.id, store.state.value.cachedAutoMembers()))

        val labels = mapOf(personal to "Zulu", work to "Alpha")
        store.update { it.sortingFolder(folder.id, labels, Locale.US) }
        val saved = reopen("migrated-v4-folder.json")
        assertEquals(listOf(work, personal), saved.folderApps(folder.id, saved.cachedAutoMembers()))
        assertEquals(listOf(personal, work), saved.folders.single().includedApps)
    }

    @Test
    fun sortedCustomAndSmartFolderOrdersSurviveReopenWithoutChangingMembership() {
        val store = DrawerGroupsStore(file)
        val custom = DrawerFolder(title = "Custom", includedApps = listOf(personal, unavailable, work))
        val category = DrawerSmartCategory.GAMES
        store.update { groups ->
            groups.copy(
                folders = groups.folders.map {
                    if (it.smartCategory == category) it.copy(includedApps = listOf(work)) else it
                } + custom,
                autoMembers = mapOf(category to listOf(personal, unavailable)),
            )
        }
        val labels = mapOf(personal to "Zulu", work to "Alpha")
        store.update { it.sortingFolder(custom.id, labels, Locale.US).sortingFolder(category.folderId, labels, Locale.US) }
        val saved = reopen("sorted-folders.json")
        assertEquals(listOf(work, unavailable, personal), saved.folderApps(custom.id, saved.cachedAutoMembers()))
        assertEquals(listOf(work, unavailable, personal), saved.folderApps(category.folderId, saved.cachedAutoMembers()))
        assertEquals(custom.includedApps, saved.folders.single { it.id == custom.id }.includedApps)
        assertEquals(listOf(personal, unavailable), saved.autoMembers[category])
        assertEquals(listOf(work), saved.folders.single { it.id == category.folderId }.includedApps)
        assertEquals(store.state.value, saved)
    }

    @Test
    fun sameFileInstancesSerializeConcurrentChanges() {
        val first = DrawerGroupsStore(file)
        val second = DrawerGroupsStore(file)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val tasks = listOf(first, second).mapIndexed { index, store ->
                executor.submit {
                    start.await()
                    repeat(4) { number ->
                        store.update { it.addingTab(DrawerTab(title = "$index-$number")) }
                    }
                }
            }
            start.countDown()
            tasks.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
        assertEquals((0..1).flatMap { index -> (0..3).map { "$index-$it" } }.toSet(), first.state.value.tabs.map { it.title }.toSet())
        assertEquals(first.state.value, second.state.value)
        assertEquals(first.state.value, reopen("concurrent.json"))
    }
}
