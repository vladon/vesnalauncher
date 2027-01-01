package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DrawerFolder
import dev.vladon.vesna.launcher.data.DrawerGroups
import dev.vladon.vesna.launcher.data.DrawerTab
import dev.vladon.vesna.launcher.data.DrawerProfileAccess
import dev.vladon.vesna.launcher.ui.AppIconView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class DrawerSettingsPreviewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    private class Fixture(val app: LauncherApp) {
        val height = mutableStateOf(560.dp)
        val width = mutableStateOf(320.dp)
        val fontScale = mutableStateOf(1f)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val homeScale = mutableStateOf(130)
        val drawerScale = mutableStateOf(80)
        val followHome = mutableStateOf(true)
        val opening = mutableStateOf(DrawerOpening.SWIPE)
        val closeOnLaunch = mutableStateOf(false)
        val rememberPosition = mutableStateOf(false)
        val layout = mutableStateOf(DrawerLayoutMode.LIST)
        val placement = mutableStateOf(DrawerTabBarPlacement.TOP)
        val hidden = mutableStateOf<Set<AppKey>>(emptySet())
        val visible = mutableStateOf(true)
        val registry = mutableStateOf(SaveableStateRegistry(null) { true })
        val style = mutableStateOf(SurfaceStyle())
        val settingsStyle = mutableStateOf(SurfaceStyle())
        val colorsOpened = mutableStateOf(0)
    }

    private data class Tile(val label: String, val bounds: Rect, val artWidth: Int, val scale: Float, val orientation: Int, val textColor: Int, val visibility: Int, val textSize: Float, val maxLines: Int, val shadowRadius: Float, val typeface: Typeface?)
    private data class Tab(val bounds: Rect, val selected: Boolean, val accessibility: Int)

    private fun drawerControl(id: Int): AccessibilityNodeInfo? = findText(context.getString(id))?.let { label ->
        generateSequence(label) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable }
    }

    private fun clickDrawerControl(id: Int) {
        val control = requireNotNull(scrollTo { drawerControl(id) }) {
            "Missing ${context.getString(id)}:\n${visibleTree()}"
        }
        assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    @Test
    fun scrollingFindsLabelsAcrossAnOversizedItemInBothDirections() {
        val wrapped = "Wrapped setting description ".repeat(8).trim()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density, 2f),
                        LocalLayoutDirection provides LayoutDirection.Rtl,
                    ) {
                        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                            LazyColumn(Modifier.width(180.dp).height(180.dp)) {
                                item { Text("First test label") }
                                item {
                                    Box(Modifier.width(180.dp).height(1200.dp)) {
                                        Text("Middle test label", Modifier.align(Alignment.Center))
                                    }
                                }
                                item { Text(wrapped, Modifier.width(180.dp)) }
                                item { Text("Last test label") }
                            }
                        }
                    }
                }
            }
            assertTrue("Viewport did not appear", until { viewport() != null })
            val viewportBounds = bounds(requireNotNull(viewport()))
            val minimumTop = (48 * context.resources.displayMetrics.density).roundToInt()
            assertTrue("Viewport is too close to the top of the screen: viewport=$viewportBounds", viewportBounds.top >= minimumTop)
            assertNotNull(scrollTo("Middle test label"))
            assertNotNull(scrollTo("First test label"))
            assertNotNull(scrollTo("Last test label"))
            assertNotNull(scrollTo(wrapped))
        }
    }

    @Test
    fun previewStaysPinnedAndUsesEffectiveLinkedOrIndependentIconSize() {
        val fixture = fixture()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            assertTrue(until { tiles(scenario).size == 1 && viewport() != null })
            val initial = tiles(scenario).single()
            val scrollBounds = bounds(requireNotNull(viewport()))
            assertTrue(initial.bounds.bottom <= scrollBounds.top)
            assertEquals(1.3f, initial.scale, .001f)
            val base = (43.5f * context.resources.displayMetrics.density).roundToInt()
            assertEquals((base * 1.3f).roundToInt(), initial.artWidth)
            assertNull("Decorative app must not duplicate an accessibility node", findText(fixture.app.label))

            clickDrawerControl(R.string.settings_drawer_advanced)
            assertNotNull(scrollTo(context.getString(R.string.settings_drawer_close_on_launch)))
            assertEquals(initial.bounds, tiles(scenario).single().bounds)
            scenario.onActivity { fixture.followHome.value = false }
            assertTrue(until { tiles(scenario).singleOrNull()?.scale == .8f })
            assertEquals((base * .8f).roundToInt(), tiles(scenario).single().artWidth)
            scenario.onActivity { fixture.homeScale.value = 120 }
            assertTrue(until { tiles(scenario).singleOrNull()?.scale == .8f })
            scenario.onActivity { fixture.followHome.value = true }
            assertTrue(until { tiles(scenario).singleOrNull()?.scale == 1.2f })
            scenario.onActivity { fixture.homeScale.value = 100 }
            assertTrue(until { tiles(scenario).singleOrNull()?.let { it.scale == 1f && it.artWidth == base } == true })
            scenario.onActivity { fixture.homeScale.value = 125 }
            assertTrue(until { tiles(scenario).singleOrNull()?.let { it.scale == 1.25f && it.artWidth == (base * 1.25f).roundToInt() } == true })
            scenario.onActivity { fixture.homeScale.value = 126 }
            assertTrue(until { tiles(scenario).singleOrNull()?.let { it.scale == 1.26f && it.artWidth == (base * 1.26f).roundToInt() } == true })
            scenario.onActivity { fixture.homeScale.value = 214 }
            assertTrue(until { tiles(scenario).singleOrNull()?.scale == 2.14f })
            val title = context.getString(R.string.settings_drawer_icon_size)
            val linked = requireNotNull(revealIconSizeSlider()) { "Drawer slider missing:\n${visibleTree()}" }
            assertNotNull(findText(title))
            assertEquals("Linked slider content description:\n${visibleTree()}", title, linked.contentDescription?.toString())
            assertEquals(214f, linked.rangeInfo.current, .001f)
            assertTrue(linked.rangeInfo.max >= 214f)
            assertFalse(linked.isEnabled)
            assertEquals(1, countVisibleDescription(title))
            assertFalse(linked.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
            scenario.onActivity { fixture.followHome.value = false }
            assertTrue(until { iconSizeSlider()?.let { it.isEnabled && it.rangeInfo.current == 80f } == true })
            val enabled = requireNotNull(iconSizeSlider())
            assertEquals(title, enabled.contentDescription?.toString())
            assertEquals(1, countVisibleDescription(title))
            assertTrue(enabled.isFocusable)
            assertTrue(enabled.isFocused || enabled.actionList.any { it.id == AccessibilityNodeInfo.ACTION_FOCUS })
            assertTrue(enabled.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
            val arguments = Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 110f)
            }
            assertTrue(enabled.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, arguments))
            assertTrue(until { fixture.drawerScale.value == 110 && tiles(scenario).singleOrNull()?.scale == 1.1f })
            val midpointSlider = requireNotNull(iconSizeSlider())
            val midpointArguments = Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 115f)
            }
            assertTrue(midpointSlider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, midpointArguments))
            assertTrue(until { fixture.drawerScale.value == 115 && tiles(scenario).singleOrNull()?.scale == 1.15f })
            val rangeSlider = requireNotNull(iconSizeSlider())
            assertEquals(70f, rangeSlider.rangeInfo.min, .001f)
            assertEquals(200f, rangeSlider.rangeInfo.max, .001f)
            fun setProgress(slider: AccessibilityNodeInfo, value: Float) {
                val args = Bundle().apply {
                    putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value)
                }
                assertTrue(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
            }
            setProgress(rangeSlider, 125f)
            assertTrue(until { fixture.drawerScale.value == 125 && iconSizeSlider()?.rangeInfo?.current == 125f })
            val increase = requireNotNull(scrollTo(context.getString(R.string.settings_icon_size_increase)))
            assertTrue(increase.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { fixture.drawerScale.value == 126 && iconSizeSlider()?.rangeInfo?.current == 126f })
            setProgress(requireNotNull(iconSizeSlider()), 70f)
            assertTrue(until { fixture.drawerScale.value == 70 && iconSizeSlider()?.rangeInfo?.current == 70f })
            setProgress(requireNotNull(iconSizeSlider()), 200f)
            assertTrue(until { fixture.drawerScale.value == 200 && iconSizeSlider()?.rangeInfo?.current == 200f })
        }
    }

    @Test
    fun smallWindowLargeFontRtlAndImeLikeResizeKeepControlsReachable() {
        val fixture = fixture()
        fixture.width.value = 260.dp
        fixture.fontScale.value = 2f
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            assertTrue(until { tiles(scenario).isNotEmpty() && viewport() != null })
            val minimum = (180 * context.resources.displayMetrics.density).roundToInt() - 1
            assertTrue(bounds(requireNotNull(viewport())).height() >= minimum)
            clickDrawerControl(R.string.settings_drawer_advanced)
            val title = context.getString(R.string.settings_drawer_close_on_launch)
            assertNotNull(scrollTo(title))
            scenario.onActivity { fixture.height.value = 240.dp }
            assertTrue(until { tiles(scenario).isEmpty() && viewport() != null })
            val minimumTouch = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            assertTrue(bounds(requireNotNull(viewport())).height() >= minimumTouch)
            scenario.onActivity { fixture.height.value = 560.dp }
            assertTrue("The reading position should survive a temporary height reduction", until {
                tiles(scenario).isNotEmpty() && findText(title) != null
            })
            scenario.onActivity {
                fixture.height.value = 240.dp
                fixture.width.value = 180.dp
                fixture.direction.value = LayoutDirection.Rtl
            }
            assertTrue(until { tiles(scenario).isEmpty() && viewport() != null })
            val follow = context.getString(R.string.settings_drawer_match_desktop)
            val label = requireNotNull(scrollTo(follow)) {
                "Follow-home control was not visible; viewport=${viewport()?.let(::bounds)}\n${visibleTree()}"
            }
            val control = requireNotNull(generateSequence(label) { it.parent }.firstOrNull { it.isCheckable && it.isClickable })
            assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !fixture.followHome.value })
        }
    }

    @Test
    fun smartFoldersImmediatelyFollowsFrequentShortcuts() {
        val fixture = fixture().apply { height.value = 700.dp }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            val smart = context.getString(R.string.settings_smart_folders)
            assertNotNull(scrollTo(smart))
            val shortcuts = requireNotNull(findText(context.getString(R.string.settings_drawer_frequent_shortcuts)))
            val smartNode = requireNotNull(findText(smart))
            val opening = requireNotNull(findText(context.getString(R.string.drawer_open)))
            assertTrue(bounds(shortcuts).top < bounds(smartNode).top)
            assertTrue(bounds(smartNode).top < bounds(opening).top)
        }
    }

    @Test
    fun drawerSearchTargetsRemainVisibleWithoutApps() {
        val targets = listOf(
            R.string.settings_smart_folders, R.string.drawer_open, R.string.settings_drawer_pull_to_search,
            R.string.settings_drawer_horizontal_scroll, R.string.settings_drawer_infinite_scroll,
            R.string.settings_page_transition, R.string.settings_drawer_advanced,
            R.string.settings_drawer_background, R.string.settings_drawer_close_on_launch, R.string.settings_drawer_remember_position,
            R.string.settings_drawer_show_keyboard, R.string.settings_drawer_fast_scrollbar,
            R.string.settings_search_actions, R.string.settings_notification_dots, R.string.settings_notification_access,
            R.string.settings_hide_drawer_apps, R.string.settings_drawer_folders_first,
            R.string.settings_drawer_work_apps_in_own_tab,
        )
        for (target in targets) {
            val fixture = fixture()
            fixture.height.value = 240.dp
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeDrawer(scenario, fixture, target = target, apps = emptyList())
                val title = context.getString(target)
                val marker = context.getString(R.string.settings_search_match)
                assertTrue("Missing highlighted $title", until {
                    findText(marker) != null && find {
                        it.text?.toString()?.contains(title) == true ||
                            it.contentDescription?.toString()?.contains(title) == true
                    } != null
                })
            }
        }
    }

    @Test
    fun drawerGroupsExpandIndependentlyAndRestoreAdvancedCheckboxes() {
        val fixture = fixture().apply { height.value = 760.dp }
        val horizontal = R.string.settings_drawer_horizontal_scroll
        val advanced = R.string.settings_drawer_advanced
        val close = R.string.settings_drawer_close_on_launch
        val position = R.string.settings_drawer_remember_position
        fun state(id: Int) = drawerControl(id)?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() }
        val collapsed = context.getString(R.string.settings_group_collapsed)
        val expanded = context.getString(R.string.settings_group_expanded)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            assertNotNull(scrollTo { drawerControl(advanced) })
            assertEquals(collapsed, state(horizontal))
            assertEquals(collapsed, state(advanced))
            clickDrawerControl(horizontal)
            assertTrue("Opening the group should reveal its last control", until {
                state(horizontal) == expanded && drawerControl(R.string.settings_page_transition) != null
            })
            clickDrawerControl(advanced)
            assertTrue("Opening Advanced should reveal both checkboxes", until {
                drawerControl(close)?.isCheckable == true && drawerControl(position)?.isCheckable == true
            })
            for (id in listOf(close, position)) {
                assertEquals("android.widget.CheckBox", drawerControl(id)?.className?.toString())
                clickDrawerControl(id)
                assertTrue(until { drawerControl(id)?.isChecked == true })
            }
            assertTrue(fixture.closeOnLaunch.value && fixture.rememberPosition.value)
            assertNotNull(scrollTo { drawerControl(horizontal) })
            assertEquals(expanded, state(horizontal))
            clickDrawerControl(horizontal)
            assertTrue(until { state(horizontal) == collapsed && state(advanced) == expanded })
            scenario.onActivity {
                fixture.registry.value = SaveableStateRegistry(fixture.registry.value.performSave()) { true }
                fixture.visible.value = false
            }
            assertTrue(until { drawerControl(advanced) == null })
            scenario.onActivity { fixture.visible.value = true }
            // The smaller window cannot always show the headers and both options at once.
            assertNotNull(scrollTo { drawerControl(horizontal) })
            assertEquals(collapsed, state(horizontal))
            assertNotNull(scrollTo { drawerControl(advanced) })
            assertEquals(expanded, state(advanced))
            for (id in listOf(close, position)) {
                assertTrue(requireNotNull(scrollTo { drawerControl(id) }).isChecked)
            }
            clickDrawerControl(advanced)
            assertTrue(until { state(advanced) == collapsed && drawerControl(close) == null })
        }
    }

    @Test
    fun drawerPagingSavesOnlyConfirmedEffectsAndLeavesHomeAndOpeningAlone() = automation.withFocusedSettingsWindow {
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(DrawerPreferences.PAGE_TRANSITION, DrawerPreferences.INFINITE_SCROLL)
        val saved = raw.all.filterKeys { it in keys }
        val drawer = DrawerPreferences(context)
        val opening = drawer.transition
        val home = WorkspacePreferences(context).pageTransition
        val infinite = R.string.settings_drawer_infinite_scroll
        val effect = R.string.settings_page_transition
        try {
            drawer.infiniteScroll = false
            drawer.pageTransition = PageTransition.SIMPLE
            ActivityScenario.launch(SettingsActivity::class.java).use {
                // Home has the same title; matching the drawer description must open its own editor.
                val query = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        context.getString(R.string.settings_drawer_page_transition_detail),
                    )
                }
                assertTrue(until { find { it.isEditable }?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, query) == true })
                assertTrue(until { drawerControl(effect)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue("Search should expand the drawer group and highlight its transition", until {
                    findText(context.getString(R.string.settings_search_match)) != null &&
                        findText(context.getString(R.string.settings_app_drawer)) != null && drawerControl(effect) != null
                })
                assertNotNull(scrollTo { drawerControl(infinite)?.takeIf { it.isCheckable } })
                assertEquals("android.widget.CheckBox", drawerControl(infinite)?.className?.toString())
                clickDrawerControl(infinite)
                assertTrue(until { drawer.infiniteScroll && drawerControl(infinite)?.isChecked == true })
                fun radio(id: Int) = findText(context.getString(id))?.let { label ->
                    generateSequence(label) { it.parent }.firstOrNull { it.refresh() && it.isVisibleToUser && it.isCheckable }
                }
                for (action in listOf(R.string.settings_workspace_grid_cancel, R.string.drawer_groups_ok)) {
                    clickDrawerControl(effect)
                    val opened = until { drawerControl(R.string.settings_workspace_grid_cancel) != null }
                    assertTrue(if (opened) "" else "No page effect dialog:\n${visibleTree()}", opened)
                    val simple = requireNotNull(scrollTo { radio(R.string.page_effect_simple) }) { visibleTree() }
                    assertTrue("Expected the saved effect before editing", simple.isChecked)
                    val cube = requireNotNull(scrollTo { radio(R.string.page_effect_cube) }) { visibleTree() }
                    assertTrue(cube.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue("Cube was not selected", until { radio(R.string.page_effect_cube)?.isChecked == true })
                    assertEquals(PageTransition.SIMPLE, drawer.pageTransition)
                    clickDrawerControl(action)
                    assertTrue(until { drawerControl(effect) != null && drawerControl(R.string.page_effect_cube) == null })
                    val expected = if (action == R.string.drawer_groups_ok) PageTransition.CUBE else PageTransition.SIMPLE
                    assertEquals(expected, DrawerPreferences(context).pageTransition)
                }
                assertTrue(DrawerPreferences(context).infiniteScroll)
                assertEquals(home, WorkspacePreferences(context).pageTransition)
                assertEquals(opening, drawer.transition)
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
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

    @Test
    fun expandedHiddenAppsKeepLaterDrawerOptionsReachable() {
        val fixture = fixture()
        val apps = (0 until 5).map { index ->
            LauncherApp(fixture.app.key.copy(packageName = "test.preview$index"), "Preview $index")
        }
        fixture.hidden.value = setOf(apps[0].key, apps[3].key)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture, apps = apps)
            val hide = requireNotNull(scrollTo(context.getString(R.string.settings_hide_drawer_apps)))
            val row = requireNotNull(generateSequence(hide) { it.parent }.firstOrNull { it.isClickable })
            assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertNotNull(scrollTo(apps.last().accessibilityLabel))
            assertNotNull(scrollTo(context.getString(R.string.settings_drawer_folders_first)))
            val work = context.getString(R.string.settings_drawer_work_apps_in_own_tab)
            assertNotNull(scrollTo { find { it.contentDescription?.toString()?.contains(work) == true } })
            clickDrawerControl(R.string.settings_drawer_horizontal_scroll)
            assertNotNull(scrollTo(context.getString(R.string.settings_page_transition)))
            clickDrawerControl(R.string.settings_drawer_advanced)
            assertNotNull(scrollTo(context.getString(R.string.settings_drawer_remember_position)))
            assertNotNull(scrollTo(context.getString(R.string.settings_search_actions)))
            assertNotNull(scrollTo(context.getString(R.string.settings_notification_dots)))
            assertNotNull(scrollTo(context.getString(R.string.settings_notification_access)))
            assertNotNull(scrollTo(context.getString(R.string.settings_drawer_background)))
        }
    }

    @Test
    fun hideAppsExpandsAndKeepsTheRealToggleReachable() {
        val fixture = fixture()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            val label = requireNotNull(scrollTo(context.getString(R.string.settings_hide_drawer_apps)))
            val row = requireNotNull(generateSequence(label) { it.parent }.firstOrNull { it.isClickable })
            assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val appLabel = requireNotNull(scrollTo(fixture.app.accessibilityLabel))
            fun appRow() = findText(fixture.app.accessibilityLabel)?.let { node ->
                generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isCheckable }
            }
            assertNotNull(appLabel)
            assertTrue(requireNotNull(appRow()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { fixture.app.key in fixture.hidden.value })
            assertTrue(requireNotNull(appRow()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { fixture.app.key !in fixture.hidden.value })
        }
    }

    @Test
    fun drawerStyleAndSizeControlsRemainUsableInSmallRtlWindows() = automation.withFocusedSettingsWindow {
        val fixture = fixture()
        fixture.width.value = 180.dp
        fixture.height.value = 240.dp
        fixture.fontScale.value = 2f
        fixture.direction.value = LayoutDirection.Rtl
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            assertTrue("Wait for the initial drawer settings viewport", until { iconSizeSlider() != null && viewport() != null })
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            val sizeLabel = requireNotNull(scrollTo(context.getString(R.string.settings_drawer_icon_size_label)))
            assertTrue(bounds(sizeLabel).width() >= minimum * 2)
            val match = context.getString(R.string.settings_drawer_match_desktop)
            fun checkbox(): AccessibilityNodeInfo? = findText(match)?.let { label ->
                generateSequence(label) { it.parent }.firstOrNull { it.isCheckable && it.isClickable }
            }
            assertNotNull(scrollTo(match))
            assertTrue(requireNotNull(checkbox()).isChecked)
            assertTrue(requireNotNull(checkbox()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !fixture.followHome.value && checkbox()?.isChecked == false })

            val slider = requireNotNull(revealIconSizeSlider()) {
                "Icon size slider was not fully visible; viewport=${viewport()?.let(::bounds)}\n${visibleTree()}"
            }
            assertTrue(bounds(slider).width() >= minimum && bounds(slider).height() >= minimum)
            val plusLabel = context.getString(R.string.settings_icon_size_increase)
            assertNotNull(scrollTo(plusLabel))
            val plus = requireNotNull(revealTouchTarget(minimum) { findText(plusLabel) }) {
                "Increase button was not fully visible; viewport=${viewport()?.let(::bounds)}\n${visibleTree()}"
            }
            assertTrue(
                "Increase button bounds=${bounds(plus)}, minimum=$minimum, viewport=${viewport()?.let(::bounds)}\n${visibleTree()}",
                bounds(plus).width() >= minimum && bounds(plus).height() >= minimum,
            )
            assertTrue(plus.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { fixture.drawerScale.value == 81 })

            assertNotNull(scrollTo(match))
            assertTrue(until { !fixture.followHome.value && fixture.drawerScale.value == 81 && checkbox()?.isChecked == false })
            assertTrue(requireNotNull(checkbox()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val linked = until {
                fixture.followHome.value && fixture.drawerScale.value == 81 && checkbox()?.isChecked == true
            }
            assertTrue(
                if (linked) "" else "Matching state did not reach the checkbox: follow=${fixture.followHome.value}, saved=${fixture.drawerScale.value}, checked=${checkbox()?.isChecked}\n${visibleTree()}",
                linked,
            )
            assertTrue(requireNotNull(checkbox()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val unlinked = until {
                !fixture.followHome.value && fixture.drawerScale.value == 81 && checkbox()?.isChecked == false
            }
            assertTrue(
                if (unlinked) "" else "Independent state did not reach the checkbox: follow=${fixture.followHome.value}, saved=${fixture.drawerScale.value}, checked=${checkbox()?.isChecked}\n${visibleTree()}",
                unlinked,
            )
            val independentSlider = requireNotNull(revealIconSizeSlider())
            assertTrue(independentSlider.isEnabled)
            assertEquals(81f, independentSlider.rangeInfo.current, .001f)

            val style = context.getString(R.string.settings_drawer_style)
            assertNotNull(scrollTo(style))
            fun button(): AccessibilityNodeInfo? = find {
                it.contentDescription?.toString() == style &&
                    generateSequence(it) { node -> node.parent }.any { node -> node.isVisibleToUser && node.isClickable }
            }?.let { node ->
                generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable }
            }
            val dropdown = requireNotNull(revealTouchTarget(minimum, ::button)) {
                "Drawer style button was not fully visible; viewport=${viewport()?.let(::bounds)}\n${visibleTree()}"
            }
            assertTrue(bounds(dropdown).width() >= minimum && bounds(dropdown).height() >= minimum)
            val settingsWindowId = dropdown.windowId
            assertTrue(dropdown.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            fun option(id: Int): AccessibilityNodeInfo? {
                val text = context.getString(id)
                return find { it.windowId != settingsWindowId && it.text?.toString() == text }
                    ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            }
            val options = listOf(
                R.string.settings_drawer_layout_grid,
                R.string.settings_drawer_layout_list,
                R.string.settings_drawer_layout_paged,
            )
            // Popup bounds grow with the Material enter animation.
            fun fullTarget(node: AccessibilityNodeInfo?): Boolean =
                node != null && bounds(node).let { it.width() >= minimum && it.height() >= minimum }
            assertTrue("Layout options must reach 48dp", until { options.all { fullTarget(option(it)) } })
            val rectangles = options.map { bounds(requireNotNull(option(it))) }
            assertTrue(rectangles.zipWithNext().all { (first, second) -> first.top < second.top })
            assertTrue(requireNotNull(option(R.string.settings_drawer_layout_paged)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val layoutUpdated = until {
                fixture.layout.value == DrawerLayoutMode.PAGED && button()?.let {
                    it.windowId == settingsWindowId && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() ==
                        context.getString(R.string.settings_drawer_layout_paged)
                } == true
            }
            assertTrue(if (layoutUpdated) "" else "Expected Horizontal after closing menu: ${fixture.layout.value}\n${visibleTree()}", layoutUpdated)
            val tabTitle = context.getString(R.string.settings_drawer_tab_bar_placement)
            assertNotNull(scrollTo(tabTitle))
            fun tabButton(): AccessibilityNodeInfo? = find {
                it.contentDescription?.toString() == tabTitle &&
                    generateSequence(it) { node -> node.parent }.any { node -> node.isVisibleToUser && node.isClickable }
            }?.let { node ->
                generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable }
            }
            val tabControl = requireNotNull(revealTouchTarget(minimum, ::tabButton)) {
                "Tab placement button was not fully visible; viewport=${viewport()?.let(::bounds)}\n${visibleTree()}"
            }
            assertTrue(bounds(tabControl).width() >= minimum && bounds(tabControl).height() >= minimum)
            assertTrue(tabControl.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val bottom = context.getString(R.string.settings_drawer_tab_bar_bottom)
            fun bottomOption() = option(R.string.settings_drawer_tab_bar_bottom)
            assertTrue("Bottom option must reach 48dp", until { fullTarget(bottomOption()) })
            val bottomRow = requireNotNull(bottomOption())
            assertTrue(bottomRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val placementUpdated = until { fixture.placement.value == DrawerTabBarPlacement.BOTTOM }
            assertTrue(
                if (placementUpdated) "" else "Tab placement was not updated: actual=${fixture.placement.value}",
                placementUpdated,
            )
            val menuDismissed = until {
                tabButton()?.let {
                    it.windowId == settingsWindowId && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == bottom
                } == true
            }
            assertTrue(
                if (menuDismissed) "" else "Tab placement menu did not dismiss: activeWindowId=${automation.settingsRoot(context.packageName)?.windowId}, settingsWindowId=$settingsWindowId, bottomOptionVisible=${bottomOption() != null}\n${visibleTree()}",
                menuDismissed,
            )

            val swipeTitle = context.getString(R.string.drawer_open)
            val gearTitle = context.getString(R.string.settings_drawer_swipe_options)
            val gear = requireNotNull(revealTouchTarget(minimum) {
                findText(gearTitle)?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            })
            val swipeRow = requireNotNull(drawerControl(R.string.drawer_open))
            assertFalse(swipeRow.isCheckable)
            assertEquals(context.getString(R.string.settings_gesture_swipe_up), AccessibilityNodeInfoCompat.wrap(swipeRow).stateDescription?.toString())
            assertEquals(1, countVisibleDescription(swipeTitle))
            assertTrue(bounds(swipeRow).width() >= minimum && bounds(swipeRow).height() >= minimum)
            assertTrue(fullTarget(gear))
            assertNotEquals(swipeRow, gear)
            assertTrue(swipeRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { fullTarget(option(R.string.settings_drawer_open_other)) })
            assertTrue(requireNotNull(option(R.string.settings_drawer_open_other)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                fixture.opening.value == DrawerOpening.OTHER && findText(gearTitle) == null &&
                    findText(swipeTitle)?.windowId == settingsWindowId
            })
        }
    }

    @Test
    fun frequentAppsSwitchWorksInNarrowRtlAtLargeFont() {
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = DrawerPreferences.SHOW_FREQUENT_APPS
        val existed = raw.contains(key)
        val original = raw.getBoolean(key, false)
        val drawer = DrawerPreferences(context)
        try {
            drawer.showFrequentApps = true
            val fixture = fixture()
            fixture.width.value = 180.dp
            fixture.height.value = 240.dp
            fixture.fontScale.value = 2f
            fixture.direction.value = LayoutDirection.Rtl
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeDrawer(scenario, fixture)
                val title = context.getString(R.string.settings_drawer_frequent_apps)
                fun row(): AccessibilityNodeInfo? = findText(title)?.let { label ->
                    generateSequence(label) { it.parent }.firstOrNull {
                        it.isVisibleToUser && it.isCheckable && it.isClickable
                    }
                }
                assertNotNull(scrollTo(title))
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                val control = requireNotNull(row())
                assertTrue(bounds(control).width() >= minimum && bounds(control).height() >= minimum)
                assertTrue(control.isChecked)
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { !drawer.showFrequentApps && row()?.isChecked == false })
                assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { drawer.showFrequentApps && row()?.isChecked == true })
            }
        } finally {
            raw.edit().apply {
                if (existed) putBoolean(key, original) else remove(key)
            }.commit()
        }
    }

    @Test
    fun workTabCheckboxWorksInNarrowRtlAtLargeFont() {
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            DrawerPreferences.FAST_SCROLLBAR, DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED,
            DrawerPreferences.FOLDERS_FIRST,
            DrawerPreferences.LABEL_VISIBLE, DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE,
            DrawerPreferences.WORK_APPS_IN_OWN_TAB, "drawer_work_tab",
        )
        val original = raw.all.filterKeys { it in keys }
        try {
            val preferences = DrawerPreferences(context)
            preferences.workAppsInOwnTab = true
            val fixture = fixture()
            fixture.width.value = 180.dp
            fixture.height.value = 240.dp
            fixture.fontScale.value = 2f
            fixture.direction.value = LayoutDirection.Rtl
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeDrawer(scenario, fixture)
                val title = context.getString(R.string.settings_drawer_work_apps_in_own_tab)
                val description = "$title. ${context.getString(R.string.settings_drawer_work_apps_in_own_tab_detail)}"
                fun row(): AccessibilityNodeInfo? = find {
                    it.isVisibleToUser && it.isCheckable && it.isClickable &&
                        it.contentDescription?.toString() == description
                }
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                val revealed = requireNotNull(scrollTo(minimum, ::row)) {
                    "Could not reveal the work tab checkbox:\n${visibleTree()}"
                }
                assertEquals("android.widget.CheckBox", revealed.className?.toString())
                assertTrue(bounds(revealed).width() >= minimum && bounds(revealed).height() >= minimum)
                assertTrue(revealed.isChecked)
                assertTrue(revealed.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { !preferences.workAppsInOwnTab && row()?.isChecked == false })
                assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { preferences.workAppsInOwnTab && row()?.isChecked == true })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                original.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun fastScrollbarSwitchWorksInNarrowRtlAtLargeFont() {
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = setOf(
            DrawerPreferences.FAST_SCROLLBAR, DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED,
            DrawerPreferences.FOLDERS_FIRST,
            DrawerPreferences.LABEL_VISIBLE, DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT,
            DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE,
        )
        val original = raw.all.filterKeys { it in keys }
        try {
            val preferences = DrawerPreferences(context)
            preferences.fastScrollbar = true
            val fixture = fixture()
            fixture.width.value = 180.dp
            fixture.height.value = 240.dp
            fixture.fontScale.value = 2f
            fixture.direction.value = LayoutDirection.Rtl
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeDrawer(scenario, fixture)
                val title = context.getString(R.string.settings_drawer_fast_scrollbar)
                fun row(): AccessibilityNodeInfo? = findText(title)?.let { label ->
                    generateSequence(label) { it.parent }.firstOrNull {
                        it.isVisibleToUser && it.isCheckable && it.isClickable
                    }
                }
                assertNotNull(scrollTo(title))
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                val control = requireNotNull(row())
                assertTrue(bounds(control).width() >= minimum && bounds(control).height() >= minimum)
                assertTrue(control.isChecked)
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { !preferences.fastScrollbar && row()?.isChecked == false })
                assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { preferences.fastScrollbar && row()?.isChecked == true })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                original.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun searchTargetIsVisibleAndRestoredScrollDoesNotJumpBackToIt() {
        val fixture = fixture()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture, iconHighlighted = true)
            val title = context.getString(R.string.settings_drawer_icon_size)
            fun slider() = iconSizeSlider()
            val revealed = until {
                val area = viewport() ?: return@until false
                val target = slider() ?: return@until false
                val outer = bounds(area)
                val inner = bounds(target)
                target.contentDescription?.toString() == title &&
                    !inner.isEmpty && inner.height() >= (48 * context.resources.displayMetrics.density).roundToInt() - 1 &&
                    inner.top >= outer.top && inner.bottom <= outer.bottom
            }
            assertTrue("The highlighted icon-size slider should be fully visible:\n${visibleTree()}", revealed)
            assertNotNull(findText(title))
            assertNotNull(findText(context.getString(R.string.settings_search_match)))
            val hiddenTitle = context.getString(R.string.settings_hide_drawer_apps)
            val hidden = requireNotNull(scrollTo(hiddenTitle))
            val before = bounds(hidden)
            scenario.onActivity {
                fixture.registry.value = SaveableStateRegistry(fixture.registry.value.performSave()) { true }
                fixture.visible.value = false
            }
            assertTrue(until { findText(hiddenTitle) == null })
            scenario.onActivity { fixture.visible.value = true }
            assertTrue("Restored drawer settings should keep the reader's position", until {
                val restored = findText(hiddenTitle) ?: return@until false
                abs(bounds(restored).top - before.top) <= 2
            })
        }
    }

    @Test
    fun drawerSettingsLabelsAndLinkedSliderUsePageColors() {
        val fixture = fixture()
        val normal = SurfaceStyle()
        val custom = SurfaceStyle(
            surface = Color.rgb(250, 246, 235),
            text = Color.rgb(25, 35, 45),
            accent = Color.rgb(35, 70, 130),
        )
        fun colors(style: SurfaceStyle) = drawerSettingsColors(
            settingsBaseColors(false, LauncherPalette.VESNA).withSettingsStyle(style), style,
        )
        fun containsColor(rect: Rect, color: Int): Boolean {
            val screenshot = automation.takeScreenshot() ?: return false
            try {
                if (!rect.intersect(0, 0, screenshot.width, screenshot.height)) return false
                val minimum = (8 * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
                var matches = 0
                for (y in rect.top until rect.bottom) {
                    for (x in rect.left until rect.right) {
                        if (screenshot.getPixel(x, y) == color && ++matches >= minimum) return true
                    }
                }
                return false
            } finally {
                screenshot.recycle()
            }
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            val labels = listOf(
                context.getString(R.string.settings_drawer_icon_size_label),
                context.getString(R.string.settings_icon_size_value, fixture.homeScale.value),
                context.getString(R.string.settings_drawer_match_desktop),
                context.getString(R.string.settings_drawer_style),
            )
            fun checkLabels(style: SurfaceStyle) {
                val ink = colors(style).onSurface.toArgb()
                assertNotEquals(ComposeColor.Magenta.toArgb(), ink)
                for (label in labels) {
                    fun labelNode() = find { node -> node.text?.toString()?.lineSequence()?.any { it == label } == true }
                    assertNotNull("Missing label: $label", scrollTo(locate = ::labelNode))
                    assertTrue("Expected page ink in $label", until {
                        val node = labelNode() ?: return@until false
                        containsColor(bounds(node), ink)
                    })
                }
            }
            checkLabels(normal)
            scenario.onActivity { fixture.settingsStyle.value = custom }
            checkLabels(custom)
            val dark = SurfaceStyle(
                surface = Color.rgb(20, 22, 32),
                text = Color.rgb(242, 234, 220),
                accent = Color.rgb(160, 185, 240),
                minimumTextContrast = 70,
            )
            scenario.onActivity { fixture.settingsStyle.value = dark }
            checkLabels(dark)
            scenario.onActivity {
                fixture.settingsStyle.value = normal
                fixture.direction.value = LayoutDirection.Rtl
            }
            val slider = requireNotNull(revealIconSizeSlider())
            assertFalse(slider.isEnabled)
            assertFalse(slider.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
            assertTrue("Expected primary-colored linked slider thumb in RTL", until {
                val current = iconSizeSlider() ?: return@until false
                !current.isEnabled && containsColor(bounds(current), colors(normal).primary.toArgb())
            })
            val decreaseDescription = context.getString(R.string.settings_icon_size_decrease)
            val increaseDescription = context.getString(R.string.settings_icon_size_increase)
            fun button(description: String) = find {
                it.isVisibleToUser && it.contentDescription?.toString() == description
            }
            assertTrue(until { button(decreaseDescription) != null && button(increaseDescription) != null })
            val decrease = requireNotNull(button(decreaseDescription))
            val increase = requireNotNull(button(increaseDescription))
            assertFalse(decrease.isEnabled)
            assertFalse(increase.isEnabled)
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            val decreaseBounds = bounds(decrease)
            val increaseBounds = bounds(increase)
            assertTrue(decreaseBounds.width() >= minimum && decreaseBounds.height() >= minimum)
            assertTrue(increaseBounds.width() >= minimum && increaseBounds.height() >= minimum)
            assertTrue(decreaseBounds.centerX() > increaseBounds.centerX())
        }
    }

    @Test
    fun drawerSettingsInkPreservesCustomTextAndMeetsContrast() {
        val light = lightColorScheme(
            primary = ComposeColor(0xFF2A4174),
            secondary = ComposeColor(0xFF52617C),
            onSurface = ComposeColor.Black,
            onSurfaceVariant = ComposeColor.DarkGray,
            surface = ComposeColor(0xFFFAF8FF),
            surfaceContainerHighest = ComposeColor(0xFFE8E7EF),
        )
        val normal = drawerSettingsColors(light, SurfaceStyle())
        assertNotEquals(ComposeColor.Black, normal.onSurface)
        for (fill in listOf(light.surface, light.surfaceContainerHighest)) {
            assertTrue(ColorUtils.calculateContrast(normal.onSurface.toArgb(), fill.toArgb()) >= 4.5)
            assertTrue(ColorUtils.calculateContrast(normal.onSurfaceVariant.toArgb(), fill.toArgb()) >= 4.5)
        }
        val customStyle = SurfaceStyle(surface = 0xFFFAF8FF.toInt(), text = 0xFF5A2342.toInt(), accent = 0xFF344E83.toInt())
        val custom = light.withSettingsStyle(customStyle)
        val preserved = drawerSettingsColors(custom, customStyle)
        assertEquals(custom.onSurface, preserved.onSurface)
        assertEquals(custom.onSurfaceVariant, preserved.onSurfaceVariant)
        assertEquals(ComposeColor(0xFF5A2342), preserved.onSurface)
        assertNotEquals(preserved.onSurface, preserved.onSurfaceVariant)
        for (fill in listOf(custom.surface, custom.surfaceContainerHighest)) {
            assertTrue(ColorUtils.calculateContrast(preserved.onSurface.toArgb(), fill.toArgb()) >= 4.5)
            assertTrue(ColorUtils.calculateContrast(preserved.onSurfaceVariant.toArgb(), fill.toArgb()) >= 4.5)
        }

        val strictStyle = SurfaceStyle(surface = 0xFF101725.toInt(), minimumTextContrast = 70)
        val dark = seedPalette(0xFF375DDF.toInt(), true).withSettingsStyle(strictStyle)
        val strict = drawerSettingsColors(dark, strictStyle)
        for (fill in listOf(dark.surface, dark.surfaceContainerHighest)) {
            assertTrue(ColorUtils.calculateContrast(strict.onSurface.toArgb(), fill.toArgb()) >= 7.0)
            assertTrue(ColorUtils.calculateContrast(strict.onSurfaceVariant.toArgb(), fill.toArgb()) >= 7.0)
        }
    }

    @Test
    fun gridRowArtworkTracksOrientationAndAutomaticWithoutSaving() {
        val grid = mutableStateOf<DrawerGrid?>(DrawerGrid(3, 2, 4, 6))
        val orientation = mutableStateOf(Configuration.ORIENTATION_PORTRAIT)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        var commits = 0
        val scheme = lightColorScheme(primary = ComposeColor.Red)
        val title = context.getString(R.string.settings_drawer_grid)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val config = Configuration(LocalConfiguration.current).apply { this.orientation = orientation.value }
                    CompositionLocalProvider(LocalConfiguration provides config, LocalLayoutDirection provides direction.value) {
                        MaterialTheme(colorScheme = scheme) {
                            Surface(Modifier.safeDrawingPadding()) { Box(Modifier.width(320.dp)) { DrawerGridSetting(grid.value) { commits++ } } }
                        }
                    }
                }
            }
            fun row(): AccessibilityNodeInfo? = findText(title)?.let { node ->
                generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable }
            }
            var diagramDiagnostic = "not sampled"
            fun diagramMatches(rows: Int, columns: Int): Boolean {
                val rect = row()?.let(::bounds) ?: return false
                val density = context.resources.displayMetrics.density
                val width = 48f * density
                val height = 60f * density
                val gap = density
                val side = minOf((width - gap * (columns - 1)) / columns, (height - gap * (rows - 1)) / rows)
                val left = if (direction.value == LayoutDirection.Rtl) rect.left + 8f * density else rect.right - 8f * density - width
                val top = rect.exactCenterY() - height / 2f
                val firstX = left + (width - (side * columns + gap * (columns - 1))) / 2f + side / 2f
                val firstY = top + (height - (side * rows + gap * (rows - 1))) / 2f + side / 2f
                val screenshot = automation.takeScreenshot() ?: return false
                try {
                    fun red(x: Int, y: Int): Boolean {
                        if (x !in 0 until screenshot.width || y !in 0 until screenshot.height) return false
                        val pixel = screenshot.getPixel(x, y)
                        return Color.red(pixel) > 200 && Color.green(pixel) < 50 && Color.blue(pixel) < 50
                    }
                    fun runs(start: Int, end: Int, sample: (Int) -> Boolean): Int {
                        var previous = false
                        var count = 0
                        for (position in start until end) {
                            val current = sample(position)
                            if (current && !previous) count++
                            previous = current
                        }
                        return count
                    }
                    val columnRuns = runs(left.toInt(), (left + width).toInt()) { red(it, firstY.roundToInt()) }
                    val rowRuns = runs(top.toInt(), (top + height).toInt()) { red(firstX.roundToInt(), it) }
                    diagramDiagnostic = "expected rows=$rows columns=$columns, observed rows=$rowRuns columns=$columnRuns, " +
                        "row bounds=$rect, sample x=${firstX.roundToInt()} y=${firstY.roundToInt()}, " +
                        "screenshot=${screenshot.width}x${screenshot.height}, direction=${direction.value}"
                    return columnRuns == columns && rowRuns == rows
                } finally {
                    screenshot.recycle()
                }
            }
            fun automaticArtworkVisible(): Boolean {
                val rect = row()?.let(::bounds) ?: return false
                val density = context.resources.displayMetrics.density
                val width = 48f * density
                val left = if (direction.value == LayoutDirection.Rtl) rect.left + 8f * density else rect.right - 8f * density - width
                val screenshot = automation.takeScreenshot() ?: return false
                try {
                    val artwork = Rect(left.toInt(), rect.top, (left + width).roundToInt(), rect.bottom)
                    if (!artwork.intersect(0, 0, screenshot.width, screenshot.height)) return false
                    for (y in artwork.top until artwork.bottom) for (x in artwork.left until artwork.right) {
                        val pixel = screenshot.getPixel(x, y)
                        if (Color.red(pixel) > 200 && Color.green(pixel) < 50 && Color.blue(pixel) < 50) return true
                    }
                    return false
                } finally {
                    screenshot.recycle()
                }
            }
            assertTrue(until { findText(context.getString(R.string.settings_drawer_grid_description, 3, 2)) != null && diagramMatches(3, 2) })
            assertEquals(0, countVisibleDescription(context.getString(R.string.settings_drawer_grid_description, 3, 2)))
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            assertTrue(bounds(requireNotNull(row())).let { it.width() >= minimum && it.height() >= minimum })
            scenario.onActivity {
                orientation.value = Configuration.ORIENTATION_LANDSCAPE
                direction.value = LayoutDirection.Rtl
            }
            assertTrue(until { findText(context.getString(R.string.settings_drawer_grid_description, 4, 6)) != null && diagramMatches(4, 6) })
            scenario.onActivity { grid.value = DrawerGrid(12, 1, 12, 1) }
            val extremeGrid = until { findText(context.getString(R.string.settings_drawer_grid_description, 12, 1)) != null && diagramMatches(12, 1) }
            assertTrue(if (extremeGrid) "" else "12-by-1 grid: $diagramDiagnostic\n${visibleTree()}", extremeGrid)
            scenario.onActivity { grid.value = null }
            assertTrue(until { findText(context.getString(R.string.settings_drawer_grid_auto)) != null && automaticArtworkVisible() })
            assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val orientationPrefix = "${context.getString(R.string.settings_drawer_grid_orientation)}:"
            assertTrue(until { find { it.contentDescription?.toString()?.startsWith(orientationPrefix) == true } != null })
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            assertEquals(0, commits)
            assertNull(grid.value)
        }
    }

    @Test
    fun drawerColorsArtworkTracksCustomColorsAndRetainsOneActionInRtl() {
        val fixture = fixture()
        fixture.width.value = 260.dp
        fixture.height.value = 560.dp
        fixture.fontScale.value = 2f
        fixture.direction.value = LayoutDirection.Rtl
        val first = Color.rgb(240, 0, 130)
        val second = Color.rgb(0, 130, 170)
        val fill = Color.rgb(240, 250, 240)
        val ink = Color.rgb(24, 36, 24)
        fixture.style.value = SurfaceStyle(surface = fill, text = ink, accent = first)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeDrawer(scenario, fixture)
            val label = context.getString(R.string.settings_style_colors)
            fun row(): AccessibilityNodeInfo? = findText(label)?.let { node ->
                generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable && it.isEnabled }
            }
            assertNotNull(scrollTo(label))
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            assertNotNull(revealTouchTarget(minimum, ::row))
            fun containsColor(color: Int): Boolean {
                val rect = row()?.let(::bounds) ?: return false
                val screenshot = automation.takeScreenshot() ?: return false
                try {
                    if (!rect.intersect(0, 0, screenshot.width, screenshot.height)) return false
                    var count = 0
                    for (y in rect.top until rect.bottom) for (x in rect.left until rect.right) {
                        if (screenshot.getPixel(x, y) == color) count++
                    }
                    return count >= (8 * context.resources.displayMetrics.density).roundToInt()
                } finally {
                    screenshot.recycle()
                }
            }
            assertTrue(until { containsColor(first) && containsColor(fill) && containsColor(ink) })
            assertNull("Decorative sample must not create another accessibility label", findText("Tt"))
            scenario.onActivity { fixture.style.value = fixture.style.value.copy(accent = second) }
            assertTrue(until { containsColor(second) && !containsColor(first) })
            assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { fixture.colorsOpened.value == 1 })
        }
    }

    @Test
    fun drawerGridDialogKeepsAccessibleTargetsInNarrowRtlWithLargeText() {
        val raw = context.getSharedPreferences("vesna_launcher", android.content.Context.MODE_PRIVATE)
        val keys = setOf(DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED, DrawerPreferences.LABEL_VISIBLE, DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT, DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE)
        val previous = raw.all.filterKeys { it in keys }
        val drawer = DrawerPreferences(context)
        try {
            drawer.grid = DrawerGrid(6, 5, 6, 5)
            val fixture = fixture()
            fixture.width.value = 180.dp
            fixture.fontScale.value = 2f
            fixture.direction.value = LayoutDirection.Rtl
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeDrawer(scenario, fixture)
                val title = context.getString(R.string.settings_drawer_grid)
                val label = requireNotNull(scrollTo(title))
                val row = requireNotNull(generateSequence(label) { it.parent }.firstOrNull { it.isClickable })
                assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val orientationPrefix = "${context.getString(R.string.settings_drawer_grid_orientation)}:"
                assertTrue(until { find { it.contentDescription?.toString()?.startsWith(orientationPrefix) == true } != null })
                assertNotNull(scrollTo(context.getString(R.string.settings_workspace_grid_rows)))
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                for (id in listOf(
                    R.string.settings_drawer_grid_more_rows,
                    R.string.settings_drawer_grid_less_rows,
                    R.string.settings_drawer_grid_more_columns,
                    R.string.settings_drawer_grid_less_columns,
                )) {
                    val description = context.getString(id)
                    val target = requireNotNull(revealTouchTarget(minimum) {
                        find { it.isVisibleToUser && it.isEnabled && it.contentDescription?.toString() == description }
                    }) { "Grid control $description was not fully visible:\n${visibleTree()}" }
                    assertTrue(bounds(target).width() >= minimum && bounds(target).height() >= minimum)
                    for ((moreId, lessId) in listOf(
                        R.string.settings_drawer_grid_more_rows to R.string.settings_drawer_grid_less_rows,
                        R.string.settings_drawer_grid_more_columns to R.string.settings_drawer_grid_less_columns,
                    )) {
                        val moreDescription = context.getString(moreId)
                        val lessDescription = context.getString(lessId)
                        val more = find { it.isVisibleToUser && it.contentDescription?.toString() == moreDescription }
                        val less = find { it.isVisibleToUser && it.contentDescription?.toString() == lessDescription }
                        if (more != null && less != null) {
                            val moreBounds = bounds(more)
                            val lessBounds = bounds(less)
                            if (!moreBounds.isEmpty && !lessBounds.isEmpty) {
                                assertFalse(Rect.intersects(moreBounds, lessBounds))
                            }
                        }
                    }
                    assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    automation.waitForIdle(100, 2_000)
                }
                assertEquals(DrawerGrid(6, 5, 6, 5), drawer.grid)
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                automation.waitForIdle(100, 2_000)
                assertEquals(DrawerGrid(6, 5, 6, 5), drawer.grid)
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is String -> putString(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun drawerPreviewReflectsIndependentLabelStyleAndExpansion() {
        val raw = context.getSharedPreferences("vesna_launcher", android.content.Context.MODE_PRIVATE)
        val keys = setOf(DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED, DrawerPreferences.LABEL_VISIBLE, DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT, DrawerPreferences.LABEL_SHADOW, DrawerPreferences.LABEL_SINGLE_LINE, AppearancePreferences.SHOW_APP_NAMES)
        val previous = raw.all.filterKeys { it in keys }
        val drawer = DrawerPreferences(context)
        val appearance = AppearancePreferences(context)
        try {
            appearance.showAppNames = true
            drawer.labelStyle = DrawerLabelStyle(visible = true, fontScalePercent = 100, font = LabelFont.NORMAL, shadow = false, singleLine = true)
            val fixture = fixture()
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeDrawer(scenario, fixture)
                assertTrue(until { tiles(scenario).size == 1 })
                val initial = tiles(scenario).single()
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                val optionsTitle = context.getString(R.string.settings_label_options)
                fun clickable(title: String): AccessibilityNodeInfo? = findText(title)?.let { node ->
                    generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable && it.isEnabled }
                }
                assertNotNull(scrollTo(optionsTitle))
                val button = requireNotNull(revealTouchTarget(minimum) { clickable(optionsTitle) }) {
                    "Label options button was not fully visible:\n${visibleTree()}"
                }
                assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Label options must actually expand", until {
                    clickable(optionsTitle)?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } ==
                        context.getString(R.string.settings_group_expanded)
                })
                assertTrue(drawer.labelStyle.visible)
                assertTrue(appearance.showAppNames)

                val sizeTitle = context.getString(R.string.settings_label_font_size)
                assertNotNull(scrollTo(sizeTitle))
                val slider = requireNotNull(revealTouchTarget(minimum) { find { it.rangeInfo != null && it.contentDescription?.toString() == sizeTitle && it.isEnabled } }) {
                    "Label size slider was not fully visible:\n${visibleTree()}"
                }
                assertEquals(1, countVisibleDescription(sizeTitle))
                assertEquals(80f, slider.rangeInfo.min, .001f)
                assertEquals(130f, slider.rangeInfo.max, .001f)
                assertEquals(100f, slider.rangeInfo.current, .001f)
                assertTrue(slider.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
                val arguments = Bundle().apply {
                    putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 130f)
                }
                assertTrue(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, arguments))
                assertTrue(until { drawer.labelStyle.fontScalePercent == 130 })
                val fontTitle = context.getString(R.string.settings_label_font)
                assertNotNull(scrollTo(fontTitle))
                val font = requireNotNull(revealTouchTarget(minimum) { clickable(fontTitle) })
                assertTrue(font.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val lightTitle = context.getString(R.string.label_typography_light)
                assertTrue(until { clickable(lightTitle) != null })
                assertTrue(requireNotNull(clickable(lightTitle)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    drawer.labelStyle.font == LabelFont.LIGHT &&
                        clickable(fontTitle)?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == lightTitle
                })
                for (id in listOf(R.string.settings_label_shadow, R.string.settings_label_single_line)) {
                    val title = context.getString(id)
                    assertNotNull(scrollTo(title))
                    val control = requireNotNull(revealTouchTarget(minimum) { findText(title)?.let { label -> generateSequence(label) { it.parent }.firstOrNull { it.isVisibleToUser && it.isCheckable && it.isClickable && it.isEnabled } } })
                    assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                assertTrue(until { drawer.labelStyle == DrawerLabelStyle(true, 130, LabelFont.LIGHT, true, false) })
                assertTrue(until {
                    tiles(scenario).singleOrNull()?.let {
                        it.textSize > initial.textSize && it.maxLines == 2 && it.shadowRadius > 0f &&
                            it.typeface == Typeface.create("sans-serif-light", Typeface.NORMAL)
                    } == true
                })
                drawer.labelStyle = drawer.labelStyle.copy(visible = false)
                assertTrue(until { tiles(scenario).singleOrNull()?.visibility == View.INVISIBLE })
                assertTrue(appearance.showAppNames)
                assertNotNull(scrollTo(sizeTitle))
                val disabledSlider = requireNotNull(revealTouchTarget(minimum) { find { it.rangeInfo != null && it.contentDescription?.toString() == sizeTitle } }) {
                    "Disabled label size slider was not fully visible:\n${visibleTree()}"
                }
                assertFalse(disabledSlider.isEnabled)
                assertFalse(disabledSlider.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
            }
        } finally {
            raw.edit().apply {
                keys.forEach { remove(it) }
                previous.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is String -> putString(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun drawerPreviewUpdatesWhenSearchSurfacePreferenceChanges() {
        val preferences = SurfaceStylePreferences(context)
        val previous = preferences.get(StyleSurface.DRAWER_SEARCH).surface
        val first = 0xFF9F4E89.toInt()
        val second = 0xFF3A817A.toInt()
        fun visible(color: Int): Boolean {
            val image = automation.takeScreenshot() ?: return false
            try {
                for (y in 0 until image.height step 3) {
                    for (x in 0 until image.width step 3) {
                        if (image.getPixel(x, y) == color) return true
                    }
                }
                return false
            } finally {
                image.recycle()
            }
        }
        try {
            preferences.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, first)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeDrawer(scenario, fixture())
                assertTrue("Initial search override is missing from the drawer preview", until { visible(first) })
                scenario.onActivity { preferences.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, second) }
                assertTrue("Updated search override is missing from the drawer preview", until { visible(second) && !visible(first) })
                scenario.onActivity { preferences.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, null) }
                assertTrue("Reset search override remains in the drawer preview", until { !visible(second) })
            }
        } finally {
            preferences.set(StyleSurface.DRAWER_SEARCH, StyleColorRole.SURFACE, previous)
        }
    }

    @Test
    fun drawerPreviewUsesResolvedPaletteRolesAndSearchOverridesInBothThemes() {
        val file = "drawer-palette-preview-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int) = context.getSharedPreferences(file, mode)
        }
        val system = ResolvedPalette(
            LauncherPalette.SYSTEM,
            LauncherPalette.VESNA.lightScheme.copy(
                surface = ComposeColor(0xFFFFF7F2), surfaceContainer = ComposeColor(0xFFFFE8D6),
                surfaceContainerHigh = ComposeColor(0xFFF4E0CF), secondary = ComposeColor(0xFF765665),
            ),
            LauncherPalette.VESNA.darkScheme.copy(
                surface = ComposeColor(0xFF17101F), surfaceContainer = ComposeColor(0xFF292033),
                surfaceContainerHigh = ComposeColor(0xFF3B283C), secondary = ComposeColor(0xFFD9B5C8),
            ),
        )
        isolated.installPalette(system)
        val palette = mutableStateOf(LauncherPalette.VESNA)
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val style = mutableStateOf(SurfaceStyle())
        val searchStyle = mutableStateOf(SurfaceStyle())
        val description = "Drawer palette preview fixture"
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides isolated) {
                            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                                Box(Modifier.width(320.dp).height(190.dp).clearAndSetSemantics { contentDescription = description }) {
                                    DrawerSettingsPreviewContent(
                                        apps = emptyList(), hiddenApps = emptySet(),
                                        access = DrawerProfileAccess(setOf(1L, 2L), true, personalSerial = 1L, workSerial = 2L),
                                        groups = DrawerGroups(), layoutMode = DrawerLayoutMode.GRID,
                                        placement = DrawerTabBarPlacement.TOP, iconPercent = 100,
                                        labelStyle = DrawerLabelStyle(), background = DrawerBackgroundMode.THEME,
                                        style = style.value, searchStyle = searchStyle.value, palette = palette.value,
                                        themeMode = mode.value, modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
                fun containsColors(expected: Set<Int>): Boolean {
                    val node = find { it.contentDescription?.toString() == description } ?: return false
                    val area = bounds(node)
                    val image = automation.takeScreenshot() ?: return false
                    try {
                        if (!area.intersect(0, 0, image.width, image.height)) return false
                        val found = mutableSetOf<Int>()
                        for (y in area.top until area.bottom step 2) {
                            for (x in area.left until area.right step 2) {
                                val color = image.getPixel(x, y)
                                if (color in expected) found.add(color)
                            }
                        }
                        return found.containsAll(expected)
                    } finally {
                        image.recycle()
                    }
                }
                for (selected in listOf(LauncherPalette.VESNA, LauncherPalette.OCEAN, LauncherPalette.SYSTEM)) {
                    for (dark in listOf(false, true)) {
                        scenario.onActivity {
                            palette.value = selected
                            mode.value = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
                        }
                        val scheme = if (selected == LauncherPalette.SYSTEM) system.scheme(dark)
                            else if (dark) selected.darkScheme else selected.lightScheme
                        val accent = SurfaceStyle().effectiveAccent(scheme.secondary.toArgb(), scheme.surface.toArgb())
                        assertTrue("Missing $selected ${if (dark) "dark" else "light"} preview roles", until {
                            containsColors(setOf(scheme.surface.toArgb(), scheme.surfaceContainer.toArgb(),
                                scheme.surfaceContainerHigh.toArgb(), accent))
                        })
                    }
                }
                val drawerOverride = SurfaceStyle(surface = 0xFFF6EDD9.toInt(), text = Color.BLACK, accent = 0xFF685112.toInt())
                val searchOverride = SurfaceStyle(surface = 0xFFE2CCE8.toInt(), text = Color.BLACK)
                scenario.onActivity {
                    style.value = drawerOverride
                    searchStyle.value = searchOverride
                }
                val accent = drawerOverride.effectiveAccent(drawerOverride.accent!!, drawerOverride.surface!!)
                assertTrue("Custom drawer and search colors must remain visible", until {
                    containsColors(setOf(drawerOverride.surface!!, searchOverride.surface!!, accent))
                })
            }
        } finally {
            context.deleteSharedPreferences(file)
        }
    }

    @Test
    fun nestedOnlyFolderPreviewRendersGenericGlyphAcrossProfileChanges() {
        val personal = LauncherApp(AppKey("preview.personal", "Main", 1), "Personal fixture", ColorDrawable(Color.RED))
        val work = LauncherApp(AppKey("preview.work", "Work", 2), "Work fixture", ColorDrawable(Color.GREEN))
        val hidden = LauncherApp(AppKey("preview.hidden", "Hidden", 1), "Hidden fixture", ColorDrawable(Color.BLUE))
        val child = DrawerFolder(id = "preview:child", title = "B Child", includedApps = listOf(work.key, hidden.key, personal.key))
        val parent = DrawerFolder(id = "preview:parent", title = "A Parent", folderIds = listOf(child.id))
        val groups = DrawerGroups().addingFolder(child).addingFolder(parent)
        val access = mutableStateOf<DrawerProfileAccess?>(DrawerProfileAccess(setOf(1L, 2L), true, personalSerial = 1L, workSerial = 2L))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerSettingsPreviewContent(
                            apps = listOf(personal, work, hidden), hiddenApps = setOf(hidden.key),
                            access = access.value, groups = groups, layoutMode = DrawerLayoutMode.GRID,
                            placement = DrawerTabBarPlacement.NONE, iconPercent = 100,
                            labelStyle = DrawerLabelStyle(), background = DrawerBackgroundMode.THEME,
                            style = SurfaceStyle(), palette = LauncherPalette.VESNA, themeMode = ThemeMode.LIGHT,
                            modifier = Modifier.width(320.dp).height(
                                drawerSettingsPreviewHeight(DrawerLayoutMode.GRID, DrawerTabBarPlacement.NONE, 100),
                            ),
                        )
                    }
                }
            }
            fun folderColors(title: String?): Set<Int>? {
                var result: Set<Int>? = null
                scenario.onActivity { activity ->
                    fun visit(view: View) {
                        if (result != null) return
                        if (view is AppIconView && view.findViewById<TextView>(R.id.app_label).text.toString() == title) {
                            val visible = Rect()
                            val icon = view.findViewById<ImageView>(R.id.app_icon)
                            if (view.getGlobalVisibleRect(visible) && icon.isLaidOut && icon.width > 0 && icon.height > 0) {
                                val bitmap = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
                                try {
                                    icon.draw(Canvas(bitmap))
                                    val pixels = IntArray(bitmap.width * bitmap.height)
                                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                                    result = pixels.toSet()
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                        }
                        if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
                    }
                    visit(activity.window.decorView)
                }
                return result
            }
            fun genericParent(): Boolean {
                val colors = folderColors(parent.title) ?: return false
                return colors.containsAll(setOf(Color.rgb(53, 81, 94), Color.rgb(104, 124, 133), Color.rgb(224, 224, 224))) &&
                    colors.none { it == Color.RED || it == Color.GREEN || it == Color.BLUE }
            }
            fun childColors(includeWork: Boolean): Boolean {
                val colors = folderColors(child.title) ?: return false
                return Color.RED in colors && (Color.GREEN in colors) == includeWork && Color.BLUE !in colors
            }
            assertTrue(until { genericParent() && childColors(false) })
            scenario.onActivity { access.value = null }
            assertTrue(until { folderColors(parent.title) == null && folderColors(child.title) == null })
            scenario.onActivity {
                access.value = DrawerProfileAccess(setOf(1L), false, reportedSerials = setOf(1L, 2L), personalSerial = 1L, workSerial = 2L)
            }
            assertTrue(until { genericParent() && childColors(false) })
            scenario.onActivity { access.value = DrawerProfileAccess(setOf(1L, 2L), true, personalSerial = 1L, workSerial = 2L) }
            assertTrue(until { genericParent() && childColors(false) })
        }
    }

    @Test
    fun drawerGridPreviewKeepsLargeTextAndArtworkAtDenseSettings() {
        val app = LauncherApp(AppKey("test.chrome", "Chrome", 1), "Chrome", ColorDrawable(Color.RED))
        val grid = DrawerGrid(12, 5, 12, 5)
        val labelStyle = mutableStateOf(DrawerLabelStyle(singleLine = true))
        val iconPercent = mutableStateOf(100)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val configuration = Configuration(activity.resources.configuration).apply { fontScale = 2f }
                val configured = activity.createConfigurationContext(configuration)
                activity.setContent {
                    CompositionLocalProvider(
                        LocalContext provides configured,
                        LocalConfiguration provides configuration,
                        LocalDensity provides Density(configured.resources.displayMetrics.density, configuration.fontScale),
                    ) {
                        VesnaTheme(dark = false) {
                            DrawerSettingsPreviewContent(
                                apps = listOf(app), hiddenApps = emptySet(),
                                access = DrawerProfileAccess(setOf(1L), true, personalSerial = 1L),
                                groups = DrawerGroups(), layoutMode = DrawerLayoutMode.GRID,
                                placement = DrawerTabBarPlacement.NONE, iconPercent = iconPercent.value,
                                labelStyle = labelStyle.value, background = DrawerBackgroundMode.THEME,
                                style = SurfaceStyle(), palette = LauncherPalette.VESNA, themeMode = ThemeMode.LIGHT,
                                grid = grid,
                                modifier = Modifier.width(260.dp).height(
                                    drawerSettingsPreviewHeight(
                                        DrawerLayoutMode.GRID, DrawerTabBarPlacement.NONE, iconPercent.value,
                                        labelStyle = labelStyle.value, grid = grid,
                                    ),
                                ),
                            )
                        }
                    }
                }
            }
            for (singleLine in listOf(true, false)) for (percent in listOf(100, 125)) {
                scenario.onActivity {
                    labelStyle.value = labelStyle.value.copy(singleLine = singleLine)
                    iconPercent.value = percent
                }
                assertTrue(until {
                    tiles(scenario).singleOrNull()?.let {
                        it.scale == percent / 100f && it.maxLines == if (singleLine) 1 else 2
                    } == true
                })
                scenario.onActivity { activity ->
                    var tile: AppIconView? = null
                    fun visit(view: View) {
                        if (view is AppIconView && view.findViewById<TextView>(R.id.app_label).text.toString() == "Chrome") tile = view
                        if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
                    }
                    visit(activity.window.decorView)
                    val rendered = requireNotNull(tile)
                    val art = rendered.findViewById<ImageView>(R.id.app_icon)
                    val label = rendered.findViewById<TextView>(R.id.app_label)
                    val expected = ((43.5f * activity.resources.displayMetrics.density).roundToInt() * percent / 100f).roundToInt()
                    assertEquals(expected, art.width)
                    assertEquals(expected, art.height)
                    assertEquals(if (singleLine) 1 else 2, label.maxLines)
                    val textLayout = requireNotNull(label.layout)
                    assertEquals(0, textLayout.getEllipsisCount(0))
                    assertTrue(textLayout.getLineBottom(textLayout.lineCount - 1) <= label.height - label.compoundPaddingTop - label.compoundPaddingBottom)
                    val labelPosition = IntArray(2)
                    val tilePosition = IntArray(2)
                    label.getLocationOnScreen(labelPosition)
                    rendered.getLocationOnScreen(tilePosition)
                    assertTrue(labelPosition[1] + label.height <= tilePosition[1] + rendered.height)
                    assertTrue(generateSequence(rendered as View?) { it.parent as? View }.any {
                        it.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    })
                    assertTrue("Five configured columns must retain their width beyond the preview", rendered.width * 5 > (260 * rendered.resources.displayMetrics.density).roundToInt())
                }
            }
        }
    }

    @Test
    fun drawerPreviewUpdatesFolderOrderWhenFoldersFirstChanges() {
        val app = LauncherApp(AppKey("test.order", "Alpha", 1), "Alpha", ColorDrawable(Color.RED))
        val folder = DrawerFolder(id = "test:folder", title = "Zulu")
        val groups = DrawerGroups().addingFolder(folder)
        val foldersFirst = mutableStateOf(false)
        val grid = DrawerGrid(6, 2, 6, 2)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerSettingsPreviewContent(
                            apps = listOf(app), hiddenApps = emptySet(),
                            access = DrawerProfileAccess(setOf(1L), true, personalSerial = 1L),
                            groups = groups, layoutMode = DrawerLayoutMode.GRID,
                            placement = DrawerTabBarPlacement.NONE, iconPercent = 100,
                            labelStyle = DrawerLabelStyle(), background = DrawerBackgroundMode.THEME,
                            style = SurfaceStyle(), palette = LauncherPalette.VESNA, themeMode = ThemeMode.LIGHT,
                            grid = grid, foldersFirst = foldersFirst.value,
                            modifier = Modifier.width(320.dp).height(
                                drawerSettingsPreviewHeight(DrawerLayoutMode.GRID, DrawerTabBarPlacement.NONE, 100, grid = grid),
                            ),
                        )
                    }
                }
            }
            assertTrue(until { tiles(scenario).map { it.label } == listOf("Alpha", "Zulu") })
            scenario.onActivity { foldersFirst.value = true }
            assertTrue(until { tiles(scenario).map { it.label } == listOf("Zulu", "Alpha") })
            scenario.onActivity { foldersFirst.value = false }
            assertTrue(until { tiles(scenario).map { it.label } == listOf("Alpha", "Zulu") })
        }
    }

    @Test
    fun drawerPreviewUsesConfiguredColumnsWithoutReintroducingHiddenApps() {
        val apps = (0 until 8).map { index ->
            LauncherApp(AppKey("test.columns.$index", "App$index", 1), "Sample $index", ColorDrawable(android.graphics.Color.RED))
        }
        val hidden = mutableStateOf(setOf(apps[0].key))
        val grid = mutableStateOf(DrawerGrid(6, 2, 6, 2))
        val layout = mutableStateOf(DrawerLayoutMode.GRID)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerSettingsPreviewContent(
                            apps = apps, hiddenApps = hidden.value,
                            access = DrawerProfileAccess(setOf(1L), true, personalSerial = 1L),
                            groups = DrawerGroups(), layoutMode = layout.value, placement = DrawerTabBarPlacement.NONE,
                            iconPercent = 100, labelStyle = DrawerLabelStyle(), background = DrawerBackgroundMode.THEME,
                            style = SurfaceStyle(), palette = LauncherPalette.VESNA, themeMode = ThemeMode.LIGHT,
                            grid = grid.value,
                            modifier = Modifier.width(320.dp).height(
                                drawerSettingsPreviewHeight(layout.value, DrawerTabBarPlacement.NONE, 100, grid = grid.value),
                            ),
                        )
                    }
                }
            }
            assertTrue(until {
                val visible = tiles(scenario)
                visible.size == 2 && visible.none { it.label == apps[0].label }
            })
            scenario.onActivity { grid.value = DrawerGrid(6, 4, 6, 4) }
            assertTrue(until {
                val visible = tiles(scenario)
                visible.size == 4 && visible.none { it.label == apps[0].label }
            })
            scenario.onActivity { layout.value = DrawerLayoutMode.LIST }
            assertTrue(until { tiles(scenario).size == 1 })
        }
    }

    @Test
    fun tabsAndSamplesFollowAccessibleProfilesPlacementLayoutAndDirection() {
        val personal = LauncherApp(AppKey("test.personal", "Personal", 1), "Personal sample", ColorDrawable(android.graphics.Color.RED))
        val work = LauncherApp(AppKey("test.work", "Work", 2), "Work sample", ColorDrawable(android.graphics.Color.BLUE))
        val clone = LauncherApp(AppKey("test.clone", "Clone", 0), "Clone sample", ColorDrawable(android.graphics.Color.GREEN))
        val privateApp = LauncherApp(AppKey("test.private", "Private", 3), "Private sample", ColorDrawable(android.graphics.Color.YELLOW))
        val folder = DrawerFolder(id = "collection:folder", title = "Z Folder")
        val access = mutableStateOf(DrawerProfileAccess(setOf(1L), true, personalSerial = 1L))
        val placement = mutableStateOf(DrawerTabBarPlacement.TOP)
        val workAppsInOwnTab = mutableStateOf(true)
        val layout = mutableStateOf(DrawerLayoutMode.GRID)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val hidden = mutableStateOf<Set<AppKey>>(emptySet())
        val groups = mutableStateOf(DrawerGroups())
        val style = mutableStateOf(SurfaceStyle())
        val theme = mutableStateOf(ThemeMode.LIGHT)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                        VesnaTheme(dark = false) {
                            DrawerSettingsPreviewContent(
                                apps = listOf(personal, work, clone, privateApp), hiddenApps = hidden.value, access = access.value,
                                groups = groups.value, layoutMode = layout.value, placement = placement.value,
                                workAppsInOwnTab = workAppsInOwnTab.value,
                                iconPercent = 100, labelStyle = DrawerLabelStyle(), background = DrawerBackgroundMode.THEME,
                                style = style.value, palette = LauncherPalette.VESNA, themeMode = theme.value,
                                modifier = Modifier.width(320.dp).height(drawerSettingsPreviewHeight(layout.value, placement.value, 100)),
                            )
                        }
                    }
                }
            }
            assertTrue(until { tab(scenario, R.id.drawer_tab_apps) != null && tiles(scenario).size == 1 })
            assertNull("No Work tab without a work profile", tab(scenario, R.id.drawer_tab_work))
            assertEquals(listOf(personal.label), tiles(scenario).map { it.label })
            scenario.onActivity {
                access.value = DrawerProfileAccess(setOf(1L), true, reportedSerials = setOf(0L, 1L, 3L), personalSerial = 1L, nonWorkSerials = setOf(0L, 3L))
            }
            assertTrue(until {
                tab(scenario, R.id.drawer_tab_work) == null && tiles(scenario).map { it.label } == listOf(personal.label)
            })
            scenario.onActivity {
                groups.value = DrawerGroups(tabs = listOf(DrawerTab(title = "Collection", id = "collection", apps = listOf(personal.key), folderIds = listOf(folder.id))), folders = listOf(folder))
            }
            assertTrue(until { tiles(scenario).isEmpty() })
            scenario.onActivity { placement.value = DrawerTabBarPlacement.NONE }
            assertTrue(until { tiles(scenario).map { it.label } == listOf(personal.label, folder.title) })
            scenario.onActivity { placement.value = DrawerTabBarPlacement.TOP }
            assertTrue(until { tiles(scenario).isEmpty() })
            scenario.onActivity { groups.value = DrawerGroups() }
            assertTrue(until { tiles(scenario).map { it.label } == listOf(personal.label) })
            scenario.onActivity {
                style.value = SurfaceStyle(surface = 0xFF101510.toInt(), text = 0xFFFAF8FA.toInt(), accent = 0xFF8298D2.toInt())
                theme.value = ThemeMode.DARK
            }
            assertTrue(until {
                tiles(scenario).singleOrNull()?.textColor ==
                    style.value.readableText(requireNotNull(style.value.text), requireNotNull(style.value.surface))
            })
            scenario.onActivity {
                access.value = DrawerProfileAccess(setOf(1L), false, reportedSerials = setOf(1L, 2L), personalSerial = 1L, workSerial = 2L)
            }
            assertTrue(until { tab(scenario, R.id.drawer_tab_work) != null })
            scenario.onActivity {
                workAppsInOwnTab.value = false
                access.value = DrawerProfileAccess(setOf(1L, 2L), true, personalSerial = 1L, workSerial = 2L)
            }
            assertTrue(until {
                tab(scenario, R.id.drawer_tab_work) == null &&
                    tab(scenario, R.id.drawer_tab_apps) != null &&
                    tiles(scenario).map { it.label }.toSet() == setOf(personal.label, work.label)
            })
            scenario.onActivity {
                access.value = DrawerProfileAccess(
                    setOf(1L), false, reportedSerials = setOf(1L, 2L), quietSerials = setOf(2L), personalSerial = 1L, workSerial = 2L,
                )
            }
            assertTrue(until { tiles(scenario).map { it.label } == listOf(personal.label) })
            scenario.onActivity {
                workAppsInOwnTab.value = true
                access.value = DrawerProfileAccess(setOf(1L), false, reportedSerials = setOf(1L, 2L), personalSerial = 1L, workSerial = 2L)
            }
            assertTrue(until { tab(scenario, R.id.drawer_tab_work) != null })
            val appsTab = requireNotNull(tab(scenario, R.id.drawer_tab_apps))
            val workTab = requireNotNull(tab(scenario, R.id.drawer_tab_work))
            assertTrue(appsTab.selected)
            assertFalse(workTab.selected)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, workTab.accessibility)
            assertTrue(appsTab.bounds.bottom <= tiles(scenario).single().bounds.top)
            assertTrue(appsTab.bounds.right <= workTab.bounds.left)
            assertEquals(listOf(personal.label), tiles(scenario).map { it.label })

            scenario.onActivity {
                placement.value = DrawerTabBarPlacement.BOTTOM
                direction.value = LayoutDirection.Rtl
            }
            assertTrue(until {
                val apps = tab(scenario, R.id.drawer_tab_apps) ?: return@until false
                val other = tab(scenario, R.id.drawer_tab_work) ?: return@until false
                apps.bounds.top >= tiles(scenario).single().bounds.bottom && other.bounds.right <= apps.bounds.left
            })
            scenario.onActivity {
                placement.value = DrawerTabBarPlacement.NONE
                access.value = DrawerProfileAccess(setOf(1L, 2L), true, personalSerial = 1L, workSerial = 2L)
            }
            assertTrue(until { tab(scenario, R.id.drawer_tab_apps) == null && tiles(scenario).map { it.label } == listOf(personal.label) })
            scenario.onActivity { hidden.value = setOf(personal.key) }
            assertTrue(until { tiles(scenario).isEmpty() })
            scenario.onActivity { access.value = DrawerProfileAccess(setOf(1L), false, reportedSerials = setOf(1L, 2L), personalSerial = 1L, workSerial = 2L) }
            assertTrue("Locked or quiet profile content must disappear", until { tiles(scenario).isEmpty() })
            scenario.onActivity {
                hidden.value = emptySet()
                layout.value = DrawerLayoutMode.LIST
            }
            assertTrue(until { tiles(scenario).singleOrNull()?.orientation == LinearLayout.HORIZONTAL })
            scenario.onActivity { layout.value = DrawerLayoutMode.PAGED }
            assertTrue(until { tiles(scenario).singleOrNull()?.orientation == LinearLayout.VERTICAL })
            assertNull(findText(personal.label))
            assertNull(findText(context.getString(R.string.drawer_tab_apps)))
        }
    }

    @Test
    fun previewUpdatesAppsTabNameAndColorWithoutRecoloringOtherTabs() {
        val custom = DrawerTab(id = "preview:other", title = "Other fixture", color = Color.RED)
        val groups = mutableStateOf(DrawerGroups(tabs = listOf(custom)))
        val style = mutableStateOf(SurfaceStyle())
        val theme = mutableStateOf(ThemeMode.LIGHT)
        data class Snapshot(val label: String, val description: String?, val ink: Int, val bounds: Rect)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DrawerSettingsPreviewContent(
                            apps = emptyList(), hiddenApps = emptySet(),
                            access = DrawerProfileAccess(setOf(1L, 2L), true, personalSerial = 1L, workSerial = 2L),
                            groups = groups.value, layoutMode = DrawerLayoutMode.GRID,
                            placement = DrawerTabBarPlacement.TOP, iconPercent = 100, labelStyle = DrawerLabelStyle(),
                            background = DrawerBackgroundMode.THEME, style = style.value, palette = LauncherPalette.VESNA,
                            themeMode = theme.value, modifier = Modifier.width(320.dp).height(
                                drawerSettingsPreviewHeight(DrawerLayoutMode.GRID, DrawerTabBarPlacement.TOP, 100),
                            ),
                        )
                    }
                }
            }
            fun snapshot(predicate: (TextView) -> Boolean): Snapshot? {
                var result: Snapshot? = null
                scenario.onActivity { activity ->
                    fun visit(view: View) {
                        if (result != null) return
                        if (view is TextView && view.isShown && view.width > 0 && view.height > 0 && predicate(view)) {
                            val location = IntArray(2)
                            view.getLocationOnScreen(location)
                            result = Snapshot(
                                view.text.toString(), view.contentDescription?.toString(), view.currentTextColor,
                                Rect(location[0], location[1], location[0] + view.width, location[1] + view.height),
                            )
                        }
                        if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
                    }
                    visit(activity.window.decorView)
                }
                return result
            }
            fun apps() = snapshot { it.id == R.id.drawer_tab_apps }
            fun work() = snapshot { it.id == R.id.drawer_tab_work }
            fun other() = snapshot { it.id == View.NO_ID && it.text.toString() == custom.title }
            fun fills(vararg items: Snapshot): List<Int>? {
                val screenshot = automation.takeScreenshot() ?: return null
                try {
                    return items.map { item ->
                        val x = item.bounds.centerX()
                        val y = item.bounds.top + item.bounds.height() / 8
                        if (x !in 0 until screenshot.width || y !in 0 until screenshot.height) return null
                        screenshot.getPixel(x, y)
                    }
                } finally {
                    screenshot.recycle()
                }
            }
            val defaultStyle = SurfaceStyle()
            val light = LauncherPalette.VESNA.lightScheme
            val defaultAppsFill = defaultStyle.effectiveAccent(light.secondary.toArgb(), light.surface.toArgb())
            val defaultAppsInk = defaultStyle.readableText(Color.BLACK, defaultAppsFill)
            val defaultOtherFill = light.surfaceContainer.toArgb()
            val darkOtherFill = context.paletteColors(LauncherPalette.VESNA).scheme(true).surfaceContainer.toArgb()
            val defaultLabel = context.getString(R.string.drawer_tab_apps)
            assertTrue("Default tabs were not rendered", until {
                val item = apps() ?: return@until false
                val workItem = work() ?: return@until false
                val otherItem = other() ?: return@until false
                item.label == defaultLabel && item.description == defaultLabel && item.ink == defaultAppsInk &&
                    fills(item, workItem, otherItem) == listOf(defaultAppsFill, defaultOtherFill, defaultOtherFill)
            })
            scenario.onActivity { groups.value = groups.value.copy(appsTabTitle = "Personalized", appsTabColor = Color.BLUE) }
            assertTrue("Custom Apps appearance was not rendered", until {
                val item = apps() ?: return@until false
                val workItem = work() ?: return@until false
                val otherItem = other() ?: return@until false
                item.label == "Personalized" && item.description == "Personalized" && item.ink == Color.WHITE &&
                    fills(item, workItem, otherItem) == listOf(Color.BLUE, defaultOtherFill, defaultOtherFill)
            })
            assertNull(findText("Personalized"))
            scenario.onActivity { groups.value = groups.value.copy(appsTabTitle = "", appsTabColor = Color.RED) }
            assertTrue("Unnamed Apps appearance was not rendered", until {
                val item = apps() ?: return@until false
                val workItem = work() ?: return@until false
                val otherItem = other() ?: return@until false
                item.label.isEmpty() && item.description == context.getString(R.string.drawer_tab_unnamed) &&
                    item.ink == Color.BLACK &&
                    fills(item, workItem, otherItem) == listOf(Color.RED, defaultOtherFill, defaultOtherFill)
            })
            scenario.onActivity {
                theme.value = ThemeMode.DARK
                style.value = SurfaceStyle(accent = Color.GREEN)
            }
            assertTrue("Theme change did not preserve the Apps color", until {
                val item = apps() ?: return@until false
                val workItem = work() ?: return@until false
                val otherItem = other() ?: return@until false
                item.label.isEmpty() && item.description == context.getString(R.string.drawer_tab_unnamed) &&
                    item.ink == Color.BLACK &&
                    fills(item, workItem, otherItem) == listOf(Color.RED, darkOtherFill, darkOtherFill)
            })
            scenario.onActivity {
                groups.value = groups.value.copy(appsTabTitle = null, appsTabColor = null)
                style.value = SurfaceStyle()
                theme.value = ThemeMode.LIGHT
            }
            assertTrue("Default Apps appearance was not restored", until {
                val item = apps() ?: return@until false
                val workItem = work() ?: return@until false
                val otherItem = other() ?: return@until false
                item.label == defaultLabel && item.description == defaultLabel && item.ink == defaultAppsInk &&
                    fills(item, workItem, otherItem) == listOf(defaultAppsFill, defaultOtherFill, defaultOtherFill)
            })
        }
    }

    private fun fixture(): Fixture {
        val users = context.getSystemService(UserManager::class.java)
        val serial = users.getSerialNumberForUser(Process.myUserHandle())
        return Fixture(LauncherApp(AppKey("test.preview", "Preview", serial), "Preview fixture", ColorDrawable(android.graphics.Color.RED)))
    }

    private fun composeDrawer(scenario: ActivityScenario<SettingsActivity>, fixture: Fixture, iconHighlighted: Boolean = false, target: Int? = null, apps: List<LauncherApp> = listOf(fixture.app)) {
        scenario.onActivity { activity ->
            activity.setContent {
                val density = LocalDensity.current
                val pageColors = drawerSettingsColors(
                    settingsBaseColors(false, LauncherPalette.VESNA).withSettingsStyle(fixture.settingsStyle.value),
                    fixture.settingsStyle.value,
                )
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fixture.fontScale.value),
                    LocalLayoutDirection provides fixture.direction.value,
                ) {
                    VesnaTheme(dark = false, colorScheme = pageColors) {
                        CompositionLocalProvider(LocalContentColor provides ComposeColor.Magenta) {
                            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                                Box(Modifier.width(fixture.width.value).height(fixture.height.value).background(pageColors.surface)) {
                                    if (fixture.visible.value) {
                                        CompositionLocalProvider(LocalSaveableStateRegistry provides fixture.registry.value) {
                                            DrawerAppSettings(
                                                opening = fixture.opening.value, onOpeningChanged = { fixture.opening.value = it },
                                                layoutMode = fixture.layout.value, onLayoutModeSelected = { fixture.layout.value = it },
                                                tabBarPlacement = fixture.placement.value, onTabBarPlacementSelected = { fixture.placement.value = it },
                                                background = DrawerBackgroundMode.THEME, onBackgroundSelected = {},
                                                closeOnLaunch = fixture.closeOnLaunch.value, onCloseOnLaunchChanged = { fixture.closeOnLaunch.value = it },
                                                rememberPosition = fixture.rememberPosition.value, onRememberPositionChanged = { fixture.rememberPosition.value = it },
                                                showKeyboard = false, onShowKeyboardChanged = {},
                                                searchActions = false, onSearchActionsChanged = {},
                                                iconPercent = fixture.drawerScale.value, onIconPercentChanged = { fixture.drawerScale.value = it },
                                                followHome = fixture.followHome.value, onFollowHomeChanged = { fixture.followHome.value = it },
                                                notificationDots = false, onNotificationDotsChanged = {},
                                                notificationAccessGranted = false, onNotificationAccessClicked = {},
                                                apps = apps, hiddenApps = fixture.hidden.value, onHiddenChanged = { key, hidden -> fixture.hidden.value = if (hidden) fixture.hidden.value + key else fixture.hidden.value - key },
                                                hideHighlighted = target == R.string.settings_hide_drawer_apps, layoutHighlighted = false, tabBarPlacementHighlighted = false,
                                                backgroundHighlighted = target == R.string.settings_drawer_background, closeOnLaunchHighlighted = target == R.string.settings_drawer_close_on_launch,
                                                rememberPositionHighlighted = target == R.string.settings_drawer_remember_position, showKeyboardHighlighted = target == R.string.settings_drawer_show_keyboard,
                                                searchActionsHighlighted = target == R.string.settings_search_actions, followHomeHighlighted = false,
                                                notificationDotsHighlighted = target == R.string.settings_notification_dots, notificationAccessHighlighted = target == R.string.settings_notification_access,
                                                iconSizeHighlighted = iconHighlighted, smartFoldersHighlighted = target == R.string.settings_smart_folders,
                                                homeIconPercent = fixture.homeScale.value,
                                                style = fixture.style.value, palette = LauncherPalette.VESNA, themeMode = ThemeMode.LIGHT,
                                                onOpenColors = { fixture.colorsOpened.value++ },
                                                onOpenGroups = {},
                                                searchTarget = target,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun tiles(scenario: ActivityScenario<SettingsActivity>): List<Tile> {
        val result = mutableListOf<Tile>()
        scenario.onActivity { activity ->
            fun visit(view: View) {
                if (view is AppIconView) {
                    val visible = Rect()
                    if (view.getGlobalVisibleRect(visible)) {
                        val art = view.findViewById<ImageView>(R.id.app_icon)
                        val label = view.findViewById<TextView>(R.id.app_label)
                        result += Tile(label.text.toString(), visible, art.width, view.artworkScale, view.orientation, label.currentTextColor, label.visibility, label.textSize, label.maxLines, label.shadowRadius, label.typeface)
                    }
                }
                if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
            visit(activity.window.decorView)
        }
        return result
    }

    private fun tab(scenario: ActivityScenario<SettingsActivity>, id: Int): Tab? {
        var result: Tab? = null
        scenario.onActivity { activity ->
            activity.window.decorView.findViewById<TextView>(id)?.let { view ->
                val visible = Rect()
                if (view.getGlobalVisibleRect(visible)) result = Tab(visible, view.isSelected, view.importantForAccessibility)
            }
        }
        return result
    }

    private fun viewport(): AccessibilityNodeInfo? = find { it.isScrollable }

    private fun iconSizeSlider(): AccessibilityNodeInfo? = find { node ->
        node.rangeInfo != null && node.contentDescription?.toString() == context.getString(R.string.settings_drawer_icon_size)
    }

    private fun revealIconSizeSlider(): AccessibilityNodeInfo? =
        revealTouchTarget((48 * context.resources.displayMetrics.density).roundToInt() - 1, ::iconSizeSlider)

    private fun revealTouchTarget(minimum: Int, locate: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? =
        scrollTo(minimum, locate)

    private fun countVisibleDescription(description: String): Int {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun count(node: AccessibilityNodeInfo): Int {
            var result = if (node.isVisibleToUser && node.contentDescription?.toString() == description) 1 else 0
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { result += count(it) }
            }
            return result
        }
        return automation.settingsRoot(context.packageName)?.let(::count) ?: 0
    }

    private fun visibleTree(): String {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val result = StringBuilder()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            val range = node.rangeInfo
            result.append("  ".repeat(depth)).append(node.className)
                .append(" text=").append(node.text)
                .append(" description=").append(node.contentDescription)
                .append(" enabled=").append(node.isEnabled)
                .append(" visible=").append(node.isVisibleToUser)
                .append(" range=").append(range?.let { "${it.min}..${it.max}=${it.current}" })
                .append(" bounds=").append(bounds(node)).append('\n')
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it, depth + 1) }
        }
        automation.settingsRoot(context.packageName)?.let { visit(it, 0) }
        return result.toString()
    }

    private fun scrollTo(text: String): AccessibilityNodeInfo? = scrollTo { findText(text) }

    private fun scrollTo(minimum: Int = 1, locate: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        automation.waitForIdle(100, 2_000)
        val deadline = SystemClock.uptimeMillis() + 45_000
        for (forward in listOf(false, true)) {
            while (SystemClock.uptimeMillis() < deadline) {
                val node = locate()
                val container = node?.parent?.let { parent ->
                    generateSequence(parent) { it.parent }.firstOrNull {
                        it.isScrollable || it.className?.toString() == "android.widget.ScrollView"
                    }
                } ?: viewport() ?: find { it.className?.toString() == "android.widget.ScrollView" }
                if (container != null && !container.refresh()) {
                    automation.waitForIdle(100, 2_000)
                    continue
                }
                val area = container?.let(::bounds)
                val rect = node?.let(::bounds)
                if (node != null && rect != null && !rect.isEmpty && rect.width() >= minimum && rect.height() >= minimum) {
                    if (minimum == 1 && (container == null || area == null || area.isEmpty || !Rect.intersects(rect, area))) return node
                    if (container != null && area != null && !area.isEmpty && Rect.intersects(rect, area) &&
                        (minimum == 1 || (rect.width() <= area.width() && rect.height() <= area.height()))
                    ) {
                        val towardCenter = when {
                            minimum > 1 && rect.top < area.top -> false
                            minimum > 1 && rect.bottom > area.bottom -> true
                            rect.centerY() < area.top + area.height() / 4 -> false
                            rect.centerY() > area.bottom - area.height() / 4 -> true
                            else -> null
                        }
                        val centerAction = if (towardCenter == true) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        if (towardCenter != null && container.actionList.any { it.id == centerAction }) {
                            swipe(area, towardCenter, container.windowId)
                            continue
                        }
                        if (minimum == 1 || area.contains(rect)) return node
                    }
                }
                if (container == null || area == null || area.isEmpty) break
                val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (container.actionList.none { it.id == action }) break
                swipe(area, forward, container.windowId)
            }
            check(SystemClock.uptimeMillis() < deadline) { "Scrolling stalled before reaching a boundary:\n${visibleTree()}" }
        }
        return null
    }

    private fun swipe(area: Rect, forward: Boolean, windowId: Int) {
        val resources = context.resources
        val metrics = resources.displayMetrics
        val inset = (4 * metrics.density).roundToInt().coerceAtLeast(1)
            .coerceAtMost((area.width() / 2).coerceAtLeast(1))
        val margin = (24 * metrics.density).roundToInt().coerceAtLeast(1)
        fun barHeight(name: String): Int {
            val id = resources.getIdentifier(name, "dimen", "android")
            return if (id != 0) resources.getDimensionPixelSize(id) else 0
        }
        val safeRegion = Rect(margin, barHeight("status_bar_height") + margin,
            metrics.widthPixels - margin, metrics.heightPixels - barHeight("navigation_bar_height") - margin)
        val intersection = Rect(area)
        check(intersection.intersect(safeRegion)) {
            "Empty safe scrolling intersection: viewport=$area, safeRegion=$safeRegion"
        }
        val edgeX = if (metrics.widthPixels - area.right > area.left) area.right - inset else area.left + inset
        val x = edgeX.coerceIn(intersection.left, intersection.right - 1)
        val distance = intersection.height() / 4
        check(distance * 2 > ViewConfiguration.get(context).scaledTouchSlop) {
            "Swipe is too short to exceed touch slop: viewport=$area, safeRegion=$safeRegion"
        }
        val center = intersection.centerY().coerceIn(intersection.top, intersection.bottom - 1)
        val start = (center + if (forward) distance else -distance).coerceIn(intersection.top, intersection.bottom - 1)
        val end = (center + if (forward) -distance else distance).coerceIn(intersection.top, intersection.bottom - 1)
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, y: Int) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("Touch injection failed", automation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        var y = start
        send(MotionEvent.ACTION_DOWN, y)
        try {
            repeat(3) { step ->
                SystemClock.sleep(20)
                y = start + (end - start) * (step + 1) / 3
                send(MotionEvent.ACTION_MOVE, y)
            }
            // Stop before lifting so a fling cannot skip a short accessibility node.
            SystemClock.sleep(110)
            send(MotionEvent.ACTION_MOVE, y)
            SystemClock.sleep(20)
        } finally {
            send(MotionEvent.ACTION_UP, y)
        }
        automation.waitForIdle(50, 1_500)
        var activeWindowId = automation.settingsRoot(context.packageName)?.windowId
        if (activeWindowId == null) {
            until {
                activeWindowId = automation.settingsRoot(context.packageName)?.windowId
                activeWindowId != null
            }
        }
        check(activeWindowId == windowId) {
            "Active window changed while scrolling viewport=$area; expected=$windowId, active=$activeWindowId\n${visibleTree()}"
        }
    }

    private fun findText(text: String): AccessibilityNodeInfo? = find { node ->
        node.text?.lineSequence()?.any { it == text } == true || node.contentDescription?.lineSequence()?.any { it == text } == true
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (!node.refresh()) return null
            if (node.isVisibleToUser && predicate(node)) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it)?.let { found -> return found } }
            return null
        }
        return automation.settingsRoot(context.packageName)?.let(::visit)
    }

    private fun bounds(node: AccessibilityNodeInfo): Rect = Rect().also(node::getBoundsInScreen)

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
