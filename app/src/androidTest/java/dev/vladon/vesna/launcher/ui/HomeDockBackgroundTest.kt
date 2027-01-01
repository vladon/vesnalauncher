package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.DockBackgroundStyle
import dev.vladon.vesna.launcher.settings.DockPreferences
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.IconCorner
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.WorkspacePadding
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.paletteColors
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.Folder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeDockBackgroundTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val dockPreferences = DockPreferences(context)
    private val workspacePreferences = WorkspacePreferences(context)
    private val appearance = AppearancePreferences(context)
    private lateinit var saved: Map<String, *>
    private val color = 0xff16b4a8.toInt()

    private fun relevant(key: String): Boolean = key.startsWith(DockPreferences.BACKGROUND_KEY_PREFIX) || key in setOf(
        "dock_visible", "gesture_hint_shown", "workspace_layout_locked",
        WorkspacePreferences.HOME_PADDING_HORIZONTAL, WorkspacePreferences.HOME_PADDING_VERTICAL,
        WorkspacePreferences.SEARCH_BAR_PLACEMENT, AppearancePreferences.THEME_MODE, AppearancePreferences.PALETTE,
    )

    @Before
    fun setUp() {
        saved = raw.all.filterKeys(::relevant)
        raw.edit().putBoolean("gesture_hint_shown", true).putBoolean("workspace_layout_locked", false).commit()
        workspacePreferences.homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE
        workspacePreferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
        dockPreferences.visible = true
        dockPreferences.backgroundStyle = DockBackgroundStyle()
        appearance.themeMode = ThemeMode.LIGHT
        appearance.palette = LauncherPalette.VESNA
    }

    @After
    fun tearDown() {
        raw.edit().apply {
            raw.all.keys.filter(::relevant).forEach { remove(it) }
            for ((key, value) in saved) when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is String -> putString(key, value)
            }
        }.commit()
    }

    @Test
    fun portraitPixelsFollowSearchPaddingInsetsAndDockVisibility() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.applyHomeLayout(false)
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                val home = activity.findViewById<ViewGroup>(R.id.home_content)
                val area = activity.findViewById<View>(R.id.home_dock_area)
                val dock = activity.findViewById<View>(R.id.dock)
                val search = activity.findViewById<View>(R.id.home_search_action)
                val nav = Insets.of(dp(root, 14), 0, dp(root, 18), dp(root, 28))
                activity.updateSystemBarInsets(insets(root, nav))
                layout(root, dp(root, 440), dp(root, 800))
                assertTransparent(home)

                dockPreferences.backgroundStyle = DockBackgroundStyle(enabled = true, color = color)
                for (placement in HomeSearchBarPlacement.entries) {
                    workspacePreferences.searchBarPlacement = placement
                    layout(root, dp(root, 440), dp(root, 800))
                    val expected = Rect(nav.left, area.top, home.width - nav.right, home.height - nav.bottom)
                    assertBackground(home, expected, color)
                    val bar = search.parent as View
                    if (placement == HomeSearchBarPlacement.OFF) {
                        assertEquals(View.GONE, bar.visibility)
                        assertEquals(area.top, area.top + dock.top)
                    } else {
                        val searchBounds = bounds(home, bar)
                        val dockBounds = bounds(home, dock)
                        assertTrue("search must be inside the painted area", expected.top <= searchBounds.top && expected.bottom >= searchBounds.bottom)
                        assertTrue(if (placement == HomeSearchBarPlacement.ABOVE_DOCK) searchBounds.bottom <= dockBounds.top else dockBounds.bottom <= searchBounds.top)
                    }
                }

                workspacePreferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                layout(root, dp(root, 440), dp(root, 800))
                val dockBefore = bounds(home, dock)
                val searchBefore = bounds(home, search)
                val base = Rect(nav.left, area.top, home.width - nav.right, home.height - nav.bottom)
                dockPreferences.backgroundStyle = dockPreferences.backgroundStyle.copy(padding = true)
                assertBackground(home, base, color)
                workspacePreferences.homePadding = WorkspacePadding.LARGE to WorkspacePadding.MEDIUM
                layout(root, dp(root, 440), dp(root, 800))
                assertEquals(dockBefore, bounds(home, dock))
                assertEquals(searchBefore, bounds(home, search))
                assertBackground(home, Rect(base.left + dp(root, 24), base.top + dp(root, 8),
                    base.right - dp(root, 24), base.bottom - dp(root, 8)), color)

                workspacePreferences.homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE
                dockPreferences.backgroundStyle = dockPreferences.backgroundStyle.copy(drawBehindNavigationBar = true)
                layout(root, dp(root, 440), dp(root, 800))
                assertEquals(dockBefore, bounds(home, dock))
                assertEquals(searchBefore, bounds(home, search))
                assertBackground(home, Rect(0, area.top, home.width, home.height), color)

                dockPreferences.backgroundStyle = dockPreferences.backgroundStyle.copy(enabled = false)
                assertTransparent(home)
                dockPreferences.backgroundStyle = dockPreferences.backgroundStyle.copy(enabled = true)
                dockPreferences.visible = false
                layout(root, dp(root, 440), dp(root, 800))
                assertEquals(View.GONE, dock.visibility)
                assertEquals(View.VISIBLE, (search.parent as View).visibility)
                assertTransparent(home)
            }
        }
    }

    @Test
    fun landscapeRailsFollowPhysicalRotationForBothLayoutDirectionsAndPlacements() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                val home = activity.findViewById<ViewGroup>(R.id.home_content)
                val area = activity.findViewById<View>(R.id.home_dock_area)
                val nav = Insets.of(dp(root, 17), 0, dp(root, 21), dp(root, 28))
                activity.updateSystemBarInsets(insets(root, nav))
                dockPreferences.backgroundStyle = DockBackgroundStyle(enabled = true, color = color)
                for (rotation in listOf(Surface.ROTATION_90, Surface.ROTATION_270)) {
                    for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                        home.layoutDirection = direction
                        for (placement in HomeSearchBarPlacement.entries) {
                            workspacePreferences.searchBarPlacement = placement
                            activity.applyHomeLayout(true, rotation)
                            layout(root, dp(root, 800), dp(root, 440))
                            val leftRail = rotation == Surface.ROTATION_270
                            val expected = Rect(if (leftRail) nav.left else area.left, dp(root, 24),
                                if (leftRail) area.right else home.width - nav.right, home.height - nav.bottom)
                            assertBackground(home, expected, color)
                            dockPreferences.backgroundStyle = dockPreferences.backgroundStyle.copy(drawBehindNavigationBar = true)
                            assertBackground(home, Rect(if (leftRail) 0 else area.left, dp(root, 24),
                                if (leftRail) area.right else home.width, home.height), color)
                            dockPreferences.backgroundStyle = dockPreferences.backgroundStyle.copy(drawBehindNavigationBar = false)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun colorsCornersAndThemeDefaultsUpdateLiveAndAfterResume() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            fun assertCurrent(palette: LauncherPalette, dark: Boolean) {
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals(palette, AppearancePreferences(activity).palette)
                    assertEquals(
                        if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO,
                        activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK,
                    )
                    activity.applyHomeLayout(false)
                    val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                    val home = activity.findViewById<ViewGroup>(R.id.home_content)
                    val area = activity.findViewById<View>(R.id.home_dock_area)
                    activity.updateSystemBarInsets(insets(root, Insets.of(0, 0, 0, dp(root, 24))))
                    layout(root, dp(root, 440), dp(root, 800))
                    val rect = Rect(0, area.top, home.width, home.height - dp(root, 24))
                    assertBackground(home, rect, expectedDefault(activity, palette, dark))
                }
            }

            scenario.onActivity { dockPreferences.backgroundStyle = DockBackgroundStyle(enabled = true) }
            assertCurrent(LauncherPalette.VESNA, dark = false)
            for (palette in listOf(LauncherPalette.SYSTEM, LauncherPalette.SUNSET, LauncherPalette.OCEAN)) {
                scenario.onActivity { appearance.palette = palette }
                assertCurrent(palette, dark = false)
            }
            scenario.onActivity { appearance.themeMode = ThemeMode.DARK }
            assertCurrent(LauncherPalette.OCEAN, dark = true)
            for (palette in listOf(LauncherPalette.VESNA, LauncherPalette.SYSTEM, LauncherPalette.OCEAN)) {
                scenario.onActivity { appearance.palette = palette }
                assertCurrent(palette, dark = true)
            }

            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                val home = activity.findViewById<ViewGroup>(R.id.home_content)
                val area = activity.findViewById<View>(R.id.home_dock_area)
                val rect = Rect(0, area.top, home.width, home.height - dp(root, 24))
                dockPreferences.backgroundStyle = DockBackgroundStyle(enabled = true, color = color, topLeft = IconCorner(percent = 100))
                val bitmap = backgroundBitmap(home)
                try {
                    assertEquals(Color.TRANSPARENT, bitmap.getPixel(rect.left, rect.top))
                    assertEquals(color, bitmap.getPixel(rect.centerX(), rect.centerY()))
                } finally {
                    bitmap.recycle()
                }
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.onActivity { dockPreferences.backgroundStyle = DockBackgroundStyle(enabled = true) }
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertCurrent(LauncherPalette.OCEAN, dark = true)
        }
    }

    @Test
    fun enabledBackgroundPreservesDockTouchesSearchFocusAndRealDropPreview() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            var restore: (() -> Unit)? = null
            var clicks = 0
            lateinit var dragAndTapSearch: () -> Unit
            lateinit var assertSearchOpened: () -> Unit
            try {
                scenario.onActivity { activity ->
                    activity.applyHomeLayout(false)
                    val root = activity.findViewById<ViewGroup>(R.id.launcher_root)
                    val home = activity.findViewById<ViewGroup>(R.id.home_content)
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val search = activity.findViewById<View>(R.id.home_search_action)
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val nav = dp(root, 28)
                    val folder = Folder(id = -7, title = "Test folder", cellIndex = 0, pageId = null, container = Container.DOCK)
                    val originalWidgetProvider = workspace.widgetViewProvider
                    val originalWidgetCanAttach = workspace.widgetCanAttach
                    val oldSearchFocusableInTouchMode = search.isFocusableInTouchMode
                    val oldPage = dock.currentPage
                    val oldClick = dock.onFolderClick
                    restore = {
                        drawer.close()
                        search.isFocusableInTouchMode = oldSearchFocusableInTouchMode
                        dock.cancelDrag()
                        dock.onFolderClick = oldClick
                        workspace.widgetViewProvider = originalWidgetProvider
                        workspace.widgetCanAttach = originalWidgetCanAttach
                        val state = VesnaApplication.graph(activity).controller.state.value
                        workspace.bind(state.grid, emptyMap())
                        workspace.bind(state.grid, state.workspaceCells, state.isDragPagePreview, state.folderContents)
                        dock.bind(state.dock.entries, state.folderContents, state.dock.slots)
                        dock.showPage(oldPage)
                    }
                    if (drawer.isOpen) drawer.close()
                    if (drawer.visibility != View.GONE) {
                        drawer.animate().cancel()
                        drawer.visibility = View.GONE
                    }
                    activity.updateSystemBarInsets(insets(root, Insets.of(0, 0, 0, nav)))
                    val widget = WidgetEntity(id = -701, appWidgetId = -702, providerPackage = "example", providerClass = "Example",
                        pageId = 1, cellIndex = 0, spanX = 2, spanY = 1)
                    workspace.widgetCanAttach = { it == widget }
                    workspace.widgetViewProvider = { View(activity) }
                    workspace.bind(GridCanvas.DEFAULT, mapOf(0 to CellContent.WidgetCell(widget)))
                    dock.onFolderClick = { clicks++ }
                    fun installDockFixture() {
                        dock.bind(listOf(DockEntry.Folder(folder)))
                        dock.showPage(0)
                        for (index in 0 until dock.childCount) {
                            dock.getChildAt(index).apply {
                                animate().cancel()
                                translationX = 0f
                                translationY = 0f
                            }
                        }
                    }
                    installDockFixture()
                    layout(root, dp(root, 440), dp(root, 800))
                    val before = listOf(bounds(home, workspace), bounds(home, dock), bounds(home, search))
                    val bottom = workspace.paddingBottom
                    val widgetCell = requireNotNull(workspace.findChildForCell(0))
                    val widgetBounds = bounds(home, widgetCell)
                    search.isFocusableInTouchMode = true
                    assertTrue(search.requestFocus())
                    dockPreferences.backgroundStyle = DockBackgroundStyle(enabled = true, color = color, drawBehindNavigationBar = true)
                    layout(root, dp(root, 440), dp(root, 800))
                    assertEquals(before, listOf(bounds(home, workspace), bounds(home, dock), bounds(home, search)))
                    assertEquals(bottom, workspace.paddingBottom)
                    assertTrue(widgetCell === workspace.findChildForCell(0))
                    assertEquals(widgetBounds, bounds(home, widgetCell))
                    assertTrue(search.hasFocus())
                    workspacePreferences.searchBarPlacement = HomeSearchBarPlacement.ABOVE_DOCK
                    layout(root, dp(root, 440), dp(root, 800))
                    assertTrue(search.hasFocus())
                    workspacePreferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                    layout(root, dp(root, 440), dp(root, 800))
                    assertTrue(search.hasFocus())
                    val tile = dock.getChildAt(0)
                    val tileBounds = bounds(root, tile)
                    val actions = mutableListOf<Int>()
                    tile.setOnTouchListener { _, event ->
                        actions.add(event.actionMasked)
                        false
                    }
                    try {
                        touch(root, MotionEvent.ACTION_DOWN, tileBounds.exactCenterX(), tileBounds.exactCenterY())
                        touch(root, MotionEvent.ACTION_UP, tileBounds.exactCenterX(), tileBounds.exactCenterY())
                    } finally {
                        tile.setOnTouchListener(null)
                    }
                    assertEquals("background must not intercept dock input", listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), actions)
                    dragAndTapSearch = {
                        activity.updateSystemBarInsets(insets(root, Insets.of(0, 0, 0, nav)))
                        installDockFixture()
                        layout(root, dp(root, 440), dp(root, 800))
                        val source = dock.getChildAt(0)
                        val sourceBounds = bounds(root, source)
                        val probeX = source.left + source.width / 8
                        val probeY = source.top + source.height / 2
                        touch(root, MotionEvent.ACTION_DOWN, sourceBounds.exactCenterX(), sourceBounds.exactCenterY())
                        assertTrue(source.performLongClick(source.width / 2f, source.height / 2f))
                        val beforeHighlight = dockPixel(dock, probeX, probeY)
                        val dockBounds = bounds(root, dock)
                        touch(root, MotionEvent.ACTION_MOVE, (dockBounds.left + probeX).toFloat(), (dockBounds.top + probeY).toFloat())
                        assertNotEquals("a real dock drag must show its drop preview", beforeHighlight, dockPixel(dock, probeX, probeY))
                        touch(root, MotionEvent.ACTION_MOVE, (dockBounds.left + probeX).toFloat(), root.height - nav / 2f)
                        assertEquals("drawing behind navigation must not turn it into a drop target", beforeHighlight, dockPixel(dock, probeX, probeY))
                        touch(root, MotionEvent.ACTION_CANCEL, (dockBounds.left + probeX).toFloat(), root.height - nav / 2f)
                        val searchBounds = bounds(root, search)
                        touch(root, MotionEvent.ACTION_DOWN, searchBounds.exactCenterX(), searchBounds.exactCenterY())
                        touch(root, MotionEvent.ACTION_UP, searchBounds.exactCenterX(), searchBounds.exactCenterY())
                    }
                    assertSearchOpened = {
                        assertTrue(drawer.isSearchOpen)
                        assertTrue(drawer.findViewById<EditText>(R.id.drawer_search).hasFocus())
                    }
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    assertEquals("dock tap must invoke its action after the posted click", 1, clicks)
                    dragAndTapSearch()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { assertSearchOpened() }
            } finally {
                scenario.onActivity { restore?.invoke() }
            }
        }
    }

    private fun expectedDefault(context: Context, palette: LauncherPalette, dark: Boolean): Int =
        context.paletteColors(palette).scheme(dark).surfaceContainerHigh.toArgb()

    private fun dp(view: View, value: Int): Int = (value * view.resources.displayMetrics.density + 0.5f).toInt()

    private fun insets(view: View, navigation: Insets): WindowInsetsCompat = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, dp(view, 24), 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), navigation)
        .setVisible(WindowInsetsCompat.Type.statusBars(), true)
        .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
        .build()

    private fun layout(root: ViewGroup, width: Int, height: Int) {
        repeat(5) {
            root.requestLayout()
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, width, height)
        }
    }

    private fun bounds(parent: ViewGroup, child: View): Rect = Rect(0, 0, child.width, child.height).also {
        parent.offsetDescendantRectToMyCoords(child, it)
    }

    private fun backgroundBitmap(home: View): Bitmap {
        val bitmap = Bitmap.createBitmap(home.width, home.height, Bitmap.Config.ARGB_8888)
        home.draw(Canvas(bitmap))
        bitmap.eraseColor(Color.TRANSPARENT)
        home.background.draw(Canvas(bitmap))
        return bitmap
    }

    private fun assertBackground(home: View, rect: Rect, expectedColor: Int) {
        assertTrue("invalid expected bounds: $rect", rect.width() > 0 && rect.height() > 0)
        val rendered = Bitmap.createBitmap(home.width, home.height, Bitmap.Config.ARGB_8888)
        try {
            home.draw(Canvas(rendered))
            assertTrue("expected background color at a rendered corner of $rect", listOf(
                rect.left to rect.top, rect.right - 1 to rect.top,
                rect.left to rect.bottom - 1, rect.right - 1 to rect.bottom - 1,
            ).any { (x, y) -> rendered.getPixel(x, y) == expectedColor })
        } finally {
            rendered.recycle()
        }
        val bitmap = backgroundBitmap(home)
        try {
            for ((x, y) in listOf(rect.left to rect.top, rect.right - 1 to rect.top,
                rect.left to rect.bottom - 1, rect.right - 1 to rect.bottom - 1, rect.centerX() to rect.centerY())) {
                assertEquals("inside $rect at $x,$y", expectedColor, bitmap.getPixel(x, y))
            }
            if (rect.left > 0) assertEquals(Color.TRANSPARENT, bitmap.getPixel(rect.left - 1, rect.centerY()))
            if (rect.right < bitmap.width) assertEquals(Color.TRANSPARENT, bitmap.getPixel(rect.right, rect.centerY()))
            if (rect.top > 0) assertEquals(Color.TRANSPARENT, bitmap.getPixel(rect.centerX(), rect.top - 1))
            if (rect.bottom < bitmap.height) assertEquals(Color.TRANSPARENT, bitmap.getPixel(rect.centerX(), rect.bottom))
        } finally {
            bitmap.recycle()
        }
    }

    private fun assertTransparent(home: View) {
        val bitmap = backgroundBitmap(home)
        try {
            val row = IntArray(bitmap.width)
            for (y in 0 until bitmap.height) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                assertFalse(row.any { Color.alpha(it) != 0 })
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun dockPixel(dock: DockView, x: Int, y: Int): Int {
        val bitmap = Bitmap.createBitmap(dock.width, dock.height, Bitmap.Config.ARGB_8888)
        return try {
            dock.draw(Canvas(bitmap))
            bitmap.getPixel(x, y)
        } finally {
            bitmap.recycle()
        }
    }

    private var downTime = 0L

    private fun touch(root: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        val event = MotionEvent.obtain(downTime, now, action, x, y, 0)
        try {
            assertTrue(root.dispatchTouchEvent(event))
        } finally {
            event.recycle()
        }
    }
}
