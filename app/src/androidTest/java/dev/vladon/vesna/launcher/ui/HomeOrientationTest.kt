package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.DockPreferences
import dev.vladon.vesna.launcher.settings.HomeOrientation
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Home screen orientation choice (#189): the shipped default is portrait,
 * and following device rotation is an explicit preference. The choice applies
 * on resume — the same path that picks up
 * a settings change without a relaunch. Home is the foreground launcher, so
 * scenario launch reuses the running instance and the resume re-read is what
 * the assertions observe.
 */
@RunWith(AndroidJUnit4::class)
class HomeOrientationTest {

    private fun preferences() =
        WorkspacePreferences(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun opaqueBackgroundBounds(view: View): Rect {
        require(view.width > 0 && view.height > 0)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val originalTint = view.backgroundTintList
        try {
            view.backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            val background = requireNotNull(view.background)
            background.setBounds(0, 0, view.width, view.height)
            background.draw(Canvas(bitmap))
            val middleY = view.height / 2
            val middleX = view.width / 2
            val left = (0 until view.width).first { Color.alpha(bitmap.getPixel(it, middleY)) != 0 }
            val right = (0 until view.width).last { Color.alpha(bitmap.getPixel(it, middleY)) != 0 }
            val top = (0 until view.height).first { Color.alpha(bitmap.getPixel(middleX, it)) != 0 }
            val bottom = (0 until view.height).last { Color.alpha(bitmap.getPixel(middleX, it)) != 0 }
            return Rect(left, top, right + 1, bottom + 1)
        } finally {
            view.backgroundTintList = originalTint
            bitmap.recycle()
        }
    }

    /** Launches (reusing the running Home) and cycles to RESUMED so the choice re-applies. */
    private fun resumedHome(): ActivityScenario<HomeActivity> {
        val scenario = ActivityScenario.launch(HomeActivity::class.java)
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        return scenario
    }

    @Test
    fun freshHomeDefaultsToPortraitAndExplicitRotationChoiceApplies() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = "home_orientation"
        val saved = raw.getString(key, null)
        val preferences = preferences()
        try {
            raw.edit().putString(key, "unknown").commit()
            assertEquals(HomeOrientation.PORTRAIT, preferences.orientation)
            raw.edit().remove(key).commit()
            assertEquals(HomeOrientation.PORTRAIT, preferences.orientation)
            resumedHome().use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(
                        "An unsaved preference defaults Home to portrait",
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                        activity.requestedOrientation,
                    )
                }
            }
            preferences.orientation = HomeOrientation.SYSTEM
            resumedHome().use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                        activity.requestedOrientation,
                    )
                }
            }
            preferences.orientation = HomeOrientation.PORTRAIT
            resumedHome().use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                        activity.requestedOrientation,
                    )
                    assertEquals(Configuration.ORIENTATION_PORTRAIT, activity.resources.configuration.orientation)
                }
            }
        } finally {
            raw.edit().putString(key, saved).commit()
        }
    }

    @Test
    fun deviceRotationUpdatesTheExistingHomeAndDockInBothDirections() {
        val preferences = preferences()
        val saved = preferences.orientation
        val savedPlacement = preferences.searchBarPlacement
        val dockPreferences = DockPreferences(InstrumentationRegistry.getInstrumentation().targetContext)
        val savedDockVisible = dockPreferences.visible
        preferences.orientation = HomeOrientation.SYSTEM
        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
        dockPreferences.visible = true
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                var originalDirection = View.LAYOUT_DIRECTION_LTR
                var originalCapacity = 0
                var originalRequested = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                var originalOrientation = Configuration.ORIENTATION_UNDEFINED
                var home: HomeActivity? = null
                var dock: DockView? = null
                fun awaitOrientation(orientation: Int) {
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var ready = false
                    while (!ready && SystemClock.uptimeMillis() < deadline) {
                        scenario.onActivity {
                            ready = it.resources.configuration.orientation == orientation &&
                                it.findViewById<DockView>(R.id.dock).landscapeRail ==
                                (orientation == Configuration.ORIENTATION_LANDSCAPE)
                        }
                        if (!ready) SystemClock.sleep(20)
                    }
                    assertTrue("Home did not apply orientation $orientation", ready)
                }
                fun awaitLandscapeSide(previous: Int? = null): Int {
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var settled: Int? = null
                    while (settled == null && SystemClock.uptimeMillis() < deadline) {
                        scenario.onActivity { activity ->
                            val content = activity.findViewById<View>(R.id.home_content)
                            val rotation = content.display?.rotation
                            val area = activity.findViewById<View>(R.id.home_dock_area)
                            val expected = if (rotation == Surface.ROTATION_270) Gravity.LEFT else Gravity.RIGHT
                            if (rotation != null && rotation != previous &&
                                content.width > content.height && area.height > 0 && area.height == content.height &&
                                activity.findViewById<DockView>(R.id.dock).landscapeRail &&
                                (area.layoutParams as FrameLayout.LayoutParams).gravity == expected
                            ) {
                                settled = rotation
                            }
                        }
                        if (settled == null) SystemClock.sleep(20)
                    }
                    assertNotNull("Landscape physical side did not settle", settled)
                    return requireNotNull(settled)
                }
                fun assertLandscapeGeometry(rotation: Int) {
                    fun checkState() {
                        repeat(2) {
                            val drawn = CountDownLatch(1)
                            scenario.onActivity { activity ->
                                val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                                root.doOnPreDraw { drawn.countDown() }
                                root.invalidate()
                            }
                            assertTrue("Landscape traversal did not complete for rotation=$rotation", drawn.await(3, TimeUnit.SECONDS))
                        }
                        scenario.onActivity { activity ->
                            val root = activity.findViewById<LauncherDragLayer>(R.id.launcher_root)
                            val content = activity.findViewById<View>(R.id.home_content)
                            val workspace = activity.findViewById<View>(R.id.workspace)
                            val area = activity.findViewById<View>(R.id.home_dock_area)
                            val controls = activity.findViewById<View>(R.id.home_controls)
                            val decoration = activity.findViewById<View>(R.id.workspace_page_decoration)
                            fun bounds(view: View) = Rect().also {
                                view.getDrawingRect(it)
                                root.offsetDescendantRectToMyCoords(view, it)
                            }
                            val workspaceBounds = bounds(workspace)
                            val areaBounds = bounds(area)
                            val controlsBounds = bounds(controls)
                            val decorationBounds = bounds(decoration)
                            val diagnostic = "rotation=$rotation direction=${content.layoutDirection} " +
                                "workspace=$workspaceBounds area=$areaBounds controls=$controlsBounds decoration=$decorationBounds"
                            assertEquals(
                                diagnostic,
                                if (rotation == Surface.ROTATION_270) areaBounds.right else areaBounds.left,
                                if (rotation == Surface.ROTATION_270) workspaceBounds.left else workspaceBounds.right,
                            )
                            assertEquals(diagnostic, workspaceBounds.left, decorationBounds.left)
                            assertEquals(diagnostic, workspaceBounds.right, decorationBounds.right)
                            assertTrue(diagnostic, kotlin.math.abs(workspaceBounds.centerX() - controlsBounds.centerX()) <= 2)
                            val dockView = activity.findViewById<DockView>(R.id.dock)
                            val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                            val dockBounds = bounds(dockView)
                            val barBounds = bounds(bar)
                            val density = content.resources.displayMetrics.density
                            val target = (48 * density + 0.5f).toInt()
                            val columnWidth = dockView.railColumnWidth
                            val availableHeight = area.height - area.paddingTop - area.paddingBottom
                            val rows = (availableHeight / target.coerceAtLeast(1)).coerceIn(1, dockView.capacity)
                            val columns = (dockView.capacity + rows - 1) / rows
                            val barParams = bar.layoutParams as LinearLayout.LayoutParams
                            val searchWidth = if (bar.visibility == View.VISIBLE) {
                                (if (barParams.width > 0) barParams.width else bar.measuredWidth) +
                                    barParams.marginStart + barParams.marginEnd
                            } else 0
                            val availableWidth = (content.width - content.paddingLeft - content.paddingRight - searchWidth).coerceAtLeast(0)
                            val expectedWidth = minOf(columns * columnWidth, availableWidth)
                            val detail = "$diagnostic placement=${preferences.searchBarPlacement} dock=$dockBounds " +
                                "search=$barBounds dockLayoutWidth=${dockView.layoutParams.width} availableHeight=$availableHeight"
                            assertEquals(detail, expectedWidth, dockView.width)
                            if (bar.isShown) {
                                assertTrue(detail, !Rect.intersects(dockBounds, barBounds))
                                val pill = opaqueBackgroundBounds(bar).apply { offset(barBounds.left, barBounds.top) }
                                val action = activity.findViewById<View>(R.id.home_search_action)
                                val assistant = activity.findViewById<View>(R.id.home_assistant)
                                fun nearDp(actual: Int, expected: Int) =
                                    kotlin.math.abs(actual - expected * density) <= 1f
                                assertTrue(detail + " pill=$pill", nearDp(pill.width(), 44))
                                assertTrue(detail, action.width >= target && action.height >= target)
                                assertTrue(detail, assistant.width >= target && assistant.height >= target)
                                val safeWidth = content.width - content.paddingLeft - content.paddingRight
                                val inset = (2 * density + 0.5f).toInt()
                                val fullMargins = (31 * density + 0.5f).toInt() + (39 * density + 0.5f).toInt() - 2 * inset
                                if (safeWidth >= 2 * target + fullMargins) {
                                    val gap = if (pill.right <= dockBounds.left) dockBounds.left - pill.right
                                        else pill.left - dockBounds.right
                                    assertTrue(detail + " pill=$pill gap=$gap", nearDp(gap, 31))
                                    if (preferences.searchBarPlacement == HomeSearchBarPlacement.BELOW_DOCK) {
                                        val outerGap = if (rotation == Surface.ROTATION_270) {
                                            pill.left - (bounds(content).left + content.paddingLeft)
                                        } else {
                                            bounds(content).right - content.paddingRight - pill.right
                                        }
                                        assertTrue(detail + " pill=$pill outerGap=$outerGap", nearDp(outerGap, 39))
                                    }
                                } else if (safeWidth >= 2 * target) {
                                    assertTrue(detail, dockView.width >= target)
                                    assertTrue(detail, bar.width >= target)
                                    assertTrue(detail, !Rect.intersects(dockBounds, barBounds))
                                }
                                assertTrue(detail + " pill=$pill", nearDp(pill.top - (areaBounds.top + area.paddingTop), 2))
                                assertTrue(detail + " pill=$pill", nearDp((areaBounds.bottom - area.paddingBottom) - pill.bottom, 2))
                            }
                            if (availableHeight >= target) {
                                val rowHeight = (dockView.height - dockView.paddingTop - dockView.paddingBottom) / rows
                                for (index in 0 until dockView.childCount) {
                                    val child = dockView.getChildAt(index)
                                    if (child is AppIconView && child.visibility == View.VISIBLE) {
                                        val childBounds = bounds(child)
                                        val row = index % rows
                                        val expectedTop = dockBounds.top + dockView.paddingTop + (rows - 1 - row) * rowHeight
                                        val expectedBottom = expectedTop + rowHeight
                                        assertTrue(detail + " slot=$childBounds", child.width >= target && child.height >= target)
                                        assertEquals(detail + " slot=$childBounds", expectedTop, childBounds.top)
                                        assertEquals(detail + " slot=$childBounds", expectedBottom, childBounds.bottom)
                                    }
                                }
                            }
                        }
                    }
                    checkState()
                    for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                        for (placement in listOf(HomeSearchBarPlacement.BELOW_DOCK, HomeSearchBarPlacement.ABOVE_DOCK, HomeSearchBarPlacement.OFF)) {
                            scenario.onActivity { activity ->
                                activity.findViewById<View>(R.id.home_content).layoutDirection = direction
                                preferences.searchBarPlacement = placement
                            }
                            checkState()
                        }
                    }
                }
                fun assertRailScales(rotation: Int) {
                    var originalScale = 1f
                    scenario.onActivity { originalScale = it.findViewById<DockView>(R.id.dock).iconScale }
                    try {
                        for ((scale, referenceWidth) in listOf(0.8f to 57f, 1f to 65.5f)) {
                            val drawn = CountDownLatch(1)
                            scenario.onActivity { activity ->
                                activity.findViewById<DockView>(R.id.dock).iconScale = scale
                                activity.applyHomeLayout(true, rotation)
                                val root = activity.findViewById<View>(R.id.launcher_root)
                                root.doOnPreDraw { drawn.countDown() }
                                root.invalidate()
                            }
                            assertTrue("Rail traversal did not complete for scale=$scale", drawn.await(3, TimeUnit.SECONDS))
                            scenario.onActivity { activity ->
                                val content = activity.findViewById<View>(R.id.home_content)
                                val area = activity.findViewById<View>(R.id.home_dock_area)
                                val dockView = activity.findViewById<DockView>(R.id.dock)
                                val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                                val density = content.resources.displayMetrics.density
                                val target = (48 * density + 0.5f).toInt()
                                val usableHeight = area.height - area.paddingTop - area.paddingBottom
                                val rows = (usableHeight / target.coerceAtLeast(1)).coerceIn(1, dockView.capacity)
                                val columns = (dockView.capacity + rows - 1) / rows
                                val params = bar.layoutParams as LinearLayout.LayoutParams
                                val searchWidth = if (bar.visibility == View.VISIBLE) {
                                    bar.width + params.marginStart + params.marginEnd
                                } else 0
                                val availableWidth = (content.width - content.paddingLeft - content.paddingRight - searchWidth).coerceAtLeast(0)
                                val expectedWidth = minOf(availableWidth.toFloat(), referenceWidth * density * columns)
                                val detail = "rotation=$rotation scale=$scale columns=$columns availableWidth=$availableWidth dockWidth=${dockView.width}"
                                assertTrue(detail, kotlin.math.abs(dockView.width - expectedWidth) <= 2f * density * columns)
                                val emptyDock = DockView(activity).apply {
                                    capacity = dockView.capacity
                                    landscapeRail = true
                                    iconScale = scale
                                    bind(emptyList())
                                }
                                val emptyWidth = emptyDock.railWidthForHeight(area.height - area.paddingTop - area.paddingBottom).coerceAtMost(availableWidth)
                                assertEquals(detail + " emptyWidth=$emptyWidth", emptyWidth, dockView.width)
                                for (index in 0 until dockView.childCount) {
                                    val child = dockView.getChildAt(index)
                                    if (child.visibility == View.VISIBLE) {
                                        assertTrue(detail + " child=$index width=${child.width}", child.width >= target)
                                    }
                                }
                            }
                        }
                    } finally {
                        scenario.onActivity { activity ->
                            activity.findViewById<DockView>(R.id.dock).iconScale = originalScale
                            activity.applyHomeLayout(true, rotation)
                        }
                    }
                }
                scenario.onActivity {
                    home = it
                    dock = it.findViewById(R.id.dock)
                    originalDirection = it.findViewById<View>(R.id.home_content).layoutDirection
                    originalCapacity = requireNotNull(dock).capacity
                    requireNotNull(dock).capacity = 5
                    originalRequested = it.requestedOrientation
                    originalOrientation = it.resources.configuration.orientation
                    it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                try {
                    awaitOrientation(Configuration.ORIENTATION_PORTRAIT)
                    var page = 0
                    scenario.onActivity {
                        val view = it.findViewById<DockView>(R.id.dock)
                        page = view.currentPage
                        it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    }
                    awaitOrientation(Configuration.ORIENTATION_LANDSCAPE)
                    val firstRotation = awaitLandscapeSide()
                    assertLandscapeGeometry(firstRotation)
                    assertRailScales(firstRotation)
                    scenario.onActivity {
                        assertSame(home, it)
                        val view = it.findViewById<DockView>(R.id.dock)
                        assertSame(dock, view)
                        assertEquals(page, view.currentPage)
                        it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                    }
                    val secondRotation = awaitLandscapeSide(firstRotation)
                    assertLandscapeGeometry(secondRotation)
                    scenario.onActivity {
                        assertSame(home, it)
                        val view = it.findViewById<DockView>(R.id.dock)
                        assertSame(dock, view)
                        assertEquals(page, view.currentPage)
                        it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                    awaitOrientation(Configuration.ORIENTATION_PORTRAIT)
                    scenario.onActivity {
                        assertSame(home, it)
                        assertSame(dock, it.findViewById<DockView>(R.id.dock))
                        assertEquals(page, requireNotNull(dock).currentPage)
                    }
                } finally {
                    scenario.onActivity {
                        it.findViewById<View>(R.id.home_content).layoutDirection = originalDirection
                        it.findViewById<DockView>(R.id.dock).capacity = originalCapacity
                        it.requestedOrientation = originalRequested
                    }
                    if (originalOrientation == Configuration.ORIENTATION_PORTRAIT ||
                        originalOrientation == Configuration.ORIENTATION_LANDSCAPE
                    ) awaitOrientation(originalOrientation)
                }
            }
        } finally {
            preferences.orientation = saved
            preferences.searchBarPlacement = savedPlacement
            dockPreferences.visible = savedDockVisible
        }
    }

    @Test
    fun landscapeSearchMarginsYieldToTouchTargetsAndRecoverOnResize() {
        val preferences = preferences()
        val savedPlacement = preferences.searchBarPlacement
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                val content = activity.findViewById<View>(R.id.home_content)
                val area = activity.findViewById<View>(R.id.home_dock_area)
                val dock = activity.findViewById<DockView>(R.id.dock)
                val action = activity.findViewById<View>(R.id.home_search_action)
                val assistant = activity.findViewById<View>(R.id.home_assistant)
                val bar = action.parent as View
                val savedDirection = content.layoutDirection
                val savedVisibility = dock.visibility
                val savedCapacity = dock.capacity
                val savedLandscape = dock.landscapeRail
                val savedRotation = content.display?.rotation
                val density = root.resources.displayMetrics.density
                fun dp(value: Int) = (value * density + 0.5f).toInt()
                fun bounds(view: View) = Rect().also {
                    view.getDrawingRect(it)
                    root.offsetDescendantRectToMyCoords(view, it)
                }
                try {
                    dock.visibility = View.VISIBLE
                    dock.capacity = 5
                    for (rotation in intArrayOf(Surface.ROTATION_90, Surface.ROTATION_270)) {
                        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                            for (placement in listOf(HomeSearchBarPlacement.ABOVE_DOCK, HomeSearchBarPlacement.BELOW_DOCK)) {
                                content.layoutDirection = direction
                                preferences.searchBarPlacement = placement
                                activity.applyHomeLayout(true, rotation)
                                for (width in intArrayOf(200, 150, 95, 40, 200)) {
                                    val rootWidth = dp(width) + content.paddingLeft + content.paddingRight
                                    val rootHeight = dp(240) + area.paddingTop + area.paddingBottom
                                    repeat(3) {
                                        // Direct traversal bypasses ViewRoot's retry of child layout requests;
                                        // forcing only the root can leave the dock area's old child measurements in place.
                                        area.requestLayout()
                                        root.requestLayout()
                                        root.measure(
                                            View.MeasureSpec.makeMeasureSpec(rootWidth, View.MeasureSpec.EXACTLY),
                                            View.MeasureSpec.makeMeasureSpec(rootHeight, View.MeasureSpec.EXACTLY),
                                        )
                                        root.layout(0, 0, rootWidth, rootHeight)
                                    }
                                    val contentBounds = bounds(content)
                                    val safeLeft = contentBounds.left + content.paddingLeft
                                    val safeRight = contentBounds.right - content.paddingRight
                                    val safeWidth = safeRight - safeLeft
                                    val target = dp(48)
                                    val inset = dp(2)
                                    val fullInner = dp(31) - inset
                                    val fullOuter = dp(39) - inset
                                    val budget = (safeWidth - 2 * target).coerceAtLeast(0)
                                    val inner = minOf(fullInner, budget)
                                    val outer = minOf(fullOuter, (budget - inner).coerceAtLeast(0))
                                    val params = bar.layoutParams as LinearLayout.LayoutParams
                                    // Deterministically check viewport bounds while rail content is scrolled.
                                    if (width == 95 && dock.width < target) dock.scrollTo(target - dock.width, dock.scrollY)
                                    val dockBounds = bounds(dock)
                                    val barBounds = bounds(bar)
                                    val searchLeft = (rotation == Surface.ROTATION_270) == (placement == HomeSearchBarPlacement.BELOW_DOCK)
                                    val detail = "rotation=$rotation direction=$direction placement=$placement width=$width safe=$safeWidth dock=$dockBounds dockScrollX=${dock.scrollX} search=$barBounds"
                                    if (width == 95 && dock.width < target) {
                                        assertTrue(detail, dock.scrollX > 0)
                                    }
                                    assertEquals(detail, if (searchLeft) outer else inner, params.leftMargin)
                                    assertEquals(detail, if (searchLeft) inner else outer, params.rightMargin)
                                    assertTrue(detail, action.width >= target && action.height >= target)
                                    assertTrue(detail, assistant.width >= target && assistant.height >= target)
                                    assertTrue(detail, !Rect.intersects(dockBounds, barBounds))
                                    assertTrue(detail, if (searchLeft) barBounds.right <= dockBounds.left else dockBounds.right <= barBounds.left)
                                    if (safeWidth >= target) {
                                        assertTrue(detail, barBounds.left >= safeLeft && barBounds.right <= safeRight)
                                        assertTrue(detail, dockBounds.left >= safeLeft && dockBounds.right <= safeRight)
                                    } else {
                                        assertEquals(detail, 0, dock.width)
                                        val clippedWidth = (minOf(barBounds.right, safeRight) - maxOf(barBounds.left, safeLeft)).coerceAtLeast(0)
                                        assertEquals(detail, safeWidth, clippedWidth)
                                    }
                                    if (safeWidth >= 2 * target) {
                                        assertTrue(detail, dock.width >= target)
                                    } else {
                                        assertEquals(detail, (safeWidth - bar.width).coerceAtLeast(0), dock.width)
                                    }
                                    if (width == 200) {
                                        assertEquals(detail, fullInner, inner)
                                        assertEquals(detail, fullOuter, outer)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    preferences.searchBarPlacement = savedPlacement
                    content.layoutDirection = savedDirection
                    dock.visibility = savedVisibility
                    dock.capacity = savedCapacity
                    activity.applyHomeLayout(savedLandscape, savedRotation)
                    root.requestLayout()
                }
            }
        }
    }

    @Test
    fun liveRotationKeepsDockPageFocusAndMovesTheSearchOutsideTheRail() {
        val preferences = preferences()
        val savedPlacement = preferences.searchBarPlacement
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
            instrumentation.waitForIdleSync()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            val rotations = listOf(
                Surface.ROTATION_90, Surface.ROTATION_270, null,
                Surface.ROTATION_0, Surface.ROTATION_180,
            )
            val directions = intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)
            val tapped = mutableListOf<AppKey>()
            var restore: (() -> Unit)? = null
            lateinit var tapInRail: (Int?, Int) -> Unit
            lateinit var afterTap: (Int?) -> Unit
            lateinit var finishGeometry: () -> Unit
            try {
                scenario.onActivity { activity ->
                    val root = activity.findViewById<View>(R.id.launcher_root)
                    val content = activity.findViewById<View>(R.id.home_content)
                    val workspace = activity.findViewById<View>(R.id.workspace)
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val area = activity.findViewById<View>(R.id.home_dock_area)
                    val controls = activity.findViewById<View>(R.id.home_controls)
                    val decoration = activity.findViewById<View>(R.id.workspace_page_decoration)
                    val action = activity.findViewById<View>(R.id.home_search_action)
                    val assistant = activity.findViewById<View>(R.id.home_assistant)
                    val bar = action.parent as LinearLayout
                    val originalConfig = Configuration(activity.resources.configuration)
                    val originalDirection = content.layoutDirection
                    val originalDockVisibility = dock.visibility
                    val originalOnAppClick = dock.onAppClick
                    val originalCapacity = dock.capacity
                    val originalPageCount = dock.pageCount
                    val originalPage = dock.currentPage
                    val originalInsets = ViewCompat.getRootWindowInsets(root)
                    val density = root.resources.displayMetrics.density
                    assertTrue(root.width > 0 && root.height > 0)
                    val portraitWidth = minOf(root.width, root.height)
                    val portraitHeight = maxOf(root.width, root.height)
                    fun dp(value: Int) = (value * density + 0.5f).toInt()
                    fun bounds(view: View): Rect = Rect().also {
                        view.getDrawingRect(it)
                        (root as android.view.ViewGroup).offsetDescendantRectToMyCoords(view, it)
                    }
                    val layoutViews = listOf(workspace, area, dock, bar, controls, decoration)
                    // Manual layout bypasses ViewRootImpl's relayout of requests made during layout.
                    fun layout(width: Int, height: Int) {
                        var previous: List<Rect>? = null
                        repeat(8) {
                            layoutViews.forEach { it.requestLayout() }
                            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                            root.layout(0, 0, width, height)
                            val current = layoutViews.map(::bounds)
                            if (current == previous && layoutViews.all {
                                    it.visibility == View.GONE || !it.isLayoutRequested
                                }) return
                            previous = current
                        }
                        throw AssertionError(
                            "Layout did not settle at ${width}x$height; geometry=$previous; " +
                                "requesting layout=${layoutViews.filter { it.visibility != View.GONE && it.isLayoutRequested }.map { it.javaClass.name }}",
                        )
                    }
                    restore = {
                        preferences.searchBarPlacement = savedPlacement
                        dock.visibility = originalDockVisibility
                        val state = VesnaApplication.graph(activity).controller.state.value
                        dock.capacity = originalCapacity
                        dock.pageCount = originalPageCount
                        dock.bind(state.dock.entries, state.folderContents, state.dock.slots)
                        dock.showPage(originalPage)
                        content.layoutDirection = originalDirection
                        activity.onConfigurationChanged(originalConfig)
                        if (originalInsets != null) activity.updateSystemBarInsets(originalInsets)
                        else ViewCompat.requestApplyInsets(root)
                        dock.onAppClick = originalOnAppClick
                    }
                    dock.onAppClick = { tapped.add(it.key) }
                    dock.visibility = View.VISIBLE
                    val pins = (1L..4L).map {
                        DockEntry.App(DockPin(it, LauncherApp(AppKey("qa.rotate$it", "Main"), "Pin $it")))
                    }
                    fun installDockFixture() {
                        dock.capacity = 2
                        dock.pageCount = 2
                        dock.bind(pins)
                        dock.showPage(1)
                        for (index in 0 until dock.childCount) {
                            val child = dock.getChildAt(index)
                            child.animate().cancel()
                            child.translationX = 0f
                            child.translationY = 0f
                        }
                    }
                    installDockFixture()
                    activity.applyHomeLayout(false)
                    layout(portraitWidth, portraitHeight)
                    val focused = dock.childAtPin(2)
                    assertNotNull(focused)
                    assertTrue(requireNotNull(focused).requestFocus())
                    val bars = Insets.of(dp(24), dp(18), dp(28), dp(20))
                    val cutout = Insets.of(dp(32), dp(10), dp(36), dp(8))
                    val safe = Insets.of(
                        maxOf(bars.left, cutout.left),
                        maxOf(bars.top, cutout.top),
                        maxOf(bars.right, cutout.right),
                        maxOf(bars.bottom, cutout.bottom),
                    )
                    activity.updateSystemBarInsets(WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.systemBars(), bars)
                        .setInsets(WindowInsetsCompat.Type.displayCutout(), cutout).build())
                    preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                    tapInRail = { rotation, direction ->
                        installDockFixture()
                        content.layoutDirection = direction
                        layout(portraitHeight, portraitWidth)
                        assertTrue(requireNotNull(dock.childAtPin(2)).requestFocus())
                        activity.applyHomeLayout(true, rotation)
                        layout(portraitHeight, portraitWidth)
                        assertTrue(dock.landscapeRail)
                        assertEquals(0, dock.paddingStart)
                        assertEquals(0, dock.paddingEnd)
                        assertEquals(1, dock.currentPage)
                        assertEquals(2, dock.pinIndexAt(dock.indexOfChild(dock.focusedChild)))
                        val dockBounds = bounds(dock)
                        val searchBounds = bounds(bar)
                        val workspaceBounds = bounds(workspace)
                        val decorationBounds = bounds(decoration)
                        val controlsBounds = bounds(controls)
                        val areaBounds = bounds(area)
                        assertEquals(workspaceBounds.left, decorationBounds.left)
                        assertEquals(workspaceBounds.right, decorationBounds.right)
                        assertEquals(workspaceBounds.bottom - safe.bottom, decorationBounds.bottom)
                        assertEquals(
                            "rotation=$rotation direction=$direction workspace=$workspaceBounds area=$areaBounds",
                            if (rotation == Surface.ROTATION_270) areaBounds.right else areaBounds.left,
                            if (rotation == Surface.ROTATION_270) workspaceBounds.left else workspaceBounds.right,
                        )
                        val workspaceParams = workspace.layoutParams as FrameLayout.LayoutParams
                        val controlsParams = controls.layoutParams as FrameLayout.LayoutParams
                        assertTrue(
                            "rotation=$rotation direction=$direction area=$areaBounds workspace=$workspaceBounds " +
                                "controls=$controlsBounds workspaceMargins=${workspaceParams.leftMargin},${workspaceParams.rightMargin} " +
                                "controlsMargins=${controlsParams.leftMargin},${controlsParams.rightMargin}",
                            kotlin.math.abs(workspaceBounds.centerX() - controlsBounds.centerX()) <= 2,
                        )
                        assertTrue(workspaceBounds.left >= safe.left && workspaceBounds.right <= portraitHeight - safe.right)
                        assertTrue(workspaceBounds.top + workspace.paddingTop >= safe.top)
                        assertTrue(dockBounds.left >= safe.left && dockBounds.right <= portraitHeight - safe.right)
                        assertTrue(dockBounds.top >= safe.top && dockBounds.bottom <= portraitWidth - safe.bottom)
                        assertTrue(searchBounds.left >= safe.left && searchBounds.right <= portraitHeight - safe.right)
                        assertTrue(searchBounds.top >= safe.top && searchBounds.bottom <= portraitWidth - safe.bottom)
                        assertTrue(action.width >= dp(48) && action.height >= dp(48))
                        assertTrue(assistant.width >= dp(48) && assistant.height >= dp(48))
                        assertTrue(action.top < assistant.top)
                        if (rotation == Surface.ROTATION_270) {
                            assertTrue(searchBounds.right <= dockBounds.left)
                            assertTrue(dockBounds.right <= workspaceBounds.left)
                        } else {
                            assertTrue(workspaceBounds.right <= dockBounds.left)
                            assertTrue(dockBounds.right <= searchBounds.left)
                        }
                        val bottom = requireNotNull(dock.childAtPin(2))
                        val top = requireNotNull(dock.childAtPin(3))
                        assertTrue(bottom.top > top.top)
                        assertEquals(0, dock.slotAtLocal((bottom.left + bottom.right) / 2f, (bottom.top + bottom.bottom) / 2f))
                        assertEquals(1, dock.slotAtLocal((top.left + top.right) / 2f, (top.top + top.bottom) / 2f))
                        val tileBounds = bounds(bottom)
                        val x = tileBounds.exactCenterX() - areaBounds.left
                        val y = tileBounds.exactCenterY() - areaBounds.top
                        val now = SystemClock.uptimeMillis()
                        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
                        val up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0)
                        val actions = mutableListOf<Int>()
                        bottom.setOnTouchListener { _, event ->
                            actions.add(event.actionMasked)
                            false
                        }
                        try {
                            assertTrue(area.dispatchTouchEvent(down))
                            assertTrue(area.dispatchTouchEvent(up))
                        } finally {
                            bottom.setOnTouchListener(null)
                            down.recycle()
                            up.recycle()
                        }
                        assertEquals(
                            "rotation=$rotation direction=$direction tile=$tileBounds area=$areaBounds " +
                                "x=$x y=$y dockScroll=${dock.scrollX},${dock.scrollY}",
                            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), actions,
                        )
                    }
                    afterTap = { rotation ->
                        preferences.searchBarPlacement = HomeSearchBarPlacement.ABOVE_DOCK
                        layout(portraitHeight, portraitWidth)
                        val above = bounds(bar)
                        val rail = bounds(dock)
                        assertTrue(
                            if (rotation == Surface.ROTATION_270) above.left >= rail.right
                            else above.right <= rail.left,
                        )
                        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                        layout(portraitHeight, portraitWidth)
                        assertTrue(action.requestFocus())
                        activity.applyHomeLayout(true, if (rotation == Surface.ROTATION_270) Surface.ROTATION_90 else Surface.ROTATION_270)
                        layout(portraitHeight, portraitWidth)
                        assertTrue(action.hasFocus())
                        assertEquals(1, dock.currentPage)
                    }
                    finishGeometry = {
                        installDockFixture()
                        dock.visibility = View.GONE
                        preferences.searchBarPlacement = HomeSearchBarPlacement.OFF
                        layout(portraitHeight, portraitWidth)
                        val expanded = bounds(workspace)
                        assertEquals(safe.left, expanded.left)
                        assertEquals(portraitHeight - safe.right, expanded.right)
                        dock.visibility = View.VISIBLE
                        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                        layout(portraitHeight, portraitWidth)
                        assertTrue(requireNotNull(dock.childAtPin(2)).requestFocus())
                        activity.applyHomeLayout(false)
                        layout(portraitWidth, portraitHeight)
                        val portraitWorkspaceBounds = bounds(workspace)
                        val portraitDecorationBounds = bounds(decoration)
                        val portraitControlsBounds = bounds(controls)
                        assertTrue(
                            "workspace=$portraitWorkspaceBounds controls=$portraitControlsBounds",
                            kotlin.math.abs(portraitWorkspaceBounds.centerX() - portraitControlsBounds.centerX()) <= 2,
                        )
                        val dockAreaBounds = bounds(activity.findViewById(R.id.home_dock_area))
                        assertEquals(portraitWorkspaceBounds.left, portraitDecorationBounds.left)
                        assertEquals(portraitWorkspaceBounds.right, portraitDecorationBounds.right)
                        assertEquals(dockAreaBounds.top, portraitDecorationBounds.bottom)
                        assertTrue(!dock.landscapeRail)
                        assertEquals(dp(10), dock.paddingStart)
                        assertEquals(1, dock.currentPage)
                        assertEquals(LinearLayout.HORIZONTAL, bar.orientation)
                        assertEquals(2, dock.pinIndexAt(dock.indexOfChild(dock.focusedChild)))
                        assertTrue(bounds(dock).top >= bounds(workspace).top)
                    }
                }
                var expectedTapCount = 0
                for (rotation in rotations) {
                    for (direction in directions) {
                        scenario.onActivity { tapInRail(rotation, direction) }
                        instrumentation.waitForIdleSync()
                        expectedTapCount++
                        scenario.onActivity {
                            val diagnostic = "rotation=$rotation direction=$direction"
                            assertEquals(diagnostic, expectedTapCount, tapped.size)
                            assertEquals(diagnostic, AppKey("qa.rotate3", "Main"), tapped.last())
                            afterTap(rotation)
                        }
                    }
                }
                scenario.onActivity { finishGeometry() }
                instrumentation.waitForIdleSync()
                assertEquals(List(rotations.size * directions.size) { AppKey("qa.rotate3", "Main") }, tapped)
            } finally {
                scenario.onActivity { restore?.invoke() }
            }
        }
    }

    @Test
    fun searchDockSpacingAndWorkspaceInsetsSurvivePlacementVisibilityAndRotation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("home_search_bar_placement", "dock_visible", "gesture_hint_shown")
        val saved = raw.all.filterKeys { it in keys }
        val preferences = WorkspacePreferences(context)
        val dockPreferences = DockPreferences(context)
        raw.edit().putBoolean("gesture_hint_shown", true).commit()
        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
        dockPreferences.visible = true

        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                fun frame() {
                    val drawn = CountDownLatch(1)
                    scenario.onActivity {
                        val root = it.findViewById<View>(R.id.launcher_root)
                        root.doOnPreDraw { drawn.countDown() }
                        root.requestLayout()
                        root.invalidate()
                    }
                    assertTrue("Home must complete a traversal", drawn.await(3, TimeUnit.SECONDS))
                }
                fun settle() {
                    repeat(2) { frame() }
                }
                fun setDockVisible(visible: Boolean) {
                    dockPreferences.visible = visible
                    scenario.moveToState(Lifecycle.State.CREATED)
                    scenario.moveToState(Lifecycle.State.RESUMED)
                    scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                    settle()
                }
                fun bounds(root: android.view.ViewGroup, view: View) =
                    Rect().also {
                        view.getDrawingRect(it)
                        root.offsetDescendantRectToMyCoords(view, it)
                    }

                var originalRequested = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                scenario.onActivity { originalRequested = it.requestedOrientation }
                fun rotate(requested: Int, expected: Int) {
                    scenario.onActivity { it.requestedOrientation = requested }
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var reached = false
                    while (!reached && SystemClock.uptimeMillis() < deadline) {
                        scenario.onActivity { reached = it.resources.configuration.orientation == expected }
                        if (!reached) SystemClock.sleep(20)
                    }
                    assertTrue("Home did not reach orientation $expected", reached)
                    settle()
                }
                try {
                    rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
                    var initialBar = Rect()
                    var initialPill = Rect()
                    var initialDock = Rect()
                    var initialInset = 0
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                        val dock = activity.findViewById<View>(R.id.dock)
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        val action = activity.findViewById<View>(R.id.home_search_action)
                        val bar = action.parent as View
                        val workspace = activity.findViewById<View>(R.id.workspace)
                        initialBar = bounds(root, bar)
                        initialPill = opaqueBackgroundBounds(bar)
                        initialDock = bounds(root, dock)
                        initialInset = workspace.paddingBottom
                        val density = activity.resources.displayMetrics.density
                        assertTrue(bar.isShown && dock.isShown)
                        assertTrue("Search must remain an accessible action", action.isClickable &&
                            action.isFocusable && !action.contentDescription.isNullOrEmpty())
                        assertTrue("Dock-to-pill gap must be 21dp: dock=$initialDock bar=$initialBar",
                            kotlin.math.abs((initialBar.top - initialDock.bottom) - 21f * density) <= 1.5f)
                        assertEquals(area.height, initialInset)
                    }

                    scenario.onActivity { preferences.searchBarPlacement = HomeSearchBarPlacement.ABOVE_DOCK }
                    settle()
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                        val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                        val dock = activity.findViewById<View>(R.id.dock)
                        assertTrue("Search must be above the dock", bounds(root, bar).bottom <= bounds(root, dock).top)
                        assertEquals(activity.findViewById<View>(R.id.home_dock_area).height,
                            activity.findViewById<View>(R.id.workspace).paddingBottom)
                        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                    }
                    settle()
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                        assertEquals(initialBar, bounds(root, activity.findViewById<View>(R.id.home_search_action).parent as View))
                        assertEquals(initialDock, bounds(root, activity.findViewById(R.id.dock)))
                        assertEquals(initialInset, activity.findViewById<View>(R.id.workspace).paddingBottom)
                    }

                    setDockVisible(false)
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                        val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        assertEquals(View.GONE, activity.findViewById<View>(R.id.dock).visibility)
                        assertEquals("Hiding the dock must not move the pill", initialBar, bounds(root, bar))
                        assertTrue("Hidden dock must not reserve its row", area.height < initialInset)
                        assertEquals(area.height, activity.findViewById<View>(R.id.workspace).paddingBottom)
                        preferences.searchBarPlacement = HomeSearchBarPlacement.OFF
                    }
                    settle()
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<View>(R.id.launcher_root)
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        val workspace = activity.findViewById<View>(R.id.workspace)
                        val insets = requireNotNull(ViewCompat.getRootWindowInsets(root))
                        val safeBottom = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
                        ).bottom
                        assertEquals(View.GONE, (activity.findViewById<View>(R.id.home_search_action).parent as View).visibility)
                        assertEquals("Neither hidden row may reserve workspace", safeBottom, workspace.paddingBottom)
                        assertEquals(safeBottom, area.height)
                        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                    }
                    settle()
                    setDockVisible(true)
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                        assertEquals(initialBar, bounds(root, activity.findViewById<View>(R.id.home_search_action).parent as View))
                        assertEquals(initialDock, bounds(root, activity.findViewById(R.id.dock)))
                        assertEquals(initialInset, activity.findViewById<View>(R.id.workspace).paddingBottom)
                        preferences.searchBarPlacement = HomeSearchBarPlacement.OFF
                    }
                    settle()
                    scenario.onActivity { activity ->
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        val workspace = activity.findViewById<View>(R.id.workspace)
                        assertTrue("Turning search off must remove its row", area.height < initialInset)
                        assertEquals(area.height, workspace.paddingBottom)
                        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                    }
                    rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                        val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                        val dock = activity.findViewById<View>(R.id.dock)
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        val workspace = activity.findViewById<View>(R.id.workspace)
                        val barBounds = bounds(root, bar)
                        val dockBounds = bounds(root, dock)
                        val areaBounds = bounds(root, area)
                        val workspaceBounds = bounds(root, workspace)
                        when ((area.layoutParams as FrameLayout.LayoutParams).gravity) {
                            Gravity.LEFT -> {
                                assertTrue("Landscape search must be outside the dock rail", barBounds.right <= dockBounds.left)
                                assertEquals(areaBounds.right, workspaceBounds.left)
                            }
                            Gravity.RIGHT -> {
                                assertTrue("Landscape search must be outside the dock rail", dockBounds.right <= barBounds.left)
                                assertEquals(areaBounds.left, workspaceBounds.right)
                            }
                            else -> throw AssertionError("Expected a landscape dock rail")
                        }
                    }
                    rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<android.view.ViewGroup>(R.id.launcher_root)
                        assertEquals("Portrait pill must return to its original bounds", initialBar,
                            bounds(root, activity.findViewById<View>(R.id.home_search_action).parent as View))
                        assertEquals("Portrait pill background must return to its original bounds", initialPill,
                            opaqueBackgroundBounds(activity.findViewById<View>(R.id.home_search_action).parent as View))
                        assertEquals(initialDock, bounds(root, activity.findViewById(R.id.dock)))
                        assertEquals(initialInset, activity.findViewById<View>(R.id.workspace).paddingBottom)
                    }
                } finally {
                    scenario.onActivity { it.requestedOrientation = originalRequested }
                }
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                for ((key, value) in saved) when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                }
            }.commit()
        }
    }

    @Test
    fun goneAndInvisibleDockAreasResolveAcrossRealTraversalInBothDirections() {
        val preferences = preferences()
        val savedPlacement = preferences.searchBarPlacement
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            var originalConfig: Configuration? = null
            var originalDirection = View.LAYOUT_DIRECTION_LTR
            var originalDockVisibility = View.VISIBLE
            var originalPagesVisibility = View.GONE

            fun nextFrame() {
                val drawn = CountDownLatch(1)
                scenario.onActivity {
                    val root = it.findViewById<View>(R.id.launcher_root)
                    root.doOnPreDraw { drawn.countDown() }
                    root.requestLayout()
                    root.invalidate()
                }
                assertTrue("Home must reach a real traversal", drawn.await(3, TimeUnit.SECONDS))
            }

            try {
                scenario.onActivity { activity ->
                    originalConfig = Configuration(activity.resources.configuration)
                    originalDirection = activity.findViewById<View>(R.id.home_content).layoutDirection
                    originalDockVisibility = activity.findViewById<DockView>(R.id.dock).visibility
                    originalPagesVisibility = activity.findViewById<View>(R.id.workspace_page_controls).visibility
                    activity.onConfigurationChanged(Configuration(requireNotNull(originalConfig)).apply {
                        orientation = Configuration.ORIENTATION_LANDSCAPE
                    })
                }
                repeat(2) { nextFrame() }

                for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    scenario.onActivity { activity ->
                        activity.findViewById<View>(R.id.home_content).layoutDirection = direction
                        activity.findViewById<DockView>(R.id.dock).visibility = View.VISIBLE
                        preferences.searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
                    }
                    repeat(2) { nextFrame() }
                    scenario.onActivity { activity ->
                        assertTrue(activity.findViewById<View>(R.id.home_dock_area).width > 0)
                        val dock = activity.findViewById<DockView>(R.id.dock)
                        val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        when ((area.layoutParams as FrameLayout.LayoutParams).gravity) {
                            Gravity.LEFT -> assertTrue(bar.right <= dock.left)
                            Gravity.RIGHT -> assertTrue(dock.right <= bar.left)
                            else -> throw AssertionError("Expected absolute left or right dock gravity")
                        }
                        dock.visibility = View.GONE
                        preferences.searchBarPlacement = HomeSearchBarPlacement.OFF
                    }
                    repeat(2) { nextFrame() }
                    scenario.onActivity { activity ->
                        val content = activity.findViewById<View>(R.id.home_content)
                        val workspace = activity.findViewById<View>(R.id.workspace)
                        val dock = activity.findViewById<DockView>(R.id.dock)
                        val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        assertEquals(View.GONE, dock.visibility)
                        assertEquals(View.GONE, bar.visibility)
                        assertEquals(0, area.width)
                        assertEquals(0, (workspace.layoutParams as FrameLayout.LayoutParams).leftMargin)
                        assertEquals(0, (workspace.layoutParams as FrameLayout.LayoutParams).rightMargin)
                        assertEquals(content.paddingLeft, workspace.left)
                        assertEquals(content.width - content.paddingRight, workspace.right)
                        dock.visibility = View.INVISIBLE
                    }
                    repeat(2) { nextFrame() }
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<View>(R.id.workspace)
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        assertTrue("An invisible dock still occupies layout space", area.width > 0)
                        if ((area.layoutParams as FrameLayout.LayoutParams).gravity == Gravity.LEFT) {
                            assertEquals(area.right, workspace.left)
                        } else {
                            assertEquals(area.left, workspace.right)
                        }
                        activity.findViewById<DockView>(R.id.dock).visibility = View.GONE
                        val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                        bar.visibility = View.INVISIBLE
                    }
                    repeat(2) { nextFrame() }
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<View>(R.id.workspace)
                        val area = activity.findViewById<View>(R.id.home_dock_area)
                        assertTrue("An invisible search bar still occupies layout space", area.width > 0)
                        if ((area.layoutParams as FrameLayout.LayoutParams).gravity == Gravity.LEFT) {
                            assertEquals(area.right, workspace.left)
                        } else {
                            assertEquals(area.left, workspace.right)
                        }
                    }
                }

                scenario.onActivity { activity ->
                    val root = activity.findViewById<View>(R.id.launcher_root)
                    val pages = activity.findViewById<View>(R.id.workspace_page_controls)
                    val workspace = activity.findViewById<View>(R.id.workspace)
                    val controls = activity.findViewById<View>(R.id.home_controls)
                    val bar = activity.findViewById<View>(R.id.home_search_action).parent as View
                    val insets = requireNotNull(ViewCompat.getRootWindowInsets(root))
                    val safeBottom = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
                    ).bottom
                    activity.findViewById<DockView>(R.id.dock).visibility = View.GONE
                    bar.visibility = View.GONE
                    pages.visibility = View.GONE
                    activity.onConfigurationChanged(Configuration(requireNotNull(originalConfig)).apply {
                        orientation = Configuration.ORIENTATION_PORTRAIT
                    })
                    activity.updateSystemBarInsets(insets)
                    assertEquals(safeBottom, workspace.paddingBottom)
                    assertEquals(safeBottom, (controls.layoutParams as FrameLayout.LayoutParams).bottomMargin)
                    pages.visibility = View.VISIBLE
                    activity.updateSystemBarInsets(insets)
                    assertEquals(safeBottom, workspace.paddingBottom)
                    pages.visibility = View.INVISIBLE
                    activity.updateSystemBarInsets(insets)
                    assertEquals(safeBottom, workspace.paddingBottom)
                }
            } finally {
                scenario.onActivity { activity ->
                    activity.findViewById<DockView>(R.id.dock).visibility = originalDockVisibility
                    activity.findViewById<View>(R.id.workspace_page_controls).visibility = originalPagesVisibility
                    preferences.searchBarPlacement = savedPlacement
                    activity.findViewById<View>(R.id.home_content).layoutDirection = originalDirection
                    originalConfig?.let { activity.onConfigurationChanged(it) }
                }
            }
        }
    }
}
