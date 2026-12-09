package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.Process
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WidgetCornerRadiusTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun widget() = WidgetEntity(
        id = 9019876, appWidgetId = 12345, providerPackage = context.packageName,
        providerClass = WidgetFixtureProvider::class.java.name, pageId = 1,
        cellIndex = 0, spanX = 2, spanY = 2,
    )

    private fun info(): AppWidgetProviderInfo = requireNotNull(
        AppWidgetManager.getInstance(context).getInstalledProvidersForPackage(context.packageName, Process.myUserHandle())
            .firstOrNull { it.provider == ComponentName(context, WidgetFixtureProvider::class.java) }
    )

    private class RecordingHost(context: Context) : AppWidgetHostView(context) {
        var lastOptions: Bundle? = null
        override fun updateAppWidgetOptions(options: Bundle) {
            lastOptions = Bundle(options)
        }
    }

    private fun host(context: Context, info: AppWidgetProviderInfo, color: Int): AppWidgetHostView =
        RecordingHost(context).apply {
            setAppWidget(12345, info)
            updateAppWidget(remoteViews(color))
        }

    private fun remoteViews(color: Int) = RemoteViews("android", android.R.layout.simple_list_item_1).apply {
        setTextViewText(android.R.id.text1, "")
        setInt(android.R.id.text1, "setBackgroundColor", color)
    }

    private fun layout(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    private fun backgroundBounds(workspace: WorkspaceView, host: AppWidgetHostView): Rect {
        val background = requireNotNull(host.findViewById<View>(android.R.id.text1))
        return Rect(0, 0, background.width, background.height).also {
            workspace.offsetDescendantRectToMyCoords(background, it)
        }
    }

    private fun assertPixels(bitmap: Bitmap, bounds: Rect, color: Int, rounded: Boolean) {
        assertTrue(bounds.width() > 4 && bounds.height() > 4)
        val corner = bitmap.getPixel(bounds.left + 1, bounds.top + 1)
        if (rounded) assertEquals(Color.TRANSPARENT, corner) else assertEquals(color, corner)
        assertEquals(color, bitmap.getPixel(bounds.centerX(), bounds.centerY()))
    }

    @Test
    fun remoteViewsKeepTheirHostThroughRadiusChangesUpdatesAndResize() = onMain {
        val info = info()
        val live = host(context, info, Color.MAGENTA)
        var created = 0
        val workspace = WorkspaceView(context).apply {
            widgetCanAttach = { true }
            widgetViewProvider = { created++; live }
        }
        val grid = GridCanvas(4, 4)
        var widget = widget()
        fun bind() = workspace.bind(grid, mapOf(0 to CellContent.WidgetCell(widget)))
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        fun draw(radius: Int, rounded: Boolean, color: Int) {
            workspace.updateWidgetCornerRadius(radius)
            layout(workspace, dp(400), dp(600))
            val bitmap = workspace.capturePageBitmap()
            try { assertPixels(bitmap, backgroundBounds(workspace, live), color, rounded) }
            finally { bitmap.recycle() }
        }
        bind()
        draw(0, false, Color.MAGENTA)
        draw(16, true, Color.MAGENTA)
        val bounds = backgroundBounds(workspace, live)
        val intermediate = workspace.capturePageBitmap()
        try {
            assertEquals(Color.MAGENTA, intermediate.getPixel(bounds.left + dp(6), bounds.top + dp(6)))
        } finally { intermediate.recycle() }
        draw(28, true, Color.MAGENTA)
        val stronger = workspace.capturePageBitmap()
        try {
            assertEquals(Color.TRANSPARENT, stronger.getPixel(bounds.left + dp(6), bounds.top + dp(6)))
        } finally { stronger.recycle() }
        live.updateAppWidget(remoteViews(Color.GREEN))
        draw(28, true, Color.GREEN)
        widget = widget.copy(spanX = 3, spanY = 3)
        bind()
        draw(16, true, Color.GREEN)
        assertSame(live, (workspace.findChildForCell(0) as WidgetCellView).getChildAt(0))
        assertEquals(1, created)
        assertEquals(12345, live.appWidgetId)
    }

    @Test
    fun newlyPlacedWidgetUsesPreviouslySelectedRadius() = onMain {
        val live = host(context, info(), Color.MAGENTA)
        val workspace = WorkspaceView(context).apply {
            updateWidgetCornerRadius(28)
            widgetCanAttach = { true }
            widgetViewProvider = { live }
            bind(GridCanvas(4, 4), mapOf(0 to CellContent.WidgetCell(widget())))
        }
        val density = context.resources.displayMetrics.density
        layout(workspace, (400 * density).roundToInt(), (600 * density).roundToInt())
        val pixels = workspace.capturePageBitmap()
        try {
            assertEquals(28, (workspace.findChildForCell(0) as WidgetCellView).cornerRadiusDp)
            assertPixels(pixels, backgroundBounds(workspace, live), Color.MAGENTA, rounded = true)
            assertSame(live, (workspace.findChildForCell(0) as WidgetCellView).getChildAt(0))
        } finally { pixels.recycle() }
    }

    @Test
    fun adjacentAndCurrentSnapshotsMatchInNarrowFullscreenAndRtl() = onMain {
        val info = info()
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        val grid = GridCanvas(4, 4)
        val widget = widget().copy(spanX = 1, spanY = 1)
        val cells = mapOf(0 to CellContent.WidgetCell(widget))
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            for (width in listOf(220, 440)) {
                val live = host(context, info, Color.MAGENTA)
                val workspace = WorkspaceView(context).apply {
                    layoutDirection = direction
                    setPadding(dp(5), dp(7), dp(9), dp(11))
                    setWorkspacePadding(8, 4)
                    widgetCanAttach = { true }
                    widgetViewProvider = { live }
                    bind(grid, cells)
                }
                layout(workspace, dp(width), dp(680))
                for (radius in listOf(0, 16, 28)) {
                    workspace.updateWidgetCornerRadius(radius)
                    val bounds = backgroundBounds(workspace, live)
                    val current = capturePagePrivacySnapshot(workspace, containsWidget = true)
                    val adjacent = workspace.capturePageBitmapFor(LauncherUiState(grid = grid, workspaceCells = cells)) {
                        host(context, info, Color.MAGENTA)
                    }
                    try {
                        assertPixels(current.bitmap, bounds, Color.MAGENTA, radius != 0)
                        assertPixels(adjacent, bounds, Color.MAGENTA, radius != 0)
                        if (Build.VERSION.SDK_INT >= 35) assertTrue(current.sensitive)
                    } finally {
                        current.bitmap.recycle()
                        adjacent.recycle()
                    }
                }
                workspace.setPadding(dp(18), dp(24), dp(4), dp(16))
                layout(workspace, dp(width), dp(600))
                val insetBounds = backgroundBounds(workspace, live)
                val current = capturePagePrivacySnapshot(workspace, containsWidget = true)
                val adjacent = workspace.capturePageBitmapFor(LauncherUiState(grid = grid, workspaceCells = cells)) {
                    host(context, info, Color.MAGENTA)
                }
                try {
                    assertPixels(current.bitmap, insetBounds, Color.MAGENTA, rounded = true)
                    assertPixels(adjacent, insetBounds, Color.MAGENTA, rounded = true)
                    assertSame(live, (workspace.findChildForCell(0) as WidgetCellView).getChildAt(0))
                    if (Build.VERSION.SDK_INT >= 35) assertTrue(current.sensitive)
                } finally {
                    current.bitmap.recycle()
                    adjacent.recycle()
                }
            }
        }
    }

    @Test
    fun explicitProviderOptOutAndOutsideBackgroundPixelsArePreserved() = onMain {
        val background = View(context).apply {
            id = android.R.id.background
            setBackgroundColor(Color.YELLOW)
            clipToOutline = true
        }
        val content = FrameLayout(context).apply {
            setBackgroundColor(Color.BLUE)
            addView(background, FrameLayout.LayoutParams(-1, -1).apply { setMargins(24, 24, 24, 24) })
        }
        val cell = WidgetCellView(context).apply {
            installHost(content)
            cornerRadiusDp = 28
        }
        layout(cell, 200, 200)
        fun bitmap(): Bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also {
            cell.draw(android.graphics.Canvas(it))
        }
        var pixels = bitmap()
        try {
            assertEquals(Color.YELLOW, pixels.getPixel(25, 25))
            assertEquals(Color.BLUE, pixels.getPixel(10, 10))
        } finally { pixels.recycle() }
        background.clipToOutline = false
        pixels = bitmap()
        try {
            assertEquals(Color.TRANSPARENT, pixels.getPixel(25, 25))
            assertEquals(Color.BLUE, pixels.getPixel(10, 10))
            assertEquals(Color.YELLOW, pixels.getPixel(100, 100))
        } finally { pixels.recycle() }
    }

    @Test
    fun clippingDoesNotChangeTouchOrAccessibilityBounds() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val live = host(activity, info(), Color.MAGENTA)
                val cell = WidgetCellView(activity).apply { installHost(live) }
                val root = activity.findViewById<ViewGroup>(android.R.id.content)
                root.addView(cell, ViewGroup.LayoutParams(240, 240))
                try {
                    layout(cell, 240, 240)
                    val child = requireNotNull(live.findViewById<View>(android.R.id.text1))
                    child.contentDescription = "Widget content"
                    val events = mutableListOf<Int>()
                    child.setOnTouchListener { _, event -> events.add(event.actionMasked); true }
                    val location = IntArray(2)
                    child.getLocationOnScreen(location)
                    val expected = Rect(location[0], location[1], location[0] + child.width, location[1] + child.height)
                    val before = Rect().also { child.createAccessibilityNodeInfo().getBoundsInScreen(it) }
                    assertEquals(expected, before)
                    for (radius in listOf(0, 16, 28)) {
                        cell.cornerRadiusDp = radius
                        val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
                        try { cell.draw(android.graphics.Canvas(bitmap)) } finally { bitmap.recycle() }
                        val bounds = Rect(0, 0, child.width, child.height)
                        cell.offsetDescendantRectToMyCoords(child, bounds)
                        val now = SystemClock.uptimeMillis()
                        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                            val event = MotionEvent.obtain(now, now, action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                            try { assertTrue(cell.dispatchTouchEvent(event)) } finally { event.recycle() }
                        }
                        val node = child.createAccessibilityNodeInfo()
                        val after = Rect().also(node::getBoundsInScreen)
                        assertEquals(before, after)
                        assertEquals("Widget content", node.contentDescription)
                    }
                    assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), events)
                } finally {
                    root.removeView(cell)
                }
            }
        }
    }

    @Test
    fun radiusTracksDensityWithoutChangingLayoutBounds() = onMain {
        fun draw(densityDpi: Int): Pair<Int, Rect> {
            val config = Configuration(context.resources.configuration).apply { this.densityDpi = densityDpi }
            val scaled = context.createConfigurationContext(config)
            val background = View(scaled).apply { setBackgroundColor(Color.MAGENTA) }
            val cell = WidgetCellView(scaled).apply { installHost(background); cornerRadiusDp = 16 }
            layout(cell, 160, 160)
            val bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
            return try {
                cell.draw(android.graphics.Canvas(bitmap))
                bitmap.getPixel(6, 6) to Rect(background.left, background.top, background.right, background.bottom)
            } finally { bitmap.recycle() }
        }
        val normal = draw(160)
        val dense = draw(320)
        assertEquals(Color.MAGENTA, normal.first)
        assertEquals(Color.TRANSPARENT, dense.first)
        assertEquals(normal.second, dense.second)
    }

    @Test
    fun homeAppliesPreferenceLiveAndAfterRecreationWithoutReplacingHost() {
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = WorkspacePreferences.WIDGET_CORNER_RADIUS
        val previous = if (raw.contains(key)) raw.getInt(key, 16) else null
        val preferences = WorkspacePreferences(context)
        try {
            preferences.widgetCornerRadiusDp = 0
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    val live = host(activity, info(), Color.MAGENTA)
                    val padding = Rect(live.paddingLeft, live.paddingTop, live.paddingRight, live.paddingBottom)
                    workspace.widgetCanAttach = { true }
                    workspace.widgetViewProvider = { live }
                    workspace.bind(GridCanvas(4, 4), mapOf(0 to CellContent.WidgetCell(widget())))
                    val cell = workspace.findChildForCell(0) as WidgetCellView
                    preferences.widgetCornerRadiusDp = 28
                    assertEquals(28, workspace.widgetCornerRadiusDp)
                    assertSame(live, cell.getChildAt(0))
                    assertEquals(padding, Rect(live.paddingLeft, live.paddingTop, live.paddingRight, live.paddingBottom))
                    assertEquals(28, cell.cornerRadiusDp)
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                    assertEquals(28, workspace.widgetCornerRadiusDp)
                    val live = host(activity, info(), Color.MAGENTA)
                    workspace.widgetCanAttach = { true }
                    workspace.widgetViewProvider = { live }
                    workspace.bind(GridCanvas(4, 4), mapOf(0 to CellContent.WidgetCell(widget())))
                    val density = activity.resources.displayMetrics.density
                    layout(workspace, (400 * density).roundToInt(), (600 * density).roundToInt())
                    assertTrue((live as RecordingHost).lastOptions != null)
                    val pixels = workspace.capturePageBitmap()
                    try { assertPixels(pixels, backgroundBounds(workspace, live), Color.MAGENTA, rounded = true) }
                    finally { pixels.recycle() }
                }
            }
        } finally {
            raw.edit().apply { if (previous == null) remove(key) else putInt(key, previous) }.commit()
        }
    }

    private fun onMain(action: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(action) }
        result!!.getOrThrow()
    }
}
