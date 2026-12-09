package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.room.withTransaction
import androidx.core.os.HandlerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockIdentity
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.LauncherController
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderInlineRenameTest {
    @Test
    fun homeFolderUsesValidatedRenameDialog() = runBlocking { exerciseFolder(dockFolder = false) }

    @Test
    fun dockFolderUsesValidatedRenameDialog() = runBlocking { exerciseFolder(dockFolder = true) }

    @Test
    fun temporaryUnlockSurvivesRecreationAndScreenOffRelocks() {
        assumeTrue(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val powerManager = requireNotNull(context.getSystemService(PowerManager::class.java))
        val keyguardManager = requireNotNull(context.getSystemService(KeyguardManager::class.java))
        assumeTrue(powerManager.isInteractive)
        assumeTrue(!keyguardManager.isDeviceSecure)
        runBlocking { exerciseFolder(dockFolder = false, sessionTest = true) }
    }

    private suspend fun exerciseFolder(dockFolder: Boolean, sessionTest: Boolean = false) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val db = graph.database
        val folders = db.folderDao()
        val items = db.workspaceItemDao()
        val pages = db.workspacePageDao()
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val overrides: Map<String, Any> = mapOf(
            "workspace_layout_locked" to false,
            "folder_mode" to "WINDOW",
            "folder_show_name" to true,
            "dock_visible" to true,
            "gesture_hint_shown" to true,
        )
        val originalPrefs = prefs.all
        val savedPrefs = overrides.keys.associateWith { originalPrefs[it] }
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        var initialPage: Long? = null
        var fixturePage: Long? = null
        var fixtureFolder: Long? = null
        var memberIds = emptyList<Long>()
        var failure: Throwable? = null
        try {
            val edit = prefs.edit()
            overrides.forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is String -> edit.putString(key, value)
                }
            }
            assertTrue(edit.commit())
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo

            val userManager = requireNotNull(context.getSystemService(UserManager::class.java))
            val serial = userManager.getSerialNumberForUser(Process.myUserHandle())
            assertTrue(serial >= 0)
            val initial = awaitState(controller, "catalogue and workspace") { state ->
                state.pageIds.isNotEmpty() && state.apps.count { it.key.userSerial == serial && it.key.shortcutId == null } >= 2
            }
            initialPage = initial.activePageId
            val apps = initial.apps.filter { it.key.userSerial == serial && it.key.shortcutId == null }
                .distinctBy { it.key }.take(2)
            assertEquals(2, apps.size)
            val slot = if (dockFolder) {
                (0 until initial.dockPageCount).asSequence().flatMap { page ->
                    (0 until initial.dockCapacity).asSequence().map { column ->
                        DockPages.globalSlot(page, column, initial.dockCapacity)
                    }
                }.firstOrNull { it !in initial.dock.slots }
                    ?: throw AssertionError("A free dock slot is needed for the isolated folder fixture")
            } else 0
            val initialTitle = "QA inline folder ${SystemClock.uptimeMillis()}"
            db.withTransaction {
                val pageId = if (dockFolder) null else pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
                fixturePage = pageId
                val folderId = folders.insert(FolderEntity(
                    title = initialTitle,
                    cellIndex = slot,
                    pageId = pageId,
                    container = if (dockFolder) Container.DOCK.name else Container.WORKSPACE.name,
                ))
                fixtureFolder = folderId
                memberIds = apps.mapIndexed { index, app ->
                    items.insert(WorkspaceItemEntity(
                        packageName = app.key.packageName,
                        className = app.key.className,
                        userSerial = app.key.userSerial,
                        container = Container.WORKSPACE.name,
                        cellIndex = index,
                        folderId = folderId,
                    ))
                }
            }
            val folderId = requireNotNull(fixtureFolder)
            awaitState(controller, "fixture folder") { folderId in it.folders }

            fun editor(): AccessibilityNodeInfo? {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val saveLabel = context.getString(R.string.rename_save)
                return automation.windows.asSequence()
                    .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                    .mapNotNull { window ->
                        val root = window.root ?: return@mapNotNull null
                        if (root.findVisible { it.text?.toString() == saveLabel } == null) null
                        else root.findVisible { it.isEditable }
                    }.firstOrNull()
            }
            fun visibleText(value: String): AccessibilityNodeInfo? {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                return automation.windows.asSequence().mapNotNull { window ->
                    window.root?.findVisible { it.text?.toString() == value }
                }.firstOrNull()
            }
            fun folderRoot(): AccessibilityNodeInfo? {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val options = context.getString(R.string.folder_options)
                val title = controller.state.value.folders[folderId]?.title ?: return null
                return automation.windows.asSequence()
                    .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                    .mapNotNull { it.root }
                    .firstOrNull { root ->
                        root.packageName?.toString() == context.packageName &&
                            root.findVisible { it.contentDescription?.toString() == options } != null &&
                            root.findVisible { it.text?.toString() == title } != null
                    }
            }
            fun clickDialogAction(label: String) {
                await("Clicking dialog action $label") {
                    val windowId = editor()?.windowId
                    val node = automation.windows.asSequence()
                        .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.id == windowId }
                        .mapNotNull { it.root?.findVisible { node -> node.text?.toString() == label } }
                        .firstOrNull()
                    generateSequence(node) { it.parent }.firstOrNull { it.isEnabled && it.isClickable }
                        ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                }
            }
            fun keyboardVisible() = automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            fun shell(command: String) {
                ParcelFileDescriptor.AutoCloseInputStream(
                    automation.executeShellCommand(command),
                ).use { it.readBytes() }
            }
            fun sendBack() = shell("input keyevent ${KeyEvent.KEYCODE_BACK}")
            fun setTitle(value: String) {
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                }
                await("Setting folder title") {
                    editor()?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments) == true
                }
            }

            HomeLifecycleDriver(context) { "dock=$dockFolder, folder=$folderId, controllerTitle=${controller.state.value.folders[folderId]?.title}" }.use { scenario ->
                fun recreateHome(expectResumed: Boolean = true): Int? {
                    val node = editor()
                    val windows = automation.windows.joinToString { window -> "id=${window.id}, type=${window.type}, title=${window.title}, focused=${window.isFocused}, active=${window.isActive}" }
                    scenario.recreate(expectResumed, "editorWindow=${node?.windowId}, editorTitle=${node?.text}, editorFocused=${node?.isFocused}, keyboard=${keyboardVisible()}, windows=[$windows]")
                    return node?.windowId
                }

                if (!dockFolder) {
                    val pageId = requireNotNull(fixturePage)
                    controller.selectWorkspacePage(pageId)
                    awaitState(controller, "selecting the private fixture page") { it.activePageId == pageId }
                } else {
                    await("Selecting the fixture dock page") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val dock = activity.findViewById<DockView>(R.id.dock)
                            val page = DockPages.pageOf(slot)
                            if (page < dock.pageCount) dock.showPage(page)
                            ready = page < dock.pageCount && dock.currentPage == page
                        }
                        ready
                    }
                }
                fun tile(activity: HomeActivity): View? {
                    val state = controller.state.value
                    val expected = state.folders[folderId] ?: return null
                    return if (dockFolder) {
                        val index = state.dock.entries.indexOfFirst { it.identity == DockIdentity.Folder(folderId) }
                        val view = if (index < 0) null else activity.findViewById<DockView>(R.id.dock).childAtPin(index)
                        view?.takeIf { (it.tag as? DockEntry.Folder)?.folder == expected }
                    } else {
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        if ((workspace.contentAt(0) as? CellContent.FolderCell)?.folder == expected) workspace.findChildForCell(0) else null
                    }
                }
                fun openFolder() {
                    await("Fixture folder tile should be attached") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                            ready = !drawer.profileAccessPending && serial in drawer.eligibleProfileSerials &&
                                !drawer.isOpen && activity.window.decorView.hasWindowFocus() &&
                                !controller.workspaceRestoreInProgress &&
                                tile(activity)?.let { view -> view.isAttachedToWindow && view.isShown && view.isClickable } == true
                        }
                        ready
                    }
                    scenario.onActivity { assertTrue(requireNotNull(tile(it)).performClick()) }
                    await("Folder should open") { folderRoot() != null }
                }
                fun openEditor() {
                    await("Clicking the folder title") {
                        val title = controller.state.value.folders[folderId]?.title
                        val node = title?.let { name -> folderRoot()?.findVisible { it.text?.toString() == name } }
                        generateSequence(node) { it.parent }.firstOrNull { it.isEnabled && it.isClickable }
                            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    }
                    await("The rename dialog should open") { editor() != null }
                }
                openFolder()
                openEditor()
                setTitle("   ")
                clickDialogAction(context.getString(R.string.rename_save))
                await("Blank names must show a validation error") { editor()?.error?.toString() == context.getString(R.string.name_required) }
                assertEquals(initialTitle, folders.getById(folderId)?.title)
                val draft = "Живое 東京 🪻"
                setTitle(draft)
                val selection = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, draft.length)
                }
                await("Selecting the folder name") { editor()?.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection) == true }
                await("The draft selection is exposed") { editor()?.let { it.textSelectionStart == 0 && it.textSelectionEnd == draft.length } == true }
                val draftWindow = requireNotNull(recreateHome())
                var lastEditor = "<not found>"
                try {
                    await("The unsaved draft and selection survive recreation") {
                        val node = editor()
                        lastEditor = node?.let {
                            "windowId=${it.windowId}, text=${it.text}, selection=${it.textSelectionStart}..${it.textSelectionEnd}, focused=${it.isFocused}"
                        } ?: "<not found>"
                        node?.let { it.windowId != draftWindow && it.text?.toString() == draft && it.textSelectionStart == 0 && it.textSelectionEnd == draft.length } == true
                    }
                } catch (error: AssertionError) {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    val windows = automation.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                        .joinToString { window ->
                            val root = window.root
                            val editable = root?.findVisible { it.isEditable }
                            val details = editable?.let {
                                "text=${it.text}, selection=${it.textSelectionStart}..${it.textSelectionEnd}"
                            } ?: "<not found>"
                            "id=${window.id}, title=${window.title}, root=$root, editable=[$details]"
                        }
                    throw AssertionError("Draft recreation failed: draftWindow=$draftWindow, lastEditor=[$lastEditor], applicationWindows=[$windows]", error)
                }
                assertEquals(initialTitle, folders.getById(folderId)?.title)
                clickDialogAction(context.getString(android.R.string.cancel))
                await("Cancel keeps the folder open") { editor() == null && folderRoot() != null }
                assertEquals(initialTitle, folders.getById(folderId)?.title)
                openEditor()
                val lockedTitle = "Name before lock"
                setTitle("  $lockedTitle  ")
                clickDialogAction(context.getString(R.string.rename_save))
                awaitState(controller, "saved folder name") { it.folders[folderId]?.title == lockedTitle }
                await("Saving keeps the folder open") { editor() == null && folderRoot() != null }
                assertEquals(lockedTitle, folders.getById(folderId)?.title)
                openEditor()
                setTitle("Discard on lock")
                assertTrue(prefs.edit().putBoolean("workspace_layout_locked", true).commit())
                await("Locking must close the editor without saving") { editor() == null && visibleText(lockedTitle) != null }
                scenario.onActivity {
                    val folderTile = requireNotNull(tile(it))
                    val actions = folderTile.createAccessibilityNodeInfo().actionList
                    assertFalse(actions.any { action -> action.id == R.id.folder_accessibility_rename || action.id == R.id.folder_accessibility_ungroup })
                    assertFalse(folderTile.performAccessibilityAction(R.id.folder_accessibility_rename, null))
                    assertFalse(folderTile.performAccessibilityAction(R.id.folder_accessibility_ungroup, null))
                }
                assertEquals(lockedTitle, folders.getById(folderId)?.title)
                if (sessionTest) {
                    await("The keyboard should be hidden before capturing the folder window") { !keyboardVisible() }
                    val folderWindowId = requireNotNull(automation.windows.firstOrNull {
                        it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
                    }).id
                    sendBack()
                    await("The locked folder window should close") {
                        automation.windows.none { it.id == folderWindowId }
                    }
                    await("Home and the locked workspace should be ready for a long press") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            ready = activity.window.decorView.hasWindowFocus() && workspace.isAttachedToWindow &&
                                workspace.isShown && workspace.isLongClickable && workspace.isLayoutLocked() &&
                                workspace.width > workspace.paddingLeft + workspace.paddingRight &&
                                workspace.height > workspace.paddingTop + workspace.paddingBottom
                        }
                        ready
                    }
                    var x = 0
                    var y = 0
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val fractions = listOf(0.5f, 0.25f, 0.75f)
                        val width = workspace.width - workspace.paddingLeft - workspace.paddingRight
                        val height = workspace.height - workspace.paddingTop - workspace.paddingBottom
                        val point = fractions.asSequence().flatMap { fx ->
                            fractions.asSequence().map { fy ->
                                Pair(workspace.paddingLeft + (width * fx).toInt(), workspace.paddingTop + (height * fy).toInt())
                            }
                        }.firstOrNull { (localX, localY) ->
                            workspace.cellAtLocal(localX.toFloat(), localY.toFloat()) != null &&
                                (0 until workspace.childCount).none { index ->
                                    val child = workspace.getChildAt(index)
                                    child.isShown && localX >= child.left && localX < child.right &&
                                        localY >= child.top && localY < child.bottom
                                }
                        } ?: throw AssertionError("No empty point in the workspace grid for a long press")
                        val location = IntArray(2)
                        workspace.getLocationOnScreen(location)
                        x = location[0] + point.first
                        y = location[1] + point.second
                    }
                    shell("input swipe $x $y $x $y 1000")
                    val unlockLabel = context.getString(R.string.workspace_unlock_action)
                    try {
                        fun unlockNode(): AccessibilityNodeInfo? {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            return automation.windows.asSequence()
                                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                                .mapNotNull { window ->
                                    window.root?.takeIf { it.packageName?.toString() == context.packageName }
                                        ?.findVisible { node ->
                                            node.text?.toString() == unlockLabel || node.contentDescription?.toString() == unlockLabel
                                        }
                                }.firstOrNull()
                        }
                        await("The locked workspace should show the temporary unlock label") {
                            unlockNode() != null
                        }
                        await("The temporary unlock action should be clickable") {
                            val node = unlockNode()
                            generateSequence(node) { it.parent }.firstOrNull { it.isEnabled && it.isClickable }
                                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                        }
                    } catch (failure: AssertionError) {
                        var focused = false
                        var locked = false
                        scenario.onActivity { activity ->
                            focused = activity.window.decorView.hasWindowFocus()
                            locked = activity.findViewById<WorkspaceView>(R.id.workspace).isLayoutLocked()
                        }
                        val windows = automation.windows.joinToString { window ->
                            "type=${window.type}, title=${window.title}, focused=${window.isFocused}, active=${window.isActive}"
                        }
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        val noticeVisible = visibleText(context.getString(R.string.workspace_layout_locked)) != null
                        val unlockVisible = visibleText(unlockLabel) != null
                        throw AssertionError(
                            "Temporary unlock failed: Home focus=$focused, workspace locked=$locked, " +
                                "locked-workspace notice visible=$noticeVisible, Unlock label visible=$unlockVisible, " +
                                "keyboard visible=${keyboardVisible()}, touch=($x, $y), windows=[$windows]",
                            failure,
                        )
                    }
                    await("The workspace should be temporarily unlocked without changing the lock preference") {
                        var unlocked = false
                        scenario.onActivity { activity ->
                            unlocked = !activity.findViewById<WorkspaceView>(R.id.workspace).isLayoutLocked()
                        }
                        unlocked && prefs.getBoolean("workspace_layout_locked", false)
                    }
                    openFolder()
                    openEditor()
                    val sessionTitle = "Session edit survives rotation"
                    setTitle(sessionTitle)
                    val sessionWindow = requireNotNull(recreateHome())
                    await("Temporary unlock and edit should survive recreation in a new folder window") {
                        editor()?.let { it.windowId != sessionWindow && it.text?.toString() == sessionTitle } == true
                    }
                    assertEquals(lockedTitle, folders.getById(folderId)?.title)
                    clickDialogAction(context.getString(R.string.rename_save))
                    awaitState(controller, "session edit committed") { it.folders[folderId]?.title == sessionTitle }
                    assertEquals(sessionTitle, folders.getById(folderId)?.title)
                    assertTrue(prefs.getBoolean("workspace_layout_locked", false))

                    val powerManager = requireNotNull(context.getSystemService(PowerManager::class.java))
                    try {
                        shell("input keyevent ${KeyEvent.KEYCODE_SLEEP}")
                        await("The screen should turn off") { !powerManager.isInteractive }
                        recreateHome(expectResumed = false)
                        assertFalse("Recreation must complete while the screen is off", powerManager.isInteractive)
                    } finally {
                        shell("input keyevent ${KeyEvent.KEYCODE_WAKEUP}")
                        await("The screen should wake") { powerManager.isInteractive }
                        shell("wm dismiss-keyguard")
                    }
                    scenario.awaitResumed()
                    awaitState(controller, "session title after screen off") { it.folders[folderId]?.title == sessionTitle }
                    assertEquals(sessionTitle, folders.getById(folderId)?.title)
                    assertTrue(prefs.getBoolean("workspace_layout_locked", false))
                    await("Screen off should relock the folder name") { editor() == null && visibleText(sessionTitle) != null }
                }
                assertTrue(prefs.edit().putBoolean("workspace_layout_locked", false).commit())
                await("Unlocking keeps the folder open") { folderRoot() != null }
                sendBack()
                await("The folder should close before renaming from its menu") { folderRoot() == null }
                assertTrue(prefs.edit().putBoolean("folder_show_name", false).commit())
                await("The fixture tile should be ready for its rename action") {
                    var ready = false
                    scenario.onActivity { ready = tile(it)?.let { view -> view.isAttachedToWindow && view.isShown } == true }
                    ready
                }
                scenario.onActivity {
                    val folderTile = requireNotNull(tile(it))
                    val actions = folderTile.createAccessibilityNodeInfo().actionList
                    assertEquals(context.getString(R.string.folder_rename),
                        actions.single { action -> action.id == R.id.folder_accessibility_rename }.label.toString())
                    assertTrue(folderTile.performAccessibilityAction(R.id.folder_accessibility_rename, null))
                }
                await("Accessible rename should open the editor with names hidden") { editor() != null }
                await("Accessible rename must focus the editor and open the keyboard") { editor()?.isFocused == true && keyboardVisible() }
                val accessibleTitle = "Renamed from folder action"
                val previousTitle = requireNotNull(folders.getById(folderId)).title
                setTitle(accessibleTitle)
                val accessibleWindow = requireNotNull(recreateHome())
                await("Recreation should retain the focused accessible rename and keyboard in a new folder window") {
                    editor()?.let { it.windowId != accessibleWindow && it.text?.toString() == accessibleTitle && it.isFocused } == true && keyboardVisible()
                }
                assertEquals(previousTitle, folders.getById(folderId)?.title)
                clickDialogAction(context.getString(R.string.rename_save))
                awaitState(controller, "accessible rename committed") { it.folders[folderId]?.title == accessibleTitle }
                assertEquals(accessibleTitle, folders.getById(folderId)?.title)
                scenario.onActivity {
                    assertTrue(requireNotNull(tile(it)).performLongClick())
                }
                val renameLabel = context.getString(R.string.folder_rename)
                await("Clicking rename in the closed-folder menu") {
                    generateSequence(visibleText(renameLabel)) { it.parent }
                        .firstOrNull { it.isEnabled && it.isClickable }
                        ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                }
                await("The closed-folder menu should reopen the editor") { editor() != null }
                setTitle("Edit before folder removal")
                db.withTransaction {
                    val members = items.folderMembersInOrder(folderId)
                    assertEquals(memberIds, members.map { it.id })
                    assertTrue(members.all { it.userSerial == serial })
                    memberIds.forEach { items.deleteById(it) }
                    folders.deleteById(folderId)
                }
                awaitState(controller, "removing the folder") { folderId !in it.folders }
                await("Removing the folder must close its editor") { editor() == null }
                assertNull(folders.getById(folderId))
                assertFalse(controller.state.value.workspaceCells.values.any {
                    it is CellContent.FolderCell && it.folder.id == folderId
                })
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                initialPage?.let { pageId ->
                    controller.selectWorkspacePage(pageId)
                    awaitState(controller, "restoring the initial workspace page") { it.activePageId == pageId }
                }
                db.withTransaction {
                    memberIds.forEach { items.deleteById(it) }
                    fixtureFolder?.let { folders.deleteById(it) }
                    fixturePage?.let { pages.deleteIfEmpty(it) }
                }
                fixturePage?.let { pageId ->
                    awaitState(controller, "removing the private fixture page") { pageId !in it.pageIds }
                }
                val restore = prefs.edit()
                savedPrefs.forEach { (key, value) ->
                    when (value) {
                        null -> restore.remove(key)
                        is Boolean -> restore.putBoolean(key, value)
                        is String -> restore.putString(key, value)
                    }
                }
                assertTrue(restore.commit())
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    private class HomeLifecycleDriver(
        context: Context,
        private val stateDiagnostics: () -> String,
    ) : AutoCloseable, Application.ActivityLifecycleCallbacks {
        private val application = context.applicationContext as Application
        private val handler = HandlerCompat.createAsync(Looper.getMainLooper())
        private val lock = Object()
        private val token = SystemClock.elapsedRealtimeNanos().toString()
        private val history = ArrayDeque<String>()
        private val live = linkedSetOf<HomeActivity>()
        private val destroyed = mutableSetOf<HomeActivity>()
        private var current: HomeActivity? = null
        private var stage = "NONE"
        private var awaitingCreation = true
        private var closing = false
        private var beforeUi = "<none>"

        init {
            application.registerActivityLifecycleCallbacks(this)
            try {
                application.startActivity(Intent(application, HomeActivity::class.java).apply {
                    putExtra(TOKEN_EXTRA, token)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                awaitResumed()
            } catch (error: Throwable) {
                try {
                    close()
                } catch (cleanup: Throwable) {
                    error.addSuppressed(cleanup)
                }
                throw error
            }
        }

        private fun record(activity: Activity, newStage: String) {
            if (activity !is HomeActivity || activity.intent?.getStringExtra(TOKEN_EXTRA) != token) return
            val finish = synchronized(lock) {
                history.addLast("${activity.javaClass.simpleName}@${Integer.toHexString(System.identityHashCode(activity))}: $newStage")
                while (history.size > 32) history.removeFirst()
                if (newStage == "CREATED") {
                    live.add(activity)
                    current = activity
                    awaitingCreation = false
                }
                if (newStage == "DESTROYED") {
                    live.remove(activity)
                    destroyed.add(activity)
                }
                if (current === activity) stage = newStage
                lock.notifyAll()
                closing && newStage == "CREATED"
            }
            if (finish) activity.finish()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = record(activity, "CREATED")
        override fun onActivityStarted(activity: Activity) = record(activity, "STARTED")
        override fun onActivityResumed(activity: Activity) = record(activity, "RESUMED")
        override fun onActivityPaused(activity: Activity) = record(activity, "PAUSED")
        override fun onActivityStopped(activity: Activity) = record(activity, "STOPPED")
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = record(activity, "SAVE_STATE")
        override fun onActivityDestroyed(activity: Activity) = record(activity, "DESTROYED")

        fun onActivity(action: (HomeActivity) -> Unit) {
            mainOperation("accessing Home") {
                val activity = synchronized(lock) { current }
                if (activity == null || activity.isFinishing || activity.isDestroyed) {
                    throw diagnostic("accessing a live Home activity")
                }
                action(activity)
            }
        }

        fun recreate(expectResumed: Boolean, beforeUi: String) {
            synchronized(lock) { this.beforeUi = beforeUi }
            if (expectResumed) awaitResumed()
            val old = synchronized(lock) { current } ?: throw diagnostic("capturing Home for recreation")
            mainOperation("recreating Home") {
                synchronized(lock) {
                    if (current !== old || old in destroyed || old.isFinishing || old.isDestroyed) {
                        throw diagnostic("verifying Home for recreation")
                    }
                    awaitingCreation = true
                }
                try {
                    old.recreate()
                } catch (error: Throwable) {
                    synchronized(lock) {
                        awaitingCreation = false
                        lock.notifyAll()
                    }
                    throw error
                }
            }
            waitFor("Home recreation") {
                old in destroyed && current != null && current !== old && !awaitingCreation &&
                    (!expectResumed || stage == "RESUMED")
            }
            mainOperation("confirming recreated Home progress") {
                synchronized(lock) {
                    val activity = current
                    if (old !in destroyed || activity == null || activity === old ||
                        activity.isFinishing || activity.isDestroyed || (expectResumed && stage != "RESUMED")
                    ) {
                        throw diagnostic("checking the recreated Home activity")
                    }
                }
            }
        }

        fun awaitResumed() = waitFor("Home to resume") { current != null && stage == "RESUMED" }

        override fun close() {
            synchronized(lock) { closing = true }
            try {
                mainOperation("finishing Home activities") {
                    val activities = synchronized(lock) { live.toList() }
                    activities.forEach { it.finish() }
                }
                waitFor("Home activities to close") { live.isEmpty() && !awaitingCreation }
            } finally {
                application.unregisterActivityLifecycleCallbacks(this)
            }
        }

        private fun waitFor(operation: String, predicate: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 10_000
            synchronized(lock) {
                while (!predicate()) {
                    val remaining = deadline - SystemClock.uptimeMillis()
                    if (remaining <= 0) throw diagnostic(operation)
                    lock.wait(remaining)
                }
            }
        }

        private fun <T> mainOperation(operation: String, action: () -> T): T {
            val task = FutureTask(Callable { action() })
            if (!handler.post(task)) throw diagnostic("posting $operation")
            try {
                return task.get(10, TimeUnit.SECONDS)
            } catch (error: TimeoutException) {
                task.cancel(false)
                throw diagnostic(operation)
            } catch (error: ExecutionException) {
                throw (error.cause ?: error)
            }
        }

        private fun diagnostic(operation: String): AssertionError {
            val snapshot = synchronized(lock) { "beforeUi=$beforeUi, stage=$stage, history=${history.toList()}" }
            val state = try { stateDiagnostics() } catch (error: Throwable) { "<diagnostics failed: $error>" }
            val thread = Looper.getMainLooper().thread
            return AssertionError("Timed out or failed: $operation; $snapshot; state=$state; mainThread=${thread.state}\n${thread.stackTrace.joinToString("\n")}")
        }

        companion object {
            private const val TOKEN_EXTRA = "dev.vladon.vesna.test.FOLDER_RENAME_TOKEN"
        }
    }

    private suspend fun awaitState(
        controller: LauncherController,
        message: String,
        predicate: (LauncherUiState) -> Boolean,
    ): LauncherUiState = withTimeoutOrNull(10_000) { controller.state.first(predicate) }
        ?: throw AssertionError("Timed out waiting for $message")

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun await(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (predicate()) return
            SystemClock.sleep(30)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }
}
