package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedSettingsScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation
    private val backCount = AtomicInteger()
    private val colorsCount = AtomicInteger()
    private val searchStyleCount = AtomicInteger()
    private lateinit var preferenceName: String
    private lateinit var preferences: FeedPreferences
    private var registry = SaveableStateRegistry(null) { true }
    private var rtl = false
    private var largeText = false
    private var narrow = false
    private var dark = false
    private var fixedViewport = false
    private var searchTarget by mutableStateOf<Int?>(null)

    @Before
    fun setUp() {
        preferenceName = "feed-settings-${UUID.randomUUID()}"
        preferences = FeedPreferences(context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)).apply {
            showBeforeFirstPage = true
            edgeSwipe = false
            showFrequentApps = true
            frequentAppRows = 1
            showFrequentShortcuts = true
            suggestedShortcutRows = 1
            showKeyboardOnOpen = false
        }
    }

    @After
    fun tearDown() {
        context.deleteSharedPreferences(preferenceName)
    }

    @Test
    fun appRowsAreDraftedRestoredCancelledAndSaved() {
        launch().use { scenario ->
            click(R.string.feed_settings_frequent_apps_options)
            assertPreview(rows = 1)
            assertDisabled(R.string.feed_settings_decrease_app_rows)
            click(R.string.feed_settings_increase_app_rows)
            assertPreview(rows = 2)
            assertEquals(1, preferences.frequentAppRows)

            recreate(scenario, preserveState = true)
            assertPreview(rows = 2)
            click(R.string.drawer_groups_cancel)
            assertEquals(1, preferences.frequentAppRows)
            click(R.string.feed_settings_frequent_apps_options)
            assertPreview(rows = 1)
            click(R.string.feed_settings_increase_app_rows)
            assertPreview(rows = 2)
            click(R.string.feed_settings_increase_app_rows)
            assertPreview(rows = 3)
            assertDisabled(R.string.feed_settings_increase_app_rows)
            click(R.string.drawer_groups_ok)
            assertTrue(until { preferences.frequentAppRows == 3 })

            recreate(scenario, preserveState = false)
            click(R.string.feed_settings_frequent_apps_options)
            assertPreview(rows = 3)
            click(R.string.feed_settings_decrease_app_rows)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { nodes { it.contentDescription?.toString() == text(R.string.feed_settings_frequent_apps_options) && it.isClickable }.isNotEmpty() })
            assertEquals(3, preferences.frequentAppRows)
            assertEquals(0, backCount.get())
            click(R.string.feed_settings_frequent_apps_options)
            assertPreview(rows = 3)
            click(R.string.drawer_groups_cancel)
        }
    }

    @Test
    fun togglesAndShortcutRowsPersistIndependentlyAndStayBounded() {
        launch().use { scenario ->
            toggle(R.string.feed_settings_before_first, expected = true)
            assertFalse(preferences.showBeforeFirstPage)
            assertFalse(preferences.edgeSwipe)
            assertTrue(preferences.showFrequentApps)
            click(R.string.feed_settings_advanced)
            toggle(R.string.feed_settings_edge_swipe, expected = false)
            toggle(R.string.feed_settings_frequent_apps, expected = true)
            toggle(R.string.feed_settings_frequent_shortcuts, expected = true)
            toggle(R.string.feed_settings_keyboard, expected = false)
            assertTrue(preferences.edgeSwipe)
            assertFalse(preferences.showFrequentApps)
            assertFalse(preferences.showFrequentShortcuts)
            assertTrue(preferences.showKeyboardOnOpen)
            assertEquals(1, preferences.frequentAppRows)

            click(R.string.feed_settings_frequent_apps_options)
            assertPreview(rows = 1)
            click(R.string.drawer_groups_cancel)
            assertDisabled(R.string.feed_settings_decrease_shortcut_rows)
            click(R.string.feed_settings_increase_shortcut_rows)
            assertShortcutRows(2)
            click(R.string.feed_settings_increase_shortcut_rows)
            assertShortcutRows(3)
            assertDisabled(R.string.feed_settings_increase_shortcut_rows)
            assertEquals(1, preferences.frequentAppRows)

            recreate(scenario, preserveState = false)
            assertChecked(R.string.feed_settings_before_first, false)
            click(R.string.feed_settings_advanced)
            assertChecked(R.string.feed_settings_edge_swipe, true)
            assertChecked(R.string.feed_settings_frequent_apps, false)
            assertChecked(R.string.feed_settings_frequent_shortcuts, false)
            assertChecked(R.string.feed_settings_keyboard, true)
            assertDisabled(R.string.feed_settings_increase_shortcut_rows)
            click(R.string.feed_settings_decrease_shortcut_rows)
            assertShortcutRows(2)
            click(R.string.feed_settings_decrease_shortcut_rows)
            assertShortcutRows(1)
            assertDisabled(R.string.feed_settings_decrease_shortcut_rows)
            scenario.onActivity { preferences.edgeSwipe = false }
            assertChecked(R.string.feed_settings_edge_swipe, false)
            assertFalse(preferences.showFrequentApps)
        }
    }

    @Test
    fun keyboardDisablesWithFeedSearchAndPreservesItsStoredValue() {
        preferences.showKeyboardOnOpen = true
        val styles = SurfaceStylePreferences(isolatedContext(context))
        styles.feedSearchEnabled = false
        launch(target = R.string.feed_settings_keyboard).use { scenario ->
            val disabledKeyboard = awaitNode(text(R.string.feed_settings_keyboard)) {
                it.isCheckable && it.hasLabel(text(R.string.feed_settings_keyboard)) && !it.isEnabled
            }
            assertTrue(disabledKeyboard.isChecked)
            assertFalse(disabledKeyboard.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val visible = visibleBounds(disabledKeyboard)
            assertFalse(visible.isEmpty)
            tapAt(visible.exactCenterX(), visible.exactCenterY())
            assertTrue(preferences.showKeyboardOnOpen)

            scenario.onActivity { styles.feedSearchEnabled = true }
            assertTrue(until {
                nodes { it.isCheckable && it.hasLabel(text(R.string.feed_settings_keyboard)) && it.isEnabled && it.isChecked }.isNotEmpty()
            })
            recreate(scenario, preserveState = true)
            assertChecked(R.string.feed_settings_keyboard, true)
            toggle(R.string.feed_settings_keyboard, expected = true)
            assertFalse(preferences.showKeyboardOnOpen)

            scenario.onActivity { styles.feedSearchEnabled = false }
            assertTrue(until {
                nodes { it.isCheckable && it.hasLabel(text(R.string.feed_settings_keyboard)) && !it.isEnabled && !it.isChecked }.isNotEmpty()
            })
            scenario.onActivity { styles.feedSearchEnabled = true }
            assertChecked(R.string.feed_settings_keyboard, false)
        }
    }

    @Test
    fun indexedKeyboardSettingIsRevealedAndHighlighted() {
        launch(target = R.string.feed_settings_keyboard).use { scenario ->
            assertTargetRevealed(R.string.feed_settings_keyboard)
            toggle(R.string.feed_settings_keyboard, expected = false)
            assertTrue(preferences.showKeyboardOnOpen)
            scenario.onActivity { searchTarget = R.string.feed_settings_edge_swipe }
            assertTargetRevealed(R.string.feed_settings_edge_swipe)
            assertEquals(
                text(R.string.settings_group_expanded),
                AccessibilityNodeInfoCompat.wrap(node(R.string.feed_settings_advanced)).stateDescription?.toString(),
            )
            toggle(R.string.feed_settings_edge_swipe, expected = false)
            assertTrue(preferences.edgeSwipe)
            recreate(scenario, preserveState = true)
            assertTargetRevealed(R.string.feed_settings_edge_swipe)
            assertChecked(R.string.feed_settings_edge_swipe, true)
        }
    }

    @Test
    fun indexedSliderTargetIsRevealedAfterTargetChangeAndRecreation() {
        launch(rtl = true, largeText = true, narrow = true, dark = true, target = R.string.feed_settings_keyboard).use { scenario ->
            assertTargetRevealed(R.string.feed_settings_keyboard)
            scenario.onActivity { searchTarget = R.string.feed_settings_suggested_rows }
            val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
            fun assertSliderRevealed() {
                val revealed = until {
                    val marker = nodes { it.hasOwnTextLine(text(R.string.settings_search_match)) && it.isVisibleToUser }.isNotEmpty()
                    val snapshot = sliderSnapshot()
                    val visible = snapshot?.let { visibleBounds(it) }
                    marker && snapshot != null && snapshot.isVisibleToUser && visible != null &&
                        visible.width() >= minimum && visible.height() >= minimum
                }
                assertTrue(if (revealed) "" else "Search marker and slider not visible:\n${accessibilityTree()}", revealed)
            }
            assertSliderRevealed()
            recreate(scenario, preserveState = true)
            assertSliderRevealed()
        }
    }

    @Test
    fun indexedAppRowsOpenOnceAndCancelTheDraft() {
        launch(target = R.string.feed_settings_frequent_app_rows).use { scenario ->
            val revealed = until {
                nodes { it.isClickable && it.className?.toString() == "android.widget.Button" && it.hasLabel(text(R.string.feed_settings_increase_app_rows)) }.isNotEmpty() &&
                    nodes { it.hasOwnTextLine(text(R.string.settings_search_match)) }.isNotEmpty()
            }
            assertTrue(if (revealed) "" else "App rows not revealed:\n${accessibilityTree()}", revealed)
            click(R.string.feed_settings_increase_app_rows)
            assertPreview(rows = 2)
            assertEquals(1, preferences.frequentAppRows)
            recreate(scenario, preserveState = true)
            assertPreview(rows = 2)
            click(R.string.drawer_groups_cancel)

            recreate(scenario, preserveState = true)
            assertTrue(until {
                nodes { it.isClickable && it.hasLabel(text(R.string.feed_settings_frequent_apps_options)) }.isNotEmpty()
            })
            automation.waitForIdle(200, 2_000)
            assertTrue(nodes { it.hasLabel(text(R.string.feed_settings_increase_app_rows)) }.isEmpty())
            assertEquals(1, preferences.frequentAppRows)
        }
    }

    @Test
    fun navigationCallbacksAreInvokedByToolbarSystemBackColorsAndSearchStyle() {
        launch().use {
            assertTouchTarget(node(R.string.settings_style_colors))
            click(R.string.settings_style_colors)
            assertTrue(until { colorsCount.get() == 1 })
            click(R.string.feed_settings_search_style)
            assertTrue(until { searchStyleCount.get() == 1 })
            click(R.string.feed_settings_back)
            assertTrue(until { backCount.get() == 1 })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { backCount.get() == 2 })
        }
    }

    @Test
    fun previewMatchesThreeFeedColumnsAt360DpAndDoubleFontScale() {
        launch(largeText = true, fixedViewport = true, target = R.string.feed_settings_frequent_app_rows).use {
            assertPreview(rows = 1, columns = 3)
        }
    }

    @Test
    fun previewMatchesFiveFeedColumnsAt360DpInRtl() {
        launch(rtl = true, fixedViewport = true, target = R.string.feed_settings_frequent_app_rows).use {
            assertPreview(rows = 1, columns = 5)
        }
    }

    @Test
    fun narrowRtlLargeTextKeepsControlsReachableAndSeparate() {
        launch(rtl = true, largeText = true, narrow = true, dark = true).use {
            val options = node(R.string.feed_settings_frequent_apps_options)
            val apps = checkable(R.string.feed_settings_frequent_apps)
            assertTouchTarget(apps)
            assertTouchTarget(options)
            val appBounds = Rect().also(apps::getBoundsInScreen)
            val optionBounds = Rect().also(options::getBoundsInScreen)
            assertFalse(Rect.intersects(appBounds, optionBounds))
            assertTrue(appBounds.right <= optionBounds.left)
            assertTrue(preferences.showFrequentApps)
            tapAt(appBounds.exactCenterX(), appBounds.exactCenterY())
            assertTrue(until { !preferences.showFrequentApps })
            tapAt(appBounds.exactCenterX(), appBounds.exactCenterY())
            assertTrue(until { preferences.showFrequentApps })
            val textX = optionBounds.right + 24 * context.resources.displayMetrics.density
            tapAt(textX, optionBounds.exactCenterY())
            assertTrue(until { !preferences.showFrequentApps })
            tapAt(textX, optionBounds.exactCenterY())
            assertTrue(until { preferences.showFrequentApps })
            val focusedApps = checkable(R.string.feed_settings_frequent_apps)
            assertTrue(focusedApps.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            assertTrue(until { !preferences.showFrequentApps })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            assertTrue(until { preferences.showFrequentApps })
            val currentOptions = node(R.string.feed_settings_frequent_apps_options)
            val currentOptionBounds = Rect().also(currentOptions::getBoundsInScreen)
            tapAt(currentOptionBounds.exactCenterX(), currentOptionBounds.exactCenterY())
            assertTrue(preferences.showFrequentApps)
            assertPreview(rows = 1)
            click(R.string.drawer_groups_cancel)
            click(R.string.feed_settings_advanced)
            for (id in listOf(
                R.string.feed_settings_before_first,
                R.string.feed_settings_edge_swipe,
                R.string.feed_settings_frequent_apps,
                R.string.feed_settings_frequent_shortcuts,
                R.string.feed_settings_keyboard,
            )) {
                val control = checkable(id)
                assertTouchTarget(control)
                val wasChecked = control.isChecked
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertChecked(id, !wasChecked)
            }
            click(R.string.feed_settings_frequent_apps_options)
            assertPreview(rows = 1)
            assertTouchTarget(node(R.string.feed_settings_increase_app_rows))
            click(R.string.feed_settings_increase_app_rows)
            click(R.string.drawer_groups_ok)
            assertTrue(until { preferences.frequentAppRows == 2 })
            assertTouchTarget(node(R.string.feed_settings_increase_shortcut_rows))
            click(R.string.feed_settings_increase_shortcut_rows)
            assertTrue(until { preferences.suggestedShortcutRows == 2 })
            assertTouchTarget(node(R.string.settings_style_colors))
            click(R.string.settings_style_colors)
            assertTrue(until { colorsCount.get() == 1 })
            click(R.string.feed_settings_search_style)
            assertTrue(until { searchStyleCount.get() == 1 })
        }
    }

    @Test
    fun feedTargetsCanBeRevealedAndTouchedInBothDirectionsAtDoubleScale() {
        launch(rtl = true, narrow = true, dark = true, largeText = true).use {
            assertTouchTarget(node(R.string.feed_settings_search_style))

            val options = node(R.string.feed_settings_frequent_apps_options)
            assertTouchTarget(options)
            val optionBounds = visibleBounds(options)
            tapAt(optionBounds.exactCenterX(), optionBounds.exactCenterY())
            assertPreview(rows = 1)
            assertTrue(preferences.showFrequentApps)
            click(R.string.drawer_groups_cancel)

            val searchStyle = node(R.string.feed_settings_search_style)
            assertTouchTarget(searchStyle)
            val searchBounds = visibleBounds(searchStyle)
            tapAt(searchBounds.exactCenterX(), searchBounds.exactCenterY())
            assertTrue(until { searchStyleCount.get() == 1 })
        }
    }

    @Test
    fun frequentAppsGearAndSwitchHaveSeparateLtrTouchTargets() {
        launch().use {
            val options = node(R.string.feed_settings_frequent_apps_options)
            val apps = checkable(R.string.feed_settings_frequent_apps)
            assertTouchTarget(apps)
            assertTouchTarget(options)
            val appBounds = Rect().also(apps::getBoundsInScreen)
            val optionBounds = Rect().also(options::getBoundsInScreen)
            assertFalse(Rect.intersects(appBounds, optionBounds))
            assertTrue(optionBounds.right <= appBounds.left)
            tapAt(appBounds.exactCenterX(), appBounds.exactCenterY())
            assertTrue(until { !preferences.showFrequentApps })
            val currentOptions = node(R.string.feed_settings_frequent_apps_options)
            val currentOptionBounds = Rect().also(currentOptions::getBoundsInScreen)
            tapAt(currentOptionBounds.exactCenterX(), currentOptionBounds.exactCenterY())
            assertTrue(!preferences.showFrequentApps)
            assertPreview(rows = 1)
            click(R.string.drawer_groups_cancel)
            assertTrue(!preferences.showFrequentApps)
        }
    }

    @Test
    fun shortcutSliderSupportsProgressTouchAndPersistence() {
        launch().use { scenario ->
            val control = slider()
            assertTouchTarget(control)
            assertEquals(1f, control.rangeInfo.min, 0f)
            assertEquals(3f, control.rangeInfo.max, 0f)
            assertEquals(1f, control.rangeInfo.current, 0f)
            assertDisabled(R.string.feed_settings_decrease_shortcut_rows)
            assertEquals(1, preferences.frequentAppRows)

            setSlider(3f)
            assertTrue(until { preferences.suggestedShortcutRows == 3 })
            assertDisabled(R.string.feed_settings_increase_shortcut_rows)
            assertEquals(1, preferences.frequentAppRows)
            setSlider(1f)
            assertTrue(until { preferences.suggestedShortcutRows == 1 })
            assertEquals(1, preferences.frequentAppRows)
            touchSlider(.95f)
            assertTrue(until { preferences.suggestedShortcutRows == 3 })
            assertEquals(1, preferences.frequentAppRows)
            touchSlider(.05f)
            assertTrue(until { preferences.suggestedShortcutRows == 1 })
            assertEquals(1, preferences.frequentAppRows)
            setSlider(1.6f)
            assertTrue(until { preferences.suggestedShortcutRows == 2 })
            assertEquals(1, preferences.frequentAppRows)
            recreate(scenario, preserveState = false)
            assertEquals(2f, slider().rangeInfo.current, 0f)
            assertEquals(2, preferences.suggestedShortcutRows)
            assertEquals(1, preferences.frequentAppRows)
        }
    }

    @Test
    fun shortcutSliderSupportsRtlKeyboardAtDoubleFontScale() {
        launch(rtl = true, largeText = true, narrow = true, dark = true, target = R.string.feed_settings_suggested_rows).use {
            val control = slider()
            val increase = node(R.string.feed_settings_increase_shortcut_rows)
            val decrease = node(R.string.feed_settings_decrease_shortcut_rows)
            assertTouchTarget(control)
            assertTouchTarget(increase)
            assertTouchTarget(decrease)
            val increaseBounds = Rect().also(increase::getBoundsInScreen)
            val decreaseBounds = Rect().also(decrease::getBoundsInScreen)
            assertTrue(increaseBounds.centerX() < decreaseBounds.centerX())
            assertTrue(slider().performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertSliderFocused(1)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSliderFocused(2)
            val twoRows = context.resources.getQuantityString(R.plurals.feed_settings_rows, 2, 2)
            assertTrue(nodes { it.text?.toString() == twoRows && !visibleBounds(it).isEmpty }.isNotEmpty())
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertSliderFocused(1)
        }
    }

    @Test
    fun shortcutSliderFocusDuringInitialSearchRevealRemainsFullyVisible() {
        launch(rtl = true, largeText = true, narrow = true, dark = true).use { scenario ->
            val titleVisible = until {
                nodes { it.hasOwnTextLine(text(R.string.feed_settings_page_title)) && it.isVisibleToUser }.isNotEmpty()
            }
            assertTrue(if (titleVisible) "" else "Page title not visible:\n${accessibilityTree()}", titleVisible)
            scenario.onActivity { searchTarget = R.string.feed_settings_suggested_rows }
            val revealed = until {
                val marker = nodes { it.hasOwnTextLine(text(R.string.settings_search_match)) && it.isVisibleToUser }.isNotEmpty()
                val snapshot = sliderSnapshot()
                marker && snapshot != null && snapshot.isVisibleToUser && !visibleBounds(snapshot).isEmpty
            }
            assertTrue(if (revealed) "" else "Search marker and slider not visible:\n${accessibilityTree()}", revealed)
            var ancestor = sliderSnapshot()?.parent
            while (ancestor != null && !ancestor.isScrollable) ancestor = ancestor.parent
            val viewport = ancestor?.let { visibleBounds(it) }
            assertTrue("Scroll viewport unavailable:\n${accessibilityTree()}", viewport != null && !viewport.isEmpty)
            val bounds = viewport!!
            val x = minOf(bounds.left + 4f * context.resources.displayMetrics.density, bounds.right - 1f)
            val startY = bounds.exactCenterY()
            val endY = startY - bounds.height() / 12f
            val downTime = SystemClock.uptimeMillis()
            var y = startY
            fun inject(action: Int) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
                try {
                    assertTrue(automation.injectInputEvent(event, true))
                } finally {
                    event.recycle()
                }
            }
            try {
                inject(MotionEvent.ACTION_DOWN)
                for (step in 1..5) {
                    SystemClock.sleep(40)
                    y = startY + (endY - startY) * step / 5f
                    inject(MotionEvent.ACTION_MOVE)
                }
                val freshSlider = sliderSnapshot()?.takeIf { it.isVisibleToUser && !visibleBounds(it).isEmpty }
                assertTrue("Fresh slider unavailable:\n${accessibilityTree()}", freshSlider != null)
                val focused = freshSlider!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                assertTrue(if (focused) "" else "Could not focus slider:\n${accessibilityTree()}", focused)
            } finally {
                inject(MotionEvent.ACTION_UP)
            }
            assertSliderFocused(1)
            assertTrue(until {
                nodes { it.hasOwnTextLine(text(R.string.settings_search_match)) && it.isVisibleToUser }.isNotEmpty()
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSliderFocused(2)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertSliderFocused(1)
        }
    }

    @Test
    fun shortcutSliderKeepsFocusAcrossLtrKeyboardChanges() {
        launch(largeText = true, narrow = true, dark = true, target = R.string.feed_settings_suggested_rows).use {
            assertTrue(slider().performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertSliderFocused(1)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertSliderFocused(2)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSliderFocused(1)
        }
    }

    @Test
    fun shortcutSliderHandlesConsecutiveKeysBeforeRecompositionInBothDirections() {
        for (isRtl in listOf(false, true)) {
            preferences.suggestedShortcutRows = 1
            registry = SaveableStateRegistry(null) { true }
            launch(rtl = isRtl, largeText = true, narrow = true, dark = true, target = R.string.feed_settings_suggested_rows).use { scenario ->
                assertTrue(slider().performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                assertSliderFocused(1)
                val handled = BooleanArray(2)
                val observed = IntArray(2)
                scenario.onActivity { activity ->
                    val view = activity.window.decorView
                    val increment = if (isRtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
                    val decrement = if (isRtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                    handled[0] = view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, increment))
                    observed[0] = preferences.suggestedShortcutRows
                    view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, increment))
                    handled[1] = view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, decrement))
                    observed[1] = preferences.suggestedShortcutRows
                    view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, decrement))
                }
                val matched = handled.all { it } && observed.contentEquals(intArrayOf(2, 1))
                assertTrue(
                    if (matched) "" else "isRtl=$isRtl, handled=${handled.contentToString()}, observed=${observed.contentToString()}, " +
                        "suggestedShortcutRows=${preferences.suggestedShortcutRows}:\n${accessibilityTree()}",
                    matched,
                )
                assertSliderFocused(1)
            }
        }
    }

    @Test
    fun shortcutSliderKeepsFocusAndSearchMatchDuringFontScaleReflow() {
        var fontScale by mutableStateOf(1f)
        val appliedScale = AtomicInteger()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val density = LocalDensity.current
                    val scale = fontScale
                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Rtl,
                        LocalDensity provides Density(density.density, scale),
                    ) {
                        SideEffect { appliedScale.set(scale.toInt()) }
                        VesnaTheme(dark = true) {
                            Box(Modifier.width(280.dp).fillMaxHeight()) {
                                FeedSettingsScreen(
                                    preferences,
                                    { backCount.incrementAndGet() },
                                    { colorsCount.incrementAndGet() },
                                    { searchStyleCount.incrementAndGet() },
                                    searchTarget = R.string.feed_settings_suggested_rows,
                                )
                            }
                        }
                    }
                }
            }
            assertTrue(until { appliedScale.get() == 1 })
            assertTrue(slider().performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertSliderFocused(1)
            val titleText = text(R.string.feed_settings_suggested_rows)
            var initialBounds: Rect? = null
            assertTrue("Title was not visible after slider focus", until {
                val title = nodes { it.text?.toString() == titleText && it.isVisibleToUser }.firstOrNull()
                if (title != null) initialBounds = Rect().also(title::getBoundsInScreen)
                title != null
            })
            val initialHeight = checkNotNull(initialBounds).height()
            scenario.onActivity { fontScale = 2f }
            assertTrue(until { appliedScale.get() == 2 })
            assertTrue("Title did not reflow at double font scale", until {
                nodes { it.text?.toString() == titleText && it.isVisibleToUser }.any {
                    Rect().also(it::getBoundsInScreen).height() > initialHeight
                }
            })
            assertSliderFocused(1)
            assertTrue(until {
                nodes { it.hasOwnTextLine(text(R.string.settings_search_match)) && it.isVisibleToUser }.isNotEmpty()
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSliderFocused(2)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertSliderFocused(1)
        }
    }

    @Test
    fun advancedExpansionIsAccessibleAndSurvivesRecreation() {
        launch().use { scenario ->
            val advanced = node(R.string.feed_settings_advanced)
            assertTouchTarget(advanced)
            assertEquals(text(R.string.settings_group_collapsed), AccessibilityNodeInfoCompat.wrap(advanced).stateDescription?.toString())
            assertTrue(nodes { it.isCheckable && it.hasLabel(text(R.string.feed_settings_edge_swipe)) }.isEmpty())
            click(R.string.feed_settings_advanced)
            assertTrue(until {
                AccessibilityNodeInfoCompat.wrap(node(R.string.feed_settings_advanced)).stateDescription?.toString() == text(R.string.settings_group_expanded)
            })
            toggle(R.string.feed_settings_edge_swipe, expected = false)
            assertTrue(preferences.edgeSwipe)
            recreate(scenario, preserveState = true)
            assertEquals(text(R.string.settings_group_expanded), AccessibilityNodeInfoCompat.wrap(node(R.string.feed_settings_advanced)).stateDescription?.toString())
            assertChecked(R.string.feed_settings_edge_swipe, true)
            click(R.string.feed_settings_advanced)
            assertTrue(until {
                nodes { it.isCheckable && it.hasLabel(text(R.string.feed_settings_edge_swipe)) }.isEmpty()
            })
            assertTrue(preferences.edgeSwipe)
        }
    }

    @Test
    fun pageSurfacePaintsBothSystemInsetsForLightDarkAndCustomColors() {
        val scheme = mutableStateOf(lightColorScheme())
        launch().use { scenario ->
            scenario.onActivity { activity ->
                val screenContext = isolatedContext(activity)
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides screenContext) {
                        VesnaTheme(dark = false, colorScheme = scheme.value) {
                            FeedSettingsScreen(preferences, {}, {}, {})
                        }
                    }
                }
            }

            var topInset = 0
            var bottomInset = 0
            until {
                scenario.onActivity { activity ->
                    val root = activity.findViewById<View>(android.R.id.content)
                    val insets = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.systemBars())
                    topInset = insets?.top ?: 0
                    bottomInset = insets?.bottom ?: 0
                }
                topInset > 0 && bottomInset > 0
            }
            assumeTrue("System bar insets are required for this pixel check", topInset > 0 && bottomInset > 0)

            val variants = listOf(
                lightColorScheme(),
                darkColorScheme(),
                lightColorScheme(surface = Color(0xFFE6DDC9)),
            )
            for (colors in variants) {
                scenario.onActivity { scheme.value = colors }
                var observedTop = 0
                var observedBottom = 0
                val painted = until {
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<View>(android.R.id.content)
                        if (root.width > 0 && root.height > topInset + bottomInset) {
                            fun pixel(x: Int, y: Int): Int {
                                val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                                return try {
                                    root.draw(Canvas(bitmap).apply { translate(-x.toFloat(), -y.toFloat()) })
                                    bitmap.getPixel(0, 0)
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                            observedTop = pixel(root.width / 2, topInset / 2)
                            observedBottom = pixel(root.width / 4, root.height - bottomInset / 2 - 1)
                        }
                    }
                    observedTop == colors.surface.toArgb() && observedBottom == colors.surface.toArgb()
                }
                assertTrue(
                    "Inset backgrounds differ from ${colors.surface}: top=$observedTop bottom=$observedBottom",
                    painted,
                )
            }
        }
    }

    @Test
    fun referenceViewportShowsKeyboardAndAlignedSliderWithoutScrolling() {
        val fixtureDensity = AtomicInteger()
        val configuration = Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        val englishContext = context.createConfigurationContext(configuration)
        fun english(id: Int) = englishContext.getString(id)
        val screenContext = isolatedContext(englishContext)
        launch().use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                        val deviceDensity = LocalDensity.current
                        val scale = minOf(
                            with(deviceDensity) { maxWidth.toPx() } / 411f,
                            with(deviceDensity) { maxHeight.toPx() } / 840f,
                        )
                        SideEffect { fixtureDensity.set((scale * 1_000).toInt()) }
                        CompositionLocalProvider(
                            LocalDensity provides Density(scale, 1f),
                            LocalLayoutDirection provides LayoutDirection.Ltr,
                            LocalSaveableStateRegistry provides registry,
                            LocalContext provides screenContext,
                            LocalConfiguration provides configuration,
                        ) {
                            VesnaTheme(dark = false) {
                                Box(Modifier.size(width = 411.dp, height = 840.dp).consumeWindowInsets(WindowInsets.safeDrawing)) {
                                    FeedSettingsScreen(preferences, {}, {}, {})
                                }
                            }
                        }
                    }
                }
            }

            val visibleInitially = until {
                val minimum = ceil(48 * fixtureDensity.get() / 1_000f).toInt() - 1
                val keyboard = nodes {
                    it.isClickable && it.isCheckable && it.hasLabel(english(R.string.feed_settings_keyboard))
                }.firstOrNull()
                val title = nodes { it.text?.toString() == english(R.string.feed_settings_page_title) }.firstOrNull()
                val intro = nodes { it.text?.toString() == english(R.string.feed_settings_intro_title) }.firstOrNull()
                keyboard != null && title != null && intro != null && run {
                    val bounds = Rect().also(keyboard::getBoundsInScreen)
                    val visible = visibleBounds(keyboard)
                    !bounds.isEmpty && visible.contains(bounds) &&
                        bounds.width() >= minimum && bounds.height() >= minimum
                }
            }
            assertTrue(if (visibleInitially) "" else "Keyboard was not fully visible in the initial viewport:\n${accessibilityTree()}", visibleInitially)

            val title = nodes { it.text?.toString() == english(R.string.feed_settings_page_title) }.first()
            val intro = nodes { it.text?.toString() == english(R.string.feed_settings_intro_title) }.first()
            val section = nodes { it.text?.toString() == english(R.string.feed_settings_section_opening) }.first()
            val titleBounds = Rect().also(title::getBoundsInScreen)
            val introBounds = Rect().also(intro::getBoundsInScreen)
            val sectionBounds = Rect().also(section::getBoundsInScreen)
            assertTrue("Page title and intro are not aligned", kotlin.math.abs(titleBounds.left - introBounds.left) <= 2)
            assertTrue("Section and intro are not aligned", kotlin.math.abs(sectionBounds.left - introBounds.left) <= 2)

            val decrease = nodes { it.hasOwnLabel(english(R.string.feed_settings_decrease_shortcut_rows)) }.first()
            val increase = nodes { it.hasOwnLabel(english(R.string.feed_settings_increase_shortcut_rows)) }.first()
            val track = nodes { it.rangeInfo != null && it.contentDescription?.toString() == english(R.string.feed_settings_suggested_rows) }.first()
            val decreaseBounds = Rect().also(decrease::getBoundsInScreen)
            val increaseBounds = Rect().also(increase::getBoundsInScreen)
            val trackBounds = Rect().also(track::getBoundsInScreen)
            val minimum = ceil(48 * fixtureDensity.get() / 1_000f).toInt() - 1
            for (bounds in listOf(decreaseBounds, increaseBounds, trackBounds)) {
                assertTrue("Slider target is smaller than 48dp: $bounds", bounds.width() >= minimum && bounds.height() >= minimum)
            }
            assertTrue("Slider controls overlap", decreaseBounds.right <= trackBounds.left && trackBounds.right <= increaseBounds.left)
            assertTrue("Slider controls are not vertically aligned", kotlin.math.abs(decreaseBounds.centerY() - trackBounds.centerY()) <= 2 && kotlin.math.abs(increaseBounds.centerY() - trackBounds.centerY()) <= 2)
            assertTrue(
                "Slider buttons do not extend to the intended inset",
                kotlin.math.abs(introBounds.left - decreaseBounds.left - 16f * fixtureDensity.get() / 1_000f) <= 2f,
            )

            val keyboard = nodes { it.isClickable && it.isCheckable && it.hasLabel(english(R.string.feed_settings_keyboard)) }.first()
            assertTrue(keyboard.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { preferences.showKeyboardOnOpen })
        }
    }

    @Test
    fun feedPageHeadingCollapsesAboveItsIntroAfterSwipe() {
        launch().use {
            val title = awaitNode(text(R.string.feed_settings_page_title)) {
                it.text?.toString() == text(R.string.feed_settings_page_title)
            }
            val intro = awaitNode(text(R.string.feed_settings_intro_title)) {
                it.text?.toString() == text(R.string.feed_settings_intro_title)
            }
            val titleBounds = Rect().also(title::getBoundsInScreen)
            val introBounds = Rect().also(intro::getBoundsInScreen)
            val backBounds = Rect().also(node(R.string.feed_settings_back)::getBoundsInScreen)
            val switchBounds = Rect().also(checkable(R.string.feed_settings_before_first)::getBoundsInScreen)
            val colorsBounds = Rect().also(node(R.string.settings_style_colors)::getBoundsInScreen)
            val screenshot = automation.takeScreenshot()
            assertTrue("Could not capture screenshot", screenshot != null)
            screenshot!!.let { image ->
                try {
                    val screen = Rect(0, 0, image.width, image.height)
                    assertTrue("Title outside screenshot: $titleBounds", screen.contains(titleBounds))
                    assertTrue("Intro outside screenshot: $introBounds", screen.contains(introBounds))
                    assertTrue("Switch outside screenshot: $switchBounds", screen.contains(switchBounds))
                    assertTrue("Colors outside screenshot: $colorsBounds", screen.contains(colorsBounds))
                } finally {
                    image.recycle()
                }
            }
            assertTrue("Title is not below back button", titleBounds.top >= backBounds.bottom)
            assertTrue("Intro is not below title", introBounds.top >= titleBounds.bottom)
            assertTrue("Switch is not below intro", switchBounds.top >= introBounds.bottom)
            assertTrue("Colors is not below switch", colorsBounds.top >= switchBounds.bottom)

            val scroller = awaitNode("scrollable settings container") { it.isScrollable }
            val bounds = Rect().also(scroller::getBoundsInScreen)
            val x = bounds.exactCenterX()
            val startY = bounds.top + bounds.height() * .85f
            val endY = bounds.top + bounds.height() * .15f
            val downTime = SystemClock.uptimeMillis()
            fun inject(action: Int, time: Long, y: Float) {
                val event = MotionEvent.obtain(downTime, time, action, x, y, 0)
                try {
                    assertTrue(automation.injectInputEvent(event, true))
                } finally {
                    event.recycle()
                }
            }
            inject(MotionEvent.ACTION_DOWN, downTime, startY)
            for (step in 1..5) {
                SystemClock.sleep(40)
                inject(MotionEvent.ACTION_MOVE, SystemClock.uptimeMillis(), startY + (endY - startY) * step / 5f)
            }
            inject(MotionEvent.ACTION_UP, SystemClock.uptimeMillis(), endY)
            assertTrue("Page heading did not collapse", until {
                nodes { it.text?.toString() == text(R.string.feed_settings_page_title) }.any { heading ->
                    val collapsed = Rect().also(heading::getBoundsInScreen)
                    collapsed.top < titleBounds.top && collapsed.height() < titleBounds.height()
                }
            })
        }
    }

    @Test
    fun expandedHeadingAndIntroRemainVisibleWithLargeRtlText() {
        launch(rtl = true, largeText = true, narrow = true, dark = true).use {
            assertTrue(until {
                nodes { it.text?.toString() == text(R.string.feed_settings_page_title) }.isNotEmpty() &&
                    nodes { it.text?.toString() == text(R.string.feed_settings_intro_title) }.isNotEmpty()
            })
            val title = nodes { it.text?.toString() == text(R.string.feed_settings_page_title) }.first()
            val intro = nodes { it.text?.toString() == text(R.string.feed_settings_intro_title) }.first()
            val back = node(R.string.feed_settings_back)
            val titleBounds = Rect().also(title::getBoundsInScreen)
            val introBounds = Rect().also(intro::getBoundsInScreen)
            val backBounds = Rect().also(back::getBoundsInScreen)
            val screenshot = automation.takeScreenshot()
            assertTrue("Could not capture screenshot", screenshot != null)
            screenshot!!.let { image ->
                try {
                    val screen = Rect(0, 0, image.width, image.height)
                    for ((name, bounds) in listOf("Title" to titleBounds, "Intro" to introBounds, "Back button" to backBounds)) {
                        assertTrue("$name bounds are empty: $bounds", !bounds.isEmpty)
                        assertTrue("$name outside screenshot: $bounds", screen.contains(bounds))
                    }
                } finally {
                    image.recycle()
                }
            }
            assertTrue("Title $titleBounds is not below back button $backBounds", titleBounds.top >= backBounds.bottom)
            assertTrue("Intro $introBounds is not below title $titleBounds", introBounds.top >= titleBounds.bottom)
            assertTouchTarget(back)
        }
    }

    @Test
    fun russianHeadingIsUnclippedAtDoubleFontScaleInRtl() {
        val configuration = Configuration(context.resources.configuration).apply {
            setLocale(Locale("ru"))
            fontScale = 2f
        }
        val russianContext = context.createConfigurationContext(configuration)
        val titleText = russianContext.getString(R.string.feed_settings_page_title)
        val introText = russianContext.getString(R.string.feed_settings_intro_title)
        val backText = russianContext.getString(R.string.feed_settings_back)
        val naturalHeight = AtomicInteger()
        val naturalLines = AtomicInteger()
        val collapsedHeight = AtomicInteger()
        val collapsedLines = AtomicInteger()

        data class HeadingSnapshot(
            val title: Rect,
            val titleVisible: Rect,
            val intro: Rect?,
            val back: Rect,
            val backVisible: Rect,
            val viewport: Rect?,
        )

        fun snapshot(): HeadingSnapshot? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val root = automation.rootInActiveWindow ?: return null
            val titles = mutableListOf<AccessibilityNodeInfo>()
            val intros = mutableListOf<AccessibilityNodeInfo>()
            val backs = mutableListOf<AccessibilityNodeInfo>()
            val scrollables = mutableListOf<AccessibilityNodeInfo>()
            fun visit(node: AccessibilityNodeInfo) {
                if (node.isVisibleToUser) {
                    if (node.text?.toString() == titleText) titles.add(node)
                    if (node.text?.toString() == introText) intros.add(node)
                    if (node.isClickable && node.hasOwnLabel(backText)) backs.add(node)
                    if (node.isScrollable) scrollables.add(node)
                }
                for (index in 0 until node.childCount) node.getChild(index)?.let(::visit)
            }
            visit(root)
            val title = titles.singleOrNull() ?: return null
            val back = backs.singleOrNull() ?: return null
            val intro = intros.singleOrNull()
            return HeadingSnapshot(
                title = Rect().also(title::getBoundsInScreen),
                titleVisible = visibleBounds(title),
                intro = intro?.let { Rect().also(it::getBoundsInScreen) },
                back = Rect().also(back::getBoundsInScreen),
                backVisible = visibleBounds(back),
                viewport = scrollables.lastOrNull()?.let { visibleBounds(it) },
            )
        }

        fun awaitStableHeading(description: String, matches: (HeadingSnapshot) -> Boolean): HeadingSnapshot {
            var last: HeadingSnapshot? = null
            var latest: HeadingSnapshot? = null
            var stableSince = 0L
            var settled: HeadingSnapshot? = null
            val ready = until {
                val current = snapshot()
                latest = current
                if (current == null || !matches(current)) {
                    last = null
                    stableSince = 0L
                    false
                } else {
                    val now = SystemClock.uptimeMillis()
                    if (current != last) {
                        last = current
                        stableSince = now
                    }
                    if (now - stableSince >= 150) {
                        settled = current
                        true
                    } else {
                        false
                    }
                }
            }
            assertTrue(if (ready) "" else "$description did not settle; latest=$latest\n${accessibilityTree()}", ready)
            return requireNotNull(settled)
        }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalContext provides russianContext,
                        LocalConfiguration provides configuration,
                        LocalLayoutDirection provides LayoutDirection.Rtl,
                        LocalDensity provides Density(density.density, 2f),
                    ) {
                        VesnaTheme(dark = true) {
                            val measurer = rememberTextMeasurer()
                            val measured = measurer.measure(
                                text = titleText,
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 34.sp,
                                ),
                                layoutDirection = LayoutDirection.Rtl,
                                constraints = Constraints(maxWidth = with(LocalDensity.current) { 240.dp.roundToPx() }),
                            )
                            val collapsed = measurer.measure(
                                text = titleText,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Medium,
                                ),
                                layoutDirection = LayoutDirection.Rtl,
                                constraints = Constraints(maxWidth = with(LocalDensity.current) { 184.dp.roundToPx() }),
                            )
                            SideEffect {
                                naturalHeight.set(measured.size.height)
                                naturalLines.set(measured.lineCount)
                                collapsedHeight.set(collapsed.size.height)
                                collapsedLines.set(collapsed.lineCount)
                            }
                            Box(Modifier.width(280.dp).fillMaxHeight()) {
                                FeedSettingsScreen(preferences, {}, {}, {})
                            }
                        }
                    }
                }
            }

            assertTrue("Natural heading heights were not measured", until { naturalHeight.get() > 0 && collapsedHeight.get() > 0 })
            assertTrue("Expanded title must exercise multiline layout", naturalLines.get() > 1)
            assertTrue("Collapsed title must exercise multiline layout", collapsedLines.get() > 1)
            val expanded = awaitStableHeading("Expanded heading") {
                it.intro != null && it.title.top >= it.back.bottom
            }
            val intro = requireNotNull(expanded.intro)
            val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
            assertTrue("Expanded title ${expanded.title} is shorter than its natural height ${naturalHeight.get()}", expanded.title.height() >= naturalHeight.get() - 1)
            assertTrue("Expanded title is clipped: $expanded", expanded.titleVisible.contains(expanded.title))
            assertTrue("Intro $intro overlaps expanded title ${expanded.title}", intro.top >= expanded.title.bottom)
            assertTrue("Back target is smaller than 48dp: ${expanded.backVisible}", expanded.backVisible.width() >= minimum && expanded.backVisible.height() >= minimum)

            val screenshot = automation.takeScreenshot()
            assertTrue("Could not capture screenshot", screenshot != null)
            val screen = screenshot!!.let { image ->
                try {
                    Rect(0, 0, image.width, image.height)
                } finally {
                    image.recycle()
                }
            }
            assertTrue("Expanded title outside screenshot: ${expanded.title}", screen.contains(expanded.title))
            assertTrue("Intro outside screenshot: $intro", screen.contains(intro))

            val viewport = requireNotNull(expanded.viewport) { "Settings viewport not found" }
            assertFalse("Settings viewport is empty", viewport.isEmpty)
            swipeViewport(viewport, forward = true)
            val compact = awaitStableHeading("Collapsed heading") { it.title.top < it.back.bottom }
            assertTrue("Collapsed title ${compact.title} is shorter than its natural height ${collapsedHeight.get()}", compact.title.height() >= collapsedHeight.get() - 1)
            assertTrue("Collapsed title is clipped: $compact", compact.titleVisible.contains(compact.title))
            assertTrue("Collapsed title outside screenshot: ${compact.title}", screen.contains(compact.title))
            assertTrue("Collapsed title is not aligned with back: $compact", compact.title.bottom > compact.back.top)
            assertFalse("Collapsed title overlaps back: $compact", Rect.intersects(compact.title, compact.back))
            assertTrue("Collapsed back target is smaller than 48dp: ${compact.backVisible}", compact.backVisible.width() >= minimum && compact.backVisible.height() >= minimum)
        }
    }

    private fun isolatedContext(base: Context) = object : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int) =
            if (name == "vesna_launcher") preferences.values
            else super.getSharedPreferences(name, mode)
    }

    private fun launch(rtl: Boolean = false, largeText: Boolean = false, narrow: Boolean = false, dark: Boolean = false, target: Int? = null, fixedViewport: Boolean = false): ActivityScenario<SettingsActivity> {
        this.rtl = rtl
        this.largeText = largeText
        this.narrow = narrow
        this.dark = dark
        this.fixedViewport = fixedViewport
        this.searchTarget = target
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            install(scenario)
            return scenario
        } catch (error: Throwable) {
            scenario.close()
            throw error
        }
    }

    private fun install(scenario: ActivityScenario<SettingsActivity>) {
        scenario.onActivity { activity ->
            val screenContext = isolatedContext(activity)
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalSaveableStateRegistry provides registry,
                    LocalContext provides screenContext,
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalDensity provides Density(if (fixedViewport) 1f else density.density, if (largeText) 2f else 1f),
                ) {
                    VesnaTheme(dark = dark) {
                        if (fixedViewport) {
                            Box(Modifier.requiredWidth(360.dp).fillMaxHeight().consumeWindowInsets(WindowInsets.safeDrawing)) {
                                FeedSettingsScreen(preferences, { backCount.incrementAndGet() }, { colorsCount.incrementAndGet() }, { searchStyleCount.incrementAndGet() }, searchTarget = searchTarget)
                            }
                        } else if (narrow) {
                            Box(Modifier.width(280.dp).fillMaxHeight()) {
                                FeedSettingsScreen(preferences, { backCount.incrementAndGet() }, { colorsCount.incrementAndGet() }, { searchStyleCount.incrementAndGet() }, searchTarget = searchTarget)
                            }
                        } else {
                            FeedSettingsScreen(preferences, { backCount.incrementAndGet() }, { colorsCount.incrementAndGet() }, { searchStyleCount.incrementAndGet() }, searchTarget = searchTarget)
                        }
                    }
                }
            }
        }
    }

    private fun recreate(scenario: ActivityScenario<SettingsActivity>, preserveState: Boolean) {
        var saved: Map<String, List<Any?>>? = null
        if (preserveState) scenario.onActivity { saved = registry.performSave() }
        scenario.recreate()
        if (!preserveState) preferences = FeedPreferences(context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE))
        registry = SaveableStateRegistry(saved) { true }
        install(scenario)
    }

    private fun slider(): AccessibilityNodeInfo = awaitTouchTarget(text(R.string.feed_settings_suggested_rows)) {
        it.rangeInfo != null && it.contentDescription?.toString() == text(R.string.feed_settings_suggested_rows)
    }

    private fun sliderSnapshot(): AccessibilityNodeInfo? = nodes {
        it.rangeInfo != null && it.contentDescription?.toString() == text(R.string.feed_settings_suggested_rows)
    }.firstOrNull()

    private fun assertSliderFocused(rows: Int) {
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        var stableSince: Long? = null
        var previousBounds: Rect? = null
        var previousVisible: Rect? = null
        val settled = until {
            val snapshot = sliderSnapshot()
            val visible = snapshot?.let { visibleBounds(it) }
            val matches = snapshot != null && snapshot.isFocused && snapshot.rangeInfo?.current == rows.toFloat() &&
                visible != null && visible.width() >= minimum && visible.height() >= minimum &&
                preferences.suggestedShortcutRows == rows
            if (!matches) {
                stableSince = null
                previousBounds = null
                previousVisible = null
                false
            } else {
                val bounds = Rect().also { snapshot!!.getBoundsInScreen(it) }
                val now = SystemClock.uptimeMillis()
                if (bounds != previousBounds || visible != previousVisible || stableSince == null) {
                    stableSince = now
                    previousBounds = bounds
                    previousVisible = Rect(visible!!)
                }
                now - stableSince!! >= 150
            }
        }
        assertTrue(
            if (settled) "" else "Expected focused and visible slider at $rows; suggestedShortcutRows=${preferences.suggestedShortcutRows}:\n${accessibilityTree()}",
            settled,
        )
    }

    private fun setSlider(value: Float) {
        val arguments = Bundle().apply {
            putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value)
        }
        assertTrue(slider().performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, arguments))
    }

    private fun tapAt(x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(downTime, downTime + 40, MotionEvent.ACTION_UP, x, y, 0)
        try {
            assertTrue(automation.injectInputEvent(down, true))
            assertTrue(automation.injectInputEvent(up, true))
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun touchSlider(fraction: Float) {
        val bounds = Rect().also(slider()::getBoundsInScreen)
        val x = bounds.left + bounds.width() * fraction
        val y = bounds.exactCenterY()
        tapAt(x, y)
    }

    private fun text(id: Int) = context.getString(id)

    private fun previewDescription(rows: Int, columns: Int): String = context.getString(
        R.string.feed_settings_preview_description,
        context.resources.getQuantityString(R.plurals.feed_settings_rows, rows, rows),
        context.resources.getQuantityString(R.plurals.feed_settings_columns, columns, columns),
    )

    private fun assertShortcutRows(rows: Int) {
        val label = context.resources.getQuantityString(R.plurals.feed_settings_rows, rows, rows)
        val settled = until {
            preferences.suggestedShortcutRows == rows && nodes { it.text?.toString() == label }.isNotEmpty()
        }
        assertTrue(if (settled) "" else "Shortcut rows did not settle at $rows:\n${accessibilityTree()}", settled)
    }

    private fun assertPreview(rows: Int, columns: Int? = null) {
        val descriptions = if (columns != null) {
            setOf(previewDescription(rows, columns))
        } else {
            (1..5).map { previewDescription(rows, it) }.toSet()
        }
        awaitNode(descriptions.joinToString(" or ")) { it.contentDescription?.toString() in descriptions }
    }

    private fun assertTargetRevealed(id: Int) {
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt()
        val revealed = until {
            nodes {
                val bounds = visibleBounds(it)
                it.isClickable && it.isCheckable && it.hasLabel(text(id)) &&
                    bounds.width() >= minimum && bounds.height() >= minimum
            }.isNotEmpty() && nodes { it.hasOwnTextLine(text(R.string.settings_search_match)) }.isNotEmpty()
        }
        assertTrue(if (revealed) "" else "Target not revealed:\n${accessibilityTree()}", revealed)
    }

    private fun checkable(id: Int): AccessibilityNodeInfo {
        val control = awaitTouchTarget(text(id)) {
            it.isClickable && it.isCheckable && it.hasLabel(text(id))
        }
        val switchRoleId = context.resources.getIdentifier("switch_role", "string", context.packageName)
        val hasSwitchRole = switchRoleId != 0 &&
            AccessibilityNodeInfoCompat.wrap(control).roleDescription?.toString() == context.getString(switchRoleId)
        assertTrue(
            "${text(id)} is not exposed as a switch",
            control.className?.toString() == "android.widget.Switch" || hasSwitchRole,
        )
        return control
    }

    private fun assertChecked(id: Int, checked: Boolean) {
        checkable(id)
        assertTrue("${text(id)} checked=$checked", until {
            nodes {
                it.isClickable && it.isCheckable && it.isChecked == checked && it.hasLabel(text(id))
            }.isNotEmpty()
        })
    }

    private fun toggle(id: Int, expected: Boolean) {
        val control = checkable(id)
        assertEquals(expected, control.isChecked)
        assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertChecked(id, !expected)
    }

    private fun node(id: Int): AccessibilityNodeInfo = awaitTouchTarget(text(id)) {
        it.hasOwnLabel(text(id)) && (it.className?.toString() == "android.widget.Button" ||
            it.className?.toString() == "android.widget.ImageButton")
    }

    private fun assertDisabled(id: Int) {
        node(id)
        var disabled: AccessibilityNodeInfo? = null
        val settled = until {
            disabled = nodes {
                it.hasOwnLabel(text(id)) && !it.isEnabled &&
                    (it.className?.toString() == "android.widget.Button" ||
                        it.className?.toString() == "android.widget.ImageButton")
            }.firstOrNull()
            disabled != null
        }
        assertTrue(if (settled) "" else "Control not disabled: ${text(id)}\n${accessibilityTree()}", settled)
        assertFalse(disabled!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun click(id: Int) {
        val label = text(id)
        val control = node(id)
        assertTrue("$label disabled", control.isEnabled)
        assertTrue("$label not clickable", control.isClickable)
        assertTrue("Could not click $label", control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun AccessibilityNodeInfo.hasOwnLabel(label: String): Boolean {
        fun matches(value: CharSequence?): Boolean = value?.toString()?.let {
            it == label || it.startsWith("$label. ")
        } == true
        return matches(text) || matches(contentDescription)
    }

    private fun AccessibilityNodeInfo.hasLabel(label: String): Boolean {
        if (hasOwnLabel(label)) return true
        return (0 until childCount).any { getChild(it)?.hasLabel(label) == true }
    }

    private fun AccessibilityNodeInfo.hasOwnTextLine(label: String): Boolean =
        listOf(text, contentDescription).any { value -> value?.toString()?.lines()?.any { it == label } == true }

    private fun nodes(predicate: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return emptyList()
        fun collect(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
            val found = if (node.isVisibleToUser && predicate(node)) listOf(node) else emptyList()
            return found + (0 until node.childCount).mapNotNull(node::getChild).flatMap(::collect)
        }
        return collect(root)
    }

    private fun viewportSignature(): List<String> = nodes {
        !it.text.isNullOrEmpty() || !it.contentDescription.isNullOrEmpty()
    }.mapNotNull { node ->
        val bounds = visibleBounds(node)
        if (bounds.isEmpty) null else "${node.className}|${node.text}|${node.contentDescription}|$bounds"
    }

    private fun awaitViewportSettled(deadline: Long): List<String>? {
        val end = minOf(deadline, SystemClock.uptimeMillis() + 2_000)
        var last = emptyList<String>()
        var stableSince = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() < end) {
            val current = viewportSignature()
            val now = SystemClock.uptimeMillis()
            if (current != last) {
                last = current
                stableSince = now
            } else if (current.isNotEmpty() && now - stableSince >= 150) {
                return current
            }
            val remaining = end - SystemClock.uptimeMillis()
            if (remaining > 0) SystemClock.sleep(minOf(50L, remaining))
        }
        return null
    }

    private fun swipeViewport(viewport: Rect, forward: Boolean) {
        val x = minOf(viewport.left + 4f * context.resources.displayMetrics.density, viewport.right - 1f)
        val startY = viewport.exactCenterY()
        val endY = startY + viewport.height() * if (forward) -.25f else .25f
        val downTime = SystemClock.uptimeMillis()
        var y = startY
        fun inject(action: Int) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            try {
                assertTrue(automation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        try {
            inject(MotionEvent.ACTION_DOWN)
            for (step in 1..5) {
                SystemClock.sleep(50)
                y = startY + (endY - startY) * step / 5f
                inject(MotionEvent.ACTION_MOVE)
            }
            SystemClock.sleep(150)
        } finally {
            inject(MotionEvent.ACTION_UP)
        }
    }

    private fun awaitTouchTarget(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 12_000
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        var noProgress = 0
        var fineNoProgress = 0
        var showAttempted = false
        var stableScreen: Rect? = null
        var stableVisible: Rect? = null
        var stableSince = 0L
        val trace = mutableListOf<String>()
        fun record(message: String) {
            trace.add(message)
            if (trace.size > 16) trace.removeAt(0)
        }
        fun fail(): Nothing = throw AssertionError(
            "Accessibility touch target not found: $description\nTrace: ${trace.joinToString("; ")}\n${accessibilityTree()}"
        )
        fun boundary(): Boolean {
            if (direction == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return true
            direction = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            noProgress = 0
            return false
        }
        while (SystemClock.uptimeMillis() < deadline) {
            val candidates = nodes(predicate)
            val candidate = candidates.firstOrNull {
                val visible = visibleBounds(it)
                visible.width() >= minimum && visible.height() >= minimum
            }
            if (candidate != null) {
                val screen = Rect().also(candidate::getBoundsInScreen)
                val visible = visibleBounds(candidate)
                val now = SystemClock.uptimeMillis()
                if (screen == stableScreen && visible == stableVisible) {
                    if (now - stableSince >= 150) return candidate
                } else {
                    stableScreen = screen
                    stableVisible = visible
                    stableSince = now
                }
                SystemClock.sleep(50)
                continue
            }
            stableScreen = null
            stableVisible = null
            stableSince = 0L
            val before = awaitViewportSettled(deadline) ?: continue
            val fresh = nodes(predicate)
            if (fresh.any { visibleBounds(it).let { bounds -> bounds.width() >= minimum && bounds.height() >= minimum } }) continue
            val clipped = fresh.firstOrNull { !visibleBounds(it).isEmpty }
            if (clipped != null) {
                if (!showAttempted) {
                    showAttempted = true
                    val showAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id
                    val accepted = clipped.actionList.any { it.id == showAction } && clipped.performAction(showAction)
                    val after = awaitViewportSettled(deadline)
                    record("show accepted=$accepted moved=${after?.let { it != before }}")
                    if (after == null) continue
                    continue
                }
                var ancestor = clipped.parent
                while (ancestor != null && !ancestor.isScrollable) ancestor = ancestor.parent
                val viewport = ancestor?.let { visibleBounds(it) }
                if (viewport == null || viewport.isEmpty) {
                    record("fine unavailable")
                    if (++fineNoProgress >= 2) fail()
                    SystemClock.sleep(50)
                    continue
                }
                val forward = visibleBounds(clipped).exactCenterY() >= viewport.exactCenterY()
                swipeViewport(viewport, forward)
                val after = awaitViewportSettled(deadline)
                record("fine ${if (forward) "forward" else "backward"} accepted=true moved=${after?.let { it != before }}")
                if (after == null) continue
                fineNoProgress = if (after == before) fineNoProgress + 1 else 0
                if (fineNoProgress >= 2) fail()
            } else {
                showAttempted = false
                fineNoProgress = 0
                val scroller = nodes { it.isScrollable && !visibleBounds(it).isEmpty && it.actionList.any { action -> action.id == direction } }.lastOrNull()
                val accepted = scroller?.performAction(direction) == true
                val after = awaitViewportSettled(deadline)
                val name = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) "backward" else "forward"
                record("$name accepted=$accepted moved=${after?.let { it != before }}")
                if (after == null) continue
                noProgress = if (after == before) noProgress + 1 else 0
                if ((!accepted || noProgress >= 2) && boundary()) fail()
            }
        }
        fail()
    }

    private fun awaitNode(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        do {
            nodes(predicate).firstOrNull()?.let { return it }
            val scrollers = nodes { it.isScrollable }
            if (scrollers.asReversed().none { it.performAction(direction) }) {
                direction = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
            }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Accessibility target not found: $description\n${accessibilityTree()}")
    }

    private fun accessibilityTree(): String {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return "<no active window>"
        val result = StringBuilder()
        fun appendFocus(label: String, focus: Int) {
            val target = root.findFocus(focus)
            result.append(label).append('=')
            if (target == null) {
                result.append("<none>\n")
            } else {
                val bounds = Rect().also(target::getBoundsInScreen)
                result.append("class=").append(target.className)
                    .append(" contentDescription=").append(target.contentDescription)
                    .append(" focused=").append(target.isFocused)
                    .append(" accessibilityFocused=").append(target.isAccessibilityFocused)
                    .append(" visible=").append(target.isVisibleToUser)
                    .append(" rangeCurrent=").append(target.rangeInfo?.current)
                    .append(" bounds=").append(bounds).append('\n')
            }
        }
        appendFocus("inputFocus", AccessibilityNodeInfo.FOCUS_INPUT)
        appendFocus("accessibilityFocus", AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        var count = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (count >= 100) return
            count++
            val bounds = Rect().also(node::getBoundsInScreen)
            result.append("  ".repeat(depth))
                .append("class=").append(node.className)
                .append(" text=").append(node.text)
                .append(" contentDescription=").append(node.contentDescription)
                .append(" clickable=").append(node.isClickable)
                .append(" checkable=").append(node.isCheckable)
                .append(" checked=").append(node.isChecked)
                .append(" focused=").append(node.isFocused)
                .append(" accessibilityFocused=").append(node.isAccessibilityFocused)
                .append(" selected=").append(node.isSelected)
                .append(" rangeMin=").append(node.rangeInfo?.min)
                .append(" rangeMax=").append(node.rangeInfo?.max)
                .append(" rangeCurrent=").append(node.rangeInfo?.current)
                .append(" enabled=").append(node.isEnabled)
                .append(" visible=").append(node.isVisibleToUser)
                .append(" bounds=").append(bounds)
            if (node.isScrollable || node.rangeInfo != null || node.isFocused || node.isAccessibilityFocused) {
                result.append(" isScrollable=").append(node.isScrollable)
                    .append(" visibleBounds=").append(visibleBounds(node))
            }
            result.append('\n')
            for (index in 0 until node.childCount) {
                if (count >= 100) break
                node.getChild(index)?.let { visit(it, depth + 1) }
            }
        }
        visit(root, 0)
        return result.toString()
    }

    private fun visibleBounds(node: AccessibilityNodeInfo): Rect {
        if (!node.refresh() || !node.isVisibleToUser) return Rect()
        val bounds = Rect().also(node::getBoundsInScreen)
        if (bounds.isEmpty) return Rect()
        node.window?.let { window ->
            val windowBounds = Rect().also(window::getBoundsInScreen)
            if (!bounds.intersect(windowBounds)) return Rect()
        }
        var ancestor = node.parent
        while (ancestor != null) {
            if (ancestor.isScrollable) {
                if (!ancestor.refresh() || !ancestor.isVisibleToUser) return Rect()
                val ancestorBounds = Rect().also(ancestor::getBoundsInScreen)
                if (!bounds.intersect(ancestorBounds)) return Rect()
            }
            ancestor = ancestor.parent
        }
        return bounds
    }

    private fun assertTouchTarget(node: AccessibilityNodeInfo) {
        val bounds = visibleBounds(node)
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        assertTrue("Touch target too small: $bounds", bounds.width() >= minimum && bounds.height() >= minimum)
    }

    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
