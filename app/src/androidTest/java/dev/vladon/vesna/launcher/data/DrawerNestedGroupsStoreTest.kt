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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerNestedGroupsStoreTest {
    private lateinit var directory: File
    private lateinit var file: File
    private val personal = AppKey("example.personal", "Main", 10)
    private val shortcut = personal.copy(shortcutId = "action")
    private val work = AppKey("example.work", "Main", 11)
    private val unavailable = AppKey("missing.work", "Main", 11)
    private val other = AppKey("example.other", "Main", 10)

    @Before
    fun setUp() {
        directory = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "nested-groups-${UUID.randomUUID()}")
        check(directory.mkdirs())
        file = File(directory, "groups.json")
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    private fun reopen(source: File = file): DrawerGroups {
        val copy = File(directory, "reopen-${UUID.randomUUID()}.json")
        source.copyTo(copy)
        return DrawerGroupsStore(copy).state.value
    }

    @Test
    fun versionsOneThroughFiveLoadWithoutChildrenAndMigrateOnMutation() {
        for (version in 1..5) {
            val legacy = File(directory, "v$version.json")
            val order = if (version >= 2) ",\"orderedTabIds\":[\"builtin:apps\",\"builtin:work\"]" else ""
            val discovery = if (version >= 3) ",\"autoMembers\":[],\"knownProfileSerials\":[11]" else ""
            val smart = if (version >= 4) ",\"smartFoldersEnabled\":true" else ""
            val members = if (version >= 5) ",\"memberOrder\":[]" else ""
            val json = """{"version":$version,"tabs":[],"folders":[{"id":"legacy","title":"Legacy","enabled":true,"keepAppsInMain":false,"smartCategory":null,"includedApps":[{"packageName":"missing.work","className":"Main","userSerial":11,"shortcutId":null}],"excludedApps":[]$members}]$order$discovery$smart}"""
            legacy.writeText(json)
            val store = DrawerGroupsStore(legacy)
            assertEquals(emptyList<String>(), store.state.value.folders.single().folderIds)
            assertEquals(listOf(unavailable), store.state.value.folders.single().includedApps)
            assertEquals(json, legacy.readText())
            store.addFolder(DrawerFolder(id = "child", title = "Child"))
            store.update { it.withFolderReference("legacy", "child", true) }
            val migrated = reopen(legacy)
            assertEquals(store.state.value, migrated)
            val restored = migrated.folders.first { it.id == "legacy" }
            assertEquals(listOf("child"), restored.folderIds)
            assertEquals(listOf(unavailable), restored.includedApps)
            assertTrue(migrated.folders.any { it.id == "child" })
        }
    }

    @Test
    fun typedOrderDiamondTraversalAndDeletionPreserveSharedChildren() {
        val childIds = mutableListOf("left", "disabled", "right")
        val root = DrawerFolder(id = "root", title = "Root", keepAppsInMain = true,
            includedApps = listOf(personal, shortcut), memberOrder = listOf(shortcut, personal), folderIds = childIds)
        val left = DrawerFolder(id = "left", title = "Left", keepAppsInMain = true, includedApps = listOf(other), folderIds = listOf("shared"))
        val right = DrawerFolder(id = "right", title = "Right", keepAppsInMain = true, includedApps = listOf(other), folderIds = listOf("shared"))
        val shared = DrawerFolder(id = "shared", title = "Shared", keepAppsInMain = true, includedApps = listOf(work, unavailable))
        val disabled = DrawerFolder(id = "disabled", title = "Disabled", enabled = false, folderIds = listOf("skipped"))
        val skippedKey = AppKey("example.skipped", "Main", 10)
        val skipped = DrawerFolder(id = "skipped", title = "Skipped", keepAppsInMain = true, includedApps = listOf(skippedKey))
        val tab = DrawerTab(id = "tab", title = "Tab", folderIds = listOf(root.id, left.id))
        val store = DrawerGroupsStore(file)
        store.update { it.copy(folders = listOf(root, left, right, shared, disabled, skipped)).addingTab(tab) }
        childIds.clear()
        val saved = reopen()
        assertEquals(listOf("left", "disabled", "right"), saved.folders.first { it.id == "root" }.folderIds)
        assertEquals(listOf(
            DrawerFolderMember.Folder("left"), DrawerFolderMember.Folder("disabled"), DrawerFolderMember.Folder("right"),
            DrawerFolderMember.App(shortcut), DrawerFolderMember.App(personal),
        ), saved.folderMembers("root", emptyMap()))
        assertEquals(listOf("left", "shared", "disabled", "skipped", "right"), saved.folderDescendants("root").map { it.id })
        assertEquals(setOf("root", "left", "right"), saved.folderAncestors("shared"))
        assertEquals(listOf(shortcut, personal, other, work, unavailable), saved.tabApps("tab", emptyMap()))
        assertEquals(listOf(skippedKey), saved.mainTabApps(listOf(personal, shortcut, other, work, unavailable, skippedKey), emptyMap()))
        assertThrows(UnsupportedOperationException::class.java) {
            (store.state.value.folders.first { it.id == "root" }.folderIds as MutableList<String>).clear()
        }

        store.removeFolder("left")
        val removed = reopen()
        assertEquals(listOf("disabled", "right"), removed.folders.first { it.id == "root" }.folderIds)
        assertEquals(listOf("root"), removed.tabs.single().folderIds)
        assertEquals(listOf("shared"), removed.folders.first { it.id == "right" }.folderIds)
        assertEquals(listOf(work, unavailable), removed.folders.first { it.id == "shared" }.includedApps)
    }

    @Test
    fun disabledParentDoesNotSuppressSharedDescendantThroughEnabledParent() {
        val root = DrawerFolder(id = "root", title = "Root", keepAppsInMain = true, folderIds = listOf("off", "on"))
        val off = DrawerFolder(id = "off", title = "Off", enabled = false, folderIds = listOf("shared"))
        val on = DrawerFolder(id = "on", title = "On", keepAppsInMain = true, folderIds = listOf("shared"))
        val shared = DrawerFolder(id = "shared", title = "Shared", keepAppsInMain = true, includedApps = listOf(work))
        val tab = DrawerTab(id = "tab", title = "Tab", folderIds = listOf("root"))
        val store = DrawerGroupsStore(file)
        store.update { it.copy(folders = listOf(root, off, on, shared)).addingTab(tab) }
        val saved = reopen()
        assertEquals(listOf(work), saved.tabApps("tab", emptyMap()))
        assertEquals(listOf(other), saved.mainTabApps(listOf(work, other), emptyMap()))
    }

    @Test
    fun invalidAndStaleReferencesDoNotPublishOrWrite() {
        val store = DrawerGroupsStore(file)
        store.update { it.copy(folders = listOf(
            DrawerFolder(id = "a", title = "A", folderIds = listOf("b")),
            DrawerFolder(id = "b", title = "B"),
            DrawerFolder(id = "c", title = "C"),
        )) }
        val stale = store.state.value
        store.update { it.withFolderReference("b", "c", true) }
        assertTrue(stale.folders.first { it.id == "b" }.folderIds.isEmpty())
        val before = store.state.value
        val bytes = file.readBytes()
        val attempts: List<(DrawerGroups) -> DrawerGroups> = listOf(
            { it.withFolderReference("c", "a", true) },
            { it.withFolderReference("a", "a", true) },
            { it.withFolderReference("a", "missing", true) },
            { groups -> groups.copy(folders = groups.folders.map { if (it.id == "a") it.copy(folderIds = listOf("b", "b")) else it }) },
            { groups -> groups.copy(folders = groups.folders.map { if (it.id == "a") it.copy(folderIds = listOf("missing")) else it }) },
            { groups -> groups.copy(folders = groups.folders + listOf(
                DrawerFolder(id = "x", title = "X", folderIds = listOf("y")),
                DrawerFolder(id = "y", title = "Y", folderIds = listOf("x")),
            )) },
        )
        for (attempt in attempts) {
            assertThrows(IllegalArgumentException::class.java) { store.update(attempt) }
            assertEquals(before, store.state.value)
            assertTrue(bytes.contentEquals(file.readBytes()))
        }
        assertEquals(before, reopen())
    }

    @Test
    fun malformedVersionSixGraphsAndLegacyChildFieldsAreNeverOverwritten() {
        fun folder(id: String, children: String, order: String = ",\"memberOrder\":[]"): String =
            """{"id":"$id","title":"$id","enabled":true,"keepAppsInMain":false,"smartCategory":null,"includedApps":[],"excludedApps":[]$order,"folderIds":$children}"""
        fun document(version: Int, folders: String): String =
            """{"version":$version,"smartFoldersEnabled":true,"tabs":[],"orderedTabIds":["builtin:apps","builtin:work"],"folders":[$folders],"autoMembers":[],"knownProfileSerials":[]}"""
        val invalid = listOf(
            document(6, folder("a", "[\"a\"]")),
            document(6, folder("a", "[\"missing\"]")),
            document(6, folder("a", "[\"b\",\"b\"]") + "," + folder("b", "[]")),
            document(6, folder("a", "[\"b\"]") + "," + folder("b", "[\"a\"]")),
            document(6, folder("a", "[]", "")),
            document(6, folder("a", "[]").replace(",\"folderIds\":[]", "")),
            document(5, folder("a", "[]")),
        )
        invalid.forEachIndexed { index, json ->
            val path = File(directory, "invalid-$index.json")
            path.writeText(json)
            assertThrows(IOException::class.java) { DrawerGroupsStore(path) }
            assertEquals(json, path.readText())
        }
    }

    @Test
    fun conversionRejectsIncomingParentsAndTransfersDirectChildrenToAllTabs() {
        val child1 = DrawerFolder(id = "child1", title = "Child 1", includedApps = listOf(work, unavailable))
        val child2 = DrawerFolder(id = "child2", title = "Child 2", enabled = false)
        val middle = DrawerFolder(id = "middle", title = "Middle", color = 0xFF009688.toInt(), includedApps = listOf(personal), folderIds = listOf(child1.id, child2.id))
        val parent = DrawerFolder(id = "parent", title = "Parent", folderIds = listOf(middle.id))
        val parent2 = DrawerFolder(id = "parent2", title = "Parent 2", folderIds = listOf(middle.id))
        val tab = DrawerTab(id = "tab", title = "Tab", color = 0xFFFF0000.toInt(), apps = listOf(shortcut), folderIds = listOf(child2.id, middle.id, child1.id))
        val store = DrawerGroupsStore(file)
        store.update { it.copy(folders = listOf(parent, parent2, middle, child1, child2)).addingTab(tab) }
        val discovery = DrawerGroupDiscovery(DrawerSmartCategory.entries.associateWith { emptyList<AppKey>() }, true, emptySet(), setOf(10L, 11L))
        val before = store.state.value
        val bytes = file.readBytes()
        assertThrows(DrawerFolderHasParentsException::class.java) { store.convertWithDiscovery("middle", discovery) }
        assertEquals(before, store.state.value)
        assertTrue(bytes.contentEquals(file.readBytes()))
        store.update { it.withFolderReference("parent", "middle", false) }
        val remaining = store.state.value
        val remainingBytes = file.readBytes()
        assertThrows(DrawerFolderHasParentsException::class.java) { store.convertWithDiscovery("middle", discovery) }
        assertEquals(remaining, store.state.value)
        assertTrue(remainingBytes.contentEquals(file.readBytes()))
        assertEquals(listOf("middle"), store.state.value.folders.first { it.id == "parent2" }.folderIds)
        store.update { it.withFolderReference("parent2", "middle", false) }
        store.convertWithDiscovery("middle", discovery)
        val converted = reopen()
        assertEquals(listOf("child2", "child1"), converted.tabs.first { it.id == "tab" }.folderIds)
        assertEquals(listOf(shortcut, personal), converted.tabs.first { it.id == "tab" }.apps)
        assertEquals(0xFFFF0000.toInt(), converted.tabs.first { it.id == "tab" }.color)
        assertEquals(listOf("child1", "child2"), converted.tabs.first { it.id == "middle" }.folderIds)
        assertEquals(listOf(personal), converted.tabs.first { it.id == "middle" }.apps)
        assertEquals(0xFF009688.toInt(), converted.tabs.first { it.id == "middle" }.color)
        assertEquals(listOf(work, unavailable), converted.folders.first { it.id == "child1" }.includedApps)
        assertFalse(converted.folders.any { it.id == "middle" })
    }

    @Test
    fun concurrentOpposingEdgesAreRevalidatedAgainstTheLatestSnapshot() {
        val first = DrawerGroupsStore(file)
        first.update { it.copy(folders = listOf(
            DrawerFolder(id = "a", title = "A"),
            DrawerFolder(id = "b", title = "B"),
        )) }
        val second = DrawerGroupsStore(file)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val forward = executor.submit<Boolean> {
                start.await()
                try {
                    first.update { it.withFolderReference("a", "b", true) }
                    true
                } catch (e: DrawerFolderReferenceException) {
                    false
                }
            }
            val backward = executor.submit<Boolean> {
                start.await()
                try {
                    second.update { it.withFolderReference("b", "a", true) }
                    true
                } catch (e: DrawerFolderReferenceException) {
                    false
                }
            }
            start.countDown()
            val results = listOf(forward.get(10, TimeUnit.SECONDS), backward.get(10, TimeUnit.SECONDS))
            assertEquals(1, results.count { it })
            val snapshot = first.state.value
            assertEquals(1, snapshot.folders.sumOf { it.folderIds.size })
            assertEquals(snapshot, second.state.value)
            assertEquals(snapshot, reopen())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun sortingChildrenAndAppsLeavesUnlabelledSlotsInPlace() {
        val store = DrawerGroupsStore(file)
        store.update { it.copy(folders = listOf(
            DrawerFolder(id = "root", title = "Root", includedApps = listOf(personal, unavailable, work), folderIds = listOf("z", "hidden", "a")),
            DrawerFolder(id = "z", title = "Zulu"),
            DrawerFolder(id = "hidden", title = "Hidden", enabled = false),
            DrawerFolder(id = "a", title = "Alpha"),
        )) }
        store.update { it.sortingFolder("root", mapOf(personal to "Zulu", work to "Alpha"), Locale.US, mapOf("z" to "Zulu", "a" to "Alpha")) }
        val saved = reopen()
        assertEquals(listOf("a", "hidden", "z"), saved.folders.first { it.id == "root" }.folderIds)
        assertEquals(listOf(work, unavailable, personal), saved.folderApps("root", emptyMap()))
    }
}
