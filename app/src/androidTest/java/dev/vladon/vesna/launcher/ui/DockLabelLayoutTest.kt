package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.effectiveAccentColor
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DockLabelLayoutTest {
    @Test
    fun hiddenLabelsKeepArtworkAnchoredWithLargerTextAndDifferentIconSizes() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pin = DockPin(1L, LauncherApp(AppKey("qa.dock.label", "Main"), "Phone", ColorDrawable(Color.WHITE)))
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val iconBottoms = mutableListOf<Int>()
            for (iconScale in listOf(0.8f, 1f)) {
                val normal = scene(context, direction, 1f, iconScale, pin)
                val large = scene(context, direction, 2f, iconScale, pin)
                layout(normal)
                layout(large)
                val normalTile = normal.dock.getChildAt(0)
                val largeTile = large.dock.getChildAt(0)
                val normalIcon = normalTile.findViewById<View>(R.id.app_icon)
                val largeIcon = largeTile.findViewById<View>(R.id.app_icon)
                val iconBounds = bounds(normal.root, normalIcon)
                val tileBounds = bounds(normal.root, normalTile)
                val searchBounds = bounds(normal.root, normal.search)

                assertEquals("Hidden label font scale must not move the artwork", iconBounds, bounds(large.root, largeIcon))
                assertEquals("The touch cell must not change with a hidden label", tileBounds, bounds(large.root, largeTile))
                assertEquals("The search bar stays anchored", searchBounds, bounds(large.root, large.search))
                assertTrue("The artwork stays inside its touch cell", tileBounds.contains(iconBounds))
                assertTrue("The touch cell stays on screen", Rect(0, 0, normal.root.width, normal.root.height).contains(tileBounds))
                assertTrue("The search bar stays on screen", Rect(0, 0, normal.root.width, normal.root.height).contains(searchBounds))
                assertTrue("The dock does not overlap search", tileBounds.bottom <= searchBounds.top)
                val minimum = (48 * normal.root.resources.displayMetrics.density + 0.5f).toInt()
                assertTrue("The touch cell stays at least 48dp wide", tileBounds.width() >= minimum)
                assertTrue("The touch cell stays at least 48dp high", tileBounds.height() >= minimum)
                assertEquals(0, normal.dock.slotAtLocalX((normalTile.left + normalTile.right) / 2f))
                assertEquals(pin.app.accessibilityLabel, normalTile.contentDescription?.toString())
                assertTrue("The hidden-label icon remains clickable", normalTile.isClickable)
                iconBottoms.add(iconBounds.bottom)

                val dockHeight = normal.dock.height
                normal.dock.showPage(1)
                stopPageAnimation(normal.dock)
                layout(normal)
                assertEquals("An empty page keeps the dock height", dockHeight, normal.dock.height)
                assertEquals("An empty page does not move search", searchBounds, bounds(normal.root, normal.search))
                normal.dock.showPage(0)
                stopPageAnimation(normal.dock)
                layout(normal)
                assertEquals(iconBounds, bounds(normal.root, normal.dock.getChildAt(0).findViewById(R.id.app_icon)))

                normal.dock.showAppNames = true
                large.dock.showAppNames = true
                layout(normal)
                layout(large)
                val normalVisibleTile = normal.dock.getChildAt(0)
                val largeVisibleTile = large.dock.getChildAt(0)
                val normalLabel = normalVisibleTile.findViewById<TextView>(R.id.app_label)
                val largeLabel = largeVisibleTile.findViewById<TextView>(R.id.app_label)
                assertEquals(View.VISIBLE, normalLabel.visibility)
                assertEquals(View.VISIBLE, largeLabel.visibility)
                assertEquals("Phone", normalLabel.text.toString())
                assertTrue("The visible label grows with the system font", largeLabel.height > normalLabel.height)
                for (scene in listOf(normal, large)) {
                    val tile = scene.dock.getChildAt(0)
                    val artwork = tile.findViewById<View>(R.id.app_icon)
                    val label = tile.findViewById<TextView>(R.id.app_label)
                    assertTrue("The visible label fits below the artwork", label.top >= artwork.bottom && label.bottom <= tile.height)
                }
                val visibleBounds = bounds(normal.root, normalVisibleTile.findViewById(R.id.app_icon))
                normal.dock.showAppNames = false
                layout(normal)
                assertEquals("Hiding labels restores the artwork position", iconBounds,
                    bounds(normal.root, normal.dock.getChildAt(0).findViewById(R.id.app_icon)))
                normal.dock.showAppNames = true
                layout(normal)
                assertEquals("Showing labels restores the visible layout", visibleBounds,
                    bounds(normal.root, normal.dock.getChildAt(0).findViewById(R.id.app_icon)))
            }
            assertEquals("Both icon sizes stay bottom-anchored", iconBottoms[0], iconBottoms[1])
        }
    }

    @Test
    fun sparsePortraitPageDoesNotExpandTheDock() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pin = DockPin(1L, LauncherApp(AppKey("qa.dock.sparse", "Main"), "Phone", ColorDrawable(Color.WHITE)))
        val entry = DockEntry.App(pin)
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val scene = scene(context, direction, 1f, 1f, pin)
            layout(scene)
            val dockHeight = scene.dock.height
            val searchBounds = bounds(scene.root, scene.search)

            scene.dock.bind(listOf(entry), savedSlots = mapOf(4 to entry.identity))
            layout(scene)

            assertEquals("Leading empty slots do not expand the dock", dockHeight, scene.dock.height)
            assertEquals("Leading empty slots do not move search", searchBounds, bounds(scene.root, scene.search))
            val tile = scene.dock.getChildAt(4)
            assertEquals(pin.app.accessibilityLabel, tile.contentDescription?.toString())
            assertTrue("The pin's tile remains clickable", tile.isClickable)
            assertTrue("The pin's tile stays on screen", Rect(0, 0, scene.root.width, scene.root.height).contains(bounds(scene.root, tile)))
            assertEquals(4, scene.dock.slotAtLocalX((tile.left + tile.right) / 2f))
        }
    }

    @Test
    fun hiddenDockLabelRetainsItsAccessibleNameAndAction() {
        val key = AppKey("qa.dock.accessibility", "Main")
        val pin = DockPin(1L, LauncherApp(key, "Phone", ColorDrawable(Color.WHITE), badgedLabel = "Phone, work"))
        var clickedKey: AppKey? = null
        lateinit var dock: DockView
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                dock = DockView(activity).apply {
                    onAppClick = { clickedKey = it.key }
                    bind(listOf(DockEntry.App(pin)))
                }
                activity.setContentView(FrameLayout(activity).apply { addView(dock) })
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity {
                val tile = dock.getChildAt(0)
                assertTrue(tile.isAttachedToWindow)
                assertTrue(tile.findViewById<TextView>(R.id.app_label).visibility != View.VISIBLE)
                val node = tile.createAccessibilityNodeInfo()
                try {
                    assertEquals("Phone, work", node.contentDescription?.toString())
                    assertTrue("The hidden-label icon is visible to accessibility users", node.isVisibleToUser)
                    assertTrue(node.isClickable)
                    assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                } finally {
                    node.recycle()
                }
                assertTrue(tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                assertEquals(key, clickedKey)
            }
        }
    }

    @Test
    fun hiddenAppLabelsKeepNamedAndUnnamedFoldersUsableAndAligned() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pin = DockPin(1L, LauncherApp(AppKey("qa.dock.folder", "Main"), "Phone", ColorDrawable(Color.WHITE)))
        val named = Folder(id = 20L, title = "Favorites", cellIndex = 1, pageId = null, container = Container.DOCK)
        val unnamed = Folder(id = 21L, title = "", cellIndex = 2, pageId = null, container = Container.DOCK)
        val member = FolderPin(30L, pin.app)
        for (direction in intArrayOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val scene = scene(context, direction, 2f, 1f, pin)
            scene.dock.bind(
                listOf(DockEntry.App(pin), DockEntry.Folder(named), DockEntry.Folder(unnamed)),
                mapOf(named.id to listOf(member), unnamed.id to listOf(member)),
            )
            layout(scene)
            val appTile = scene.dock.getChildAt(0)
            val namedTile = scene.dock.getChildAt(1)
            val unnamedTile = scene.dock.getChildAt(2)
            val appIcon = appTile.findViewById<View>(R.id.app_icon)
            val namedIcon = namedTile.findViewById<View>(R.id.app_icon)
            val unnamedIcon = unnamedTile.findViewById<View>(R.id.app_icon)
            val namedLabel = namedTile.findViewById<TextView>(R.id.app_label)
            val unnamedLabel = unnamedTile.findViewById<TextView>(R.id.app_label)
            assertEquals("App and folder artwork stay aligned", appIcon.top, namedIcon.top)
            assertEquals("Unnamed folder artwork stays aligned", appIcon.top, unnamedIcon.top)
            assertEquals(View.VISIBLE, namedLabel.visibility)
            assertEquals("Favorites", namedLabel.text.toString())
            assertTrue("The folder name fits below its artwork", namedLabel.top >= namedIcon.bottom && namedLabel.bottom <= namedTile.height)
            assertTrue("An unnamed folder has no visible label", unnamedLabel.visibility != View.VISIBLE)
            val hint = scene.root.context.getString(R.string.folder_open_hint, 1)
            assertEquals(hint, unnamedTile.contentDescription.toString())
            val minimum = (48 * scene.root.resources.displayMetrics.density + 0.5f).toInt()
            for (tile in listOf(appTile, namedTile, unnamedTile)) {
                assertTrue("Folder and app touch cells stay at least 48dp", tile.width >= minimum && tile.height >= minimum)
                assertTrue("Each touch cell stays on screen", Rect(0, 0, scene.root.width, scene.root.height).contains(bounds(scene.root, tile)))
            }
            var opened: Folder? = null
            scene.dock.onFolderClick = { opened = it }
            assertTrue(namedTile.performClick())
            assertEquals(named, opened)
            scene.dock.showAppNames = true
            layout(scene)
            assertEquals(View.VISIBLE, namedLabel.visibility)
            assertEquals(hint, unnamedTile.contentDescription.toString())
            scene.dock.showAppNames = false
            layout(scene)
            assertEquals(View.VISIBLE, namedLabel.visibility)
            assertEquals(hint, unnamedTile.contentDescription.toString())
        }
    }

    @Test
    fun unbackedDockLabelsUseReferenceAndSurviveRebind() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pin = DockPin(1L, LauncherApp(AppKey("qa.dock.tone", "Main"), "Phone", ColorDrawable(Color.WHITE)))
        val scene = scene(context, View.LAYOUT_DIRECTION_LTR, 1f, 1f, pin)
        scene.dock.showAppNames = true
        layout(scene)
        fun label() = scene.dock.getChildAt(0).findViewById<TextView>(R.id.app_label)
        val requested = 0xFF757575.toInt()
        scene.dock.applyWallpaperLabelColor(requested, 45, 20, Color.BLACK)
        assertEquals(requested, label().currentTextColor)
        assertTrue(label().background == null)
        scene.dock.applyWallpaperLabelColor(requested, 45, 50, Color.BLACK)
        val displayed = effectiveAccentColor(requested, Color.BLACK, 50)
        assertNotEquals(requested, displayed)
        assertEquals(displayed, label().currentTextColor)
        assertTrue(label().background == null)
        scene.dock.bind(listOf(DockEntry.App(pin)))
        layout(scene)
        assertEquals(displayed, label().currentTextColor)
        scene.dock.applyWallpaperLabelColor(requested, 45, 20, Color.BLACK)
        assertEquals(requested, label().currentTextColor)
        assertTrue(label().background == null)
    }

    private data class Scene(val root: FrameLayout, val dock: DockView, val search: View)

    private fun scene(base: Context, direction: Int, fontScale: Float, iconScale: Float, pin: DockPin): Scene {
        val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { this.fontScale = fontScale })
        val dock = DockView(context).apply {
            layoutDirection = direction
            this.iconScale = iconScale
            pageCount = 2
            bind(listOf(DockEntry.App(pin)))
        }
        val area = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = direction
            addView(dock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val search = LayoutInflater.from(context).inflate(R.layout.view_home_search_bar, area, false)
        area.addView(search)
        val root = FrameLayout(context).apply {
            layoutDirection = direction
            addView(area, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }
        return Scene(root, dock, search)
    }

    private fun layout(scene: Scene) {
        val density = scene.root.resources.displayMetrics.density
        val width = (420 * density + 0.5f).toInt()
        val height = (600 * density + 0.5f).toInt()
        scene.root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        scene.root.layout(0, 0, width, height)
    }

    private fun bounds(root: FrameLayout, view: View): Rect = Rect(0, 0, view.width, view.height).also {
        root.offsetDescendantRectToMyCoords(view, it)
    }

    private fun stopPageAnimation(dock: DockView) {
        for (index in 0 until dock.childCount) {
            dock.getChildAt(index).animate().cancel()
            dock.getChildAt(index).translationX = 0f
            dock.getChildAt(index).translationY = 0f
        }
    }

    private fun onMain(check: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(check) }
        result!!.getOrThrow()
    }
}
