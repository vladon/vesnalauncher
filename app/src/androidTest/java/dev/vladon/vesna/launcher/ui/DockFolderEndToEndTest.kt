package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockIdentity
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.LauncherController
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import java.text.Collator
import kotlinx.coroutines.delay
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
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class DockFolderEndToEndTest {
    @Test
    fun dockFolderSurvivesActivityRestartSortsAndDissolvesAfterMemberDrag() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sandboxPackage = "dev.vladon.vesna.launcher.integrationqa"
        assumeTrue("This Room-mutating test is restricted to $sandboxPackage", context.packageName == sandboxPackage)
        assertEquals("Unexpected target package", sandboxPackage, context.packageName)
        assumeTrue("This gesture test must run on an Android emulator, not a physical device", Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")

        val graph = VesnaApplication.graph(context)
        val controller = graph.controller
        val db = graph.database
        val items = db.workspaceItemDao()
        val folders = db.folderDao()
        val automation = instrumentation.uiAutomation
        val touch = Touch(automation)
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val overrides: Map<String, Any> = mapOf(
            "workspace_layout_locked" to false,
            "gesture_hint_shown" to true,
            "dock_visible" to true,
            "folder_mode" to "WINDOW",
            "folder_horizontal_paging" to false,
            "folder_show_labels" to true,
            "show_app_names" to true,
        )
        val prefsSnapshot = prefs.all
        val savedPrefs = overrides.keys.associateWith { prefsSnapshot[it] }
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        var preferencesTouched = false
        var serviceTouched = false
        var scenario: ActivityScenario<HomeActivity>? = null
        var touchTrace: TouchTrace? = null
        var launchAttempted = false
        var fixture: Fixture? = null
        var originalPage: Long? = null
        val observedFolderIds = mutableSetOf<Long>()
        var failure: Throwable? = null
        try {
            val seeded = withTimeoutOrNull(15_000) {
                while (!graph.workspaceRepository.isSeeded()) delay(50)
                true
            } ?: false
            assertTrue("The real workspace did not finish its initial seed", seeded)
            val initial = awaitState(controller, "initial catalogue and stable dock") {
                it.catalogueReady && it.pageIds.isNotEmpty() && !it.dockRepairPending
            }
            originalPage = initial.activePageId

            val user = Process.myUserHandle()
            val userManager = requireNotNull(context.getSystemService(UserManager::class.java))
            val serial = userManager.getSerialNumberForUser(user)
            assertTrue("The current profile must have a valid user serial, got $serial", serial >= 0)
            val launcherApps = requireNotNull(context.getSystemService(LauncherApps::class.java))
            val resolvable = launcherApps.getActivityList(null, user).mapTo(hashSetOf()) { it.componentName }
            val collator = Collator.getInstance(context.resources.configuration.locales[0]).apply {
                strength = Collator.SECONDARY
            }
            val candidates = initial.apps.filter {
                it.key.userSerial == serial && it.key.shortcutId == null && it.label.isNotBlank() &&
                    it.accessibilityLabel.isNotBlank() && ComponentName(it.key.packageName, it.key.className) in resolvable
            }.distinctBy { it.key }.sortedWith { a, b -> collator.compare(a.label, b.label) }
            val pair = candidates.firstNotNullOfOrNull { first ->
                candidates.lastOrNull { last ->
                    first.key.packageName != last.key.packageName && first.accessibilityLabel != last.accessibilityLabel &&
                        !labelMatches(first.accessibilityLabel, last.accessibilityLabel) &&
                        !labelMatches(last.accessibilityLabel, first.accessibilityLabel) &&
                        collator.compare(first.label, last.label) < 0
                }?.let { first to it }
            }
            assertNotNull("Need two distinct, resolvable current-profile catalogue apps with different sortable labels", pair)
            val (sourceApp, targetApp) = requireNotNull(pair)

            preferencesTouched = true
            val editor = prefs.edit()
            for ((key, value) in overrides) when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is String -> editor.putString(key, value)
            }
            assertTrue("Could not set the temporary folder and dock preferences", editor.commit())
            serviceTouched = true
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            automation.serviceInfo = serviceInfo

            fixture = db.withTransaction {
                val beforeItems = items.getAll()
                val beforeFolders = folders.getAll()
                val occupied = beforeItems.filter { it.container == Container.DOCK.name && it.folderId == null }
                    .map { it.cellIndex }.toSet() + beforeFolders.filter { it.container == Container.DOCK.name }
                    .map { it.cellIndex }
                val pageAndColumns = (0 until initial.dockPageCount).mapNotNull { page ->
                    val free = (0 until initial.dockCapacity).filter { column ->
                        DockPages.globalSlot(page, column, initial.dockCapacity) !in occupied
                    }
                    if (free.size >= 2) Triple(page, free.first(), free.last()) else null
                }.maxByOrNull { it.third - it.second }
                assertNotNull(
                    "Need two empty slots on one visible-capable dock page; capacity=${initial.dockCapacity}, " +
                        "pages=${initial.dockPageCount}, occupied=${occupied.sorted()}",
                    pageAndColumns,
                )
                val (page, sourceColumn, targetColumn) = requireNotNull(pageAndColumns)
                val sourceSlot = DockPages.globalSlot(page, sourceColumn, initial.dockCapacity)
                val targetSlot = DockPages.globalSlot(page, targetColumn, initial.dockCapacity)
                val baselineIds = beforeItems.filter { it.matches(sourceApp) || it.matches(targetApp) }.map { it.id }.toSet()
                fun row(app: LauncherApp, slot: Int) = WorkspaceItemEntity(
                    packageName = app.key.packageName,
                    className = app.key.className,
                    userSerial = app.key.userSerial,
                    container = Container.DOCK.name,
                    cellIndex = slot,
                )
                val sourceId = items.insert(row(sourceApp, sourceSlot))
                val targetId = items.insert(row(targetApp, targetSlot))
                Fixture(page, sourceColumn, targetColumn, sourceSlot, targetSlot, sourceId, targetId,
                    sourceApp, targetApp, baselineIds, beforeFolders.mapTo(hashSetOf()) { it.id })
            }
            val f = requireNotNull(fixture)
            awaitState(controller, "fixture pins at their original dock slots") {
                it.dock.slots[f.sourceSlot] == DockIdentity.App(f.sourceId) &&
                    it.dock.slots[f.targetSlot] == DockIdentity.App(f.targetId)
            }

            fun launch(): ActivityScenario<HomeActivity> {
                launchAttempted = true
                val launched = ActivityScenario.launch<HomeActivity>(
                    Intent(context, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                scenario = launched
                return launched
            }

            suspend fun awaitMainPage() {
                awaitState(controller, "Home selecting its main workspace page") {
                    it.mainPageId != null && it.activePageId == it.mainPageId
                }
            }

            suspend fun assertRoomMembers(folderId: Long, expected: List<Long>) {
                db.withTransaction {
                    val folder = folders.getById(folderId)
                    assertNotNull("Fixture dock folder $folderId disappeared", folder)
                    assertEquals("Folder moved from the target slot", f.targetSlot, folder!!.cellIndex)
                    assertEquals(Container.DOCK.name, folder.container)
                    assertNull("Dock folder must not have a workspace page", folder.pageId)
                    val members = items.folderMembersInOrder(folderId)
                    assertEquals("Persisted folder member IDs/order", expected, members.map { it.id })
                    assertEquals("Folder must contain exactly the two original pins", 2, members.map { it.id }.toSet().size)
                    assertEquals("Folder ranks must be contiguous", listOf(0, 1), members.map { it.cellIndex })
                    val all = items.getAll()
                    assertTrue("A top-level dock item occupies the original source slot", all.none {
                        it.container == Container.DOCK.name && it.folderId == null && it.cellIndex == f.sourceSlot
                    })
                    assertTrue("A dock folder occupies the original source slot", folders.getAll().none {
                        it.container == Container.DOCK.name && it.cellIndex == f.sourceSlot
                    })
                    val matchingIds = all.filter { it.matches(f.sourceApp) || it.matches(f.targetApp) }
                        .map { it.id }.toSet()
                    assertEquals("Grouping or sorting copied or lost an app pin", f.baselineIds + setOf(f.sourceId, f.targetId), matchingIds)
                }
            }

            suspend fun assertDissolved() {
                db.withTransaction {
                    assertNull("The sparse folder must be dissolved transactionally", folders.getById(f.folderId))
                    val all = items.getAll()
                    val source = all.singleOrNull { it.id == f.sourceId }
                    val target = all.singleOrNull { it.id == f.targetId }
                    assertNotNull("Moved original pin ${f.sourceId} was lost or duplicated", source)
                    assertNotNull("Surviving original pin ${f.targetId} was lost or duplicated", target)
                    for ((row, slot) in listOf(source!! to f.sourceSlot, target!! to f.targetSlot)) {
                        assertEquals(Container.DOCK.name, row.container)
                        assertNull("Dissolved member ${row.id} still belongs to a folder", row.folderId)
                        assertNull("Dock pin ${row.id} unexpectedly has a page", row.pageId)
                        assertEquals("Original pin ${row.id} returned to the wrong dock slot", slot, row.cellIndex)
                    }
                    val matchingIds = all.filter { it.matches(f.sourceApp) || it.matches(f.targetApp) }.map { it.id }.toSet()
                    assertEquals("Dissolution copied or lost an app pin", f.baselineIds + setOf(f.sourceId, f.targetId), matchingIds)
                    assertTrue("A non-fixture dock item occupies a fixture slot", all.none {
                        it.container == Container.DOCK.name && it.folderId == null &&
                            it.cellIndex in setOf(f.sourceSlot, f.targetSlot) && it.id !in setOf(f.sourceId, f.targetId)
                    })
                    assertTrue("A dock folder occupies a fixture slot", folders.getAll().none {
                        it.container == Container.DOCK.name && it.cellIndex in setOf(f.sourceSlot, f.targetSlot)
                    })
                }
            }

            val firstHome = launch()
            awaitMainPage()
            navigateToPage(firstHome, f.page, touch)
            val (sourceTile, targetTile) = awaitStableDockPair(firstHome, f)
            checkTouchTarget(context, "source dock app", sourceTile.bounds)
            checkTouchTarget(context, "target dock app", targetTile.bounds)
            val sourcePoint = dockTouchPoint(firstHome, f.sourceColumn, sourceTile)
            val targetPoint = dockTouchPoint(firstHome, f.targetColumn, targetTile)
            assertTrue("The source dock tile was already dim before the hold", sourceTile.alpha >= .8f)
            val trace = installTouchTrace(firstHome, sourceTile.view as AppIconView)
            touchTrace = trace
            touch.down(sourcePoint.point)
            var lastSource: Tile? = sourceTile
            var sawPressed = false
            val dockDragStarted = touch.holdUntil {
                lastSource = dockTile(firstHome, f.sourceColumn)
                sawPressed = sawPressed || lastSource?.pressed == true
                lastSource?.let { it.view === sourceTile.view && it.alpha < .8f } == true
            }
            var snapshot = traceSnapshot(firstHome, trace)
            if (!dockDragStarted || !snapshot.sourceReceivedDown || snapshot.sourceLost != null || snapshot.terminal != null || snapshot.timeMismatch != null) {
                throw AssertionError(
                    "The source dock hold did not retain a real touch through drag start: " +
                        "dragStarted=$dockDragStarted, pressed=$sawPressed, replaced=${lastSource?.view !== sourceTile.view}, " +
                        "alpha=${lastSource?.alpha}; source=$sourcePoint; target=$targetPoint; " +
                        "windowTouch=$snapshot; windows=${windowSummary(automation)}",
                )
            }
            touch.moveTo(targetPoint.point)
            val beforeDrop = controller.state.value
            assertEquals("Source changed while the pointer was held", DockIdentity.App(f.sourceId), beforeDrop.dock.slots[f.sourceSlot])
            assertEquals("Target changed while the pointer was held", DockIdentity.App(f.targetId), beforeDrop.dock.slots[f.targetSlot])
            verifyDockHit(firstHome, f.targetColumn, targetPoint.point)
            snapshot = traceSnapshot(firstHome, trace)
            assertTrue("The source gesture ended before the drop: $snapshot", snapshot.terminal == null && snapshot.timeMismatch == null)
            touch.up()
            snapshot = traceSnapshot(firstHome, trace)
            assertTrue("The held source gesture did not finish with the same pointer on UP: $snapshot", snapshot.terminalAction == MotionEvent.ACTION_UP && snapshot.timeMismatch == null)
            firstHome.onActivity { trace.close() }
            touchTrace = null

            val grouped = awaitState(controller, "folder appearing at the target slot") {
                it.dock.slots[f.targetSlot] is DockIdentity.Folder
            }
            val folderId = (grouped.dock.slots[f.targetSlot] as DockIdentity.Folder).id
            assertFalse("Drop reused a pre-existing folder rather than creating the fixture folder", folderId in f.foldersBefore)
            observedFolderIds += folderId
            f.folderId = folderId
            assertNull("The original source dock slot must remain empty", grouped.dock.slots[f.sourceSlot])
            awaitState(controller, "both original pins in target-first folder order") {
                it.folderContents[folderId]?.map { pin -> pin.id } == listOf(f.targetId, f.sourceId)
            }
            assertRoomMembers(folderId, listOf(f.targetId, f.sourceId))
            assertGap(firstHome, f, context)
            val folderTile = awaitFolderTile(firstHome, f, context)
            touch.tap(dockTouchPoint(firstHome, f.targetColumn, folderTile).point)
            val initialLabels = listOf(f.targetApp.accessibilityLabel, f.sourceApp.accessibilityLabel)
            awaitGridOrder(automation, initialLabels, layoutDirection(firstHome), context)
            val openedWindowId = requireNotNull(folderWindow(automation)) { "The opened folder has no accessibility window" }.first

            val optionsLabel = context.getString(R.string.folder_options)
            val options = awaitNode(automation, "folder options button", includeWindowId = openedWindowId) {
                it.isEnabled && it.isClickable && it.contentDescription?.toString() == optionsLabel
            }
            checkTouchTarget(context, "folder options button", bounds(options))
            assertTrue("Folder options accessibility action was rejected", options.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val sortLabel = context.getString(R.string.folder_action_sort)
            val sort = awaitNode(automation, "folder Sort action", excludeWindowId = openedWindowId, stableForMillis = ViewConfiguration.getLongPressTimeout().toLong() + 250L) {
                it.isEnabled && it.isClickable && it.text?.toString() == sortLabel
            }
            checkTouchTarget(context, "folder Sort action", bounds(sort))
            assertTrue("Folder Sort accessibility action was rejected", sort.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val sortedIds = listOf(f.sourceId, f.targetId)
            val sortedLabels = listOf(f.sourceApp.accessibilityLabel, f.targetApp.accessibilityLabel)
            awaitState(controller, "sorted folder member order") { it.folderContents[folderId]?.map { pin -> pin.id } == sortedIds }
            assertRoomMembers(folderId, sortedIds)
            awaitGridOrder(automation, sortedLabels, layoutDirection(firstHome), context)
            firstHome.recreate()
            awaitState(controller, "the same sorted folder after activity recreation") {
                it.dock.slots[f.targetSlot] == DockIdentity.Folder(folderId) &&
                    it.dock.slots[f.sourceSlot] == null && it.folderContents[folderId]?.map { pin -> pin.id } == sortedIds
            }
            assertRoomMembers(folderId, sortedIds)
            awaitGridOrder(automation, sortedLabels, layoutDirection(firstHome), context)

            firstHome.close()
            scenario = null
            val secondHome = launch()
            awaitMainPage()
            navigateToPage(secondHome, f.page, touch)
            awaitState(controller, "the same sorted folder after activity restart") {
                it.dock.slots[f.targetSlot] == DockIdentity.Folder(folderId) &&
                    it.dock.slots[f.sourceSlot] == null && it.folderContents[folderId]?.map { pin -> pin.id } == sortedIds
            }
            assertRoomMembers(folderId, sortedIds)
            assertGap(secondHome, f, context)
            val reopenedTile = awaitFolderTile(secondHome, f, context)
            touch.tap(dockTouchPoint(secondHome, f.targetColumn, reopenedTile).point)
            awaitGridOrder(automation, sortedLabels, layoutDirection(secondHome), context)
            val folderWindowId = requireNotNull(folderWindow(automation)) { "The reopened folder has no accessibility window" }.first
            await("The reopened folder window did not gain focus") {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.windows.any { it.id == folderWindowId && it.isFocused }
            }
            val (currentWindowId, panel) = requireNotNull(folderWindow(automation)) { "The reopened folder window has no screen bounds" }
            assertEquals("The reopened folder window changed after gaining focus", folderWindowId, currentWindowId)
            val memberBounds = awaitStableMember(automation, folderWindowId, f.sourceApp.accessibilityLabel)
            checkTouchTarget(context, "folder member to move", memberBounds)
            val gap = assertGap(secondHome, f, context)
            val waypoint = outsidePanel(secondHome, panel, center(gap.bounds))
            val dragField = HomeActivity::class.java.getDeclaredField("folderMemberDrag").apply { isAccessible = true }
            fun draggedMemberId(): Long? {
                var id: Long? = null
                secondHome.onActivity { activity ->
                    val session = dragField.get(activity)
                    if (session != null) {
                        val pinId = session.javaClass.getDeclaredField("pinId").apply { isAccessible = true }
                        id = pinId.getLong(session)
                    }
                }
                return id
            }
            val dialogField = HomeActivity::class.java.getDeclaredField("folderDialog").apply { isAccessible = true }
            var originalMember: AppIconView? = null
            var memberTrace: TouchTrace? = null
            fun diagnostics(install: Boolean): String {
                var result = "unavailable"
                secondHome.onActivity { activity ->
                    fun activityField(name: String): Any? = HomeActivity::class.java.getDeclaredField(name).let {
                        it.isAccessible = true
                        it.get(activity)
                    }
                    val dialog = dialogField.get(activity) as? FolderDialog
                    val window = dialog?.memberWindow
                    val decor = window?.decorView
                    val grid = decor?.findViewById<FolderGridView>(R.id.folder_list)
                    val tile = grid?.let { parent ->
                        (0 until parent.childCount).map { parent.getChildAt(it) }
                            .firstOrNull { it is AppIconView && parent.getChildViewHolder(it).itemId == f.sourceId } as? AppIconView
                    }
                    if (install) {
                        originalMember = tile
                        if (window != null && window.callback != null && tile != null) {
                            memberTrace = TouchTrace(window, tile)
                            touchTrace = memberTrace
                        }
                    }
                    fun geometry(view: View?): String {
                        if (view == null) return "null"
                        val location = IntArray(2)
                        view.getLocationOnScreen(location)
                        val visible = Rect()
                        val shown = view.getGlobalVisibleRect(visible)
                        return "screen=${Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)}, visible=$shown:$visible, shown=${view.isShown}, laidOut=${view.isLaidOut}, layoutRequested=${view.isLayoutRequested}, attached=${view.isAttachedToWindow}, focus=${view.hasFocus()}, windowFocus=${view.hasWindowFocus()}"
                    }
                    val holder = if (tile != null) grid?.getChildViewHolder(tile) else null
                    val icon = tile?.findViewById<View>(R.id.app_icon)
                    val label = tile?.findViewById<View>(R.id.app_label)
                    val rendered = grid?.let { parent -> (0 until minOf(parent.childCount, 20)).map {
                        val h = parent.getChildViewHolder(parent.getChildAt(it)); "${h.itemId}@${h.bindingAdapterPosition}"
                    } }
                    val manager = grid?.layoutManager as? FolderPageLayoutManager
                    val renderedState = activityField("renderedState") as LauncherUiState
                    val profile = if (install) "unchecked" else {
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        "eligibleProfileSerials=${drawer.eligibleProfileSerials.take(20)}, isProfileCurrent=${drawer.isProfileCurrent(f.sourceApp.key.userSerial)}"
                    }
                    result = "dialog=$dialog, windowAttributes=x=${window?.attributes?.x}, y=${window?.attributes?.y}, gravity=${window?.attributes?.gravity}, decor=${geometry(decor)}, grid=${geometry(grid)}, " +
                        "viewportColumns=${manager?.viewportColumns}, preferredRowHeight=${manager?.preferredRowHeight}, pageItems=${manager?.pageItems}, currentPageStart=${manager?.currentPageStart()}, " +
                        "computingLayout=${grid?.isComputingLayout}, pending=${grid?.hasPendingAdapterUpdates()}, scroll=${grid?.scrollState}, rendered=$rendered, " +
                        "tile=${geometry(tile)}, id=${holder?.itemId}, position=${holder?.bindingAdapterPosition}, clickable=${tile?.isClickable}, longClickable=${tile?.isLongClickable}, pressed=${tile?.isPressed}, " +
                        "icon=${geometry(icon)}, iconTranslationY=${icon?.translationY}, label=${geometry(label)}, labelTranslationY=${label?.translationY}, " +
                        "originalReplaced=${originalMember != null && originalMember !== tile}, originalAttached=${originalMember?.isAttachedToWindow}, " +
                        "layoutLocked=${activityField("layoutLocked")}, dragSource=${activityField("dragSource") != null}, edgePageDrag=${activityField("edgePageDrag") != null}, " +
                        "renderedMemberIds=${renderedState.folderContents[folderId]?.take(20)?.map { it.id }}, renderedFolderPageId=${renderedState.folders[folderId]?.pageId}, activePageId=${renderedState.activePageId}, layoutRestoreRevision=${renderedState.layoutRestoreRevision}, workspacePageGestureState=${controller.workspacePageGestureState.value}, " +
                        "profile=$profile"
                }
                return result
            }
            val beforeMemberHold = diagnostics(true)
            // A folder member's armed hold has no visual change until it moves.
            assertNull("A folder member drag was already armed", draggedMemberId())
            val memberPoint = center(memberBounds)
            touch.down(memberPoint)
            if (!touch.holdUntil { draggedMemberId() == f.sourceId }) {
                val after = diagnostics(false)
                val traceState = memberTrace?.let { traceSnapshot(secondHome, it) }
                throw AssertionError("The held folder member ${f.sourceApp.accessibilityLabel} did not enter the drag state; " +
                    "memberBounds=$memberBounds, point=$memberPoint, before=$beforeMemberHold, after=$after, " +
                    "draggedMemberId=${draggedMemberId()}, trace=$traceState, windows=${windowSummary(automation).take(20)}")
            }
            memberTrace?.let { trace -> secondHome.onActivity { trace.close() } }
            touchTrace = null
            touch.moveTo(waypoint)
            await("The folder member window did not become transparent during the drag") {
                var transparent = false
                secondHome.onActivity { activity ->
                    transparent = (dialogField.get(activity) as? FolderDialog)?.memberWindow?.decorView?.alpha == 0f
                }
                transparent
            }
            touch.moveTo(center(gap.bounds))
            assertEquals("Destination stopped being the original empty dock slot during the member drag", null,
                controller.state.value.dock.slots[f.sourceSlot])
            touch.up()
            await("The folder dialog did not close after the member drop") {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.windows.none { it.id == folderWindowId }
            }
            awaitState(controller, "folder dissolution and both original dock pins") {
                folderId !in it.folders && it.dock.slots[f.sourceSlot] == DockIdentity.App(f.sourceId) &&
                    it.dock.slots[f.targetSlot] == DockIdentity.App(f.targetId)
            }
            assertDissolved()
            awaitTile(secondHome, f.sourceColumn, "moved source dock app") {
                it.appIcon && labelMatches(it.description, f.sourceApp.accessibilityLabel)
            }
            awaitTile(secondHome, f.targetColumn, "surviving target dock app") {
                it.appIcon && labelMatches(it.description, f.targetApp.accessibilityLabel)
            }

            secondHome.close()
            scenario = null
            val thirdHome = launch()
            awaitMainPage()
            navigateToPage(thirdHome, f.page, touch)
            awaitState(controller, "dissolved pins after activity restart") {
                folderId !in it.folders && it.dock.slots[f.sourceSlot] == DockIdentity.App(f.sourceId) &&
                    it.dock.slots[f.targetSlot] == DockIdentity.App(f.targetId)
            }
            assertDissolved()
            awaitTile(thirdHome, f.sourceColumn, "restarted source dock app") {
                it.appIcon && labelMatches(it.description, f.sourceApp.accessibilityLabel)
            }
            awaitTile(thirdHome, f.targetColumn, "restarted survivor dock app") {
                it.appIcon && labelMatches(it.description, f.targetApp.accessibilityLabel)
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            var cleanupFailure: Throwable? = null
            suspend fun cleanup(block: suspend () -> Unit) {
                try { block() } catch (error: Throwable) {
                    if (cleanupFailure == null) cleanupFailure = error else cleanupFailure!!.addSuppressed(error)
                }
            }
            cleanup { touch.cancel() }
            cleanup { touchTrace?.let { trace -> scenario?.onActivity { trace.close() } } }
            cleanup { scenario?.close() }
            cleanup {
                fixture?.let { f ->
                    val foreignMembers = db.withTransaction {
                        val all = items.getAll()
                        val ownedIds = setOf(f.sourceId, f.targetId)
                        val newFolders = (observedFolderIds + all.filter { it.id in ownedIds }.mapNotNull { it.folderId })
                            .filter { it !in f.foldersBefore }.toSet()
                        val foreign = all.filter { it.folderId?.let { id -> id in newFolders } == true && it.id !in ownedIds }
                        items.deleteById(f.sourceId)
                        items.deleteById(f.targetId)
                        for (id in newFolders) if (foreign.none { it.folderId == id }) folders.deleteById(id)
                        foreign.map { it.id }
                    }
                    check(foreignMembers.isEmpty()) {
                        "Kept a new folder because it contains non-fixture member IDs $foreignMembers"
                    }
                }
            }
            cleanup {
                if (preferencesTouched) {
                    val restore = prefs.edit()
                    for ((key, value) in savedPrefs) when (value) {
                        null -> restore.remove(key)
                        is Boolean -> restore.putBoolean(key, value)
                        is String -> restore.putString(key, value)
                        is Int -> restore.putInt(key, value)
                        is Long -> restore.putLong(key, value)
                        is Float -> restore.putFloat(key, value)
                        is Set<*> -> {
                            require(value.all { it is String }) { "Unexpected non-string preference set for $key" }
                            restore.putStringSet(key, value.map { it as String }.toSet())
                        }
                        else -> error("Unexpected saved preference type for $key: ${value.javaClass.name}")
                    }
                    check(restore.commit()) { "Could not restore the original preferences" }
                }
            }
            cleanup {
                if (launchAttempted) {
                    originalPage?.let { page ->
                        controller.selectWorkspacePage(page)
                        awaitState(controller, "restoring the original workspace page") { it.activePageId == page }
                    }
                }
            }
            cleanup {
                if (serviceTouched) {
                    serviceInfo.flags = originalFlags
                    automation.serviceInfo = serviceInfo
                }
            }
            cleanupFailure?.let { if (failure != null) failure!!.addSuppressed(it) else throw it }
        }
    }

    private data class Fixture(
        val page: Int,
        val sourceColumn: Int,
        val targetColumn: Int,
        val sourceSlot: Int,
        val targetSlot: Int,
        val sourceId: Long,
        val targetId: Long,
        val sourceApp: LauncherApp,
        val targetApp: LauncherApp,
        val baselineIds: Set<Long>,
        val foldersBefore: Set<Long>,
        var folderId: Long = -1,
    )

    private fun WorkspaceItemEntity.matches(app: LauncherApp): Boolean =
        packageName == app.key.packageName && className == app.key.className &&
            userSerial == app.key.userSerial && shortcutId == null

    private data class Tile(val bounds: Rect, val description: String?, val appIcon: Boolean, val clickable: Boolean, val alpha: Float, val view: View, val pressed: Boolean)

    private fun dockTile(dock: DockView, column: Int): Tile? {
        val child = dock.getChildAt(column)
        if (dock.isShown && child != null && child.isShown && child.isLaidOut &&
            abs(child.translationX) < .5f && abs(child.translationY) < .5f
        ) {
            val location = IntArray(2)
            child.getLocationOnScreen(location)
            val rect = Rect(location[0], location[1], location[0] + child.width, location[1] + child.height)
            val visible = Rect()
            if (child.getGlobalVisibleRect(visible) && visible.width() >= child.width && visible.height() >= child.height) {
                val node = child.createAccessibilityNodeInfo()
                try {
                    return Tile(rect, node.contentDescription?.toString(), child is AppIconView, node.isClickable, child.alpha, child, child.isPressed)
                } finally { node.recycle() }
            }
        }
        return null
    }

    private fun dockTile(scenario: ActivityScenario<HomeActivity>, column: Int): Tile? {
        var result: Tile? = null
        scenario.onActivity { activity -> result = dockTile(activity.findViewById<DockView>(R.id.dock), column) }
        return result
    }

    private fun awaitStableDockPair(scenario: ActivityScenario<HomeActivity>, f: Fixture): Pair<Tile, Tile> {
        var previousSource: Tile? = null
        var previousTarget: Tile? = null
        var stableSince = 0L
        var result: Pair<Tile, Tile>? = null
        await("Fixture dock tiles did not remain stable") {
            var source: Tile? = null
            var target: Tile? = null
            var validWindow = false
            scenario.onActivity { activity ->
                val dock = activity.findViewById<DockView>(R.id.dock)
                source = dockTile(dock, f.sourceColumn)
                target = dockTile(dock, f.targetColumn)
                validWindow = activity.window.decorView.hasWindowFocus() && dock.currentPage == f.page
            }
            val s = source
            val t = target
            if (!validWindow || s == null || t == null || !s.appIcon || !s.clickable ||
                !labelMatches(s.description, f.sourceApp.accessibilityLabel) || !t.appIcon || !t.clickable ||
                !labelMatches(t.description, f.targetApp.accessibilityLabel)
            ) {
                previousSource = null
                previousTarget = null
                stableSince = 0L
                result = null
                false
            } else {
                val now = SystemClock.uptimeMillis()
                if (previousSource?.view !== s.view || previousTarget?.view !== t.view ||
                    previousSource?.bounds != s.bounds || previousTarget?.bounds != t.bounds
                ) stableSince = now
                previousSource = s
                previousTarget = t
                result = s to t
                now - stableSince >= ViewConfiguration.getLongPressTimeout().toLong() + 250L
            }
        }
        return requireNotNull(result)
    }

    private fun awaitTile(scenario: ActivityScenario<HomeActivity>, column: Int, name: String, predicate: (Tile) -> Boolean): Tile {
        var found: Tile? = null
        await("The laid-out $name was not visible in dock column $column") {
            found = dockTile(scenario, column)
            found?.let(predicate) == true
        }
        return requireNotNull(found)
    }

    private fun awaitFolderTile(scenario: ActivityScenario<HomeActivity>, f: Fixture, context: Context): Tile {
        val label = context.getString(R.string.folder_open_hint, 2)
        return awaitTile(scenario, f.targetColumn, "fixture folder") {
            it.appIcon && it.clickable && labelMatches(it.description, label)
        }.also { checkTouchTarget(context, "dock folder", it.bounds) }
    }

    private fun assertGap(scenario: ActivityScenario<HomeActivity>, f: Fixture, context: Context): Tile =
        awaitTile(scenario, f.sourceColumn, "empty source slot") { !it.appIcon && !it.clickable }
            .also { checkTouchTarget(context, "empty source dock slot", it.bounds) }

    private data class DockPoint(val point: Point, val route: String)

    private fun childPoint(parent: ViewGroup, child: View, point: FloatArray): FloatArray? {
        val local = floatArrayOf(point[0] + parent.scrollX - child.left, point[1] + parent.scrollY - child.top)
        if (!child.matrix.isIdentity) {
            val inverse = Matrix()
            if (!child.matrix.invert(inverse)) return null
            inverse.mapPoints(local)
        }
        return local.takeIf { it[0] >= 0 && it[0] < child.width && it[1] >= 0 && it[1] < child.height }
    }

    private fun dockTouchPoint(scenario: ActivityScenario<HomeActivity>, column: Int, tile: Tile): DockPoint {
        var result: DockPoint? = null
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            val dock = activity.findViewById<DockView>(R.id.dock)
            check(dock.getChildAt(column) === tile.view) { "Dock column $column changed before touch" }
            check(decor.hasWindowFocus()) { "Home lost window focus before dock touch" }
            val path = mutableListOf<View>()
            var view: View? = tile.view
            while (view != null) {
                path += view
                if (view === decor) break
                view = view.parent as? View
            }
            check(path.lastOrNull() === decor) { "Dock column $column is not under the activity window" }
            path.reverse()

            val frame = Rect()
            decor.getWindowVisibleDisplayFrame(frame)
            val rootLocation = IntArray(2)
            decor.getLocationOnScreen(rootLocation)
            val candidates = mutableListOf<Point>()
            tile.view.findViewById<View>(R.id.app_icon)?.let { artwork ->
                val location = IntArray(2)
                artwork.getLocationOnScreen(location)
                if (artwork.isShown && artwork.width > 0 && artwork.height > 0) {
                    candidates += Point(location[0] + artwork.width / 2, location[1] + artwork.height / 2)
                }
            }
            for (y in listOf(2, 1, 3)) for (x in listOf(2, 1, 3)) {
                candidates += Point(tile.bounds.left + tile.bounds.width() * x / 4, tile.bounds.top + tile.bounds.height() * y / 4)
            }

            var bestScore = Int.MAX_VALUE
            for (point in candidates.distinct()) {
                if (!frame.contains(point.x, point.y)) continue
                var local = floatArrayOf((point.x - rootLocation[0]).toFloat(), (point.y - rootLocation[1]).toFloat())
                if (local[0] < 0 || local[0] >= decor.width || local[1] < 0 || local[1] >= decor.height) continue
                val overlaps = mutableListOf<String>()
                var score = 0
                var hitColumn: Int? = null
                var valid = true
                for (index in 1 until path.size) {
                    val parent = path[index - 1] as? ViewGroup
                    val child = path[index]
                    if (parent == null || !child.isShown) { valid = false; break }
                    val childIndex = parent.indexOfChild(child)
                    if (childIndex < 0) { valid = false; break }
                    for (siblingIndex in 0 until parent.childCount) {
                        val sibling = parent.getChildAt(siblingIndex)
                        if (sibling === child || !sibling.isShown ||
                            (sibling.z < child.z || sibling.z == child.z && siblingIndex < childIndex)
                        ) continue
                        if (childPoint(parent, sibling, local) != null) {
                            val clickable = sibling.isClickable || sibling.isLongClickable || sibling.isContextClickable
                            score += if (clickable) 100 else 1
                            overlaps += "${sibling.javaClass.simpleName}(id=${sibling.id}, clickable=$clickable, z=${sibling.z})"
                        }
                    }
                    val next = childPoint(parent, child, local)
                    if (next == null) { valid = false; break }
                    local = next
                    if (child === dock) hitColumn = dock.slotAtLocal(local[0], local[1])
                }
                if (!valid || hitColumn != column || score >= bestScore) continue
                bestScore = score
                result = DockPoint(point, "path=${path.joinToString(" > ") { it.javaClass.simpleName }}; overlappingHigherSiblings=$overlaps; frame=$frame")
            }
            check(result != null) {
                "No point in dock column $column reaches every window ancestor: tile=${tile.bounds}, frame=$frame, path=$path"
            }
        }
        return requireNotNull(result)
    }

    private fun verifyDockHit(scenario: ActivityScenario<HomeActivity>, column: Int, point: Point) {
        var hit: Int? = null
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            val dock = activity.findViewById<DockView>(R.id.dock)
            val path = mutableListOf<View>()
            var view: View? = dock
            while (view != null) {
                path += view
                if (view === decor) break
                view = view.parent as? View
            }
            if (path.lastOrNull() !== decor) return@onActivity
            path.reverse()
            val location = IntArray(2)
            decor.getLocationOnScreen(location)
            var local: FloatArray? = floatArrayOf((point.x - location[0]).toFloat(), (point.y - location[1]).toFloat())
            for (index in 1 until path.size) {
                val parent = path[index - 1] as? ViewGroup ?: return@onActivity
                local = childPoint(parent, path[index], local ?: return@onActivity)
            }
            local?.let { hit = dock.slotAtLocal(it[0], it[1]) }
        }
        assertEquals("Drop point $point does not hit its own dock column", column, hit)
    }

    private data class TouchSnapshot(
        val down: String?,
        val sourceReceivedDown: Boolean,
        val otherTouchViews: List<String>,
        val moves: Int,
        val lastMove: String?,
        val sourceLost: String?,
        val terminal: String?,
        val terminalAction: Int?,
        val timeMismatch: String?,
    )

    private class TouchTrace(private val window: Window, private val source: AppIconView) {
        private val original = requireNotNull(window.callback)
        private val pointerDown = AppIconView::class.java.getDeclaredField("pointerDown").apply { isAccessible = true }
        private var down: String? = null
        private var downTime: Long? = null
        private var sourceReceivedDown = false
        private var otherTouchViews: List<String> = emptyList()
        private var moves = 0
        private var lastMove: String? = null
        private var sourceLost: String? = null
        private var terminal: String? = null
        private var terminalAction: Int? = null
        private var timeMismatch: String? = null
        private val callback = object : Window.Callback by original {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                val action = event.actionMasked
                val description = "${MotionEvent.actionToString(action)}(x=${event.x}, y=${event.y}, " +
                    "raw=${event.rawX},${event.rawY}, down=${event.downTime}, time=${event.eventTime}, " +
                    "device=${event.deviceId}, source=${event.source}, tool=${event.getToolType(0)}, flags=${event.flags})"
                val handled = original.dispatchTouchEvent(event)
                when (action) {
                    MotionEvent.ACTION_DOWN -> {
                        if (down != null) timeMismatch = "Unexpected second DOWN: $description; first=$down"
                        down = "$description handled=$handled"
                        downTime = event.downTime
                        sourceReceivedDown = pointerDown.getBoolean(source)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        moves++
                        lastMove = "$description handled=$handled"
                        if (sourceReceivedDown && !pointerDown.getBoolean(source) && source.alpha >= .8f && sourceLost == null) {
                            sourceLost = lastMove
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (terminal != null) timeMismatch = "Unexpected second terminal event: $description; first=$terminal"
                        terminal = "$description handled=$handled"
                        terminalAction = action
                    }
                }
                if (!sourceReceivedDown && otherTouchViews.isEmpty()) {
                    val active = mutableListOf<String>()
                    fun collect(view: View) {
                        if (!view.isShown) return
                        val armed = view is AppIconView && pointerDown.getBoolean(view)
                        if (view.isPressed || armed) {
                            active += "${view.javaClass.simpleName}(id=${view.id}, description=${view.contentDescription}, pressed=${view.isPressed}, pointerDown=$armed)"
                        }
                        if (view is ViewGroup) for (index in 0 until view.childCount) collect(view.getChildAt(index))
                    }
                    collect(window.decorView)
                    otherTouchViews = active
                }
                if (event.pointerCount != 1 || event.getPointerId(0) != 0) {
                    timeMismatch = "Unexpected pointer stream: $description count=${event.pointerCount}"
                }
                if (action != MotionEvent.ACTION_DOWN && downTime != null && downTime != event.downTime) {
                    timeMismatch = "$description expectedDown=$downTime"
                }
                return handled
            }
        }

        init { window.callback = callback }

        fun snapshot() = TouchSnapshot(down, sourceReceivedDown, otherTouchViews, moves, lastMove, sourceLost, terminal, terminalAction, timeMismatch)

        fun close() {
            if (window.callback === callback) window.callback = original
        }
    }

    private fun installTouchTrace(scenario: ActivityScenario<HomeActivity>, source: AppIconView): TouchTrace {
        var trace: TouchTrace? = null
        scenario.onActivity { trace = TouchTrace(it.window, source) }
        return requireNotNull(trace)
    }

    private fun traceSnapshot(scenario: ActivityScenario<HomeActivity>, trace: TouchTrace): TouchSnapshot {
        var snapshot: TouchSnapshot? = null
        scenario.onActivity { snapshot = trace.snapshot() }
        return requireNotNull(snapshot)
    }

    private fun windowSummary(automation: UiAutomation): List<String> = automation.windows.map { window ->
        val bounds = Rect()
        window.getBoundsInScreen(bounds)
        "id=${window.id}, layer=${window.layer}, focused=${window.isFocused}, active=${window.isActive}, bounds=$bounds, package=${window.root?.packageName}"
    }

    private fun navigateToPage(scenario: ActivityScenario<HomeActivity>, page: Int, touch: Touch) {
        await("Activity window or dock is not ready for page navigation") {
            var ready = false
            scenario.onActivity { activity ->
                val dock = activity.findViewById<DockView>(R.id.dock)
                ready = activity.window.decorView.hasWindowFocus() && dock.isShown && dock.isLaidOut &&
                    dock.width > 0 && dock.height > 0
            }
            ready
        }
        while (true) {
            var current = -1
            var rail = false
            var rtl = false
            val rect = Rect()
            scenario.onActivity { activity ->
                val dock = activity.findViewById<DockView>(R.id.dock)
                current = dock.currentPage
                rail = dock.landscapeRail
                rtl = dock.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val location = IntArray(2)
                dock.getLocationOnScreen(location)
                rect.set(location[0], location[1], location[0] + dock.width, location[1] + dock.height)
            }
            if (current == page) return
            assertTrue("Dock is not laid out for page navigation: $rect", rect.width() > 0 && rect.height() > 0)
            val forward = page > current
            val start: Point
            val end: Point
            if (rail) {
                start = Point(rect.centerX(), rect.top + (if (forward) rect.height() / 4 else rect.height() * 3 / 4))
                end = Point(rect.centerX(), rect.top + (if (forward) rect.height() * 3 / 4 else rect.height() / 4))
            } else {
                val rightToLeft = forward != rtl
                start = Point(rect.left + (if (rightToLeft) rect.width() * 3 / 4 else rect.width() / 4), rect.centerY())
                end = Point(rect.left + (if (rightToLeft) rect.width() / 4 else rect.width() * 3 / 4), rect.centerY())
            }
            touch.down(start)
            try {
                touch.moveTo(end)
                touch.up()
            } finally { touch.cancel() }
            val expected = current + if (forward) 1 else -1
            await("Dock swipe did not change page $current to $expected") {
                var actual = -1
                scenario.onActivity { actual = it.findViewById<DockView>(R.id.dock).currentPage }
                actual == expected
            }
        }
    }

    private fun layoutDirection(scenario: ActivityScenario<HomeActivity>): Int {
        var direction = View.LAYOUT_DIRECTION_LTR
        scenario.onActivity { direction = it.findViewById<DockView>(R.id.dock).layoutDirection }
        return direction
    }

    private fun outsidePanel(scenario: ActivityScenario<HomeActivity>, panel: Rect, destination: Point): Point {
        if (!panel.contains(destination.x, destination.y)) return destination
        val frame = Rect()
        var margin = 0
        scenario.onActivity { activity ->
            activity.window.decorView.getWindowVisibleDisplayFrame(frame)
            margin = (24 * activity.resources.displayMetrics.density + .5f).toInt()
        }
        val candidates = listOf(
            Point(panel.left - margin, destination.y), Point(panel.right + margin, destination.y),
            Point(destination.x, panel.top - margin), Point(destination.x, panel.bottom + margin),
        )
        return candidates.firstOrNull {
            frame.contains(it.x, it.y) && !panel.contains(it.x, it.y) &&
                it.x >= frame.left + margin && it.x < frame.right - margin &&
                it.y >= frame.top + margin && it.y < frame.bottom - margin
        } ?: throw AssertionError("Cannot move the member outside folder window $panel within visible frame $frame")
    }

    private class Touch(private val automation: UiAutomation) {
        private var downTime = 0L
        private var point = Point()
        private var held = false
        private val pointer = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        private val coords = arrayOf(MotionEvent.PointerCoords())

        private fun inject(action: Int) {
            coords[0].apply {
                x = point.x.toFloat()
                y = point.y.toFloat()
                pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 1f
                size = 1f
            }
            val event = MotionEvent.obtain(
                downTime, SystemClock.uptimeMillis(), action, 1, pointer, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            try { assertTrue("Touch injection failed for action $action at $point", automation.injectInputEvent(event, true)) }
            finally { event.recycle() }
        }

        fun down(at: Point) {
            check(!held) { "A pointer is already held" }
            point = Point(at)
            downTime = SystemClock.uptimeMillis()
            held = true
            inject(MotionEvent.ACTION_DOWN)
        }

        fun holdUntil(condition: () -> Boolean): Boolean {
            check(held) { "Cannot hold without a pointer down" }
            val deadline = SystemClock.uptimeMillis() + ViewConfiguration.getLongPressTimeout().toLong() + 4_000L
            while (SystemClock.uptimeMillis() < deadline) {
                if (condition()) return true
                SystemClock.sleep(25)
                inject(MotionEvent.ACTION_MOVE)
            }
            return condition()
        }

        fun moveTo(to: Point) {
            check(held) { "Cannot move without a pointer down" }
            if (point == to) return
            val from = Point(point)
            for (step in 1..12) {
                point = Point(from.x + (to.x - from.x) * step / 12, from.y + (to.y - from.y) * step / 12)
                SystemClock.sleep(16)
                inject(MotionEvent.ACTION_MOVE)
            }
        }

        fun up() {
            check(held) { "Cannot release without a pointer down" }
            inject(MotionEvent.ACTION_UP)
            held = false
        }

        fun tap(at: Point) {
            down(at)
            try { up() } finally { cancel() }
        }

        fun cancel() {
            if (!held) return
            try { inject(MotionEvent.ACTION_CANCEL) } finally { held = false }
        }
    }

    private fun awaitStableMember(automation: UiAutomation, windowId: Int, label: String): Rect {
        var previousNode: AccessibilityNodeInfo? = null
        var previousBounds: Rect? = null
        var stableSince = 0L
        var result: Rect? = null
        await("Folder member $label did not remain stable in the focused window") {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val targetPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
            val window = automation.windows.firstOrNull { it.id == windowId && it.isFocused }
            val root = window?.root?.takeIf { it.packageName?.toString() == targetPackage }
            val grid = root?.findVisible { it.viewIdResourceName?.endsWith(":id/folder_list") == true }
            val node = grid?.findVisible {
                it.isEnabled && it.isClickable && labelMatches(it.contentDescription?.toString(), label)
            }
            if (node == null) {
                previousNode = null
                previousBounds = null
                stableSince = 0L
                result = null
                false
            } else {
                val rect = bounds(node)
                val now = SystemClock.uptimeMillis()
                if (previousNode != node || previousBounds != rect) stableSince = now
                previousNode = node
                previousBounds = rect
                result = rect
                now - stableSince >= ViewConfiguration.getLongPressTimeout().toLong() + 250L
            }
        }
        return requireNotNull(result)
    }

    private fun folderGrid(automation: UiAutomation): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val targetPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        return automation.windows.asSequence().mapNotNull { it.root }
            .filter { it.packageName?.toString() == targetPackage }.mapNotNull { root ->
                root.findVisible { it.viewIdResourceName?.endsWith(":id/folder_list") == true }
            }.firstOrNull()
    }

    private fun folderWindow(automation: UiAutomation): Pair<Int, Rect>? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val targetPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        for (window in automation.windows) {
            val root = window.root ?: continue
            if (root.packageName?.toString() != targetPackage) continue
            if (root.findVisible { it.viewIdResourceName?.endsWith(":id/folder_list") == true } != null) {
                return window.id to Rect().also { window.getBoundsInScreen(it) }
            }
        }
        return null
    }

    private fun awaitGridOrder(automation: UiAutomation, labels: List<String>, direction: Int, context: Context) {
        var last: List<String> = emptyList()
        try {
            await("Folder did not render both expected labels in order $labels") {
                val grid = folderGrid(automation) ?: return@await false
                val found = mutableListOf<Pair<String, Rect>>()
                grid.collectVisible { node ->
                    if (node.isClickable) {
                        labels.firstOrNull { labelMatches(node.contentDescription?.toString(), it) }?.let { label ->
                            found += label to bounds(node)
                        }
                    }
                }
                last = found.sortedWith(compareBy<Pair<String, Rect>> { it.second.top }
                    .thenBy { if (direction == View.LAYOUT_DIRECTION_RTL) -it.second.left else it.second.left }).map { it.first }
                if (found.size != 2 || found.map { it.first }.toSet().size != 2) return@await false
                found.forEach { checkTouchTarget(context, "folder member ${it.first}", it.second) }
                last == labels
            }
        } catch (error: AssertionError) {
            throw AssertionError("${error.message}; last observed rendered label order: $last", error)
        }
        assertEquals("Rendered folder member order", labels, last)
    }

    private fun awaitNode(
        automation: UiAutomation,
        description: String,
        includeWindowId: Int? = null,
        excludeWindowId: Int? = null,
        stableForMillis: Long = 0,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo {
        var found: AccessibilityNodeInfo? = null
        var previousNode: AccessibilityNodeInfo? = null
        var previousBounds: Rect? = null
        var stableSince = 0L
        await("Accessibility node unavailable: $description") {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val targetPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
            found = automation.windows.asSequence()
                .filter { (includeWindowId == null || it.id == includeWindowId) && (excludeWindowId == null || it.id != excludeWindowId) }
                .mapNotNull { it.root }
                .filter { it.packageName?.toString() == targetPackage }
                .mapNotNull { it.findVisible(predicate) }.firstOrNull()
            val node = found
            if (node == null) {
                previousNode = null
                previousBounds = null
                stableSince = 0L
                false
            } else {
                val rect = bounds(node)
                val now = SystemClock.uptimeMillis()
                if (previousNode != node || previousBounds != rect) stableSince = now
                previousNode = node
                previousBounds = rect
                now - stableSince >= stableForMillis
            }
        }
        return requireNotNull(found)
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.collectVisible(action: (AccessibilityNodeInfo) -> Unit) {
        if (isVisibleToUser) action(this)
        for (index in 0 until childCount) getChild(index)?.collectVisible(action)
    }

    private fun labelMatches(description: String?, label: String): Boolean =
        description == label || description?.startsWith("$label, ") == true

    private fun bounds(node: AccessibilityNodeInfo): Rect = Rect().also { node.getBoundsInScreen(it) }
    private fun center(rect: Rect) = Point(rect.centerX(), rect.centerY())

    private fun checkTouchTarget(context: Context, name: String, rect: Rect) {
        val minimum = (48 * context.resources.displayMetrics.density + .5f).toInt()
        assertTrue("$name must be at least 48dp in both dimensions: $rect, minimum=$minimum", rect.width() >= minimum && rect.height() >= minimum)
    }

    private suspend fun awaitState(controller: LauncherController, stage: String, predicate: (LauncherUiState) -> Boolean): LauncherUiState =
        withTimeoutOrNull(10_000) { controller.state.first(predicate) } ?: throw AssertionError(
            "Timed out waiting for $stage: page=${controller.state.value.activePageId}, " +
                "dock=${controller.state.value.dock.slots}, folders=${controller.state.value.folderContents.mapValues { it.value.map { pin -> pin.id } }}",
        )

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (condition()) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }
}
