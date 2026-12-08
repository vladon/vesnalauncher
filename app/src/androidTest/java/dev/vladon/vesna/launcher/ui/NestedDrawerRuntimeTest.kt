package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NestedDrawerRuntimeTest {
    @Test
    fun nestedFolderPreviewShowsGenericGlyphAndMasksUnavailableProfiles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val preferencePrefix = "nested-preview-$id-"
        val preferenceNames = mutableSetOf<String>()
        val directory = File(context.cacheDir, "nested-preview-$id")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val work = LauncherApp(AppKey("fixture.preview.work", "Main", 11), "Work preview", icon = ColorDrawable(Color.GREEN))
        val hidden = LauncherApp(AppKey("fixture.preview.hidden", "Main", 0), "Hidden preview", icon = ColorDrawable(Color.BLUE))
        val personal = LauncherApp(AppKey("fixture.preview.personal", "Main", 0), "Personal preview", icon = ColorDrawable(Color.RED))
        val child = DrawerFolder(id = "preview:child", title = "Preview child", includedApps = listOf(work.key, hidden.key, personal.key))
        val parent = DrawerFolder(id = "preview:parent", title = "Preview parent", folderIds = listOf(child.id))
        store.update { it.addingFolder(child).addingFolder(parent) }
        val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        val description = context.getString(R.string.drawer_folder_accessibility, parent.title)
        val childDescription = context.getString(R.string.drawer_folder_accessibility, child.title)
        var drawer: DrawerView? = null
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val wrapped = object : ContextWrapper(activity) {
                        private val inflater by lazy { LayoutInflater.from(activity).cloneInContext(this) }
                        override fun getSystemService(name: String): Any? =
                            if (name == Context.LAYOUT_INFLATER_SERVICE) inflater else super.getSystemService(name)
                        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                            val isolated = preferencePrefix + name
                            preferenceNames.add(isolated)
                            return super.getSharedPreferences(isolated, mode)
                        }
                    }
                    drawer = DrawerView(wrapped).apply {
                        groupsStore = store
                        profileAccessProvider = provider
                        workProfileUserSerial = 11
                        activity.findViewById<FrameLayout>(android.R.id.content).addView(
                            this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                        )
                        submitApps(listOf(work, hidden, personal), setOf(hidden.key))
                        open(showKeyboard = false)
                    }
                }
                fun pixels(description: String): IntArray? {
                    var result: IntArray? = null
                    scenario.onActivity {
                        val view = requireNotNull(drawer)
                        val surface = view.findViewById<View>(
                            if (view.layoutMode == DrawerLayoutMode.PAGED) R.id.drawer_pager else R.id.drawer_list,
                        )
                        val icon = surface?.findVisibleView(description)?.findViewById<ImageView>(R.id.app_icon)
                        if (icon != null && icon.isShown && icon.width > 0 && icon.height > 0 && icon.isLaidOut && !icon.isLayoutRequested) {
                            val bitmap = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
                            icon.draw(Canvas(bitmap))
                            result = IntArray(bitmap.width * bitmap.height).also {
                                bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            }
                            bitmap.recycle()
                        }
                    }
                    return result
                }
                fun hasParentGlyph(): Boolean {
                    val colors = pixels(description) ?: return false
                    return colors.any { it == Color.rgb(53, 81, 94) } &&
                        colors.any { it == Color.rgb(104, 124, 133) } &&
                        colors.any { it == Color.rgb(224, 224, 224) } &&
                        colors.none { it == Color.RED || it == Color.GREEN || it == Color.BLUE }
                }
                fun hasChildColors(green: Boolean): Boolean {
                    val colors = pixels(childDescription) ?: return false
                    return colors.any { it == Color.RED } && colors.any { it == Color.GREEN } == green && colors.none { it == Color.BLUE }
                }
                for (mode in listOf(DrawerLayoutMode.GRID, DrawerLayoutMode.LIST, DrawerLayoutMode.PAGED)) {
                    scenario.onActivity { requireNotNull(drawer).layoutMode = mode }
                    assertTrue("Preview colors missing in $mode", until { hasParentGlyph() && hasChildColors(green = true) })
                }
                scenario.onActivity { requireNotNull(drawer).layoutMode = DrawerLayoutMode.GRID }
                assertTrue(until { hasParentGlyph() && hasChildColors(green = true) })
                scenario.onActivity {
                    val view = requireNotNull(drawer)
                    val oldTile = requireNotNull(view.findViewById<View>(R.id.drawer_list).findVisibleView(description))
                    access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
                    view.profileAccessProvider = provider
                    assertTrue(view.eligibleProfileSerials.isEmpty())
                    assertFalse("Old parent tile remained visible during invalidation", oldTile.isShown)
                }
                assertTrue("Unavailable work icon remained in preview", until { hasParentGlyph() && hasChildColors(green = false) })
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
                scenario.onActivity { requireNotNull(drawer).profileAccessProvider = provider }
                assertTrue("Work icon was not restored", until { hasParentGlyph() && hasChildColors(green = true) })
                assertEquals(child.includedApps, store.state.value.folders.single { it.id == child.id }.includedApps)
                scenario.onActivity {
                    val view = requireNotNull(drawer)
                    view.close()
                    (view.parent as ViewGroup).removeView(view)
                    drawer = null
                }
            }
        } finally {
            directory.deleteRecursively()
            preferenceNames.forEach { context.deleteSharedPreferences(it) }
        }
    }

    @Test
    fun nestedPopupNavigatesRestoresAndRejectsStaleMembersInEveryDrawerStyle() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context: Context = instrumentation.targetContext
        val directory = File(context.cacheDir, "nested-drawer-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val store = DrawerGroupsStore(File(directory, "groups.json"))
        val parentApp = LauncherApp(AppKey("fixture.nested.parent", "Main", 0), "Parent fixture")
        val personal = LauncherApp(AppKey("fixture.nested.personal", "Main", 0), "A Personal nested fixture")
        val work = LauncherApp(AppKey("fixture.nested.work", "Main", 11), "A Work nested fixture", badgedLabel = "A Work nested fixture (Work)")
        val hidden = LauncherApp(AppKey("fixture.nested.hidden", "Main", 0), "Hidden nested fixture")
        val extras = List(24) { index -> LauncherApp(AppKey("fixture.nested.items", "Item$index", 0), "Nested item ${index.toString().padStart(2, '0')}") }
        val apps = listOf(parentApp, personal, work, hidden) + extras
        val alpha = DrawerFolder(id = "nested:alpha", title = "Alpha folder")
        val zulu = DrawerFolder(id = "nested:zulu", title = "Zulu folder")
        val child = DrawerFolder(id = "nested:child", title = "Nested child", includedApps = listOf(work.key, hidden.key, personal.key) + extras.map { it.key }, folderIds = listOf(zulu.id, alpha.id))
        val parent = DrawerFolder(id = "nested:parent", title = "Nested parent", includedApps = listOf(parentApp.key), folderIds = listOf(child.id))
        val tab = DrawerTab(id = "nested:tab", title = "Nested tab", folderIds = listOf(parent.id))
        store.update { it.addingFolder(alpha).addingFolder(zulu).addingFolder(child).addingFolder(parent).addingTab(tab) }
        val access = AtomicReference(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
        val provider: (Set<Long>) -> DrawerProfileAccess = { access.get() }
        val launched = AtomicReference<AppKey?>()
        var drawer: DrawerView? = null
        val parentDescription = context.getString(R.string.drawer_folder_accessibility, parent.title)
        val childDescription = context.getString(R.string.drawer_folder_accessibility, child.title)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun attach(activity: SettingsActivity): DrawerView = DrawerView(activity).apply {
                    groupsStore = store
                    profileAccessProvider = provider
                    tabBarPlacement = DrawerTabBarPlacement.TOP
                    labelStyle = DrawerLabelStyle(true, 140, LabelFont.LIGHT, true, false)
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    activity.findViewById<FrameLayout>(android.R.id.content).addView(
                        this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                    )
                    workProfileUserSerial = 11
                    onAppClick = { launched.set(it.key); true }
                    submitApps(apps, setOf(hidden.key))
                    open(showKeyboard = false)
                }
                fun onDrawer(block: (DrawerView) -> Unit) = scenario.onActivity { block(requireNotNull(drawer)) }
                fun node(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    return automation.rootInActiveWindow?.findVisibleNode(predicate)
                }
                fun described(description: String) = node { it.contentDescription?.toString() == description }
                fun clickPopup(description: String) {
                    assertTrue("Missing clickable $description", until {
                        described(description)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                }
                fun readyParentAnchor(view: DrawerView): View? {
                    val surface = view.findViewById<View>(
                        if (view.layoutMode == DrawerLayoutMode.PAGED) R.id.drawer_pager else R.id.drawer_list,
                    ) ?: return null
                    val tile = surface.findVisibleView(parentDescription) ?: return null
                    val icon = tile.findViewById<View>(R.id.app_icon) ?: return null
                    if (listOf(view, surface, tile, icon).any { !it.isLaidOut || it.isLayoutRequested }) return null
                    val tileRect = Rect()
                    val iconRect = Rect()
                    if (!tile.getLocalVisibleRect(tileRect) || tileRect.isEmpty ||
                        !icon.getLocalVisibleRect(iconRect) || iconRect.isEmpty
                    ) return null
                    return tile
                }
                fun failureDiagnostics(): String {
                    val output = StringBuilder()
                    onDrawer { view ->
                        val state = Bundle()
                        view.saveResultViewport(state)
                        output.append("drawer open=${view.isOpen} search=${view.isSearchOpen} mode=${view.layoutMode} eligible=${view.eligibleProfileSerials} selected=${state.getString("drawer_selected_tab")} popup=${state.containsKey("drawer_open_folder_state")}\n")
                        val folderState = state.getBundle("drawer_open_folder_state")
                        if (folderState != null) {
                            val path = folderState.getStringArrayList("path")
                            output.append("folder path=$path\n")
                            val level = path?.lastIndex?.takeIf { it >= 0 }?.let { folderState.getBundle("level_$it") }
                            if (level != null) {
                                output.append("folder level position=${level.getInt("position")} offset=${level.getInt("offset")} anchor package=${level.getString("anchor_package")} class=${level.getString("anchor_class")} folder=${level.getString("anchor_folder")} focus package=${level.getString("focus_package")} class=${level.getString("focus_class")} folder=${level.getString("focus_folder")}\n")
                            }
                        }
                        output.append("drawer: ").append(describeView(view)).append('\n')
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        output.append("tabs: ")
                        for (index in 0 until bar.childCount) {
                            val tabView = bar.getChildAt(index)
                            output.append("${tabView.tag}:shown=${tabView.isShown}:selected=${tabView.isSelected} ")
                        }
                        output.append('\n')
                        val list = view.findViewById<RecyclerView>(R.id.drawer_list)
                        val pager = view.findViewById<DrawerPager>(R.id.drawer_pager)
                        val adapter = list.adapter as? DrawerAppsAdapter
                        output.append("list entries: ").append(adapter?.currentList?.take(30)?.map { "${it.identity}:${it.label}" }).append('\n')
                        output.append("pager parent position=${pager.positionOfFolder(parent.id)}\n")
                        for (surface in listOf<View>(list, pager)) {
                            output.append("surface: ").append(describeView(surface)).append('\n')
                            var ancestor = surface.parent as? View
                            var depth = 0
                            while (ancestor != null && depth < 6) {
                                output.append("ancestor: ").append(describeView(ancestor)).append('\n')
                                ancestor = ancestor.parent as? View
                                depth++
                            }
                            output.append(describeViewTree(surface))
                        }
                    }
                    val windows = automation.windows
                    output.append("windows=${windows.size}\n")
                    for (window in windows.take(4)) {
                        val bounds = Rect()
                        window.getBoundsInScreen(bounds)
                        output.append("window id=${window.id} type=${window.type} active=${window.isActive} focused=${window.isFocused} bounds=$bounds\n")
                        output.append(describeAccessibilityTree(window.root))
                    }
                    output.append("active root:\n").append(describeAccessibilityTree(automation.rootInActiveWindow))
                    return output.toString()
                }
                fun openParent() {
                    var clicked = false
                    var popupOpened = false
                    val ready = until {
                        onDrawer { view ->
                            if (!clicked) readyParentAnchor(view)?.let { tile ->
                                clicked = true
                                assertTrue(tile.performClick())
                                val state = Bundle()
                                view.saveResultViewport(state)
                                popupOpened = state.containsKey("drawer_open_folder_state")
                            }
                        }
                        clicked
                    }
                    if (!ready) throw AssertionError("Parent anchor never became ready\n" + failureDiagnostics())
                    if (!popupOpened) throw AssertionError("The laid-out parent tile did not open a popup\n" + failureDiagnostics())
                    val contentsVisible = until {
                        described(childDescription) != null && described(parentApp.accessibilityLabel) != null
                    }
                    if (!contentsVisible) throw AssertionError("The open parent popup did not expose both members\n" + failureDiagnostics())
                }
                fun awaitChildContents() {
                    assertTrue(until { described(personal.accessibilityLabel) != null && described(work.accessibilityLabel) != null })
                    assertNull(described(hidden.accessibilityLabel))
                }
                fun openChild() {
                    clickPopup(childDescription)
                    awaitChildContents()
                }
                scenario.onActivity { drawer = attach(it) }
                assertTrue(until {
                    var found = false
                    onDrawer { view ->
                        val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                        found = (0 until bar.childCount).any { bar.getChildAt(it).tag == tab.id && bar.getChildAt(it).isShown }
                    }
                    found
                })
                onDrawer { view ->
                    val bar = view.findViewById<LinearLayout>(R.id.drawer_work_tab_bar)
                    assertTrue((0 until bar.childCount).map(bar::getChildAt).first { it.tag == tab.id }.performClick())
                }
                for (mode in DrawerLayoutMode.entries) {
                    onDrawer { it.layoutMode = mode }
                    openParent()
                    openChild()
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    assertTrue("Back did not return to parent in $mode", until {
                        described(childDescription) != null && described(parentApp.accessibilityLabel) != null && described(personal.accessibilityLabel) == null
                    })
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    assertTrue(until {
                        var folderClosed = false
                        onDrawer { view ->
                            val state = Bundle()
                            view.saveResultViewport(state)
                            folderClosed = !state.containsKey("drawer_open_folder_state")
                        }
                        folderClosed && described(parentApp.accessibilityLabel) == null
                    })
                }

                onDrawer { it.layoutMode = DrawerLayoutMode.GRID }
                openParent()
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                var focusRequested = false
                var focusActionResult: Boolean? = null
                val childFocused = until {
                    val childNode = described(childDescription)
                    if (childNode?.isFocused == true) true else {
                        if (!focusRequested && childNode?.isFocusable == true) {
                            focusRequested = true
                            focusActionResult = childNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                        }
                        false
                    }
                }
                if (!childFocused) throw AssertionError("Child input focus not acquired; requested=$focusRequested actionResult=$focusActionResult\n" + failureDiagnostics())
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                awaitChildContents()
                val staleWork = requireNotNull(described(work.accessibilityLabel))
                access.set(DrawerProfileAccess(setOf(0L), false, setOf(0L, 11L), setOf(11L), 0L))
                onDrawer { view ->
                    view.profileAccessProvider = provider
                    assertTrue(view.eligibleProfileSerials.isEmpty())
                }
                staleWork.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertNull("A stale work tile launched during invalidation", launched.get())
                assertTrue(until { described(personal.accessibilityLabel) != null && described(work.accessibilityLabel) == null })
                assertEquals(child.includedApps, store.state.value.folders.single { it.id == child.id }.includedApps)
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
                onDrawer { it.profileAccessProvider = provider }
                assertTrue(until { described(work.accessibilityLabel) != null })

                val stalePersonal = requireNotNull(described(personal.accessibilityLabel))
                onDrawer { it.submitApps(apps.filterNot { app -> app.key == personal.key }, setOf(hidden.key)) }
                stalePersonal.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertNull("An uninstalled member launched", launched.get())
                assertTrue(until { described(personal.accessibilityLabel) == null && described(work.accessibilityLabel) != null })
                onDrawer { it.submitApps(apps, setOf(hidden.key)) }
                assertTrue(until { described(personal.accessibilityLabel) != null })

                clickPopup(context.getString(R.string.folder_options))
                assertTrue(until {
                    node { it.text?.toString() == context.getString(R.string.folder_action_sort) && it.isClickable }
                        ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertTrue(until {
                    val sortedChild = store.state.value.folders.single { it.id == child.id }
                    sortedChild.memberOrder.isNotEmpty() && sortedChild.folderIds == listOf(alpha.id, zulu.id)
                })
                assertTrue(until { described(personal.accessibilityLabel) != null })

                var scrollAncestry = "<no visible member>"
                var scrollAttempts = 0
                val scrollAccepted = until {
                    val member = described(personal.accessibilityLabel)
                    if (member == null) {
                        scrollAncestry = "<no visible member>"
                        false
                    } else {
                        val chain = mutableListOf<String>()
                        var current = member.parent
                        var scrollNode: AccessibilityNodeInfo? = null
                        while (current != null && chain.size < 8) {
                            val ancestor = current
                            val actions = ancestor.actionList.map { it.id }
                            chain.add("${ancestor.className}:visible=${ancestor.isVisibleToUser}:scrollable=${ancestor.isScrollable}:actions=$actions")
                            if (scrollNode == null && ancestor.isVisibleToUser && ancestor.isScrollable && AccessibilityNodeInfo.ACTION_SCROLL_FORWARD in actions) scrollNode = ancestor
                            current = ancestor.parent
                        }
                        scrollAncestry = chain.joinToString(" -> ")
                        if (scrollNode == null) false else {
                            scrollAttempts++
                            scrollNode.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        }
                    }
                }
                if (!scrollAccepted) throw AssertionError("Popup did not accept accessible forward scrolling; attempts=$scrollAttempts ancestry=$scrollAncestry\n" + failureDiagnostics())
                val viewportMoved = until { described(extras.first().accessibilityLabel) == null && extras.any { described(it.accessibilityLabel) != null } }
                if (!viewportMoved) throw AssertionError("Accessible scroll did not move the popup viewport\n" + failureDiagnostics())
                var stableState: Bundle? = null
                var previousViewport: FolderViewportSnapshot? = null
                var equalSamples = 0
                val stable = until {
                    val candidate = Bundle()
                    onDrawer { it.saveResultViewport(candidate) }
                    val viewport = folderViewport(candidate)
                    equalSamples = if (viewport != null && viewport == previousViewport &&
                        viewport.path == listOf(parent.id, child.id) && viewport.position > 0
                    ) equalSamples + 1 else 0
                    previousViewport = viewport
                    stableState = candidate
                    equalSamples >= 3
                }
                if (!stable) throw AssertionError("Popup viewport did not stabilize; last=$previousViewport\n" + failureDiagnostics())
                val saved = requireNotNull(stableState)
                val savedViewport = requireNotNull(folderViewport(saved))
                val savedAnchor = extras.firstOrNull {
                    it.key.packageName == savedViewport.anchorPackage &&
                        it.key.className == savedViewport.anchorClass &&
                        it.key.userSerial == savedViewport.anchorUser
                } ?: throw AssertionError("No extra matches saved anchor; saved=$savedViewport\n" + failureDiagnostics())
                val savedAnchorVisible = until { described(savedAnchor.accessibilityLabel) != null && described(extras.first().accessibilityLabel) == null }
                if (!savedAnchorVisible) {
                    throw AssertionError("Saved anchor is not visible or first extra is visible; saved=$savedViewport\n" + failureDiagnostics())
                }
                scenario.onActivity { activity ->
                    val previous = requireNotNull(drawer)
                    (previous.parent as ViewGroup).removeView(previous)
                    drawer = attach(activity).also { it.restoreResults(saved, focusedApp = null) }
                }
                val restored = until {
                    val state = Bundle()
                    onDrawer { it.saveResultViewport(state) }
                    folderViewport(state)?.path == savedViewport.path &&
                        described(savedAnchor.accessibilityLabel) != null &&
                        described(extras.first().accessibilityLabel) == null &&
                        described(parentApp.accessibilityLabel) == null
                }
                if (!restored) {
                    val state = Bundle()
                    onDrawer { it.saveResultViewport(state) }
                    throw AssertionError("Nested popup or viewport was not restored; saved=$savedViewport restored=${folderViewport(state)} anchor=${savedAnchor.accessibilityLabel}\n" + failureDiagnostics())
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("Parent viewport was not restored", until {
                    described(parentApp.accessibilityLabel) != null && described(childDescription) != null
                })
                assertTrue("Keyboard focus did not return to the child folder", until { described(childDescription)?.isFocused == true })
                openChild()
                val staleNested = requireNotNull(described(personal.accessibilityLabel))
                store.update { groups -> groups.copy(folders = groups.folders.map { if (it.id == parent.id) it.copy(folderIds = emptyList()) else it }) }
                staleNested.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                assertNull("An unlinked folder launched a stale member", launched.get())
                assertTrue("An invalid path did not return to its parent", until {
                    described(parentApp.accessibilityLabel) != null && described(childDescription) == null
                })
                store.update { groups -> groups.copy(folders = groups.folders.map { if (it.id == parent.id) it.copy(folderIds = listOf(child.id)) else it }) }
                assertTrue(until { described(childDescription) != null })
                openChild()
                assertEquals(child.includedApps, store.state.value.folders.single { it.id == child.id }.includedApps)

                val pendingRestore = Bundle()
                onDrawer { it.saveResultViewport(pendingRestore) }
                assertEquals(listOf(parent.id, child.id), folderViewport(pendingRestore)?.path)
                access.set(DrawerProfileAccess(emptySet(), false, setOf(0L, 11L), emptySet(), 0L))
                scenario.onActivity { activity ->
                    val previous = requireNotNull(drawer)
                    (previous.parent as ViewGroup).removeView(previous)
                    drawer = attach(activity).also { replacement ->
                        replacement.restoreResults(pendingRestore, focusedApp = null)
                        assertTrue(replacement.eligibleProfileSerials.isEmpty())
                        val retained = Bundle()
                        replacement.saveResultViewport(retained)
                        assertEquals(listOf(parent.id, child.id), folderViewport(retained)?.path)
                        replacement.close()
                    }
                }
                access.set(DrawerProfileAccess(setOf(0L, 11L), true, personalSerial = 0L))
                onDrawer { view ->
                    view.profileAccessProvider = provider
                    view.open(showKeyboard = false)
                }
                assertTrue("Closed pending folder restore was resurrected", until {
                    var ready = false
                    onDrawer { view ->
                        val state = Bundle()
                        view.saveResultViewport(state)
                        ready = view.eligibleProfileSerials == setOf(0L, 11L) &&
                            readyParentAnchor(view) != null && !state.containsKey("drawer_open_folder_state")
                    }
                    ready
                })
                assertNull("Parent app exposed by a resurrected popup", described(parentApp.accessibilityLabel))
                onDrawer { view -> view.close(); (view.parent as ViewGroup).removeView(view) }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private data class FolderViewportSnapshot(
        val path: List<String>, val position: Int, val offset: Int,
        val anchorPackage: String?, val anchorClass: String?, val anchorUser: Long,
        val focusPackage: String?, val focusClass: String?, val focusFolder: String?,
    )

    private fun folderViewport(state: Bundle): FolderViewportSnapshot? {
        val folder = state.getBundle("drawer_open_folder_state") ?: return null
        val path = folder.getStringArrayList("path") ?: return null
        val level = folder.getBundle("level_${path.lastIndex}") ?: return null
        return FolderViewportSnapshot(path.toList(), level.getInt("position", -1), level.getInt("offset"), level.getString("anchor_package"), level.getString("anchor_class"), level.getLong("anchor_user", -1), level.getString("focus_package"), level.getString("focus_class"), level.getString("focus_folder"))
    }

    private fun describeView(view: View): String {
        val local = Rect()
        val global = Rect()
        val localVisible = view.getLocalVisibleRect(local)
        val globalVisible = view.getGlobalVisibleRect(global)
        return "${view.javaClass.simpleName} id=${view.id} desc=${view.contentDescription?.toString()?.take(80)} visibility=${view.visibility} shown=${view.isShown} attached=${view.isAttachedToWindow} focusable=${view.isFocusable} focused=${view.isFocused} touchMode=${view.isInTouchMode} laidOut=${view.isLaidOut} layoutRequested=${view.isLayoutRequested} bounds=${view.left},${view.top},${view.right},${view.bottom} local=$localVisible:$local global=$globalVisible:$global"
    }

    private fun describeViewTree(root: View): String {
        val output = StringBuilder()
        var count = 0
        fun visit(view: View, depth: Int) {
            if (count >= 60 || depth > 7) return
            count++
            output.append("  ".repeat(depth)).append(describeView(view)).append('\n')
            if (view is ViewGroup) for (index in 0 until view.childCount) {
                if (count >= 60) break
                visit(view.getChildAt(index), depth + 1)
            }
        }
        visit(root, 0)
        return output.toString()
    }

    private fun describeAccessibilityTree(root: AccessibilityNodeInfo?): String {
        if (root == null) return "<null>"
        val output = StringBuilder()
        var count = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (count >= 40 || depth > 7) return
            count++
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            output.append("  ".repeat(depth)).append("${node.className} text=${node.text?.toString()?.take(80)} desc=${node.contentDescription?.toString()?.take(80)} visible=${node.isVisibleToUser} scrollable=${node.isScrollable} children=${node.childCount} focusable=${node.isFocusable} focused=${node.isFocused} accessibilityFocused=${node.isAccessibilityFocused} actions=${node.actionList.take(16).map { it.id }} bounds=$bounds\n")
            for (index in 0 until node.childCount) {
                if (count >= 40) break
                node.getChild(index)?.let { visit(it, depth + 1) }
            }
        }
        visit(root, 0)
        return output.toString()
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun View.findVisibleView(description: String): View? {
        if (isShown && contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) {
            getChildAt(index).findVisibleView(description)?.let { return it }
        }
        return null
    }

    private fun AccessibilityNodeInfo.findVisibleNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisibleNode(predicate)?.let { return it }
        return null
    }
}
