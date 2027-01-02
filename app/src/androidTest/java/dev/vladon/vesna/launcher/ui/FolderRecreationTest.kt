package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DockPreferences
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.GestureAction
import dev.vladon.vesna.launcher.settings.GestureId
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.FolderAction
import dev.vladon.vesna.launcher.workspace.LauncherController
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import dev.vladon.vesna.launcher.workspace.folderActionFromStorage
import dev.vladon.vesna.launcher.workspace.toFolderActionStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderRecreationTest {
    @Test
    fun openFolderSurvivesRecreationButDismissedFolderDoesNotReopen() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val graph = VesnaApplication.graph(instrumentation.targetContext)
        val controller = graph.controller
        val initial = awaitState(controller, "initial catalogue and pages") {
            it.pageIds.isNotEmpty() && it.apps.distinctBy { app -> app.accessibilityLabel }.size >= 3
        }
        val apps = initial.apps.distinctBy { it.accessibilityLabel }.take(3)
        val members = listOf(apps[0]) + List(40) { apps[1] } + apps[2]
        val title = "QA folder continuity"
        val db = graph.database
        val pages = db.workspacePageDao()
        val folders = db.folderDao()
        val items = db.workspaceItemDao()
        val (pageId, folderId, pinIds) = db.withTransaction {
            // A private page keeps this independent of the contents and capacity of the selected page.
            val pageId = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
            // Give default Home focus a different target from the invoking folder.
            val app = apps[1]
            val leadingPinId = items.insert(WorkspaceItemEntity(
                packageName = app.key.packageName,
                className = app.key.className,
                userSerial = app.key.userSerial,
                container = Container.WORKSPACE.name,
                cellIndex = 0,
                pageId = pageId,
            ))
            val folderId = folders.insert(FolderEntity(title = title, cellIndex = 1, pageId = pageId))
            val memberIds = members.mapIndexed { index, app ->
                items.insert(WorkspaceItemEntity(
                    packageName = app.key.packageName,
                    className = app.key.className,
                    userSerial = app.key.userSerial,
                    container = Container.WORKSPACE.name,
                    cellIndex = index,
                    folderId = folderId,
                ))
            }
            Triple(pageId, folderId, memberIds + leadingPinId)
        }

        fun focusedRoot() = automation.windows.firstOrNull { it.isFocused }?.root

        fun folderIsOpen(): Boolean = focusedRoot()?.findVisible { it.text?.toString() == title } != null

        fun member(label: String) = focusedRoot()?.findVisible { it.contentDescription?.toString() == label }

        fun memberIsVisible(label: String) = member(label) != null

        fun sendKey(keyCode: Int) {
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input keyevent $keyCode"),
            ).use { it.readBytes() }
        }

        fun homeFolder() = focusedRoot()?.findVisible { it.contentDescription?.toString() == title }

        fun homeIsVisible(): Boolean = homeFolder() != null

        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        var failure: Throwable? = null
        try {
            automation.serviceInfo = serviceInfo
            val mainPageId = controller.mainPageId()
            controller.selectWorkspacePage(pageId)
            awaitState(controller, "selecting fixture page before launch") { it.activePageId == pageId }
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                awaitState(controller, "fresh Home selecting captured main page (expected $mainPageId)") { it.activePageId == mainPageId }
                controller.selectWorkspacePage(pageId)
                awaitState(controller, "reselecting fixture page after launch") { it.activePageId == pageId }
                await("Fixture Home should render", ::homeIsVisible)
                fun openFolder() {
                    sendKey(KeyEvent.KEYCODE_TAB)
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val folder = (0 until workspace.childCount).map(workspace::getChildAt)
                            .single { it.contentDescription?.toString() == title }
                        assertTrue("The invoking folder must accept keyboard focus", folder.requestFocus())
                    }
                    sendKey(KeyEvent.KEYCODE_ENTER)
                }
                openFolder()
                val first = apps.first().accessibilityLabel
                val last = apps.last().accessibilityLabel
                await("The fixture folder should open at the start") { folderIsOpen() && memberIsVisible(first) }
                sendKey(KeyEvent.KEYCODE_TAB)
                for (step in members.indices) {
                    if (memberIsVisible(last)) break
                    val grid = requireNotNull(focusedRoot()?.findVisible {
                        it.viewIdResourceName?.endsWith(":id/folder_list") == true
                    })
                    automation.executeAndWaitForEvent(
                        { assertTrue(grid.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) },
                        { it.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED },
                        3_000,
                    ).recycle()
                    automation.waitForIdle(150, 3_000)
                }
                assertTrue("The last row must be visible before recreation", memberIsVisible(last) && !memberIsVisible(first))
                assertTrue(requireNotNull(member(last)).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                await("The last member must have keyboard focus before recreation") { member(last)?.isFocused == true }
                scenario.recreate()
                await("The open folder should retain its scrolled row after recreation") {
                    folderIsOpen() && memberIsVisible(last) && !memberIsVisible(first)
                }
                await("Keyboard focus should return to the same member after recreation") { member(last)?.isFocused == true }

                sendKey(KeyEvent.KEYCODE_BACK)
                await("Back should dismiss the folder", ::homeIsVisible)
                await("Keyboard focus should return to the invoking Home folder after dismissal") {
                    homeFolder()?.isFocused == true
                }
                scenario.recreate()
                await("An intentionally dismissed folder should stay closed", ::homeIsVisible)
                openFolder()
                await("A newly opened folder should start at the first row") {
                    folderIsOpen() && memberIsVisible(first) && !memberIsVisible(last)
                }
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                serviceInfo.flags = previousFlags
                automation.serviceInfo = serviceInfo
                controller.selectWorkspacePage(initial.activePageId)
                db.withTransaction {
                    pinIds.forEach { items.deleteById(it) }
                    folders.deleteById(folderId)
                    pages.deleteIfEmpty(pageId)
                }
                awaitState(controller, "cleanup restoring initial page and removing fixture page") {
                    it.activePageId == initial.activePageId && pageId !in it.pageIds
                }
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    @Test
    fun folderPopupEditorStagesDiscardsRecreatesAndCommitsMixedChanges() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val serial = requireNotNull(context.getSystemService(UserManager::class.java))
            .getSerialNumberForUser(Process.myUserHandle())
        val initial = awaitState(controller, "three selectable apps") {
            it.catalogueReady && it.pageIds.isNotEmpty() &&
                it.apps.filter { app -> app.key.userSerial == serial }.distinctBy { app -> app.accessibilityLabel }.size >= 3
        }
        val apps = initial.apps.filter { it.key.userSerial == serial }.distinctBy { it.accessibilityLabel }.take(3)
        val db = graph.database
        val items = db.workspaceItemDao()
        val folders = db.folderDao()
        val pages = db.workspacePageDao()
        val (pageId, folderId) = db.withTransaction {
            val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
            val folder = folders.insert(FolderEntity(title = "QA edit folder", cellIndex = 1, pageId = page))
            apps.take(2).forEachIndexed { index, app ->
                items.insert(WorkspaceItemEntity(
                    packageName = app.key.packageName, className = app.key.className,
                    userSerial = app.key.userSerial, container = Container.WORKSPACE.name,
                    cellIndex = index, folderId = folder,
                ))
            }
            page to folder
        }
        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        fun root(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.firstOrNull { it.isFocused }?.root
        }
        fun hasLabel(node: AccessibilityNodeInfo, label: String): Boolean =
            listOf(node.text, node.contentDescription).any { value ->
                value?.toString()?.let { text ->
                    text == label || text.lineSequence().any { it.trim() == label } ||
                        text.startsWith("$label. ") || text.startsWith("$label, ")
                } == true
            }
        fun node(label: String): AccessibilityNodeInfo? = root()?.findVisible { hasLabel(it, label) }
        fun rowHasAction(label: String, action: String): Boolean {
            val labelNode = node(label) ?: return false
            val row = generateSequence(labelNode) { it.parent }.firstOrNull { it.isClickable } ?: return false
            return row.findVisible { candidate ->
                listOf(candidate.text, candidate.contentDescription).any { value ->
                    value?.toString()?.contains(action) == true
                }
            } != null
        }
        fun click(label: String) {
            await("Missing action: $label") { node(label) != null }
            val clickable = generateSequence(node(label)) { it.parent }.firstOrNull { it.isClickable }
            assertTrue("Cannot click $label", requireNotNull(clickable).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun checked(label: String): Boolean? {
            val row = node(label) ?: return null
            return generateSequence(row) { it.parent }.firstOrNull { it.isCheckable }?.isChecked
        }
        fun back() {
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input keyevent ${KeyEvent.KEYCODE_BACK}"),
            ).use { it.readBytes() }
        }
        fun openPicker() {
            click(context.getString(R.string.folder_options))
            click(context.getString(R.string.folder_action_select_apps))
            await("The full-screen folder editor did not open") {
                node(context.getString(R.string.folder_edit_title)) != null && checked(apps[0].accessibilityLabel) != null
            }
        }
        val drawerPreferences = DrawerPreferences(context)
        val alreadyHidden = apps[2].key in drawerPreferences.hiddenApps
        var hidApp = false
        var failure: Throwable? = null
        var ungroupedIds = emptyList<Long>()
        val protectedTargets = context.getSharedPreferences("gesture_work_targets", Context.MODE_PRIVATE)
        val quarantineTokens = mutableListOf<String>()
        try {
            if (!alreadyHidden) {
                drawerPreferences.hiddenApps = drawerPreferences.hiddenApps + apps[2].key
                hidApp = true
            }
            serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                controller.selectWorkspacePage(pageId)
                awaitState(controller, "fixture folder") {
                    it.activePageId == pageId && it.folders.containsKey(folderId)
                }
                await("The folder tile did not render") {
                    var found = false
                    scenario.onActivity { found = it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1) != null }
                    found
                }
                scenario.onActivity {
                    assertTrue(requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performClick())
                }
                openPicker()
                assertEquals(true, checked(apps[0].accessibilityLabel))
                assertEquals(false, checked(apps[2].accessibilityLabel))
                click(apps[0].accessibilityLabel)
                click(apps[2].accessibilityLabel)
                await("Both staged changes should be reflected") {
                    checked(apps[0].accessibilityLabel) == false && checked(apps[2].accessibilityLabel) == true
                }
                scenario.recreate()
                await("The editor and draft should survive activity recreation") {
                    node(context.getString(R.string.folder_edit_title)) != null &&
                        checked(apps[0].accessibilityLabel) == false && checked(apps[2].accessibilityLabel) == true
                }
                click(context.getString(R.string.folder_edit_close))
                assertEquals(apps.take(2).map { it.key.packageName }, items.folderMembersInOrder(folderId).map { it.packageName })
                openPicker()
                assertEquals(true, checked(apps[0].accessibilityLabel))
                assertEquals(false, checked(apps[2].accessibilityLabel))
                click(apps[0].accessibilityLabel)
                back()
                openPicker()
                assertEquals(true, checked(apps[0].accessibilityLabel))
                click(apps[0].accessibilityLabel)
                click(apps[2].accessibilityLabel)
                click(context.getString(R.string.rename_save))
                awaitState(controller, "mixed folder edit") {
                    it.folderContents[folderId].orEmpty().map { pin -> pin.app.key } == listOf(apps[1].key, apps[2].key)
                }
                assertEquals(listOf(apps[1].key.packageName, apps[2].key.packageName),
                    items.folderMembersInOrder(folderId).map { it.packageName })
                back()
                await("The folder should close before opening its Home menu") {
                    node(context.getString(R.string.folder_options)) == null
                }
                scenario.onActivity {
                    val tile = requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                    assertTrue(tile.performLongClick())
                }
                var artworkBounds = Rect()
                var displayFrame = Rect()
                scenario.onActivity { activity ->
                    val tile = requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                    artworkBounds = screenBounds(requireNotNull(tile.findViewById<View>(R.id.app_icon)))
                    tile.getWindowVisibleDisplayFrame(displayFrame)
                }
                assertFolderMenu(context, ::node, artworkBounds, displayFrame, hasPageMove = true)
                val originalFolder = requireNotNull(folders.getById(folderId))
                val originalMembers = items.folderMembersInOrder(folderId)
                click(context.getString(R.string.folder_unpin))
                awaitState(controller, "workspace folder removed") { folderId !in it.folders }
                assertNull(folders.getById(folderId))
                assertTrue(items.folderMembersInOrder(folderId).isEmpty())
                await("The removal snackbar must offer Undo") {
                    node(context.getString(R.string.folder_unpinned)) != null &&
                        node(context.getString(R.string.folder_unpin_undo)) != null
                }
                click(context.getString(R.string.folder_unpin_undo))
                awaitState(controller, "workspace folder restored") { folderId in it.folders }
                assertEquals(originalFolder, folders.getById(folderId))
                assertEquals(originalMembers, items.folderMembersInOrder(folderId))
                await("The restored folder tile should render") {
                    var ready = false
                    scenario.onActivity { ready = it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1) != null }
                    ready
                }
                scenario.onActivity {
                    assertTrue(requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performLongClick())
                }
                click(context.getString(R.string.folder_action_select_apps))
                await("Home's folder menu should open the same editor") {
                    node(context.getString(R.string.folder_edit_title)) != null && checked(apps[2].accessibilityLabel) == true
                }
                click(context.getString(R.string.folder_edit_close))
                fun seek(label: String) {
                    for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                        repeat(6) {
                            if (node(label) != null) return
                            root()?.findVisible { it.isScrollable }?.performAction(direction)
                            SystemClock.sleep(50)
                        }
                    }
                }
                fun seekRowAction(label: String, action: String) {
                    for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                        repeat(6) {
                            if (rowHasAction(label, action)) return
                            root()?.findVisible { it.isScrollable }?.performAction(direction)
                            SystemClock.sleep(50)
                        }
                    }
                }
                fun seekEditable() {
                    for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                        repeat(6) {
                            if (root()?.findVisible { it.isEditable } != null) return
                            root()?.findVisible { it.isScrollable }?.performAction(direction)
                            SystemClock.sleep(50)
                        }
                    }
                }
                fun openShortcutEdit() {
                    scenario.onActivity {
                        assertTrue(requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performLongClick())
                    }
                    seek(context.getString(R.string.folder_edit))
                    click(context.getString(R.string.folder_edit))
                    await("Shortcut editor opens") { node(context.getString(R.string.folder_swipe_to_open)) != null }
                }
                fun choose(label: String) {
                    val titles = listOf(
                        context.getString(R.string.icon_swipe_up),
                        context.getString(R.string.icon_swipe_down),
                        context.getString(R.string.folder_tap_action),
                    )
                    val none = context.getString(R.string.icon_swipe_none)
                    await("Action picker should be focused and ready") {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        automation.windows.any { window ->
                            window.isFocused && window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                                window.title?.toString() in titles &&
                                window.root?.findVisible { hasLabel(it, none) } != null
                        }
                    }
                    seek(label)
                    click(label)
                }
                openShortcutEdit()
                fun imeVisible(): Boolean {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    return automation.windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                }
                fun editableFocused(): Boolean = root()?.findVisible { it.isEditable && it.isFocused } != null
                await("The shortcut editor should initially have no IME") { !imeVisible() }
                automation.waitForIdle(100, 2_000)
                assertFalse("The shortcut editor should initially have no IME", imeVisible())
                seekEditable()
                val editable = requireNotNull(root()?.findVisible { it.isEditable })
                assertTrue(editable.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await("The editable field should gain focus and show the IME") { editableFocused() && imeVisible() }
                scenario.recreate()
                await("Field focus and the IME should return after recreation") { editableFocused() && imeVisible() }
                back()
                await("Back hides the IME without closing the shortcut editor") {
                    !imeVisible() && node(context.getString(R.string.folder_swipe_to_open)) != null
                }
                click(context.getString(R.string.icon_swipe_up))
                choose(context.getString(R.string.folder_first_item))
                seekRowAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.folder_first_item))
                await("Swipe-up row shows the first-item action") {
                    rowHasAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.folder_first_item))
                }
                click(context.getString(R.string.icon_swipe_up))
                await("The action picker heading should appear") {
                    node(context.getString(R.string.icon_swipe_choose_action)) != null
                }
                val pickerLocale = context.resources.configuration.locales[0]
                click(context.getString(R.string.drawer_tab_apps).uppercase(pickerLocale))
                await("The app picker search field should appear") {
                    root()?.findVisible { it.isEditable } != null
                }
                val searchArguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "restored query")
                }
                assertTrue(requireNotNull(root()?.findVisible { it.isEditable })
                    .performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, searchArguments))
                await("The search query should be entered") {
                    root()?.findVisible { it.isEditable && it.text?.toString() == "restored query" } != null
                }
                scenario.recreate()
                await("The action picker and search query should survive recreation") {
                    node(context.getString(R.string.icon_swipe_choose_action)) != null &&
                        root()?.findVisible { it.isEditable && it.text?.toString() == "restored query" } != null
                }
                click(context.getString(R.string.icon_swipe_tab_actions).uppercase(pickerLocale))
                choose(context.getString(R.string.settings_gesture_action_assistant))
                seekRowAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.settings_gesture_action_assistant))
                await("Swipe-up row shows the Assistant action") {
                    rowHasAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.settings_gesture_action_assistant))
                }
                seek(context.getString(R.string.folder_swipe_to_open))
                click(context.getString(R.string.folder_swipe_to_open))
                await("Enabling swipe exposes the tap action") { node(context.getString(R.string.folder_tap_action)) != null }
                scenario.recreate()
                await("The staged shortcut editor survives recreation") { node(context.getString(R.string.folder_tap_action)) != null }
                assertFalse(requireNotNull(folders.getById(folderId)).swipeToOpen)
                await("Swipe-to-open remains checked after recreation") {
                    checked(context.getString(R.string.folder_swipe_to_open)) == true
                }
                click(context.getString(R.string.folder_swipe_to_open))
                await("Swipe-to-open is unchecked") {
                    checked(context.getString(R.string.folder_swipe_to_open)) == false
                }
                seekRowAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.settings_gesture_action_assistant))
                await("The hidden up assignment returns when disabled") {
                    rowHasAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.settings_gesture_action_assistant))
                }
                back()
                await("Cancel closes without saving") { node(context.getString(R.string.folder_swipe_to_open)) == null }
                assertNull(requireNotNull(folders.getById(folderId)).swipeUpAction)
                openShortcutEdit()
                click(context.getString(R.string.icon_swipe_up))
                choose(context.getString(R.string.icon_swipe_action_drawer))
                seekRowAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.settings_gesture_action_drawer))
                await("Swipe-up row shows the drawer action before saving") {
                    rowHasAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.settings_gesture_action_drawer))
                }
                seek(context.getString(R.string.folder_swipe_to_open))
                click(context.getString(R.string.folder_swipe_to_open))
                seek(context.getString(R.string.icon_swipe_done))
                click(context.getString(R.string.icon_swipe_done))
                awaitState(controller, "default first-item tap") {
                    it.folders[folderId]?.let { folder ->
                        folder.swipeToOpen && folder.tapAction == FolderAction.FirstItem &&
                            folder.swipeUpAction == FolderAction.Global(GestureAction.OPEN_DRAWER)
                    } == true
                }
                assertEquals(
                    FolderAction.Global(GestureAction.OPEN_DRAWER),
                    folderActionFromStorage(requireNotNull(folders.getById(folderId)).swipeUpAction),
                )
                await("First-item folder tile is rebound") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val tile = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)
                        ready = tile?.createAccessibilityNodeInfo()?.actionList?.any {
                            it.id == R.id.folder_accessibility_open
                        } == true
                    }
                    ready
                }
                val monitor = instrumentation.addMonitor(apps[1].key.className, null, true)
                try {
                    scenario.onActivity {
                        assertTrue(requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performClick())
                    }
                    await("Tapping launches the first persisted member") { monitor.hits > 0 }
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
                val missingId = items.insert(WorkspaceItemEntity(
                    packageName = "qa.unavailable.folder.first", className = "qa.unavailable.folder.first.Main",
                    userSerial = serial, container = Container.WORKSPACE.name, cellIndex = -1,
                    folderId = folderId, pageId = null, restoredPending = true,
                ))
                awaitState(controller, "unavailable first folder member") {
                    it.folders[folderId]?.firstMemberId == missingId &&
                        it.folderContents[folderId].orEmpty().none { member -> member.id == missingId }
                }
                await("Unavailable first member is not replaced by the next icon") {
                    var placeholder = false
                    scenario.onActivity { activity ->
                        val tile = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)
                        placeholder = tile?.findViewById<ImageView>(R.id.app_icon)?.drawable is FolderPreviewDrawable
                    }
                    placeholder
                }
                val wrongApp = instrumentation.addMonitor(apps[1].key.className, null, true)
                try {
                    automation.executeAndWaitForEvent(
                        {
                            scenario.onActivity {
                                assertTrue(requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performClick())
                            }
                        },
                        { event -> event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                            event.text.any { it.toString() == context.getString(R.string.toast_shortcut_unavailable) } },
                        3_000,
                    ).recycle()
                    assertEquals("The next visible app must not launch", 0, wrongApp.hits)
                } finally {
                    instrumentation.removeMonitor(wrongApp)
                    items.deleteById(missingId)
                }
                awaitState(controller, "restored first folder member") {
                    it.folders[folderId]?.firstMemberId != missingId
                }
                openShortcutEdit()
                click(context.getString(R.string.folder_tap_action))
                choose(context.getString(R.string.settings_gesture_action_default_page))
                seekRowAction(context.getString(R.string.folder_tap_action), context.getString(R.string.settings_gesture_action_default_page))
                await("Tap row shows the default page action") {
                    rowHasAction(context.getString(R.string.folder_tap_action), context.getString(R.string.settings_gesture_action_default_page))
                }
                scenario.recreate()
                await("The folder tap-action control should be visible after recreation") {
                    node(context.getString(R.string.folder_tap_action)) != null
                }
                seekRowAction(context.getString(R.string.folder_tap_action), context.getString(R.string.settings_gesture_action_default_page))
                await("The staged default page tap action survives recreation") {
                    rowHasAction(context.getString(R.string.folder_tap_action), context.getString(R.string.settings_gesture_action_default_page))
                }
                click(context.getString(R.string.folder_tap_action))
                choose(context.getString(R.string.icon_swipe_action_search))
                click(context.getString(R.string.icon_swipe_down))
                choose(context.getString(R.string.icon_swipe_action_settings))
                seekRowAction(context.getString(R.string.icon_swipe_down), context.getString(R.string.settings_gesture_action_settings))
                await("Swipe-down row shows the settings action") {
                    rowHasAction(context.getString(R.string.icon_swipe_down), context.getString(R.string.settings_gesture_action_settings))
                }
                seekEditable()
                var field: AccessibilityNodeInfo? = null
                await("Folder name field becomes visible") {
                    field = root()?.findVisible { it.isEditable }
                    field != null
                }
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Edited tools")
                }
                assertTrue(requireNotNull(field).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
                seek(context.getString(R.string.icon_swipe_done))
                click(context.getString(R.string.icon_swipe_done))
                awaitState(controller, "saved folder shortcut edit") {
                    it.folders[folderId]?.let { folder ->
                        folder.title == "Edited tools" && folder.swipeToOpen &&
                            folder.tapAction == FolderAction.Global(GestureAction.OPEN_SEARCH) &&
                            folder.swipeDownAction == FolderAction.Global(GestureAction.OPEN_SETTINGS)
                    } == true
                }
                val saved = requireNotNull(folders.getById(folderId))
                assertEquals(FolderAction.Global(GestureAction.OPEN_SEARCH), folderActionFromStorage(saved.tapAction, FolderAction.FirstItem))
                await("The shortcut tile reflects the new tap action") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val tile = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)
                        ready = tile?.contentDescription?.toString()?.contains(context.getString(R.string.settings_gesture_action_search)) == true
                    }
                    ready
                }
                scenario.onActivity {
                    assertTrue(requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performClick())
                }
                await("The configured tap opens search") {
                    var searchOpen = false
                    scenario.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        searchOpen = drawer.isOpen && drawer.isSearchOpen
                    }
                    searchOpen
                }
                scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
                val settingsMonitor = instrumentation.addMonitor(
                    dev.vladon.vesna.launcher.settings.SettingsActivity::class.java.name, null, true,
                )
                try {
                    scenario.onActivity {
                        val tile = requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                        assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
                    }
                    await("The configured down action opens Settings") { settingsMonitor.hits > 0 }
                } finally {
                    instrumentation.removeMonitor(settingsMonitor)
                }
                scenario.onActivity {
                    val tile = requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                    assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_open, null))
                }
                await("Open folder remains accessible when tap is reassigned") {
                    node(context.getString(R.string.folder_options)) != null
                }
                back()
                await("The folder closes before editing its unavailable work action") {
                    node(context.getString(R.string.folder_options)) == null
                }
                val unavailableWork = FolderAction.App(AppKey("private.work.target", "private.work.target.Main", 10))
                folders.update(requireNotNull(folders.getById(folderId)).copy(
                    tapAction = unavailableWork.toFolderActionStorage(),
                ))
                awaitState(controller, "unavailable work target") {
                    it.folders[folderId]?.tapAction == unavailableWork
                }
                openShortcutEdit()
                await("Unavailable target is labelled without disclosing its package") {
                    node(context.getString(R.string.folder_action_unavailable)) != null
                }
                assertNull(node("private.work.target"))
                back()
                await("Back closes the shortcut editor") { node(context.getString(R.string.folder_swipe_to_open)) == null }
                assertEquals(unavailableWork.toFolderActionStorage(), requireNotNull(folders.getById(folderId)).tapAction)
                val targetStore = GestureTargetStore(protectedTargets) { false }
                repeat(3) {
                    quarantineTokens += requireNotNull(targetStore.protect("""{"kind":"legacy_quarantined","payload":"private.work.target"}"""))
                }
                val (upToken, downToken, tapToken) = quarantineTokens
                folders.update(requireNotNull(folders.getById(folderId)).copy(
                    swipeUpAction = upToken, swipeDownAction = downToken, tapAction = tapToken,
                ))
                awaitState(controller, "quarantined folder actions") {
                    it.folders[folderId]?.let { folder ->
                        folder.swipeUpAction == FolderAction.None && folder.swipeDownAction == FolderAction.None &&
                            folder.tapAction == FolderAction.None
                    } == true
                }
                openShortcutEdit()
                val clearUp = context.getString(R.string.gesture_legacy_clear_label, context.getString(R.string.icon_swipe_up))
                val clearTap = context.getString(R.string.gesture_legacy_clear_label, context.getString(R.string.folder_tap_action))
                seekRowAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.gesture_legacy_unavailable))
                await("Hidden up action is quarantined") {
                    rowHasAction(context.getString(R.string.icon_swipe_up), context.getString(R.string.gesture_legacy_unavailable))
                }
                assertNull(node("private.work.target"))
                click(clearUp)
                scenario.recreate()
                seek(clearTap)
                await("Cleared up action remains staged after recreation") {
                    node(clearTap) != null && node(clearUp) == null
                }
                click(context.getString(android.R.string.cancel))
                await("Cancel closes the quarantined action editor") { node(context.getString(R.string.folder_swipe_to_open)) == null }
                val cancelled = requireNotNull(folders.getById(folderId))
                assertEquals(upToken, cancelled.swipeUpAction)
                assertEquals(downToken, cancelled.swipeDownAction)
                assertEquals(tapToken, cancelled.tapAction)
                openShortcutEdit()
                seek(context.getString(R.string.folder_tap_action))
                click(context.getString(R.string.folder_tap_action))
                choose(context.getString(R.string.icon_swipe_none))
                seek(context.getString(R.string.icon_swipe_down))
                click(context.getString(R.string.icon_swipe_down))
                choose(context.getString(R.string.icon_swipe_action_search))
                seek(context.getString(R.string.icon_swipe_done))
                click(context.getString(R.string.icon_swipe_done))
                awaitState(controller, "saved quarantined folder actions") {
                    it.folders[folderId]?.swipeDownAction == FolderAction.Global(GestureAction.OPEN_SEARCH)
                }
                val quarantinedSaved = requireNotNull(folders.getById(folderId))
                assertEquals(upToken, quarantinedSaved.swipeUpAction)
                assertEquals(FolderAction.Global(GestureAction.OPEN_SEARCH), folderActionFromStorage(quarantinedSaved.swipeDownAction))
                assertEquals(FolderAction.None, folderActionFromStorage(quarantinedSaved.tapAction, FolderAction.FirstItem))
                val members = items.folderMembersInOrder(folderId)
                assertEquals(2, members.size)
                db.withTransaction {
                    items.updateCustomLabel(members[0].id, "Zulu")
                    items.updateCustomLabel(members[1].id, "Alpha")
                }
                awaitState(controller, "unsorted folder labels") {
                    it.folderContents[folderId].orEmpty().map { pin -> pin.app.label } == listOf("Zulu", "Alpha")
                }
                scenario.onActivity {
                    assertTrue(requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performLongClick())
                }
                click(context.getString(R.string.folder_action_sort))
                awaitState(controller, "closed-folder sort") {
                    it.folderContents[folderId].orEmpty().map { pin -> pin.id } == listOf(members[1].id, members[0].id)
                }
                await("The sorted folder tile must be current before ungrouping") {
                    var current = false
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        current = (workspace.contentAt(1) as? CellContent.FolderCell)?.folder == controller.state.value.folders[folderId]
                    }
                    current
                }
                ungroupedIds = members.map { it.id }
                scenario.onActivity {
                    val tile = requireNotNull(it.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                    val action = tile.createAccessibilityNodeInfo().actionList.single { action ->
                        action.id == R.id.folder_accessibility_ungroup
                    }
                    assertEquals(context.getString(R.string.folder_ungroup), action.label.toString())
                    assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_ungroup, null))
                }
                awaitState(controller, "accessible ungroup") { folderId !in it.folders }
                val promoted = items.getAll().filter { it.id in ungroupedIds }
                assertEquals(ungroupedIds.toSet(), promoted.map { it.id }.toSet())
                assertTrue(promoted.all { it.folderId == null && it.container == Container.WORKSPACE.name && it.pageId == pageId })
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                if (hidApp) drawerPreferences.hiddenApps = drawerPreferences.hiddenApps - apps[2].key
                serviceInfo.flags = previousFlags
                automation.serviceInfo = serviceInfo
                controller.selectWorkspacePage(initial.activePageId)
                db.withTransaction {
                    ungroupedIds.forEach { items.deleteById(it) }
                    items.deleteFolderMembers(folderId)
                    folders.deleteById(folderId)
                    pages.deleteIfEmpty(pageId)
                }
                val edit = protectedTargets.edit()
                quarantineTokens.forEach { edit.remove(it) }
                assertTrue(edit.commit())
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    @Test
    fun dockFolderMenuOpensTheSameEditorAndSaves() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val appearance = AppearancePreferences(context)
        val previousUndoBar = appearance.showUndoBar
        val automation = instrumentation.uiAutomation
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val serial = requireNotNull(context.getSystemService(UserManager::class.java))
            .getSerialNumberForUser(Process.myUserHandle())
        val initial = awaitState(controller, "selectable apps and dock") {
            it.catalogueReady && it.pageIds.isNotEmpty() &&
                it.apps.filter { app -> app.key.userSerial == serial }.distinctBy { app -> app.accessibilityLabel }.size >= 3
        }
        val slot = (0 until initial.dockPageCount).asSequence().flatMap { page ->
            (0 until initial.dockCapacity).asSequence().map { column -> DockPages.globalSlot(page, column, initial.dockCapacity) }
        }.firstOrNull { it !in initial.dock.slots }
        assumeTrue("A free dock slot is required for this isolated fixture", slot != null)
        val chosenSlot = requireNotNull(slot)
        val apps = initial.apps.filter { it.key.userSerial == serial }.distinctBy { it.accessibilityLabel }.take(3)
        val db = graph.database
        val folders = db.folderDao()
        val items = db.workspaceItemDao()
        val folderId = db.withTransaction {
            val id = folders.insert(FolderEntity(
                title = "QA dock editor", cellIndex = chosenSlot, pageId = null, container = Container.DOCK.name,
            ))
            apps.take(2).forEachIndexed { index, app ->
                items.insert(WorkspaceItemEntity(
                    packageName = app.key.packageName, className = app.key.className, userSerial = app.key.userSerial,
                    container = Container.WORKSPACE.name, cellIndex = index, folderId = id,
                ))
            }
            id
        }
        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        fun root(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.firstOrNull { it.isFocused }?.root
        }
        fun node(label: String): AccessibilityNodeInfo? = root()?.findVisible { candidate ->
            listOf(candidate.text, candidate.contentDescription).any { value ->
                value?.toString()?.let { text ->
                    text == label || text.lineSequence().any { it.trim() == label } ||
                        text.startsWith("$label. ") || text.startsWith("$label, ")
                } == true
            }
        }
        fun click(label: String) {
            await("Missing action: $label") { node(label) != null }
            val target = generateSequence(node(label)) { it.parent }.firstOrNull { it.isClickable }
            assertTrue(requireNotNull(target).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun checked(label: String): Boolean? = generateSequence(node(label)) { it.parent }
            .firstOrNull { it.isCheckable }?.isChecked
        fun seek(label: String) {
            for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                repeat(6) {
                    if (node(label) != null) return
                    root()?.findVisible { it.isScrollable }?.performAction(direction)
                    SystemClock.sleep(50)
                }
            }
        }
        var failure: Throwable? = null
        try {
            appearance.showUndoBar = true
            serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            awaitState(controller, "fixture dock folder") {
                it.dock.entries.any { entry -> entry is DockEntry.Folder && entry.folder.id == folderId }
            }
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                await("Dock fixture tile should render") {
                    var found = false
                    scenario.onActivity { activity ->
                        val dock = activity.findViewById<DockView>(R.id.dock)
                        dock.showPage(DockPages.pageOf(chosenSlot))
                        val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                            entry is DockEntry.Folder && entry.folder.id == folderId
                        }
                        found = index >= 0 && dock.childAtPin(index)?.isShown == true
                    }
                    found
                }
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                        entry is DockEntry.Folder && entry.folder.id == folderId
                    }
                    assertTrue(requireNotNull(dock.childAtPin(index)).performLongClick())
                }
                var artworkBounds = Rect()
                var displayFrame = Rect()
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                        entry is DockEntry.Folder && entry.folder.id == folderId
                    }
                    val tile = requireNotNull(dock.childAtPin(index))
                    artworkBounds = screenBounds(requireNotNull(tile.findViewById<View>(R.id.app_icon)))
                    tile.getWindowVisibleDisplayFrame(displayFrame)
                }
                assertFolderMenu(context, ::node, artworkBounds, displayFrame, hasPageMove = false)
                val originalFolder = requireNotNull(folders.getById(folderId))
                val originalMembers = items.folderMembersInOrder(folderId)
                click(context.getString(R.string.folder_unpin))
                awaitState(controller, "dock folder removed") { folderId !in it.folders }
                assertNull(folders.getById(folderId))
                assertTrue(items.folderMembersInOrder(folderId).isEmpty())
                await("The dock removal snackbar must offer Undo") {
                    node(context.getString(R.string.folder_unpinned)) != null &&
                        node(context.getString(R.string.folder_unpin_undo)) != null
                }
                click(context.getString(R.string.folder_unpin_undo))
                awaitState(controller, "dock folder restored") { folderId in it.folders }
                assertEquals(originalFolder, folders.getById(folderId))
                assertEquals(originalMembers, items.folderMembersInOrder(folderId))
                await("The restored dock folder tile should render") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val dock = activity.findViewById<DockView>(R.id.dock)
                        val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                            entry is DockEntry.Folder && entry.folder.id == folderId
                        }
                        ready = index >= 0 && dock.childAtPin(index)?.isShown == true
                    }
                    ready
                }
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                        entry is DockEntry.Folder && entry.folder.id == folderId
                    }
                    val tile = requireNotNull(dock.childAtPin(index))
                    tile.layoutDirection = View.LAYOUT_DIRECTION_RTL
                    assertTrue(tile.performLongClick())
                    artworkBounds = screenBounds(requireNotNull(tile.findViewById<View>(R.id.app_icon)))
                    tile.getWindowVisibleDisplayFrame(displayFrame)
                }
                assertFolderMenu(context, ::node, artworkBounds, displayFrame, hasPageMove = false)
                click(context.getString(R.string.folder_action_select_apps))
                await("Dock menu should expose existing checked members") {
                    node(context.getString(R.string.folder_edit_title)) != null &&
                        checked(apps[0].accessibilityLabel) == true && checked(apps[2].accessibilityLabel) == false
                }
                click(apps[2].accessibilityLabel)
                click(context.getString(R.string.rename_save))
                awaitState(controller, "dock editor save") {
                    it.folderContents[folderId].orEmpty().map { pin -> pin.app.key } == apps.map { app -> app.key }
                }
                assertEquals(apps.map { it.key.packageName }, items.folderMembersInOrder(folderId).map { it.packageName })
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                        entry is DockEntry.Folder && entry.folder.id == folderId
                    }
                    assertTrue(requireNotNull(dock.childAtPin(index)).performLongClick())
                }
                click(context.getString(R.string.folder_edit))
                click(context.getString(R.string.folder_swipe_to_open))
                await("Swipe-to-open is enabled in the dock editor") { checked(context.getString(R.string.folder_swipe_to_open)) == true }
                seek(context.getString(R.string.folder_tap_action))
                click(context.getString(R.string.folder_tap_action))
                click(context.getString(R.string.icon_swipe_action_drawer))
                seek(context.getString(R.string.icon_swipe_done))
                click(context.getString(R.string.icon_swipe_done))
                awaitState(controller, "dock shortcut binding") {
                    it.folders[folderId]?.let { folder ->
                        folder.swipeToOpen && folder.tapAction == FolderAction.Global(GestureAction.OPEN_DRAWER)
                    } == true
                }
                await("Dock accessibility action should follow the saved toggle") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val dock = activity.findViewById<DockView>(R.id.dock)
                        val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                            entry is DockEntry.Folder && entry.folder.id == folderId
                        }
                        val tile = dock.childAtPin(index)
                        ready = tile?.createAccessibilityNodeInfo()?.actionList?.any {
                            it.id == R.id.folder_accessibility_open
                        } == true
                    }
                    ready
                }
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                        entry is DockEntry.Folder && entry.folder.id == folderId
                    }
                    assertTrue(requireNotNull(dock.childAtPin(index)).performClick())
                }
                await("Tapping the dock folder dispatches its selected drawer action") {
                    var open = false
                    scenario.onActivity { open = it.findViewById<DrawerView>(R.id.drawer).isOpen }
                    open
                }
                scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                        entry is DockEntry.Folder && entry.folder.id == folderId
                    }
                    assertTrue(requireNotNull(dock.childAtPin(index)).performAccessibilityAction(R.id.folder_accessibility_open, null))
                }
                await("Dock folder can still be opened accessibly") { node(context.getString(R.string.folder_options)) != null }
                scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
                ParcelFileDescriptor.AutoCloseInputStream(
                    automation.executeShellCommand("input keyevent ${KeyEvent.KEYCODE_BACK}"),
                ).use { it.readBytes() }
                await("Back dismisses the open dock folder") { node(context.getString(R.string.folder_options)) == null }
                appearance.showUndoBar = false
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val index = controller.state.value.dock.entries.indexOfFirst { entry ->
                        entry is DockEntry.Folder && entry.folder.id == folderId
                    }
                    assertTrue(requireNotNull(dock.childAtPin(index)).performLongClick())
                }
                click(context.getString(R.string.folder_unpin))
                awaitState(controller, "dock folder removed without undo bar") { folderId !in it.folders }
                assertNull(folders.getById(folderId))
                assertTrue(items.folderMembersInOrder(folderId).isEmpty())
                assertNull(node(context.getString(R.string.folder_unpinned)))
                assertNull(node(context.getString(R.string.folder_unpin_undo)))
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                appearance.showUndoBar = previousUndoBar
                serviceInfo.flags = previousFlags
                automation.serviceInfo = serviceInfo
                db.withTransaction {
                    items.deleteFolderMembers(folderId)
                    folders.deleteById(folderId)
                }
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    @Test
    fun toggleDockHomeAndFolderActionsPreservePinsAndVisibilityAcrossRecreation() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val serial = requireNotNull(context.getSystemService(UserManager::class.java))
            .getSerialNumberForUser(Process.myUserHandle())
        val initial = awaitState(controller, "toggle dock fixture") {
            it.catalogueReady && it.mainPageId != null &&
                it.apps.count { app -> app.key.userSerial == serial } >= 2
        }
        val apps = initial.apps.filter { it.key.userSerial == serial }.distinctBy { it.key }.take(2)
        require(apps.size == 2)
        val db = graph.database
        val pages = db.workspacePageDao()
        val folders = db.folderDao()
        val items = db.workspaceItemDao()
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(GestureId.DOUBLE_TAP.preferenceKey, "dock_visible", "gesture_hint_shown")
        val saved = stored.all.filterKeys { it in keys }
        val action = FolderAction.Global(GestureAction.TOGGLE_DOCK)
        val existingPins = items.getAll().filter { it.container == Container.DOCK.name && it.folderId == null }
        val (pageId, folderId, addedPin) = db.withTransaction {
            val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
            val folder = folders.insert(FolderEntity(
                title = "QA toggle dock", cellIndex = 1, pageId = page, swipeToOpen = true,
                swipeDownAction = action.toFolderActionStorage(), tapAction = action.toFolderActionStorage(),
            ))
            apps.forEachIndexed { index, app ->
                items.insert(WorkspaceItemEntity(
                    packageName = app.key.packageName, className = app.key.className,
                    userSerial = app.key.userSerial, container = Container.WORKSPACE.name,
                    cellIndex = index, folderId = folder,
                ))
            }
            val pin = if (existingPins.isEmpty()) {
                val occupied = folders.getAll().filter { it.container == Container.DOCK.name }.map { it.cellIndex }.toSet()
                val slot = (0 until 40).first { it !in occupied }
                items.insert(WorkspaceItemEntity(
                    packageName = apps[0].key.packageName, className = apps[0].key.className,
                    userSerial = apps[0].key.userSerial, container = Container.DOCK.name, cellIndex = slot,
                ))
            } else null
            Triple(page, folder, pin)
        }
        var failure: Throwable? = null
        try {
            stored.edit().putBoolean("gesture_hint_shown", true).commit()
            val preferences = WorkspacePreferences(context)
            preferences.setGestureBinding(GestureId.DOUBLE_TAP, GestureAction.TOGGLE_DOCK)
            val dockPreferences = DockPreferences(context)
            dockPreferences.visible = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                controller.selectWorkspacePage(pageId)
                awaitState(controller, "toggle dock folder") {
                    it.activePageId == pageId && it.folders[folderId] != null && !it.isDragPagePreview
                }
                await("The toggle dock folder is rendered") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val current = controller.state.value.folders[folderId]
                        ready = current != null &&
                            (workspace.contentAt(1) as? CellContent.FolderCell)?.folder == current &&
                            workspace.findChildForCell(1)?.isShown == true
                    }
                    ready
                }
                val pins = items.getAll().filter { it.container == Container.DOCK.name && it.folderId == null }
                assertTrue(pins.isNotEmpty())
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val dock = activity.findViewById<View>(R.id.dock)
                    assertEquals(View.VISIBLE, dock.visibility)
                    requireNotNull(workspace.onGesture).invoke(GestureId.DOUBLE_TAP)
                    assertFalse(dockPreferences.visible)
                    assertEquals(View.GONE, dock.visibility)
                }
                assertEquals(pins, items.getAll().filter { it.container == Container.DOCK.name && it.folderId == null })
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.dock).visibility)
                }
                controller.selectWorkspacePage(pageId)
                awaitState(controller, "restored toggle dock folder") { it.activePageId == pageId && it.folders[folderId] != null }
                await("The restored toggle dock folder is rendered") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        ready = (workspace.contentAt(1) as? CellContent.FolderCell)?.folder == controller.state.value.folders[folderId] &&
                            workspace.findChildForCell(1)?.isShown == true
                    }
                    ready
                }
                scenario.onActivity { activity ->
                    val tile = requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                    assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
                    assertTrue(dockPreferences.visible)
                    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.dock).visibility)
                    assertTrue(tile.performClick())
                    assertFalse(dockPreferences.visible)
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.dock).visibility)
                }
                assertEquals(pins, items.getAll().filter { it.container == Container.DOCK.name && it.folderId == null })
                val restored = requireNotNull(folders.getById(folderId))
                assertEquals(action, folderActionFromStorage(restored.swipeDownAction))
                assertEquals(action, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                val edit = stored.edit()
                for (key in keys) {
                    when (val value = saved[key]) {
                        is String -> edit.putString(key, value)
                        is Boolean -> edit.putBoolean(key, value)
                        else -> edit.remove(key)
                    }
                }
                edit.commit()
                controller.selectWorkspacePage(initial.activePageId)
                awaitState(controller, "restoring original page") { it.activePageId == initial.activePageId }
                db.withTransaction {
                    addedPin?.let { items.deleteDockPin(it) }
                    items.deleteFolderMembers(folderId)
                    folders.deleteById(folderId)
                    pages.deleteIfEmpty(pageId)
                }
                awaitState(controller, "removing toggle dock fixture") { pageId !in it.pageIds }
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    @Test
    fun assistantBindingsDispatchWithoutLaunchingAnExternalActivity() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val serial = requireNotNull(context.getSystemService(UserManager::class.java))
            .getSerialNumberForUser(Process.myUserHandle())
        val initial = awaitState(controller, "assistant fixture") {
            it.catalogueReady && it.mainPageId != null && it.mainPageId in it.pageIds &&
                it.apps.filter { app -> app.key.userSerial == serial }.distinctBy { app -> app.key }.size >= 2
        }
        val main = requireNotNull(initial.mainPageId)
        val apps = initial.apps.filter { it.key.userSerial == serial }.distinctBy { it.key }.take(2)
        val db = graph.database
        val pages = db.workspacePageDao()
        val folders = db.folderDao()
        val items = db.workspaceItemDao()
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(GestureId.DOUBLE_TAP.preferenceKey, "gesture_home_button",
            "gesture_home_button_main_page_only", "gesture_hint_shown")
        val saved = stored.all.filterKeys { it in keys }
        val preferences = WorkspacePreferences(context)
        val action = FolderAction.Global(GestureAction.OPEN_ASSISTANT)
        val (pageId, folderId) = db.withTransaction {
            val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
            val folder = folders.insert(FolderEntity(
                title = "QA assistant folder", cellIndex = 1, pageId = page, swipeToOpen = true,
                swipeUpAction = action.toFolderActionStorage(), swipeDownAction = action.toFolderActionStorage(),
                tapAction = action.toFolderActionStorage(),
            ))
            apps.forEachIndexed { index, app ->
                items.insert(WorkspaceItemEntity(
                    packageName = app.key.packageName, className = app.key.className,
                    userSerial = app.key.userSerial, container = Container.WORKSPACE.name,
                    cellIndex = index, folderId = folder,
                ))
            }
            page to folder
        }
        val monitor = instrumentation.addMonitor(IntentFilter(Intent.ACTION_ASSIST), null, true)
        var failure: Throwable? = null
        try {
            stored.edit().putBoolean("gesture_hint_shown", true).commit()
            preferences.setGestureBinding(GestureId.DOUBLE_TAP, GestureAction.OPEN_ASSISTANT)
            preferences.homeButtonBinding = GestureAction.OPEN_ASSISTANT
            preferences.homeButtonMainPageOnly = true
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                awaitState(controller, "Home main page") { it.activePageId == main }

                suspend fun selectFixture() {
                    controller.selectWorkspacePage(pageId)
                    awaitState(controller, "assistant fixture page") {
                        it.activePageId == pageId && it.folders[folderId] != null && !it.isDragPagePreview
                    }
                    await("The assistant folder must be rendered") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            val current = controller.state.value.folders[folderId]
                            ready = current != null &&
                                (workspace.contentAt(1) as? CellContent.FolderCell)?.folder == current &&
                                workspace.findChildForCell(1)?.isShown == true
                        }
                        ready
                    }
                }

                selectFixture()
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val folder = requireNotNull(controller.state.value.folders[folderId])
                    val tile = requireNotNull(workspace.findChildForCell(1))
                    assertTrue(tile.contentDescription.toString().contains(context.getString(R.string.settings_gesture_action_assistant)))
                    requireNotNull(workspace.onGesture).invoke(GestureId.DOUBLE_TAP)
                    assertEquals(1, monitor.hits)
                    assertTrue(tile.performClick())
                    assertEquals(2, monitor.hits)
                    assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
                    assertEquals(3, monitor.hits)
                    requireNotNull(workspace.onFolderSwipe).invoke(1, folder.copy(title = "stale"), true)
                    assertEquals(3, monitor.hits)
                    assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_open, null))
                    requireNotNull(workspace.onGesture).invoke(GestureId.DOUBLE_TAP)
                    requireNotNull(workspace.onFolderSwipe).invoke(1, folder, true)
                    assertEquals("An open folder blocks underlying actions", 3, monitor.hits)
                    instrumentation.callActivityOnNewIntent(
                        activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    )
                }
                awaitState(controller, "Home returns to the main page") { it.activePageId == main && !it.isDragPagePreview }
                await("The main page must be rendered") {
                    var rendered = false
                    scenario.onActivity { activity ->
                        rendered = (activity.findViewById<WorkspaceView>(R.id.workspace).contentAt(1) as? CellContent.FolderCell)
                            ?.folder?.id != folderId
                    }
                    rendered
                }
                assertEquals("The first scoped Home press only changes page", 3, monitor.hits)
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(
                        activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    )
                }
                assertEquals(4, monitor.hits)
                preferences.homeButtonMainPageOnly = false
                selectFixture()
                scenario.onActivity { activity ->
                    instrumentation.callActivityOnNewIntent(
                        activity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    )
                }
                assertEquals(5, monitor.hits)
                assertEquals(pageId, controller.state.value.activePageId)

                folders.update(requireNotNull(folders.getById(folderId)).copy(swipeToOpen = false))
                awaitState(controller, "assistant folder swipe-to-open disabled") {
                    it.folders[folderId]?.swipeToOpen == false
                }
                selectFixture()
                scenario.onActivity { activity ->
                    val tile = requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                    assertTrue(tile.performAccessibilityAction(R.id.folder_accessibility_swipe_up, null))
                }
                assertEquals(6, monitor.hits)

                scenario.recreate()
                assertEquals(GestureAction.OPEN_ASSISTANT, WorkspacePreferences(context).homeButtonBinding)
                assertEquals(GestureAction.OPEN_ASSISTANT, WorkspacePreferences(context).gestureBinding(GestureId.DOUBLE_TAP))
                val restored = requireNotNull(folders.getById(folderId))
                assertEquals(action, folderActionFromStorage(restored.swipeUpAction))
                assertEquals(action, folderActionFromStorage(restored.swipeDownAction))
                assertEquals(action, folderActionFromStorage(restored.tapAction, FolderAction.FirstItem))
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            instrumentation.removeMonitor(monitor)
            try {
                val edit = stored.edit()
                for (key in keys) {
                    when (val value = saved[key]) {
                        is String -> edit.putString(key, value)
                        is Boolean -> edit.putBoolean(key, value)
                        else -> edit.remove(key)
                    }
                }
                edit.commit()
                controller.selectWorkspacePage(initial.activePageId)
                awaitState(controller, "restoring the original page") { it.activePageId == initial.activePageId }
                db.withTransaction {
                    items.deleteFolderMembers(folderId)
                    folders.deleteById(folderId)
                    pages.deleteIfEmpty(pageId)
                }
                awaitState(controller, "removing the assistant fixture page") { pageId !in it.pageIds }
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    @Test
    fun workspaceFolderJumpActionsDispatchAfterRecreationAndIgnoreDeletedTargets() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val graph = VesnaApplication.graph(instrumentation.targetContext)
        val controller = graph.controller
        val db = graph.database
        val pages = db.workspacePageDao()
        val folders = db.folderDao()
        val items = db.workspaceItemDao()
        val initial = awaitState(controller, "jump folder fixture") {
            it.catalogueReady && it.activePageId in it.pageIds && it.pageIds.isNotEmpty() &&
                it.apps.distinctBy { app -> app.key }.size >= 2
        }
        val apps = initial.apps.distinctBy { it.key }.take(2)
        val (source, destination) = db.withTransaction {
            val rank = pages.getAll().last().rank + 1
            pages.insert(WorkspacePageEntity(rank = rank)) to pages.insert(WorkspacePageEntity(rank = rank + 1))
        }
        var folderId: Long? = null
        var failure: Throwable? = null
        try {
            val target = graph.workspaceRepository.jumpPageChoices().first { it.pageId == destination }
            val action = FolderAction.JumpToPage(target).toFolderActionStorage()
            val fixtureFolder = db.withTransaction {
                val id = folders.insert(FolderEntity(
                    title = "QA jump folder", cellIndex = 1, pageId = source, swipeToOpen = true,
                    swipeUpAction = action, swipeDownAction = action, tapAction = action,
                ))
                apps.forEachIndexed { index, app ->
                    items.insert(WorkspaceItemEntity(
                        packageName = app.key.packageName, className = app.key.className,
                        userSerial = app.key.userSerial, container = Container.WORKSPACE.name,
                        cellIndex = index, folderId = id,
                    ))
                }
                id
            }
            folderId = fixtureFolder
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                suspend fun selectSource(swipeToOpen: Boolean) {
                    controller.selectWorkspacePage(source)
                    awaitState(controller, "jump source folder") {
                        it.activePageId == source && it.folders[fixtureFolder]?.swipeToOpen == swipeToOpen &&
                            !it.isDragPagePreview
                    }
                    await("The jump folder tile must be visible and current") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            val current = controller.state.value.folders[fixtureFolder]
                            ready = current != null &&
                                (workspace.contentAt(1) as? CellContent.FolderCell)?.folder == current &&
                                workspace.findChildForCell(1)?.isShown == true
                        }
                        ready
                    }
                }
                suspend fun reachedDestination() {
                    awaitState(controller, "jump destination") { it.activePageId == destination && !it.isDragPagePreview }
                    assertEquals(destination, db.workspaceStateDao().get()?.activePageId)
                }
                selectSource(true)
                scenario.onActivity { activity ->
                    assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)).performClick())
                }
                reachedDestination()

                selectSource(true)
                scenario.recreate()
                selectSource(true)
                scenario.onActivity { activity ->
                    assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                        .performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
                }
                reachedDestination()

                folders.update(requireNotNull(folders.getById(fixtureFolder)).copy(swipeToOpen = false))
                selectSource(false)
                scenario.onActivity { activity ->
                    assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                        .performAccessibilityAction(R.id.folder_accessibility_swipe_up, null))
                }
                reachedDestination()

                selectSource(false)
                pages.deleteIfEmpty(destination)
                awaitState(controller, "deleted jump destination") { destination !in it.pageIds && it.activePageId == source }
                scenario.onActivity { activity ->
                    assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1))
                        .performAccessibilityAction(R.id.folder_accessibility_swipe_up, null))
                }
                assertNull("A deleted jump target must not change pages", withTimeoutOrNull(500) {
                    controller.state.first { it.activePageId != source }
                })
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                controller.selectWorkspacePage(initial.activePageId)
                awaitState(controller, "restoring the original page") { it.activePageId == initial.activePageId }
                db.withTransaction {
                    folderId?.let {
                        items.deleteFolderMembers(it)
                        folders.deleteById(it)
                    }
                    pages.deleteIfEmpty(source)
                    pages.deleteIfEmpty(destination)
                }
                awaitState(controller, "removing jump fixture pages") { source !in it.pageIds && destination !in it.pageIds }
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    @Test
    fun workspaceFolderDefaultPageActionsNavigateAndRespectGuards() = runBlocking {
        exerciseDefaultPageFolder(dockFolder = false)
    }

    @Test
    fun dockFolderDefaultPageActionsNavigateAndRespectGuards() = runBlocking {
        exerciseDefaultPageFolder(dockFolder = true)
    }

    private suspend fun exerciseDefaultPageFolder(dockFolder: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val db = graph.database
        val pages = db.workspacePageDao()
        val folders = db.folderDao()
        val items = db.workspaceItemDao()
        val initial = awaitState(controller, "default-page folder fixture") {
            it.catalogueReady && it.mainPageId != null && it.mainPageId in it.pageIds &&
                it.apps.distinctBy { app -> app.key }.size >= 2
        }
        val main = requireNotNull(initial.mainPageId)
        val apps = initial.apps.distinctBy { it.key }.take(2)
        val slot = if (dockFolder) {
            val available = (0 until initial.dockPageCount).asSequence().flatMap { page ->
                (0 until initial.dockCapacity).asSequence().map { column ->
                    DockPages.globalSlot(page, column, initial.dockCapacity)
                }
            }.firstOrNull { it !in initial.dock.slots }
            assumeTrue("A free dock slot is required", available != null)
            requireNotNull(available)
        } else 1
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(GestureId.DOUBLE_TAP.preferenceKey, WorkspacePreferences.LAYOUT_LOCKED, "dock_visible")
        val saved = stored.all.filterKeys { it in keys }
        val action = FolderAction.Global(GestureAction.DEFAULT_PAGE).toFolderActionStorage()
        val (pageId, folderId, pinId) = db.withTransaction {
            val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
            val pin = items.insert(WorkspaceItemEntity(
                packageName = apps[0].key.packageName, className = apps[0].key.className,
                userSerial = apps[0].key.userSerial, container = Container.WORKSPACE.name,
                cellIndex = 0, pageId = page,
            ))
            val folder = folders.insert(FolderEntity(
                title = "QA default page folder", cellIndex = slot,
                pageId = if (dockFolder) null else page,
                container = if (dockFolder) Container.DOCK.name else Container.WORKSPACE.name,
                swipeToOpen = true, swipeUpAction = action, swipeDownAction = action, tapAction = action,
            ))
            apps.forEachIndexed { index, app ->
                items.insert(WorkspaceItemEntity(
                    packageName = app.key.packageName, className = app.key.className,
                    userSerial = app.key.userSerial, container = Container.WORKSPACE.name,
                    cellIndex = index, folderId = folder,
                ))
            }
            Triple(page, folder, pin)
        }
        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        var failure: Throwable? = null
        try {
            stored.edit().putBoolean(WorkspacePreferences.LAYOUT_LOCKED, false)
                .putBoolean("dock_visible", true).commit()
            WorkspacePreferences(context).setGestureBinding(GestureId.DOUBLE_TAP, GestureAction.DEFAULT_PAGE)
            serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                awaitState(controller, "Home main page") { it.activePageId == main }
                fun tile(activity: HomeActivity): View? {
                    if (!dockFolder) return activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(1)
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    dock.showPage(DockPages.pageOf(slot))
                    val index = controller.state.value.dock.entries.indexOfFirst {
                        it is DockEntry.Folder && it.folder.id == folderId
                    }
                    return if (index < 0) null else dock.childAtPin(index)
                }
                fun rendered(swipeToOpen: Boolean) {
                    val actionId = if (swipeToOpen) R.id.folder_accessibility_open else R.id.folder_accessibility_swipe_up
                    await("The fixture folder must be visible and expose its action") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val view = tile(activity)
                            ready = view?.isShown == true &&
                                view.contentDescription?.toString()?.contains("QA default page folder") == true &&
                                view.createAccessibilityNodeInfo().actionList.any { it.id == actionId }
                        }
                        ready
                    }
                }
                suspend fun selectFixture(swipeToOpen: Boolean = true) {
                    controller.selectWorkspacePage(pageId)
                    awaitState(controller, "fixture page") {
                        it.activePageId == pageId && it.folders[folderId]?.swipeToOpen == swipeToOpen && !it.isDragPagePreview
                    }
                    rendered(swipeToOpen)
                }
                suspend fun reachedMain() {
                    awaitState(controller, "Default page action") { it.activePageId == main && !it.isDragPagePreview }
                    assertEquals(main, db.workspaceStateDao().get()?.activePageId)
                }
                suspend fun staysOnFixture() {
                    assertNull("A blocked action must not change pages", withTimeoutOrNull(500) {
                        controller.state.first { it.activePageId == main }
                    })
                }

                selectFixture()
                scenario.onActivity { activity ->
                    val view = requireNotNull(tile(activity))
                    assertTrue(view.contentDescription.toString().contains(context.getString(R.string.settings_gesture_action_default_page)))
                    assertTrue(view.performClick())
                }
                reachedMain()

                selectFixture()
                scenario.recreate()
                rendered(swipeToOpen = true)
                scenario.onActivity { activity ->
                    val view = requireNotNull(tile(activity))
                    val parent = if (dockFolder) activity.findViewById<DockView>(R.id.dock)
                        else activity.findViewById<WorkspaceView>(R.id.workspace)
                    val x = (view.left + view.right) / 2f - parent.scrollX
                    val y = (view.top + view.bottom) / 2f - parent.scrollY
                    val distance = 48 * activity.resources.displayMetrics.density
                    val start = SystemClock.uptimeMillis()
                    for ((kind, offset, time) in listOf(
                        Triple(MotionEvent.ACTION_DOWN, 0f, 0L),
                        Triple(MotionEvent.ACTION_MOVE, distance, 30L),
                        Triple(MotionEvent.ACTION_UP, distance, 60L),
                    )) {
                        val event = MotionEvent.obtain(start, start + time, kind, x, y + offset, 0)
                        try { parent.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                }
                reachedMain()

                selectFixture()
                scenario.onActivity { activity ->
                    assertTrue(requireNotNull(tile(activity)).performAccessibilityAction(R.id.folder_accessibility_swipe_down, null))
                }
                reachedMain()

                folders.update(requireNotNull(folders.getById(folderId)).copy(swipeToOpen = false))
                selectFixture(swipeToOpen = false)
                scenario.onActivity { activity ->
                    assertTrue(requireNotNull(tile(activity)).performAccessibilityAction(R.id.folder_accessibility_swipe_up, null))
                }
                reachedMain()

                selectFixture(swipeToOpen = false)
                scenario.onActivity { activity -> assertTrue(requireNotNull(tile(activity)).performClick()) }
                fun dialogVisible(): Boolean {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    return automation.windows.firstOrNull { it.isFocused }?.root?.findVisible {
                        it.text?.toString() == context.getString(R.string.folder_options) ||
                            it.contentDescription?.toString() == context.getString(R.string.folder_options)
                    } != null
                }
                await("The folder dialog should open", ::dialogVisible)
                scenario.onActivity { activity ->
                    val folder = requireNotNull(controller.state.value.folders[folderId])
                    activity.findViewById<WorkspaceView>(R.id.workspace).onGesture?.invoke(GestureId.DOUBLE_TAP)
                    if (dockFolder) activity.findViewById<DockView>(R.id.dock).onFolderSwipe?.invoke(folder, true)
                    else activity.findViewById<WorkspaceView>(R.id.workspace).onFolderSwipe?.invoke(1, folder, true)
                }
                staysOnFixture()
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("The folder dialog should close") { !dialogVisible() }

                if (!dockFolder) {
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val pin = requireNotNull(workspace.findChildForCell(0))
                        val start = SystemClock.uptimeMillis()
                        val down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN,
                            (pin.left + pin.right) / 2f, (pin.top + pin.bottom) / 2f, 0)
                        try { workspace.dispatchTouchEvent(down) } finally { down.recycle() }
                        assertTrue(pin.performLongClick())
                        assertTrue("The fixture drag should be active", workspace.isDragging)
                        workspace.onGesture?.invoke(GestureId.DOUBLE_TAP)
                        workspace.onFolderSwipe?.invoke(1, requireNotNull(controller.state.value.folders[folderId]), true)
                    }
                    try {
                        staysOnFixture()
                    } finally {
                        scenario.onActivity { it.findViewById<WorkspaceView>(R.id.workspace).cancelDrag() }
                    }
                }
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                serviceInfo.flags = previousFlags
                automation.serviceInfo = serviceInfo
                val edit = stored.edit()
                for (key in keys) {
                    when (val value = saved[key]) {
                        is String -> edit.putString(key, value)
                        is Boolean -> edit.putBoolean(key, value)
                        else -> edit.remove(key)
                    }
                }
                edit.commit()
                controller.selectWorkspacePage(initial.activePageId)
                awaitState(controller, "restoring the original page") { it.activePageId == initial.activePageId }
                db.withTransaction {
                    items.deleteFolderMembers(folderId)
                    items.deleteById(pinId)
                    folders.deleteById(folderId)
                    pages.deleteIfEmpty(pageId)
                }
                awaitState(controller, "removing the fixture page") { pageId !in it.pageIds }
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    private fun screenBounds(view: View): Rect {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
    }

    private fun assertFolderMenu(
        context: Context,
        node: (String) -> AccessibilityNodeInfo?,
        artwork: Rect,
        frame: Rect,
        hasPageMove: Boolean,
    ) {
        val labelIds = listOf(R.string.folder_unpin, R.string.folder_action_select_apps, R.string.folder_action_sort, R.string.folder_rename, R.string.folder_edit)
        val english = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) })
        assertEquals(listOf("Remove", "Select apps", "Sort", "Rename folder", "Edit"), labelIds.map { english.getString(it) })
        assertEquals("Item removed", english.getString(R.string.folder_unpinned))
        assertEquals("Undo", english.getString(R.string.folder_unpin_undo))
        val labels = labelIds.map { context.getString(it) }
        await("All five folder actions must be accessible") {
            labels.all { label -> node(label)?.let { it.isEnabled && it.isClickable } == true }
        }
        val bounds = labels.map { label -> Rect().apply { requireNotNull(node(label)).getBoundsInScreen(this) } }
        val minimum = (48 * context.resources.displayMetrics.density + .5f).toInt()
        assertTrue("Folder actions must meet the touch target minimum", bounds.all { it.width() >= minimum && it.height() >= minimum })
        assertTrue("Folder actions must be ordered Remove, Select apps, Sort, Rename folder, Edit",
            bounds.zipWithNext().all { (first, second) -> first.bottom <= second.top })
        assertTrue("Folder menu must stay inside the visible display", bounds.all {
            it.left >= frame.left && it.right <= frame.right && it.top >= frame.top && it.bottom <= frame.bottom
        })
        assertTrue("Folder menu must point at the artwork", artwork.centerX() in bounds.first().left until bounds.first().right)
        assertTrue("Folder menu must be placed above or below the artwork",
            bounds.last().bottom <= artwork.top || bounds.first().top >= artwork.bottom)
        assertNull(node(context.getString(R.string.folder_ungroup)))
        if (!hasPageMove) assertNull(node(context.getString(R.string.menu_move_to_page)))
    }

    private suspend fun awaitState(
        controller: LauncherController,
        stage: String,
        predicate: (LauncherUiState) -> Boolean,
    ): LauncherUiState {
        return withTimeoutOrNull(10_000) { controller.state.first(predicate) } ?: run {
            val state = controller.state.value
            throw AssertionError(
                "Timed out waiting for $stage: pageIds=${state.pageIds}, activeId=${state.activePageId}, " +
                    "mainId=${controller.mainPageId()}, distinctAppLabels=${state.apps.distinctBy { it.accessibilityLabel }.size}",
            )
        }
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }
}
