package dev.vladon.vesna.launcher.settings

import org.junit.Assume.assumeTrue
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.ui.VesnaPopupMenu
import dev.vladon.vesna.launcher.ui.popupArtworkAvailable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class PopupMenuSettingsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val keys = setOf(PopupMenuPreferences.CARD_BACKGROUND, PopupMenuPreferences.GROUP_SHORTCUTS,
        PopupMenuPreferences.CORNER_RADIUS, PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
        PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER,
        "style_popup_surface", "style_popup_text", SurfaceStylePreferences.POPUP_ICON_PALETTE_INDEX)
    private lateinit var previous: Map<String, *>
    private val surface = 0xFFDA72C3.toInt()

    @Before
    fun setUp() {
        previous = raw.all.filterKeys { it in keys }
        raw.edit().apply {
            keys.forEach { remove(it) }
            putInt("style_popup_surface", surface)
            putInt("style_popup_text", Color.BLACK)
        }.commit()
    }

    @After
    fun tearDown() {
        raw.edit().apply {
            keys.forEach { remove(it) }
            previous.forEach { (key, value) ->
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                }
            }
        }.commit()
    }

    @Test
    fun defaultsPreserveExistingMenusAndRadiusPersistsWithinBounds() {
        val prefs = PopupMenuPreferences(context)
        assertEquals(PopupMenuAppearance(true, false, 8), prefs.get())
        prefs.set(PopupMenuAppearance(false, true, -9))
        assertEquals(PopupMenuAppearance(false, true, 0), PopupMenuPreferences(context).get())
        prefs.set(PopupMenuAppearance(false, true, 40))
        assertEquals(PopupMenuAppearance(false, true, 28), PopupMenuPreferences(context).get())
    }

    @Test
    fun actionMatrixIsAccessibleIndependentAndSurvivesRecreation() {
        assertEquals(PopupActionVisibility(), PopupMenuPreferences(context).actions())
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/appearance/popup-menu"))
            .setClass(context, SettingsActivity::class.java)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val controls = listOf(
                Triple(R.string.menu_uninstall, R.string.settings_popup_home, false),
                Triple(R.string.menu_uninstall, R.string.settings_popup_drawer, true),
                Triple(R.string.menu_play_store, R.string.settings_popup_home, false),
                Triple(R.string.menu_play_store, R.string.settings_popup_drawer, false),
                Triple(R.string.menu_hide_drawer, R.string.settings_popup_drawer, true),
            )
            fun checkbox(action: Int, column: Int): AccessibilityNodeInfo? {
                val description = context.getString(R.string.settings_popup_action_description,
                    context.getString(action), context.getString(column))
                return find { it.contentDescription?.toString() == description && it.isCheckable }
            }
            for ((action, column, default) in controls) {
                assertTrue(reveal { checkbox(action, column) != null })
                val control = requireNotNull(checkbox(action, column))
                assertTrue(control.isClickable)
                assertEquals(default, control.isChecked)
                val bounds = Rect().also(control::getBoundsInScreen)
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { checkbox(action, column)?.isChecked == !default })
            }
            assertEquals(PopupActionVisibility(true, false, true, true, false), PopupMenuPreferences(context).actions())
            assertTrue(reveal { checkbox(R.string.menu_hide_drawer, R.string.settings_popup_drawer) != null })
            assertTrue(checkbox(R.string.menu_hide_drawer, R.string.settings_popup_home) == null)
            assertTrue(reveal { find { it.text?.toString() == context.getString(R.string.settings_popup_work_limit) } != null })
            scenario.recreate()
            for ((action, column, default) in controls) {
                assertTrue(reveal { checkbox(action, column)?.isChecked == !default })
            }
            assertEquals(PopupActionVisibility(true, false, true, true, false), PopupMenuPreferences(context).actions())
        }
    }

    @Test
    fun previewControlsBoundsRecreationAndColorsNavigation() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/appearance/popup-menu"))
            .setClass(context, SettingsActivity::class.java)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val card = context.getString(R.string.settings_popup_card_background)
            val group = context.getString(R.string.settings_popup_group_shortcuts)
            assertTrue(until { switch(card)?.isChecked == true && switch(group)?.isChecked == false })
            assertEquals(surface, previewGapPixel(scenario))
            val previewDescription = context.getString(R.string.settings_style_preview, context.getString(R.string.settings_style_popup))
            val viewport = Rect()
            requireNotNull(find { it.contentDescription?.toString() == previewDescription }).getBoundsInScreen(viewport)
            scenario.onActivity { activity ->
                val preview = requireNotNull(activity.window.decorView.findViewWithTag<FrameLayout>("popup-menu-preview"))
                assertTrue("The decorative preview must not add keyboard focus stops", preview.getFocusables(View.FOCUS_FORWARD).isEmpty())
                val density = context.resources.displayMetrics.density
                val location = IntArray(2)
                preview.getLocationOnScreen(location)
                assertTrue("The preview must start 14dp below the viewport top",
                    kotlin.math.abs(location[1] - viewport.top - 14 * density) <= density)
                val strip = (preview.getChildAt(0) as LinearLayout).getChildAt(0)
                val stripLocation = IntArray(2)
                strip.getLocationOnScreen(stripLocation)
                assertTrue("The card strip must have positive height", strip.height > 0)
                assertTrue("The card strip must be fully within the preview viewport",
                    stripLocation[0] >= viewport.left && stripLocation[1] >= viewport.top &&
                        stripLocation[0] + strip.width <= viewport.right && stripLocation[1] + strip.height <= viewport.bottom)
            }
            assertEquals(ColorUtils.blendARGB(surface, Color.BLACK, 0.10f), previewBarPixel(scenario))
            assertTrue(requireNotNull(switch(card)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { switch(card)?.isChecked == false })
            assertTrue(until { Color.alpha(previewGapPixel(scenario)) == 0 })
            assertTrue(requireNotNull(switch(group)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { switch(group)?.isChecked == true && previewGapPixel(scenario) == surface })

            val title = context.getString(R.string.settings_popup_corner_radius)
            assertTrue(reveal { slider(title) != null })
            assertTrue(requireNotNull(slider(title)).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 28f)
            }))
            assertTrue(until { PopupMenuPreferences(context).get().cornerRadiusDp == 28 })
            assertTrue(reveal { named(context.getString(R.string.settings_popup_radius_increase)) != null })
            assertFalse(requireNotNull(named(context.getString(R.string.settings_popup_radius_increase))).isEnabled)
            assertTrue(requireNotNull(named(context.getString(R.string.settings_popup_radius_decrease))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { PopupMenuPreferences(context).get().cornerRadiusDp == 27 })
            assertTrue(requireNotNull(slider(title)).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0f)
            }))
            assertTrue(until { PopupMenuPreferences(context).get().cornerRadiusDp == 0 })
            assertFalse(requireNotNull(named(context.getString(R.string.settings_popup_radius_decrease))).isEnabled)
            assertTrue(requireNotNull(named(context.getString(R.string.settings_popup_radius_increase))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { PopupMenuPreferences(context).get().cornerRadiusDp == 1 })
            scenario.recreate()
            assertTrue(reveal { switch(card)?.isChecked == false && switch(group)?.isChecked == true })
            assertEquals(PopupMenuAppearance(false, true, 1), PopupMenuPreferences(context).get())
            assertEquals(surface, previewGapPixel(scenario))

            val colors = context.getString(R.string.settings_style_colors)
            assertTrue(reveal { clickable(colors) != null })
            assertTrue(requireNotNull(clickable(colors)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_style_surface) } != null })
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            assertTrue(until { switch(card)?.isChecked == false && switch(group)?.isChecked == true })
        }
    }

    @Test
    fun iconPaletteAppearancePreviewUsesSelectedShadeAfterRecreation() {
        SurfaceStylePreferences(context).setPopupIconPaletteIndex(11)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/appearance/popup-menu"))
            .setClass(context, SettingsActivity::class.java)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val graph = VesnaApplication.graph(context)
            val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
            assumeTrue("No available personal app for the preview", until {
                popupPalettePreviewCandidates(graph.controller.state.value.apps, DrawerPreferences(context).hiddenApps, serial)
                    .any { popupArtworkAvailable(context, it) }
            })
            assertTrue("The dynamic preview must render the selected tone instead of the saved literal or theme",
                until { previewGapPixel(scenario) == Color.BLACK })
            scenario.recreate()
            assertTrue("The selected tone must survive activity recreation",
                until { previewGapPixel(scenario) == Color.BLACK })
        }
    }

    @Test
    fun previewRendersSkeletonAtNarrowRtlWidth() {
        instrumentation.runOnMainSync {
            val density = context.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).roundToInt()
            val anchor = FrameLayout(context).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
            val card = VesnaPopupMenu(anchor, appMenu = true).preview(PopupMenuAppearance()).apply {
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val width = dp(160)
            val height = dp(180)
            card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            card.layout(0, 0, width, height)
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                card.draw(Canvas(image))
                val skeleton = ColorUtils.blendARGB(surface, Color.BLACK, 0.10f)
                assertEquals("The RTL shortcut text bar must remain visible", skeleton, image.getPixel(width / 2, dp(84)))
                assertEquals("The icon must remain at the RTL start", skeleton, image.getPixel(width - dp(26), dp(72)))
                assertEquals("The opposite side must remain the selected surface", surface, image.getPixel(dp(26), dp(72)))
            } finally { image.recycle() }
        }
    }

    private fun previewBarPixel(scenario: ActivityScenario<SettingsActivity>): Int {
        var result = Color.TRANSPARENT
        scenario.onActivity { activity ->
            val frame = requireNotNull(activity.window.decorView.findViewWithTag<FrameLayout>("popup-menu-preview"))
            val image = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
            try {
                frame.draw(Canvas(image))
                val y = (84 * context.resources.displayMetrics.density).roundToInt()
                result = image.getPixel(frame.width / 2, y)
            } finally { image.recycle() }
        }
        return result
    }

    private fun previewGapPixel(scenario: ActivityScenario<SettingsActivity>): Int {
        var result = Color.TRANSPARENT
        scenario.onActivity { activity ->
            val frame = activity.window.decorView.findViewWithTag<FrameLayout>("popup-menu-preview") ?: return@onActivity
            if (frame.width == 0 || frame.height == 0) return@onActivity
            val card = frame.getChildAt(0) as LinearLayout
            val rows = card.getChildAt(1) as LinearLayout
            val second = rows.getChildAt(1)
            val image = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
            frame.draw(Canvas(image))
            val x = frame.width / 2
            val y = (rows.top + second.top + 1).coerceIn(0, frame.height - 1)
            result = image.getPixel(x, y)
            image.recycle()
        }
        return result
    }

    private fun switch(label: String): AccessibilityNodeInfo? = find {
        (it.text?.toString()?.contains(label) == true || it.contentDescription?.toString()?.contains(label) == true) &&
            generateSequence(it) { node -> node.parent }.any { node -> node.isCheckable && node.isClickable }
    }?.let { generateSequence(it) { node -> node.parent }.first { node -> node.isCheckable && node.isClickable } }

    private fun slider(label: String): AccessibilityNodeInfo? = find {
        it.contentDescription?.toString() == label && it.rangeInfo != null
    }

    private fun named(label: String): AccessibilityNodeInfo? = find { it.contentDescription?.toString() == label }
    private fun clickable(label: String): AccessibilityNodeInfo? = find { it.text?.toString() == label }
        ?.let { generateSequence(it) { node -> node.parent }.firstOrNull { node -> node.isClickable } }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && predicate(node)) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it)?.let { found -> return found } }
            return null
        }
        return automation.rootInActiveWindow?.let(::visit)
    }

    private fun reveal(condition: () -> Boolean): Boolean {
        if (condition()) return true
        repeat(16) {
            val scroller = find { it.isScrollable } ?: return@repeat
            if (!scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return@repeat
            SystemClock.sleep(50)
            if (condition()) return true
        }
        repeat(16) {
            val scroller = find { it.isScrollable } ?: return@repeat
            if (!scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return@repeat
            SystemClock.sleep(50)
            if (condition()) return true
        }
        return condition()
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
