package dev.vladon.vesna.launcher.settings

import android.app.BroadcastOptions
import android.app.UiAutomation
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.TestWallpaperService
import dev.vladon.vesna.launcher.ui.TestWallpaperServiceBase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WallpaperPreviewCompositionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation: UiAutomation get() = instrumentation.uiAutomation
    private val testPackage = instrumentation.context.packageName
    private val density get() = context.resources.displayMetrics.density

    @Test
    fun wallpaperPreviewClearsPixelsFromThePreviousOpaquePage() {
        val bitmap = ImageBitmap(12, 10)
        val canvas = Canvas(bitmap)
        val scope = CanvasDrawScope()
        scope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(12f, 10f)) {
            drawRect(ComposeColor.Blue, topLeft = Offset.Zero, size = Size(12f, 10f))
            drawWallpaperPreviewMask(ComposeColor.Red, ComposeRect(2f, 3f, 8f, 7f))
        }

        val pixels = bitmap.toPixelMap()
        for (y in 0 until 10) {
            for (x in 0 until 12) {
                val expected = if (x in 2 until 8 && y in 3 until 7) {
                    ComposeColor.Transparent
                } else {
                    ComposeColor.Red
                }
                assertEquals("Pixel at ($x, $y)", expected, pixels[x, y])
            }
        }
    }

    @Test
    fun liveWallpaperIsCompositedOnlyInPreviewAndNeverReceivesSettingsTouches() {
        assumeTrue("The no-wallpaper-touch compositor path requires API 34+", Build.VERSION.SDK_INT >= 34)
        assertFixtureSelected()

        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val hadMode = prefs.contains("folder_mode")
        val oldMode = prefs.getString("folder_mode", null)
        assertTrue(prefs.edit().putString("folder_mode", FolderMode.WINDOW.name).commit())
        try {
            ActivityScenario.launch<SettingsActivity>(Intent(context, SettingsActivity::class.java)).use { scenario ->
                verifyFixtureReportsTouches(scenario)
                FixtureMonitor().use { monitor ->
                    monitor.start()
                    waitForDirectory()
                    assertOpaquePage(scenario, monitor, "Settings directory")

                    scrollToAndTap(scenario, R.string.settings_directory_folders)
                    waitForNode(R.string.folder_icon_size)
                    assertPreviewWindow(scenario)
                    monitor.checkpoint()
                    val folderProbe = assertCompositedFrames(
                        scenario, monitor, R.string.settings_directory_folders, R.string.settings_section_layout,
                    )
                    tap(scenario, folderProbe.centerX(), folderProbe.centerY())
                    monitor.checkpoint()

                    scrollToAndTap(scenario, R.string.folder_icon_appearance)
                    waitForNode(R.string.folder_back)
                    waitForNode(R.string.folder_icon_layout)
                    assertPreviewWindow(scenario)
                    val iconProbe = assertCompositedFrames(
                        scenario, monitor, R.string.folder_icon_appearance, R.string.folder_icon_layout,
                    )
                    tap(scenario, iconProbe.centerX(), iconProbe.centerY())
                    monitor.checkpoint()

                    scenario.recreate()
                    waitForNode(R.string.folder_icon_layout)
                    assertPreviewWindow(scenario)
                    val recreatedProbe = assertCompositedFrames(scenario, monitor, R.string.folder_icon_appearance, R.string.folder_icon_layout)
                    tap(scenario, recreatedProbe.centerX(), recreatedProbe.centerY())
                    monitor.checkpoint()

                    var initialRequest = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    var initialOrientation = Configuration.ORIENTATION_UNDEFINED
                    scenario.onActivity {
                        initialRequest = it.requestedOrientation
                        initialOrientation = it.resources.configuration.orientation
                    }
                    assertTrue("Display must have a portrait or landscape configuration", initialOrientation == Configuration.ORIENTATION_PORTRAIT || initialOrientation == Configuration.ORIENTATION_LANDSCAPE)
                    val rotated = if (initialOrientation == Configuration.ORIENTATION_PORTRAIT) {
                        Configuration.ORIENTATION_LANDSCAPE
                    } else {
                        Configuration.ORIENTATION_PORTRAIT
                    }
                    try {
                        scenario.onActivity {
                            it.requestedOrientation = if (rotated == Configuration.ORIENTATION_LANDSCAPE) {
                                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            }
                        }
                        assertTrue("Activity did not rotate", eventually {
                            var matches = false
                            scenario.onActivity { matches = it.resources.configuration.orientation == rotated }
                            matches && findNode(context.getString(R.string.folder_icon_layout)) != null
                        })
                        assertPreviewWindow(scenario)
                        val rotatedProbe = assertCompositedFrames(
                            scenario, monitor, R.string.folder_icon_appearance, R.string.folder_icon_layout,
                        )
                        tap(scenario, rotatedProbe.centerX(), rotatedProbe.centerY())
                        monitor.checkpoint()

                        tapNode(scenario, R.string.folder_back)
                        waitForNode(R.string.folder_icon_size)
                        monitor.checkpoint()
                        scrollToAndTap(scenario, R.string.folder_colors)
                        waitForNode(R.string.settings_style_surface)
                        assertOpaquePage(scenario, monitor, "Folder colors")
                        tapNode(scenario, R.string.settings_style_back)
                        waitForNode(R.string.folder_icon_size)
                        assertPreviewWindow(scenario)
                        tapNode(scenario, R.string.settings_back_to_root)
                        waitForDirectory()
                        assertOpaquePage(scenario, monitor, "Restored Settings directory")
                    } finally {
                        scenario.onActivity { it.requestedOrientation = initialRequest }
                    }
                    assertTrue("Activity did not restore its initial orientation and Settings directory", eventually {
                        var matches = false
                        scenario.onActivity { matches = it.resources.configuration.orientation == initialOrientation }
                        matches && automation.rootInActiveWindow?.findVisible { it.isEditable } != null
                    })
                    scrollToAndTap(scenario, R.string.settings_tab_search)
                    waitForNode(R.string.search_settings_mode)
                    assertPreviewWindow(scenario)
                    val searchProbe = assertCompositedFrames(
                        scenario, monitor, R.string.settings_tab_search, R.string.settings_section_layout,
                    )
                    tap(scenario, searchProbe.centerX(), searchProbe.centerY())
                    monitor.checkpoint()
                    tapNode(scenario, R.string.settings_back_to_root)
                    waitForDirectory()
                    assertOpaquePage(scenario, monitor, "Restored Settings directory after Search")
                    monitor.checkpoint()
                }
            }
        } finally {
            val edit = prefs.edit()
            if (hadMode) edit.putString("folder_mode", oldMode) else edit.remove("folder_mode")
            assertTrue("Could not restore folder mode", edit.commit())
        }
    }

    @Test
    fun coldDeepLinksCompositeLiveWallpaperWithoutForwardingTouches() {
        assumeTrue("The no-wallpaper-touch compositor path requires API 34+", Build.VERSION.SDK_INT >= 34)
        assertFixtureSelected()

        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val hadMode = prefs.contains("folder_mode")
        val oldMode = prefs.getString("folder_mode", null)
        assertTrue(prefs.edit().putString("folder_mode", FolderMode.WINDOW.name).commit())
        try {
            val links = listOf(
                Triple("/folders", R.string.folder_icon_size, R.string.settings_directory_folders),
                Triple("/search", R.string.search_settings_mode, R.string.settings_tab_search),
                Triple("/home-screen/dock", R.string.settings_show_dock, R.string.settings_section_dock),
            )
            for ((path, control, title) in links) {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings$path"), context, SettingsActivity::class.java)
                ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                    FixtureMonitor().use { monitor ->
                        monitor.start()
                        waitForNode(control)
                        assertPreviewWindow(scenario)
                        val probe = assertCompositedFrames(scenario, monitor, title, R.string.settings_section_layout)
                        tap(scenario, probe.centerX(), probe.centerY())
                        monitor.checkpoint()
                    }
                }
            }
        } finally {
            val edit = prefs.edit()
            if (hadMode) edit.putString("folder_mode", oldMode) else edit.remove("folder_mode")
            assertTrue("Could not restore folder mode", edit.commit())
        }
    }

    private data class PreviewWindowSnapshot(val window: Window, val flags: Int, val format: Int, val touches: Boolean)

    private fun verifyFixtureReportsTouches(scenario: ActivityScenario<SettingsActivity>) {
        FixtureMonitor().use { monitor ->
            monitor.start()
            waitForDirectory()
            scrollToAndTap(scenario, R.string.settings_directory_folders)
            waitForNode(R.string.folder_icon_size)
            assertPreviewWindow(scenario)
            monitor.verifyFrameNonceGuard()
            monitor.resumeAnimation()
            val probe = assertCompositedFrames(
                scenario, monitor, R.string.settings_directory_folders, R.string.settings_section_layout,
            )
            var snapshot: PreviewWindowSnapshot? = null
            var positiveTouches = 0
            try {
                scenario.onActivity { activity ->
                    assertFixtureSelected()
                    val window = activity.window
                    val attributes = window.attributes
                    snapshot = PreviewWindowSnapshot(
                        window, attributes.flags, attributes.format,
                        attributes.areWallpaperTouchEventsEnabled(),
                    )
                    assertFalse("Wallpaper touch events should initially be disabled", snapshot!!.touches)
                    attributes.setWallpaperTouchEventsEnabled(true)
                    window.attributes = attributes
                }
                awaitWindowFrame(scenario)
                tap(scenario, probe.centerX(), probe.centerY())
                positiveTouches = monitor.expectTouch()
            } finally {
                snapshot?.let { saved ->
                    scenario.onActivity { activity ->
                        val currentWindow = activity.window
                        if (currentWindow === saved.window) {
                            val attributes = saved.window.attributes
                            attributes.flags = saved.flags
                            attributes.format = saved.format
                            attributes.setWallpaperTouchEventsEnabled(saved.touches)
                            saved.window.attributes = attributes
                        } else {
                            // The destroyed activity disposes its own preview session.
                            val currentAttributes = currentWindow.attributes
                            if (currentAttributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0) {
                                currentAttributes.setWallpaperTouchEventsEnabled(false)
                                currentWindow.attributes = currentAttributes
                            }
                        }
                    }
                }
            }
            awaitWindowFrame(scenario)
            tap(scenario, probe.centerX(), probe.centerY())
            monitor.expectTouchCountUnchanged(positiveTouches)
            tapNode(scenario, R.string.settings_back_to_root)
            waitForDirectory()
            monitor.expectTouchCountUnchanged(positiveTouches)
        }
    }

    private fun assertFixtureSelected() {
        val expected = ComponentName(testPackage, TestWallpaperService::class.java.name)
        val wallpaper = WallpaperManager.getInstance(context)
        assertTrue("Wallpaper is unsupported on this device", wallpaper.isWallpaperSupported)
        assertEquals(
            "Select the disposable test wallpaper for the home screen before running this test; no touch was injected",
            expected,
            wallpaper.wallpaperInfo?.component,
        )
    }

    private fun assertPreviewWindow(scenario: ActivityScenario<SettingsActivity>) {
        assertTrue("The API 34+ folder compositor window is unavailable", eventually {
            var active = false
            scenario.onActivity { activity ->
                val window = activity.window
                active = window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0 &&
                    !window.attributes.areWallpaperTouchEventsEnabled() && window.decorView.background?.alpha == 0
            }
            active
        })
    }

    private fun assertOpaquePage(scenario: ActivityScenario<SettingsActivity>, monitor: FixtureMonitor, name: String) {
        assertTrue("$name did not restore the opaque settings window", eventually {
            var opaque = false
            scenario.onActivity { activity ->
                val window = activity.window
                var drawable = window.decorView.background
                while (drawable is InsetDrawable) drawable = drawable.drawable
                val background = drawable as? ColorDrawable
                opaque = window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER == 0 &&
                    background != null && background.alpha == 255 && Color.alpha(background.color) == 255
            }
            opaque
        })
        val first = requireNotNull(automation.takeScreenshot()) { "$name display screenshot unavailable" }
        try {
            monitor.checkpoint()
            val second = requireNotNull(automation.takeScreenshot()) { "$name display screenshot unavailable" }
            try {
                assertNoChangingWallpaperOutside(first, second, Rect(), name)
            } finally {
                second.recycle()
            }
        } finally {
            first.recycle()
        }
    }

    private data class PreviewGeometry(val allowed: Rect, val probe: Rect)
    private data class PreviewFrame(val bitmap: Bitmap, val geometry: PreviewGeometry)
    private data class GeometryReading(val geometry: PreviewGeometry?, val detail: String)
    private data class ProbeColors(val kind: Int, val cyan: Int, val pink: Int, val count: Int, val centerPixel: String)

    private fun assertCompositedFrames(scenario: ActivityScenario<SettingsActivity>, monitor: FixtureMonitor, title: Int, section: Int): Rect {
        val firstStatus = monitor.checkpoint()
        assertTrue("The selected wallpaper has no visible non-preview engine", eventually {
            monitor.current()?.visible == true
        })
        var first: PreviewFrame? = null
        var second: PreviewFrame? = null
        var matched = false
        var mismatch = ""
        try {
            for (attempt in 1..3) {
                first?.bitmap?.recycle()
                second?.bitmap?.recycle()
                first = null
                second = null
                monitor.renderFrame(TestWallpaperServiceBase.CYAN)
                first = captureFixtureFrame(scenario, monitor, title, section, TestWallpaperServiceBase.CYAN)
                monitor.renderFrame(TestWallpaperServiceBase.PINK)
                second = captureFixtureFrame(scenario, monitor, title, section, TestWallpaperServiceBase.PINK)
                val cyan = requireNotNull(first)
                val pink = requireNotNull(second)
                if (cyan.geometry == pink.geometry && cyan.bitmap.width == pink.bitmap.width && cyan.bitmap.height == pink.bitmap.height) {
                    matched = true
                    break
                }
                mismatch = "cyan=${cyan.geometry} ${cyan.bitmap.width}x${cyan.bitmap.height}, pink=${pink.geometry} ${pink.bitmap.width}x${pink.bitmap.height}"
            }
            assertTrue("Preview geometry changed between commanded frames: $mismatch", matched)
            val cyan = requireNotNull(first)
            val pink = requireNotNull(second)
            assertNoChangingWallpaperOutside(cyan.bitmap, pink.bitmap, cyan.geometry.allowed, "${context.getString(title)} preview chrome and insets")
            val after = monitor.checkpoint()
            assertTrue("Wallpaper engine did not produce new frames", after.frames > firstStatus.frames)
            monitor.resumeAnimation()
            return Rect(cyan.geometry.probe)
        } finally {
            first?.bitmap?.recycle()
            second?.bitmap?.recycle()
        }
    }

    private fun captureFixtureFrame(scenario: ActivityScenario<SettingsActivity>, monitor: FixtureMonitor, title: Int, section: Int, color: Int): PreviewFrame {
        var result: PreviewFrame? = null
        var screenshots = 0
        var missingScreenshots = 0
        var missingGeometry = 0
        val kinds = IntArray(3)
        var lastGeometry = "not measured"
        var lastColors: ProbeColors? = null
        val found = eventually(10_000) {
            val bitmap = automation.takeScreenshot()
            if (bitmap == null) {
                missingScreenshots++
                false
            } else {
                var retained = false
                try {
                    screenshots++
                    val reading = previewGeometry(scenario, bitmap, title, section)
                    lastGeometry = reading.detail
                    val geometry = reading.geometry
                    if (geometry == null) {
                        missingGeometry++
                        false
                    } else {
                        val colors = fixtureColorIn(bitmap, geometry.probe)
                        lastColors = colors
                        kinds[colors.kind + 1]++
                        if (colors.kind == color) {
                            result = PreviewFrame(bitmap, geometry)
                            retained = true
                            true
                        } else {
                            false
                        }
                    }
                } finally {
                    if (!retained) bitmap.recycle()
                }
            }
        }
        assertTrue(
            "Requested frame $color did not appear in the measured display preview; screenshots=$screenshots missingScreenshots=$missingScreenshots missingGeometry=$missingGeometry pink/mixed/cyan=${kinds.toList()} lastColors=$lastColors lastGeometry=$lastGeometry status=${monitor.current()}",
            found,
        )
        return requireNotNull(result)
    }

    private fun previewGeometry(scenario: ActivityScenario<SettingsActivity>, bitmap: Bitmap, title: Int, section: Int): GeometryReading {
        val back = when (title) {
            R.string.folder_icon_appearance -> R.string.folder_back
            R.string.settings_section_dock -> R.string.settings_dock_back_to_home
            else -> R.string.settings_back_to_root
        }
        val titleLabel = context.getString(title)
        val sectionLabel = context.getString(section)
        val backLabel = context.getString(back)
        val root = automation.rootInActiveWindow
        fun bounds(label: String): Rect? = root?.findVisible {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }?.let(::nodeBounds)
        val titleNode = root?.findVisible {
            it.text?.toString() == titleLabel || it.contentDescription?.toString() == titleLabel
        }
        val titleBounds = titleNode?.let(::nodeBounds)
        val sectionBounds = bounds(sectionLabel)
        val backBounds = bounds(backLabel)
        var insets: android.graphics.Insets? = null
        var layoutDirection = View.LAYOUT_DIRECTION_LTR
        scenario.onActivity { activity ->
            layoutDirection = activity.resources.configuration.layoutDirection
            insets = activity.window.decorView.rootWindowInsets?.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
            )
        }
        val detail = "display=${bitmap.width}x${bitmap.height} density=$density direction=$layoutDirection rootPackage=${root?.packageName} title='$titleLabel' bounds=$titleBounds titleDescription=${titleNode?.contentDescription} section='$sectionLabel' bounds=$sectionBounds back='$backLabel' bounds=$backBounds insets=$insets"
        fun invalid(reason: String) = GeometryReading(null, "$detail; $reason")
        if (titleBounds == null || sectionBounds == null || backBounds == null) return invalid("missing selector")
        if (titleBounds.isEmpty || sectionBounds.isEmpty || backBounds.isEmpty) return invalid("empty selector bounds")
        val bars = insets ?: return invalid("insets unavailable")
        val availableWidth = bitmap.width - bars.left - bars.right
        if (availableWidth <= 0) return invalid("invalid available width=$availableWidth")
        val columnWidth = minOf(availableWidth, dp(560))
        val left = bars.left + (availableWidth - columnWidth) / 2
        val top = backBounds.centerY() + dp(32)
        val bottom = sectionBounds.top - dp(12)
        if (columnWidth <= 0 || top < bars.top || bottom > bitmap.height - bars.bottom || top >= bottom ||
            titleBounds.centerY() !in backBounds.top..backBounds.bottom
        ) return invalid("invalid geometry: columnWidth=$columnWidth left=$left top=$top bottom=$bottom")
        val tolerance = dp(2)
        val allowed = Rect(
            (left - tolerance).coerceAtLeast(0), (top - tolerance).coerceAtLeast(0),
            (left + columnWidth + tolerance).coerceAtMost(bitmap.width), (bottom + tolerance).coerceAtMost(bitmap.height),
        )
        val centerY = when (title) {
            R.string.settings_tab_search -> bottom - dp(24)
            R.string.settings_section_dock -> top + dp(20)
            else -> (top + bottom) / 2
        }
        val probeStart = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) .80f else .08f
        val probeEnd = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) .92f else .20f
        val probe = Rect(
            left + (columnWidth * probeStart).roundToInt(), centerY - dp(4),
            left + (columnWidth * probeEnd).roundToInt(), centerY + dp(4),
        )
        if (probe.isEmpty || !allowed.contains(probe)) return invalid("invalid probe=$probe allowed=$allowed")
        return GeometryReading(PreviewGeometry(allowed, probe), "$detail; allowed=$allowed probe=$probe")
    }

    private fun fixtureColorIn(bitmap: Bitmap, bounds: Rect): ProbeColors {
        val step = dp(2).coerceAtLeast(1)
        var cyan = 0
        var pink = 0
        var count = 0
        for (y in bounds.top until bounds.bottom step step) for (x in bounds.left until bounds.right step step) {
            when (fixtureColor(bitmap.getPixel(x, y))) {
                1 -> cyan++
                -1 -> pink++
            }
            count++
        }
        val kind = when {
            count > 0 && cyan * 10 >= count * 8 -> 1
            count > 0 && pink * 10 >= count * 8 -> -1
            else -> 0
        }
        val centerPixel = "#" + Integer.toHexString(bitmap.getPixel(bounds.centerX(), bounds.centerY())).padStart(8, '0')
        return ProbeColors(kind, cyan, pink, count, centerPixel)
    }

    private fun fixtureColor(color: Int): Int {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return when {
            r < 80 && g > 130 && b > 130 && g - r > 80 && b - r > 80 -> 1
            g < 80 && r > 130 && b > 110 && r - g > 80 && b - g > 80 -> -1
            else -> 0
        }
    }

    private fun assertNoChangingWallpaperOutside(first: Bitmap, second: Bitmap, allowed: Rect, label: String) {
        assertEquals("$label screenshot width changed", first.width, second.width)
        assertEquals("$label screenshot height changed", first.height, second.height)
        val firstRow = IntArray(first.width)
        val secondRow = IntArray(second.width)
        var samples = 0
        var leaks = 0
        for (y in 0 until first.height) {
            first.getPixels(firstRow, 0, first.width, 0, y, first.width, 1)
            second.getPixels(secondRow, 0, second.width, 0, y, second.width, 1)
            for (x in 0 until first.width) {
                if (!allowed.contains(x, y)) {
                    samples++
                    val a = fixtureColor(firstRow[x])
                    if (a != 0 && fixtureColor(secondRow[x]) == -a) leaks++
                }
            }
        }
        assertTrue("$label was not sampled", samples > 100)
        assertEquals("$label exposed changing wallpaper in $leaks display pixels", 0, leaks)
    }

    private fun waitForDirectory() {
        assertTrue("Settings directory search is unavailable", eventually {
            automation.rootInActiveWindow?.findVisible { it.isEditable } != null
        })
    }

    private fun waitForNode(label: Int) {
        assertTrue("Missing settings selector: ${context.getString(label)}", eventually {
            findNode(context.getString(label)) != null
        })
    }

    private fun findNode(label: String): AccessibilityNodeInfo? = automation.rootInActiveWindow?.findVisible {
        it.text?.toString() == label || it.contentDescription?.toString() == label
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.findAllVisible(predicate: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        if (isVisibleToUser && predicate(this)) result.add(this)
        for (index in 0 until childCount) getChild(index)?.let { result.addAll(it.findAllVisible(predicate)) }
        return result
    }

    private fun nodeBounds(node: AccessibilityNodeInfo): Rect = Rect().also(node::getBoundsInScreen)

    private fun tapNode(scenario: ActivityScenario<SettingsActivity>, label: Int) {
        waitForNode(label)
        val bounds = nodeBounds(requireNotNull(findNode(context.getString(label))))
        assertTrue("Empty touch target: ${context.getString(label)}", !bounds.isEmpty)
        tap(scenario, bounds.centerX(), bounds.centerY())
    }

    private fun scrollToAndTap(scenario: ActivityScenario<SettingsActivity>, label: Int) {
        val text = context.getString(label)
        assertTrue("Settings is not focused or the active accessibility root does not belong to Settings for action: $text", eventually {
            var focused = false
            scenario.onActivity { focused = it.window.decorView.hasWindowFocus() }
            focused && automation.rootInActiveWindow?.packageName?.toString() == context.packageName
        })
        fun target() = automation.rootInActiveWindow?.findVisible { candidate ->
            val matches = candidate.text?.toString() == text || candidate.contentDescription?.toString() == text
            matches && generateSequence(candidate) { it.parent }.none { it.isEditable } &&
                generateSequence(candidate) { it.parent }.any { it.isClickable }
        }
        fun clickTarget(): Boolean {
            val node = target() ?: return false
            val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: return false
            assertTrue("Settings action is disabled: $text", clickable.isEnabled)
            assertTrue("Could not click settings action: $text", clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            return true
        }
        for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            for (attempt in 0 until 32) {
                if (clickTarget()) return
                val scrollables = automation.rootInActiveWindow?.findAllVisible { it.isScrollable }.orEmpty()
                var scrolled = false
                for (index in scrollables.indices.reversed()) {
                    val scroll = automation.rootInActiveWindow?.findAllVisible { it.isScrollable }?.getOrNull(index) ?: continue
                    if (scroll.actionList.any { it.id == direction } && scroll.performAction(direction)) {
                        scrolled = true
                        SystemClock.sleep(120)
                        if (clickTarget()) return
                    }
                }
                if (!scrolled) break
            }
        }
        throw AssertionError("Could not find settings action by scrolling: $text")
    }

    private fun awaitWindowFrame(scenario: ActivityScenario<SettingsActivity>) {
        val finished = CountDownLatch(1)
        scenario.onActivity { activity ->
            val view = activity.window.decorView
            view.postOnAnimation { view.post { finished.countDown() } }
        }
        assertTrue("Window attribute update did not reach a rendered frame", finished.await(10, TimeUnit.SECONDS))
    }

    private fun tap(scenario: ActivityScenario<SettingsActivity>, x: Int, y: Int) {
        assertFixtureSelected()
        assertTrue("Settings is not the focused window; refusing to inject touch", eventually {
            var focused = false
            scenario.onActivity { focused = it.window.decorView.hasWindowFocus() }
            focused && automation.rootInActiveWindow?.packageName?.toString() == context.packageName
        })
        val down = SystemClock.uptimeMillis()
        fun inject(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("Touch injection failed", automation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        inject(MotionEvent.ACTION_DOWN)
        inject(MotionEvent.ACTION_UP)
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    private fun eventually(timeoutMs: Long = 8_000, predicate: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + timeoutMs
        do {
            if (predicate()) return true
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < end)
        return false
    }

    private data class Status(
        val session: String,
        val sequence: Long,
        val touches: Int,
        val frames: Long,
        val engines: Int,
        val visible: Boolean,
        val renderedRequest: String?,
        val renderedColor: Int,
    )

    private inner class FixtureMonitor : AutoCloseable {
        private val nonce = UUID.randomUUID().toString()
        @Volatile private var status: Status? = null
        @Volatile private var maxTouches = 0
        @Volatile private var sessionChanged = false
        private var session: String? = null
        private var registered = false

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getStringExtra(TestWallpaperServiceBase.NONCE) != nonce) return
                val received = Status(
                    intent.getStringExtra(TestWallpaperServiceBase.SESSION) ?: return,
                    intent.getLongExtra(TestWallpaperServiceBase.SEQUENCE, -1),
                    intent.getIntExtra(TestWallpaperServiceBase.TOUCHES, -1),
                    intent.getLongExtra(TestWallpaperServiceBase.FRAMES, -1),
                    intent.getIntExtra(TestWallpaperServiceBase.ENGINES, -1),
                    intent.getBooleanExtra(TestWallpaperServiceBase.VISIBLE, false),
                    intent.getStringExtra(TestWallpaperServiceBase.FRAME_REQUEST),
                    intent.getIntExtra(TestWallpaperServiceBase.FRAME_COLOR, TestWallpaperServiceBase.ANIMATED),
                )
                synchronized(this@FixtureMonitor) {
                    if (session == null) session = received.session
                    if (session != received.session) sessionChanged = true
                    maxTouches = maxOf(maxTouches, received.touches)
                    if (status == null || received.sequence > status!!.sequence) status = received
                }
            }
        }

        fun start() {
            context.registerReceiver(receiver, IntentFilter(TestWallpaperServiceBase.STATUS), TestWallpaperServiceBase.STATUS_PERMISSION, null, Context.RECEIVER_EXPORTED)
            registered = true
            assertTrue("Test wallpaper did not authenticate and acknowledge the reset", eventually {
                if (status == null) send(TestWallpaperServiceBase.BEGIN)
                status != null
            })
            checkpoint()
        }

        fun current(): Status? = status

        private fun awaitHeartbeat(): Status {
            val before = requireNotNull(status) { "Test wallpaper has no heartbeat" }.sequence
            assertTrue("Test wallpaper stopped reporting a live home engine", eventually {
                val current = status
                current != null && current.sequence >= before + 3 && current.engines > 0
            })
            val current = requireNotNull(status)
            assertFalse("Test wallpaper service restarted during observation", sessionChanged)
            return current
        }

        fun checkpoint(): Status {
            val current = awaitHeartbeat()
            assertEquals("The wallpaper received real touch events", 0, maxTouches)
            assertEquals("The wallpaper touch counter is invalid or nonzero", 0, current.touches)
            assertTrue("Invalid wallpaper frame counter", current.frames >= 0)
            return current
        }

        fun renderFrame(color: Int): String {
            require(color == TestWallpaperServiceBase.CYAN || color == TestWallpaperServiceBase.PINK)
            assertTrue("Test wallpaper has no visible engine", eventually {
                val current = status
                current != null && current.visible && current.engines > 0
            })
            val frames = status!!.frames
            val request = UUID.randomUUID().toString()
            send(TestWallpaperServiceBase.SET_FRAME, request, color)
            val rendered = eventually(10_000) {
                val current = status
                current != null && current.renderedRequest == request && current.renderedColor == color &&
                    current.visible && current.engines > 0 && current.frames > frames
            }
            assertTrue("Frame color $color request $request was not rendered; latest status: $status", rendered)
            assertFalse("Test wallpaper service restarted during observation", sessionChanged)
            return request
        }

        fun resumeAnimation() {
            send(TestWallpaperServiceBase.SET_FRAME, UUID.randomUUID().toString(), TestWallpaperServiceBase.ANIMATED)
        }

        fun verifyFrameNonceGuard() {
            val request = renderFrame(TestWallpaperServiceBase.CYAN)
            val before = requireNotNull(status)
            send(TestWallpaperServiceBase.SET_FRAME, UUID.randomUUID().toString(), TestWallpaperServiceBase.PINK, UUID.randomUUID().toString())
            val advanced = eventually(10_000) {
                val current = status
                current != null && current.sequence >= before.sequence + 3 && current.frames > before.frames
            }
            assertTrue("Test wallpaper did not advance after invalid nonce; latest status: $status", advanced)
            assertFalse("Test wallpaper service restarted during observation", sessionChanged)
            val current = requireNotNull(status)
            assertEquals("Invalid nonce changed the rendered request", request, current.renderedRequest)
            assertEquals("Invalid nonce changed the rendered color", TestWallpaperServiceBase.CYAN, current.renderedColor)
        }

        fun expectTouch(): Int {
            assertTrue("Test wallpaper did not report a touch", eventually {
                maxTouches > 0 && (status?.touches ?: 0) > 0
            })
            val current = awaitHeartbeat()
            assertTrue("Test wallpaper touch count did not remain positive", current.touches > 0)
            return current.touches
        }

        fun expectTouchCountUnchanged(expected: Int) {
            val current = awaitHeartbeat()
            assertEquals("The wallpaper received additional touch events", expected, maxTouches)
            assertEquals("The wallpaper touch counter changed", expected, current.touches)
        }

        private fun send(action: String, request: String? = null, color: Int = TestWallpaperServiceBase.ANIMATED, commandNonce: String = nonce) {
            val intent = Intent(action).setPackage(testPackage)
                .putExtra(TestWallpaperServiceBase.TARGET, context.packageName)
                .putExtra(TestWallpaperServiceBase.NONCE, commandNonce)
            if (request != null) {
                intent.putExtra(TestWallpaperServiceBase.FRAME_REQUEST, request)
                intent.putExtra(TestWallpaperServiceBase.FRAME_COLOR, color)
            }
            context.sendBroadcast(
                intent,
                null,
                BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle(),
            )
        }

        override fun close() {
            if (registered) {
                send(TestWallpaperServiceBase.END)
                context.unregisterReceiver(receiver)
                registered = false
            }
        }
    }
}
