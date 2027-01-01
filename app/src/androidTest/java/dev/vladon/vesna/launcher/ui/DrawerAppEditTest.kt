package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.MediaStore
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.data.DrawerAppOverrideEntity
import dev.vladon.vesna.launcher.data.DrawerGroupsStore
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.data.parsePinIconOverride
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DarkStatusIcons
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.workspace.Container
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A launcher activity owned by the instrumentation APK, not by a user's app. */
class DrawerEditFixtureActivity : Activity()

@RunWith(AndroidJUnit4::class)
class DrawerAppEditTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val graph get() = VesnaApplication.graph(context)
    private val fixtureLabel = "Vesna drawer edit fixture"

    @Test
    fun editorKeepsDrawerStatusIconsReadableForLightDarkAndCustomSurfaces() = runBlocking {
        withSystemBarPreferences { appearance, styles ->
            withFixture { key, _ ->
                val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
                for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                    appearance.themeMode = theme
                    val first = if (theme == ThemeMode.LIGHT) Color.WHITE else Color.BLACK
                    styles.set(StyleSurface.DRAWER, StyleColorRole.SURFACE, first)
                    ActivityScenario.launch(HomeActivity::class.java).use { home ->
                        for (surface in listOf(first, if (first == Color.WHITE) Color.BLACK else Color.WHITE)) {
                            styles.set(StyleSurface.DRAWER, StyleColorRole.SURFACE, surface)
                            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).refreshSurfaceStyle() }
                            openDrawer(home, key)
                            val darkIcons = surface == Color.WHITE
                            await("Drawer status icons must contrast with the chosen surface") {
                                statusBarIsReadable(home, darkIcons)
                            }
                            openEditor(home, key)
                            await("The editor must preserve visible drawer status icon contrast") {
                                statusBarIsReadable(home, darkIcons)
                            }
                            if (theme == ThemeMode.LIGHT && surface == Color.WHITE) {
                                await("The editor label accepts focus") {
                                    editor()?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                                }
                                await("The editor keyboard opens") {
                                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                                    automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                                }
                                await("Status icons remain readable with the keyboard open") {
                                    statusBarIsReadable(home, darkIcons)
                                }
                                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                                await("Back hides only the keyboard") {
                                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                                    editor() != null && automation.windows.none { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                                }
                                home.recreate()
                                await("The drawer editor survives recreation") { editor() != null }
                                await("The recreated editor retains status icon contrast") {
                                    statusBarIsReadable(home, darkIcons)
                                }
                            }
                            assertFalse("Opening the editor must not write an icon preference",
                                raw.contains(AppearancePreferences.DARK_STATUS_ICONS))
                            cancelEditor()
                            await("Dismissing the editor restores the drawer status icons") {
                                statusBarIsReadable(home, darkIcons)
                            }
                            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
                            await("The drawer closes before the next surface") {
                                var closed = false
                                home.onActivity { closed = !it.findViewById<DrawerView>(R.id.drawer).isOpen && it.hasWindowFocus() }
                                closed
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun homeEditorFollowsExplicitStatusChoicesAndRestoresThem() = runBlocking {
        withSystemBarPreferences { appearance, _ ->
            withFixture { _, pinId ->
                val originalPage = graph.controller.state.value.activePageId
                try {
                    val pin = graph.database.workspaceItemDao().getAll().single { it.id == pinId }
                    val pageId = requireNotNull(pin.pageId)
                    graph.controller.selectWorkspacePage(pageId)
                    await("The fixture page is selected") { graph.controller.state.value.activePageId == pageId }
                    appearance.themeMode = ThemeMode.DARK
                    appearance.transparentNotificationBar = false
                    appearance.darkStatusIcons = DarkStatusIcons.ON
                    ActivityScenario.launch(HomeActivity::class.java).use { home ->
                        home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
                        await("Home displays the selected dark status icons") { statusBarIsReadable(home, true) }
                        await("The fixture pin opens its menu") {
                            var opened = false
                            home.onActivity { activity ->
                                val tile = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0)
                                if (activity.hasWindowFocus() && tile?.isShown == true && tile.isLaidOut) {
                                    opened = tile.performLongClick()
                                }
                            }
                            opened
                        }
                        click(context.getString(R.string.icon_swipe_edit))
                        await("The Home pin editor opens") { editor() != null }
                        await("The editor preserves Home's explicit dark icons") { statusBarIsReadable(home, true) }
                        appearance.darkStatusIcons = DarkStatusIcons.OFF
                        await("A changed Home preference reaches the open editor") { statusBarIsReadable(home, false) }
                        home.recreate()
                        await("The Home pin editor survives recreation") { editor() != null }
                        await("The recreated editor keeps the explicit light icons") { statusBarIsReadable(home, false) }
                        lateinit var backdrop: View
                        home.onActivity { activity ->
                            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                            val height = requireNotNull(ViewCompat.getRootWindowInsets(activity.window.decorView))
                                .getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top
                            check(height > 0)
                            backdrop = View(activity).apply {
                                setBackgroundColor(Color.BLACK)
                                elevation = 1000f * resources.displayMetrics.density
                                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            }
                            root.addView(backdrop, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, height))
                        }
                        try {
                            await("The visible status icons remain readable over the test backdrop") {
                                statusBarIsReadable(home, false)
                            }
                            appearance.showNotificationBar = false
                            await("The selected hidden status bar remains hidden in the editor") {
                                var hidden = false
                                home.onActivity { activity ->
                                    val decor = activity.window.decorView
                                    hidden = if (Build.VERSION.SDK_INT >= 30) {
                                        ViewCompat.getRootWindowInsets(decor)
                                            ?.isVisible(WindowInsetsCompat.Type.statusBars()) == false
                                    } else {
                                        decor.windowSystemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN != 0
                                    }
                                }
                                hidden && windows().any {
                                    it.isFocused && it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title)
                                } && statusBarIsBlank(home)
                            }
                            appearance.showNotificationBar = true
                            await("The status bar can be shown again in the editor") { statusBarIsReadable(home, false) }
                        } finally {
                            home.onActivity { activity ->
                                activity.findViewById<LauncherDragLayer>(R.id.launcher_root).removeView(backdrop)
                            }
                        }
                        click(context.getString(R.string.icon_swipe_done))
                        await("The Home pin editor closes") { editor() == null }
                        await("The underlying Home keeps its chosen light icons") { statusBarIsReadable(home, false) }
                        assertEquals(DarkStatusIcons.OFF, appearance.darkStatusIcons)
                        appearance.darkStatusIcons = DarkStatusIcons.ON
                        await("Home can update its status icons after editor dismissal") { statusBarIsReadable(home, true) }
                    }
                } finally {
                    graph.controller.selectWorkspacePage(originalPage)
                    await("The original workspace page is restored") {
                        graph.controller.state.value.activePageId == originalPage
                    }
                }
            }
        }
    }

    @Test
    fun editRecreationCancelAndIconKeepHomePinAndPublisherSearch() = runBlocking {
        withFixture { key, pinId ->
            val dao = graph.database.drawerAppOverrideDao()
            val originalPin = graph.database.workspaceItemDao().getAll().single { it.id == pinId }
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                openDrawer(home, key)
                openEditor(home, key)
                setEditorText("Drawer only title")
                home.recreate()
                await("The draft survives recreation") { editor()?.text?.toString() == "Drawer only title" }
                click(context.getString(R.string.icon_swipe_done))
                await("The drawer label is stored") { runBlocking { dao.get(key.packageName, key.className, key.userSerial)?.customLabel == "Drawer only title" } }
                assertEquals(originalPin, graph.database.workspaceItemDao().getAll().single { it.id == pinId })
                await("The original publisher search displays the new label") {
                    var matches = false
                    home.onActivity { matches = it.findViewById<DrawerView>(R.id.drawer).visibleApps.any { app -> app.key == key && app.label == "Drawer only title" } }
                    matches
                }
                home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText("Drawer only title") }
                await("The new label does not replace publisher search") {
                    var absent = false
                    home.onActivity { absent = it.findViewById<DrawerView>(R.id.drawer).visibleApps.none { app -> app.key == key } }
                    absent
                }
                home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText(fixtureLabel) }
                await("The fixture is visible again") { visible(home, key) }
                openEditor(home, key)
                setEditorText("Discard this title")
                cancelEditor()
                assertEquals("Drawer only title", dao.get(key.packageName, key.className, key.userSerial)?.customLabel)
                assertEquals(originalPin, graph.database.workspaceItemDao().getAll().single { it.id == pinId })
                openEditor(home, key)
                click(context.getString(R.string.pin_icon_change))
                click(context.getString(R.string.pin_icon_builtin))
                click(context.getString(R.string.pin_icon_calculator))
                click(context.getString(R.string.icon_swipe_done))
                await("The selected drawer icon is stored") {
                    runBlocking { dao.get(key.packageName, key.className, key.userSerial)?.iconOverride?.let(::parsePinIconOverride) == PinIconOverride.BuiltIn("calculator") }
                }
                assertEquals(originalPin, graph.database.workspaceItemDao().getAll().single { it.id == pinId })
                openEditor(home, key)
                click(context.getString(R.string.pin_icon_change))
                click(context.getString(R.string.pin_icon_default))
                click(context.getString(R.string.icon_swipe_done))
                await("Reset uses the publisher icon") { runBlocking { dao.get(key.packageName, key.className, key.userSerial)?.iconOverride == null } }
            }
        }
    }

    @Test
    fun temporarilyUnavailableProfileKeepsSavedOverrideAndDraft() = runBlocking {
        withFixture { key, _ ->
            val dao = graph.database.drawerAppOverrideDao()
            val original = DrawerAppOverrideEntity(key.packageName, key.className, key.userSerial, "Existing name", null)
            dao.put(original)
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                openDrawer(home, key)
                openEditor(home, key)
                setEditorText("Profile draft")
                home.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = {
                        DrawerProfileAccess(emptySet(), false)
                    }
                }
                await("The editor is hidden while the profile is unavailable") { editor() == null }
                assertEquals(original, dao.get(key.packageName, key.className, key.userSerial))
                home.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = null
                }
                await("The draft returns with the profile") { editor()?.text?.toString() == "Profile draft" }
                click(context.getString(R.string.icon_swipe_done))
                await("The restored draft saves") {
                    runBlocking { dao.get(key.packageName, key.className, key.userSerial)?.customLabel == "Profile draft" }
                }
            }
        }
    }

    @Test
    fun unavailableIconSourceFallsBackWithoutDiscardingTheSavedChoice() = runBlocking {
        withFixture { key, _ ->
            val dao = graph.database.drawerAppOverrideDao()
            val encoded = PinIconOverride.Pack("dev.vesna.missingiconpack", "missing_icon").encode()
            dao.put(DrawerAppOverrideEntity(key.packageName, key.className, key.userSerial, "Fallback name", encoded))
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                openDrawer(home, key)
                await("The publisher icon is used for the unavailable source") {
                    val canonical = graph.controller.drawerApps.value.firstOrNull { it.key == key }
                    var shown: dev.vladon.vesna.launcher.apps.LauncherApp? = null
                    home.onActivity { shown = it.findViewById<DrawerView>(R.id.drawer).visibleApps.firstOrNull { app -> app.key == key } }
                    canonical?.icon != null && shown?.label == "Fallback name" && shown?.icon === canonical.icon
                }
                openEditor(home, key)
                setEditorText("Changed fallback name")
                click(context.getString(R.string.icon_swipe_done))
                await("The name is saved with the unavailable icon still selected") {
                    runBlocking {
                        val row = dao.get(key.packageName, key.className, key.userSerial)
                        row?.customLabel == "Changed fallback name" && row?.iconOverride == encoded
                    }
                }
            }
        }
    }

    @Test
    fun concurrentOverrideIsNotOverwrittenByAnOlderDraft() = runBlocking {
        withFixture { key, _ ->
            val dao = graph.database.drawerAppOverrideDao()
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                openDrawer(home, key)
                openEditor(home, key)
                setEditorText("Older draft")
                val other = DrawerAppOverrideEntity(key.packageName, key.className, key.userSerial, "Concurrent change", null)
                dao.put(other)
                click(context.getString(R.string.icon_swipe_done))
                await("The conflict is shown without losing the draft") {
                    editor()?.text?.toString() == "Older draft" &&
                        findLabel(context.getString(R.string.drawer_edit_conflict)) != null
                }
                assertEquals(other, dao.get(key.packageName, key.className, key.userSerial))
                await("The conflicted editor is ready after profile refresh") {
                    var available = false
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        available = drawer.isOpen && !drawer.profileAccessPending && key.userSerial in drawer.eligibleProfileSerials
                    }
                    available && windows().any {
                        it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title) && it.isFocused
                    }
                }
                cancelEditor(useAccessibilityAction = true)
            }
        }
    }

    @Test
    fun galleryResultAndDraftSurviveActivityRecreation() = runBlocking {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val image = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val resolver = context.contentResolver
        var uri: Uri? = null
        var monitor: android.app.Instrumentation.ActivityMonitor? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "vesna_drawer_icon_${SystemClock.uptimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/VesnaTests")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val imageUri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            uri = imageUri
            requireNotNull(resolver.openOutputStream(imageUri)).use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            resolver.update(imageUri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            monitor = instrumentation.addMonitor(
                IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply { addDataType("*/*") },
                android.app.Instrumentation.ActivityResult(Activity.RESULT_OK,
                    Intent().setData(imageUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)),
                true,
            )
            withFixture { key, pinId ->
                val before = graph.database.workspaceItemDao().getAll().single { it.id == pinId }
                ActivityScenario.launch(HomeActivity::class.java).use { home ->
                    openDrawer(home, key)
                    openEditor(home, key)
                    setEditorText("Gallery draft")
                    click(context.getString(R.string.pin_icon_change))
                    click(context.getString(R.string.pin_icon_gallery))
                    await("The returned gallery image reaches the cropper") { findLabel(context.getString(R.string.pin_icon_crop)) != null }
                    home.recreate()
                    await("The cropper survives recreation") { findLabel(context.getString(R.string.pin_icon_crop)) != null }
                    click(context.getString(R.string.pin_icon_crop_save))
                    await("The editor draft remains available") { editor()?.text?.toString() == "Gallery draft" }
                    click(context.getString(R.string.icon_swipe_done))
                    await("The cropped icon and label are saved") {
                        runBlocking {
                            val row = graph.database.drawerAppOverrideDao().get(key.packageName, key.className, key.userSerial)
                            row != null && row.customLabel == "Gallery draft" && row.iconOverride?.let(::parsePinIconOverride) is PinIconOverride.Image
                        }
                    }
                    assertEquals(before, graph.database.workspaceItemDao().getAll().single { it.id == pinId })
                    assertEquals(1, requireNotNull(monitor).hits)
                }
            }
        } finally {
            monitor?.let(instrumentation::removeMonitor)
            image.recycle()
            uri?.let { resolver.delete(it, null, null) }
        }
    }

    @Test
    fun newGroupAddSurvivesRecreationAndOuterCancel() = runBlocking {
        withFixture { key, _ ->
            val title = "Drawer group ${UUID.randomUUID()}"
            val groups = graph.drawerGroups
            try {
                ActivityScenario.launch(HomeActivity::class.java).use { home ->
                    openDrawer(home, key)
                    openEditor(home, key)
                    setEditorText("Unconfirmed app title")
                    clickEditorLabel(context.getString(R.string.drawer_edit_new_group))
                    setFocusedEditorText(title)
                    click(context.getString(android.R.string.cancel))
                    assertTrue(groups.state.value.folders.none { it.title == title })

                    clickEditorLabel(context.getString(R.string.drawer_edit_new_group))
                    setFocusedEditorText(title)
                    home.recreate()
                    await("The new group name survives recreation") {
                        windows().any { window -> window.root?.findVisible { it.isEditable && it.text?.toString() == title } != null }
                    }
                    click(context.getString(R.string.drawer_groups_add))
                    await("Adding the group immediately stores its exact activity") {
                        groups.state.value.folders.any { it.title == title && key in it.includedApps }
                    }
                    revealEditorLabel(title)
                    await("The created group is ready for editing") { editorCheckbox(title)?.isEnabled == true }
                    home.recreate()
                    revealEditorLabel(title)
                    assertTrue(requireNotNull(editorCheckbox(title)).isChecked)
                    clickEditorLabel(title)
                    await("The existing group membership is removed immediately") {
                        groups.state.value.folders.any { it.title == title && key !in it.includedApps }
                    }
                    clickEditorLabel(title)
                    await("The existing group membership is restored immediately") {
                        groups.state.value.folders.any { it.title == title && key in it.includedApps }
                    }
                    cancelEditor()
                    assertTrue(groups.state.value.folders.any { it.title == title && key in it.includedApps })
                    assertEquals(null, graph.database.drawerAppOverrideDao().get(key.packageName, key.className, key.userSerial))
                }
            } finally {
                groups.update { current ->
                    current.folders.filter { it.title == title }
                        .fold(current) { state, folder -> state.removingFolder(folder.id) }
                }
            }
        }
    }

    @Test
    fun newTabAddPreservesKeepInAppsAfterOuterCancel() = runBlocking {
        withFixture { key, _ ->
            val title = "Drawer tab ${UUID.randomUUID()}"
            val groups = graph.drawerGroups
            try {
                ActivityScenario.launch(HomeActivity::class.java).use { home ->
                    openDrawer(home, key)
                    openEditor(home, key)
                    setEditorText("Unconfirmed tab title")
                    clickEditorLabel(context.getString(R.string.drawer_edit_new_group))
                    setFocusedEditorText(title)
                    click(context.getString(R.string.drawer_edit_tab_type))
                    click(context.getString(R.string.drawer_groups_keep_main))
                    click(context.getString(R.string.drawer_groups_add))
                    await("Adding the tab immediately stores its activity and Apps setting") {
                        groups.state.value.tabs.any { it.title == title && it.keepAppsInMain && key in it.apps }
                    }
                    cancelEditor()
                    assertTrue(groups.state.value.tabs.any { it.title == title && it.keepAppsInMain && key in it.apps })
                    assertEquals(null, graph.database.drawerAppOverrideDao().get(key.packageName, key.className, key.userSerial))
                }
            } finally {
                groups.update { current ->
                    current.tabs.filter { it.title == title }.fold(current) { state, tab -> state.removingTab(tab.id) }
                }
            }
        }
    }

    @Test
    fun firstExclusiveTabAppearsImmediatelyAndBlocksOtherTabsUntilRemoved() = runBlocking {
        withFixture { key, _ ->
            val directory = File(context.cacheDir, "drawer-edit-${UUID.randomUUID()}")
            check(directory.mkdirs())
            val groups = DrawerGroupsStore(File(directory, "groups.json"))
            val tabType = context.getString(R.string.drawer_edit_tab_type)
            val title = "Exclusive"
            val other = DrawerTab(title = "Other", keepAppsInMain = true)
            try {
                ActivityScenario.launch(HomeActivity::class.java).use { home ->
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        val parent = drawer.parent as ViewGroup
                        val index = parent.indexOfChild(drawer)
                        val params = drawer.layoutParams
                        parent.removeView(drawer)
                        drawer.groupsStore = groups
                        parent.addView(drawer, index, params)
                    }
                    openDrawer(home, key)
                    openEditor(home, key)
                    clickEditorLabel(context.getString(R.string.drawer_edit_new_group))
                    click(tabType)
                    setFocusedEditorText(title)
                    click(context.getString(R.string.drawer_groups_add))
                    await("The first tab owns the app") {
                        groups.state.value.tabs.singleOrNull()?.let { it.title == title && key in it.apps } == true
                    }
                    cancelEditor()
                    val id = groups.state.value.tabs.single().id
                    home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText("") }
                    await("The new tab is visible and the app leaves Apps without resuming Home") {
                        var shown = false
                        home.onActivity {
                            val drawer = it.findViewById<DrawerView>(R.id.drawer)
                            shown = drawer.tabBarPlacement == DrawerTabBarPlacement.TOP &&
                                drawer.findViewWithTag<View>(id)?.isShown == true && drawer.visibleApps.none { app -> app.key == key }
                        }
                        shown
                    }
                    groups.addTab(other)
                    home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText(fixtureLabel) }
                    await("Publisher search finds the exclusive app") { visible(home, key) }
                    openEditor(home, key)
                    revealEditorLabel(other.title)
                    assertFalse(requireNotNull(editorCheckbox(other.title)).isEnabled)
                    clickEditorLabel(context.getString(R.string.drawer_edit_new_group))
                    await("New tab is disabled while folder creation remains available") {
                        val root = windows().firstOrNull { it.isFocused }?.root ?: return@await false
                        val tab = root.findVisibleCurrent { it.text?.toString() == tabType }
                        generateSequence(tab) { it.parent }.firstOrNull { it.isCheckable }?.isEnabled == false &&
                            root.findVisibleCurrent { it.isEditable && it.isEnabled } != null
                    }
                    click(context.getString(android.R.string.cancel))
                    revealEditorLabel(title, backward = true)
                    clickEditorLabel(title)
                    revealEditorLabel(other.title)
                    await("Removing the exclusive membership unlocks the other tab") {
                        editorCheckbox(other.title)?.isEnabled == true
                    }
                    clickEditorLabel(other.title)
                    await("The app moves into the other tab") {
                        groups.state.value.tabs.single { it.id == other.id }.apps.contains(key)
                    }
                    cancelEditor()
                }
            } finally {
                directory.deleteRecursively()
            }
        }
    }

    @Test
    fun appsCanBeDisabledAndRestoredFromPublisherSearch() = runBlocking {
        withFixture { key, _ ->
            val groups = graph.drawerGroups
            val previous = groups.state.value.mainTabOverrides[key]
            val appsLabel = context.getString(R.string.drawer_tab_apps)
            try {
                groups.update { it.withMainTabOverride(key, true) }
                ActivityScenario.launch(HomeActivity::class.java).use { home ->
                    openDrawer(home, key)
                    openEditor(home, key)
                    setEditorText("Discarded label")
                    revealEditorLabel(appsLabel)
                    assertTrue(requireNotNull(editorCheckbox(appsLabel)).isChecked)
                    clickEditorLabel(appsLabel)
                    await("Apps was disabled for this activity") { groups.state.value.mainTabOverrides[key] == false }
                    await("The Apps checkbox is enabled again") { editorCheckbox(appsLabel)?.isEnabled == true }
                    dismissEditorOutside()
                    assertEquals(null, graph.database.drawerAppOverrideDao().get(key.packageName, key.className, key.userSerial))

                    home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText("") }
                    await("The ungrouped app is absent while browsing") { !visible(home, key) }
                    home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText(fixtureLabel) }
                    await("Publisher search still finds the app") { visible(home, key) }
                    openEditor(home, key)
                    revealEditorLabel(appsLabel)
                    assertFalse(requireNotNull(editorCheckbox(appsLabel)).isChecked)
                    clickEditorLabel(appsLabel)
                    await("Apps was restored for this activity") { groups.state.value.mainTabOverrides[key] == true }
                    cancelEditor()
                    home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText("") }
                    await("The app appears in the drawer again") { visible(home, key) }
                }
            } finally {
                groups.update { it.withMainTabOverride(key, previous) }
            }
        }
    }

    @Test
    fun conflictingGroupChangeKeepsDraftAcrossRecreationAndCanRetry() = runBlocking {
        withFixture { key, _ ->
            val groups = graph.drawerGroups
            val previous = groups.state.value.mainTabOverrides[key]
            val appsLabel = context.getString(R.string.drawer_tab_apps)
            val conflictLabel = context.getString(R.string.drawer_edit_groups_conflict)
            try {
                groups.update { it.withMainTabOverride(key, true) }
                ActivityScenario.launch(HomeActivity::class.java).use { home ->
                    openDrawer(home, key)
                    openEditor(home, key)
                    setEditorText("Unsaved group conflict title")
                    revealEditorLabel(appsLabel)
                    groups.withDiscoveryLock {
                        clickEditorLabel(appsLabel)
                        await("Membership waits for discovery to finish") { editorCheckbox(appsLabel)?.isEnabled == false }
                        assertEquals(true, groups.state.value.mainTabOverrides[key])
                        groups.update { it.withMainTabOverride(key, null) }
                    }
                    revealEditorLabel(conflictLabel)
                    assertEquals(null, groups.state.value.mainTabOverrides[key])
                    home.recreate()
                    revealEditorField()
                    await("The app title survives the group conflict and recreation") {
                        editor()?.text?.toString() == "Unsaved group conflict title"
                    }
                    revealEditorLabel(appsLabel)
                    assertFalse(requireNotNull(editorCheckbox(appsLabel)).isChecked)
                    revealEditorLabel(conflictLabel)
                    groups.update { it.withMainTabOverride(key, true) }
                    clickEditorLabel(context.getString(R.string.drawer_groups_retry))
                    await("Retry saves the pending membership after the conflict is resolved") {
                        groups.state.value.mainTabOverrides[key] == false
                    }
                    cancelEditor()
                    assertEquals(false, groups.state.value.mainTabOverrides[key])
                    assertEquals(null, graph.database.drawerAppOverrideDao().get(key.packageName, key.className, key.userSerial))
                }
            } finally {
                groups.update { it.withMainTabOverride(key, previous) }
            }
        }
    }

    private suspend fun withSystemBarPreferences(block: suspend (AppearancePreferences, SurfaceStylePreferences) -> Unit) {
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            AppearancePreferences.THEME_MODE, AppearancePreferences.PALETTE,
            AppearancePreferences.SHOW_NOTIFICATION_BAR, AppearancePreferences.TRANSPARENT_NOTIFICATION_BAR,
            AppearancePreferences.TRANSPARENT_NAVIGATION_BAR, AppearancePreferences.DARK_STATUS_ICONS,
            "style_drawer_surface",
        )
        val saved = raw.all.filterKeys { it in keys }
        try {
            raw.edit().remove(AppearancePreferences.DARK_STATUS_ICONS)
                .putBoolean(AppearancePreferences.SHOW_NOTIFICATION_BAR, true)
                .putBoolean(AppearancePreferences.TRANSPARENT_NOTIFICATION_BAR, true)
                .putBoolean(AppearancePreferences.TRANSPARENT_NAVIGATION_BAR, true).commit()
            block(AppearancePreferences(context), SurfaceStylePreferences(context))
        } finally {
            raw.edit().apply {
                keys.forEach(::remove)
                saved.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is String -> putString(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
        }
    }

    private fun statusBarIsReadable(home: ActivityScenario<HomeActivity>, darkIcons: Boolean): Boolean =
        statusBarPixels(home, darkIcons)?.let { (background, foreground, scanned) ->
            background > scanned / 2 && foreground > 12
        } == true

    private fun statusBarIsBlank(home: ActivityScenario<HomeActivity>): Boolean =
        statusBarPixels(home, false)?.let { (background, foreground, scanned) ->
            background >= scanned * 99 / 100 && foreground <= 12
        } == true

    private fun statusBarPixels(home: ActivityScenario<HomeActivity>, darkIcons: Boolean): Triple<Int, Int, Int>? {
        var height = 0
        home.onActivity { activity ->
            height = ViewCompat.getRootWindowInsets(activity.window.decorView)
                ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        }
        if (height <= 0) return null
        val image = automation.takeScreenshot() ?: return null
        return try {
            val bottom = height.coerceAtMost(image.height)
            var background = 0
            var foreground = 0
            var scanned = 0
            for (y in 0 until bottom) {
                for (x in 0 until image.width) {
                    if (x < image.width * 5 / 100 || x >= image.width * 95 / 100 ||
                        x >= image.width * 40 / 100 && x < image.width * 60 / 100) continue
                    scanned++
                    val pixel = image.getPixel(x, y)
                    val low = Color.red(pixel) < 128 && Color.green(pixel) < 128 && Color.blue(pixel) < 128
                    val high = Color.red(pixel) > 200 && Color.green(pixel) > 200 && Color.blue(pixel) > 200
                    if (if (darkIcons) high else low) background++
                    if (if (darkIcons) low else high) foreground++
                }
            }
            Triple(background, foreground, scanned)
        } finally {
            image.recycle()
        }
    }

    private suspend fun withFixture(block: suspend (AppKey, Long) -> Unit) {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val key = AppKey(instrumentation.context.packageName, DrawerEditFixtureActivity::class.java.name, serial)
        val db = graph.database
        val dao = db.drawerAppOverrideDao()
        val originalOverride = dao.get(key.packageName, key.className, key.userSerial)
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf("workspace_layout_locked", "gesture_hint_shown", DrawerPreferences.HIDDEN_APPS,
            "drawer_layout_mode", "drawer_tab_bar_placement", "drawer_remember_position")
        val originalPrefs = prefs.all.filterKeys { it in keys }
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        var pageId: Long? = null
        var pinId: Long? = null
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            prefs.edit().putBoolean("workspace_layout_locked", false).putBoolean("gesture_hint_shown", true).commit()
            DrawerPreferences(context).apply {
                hiddenApps = hiddenApps - key
                layoutMode = DrawerLayoutMode.GRID
                tabBarPlacement = DrawerTabBarPlacement.NONE
                rememberPosition = false
            }
            dao.delete(key.packageName, key.className, key.userSerial)
            await("The workspace is ready") { graph.controller.state.value.catalogueReady && graph.controller.state.value.pageIds.isNotEmpty() }
            db.withTransaction {
                val page = db.workspacePageDao().insert(WorkspacePageEntity(rank = db.workspacePageDao().getAll().last().rank + 1))
                pageId = page
                pinId = db.workspaceItemDao().insert(WorkspaceItemEntity(
                    packageName = key.packageName, className = key.className, userSerial = key.userSerial,
                    container = Container.WORKSPACE.name, cellIndex = 0, pageId = page,
                ))
            }
            graph.controller.refreshCatalogue()
            await("The instrumentation fixture is launchable") {
                graph.controller.drawerApps.value.any { it.key == key } && PopupAppActions(context).target(key) != null
            }
            block(key, requireNotNull(pinId))
        } finally {
            try {
                db.withTransaction {
                    pinId?.let { db.workspaceItemDao().deleteById(it) }
                    pageId?.let { db.workspacePageDao().deleteIfEmpty(it) }
                    if (originalOverride == null) dao.delete(key.packageName, key.className, key.userSerial) else dao.put(originalOverride)
                }
                prefs.edit().apply {
                    keys.forEach(::remove)
                    originalPrefs.forEach { (key, value) ->
                        when (value) {
                            is Boolean -> putBoolean(key, value)
                            is String -> putString(key, value)
                            is Int -> putInt(key, value)
                            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                        }
                    }
                }.commit()
            } finally {
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            }
        }
    }

    private fun openDrawer(home: ActivityScenario<HomeActivity>, key: AppKey) {
        home.onActivity { activity ->
            activity.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false)
            activity.findViewById<EditText>(R.id.drawer_search).setText(fixtureLabel)
        }
        await("The fixture appears in drawer search") { visible(home, key) }
    }

    private fun visible(home: ActivityScenario<HomeActivity>, key: AppKey): Boolean {
        var visible = false
        home.onActivity { visible = it.findViewById<DrawerView>(R.id.drawer).visibleApps.any { app -> app.key == key } }
        return visible
    }

    private fun openEditor(home: ActivityScenario<HomeActivity>, key: AppKey) {
        val edit = context.getString(R.string.icon_swipe_edit)
        await("The drawer regains window focus") {
            var focused = false
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                focused = drawer.isOpen && activity.hasWindowFocus() && drawer.hasWindowFocus()
            }
            focused
        }
        home.onActivity { activity ->
            val drawer = activity.findViewById<DrawerView>(R.id.drawer)
            WindowCompat.getInsetsController(activity.window, drawer).hide(WindowInsetsCompat.Type.ime())
        }
        await("The keyboard is hidden") {
            var hidden = false
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                hidden = ViewCompat.getRootWindowInsets(drawer)?.isVisible(WindowInsetsCompat.Type.ime()) == false
            }
            if (hidden && Build.VERSION.SDK_INT >= 34) automation.clearCache()
            hidden && automation.windows.none { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }
        // Home's onResume refresh invalidates actions issued against the previous catalogue.
        runBlocking { withTimeout(10_000) { graph.controller.catalogueForDrawerGroupConversion() } }
        instrumentation.waitForIdleSync()
        await("The drawer app is ready for actions") {
            var dispatched = false
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                if (!drawer.isOpen || drawer.profileAccessPending || !activity.hasWindowFocus() ||
                    !drawer.hasWindowFocus() || drawer.translationY != 0f || !list.isShown ||
                    !list.isLaidOut || list.isLayoutRequested || list.isComputingLayout || list.hasPendingAdapterUpdates() ||
                    ViewCompat.getRootWindowInsets(drawer)?.isVisible(WindowInsetsCompat.Type.ime()) != false
                ) return@onActivity
                val adapter = list.adapter as? DrawerAppsAdapter ?: return@onActivity
                val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App && it.app.key == key }
                if (position < 0) return@onActivity
                val app = (adapter.currentList[position] as DrawerEntry.App).app
                if (!drawer.isDrawerActionCurrent(app, drawer.drawerActionEpoch)) return@onActivity
                val item = list.findViewHolderForAdapterPosition(position)?.itemView as? AppIconView
                if (item == null || !item.getGlobalVisibleRect(Rect())) {
                    list.scrollToPosition(position)
                    return@onActivity
                }
                if (!item.isAttachedToWindow || !item.isShown || !item.isLaidOut || item.isLayoutRequested ||
                    item.popupBoundAppKey != key
                ) return@onActivity
                assertTrue("The drawer app accepted its options action",
                    item.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                dispatched = true
            }
            dispatched
        }
        await("Opening drawer app actions") { findLabel(edit) != null }
        click(edit)
        await("The drawer editor opens") { editor() != null }
    }

    private fun editor(): AccessibilityNodeInfo? = windows().firstOrNull {
        it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title)
    }?.root?.findVisibleCurrent { it.isEditable }

    private fun setEditorText(text: String) {
        await("Editing the app name") {
            val field = editor() ?: return@await false
            field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }
        await("The app name draft is visible") { editor()?.text?.toString() == text }
    }

    private fun setFocusedEditorText(text: String) {
        await("Editing the group name") {
            val root = windows().firstOrNull { it.isFocused }?.root ?: return@await false
            val field = root.findVisible { it.isEditable } ?: return@await false
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }
    }

    private fun editorLabel(label: String): AccessibilityNodeInfo? = windows()
        .firstOrNull { it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title) }
        ?.root?.findVisibleCurrent { it.text?.toString()?.equals(label, true) == true || it.contentDescription?.toString()?.equals(label, true) == true }

    private fun scrollEditor(root: AccessibilityNodeInfo?, action: Int) {
        val node = root?.findVisibleCurrent {
            it.isScrollable && it.actionList.any { item -> item.id == action }
        } ?: root?.findVisibleCurrent {
            it.actionList.any { item -> item.id == action }
        }
        node?.performAction(action, null)
    }

    private fun revealEditorLabel(label: String, backward: Boolean = false) {
        await("Revealing $label in the editor") {
            if (editorLabel(label) != null) return@await true
            val root = windows().firstOrNull { it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title) }?.root
            val action = if (backward) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            scrollEditor(root, action)
            false
        }
    }

    private fun revealEditorField() {
        await("Revealing the app name field") {
            if (editor() != null) return@await true
            val root = windows().firstOrNull {
                it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title)
            }?.root
            scrollEditor(root, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            false
        }
    }

    private fun editorCheckbox(label: String): AccessibilityNodeInfo? =
        generateSequence(editorLabel(label)) { it.parent }.firstOrNull { it.isCheckable }

    private fun clickEditorLabel(label: String) {
        revealEditorLabel(label)
        await("Clicking $label in the editor") {
            generateSequence(editorLabel(label)) { it.parent }.firstOrNull { (Build.VERSION.SDK_INT >= 34 || it.refresh()) && it.isClickable && it.isEnabled }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun dismissEditorOutside() {
        val root = requireNotNull(windows().firstOrNull {
            it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title)
        }?.root)
        val bounds = Rect()
        root.getBoundsInScreen(bounds)
        val rowBounds = Rect()
        requireNotNull(editorCheckbox(context.getString(R.string.drawer_tab_apps))).getBoundsInScreen(rowBounds)
        val x = bounds.left + 4f * context.resources.displayMetrics.density
        val y = rowBounds.exactCenterY()
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        await("The outside tap dismisses the editor") {
            windows().none { it.title?.toString() == context.getString(R.string.folder_shortcut_edit_title) }
        }
    }

    private fun cancelEditor(useAccessibilityAction: Boolean = false) {
        val title = context.getString(R.string.folder_shortcut_edit_title)
        revealEditorLabel(title, backward = true)
        if (useAccessibilityAction) {
            await("Cancelling editor with accessibility action") {
                val node = windows().firstOrNull { it.title?.toString() == title }?.root?.findVisibleCurrent { it.text?.toString() == title }
                val cancel = context.getString(android.R.string.cancel)
                val target = generateSequence(node) { it.parent }.firstOrNull { ancestor ->
                    ancestor.actionList.any { it.label?.toString() == cancel }
                }
                val action = target?.actionList?.firstOrNull { it.label?.toString() == cancel }
                action != null && target?.performAction(action.id) == true
            }
        } else {
            await("Opening editor options") {
                val node = windows().firstOrNull { it.title?.toString() == title }?.root?.findVisibleCurrent { it.text?.toString() == title }
                generateSequence(node) { it.parent }.firstOrNull { it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_LONG_CLICK } }
                    ?.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) == true
            }
            click(context.getString(android.R.string.cancel))
        }
        await("The editor closes without saving") { windows().none { it.title?.toString() == title } }
    }

    private fun click(label: String) {
        await("Clicking $label") {
            val node = findLabel(label)
            generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun findLabel(label: String): AccessibilityNodeInfo? = windows().asSequence()
        .mapNotNull { it.root }
        .filter { it.packageName?.toString() == context.packageName }
        .mapNotNull { root -> root.findVisible { it.text?.toString()?.equals(label, true) == true || it.contentDescription?.toString()?.equals(label, true) == true } }
        .firstOrNull()

    private fun windows(): List<AccessibilityWindowInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedWith(compareByDescending<AccessibilityWindowInfo> { it.isFocused }.thenByDescending { it.layer })
    }

    private fun AccessibilityNodeInfo.findVisibleCurrent(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT < 34 && !refresh()) return null
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisibleCurrent(predicate)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun await(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (predicate()) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }
}
