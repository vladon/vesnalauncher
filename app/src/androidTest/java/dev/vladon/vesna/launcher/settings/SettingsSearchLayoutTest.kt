package dev.vladon.vesna.launcher.settings

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.graphics.Rect
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.ImageView
import android.widget.FrameLayout
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.DockPinSnapshot
import dev.vladon.vesna.launcher.data.DockFolderSnapshot
import dev.vladon.vesna.launcher.data.FolderSnapshot
import dev.vladon.vesna.launcher.data.PinSnapshot
import dev.vladon.vesna.launcher.data.LayoutSnapshot
import dev.vladon.vesna.launcher.notifications.BadgeData
import dev.vladon.vesna.launcher.notifications.BadgePopup
import dev.vladon.vesna.launcher.notifications.VesnaNotificationListener
import dev.vladon.vesna.launcher.notifications.BadgeStyle
import dev.vladon.vesna.launcher.notifications.BadgeSize
import dev.vladon.vesna.launcher.notifications.BadgePosition
import dev.vladon.vesna.launcher.notifications.NotificationBadges
import dev.vladon.vesna.launcher.settings.HomeSearchBarPlacement
import dev.vladon.vesna.launcher.settings.PageTransition
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.ui.AppIconView
import dev.vladon.vesna.launcher.ui.DockView
import dev.vladon.vesna.launcher.ui.DockBackgroundDrawable
import dev.vladon.vesna.launcher.ui.HomeActivity
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockLayout
import dev.vladon.vesna.launcher.workspace.DockPin
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.LayoutRestoreAttempt
import dev.vladon.vesna.launcher.workspace.LayoutRestorePreview
import dev.vladon.vesna.launcher.workspace.GridResizeResult
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assume.assumeTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class SettingsSearchLayoutTest {
    private var hadDockMatchPreference = false
    private var savedDockMatchPreference = false
    private val startupGestureKeys = listOf(
        "gesture_defaults_initialized",
        GestureId.TWO_FINGER_SWIPE_UP.preferenceKey,
        GestureId.TWO_FINGER_SWIPE_DOWN.preferenceKey,
        GestureId.PINCH_IN.preferenceKey,
        GestureId.PINCH_OUT.preferenceKey,
    )
    private var savedStartupGestures: Map<String, *> = emptyMap<String, Any>()

    @Before
    fun saveDockMatchPreference() {
        val raw = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        hadDockMatchPreference = raw.contains(DockPreferences.FOLLOWS_HOME_ICON_SCALE)
        savedDockMatchPreference = raw.getBoolean(DockPreferences.FOLLOWS_HOME_ICON_SCALE, false)
        savedStartupGestures = raw.all.filterKeys { it in startupGestureKeys }
    }

    @After
    fun restoreDockMatchPreference() {
        val raw = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val edit = raw.edit()
        if (hadDockMatchPreference) edit.putBoolean(DockPreferences.FOLLOWS_HOME_ICON_SCALE, savedDockMatchPreference)
        else edit.remove(DockPreferences.FOLLOWS_HOME_ICON_SCALE)
        assertTrue(edit.commit())
        restoreSettingsValues(raw, startupGestureKeys, savedStartupGestures)
    }

    @Test
    fun novaImportUpdatesAppComponentsWithoutChangingShortcutIdentityOrFolders() {
        val snapshot = LayoutSnapshot(
            columns = 4,
            rows = 5,
            seeded = true,
            pages = listOf(0),
            dock = listOf(
                DockPinSnapshot("ordinary", "OldActivity", null, null, null),
                DockPinSnapshot("shortcut", "ShortcutActivity", "action", null, null),
                DockFolderSnapshot(0),
            ),
            folders = listOf(FolderSnapshot("Tools", -1, -1)),
            pins = listOf(
                PinSnapshot("ordinary", "OldActivity", 0, 0, null, null, null, null),
                PinSnapshot("missing", "MissingActivity", 0, 1, null, null, null, null),
                PinSnapshot("shortcut", "ShortcutActivity", 0, 2, null, "action", null, null),
            ),
        )
        val mapped = snapshot.withLauncherComponents { pkg ->
            when (pkg) {
                "ordinary" -> "CurrentActivity"
                "shortcut" -> "DifferentActivity"
                else -> null
            }
        }
        assertEquals("CurrentActivity", (mapped.dock[0] as DockPinSnapshot).className)
        assertEquals("ShortcutActivity", (mapped.dock[1] as DockPinSnapshot).className)
        assertEquals(snapshot.dock[2], mapped.dock[2])
        assertEquals("CurrentActivity", mapped.pins[0].className)
        assertEquals("MissingActivity", mapped.pins[1].className)
        assertEquals("ShortcutActivity", mapped.pins[2].className)
    }

    @Test
    fun gesturesSearchOpensThePageOnceWithoutAnIndividualSettingHighlight() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var title: String
            lateinit var firstGesture: String
            lateinit var highlight: String
            scenario.onActivity { activity ->
                title = activity.getString(R.string.settings_gestures)
                firstGesture = activity.getString(R.string.settings_gesture_swipe_up)
                highlight = activity.getString(R.string.settings_search_match)
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            fun results(): Set<AccessibilityNodeInfo> {
                val matches = linkedSetOf<AccessibilityNodeInfo>()
                fun visit(node: AccessibilityNodeInfo) {
                    if (node.isVisibleToUser && !node.isEditable &&
                        node.text?.lineSequence()?.any { it == title } == true
                    ) {
                        generateSequence(node) { it.parent }.firstOrNull { it.isClickable }?.let { matches.add(it) }
                    }
                    for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it) }
                }
                automation.rootInActiveWindow?.let { visit(it) }
                return matches
            }
            assertTrue(until { find { it.isEditable } != null })
            assertTrue(find { it.isEditable }!!.setQuery(title))
            assertTrue(until { results().isNotEmpty() })
            assertEquals("The Gestures page should appear once", 1, results().size)
            val row = results().single()
            assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The Gestures page should open", until {
                find { it.text?.toString() == firstGesture } != null
            })
            assertTrue("A page result has no individual setting to highlight",
                find { it.text?.toString() == highlight } == null)
        }
    }

    @Test
    fun restorePreviewDisclosesPreservedWorkPinsAndWidgetsBeforeConfirmation() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val confirmations = AtomicInteger()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var replacement: String
            lateinit var disclosure: String
            lateinit var confirm: String
            scenario.onActivity { activity ->
                replacement = activity.getString(R.string.layout_restore_replaces, 3)
                disclosure = activity.getString(R.string.layout_restore_excludes)
                confirm = activity.getString(R.string.layout_restore_confirm)
                val snapshot = LayoutSnapshot(4, 5, true, listOf(0), emptyList(), emptyList(), emptyList())
                val preview = LayoutRestorePreview(snapshot, 1, 0, 0, 0, emptyList(), emptyList(), 3)
                activity.setContent {
                    VesnaTheme(dark = false) {
                        RestorePreviewDialog(
                            preview = preview,
                            onDismiss = {},
                            onConfirm = { confirmations.incrementAndGet() },
                        )
                    }
                }
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            assertTrue("The replacement count should be shown", until {
                find { it.text?.toString() == replacement } != null
            })
            assertTrue("The disclosure should be reachable before restoring",
                reveal(automation) { find { it.text?.toString() == disclosure } } != null)
            assertEquals(0, confirmations.get())
            val label = find { it.text?.toString() == confirm }!!
            val button = generateSequence(label) { it.parent }.first { it.isClickable }
            assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { confirmations.get() == 1 })
        }
    }

    @Test
    fun pageIndicatorSelectorOffersAndPersistsEveryChoice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "page-indicator-selector-${java.util.UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored)
        val selected = mutableStateOf(preferences.pageIndicator)
        val choices = listOf(
            PageIndicator.NONE to R.string.settings_page_indicator_none,
            PageIndicator.CIRCLE to R.string.settings_page_indicator_circle,
            PageIndicator.DOT to R.string.settings_page_indicator_dot,
            PageIndicator.LINE to R.string.settings_page_indicator_line,
            PageIndicator.COUNTER to R.string.settings_page_indicator_counter,
        )
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var labels: Map<PageIndicator, String>
                lateinit var heading: String
                scenario.onActivity { activity ->
                    heading = activity.getString(R.string.settings_page_indicator)
                    labels = choices.associate { (choice, labelId) -> choice to activity.getString(labelId) }
                    activity.setContent {
                        VesnaTheme(dark = false) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                PageIndicatorRow(selected.value) {
                                    preferences.pageIndicator = it
                                    selected.value = it
                                }
                            }
                        }
                    }
                }
                val automation = instrumentation.uiAutomation
                assertTrue(until {
                    automation.freshGridRoot()?.findVisible { it.text?.toString() == heading } != null
                })
                fun button() = automation.freshGridRoot()?.findVisible {
                    it.contentDescription?.toString() == heading && it.isClickable
                }
                fun option(label: String) = automation.freshGridRoot()?.findVisible {
                    it.contentDescription?.toString() == label
                }
                fun state() = button()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() }
                assertTrue(until { state() == labels.getValue(PageIndicator.LINE) })
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                for ((choice, _) in choices) {
                    val label = labels.getValue(choice)
                    val control = requireNotNull(button())
                    val bounds = Rect().also(control::getBoundsInScreen)
                    assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                    assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val previousLabel = labels.getValue(preferences.pageIndicator)
                    assertTrue("Current choice must be selected", until {
                        option(previousLabel)?.let { it.isSelected || it.isChecked } == true
                    })
                    assertTrue("Missing $label", until { option(label) != null })
                    val row = requireNotNull(reveal(automation) { option(label)?.takeIf { Rect().also(it::getBoundsInScreen).let { bounds -> bounds.width() >= minimum && bounds.height() >= minimum } } })
                    assertTrue("Cannot select $label", row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { preferences.pageIndicator == choice && state() == label })
                    assertEquals(choice.preferenceValue, stored.getString(WorkspacePreferences.PAGE_INDICATOR, null))
                }
                assertEquals(PageIndicator.COUNTER, WorkspacePreferences(stored).pageIndicator)
                for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                    val current = mutableStateOf(preferences.pageIndicator)
                    val rendered = AtomicBoolean(false)
                    scenario.onActivity { activity ->
                        activity.setContent {
                            VesnaTheme(dark = false) {
                                CompositionLocalProvider(
                                    LocalLayoutDirection provides direction,
                                    LocalDensity provides Density(activity.resources.displayMetrics.density, 1.8f),
                                ) {
                                    Box(Modifier.width(240.dp)) {
                                        PageIndicatorRow(current.value) {
                                            preferences.pageIndicator = it
                                            current.value = it
                                        }
                                        SideEffect { rendered.set(true) }
                                    }
                                }
                            }
                        }
                    }
                    assertTrue(until { rendered.get() && state() == labels.getValue(PageIndicator.COUNTER) })
                    val control = requireNotNull(button())
                    val bounds = Rect().also(control::getBoundsInScreen)
                    assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                    assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val circle = labels.getValue(PageIndicator.CIRCLE)
                    var accepted = false
                    val settled = until {
                        if (!accepted) {
                            val candidate = option(circle)?.takeIf { it.isVisibleToUser && it.isEnabled && it.isClickable }
                            if (candidate != null) accepted = candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        }
                        accepted && preferences.pageIndicator == PageIndicator.CIRCLE && state() == circle
                    }
                    val selectedCircle = accepted && settled
                    assertTrue(
                        if (selectedCircle) "" else "Circle selection failed: direction=$direction accepted=$accepted settled=$settled\n${automation.visibleFixtureTree()}",
                        selectedCircle,
                    )
                    preferences.pageIndicator = PageIndicator.COUNTER
                }
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun widgetRadiusControlsFitNarrowWidthsInBothDirections() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val label = context.getString(R.string.settings_widget_corner_radius)
        val minus = context.getString(R.string.settings_widget_corner_radius_decrease)
        val plus = context.getString(R.string.settings_widget_corner_radius_increase)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            for (width in listOf(220.dp, 120.dp)) {
                for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                    val selected = mutableStateOf(16)
                    val rendered = AtomicBoolean(false)
                    scenario.onActivity { activity ->
                        activity.setContent {
                            VesnaTheme(dark = false) {
                                CompositionLocalProvider(
                                    LocalLayoutDirection provides direction,
                                    LocalDensity provides Density(activity.resources.displayMetrics.density, if (width == 120.dp) 2f else 1f),
                                ) {
                                    Box(Modifier.width(width)) {
                                        WidgetCornerRadiusSetting(selected.value) { selected.value = it }
                                        SideEffect { rendered.set(true) }
                                    }
                                }
                            }
                        }
                    }
                    fun described(text: String) = automation.freshGridRoot()?.findVisible {
                        it.contentDescription?.toString() == text
                    }
                    fun heading() = automation.freshGridRoot()?.findVisible {
                        it.text?.toString() == label
                    }
                    assertTrue(until { rendered.get() && heading() != null && described(label)?.rangeInfo?.current == 16f && described(minus) != null && described(plus) != null })
                    val headingBounds = Rect().also(requireNotNull(heading())::getBoundsInScreen)
                    val track = Rect().also(requireNotNull(described(label))::getBoundsInScreen)
                    val decrement = Rect().also(requireNotNull(described(minus))::getBoundsInScreen)
                    val increment = Rect().also(requireNotNull(described(plus))::getBoundsInScreen)
                    assertFalse(Rect.intersects(headingBounds, track))
                    assertFalse(Rect.intersects(headingBounds, decrement))
                    assertFalse(Rect.intersects(headingBounds, increment))
                    val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
                    assertTrue(track.width() >= minimum && track.height() >= minimum)
                    assertTrue(decrement.width() >= minimum && decrement.height() >= minimum)
                    assertTrue(increment.width() >= minimum && increment.height() >= minimum)
                    if (width == 220.dp) {
                        if (direction == LayoutDirection.Ltr) {
                            assertTrue("LTR: decrement=$decrement track=$track increment=$increment", decrement.right <= track.left && track.right <= increment.left)
                        } else {
                            assertTrue("RTL: decrement=$decrement track=$track increment=$increment", increment.right <= track.left && track.right <= decrement.left)
                        }
                    } else {
                        assertFalse(Rect.intersects(track, decrement))
                        assertFalse(Rect.intersects(track, increment))
                        assertFalse(Rect.intersects(decrement, increment))
                        assertTrue(decrement.top >= track.bottom && increment.top >= track.bottom)
                    }
                    assertTrue(requireNotNull(described(plus)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { selected.value == 17 && described(label)?.rangeInfo?.current == 17f })
                    assertTrue(requireNotNull(described(minus)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { selected.value == 16 && described(label)?.rangeInfo?.current == 16f })
                    assertTrue(requireNotNull(described(label)).performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                        Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 22f) },
                    ))
                    assertTrue(until { selected.value == 22 && described(label)?.rangeInfo?.current == 22f })
                }
            }
        }
    }

    @Test
    fun homeIconSizeControlsFitNarrowWidthsAtLargeFontInBothDirections() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val label = context.getString(R.string.settings_home_icon_size)
        val minus = context.getString(R.string.settings_icon_size_decrease)
        val plus = context.getString(R.string.settings_icon_size_increase)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                val selected = mutableStateOf(125)
                scenario.onActivity { activity ->
                    activity.setContent {
                        VesnaTheme(dark = false) {
                            CompositionLocalProvider(
                                LocalLayoutDirection provides direction,
                                LocalDensity provides Density(activity.resources.displayMetrics.density, 2f),
                            ) {
                                Box(Modifier.width(120.dp)) {
                                    HomeIconSizeSetting(selected.value) { selected.value = it }
                                }
                            }
                        }
                    }
                }
                fun described(text: String) = automation.freshGridRoot()?.findVisible {
                    it.contentDescription?.toString() == text
                }
                fun slider() = described(label)?.takeIf { it.rangeInfo != null }
                assertTrue(until { slider() != null && described(minus) != null && described(plus) != null })
                val track = Rect().also(requireNotNull(slider())::getBoundsInScreen)
                val decrement = Rect().also(requireNotNull(described(minus))::getBoundsInScreen)
                val increment = Rect().also(requireNotNull(described(plus))::getBoundsInScreen)
                val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
                for (bounds in listOf(track, decrement, increment)) {
                    assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                }
                assertFalse(Rect.intersects(track, decrement))
                assertFalse(Rect.intersects(track, increment))
                assertFalse(Rect.intersects(decrement, increment))
                val range = requireNotNull(slider()).rangeInfo
                assertEquals(IconScale.MIN.toFloat(), range.min, .001f)
                assertEquals(IconScale.MAX.toFloat(), range.max, .001f)
                assertTrue(requireNotNull(described(plus)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { selected.value == 126 && slider()?.rangeInfo?.current == 126f })
                val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
                fun setProgress(value: Float) {
                    assertTrue(requireNotNull(slider()).performAction(action, Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value)
                    }))
                }
                setProgress(125f)
                assertTrue(until { selected.value == 125 && slider()?.rangeInfo?.current == 125f })
                setProgress(range.min)
                assertTrue(until { selected.value == range.min.toInt() && slider()?.rangeInfo?.current == range.min && described(minus)?.isEnabled == false })
                setProgress(range.max)
                assertTrue(until { selected.value == range.max.toInt() && slider()?.rangeInfo?.current == range.max && described(plus)?.isEnabled == false })
            }
        }
    }

    @Test
    fun coldSettingsScaleGeometryUsesViewportGridDockAndInsets() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val config = Configuration(instrumentation.targetContext.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_PORTRAIT
            fontScale = 1f
        }
        val context = instrumentation.targetContext.createConfigurationContext(config)
        instrumentation.runOnMainSync {
            val density = context.resources.displayMetrics.density
            fun dp(value: Int) = (value * density + 0.5f).toInt()
            val geometry = IconScaleGeometry(context)
            val input = IconScaleGeometryInput(
                width = dp(800), height = dp(900), insets = Insets.NONE,
                grid = GridCanvas(2, 2),
                padding = WorkspacePadding.NONE to WorkspacePadding.NONE,
                landscape = false, dockCapacity = 2, dockVisible = false, dockLabels = false,
                dockPercent = 100, labelPercent = 100, labelFont = LabelFont.CONDENSED,
                labelShadow = true, labelSingleLine = true,
                searchPlacement = HomeSearchBarPlacement.OFF,
            )
            val sparse = geometry.measure(input)
            assertTrue("Cold Settings must permit >200 when the measured grid fits it", requireNotNull(sparse.homeMaximum) > 200)
            val dense = geometry.measure(input.copy(grid = GridCanvas(4, 6)))
            assertTrue("Changing grid without Home must change the limit", requireNotNull(dense.homeMaximum) < requireNotNull(sparse.homeMaximum))
            val twoLineLabels = geometry.measure(input.copy(grid = GridCanvas(4, 6), labelSingleLine = false))
            assertTrue("Two-line labels constrain the Home maximum without live tiles", requireNotNull(twoLineLabels.homeMaximum) < requireNotNull(dense.homeMaximum))
            val largeTwoLineLabels = geometry.measure(input.copy(grid = GridCanvas(4, 6), labelPercent = 130, labelSingleLine = false))
            assertTrue("Large two-line labels constrain the Home maximum without live tiles", requireNotNull(largeTwoLineLabels.homeMaximum) < requireNotNull(twoLineLabels.homeMaximum))
            val inset = geometry.measure(input.copy(insets = Insets.of(dp(150), 0, dp(150), 0)))
            assertTrue("Window insets constrain the actual usable cells", requireNotNull(inset.homeMaximum) < requireNotNull(sparse.homeMaximum))
            val dockAndSearch = geometry.measure(input.copy(dockVisible = true, searchPlacement = HomeSearchBarPlacement.BELOW_DOCK))
            assertTrue("The dock and search bar reserve usable Home height", requireNotNull(dockAndSearch.homeMaximum) < requireNotNull(sparse.homeMaximum))
            val fiveSlots = geometry.measure(input.copy(dockCapacity = 5))
            assertTrue("More dock slots constrain the dock maximum", requireNotNull(fiveSlots.dockMaximum) < requireNotNull(sparse.dockMaximum))
        }
    }

    @Test
    fun homeIconSizeCanExceedSliderMaximumWithStepButtons() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val label = context.getString(R.string.settings_home_icon_size)
        val plus = context.getString(R.string.settings_icon_size_increase)
        val selected = mutableStateOf(200)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        HomeIconSizeSetting(selected.value, maxPercent = 240) { selected.value = it }
                    }
                }
            }
            fun root() = automation.freshGridRoot()
            fun slider() = root()?.findVisible {
                it.rangeInfo != null && it.contentDescription?.toString() == label
            }
            fun increase() = root()?.findVisible { it.contentDescription?.toString() == plus }
            assertTrue(until { slider() != null && increase() != null })
            assertEquals(240f, requireNotNull(slider()).rangeInfo.max, .001f)
            assertTrue(requireNotNull(increase()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { selected.value == 201 })
            scenario.onActivity { selected.value = 213 }
            assertTrue(until { selected.value == 213 && slider()?.rangeInfo?.current == 213f && increase()?.isEnabled == true })
            assertTrue(requireNotNull(increase()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val expected = context.getString(R.string.settings_icon_size_value, 214)
            assertTrue(until {
                selected.value == 214 && root()?.findVisible {
                    it.text?.toString() == expected ||
                        it.contentDescription?.toString() == expected ||
                        AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() == expected
                } != null && slider()?.let { it.rangeInfo.current == 214f && it.rangeInfo.max == 240f } == true
            })
            val expandedSlider = requireNotNull(slider())
            assertTrue(expandedSlider.performAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 215f) },
            ))
            assertTrue(until { selected.value == 215 && slider()?.rangeInfo?.current == 215f })
            val freshSlider = requireNotNull(slider())
            assertTrue(freshSlider.performAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 200f) },
            ))
            assertTrue(until { selected.value == 200 })
        }
    }

    @Test
    fun homeIconSizeKeyboardStepsFollowLayoutDirectionAbove200() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val label = context.getString(R.string.settings_home_icon_size)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                val initial = if (direction == LayoutDirection.Ltr) 214 else 216
                val selected = mutableStateOf(initial)
                scenario.onActivity { activity ->
                    activity.setContent {
                        VesnaTheme(dark = false) {
                            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                                HomeIconSizeSetting(selected.value, maxPercent = 240) { selected.value = it }
                            }
                        }
                    }
                }
                fun slider() = automation.freshGridRoot()?.findVisible {
                    it.rangeInfo != null && it.contentDescription?.toString() == label
                }
                fun reports(value: Int): Boolean {
                    val node = slider() ?: return false
                    return selected.value == value && node.rangeInfo.current == value.toFloat() &&
                        AccessibilityNodeInfoCompat.wrap(node).stateDescription?.toString() ==
                        context.getString(R.string.settings_icon_size_value, value)
                }
                fun failure(stage: String, expected: Int): String {
                    val node = slider()
                    return "$stage: direction=$direction expected=$expected selected=${selected.value} " +
                        "range=${node?.rangeInfo?.current} focus=${node?.isFocused} " +
                        "stateDescription=${node?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription }}"
                }
                val ready = until { reports(initial) }
                assertTrue(failure("Initial semantics", initial), ready)
                val focusRequested = until {
                    val node = slider() ?: return@until false
                    node.isFocusable && (node.isFocused || node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                }
                assertTrue(failure("Request focus", initial), focusRequested)
                val focused = until { slider()?.isFocused == true }
                assertTrue(failure("Focus", initial), focused)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                val afterRight = if (direction == LayoutDirection.Ltr) initial + 1 else initial - 1
                val rightReported = until { reports(afterRight) }
                assertTrue(failure("Right key", afterRight), rightReported)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                val leftReported = until { reports(initial) }
                assertTrue(failure("Left key", initial), leftReported)
            }
        }
    }

    @Test
    fun homePreviewStaysPinnedAndDecorativeWhenScrollingToRadius() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val height = mutableStateOf(520.dp)
        val radius = mutableStateOf(16)
        val label = context.getString(R.string.settings_widget_corner_radius)
        val plus = context.getString(R.string.settings_widget_corner_radius_increase)
        val up = context.getString(R.string.settings_back_to_root)
        val appName = context.getString(R.string.app_name)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), height, 320.dp, 1f, radius) {
                GridResizeResult.APPLIED
            }
            fun root() = automation.freshGridRoot()
            fun viewport() = root()?.findVisible { it.isScrollable }
            fun slider() = root()?.findVisible {
                it.rangeInfo != null && it.contentDescription?.toString() == label
            }
            fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
            val ready = until { previewTileBounds(scenario) != null && viewport() != null }
            assertTrue("Preview bounds: ${previewTileBounds(scenario)}, scroll viewport bounds: ${viewport()?.let(::bounds)}", ready)
            val preview = requireNotNull(previewTileBounds(scenario))
            val upNode = requireNotNull(root()?.findVisible { it.contentDescription?.toString() == up })
            assertTrue(bounds(upNode).bottom <= preview.top)
            assertTrue(preview.bottom <= bounds(requireNotNull(viewport())).top)
            requireNotNull(reveal(automation, maxAttempts = 24) {
                val scroll = viewport() ?: return@reveal null
                val track = slider() ?: return@reveal null
                val area = bounds(scroll)
                val trackBounds = bounds(track)
                track.takeIf { !trackBounds.isEmpty && trackBounds.top >= area.top && trackBounds.bottom <= area.bottom }
            })
            assertEquals(preview, previewTileBounds(scenario))
            assertEquals(1, root()?.countVisible {
                it.rangeInfo != null && it.contentDescription?.toString() == label
            })
            assertTrue(root()?.findVisible {
                it.text?.toString() == appName || it.contentDescription?.toString() == appName
            } == null)
            val increase = requireNotNull(root()?.findVisible { it.contentDescription?.toString() == plus })
            assertTrue(increase.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { radius.value == 17 })
            val area = bounds(requireNotNull(viewport()))
            val trackBounds = bounds(requireNotNull(slider()))
            assertTrue(trackBounds.top >= area.top && trackBounds.bottom <= area.bottom)
        }
    }

    @Test
    fun homeAndDockPreviewsRenderMatchingPreciseArtworkSizes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scale = mutableStateOf(100)
        val favorite = LauncherApp(AppKey("test.precise.preview", "Main"), "Favorite", ColorDrawable(Color.RED))
        val entry = DockEntry.App(DockPin(1L, favorite))
        val layout = DockLayout(listOf(entry.identity), listOf(entry), mapOf(0 to entry.identity))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        Column(Modifier.width(320.dp)) {
                            HomeSettingsPreview(
                                apps = emptyList(),
                                percent = scale.value,
                                columns = 1,
                                showLabels = true,
                                labelPercent = 100,
                                labelFont = LabelFont.CONDENSED,
                                labelShadow = true,
                                labelSingleLine = true,
                                style = SurfaceStyle(),
                            )
                            DockSettingsPreview(
                                layout = layout,
                                folderContents = emptyMap(),
                                visible = true,
                                capacity = 2,
                                pageCount = 1,
                                percent = scale.value,
                                showLabels = true,
                                labelPercent = 100,
                                labelFont = LabelFont.CONDENSED,
                                style = SurfaceStyle(),
                                backgroundStyle = DockBackgroundStyle(),
                                defaultBackgroundColor = Color.BLACK,
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                            )
                        }
                    }
                }
            }
            fun artworkSizes(): Map<String, Pair<Int, Int>> {
                val result = mutableMapOf<String, Pair<Int, Int>>()
                scenario.onActivity { activity ->
                    fun visit(view: View) {
                        if (view is AppIconView) {
                            val artwork = view.findViewById<View>(R.id.app_icon)
                            val label = view.findViewById<View>(R.id.app_label)
                            if (artwork.width > 0 && artwork.bottom <= label.top && label.bottom <= view.height) {
                                val dock = generateSequence(view.parent) { it.parent }.any { it is DockView }
                                result[if (dock) "dock" else "home"] = artwork.width to artwork.height
                            }
                        }
                        if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
                    }
                    visit(activity.window.decorView)
                }
                return result
            }
            val baseline = (43.5f * context.resources.displayMetrics.density).roundToInt()
            for (percent in listOf(100, 125, 126)) {
                scenario.onActivity { scale.value = percent }
                val size = (baseline * percent / 100f).roundToInt()
                assertTrue("Home and dock preview artwork at $percent% should both be $size px",
                    until { artworkSizes() == mapOf("home" to (size to size), "dock" to (size to size)) })
            }
        }
    }

    @Test
    fun dockIconSliderHasOneLabeledAdjustableNode() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val title = context.getString(R.string.settings_dock_icon_size)
        val scale = mutableStateOf(100)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(560.dp),
                width = 320.dp, page = SettingsPage.DOCK, searchTarget = R.string.settings_dock_icon_size, dockScale = scale,
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            fun slider() = root()?.findVisible { it.rangeInfo != null && it.contentDescription?.toString() == title }
            fun viewport() = root()?.findVisible { it.isScrollable }
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            val node = requireNotNull(reveal(automation, maxAttempts = 24) {
                val track = slider() ?: return@reveal null
                val scroll = viewport() ?: return@reveal null
                val trackBounds = Rect().also(track::getBoundsInScreen)
                val scrollBounds = Rect().also(scroll::getBoundsInScreen)
                track.takeIf { trackBounds.height() >= minimum && trackBounds.top >= scrollBounds.top && trackBounds.bottom <= scrollBounds.bottom }
            })
            assertTrue(node.isEnabled)
            assertEquals(100f, node.rangeInfo.current, .001f)
            assertEquals(1, root()?.countVisible { it.contentDescription?.toString() == title })
            val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
            assertTrue(node.actionList.any { it.id == action })
            val arguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 110f) }
            assertTrue(node.performAction(action, arguments))
            assertTrue(until { scale.value == 110 && slider()?.rangeInfo?.current == 110f })
            val updatedSlider = requireNotNull(slider())
            assertEquals(70f, updatedSlider.rangeInfo.min, .001f)
            assertEquals(200f, updatedSlider.rangeInfo.max, .001f)
            val updatedArguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 155f) }
            assertTrue(updatedSlider.performAction(action, updatedArguments))
            assertTrue(until { scale.value == 155 && slider()?.rangeInfo?.current == 155f })
            val increase = context.getString(R.string.settings_icon_size_increase)
            val increaseButton = requireNotNull(root()?.findVisible { it.contentDescription?.toString() == increase })
            assertTrue(increaseButton.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { scale.value == 156 && slider()?.rangeInfo?.current == 156f })
            val decrease = context.getString(R.string.settings_icon_size_decrease)
            val minimumArguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 70f) }
            assertTrue(requireNotNull(slider()).performAction(action, minimumArguments))
            assertTrue(until {
                scale.value == 70 && slider()?.rangeInfo?.current == 70f &&
                    root()?.findVisible { it.contentDescription?.toString() == decrease }?.isEnabled == false
            })
            val maximumArguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 200f) }
            assertTrue(requireNotNull(slider()).performAction(action, maximumArguments))
            assertTrue(until {
                scale.value == 200 && slider()?.rangeInfo?.current == 200f &&
                    root()?.findVisible { it.contentDescription?.toString() == increase }?.isEnabled == false
            })
        }
    }

    @Test
    fun dockIndependentLimitChangesWithoutLosingSavedValues() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val title = context.getString(R.string.settings_dock_icon_size)
        val plus = context.getString(R.string.settings_icon_size_increase)
        val minus = context.getString(R.string.settings_icon_size_decrease)
        val scale = mutableStateOf(250)
        val maximum = mutableStateOf<Int?>(300)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(560.dp),
                width = 320.dp, page = SettingsPage.DOCK, searchTarget = R.string.settings_dock_icon_size,
                dockScale = scale, dockFollowHome = mutableStateOf(false), dockScaleMaximum = maximum,
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            fun slider() = root()?.findVisible { it.rangeInfo != null && it.contentDescription?.toString() == title }
            fun step(label: String) = root()?.findVisible { it.contentDescription?.toString() == label }
            val initial = requireNotNull(reveal(automation, maxAttempts = 24) { slider() })
            assertEquals(250f, initial.rangeInfo.current, .001f)
            assertEquals(300f, initial.rangeInfo.max, .001f)

            scenario.onActivity { maximum.value = 160 }
            assertTrue(until {
                slider()?.rangeInfo?.current == 250f && step(plus)?.isEnabled == false
            })
            assertEquals(250, scale.value)
            assertTrue(requireNotNull(reveal(automation, maxAttempts = 24) { step(minus) })
                .performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { scale.value == 249 && slider()?.rangeInfo?.current == 249f })

            val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
            val arguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 160f) }
            assertTrue(requireNotNull(reveal(automation, maxAttempts = 24) { slider() }).performAction(action, arguments))
            assertTrue(until { scale.value == 160 && slider()?.rangeInfo?.current == 160f })

            scenario.onActivity { maximum.value = 320 }
            assertTrue(until { slider()?.rangeInfo?.max == 320f && step(plus)?.isEnabled == true })
            assertEquals(160, scale.value)
        }
    }

    @Test
    fun dockMatchUsesHomeForDisabledControlsAndLivePreviewInBothDirections() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("dock_icon_follows_home_icon_scale")
        val saved = raw.all.filterKeys { it in keys }
        val title = context.getString(R.string.settings_dock_icon_size)
        val match = context.getString(R.string.settings_dock_match_desktop)
        val plus = context.getString(R.string.settings_icon_size_increase)
        val minus = context.getString(R.string.settings_icon_size_decrease)
        val favorite = LauncherApp(AppKey("test.match.preview", "Main"), "Favorite", ColorDrawable(android.graphics.Color.RED))
        val app = DockEntry.App(DockPin(1, favorite))
        val folder = DockEntry.Folder(Folder(2, "Folder", cellIndex = 1))
        val layout = mutableStateOf<DockLayout?>(
            DockLayout(listOf(app.identity, folder.identity), listOf(app, folder),
                mapOf(0 to app.identity, 1 to folder.identity)),
        )
        try {
            for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                val home = mutableStateOf(120)
                val dock = mutableStateOf(80)
                val following = mutableStateOf(true)
                ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                    composeGridFixture(
                        scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(600.dp),
                        width = 320.dp, page = SettingsPage.DOCK, direction = direction,
                        dockLayout = layout, homeScale = home, dockScale = dock, dockFollowHome = following,
                    ) { GridResizeResult.APPLIED }
                    fun root() = automation.freshGridRoot()
                    fun slider() = root()?.findVisible { it.rangeInfo != null && it.contentDescription?.toString() == title }
                    fun step(label: String) = root()?.findVisible { it.contentDescription?.toString() == label }
                    fun checkbox() = automation.settingsChoice(match)
                    assertTrue(until { dockPreviewSnapshot(scenario)?.artworkWidths?.size == 2 })
                    val initialWidths = requireNotNull(dockPreviewSnapshot(scenario)).artworkWidths
                    val linkedSlider = requireNotNull(reveal(automation, maxAttempts = 24) { slider() })
                    assertFalse(linkedSlider.isEnabled)
                    assertEquals(120f, linkedSlider.rangeInfo.current, .001f)
                    val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                    for (label in listOf(minus, plus)) {
                        val button = requireNotNull(step(label))
                        val bounds = Rect().also(button::getBoundsInScreen)
                        assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                        assertFalse(button.isEnabled)
                        assertFalse(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    }
                    assertFalse(linkedSlider.performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                        Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 90f) },
                    ))
                    assertEquals(80, dock.value)
                    scenario.onActivity { home.value = 130 }
                    assertTrue(until {
                        slider()?.rangeInfo?.current == 130f &&
                            dockPreviewSnapshot(scenario)?.artworkWidths?.zip(initialWidths)?.all { (now, before) -> now > before } == true
                    })
                    scenario.onActivity { home.value = 214 }
                    assertTrue(until {
                        slider()?.let { node ->
                            !node.isEnabled && node.rangeInfo.current == 214f &&
                                node.rangeInfo.max >= 214f &&
                                node.actionList.none { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id }
                        } == true
                    })
                    val linked = requireNotNull(reveal(automation, maxAttempts = 24) { checkbox() })
                    assertTrue(linked.isChecked)
                    assertTrue(linked.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { slider() })
                    assertTrue(until { !following.value && slider()?.let { it.isEnabled && it.rangeInfo.current == 80f } == true })
                    assertTrue(requireNotNull(step(plus)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { dock.value == 81 && slider()?.rangeInfo?.current == 81f })
                    assertTrue(requireNotNull(reveal(automation, maxAttempts = 24) { checkbox() }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { slider() })
                    assertTrue(until {
                        following.value && dock.value == 81 && slider()?.let { !it.isEnabled && it.rangeInfo.current == 214f } == true
                    })
                    assertTrue(requireNotNull(reveal(automation, maxAttempts = 24) { checkbox() }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { slider() })
                    assertTrue(until { !following.value && slider()?.rangeInfo?.current == 81f })
                }
            }
        } finally {
            restoreSettingsValues(raw, keys, saved)
        }
    }

    @Test
    fun dockMatchPersistsAndUpdatesRealHomeDuringSettingsAndRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("workspace_icon_scale_percent", "dock_icon_scale_percent",
            "dock_icon_follows_home_icon_scale", "gesture_hint_shown")
        val saved = raw.all.filterKeys { it in keys }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen/dock"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        val match = context.getString(R.string.settings_dock_match_desktop)
        val title = context.getString(R.string.settings_dock_icon_size)
        val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
        try {
            assertTrue(raw.edit().putInt("workspace_icon_scale_percent", 120)
                .putInt("dock_icon_scale_percent", 80)
                .putBoolean("dock_icon_follows_home_icon_scale", true)
                .putBoolean("gesture_hint_shown", true).commit())
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                fun homeScale(): Float {
                    var scale = 0f
                    home.onActivity { scale = it.findViewById<DockView>(R.id.dock).iconScale }
                    return scale
                }
                assertEquals(1.2f, homeScale(), .001f)
                home.onActivity { it.startActivity(intent) }
                var settings = requireNotNull(monitor.waitForActivityWithTimeout(5_000))
                try {
                    fun slider() = automation.freshGridRoot()?.findVisible {
                        it.rangeInfo != null && it.contentDescription?.toString() == title
                    }
                    fun checkbox() = automation.settingsChoice(match)
                    val initial = requireNotNull(reveal(automation, maxAttempts = 24) { slider() })
                    assertFalse(initial.isEnabled)
                    assertEquals(120f, initial.rangeInfo.current, .001f)
                    home.onActivity { WorkspacePreferences(raw).iconScalePercent = 130 }
                    assertTrue(until { homeScale() == 1.3f && slider()?.rangeInfo?.current == 130f })
                    assertTrue(requireNotNull(reveal(automation, maxAttempts = 24) { checkbox() })
                        .performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { slider() })
                    assertTrue(until { homeScale() == .8f && slider()?.let { it.isEnabled && it.rangeInfo.current == 80f } == true })
                    val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
                    assertTrue(requireNotNull(slider()).performAction(action, Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 90f)
                    }))
                    assertTrue(until { homeScale() == .9f && raw.getInt("dock_icon_scale_percent", 0) == 90 })
                    assertTrue(requireNotNull(reveal(automation, maxAttempts = 24) { checkbox() }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { slider() })
                    assertTrue(until { homeScale() == 1.3f && slider()?.let { !it.isEnabled && it.rangeInfo.current == 130f } == true })
                    home.onActivity { activity ->
                        activity.applyHomeLayout(true, Surface.ROTATION_270)
                        assertEquals(1.3f, activity.findViewById<DockView>(R.id.dock).iconScale, .001f)
                    }
                    val originalSettings = settings
                    instrumentation.runOnMainSync { originalSettings.recreate() }
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var recreatedSettings: android.app.Activity? = null
                    while (recreatedSettings == null && SystemClock.uptimeMillis() < deadline) {
                        val next = monitor.waitForActivityWithTimeout((deadline - SystemClock.uptimeMillis()).coerceAtLeast(1))
                        if (next !== originalSettings) recreatedSettings = next
                    }
                    settings = requireNotNull(recreatedSettings) { "Settings did not recreate" }
                    assertTrue(requireNotNull(reveal(automation, maxAttempts = 24) { checkbox() }).isChecked)
                    assertEquals(90, raw.getInt("dock_icon_scale_percent", 0))
                } finally {
                    instrumentation.runOnMainSync { settings.finish() }
                }
                assertTrue(until { home.state == Lifecycle.State.RESUMED })
                home.recreate()
                assertTrue(until { homeScale() == 1.3f })
                assertTrue(raw.edit().putBoolean("dock_icon_follows_home_icon_scale", false).commit())
                assertTrue(until { homeScale() == .9f })
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            restoreSettingsValues(raw, keys, saved)
        }
    }

    @Test
    fun homeSearchAppearanceSavesAndReturnsToTheSameHomePosition() = InstrumentationRegistry.getInstrumentation().uiAutomation.withFocusedSettingsWindow {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        fun affected(key: String) = key == WorkspacePreferences.SEARCH_BAR_PLACEMENT ||
            key == WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED ||
            key == WorkspacePreferences.HOME_SEARCH_BAR_ACTIONS ||
            key == WorkspacePreferences.HOME_SEARCH_GOOGLE_INTERFACE ||
            key.startsWith("style_home_search_") ||
            (key.startsWith("style_swatch_") && key.contains("_HOME_SEARCH_"))
        val saved = raw.all.filterKeys(::affected)
        val styles = SurfaceStylePreferences(context)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen"))
            .setClass(context, SettingsActivity::class.java)
        try {
            styles.homeSearchAppearance = HomeSearchAppearance.Default
            styles.homeSearchOptions = HomeSearchOptions.Default
            WorkspacePreferences(context).homeSearchBarActions = listOf(HomeBarAction.ASSISTANT)
            WorkspacePreferences(context).homeSearchGoogleInterface = false
            val drawerAppearance = DrawerPreferences(context).searchAppearance
            WorkspacePreferences(context).searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.SURFACE, Color.WHITE)
            styles.set(StyleSurface.HOME_SEARCH, StyleColorRole.TEXT, null)
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun root() = automation.freshGridRoot()
                fun described(id: Int) = root()?.findVisible {
                    it.isClickable && it.contentDescription?.toString() == context.getString(id)
                }
                fun gear() = described(R.string.settings_home_search_appearance)
                fun placement() = described(R.string.settings_search_bar)
                fun options() = root()?.findVisible {
                    it.contentDescription?.toString() == context.getString(R.string.settings_label_options)
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                assertTrue(until { options() != null || root()?.findVisible { it.isScrollable } != null })
                val expand = requireNotNull(reveal(automation, maxAttempts = 32) { options() })
                assertTrue(expand.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    options()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } ==
                        context.getString(R.string.settings_group_expanded)
                })
                val select = requireNotNull(reveal(automation, maxAttempts = 32) { placement() })
                val settingsWindowId = select.windowId
                assertTrue(select.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val above = context.getString(R.string.settings_search_bar_above)
                fun option(label: String) = root()?.findVisible {
                    it.windowId != settingsWindowId &&
                        (it.contentDescription?.toString() == label || it.text?.toString() == label)
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable } }
                val optionVisible = until { option(above) != null }
                if (!optionVisible) requireNotNull(reveal(automation, maxAttempts = 16) { option(above) }) {
                    "Above-dock option missing: ${automation.visibleFixtureTree()}"
                }
                assertTrue("Above-dock option must be actionable", until {
                    option(above)?.let { it.refresh() && it.isEnabled && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true
                })
                assertTrue(until {
                    WorkspacePreferences(context).searchBarPlacement == HomeSearchBarPlacement.ABOVE_DOCK
                })
                awaitSettingsWindow(scenario, automation, settingsWindowId)
                val restoredPlacement = requireNotNull(
                    reveal(automation, maxAttempts = 32) { placement() }
                        ?: reveal(automation, forward = false, maxAttempts = 32) { placement() },
                ) { "Could not reveal updated placement: ${automation.visibleFixtureTree()}" }
                assertEquals(above, AccessibilityNodeInfoCompat.wrap(restoredPlacement).stateDescription?.toString())
                val control = requireNotNull(reveal(automation, maxAttempts = 32) { gear() })
                val before = Rect().also(control::getBoundsInScreen)
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                fun back() = described(R.string.settings_dock_back_to_home)
                assertTrue(until { back() != null })
                scenario.recreate()
                assertTrue("Recreation must retain the editor and its Home origin", until {
                    var hasWindowFocus = false
                    scenario.onActivity { hasWindowFocus = it.hasWindowFocus() }
                    hasWindowFocus && back() != null
                })
                val colorsTab = context.getString(R.string.settings_style_colors)
                assertTrue("Colors tab must be actionable", until { root()?.findVisibleClickableLabel(colorsTab)?.let { it.refresh() && it.isEnabled && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true })
                val textTab = context.getString(R.string.settings_style_text)
                assertTrue("Text tab must become visible", until { root()?.findVisible { it.text?.toString() == textTab || it.contentDescription?.toString() == textTab } != null })
                assertTrue("Text tab must be actionable", until { root()?.findVisibleClickableLabel(textTab)?.let { it.refresh() && it.isEnabled && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true })
                val selectedTextTab = if (until { root()?.findVisibleSelectedLabel(textTab) != null }) {
                    root()?.findVisibleSelectedLabel(textTab)
                } else {
                    reveal(automation, forward = false, maxAttempts = 32) { root()?.findVisibleSelectedLabel(textTab) }
                        ?: reveal(automation, maxAttempts = 32) { root()?.findVisibleSelectedLabel(textTab) }
                }
                requireNotNull(selectedTextTab) { "Selected text tab missing: ${automation.visibleFixtureTree()}" }
                val black = context.getString(R.string.settings_style_color_value, "#000000")
                val swatchVisible = until { root()?.findVisibleClickableLabel(black) != null }
                val swatch = requireNotNull(if (swatchVisible) root()?.findVisibleClickableLabel(black) else reveal(automation, maxAttempts = 32) {
                    root()?.findVisibleClickableLabel(black)
                }) { "The Home search editor must expose its text colors: ${automation.visibleFixtureTree()}" }
                assertTrue(swatch.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { styles.get(StyleSurface.HOME_SEARCH).text == Color.BLACK })
                val appearanceTab = context.getString(R.string.feed_search_style_appearance)
                assertTrue("Appearance tab must be actionable", until {
                    root()?.findVisibleClickableLabel(appearanceTab)?.let {
                        it.refresh() && it.isEnabled && it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } == true
                })
                fun slider(label: Int) = root()?.findVisible {
                    it.rangeInfo != null && it.contentDescription?.toString() == context.getString(label)
                }
                fun setProgress(label: Int, value: Float) {
                    val seek = requireNotNull(reveal(automation, maxAttempts = 32) { slider(label) })
                    assertTrue(Rect().also(seek::getBoundsInScreen).height() >=
                        (48 * context.resources.displayMetrics.density).toInt() - 1)
                    val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value) }
                    assertTrue(seek.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
                }
                val transparencyLabel = R.string.settings_drawer_search_transparency
                val radiusLabel = R.string.settings_popup_corner_radius
                fun awaitTransparency(value: Int) {
                    assertTrue("Transparency must be saved and rendered as $value", until {
                        styles.homeSearchAppearance.transparency == value &&
                            slider(transparencyLabel)?.rangeInfo?.current == value.toFloat()
                    })
                }
                setProgress(transparencyLabel, 50f)
                awaitTransparency(50)
                val minimumButtonSize = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                fun transparencyStep(id: Int) = root()?.findVisible {
                    it.contentDescription?.toString() == context.getString(id)
                }
                val increaseTransparency = requireNotNull(reveal(automation, maxAttempts = 32) {
                    transparencyStep(R.string.settings_drawer_search_transparency_increase)
                })
                val increaseBounds = Rect().also(increaseTransparency::getBoundsInScreen)
                assertTrue(increaseBounds.width() >= minimumButtonSize && increaseBounds.height() >= minimumButtonSize)
                assertTrue(increaseTransparency.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                awaitTransparency(51)
                val decreaseTransparency = requireNotNull(reveal(automation, maxAttempts = 32) {
                    transparencyStep(R.string.settings_drawer_search_transparency_decrease)
                })
                val decreaseBounds = Rect().also(decreaseTransparency::getBoundsInScreen)
                assertTrue(decreaseBounds.width() >= minimumButtonSize && decreaseBounds.height() >= minimumButtonSize)
                assertTrue(decreaseTransparency.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                awaitTransparency(50)
                val previewTag = "home-search-style-preview"
                fun previewAlpha(): Int {
                    var alpha = -1
                    scenario.onActivity { activity ->
                        val view = requireNotNull(activity.window.decorView.findViewWithTag<View>(previewTag))
                        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                        try {
                            view.draw(Canvas(bitmap))
                            alpha = Color.alpha(bitmap.getPixel(view.width / 2, view.height / 2))
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    return alpha
                }
                assertTrue(until { previewAlpha() == 128 })
                fun switchRow(label: Int) = root()?.findVisible {
                    it.text?.toString() == context.getString(label) ||
                        it.contentDescription?.toString() == context.getString(label)
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isCheckable } }
                val wireframeLabel = R.string.settings_drawer_search_wireframe
                val shadowLabel = R.string.settings_label_shadow
                for (label in listOf(wireframeLabel, shadowLabel)) {
                    val row = requireNotNull(reveal(automation, maxAttempts = 32) { switchRow(label) })
                    val bounds = Rect().also(row::getBoundsInScreen)
                    assertTrue("Switch row must be at least 48dp high", bounds.height() >= (48 * context.resources.displayMetrics.density).toInt())
                    if (!row.isChecked) assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { switchRow(label)?.isChecked == true })
                    if (label == wireframeLabel) assertTrue(until { previewAlpha() == 0 })
                }
                setProgress(radiusLabel, 8f)
                assertTrue("Preview must render the new corner radius", until {
                    var rendered = false
                    scenario.onActivity { activity ->
                        val preview = activity.window.decorView.findViewWithTag<View>(previewTag) ?: return@onActivity
                        val outer = preview.background as? android.graphics.drawable.LayerDrawable ?: return@onActivity
                        val inset = outer.getDrawable(0) as? InsetDrawable ?: return@onActivity
                        val inner = inset.drawable as? android.graphics.drawable.LayerDrawable ?: return@onActivity
                        val gradient = inner.getDrawable(0) as? android.graphics.drawable.GradientDrawable ?: return@onActivity
                        val assistant = preview.findViewById<View>(R.id.home_assistant) ?: return@onActivity
                        val expected = 8 * preview.resources.displayMetrics.density
                        rendered = kotlin.math.abs(gradient.cornerRadius - expected) < .01f &&
                            preview.isLaidOut && !preview.isLayoutRequested &&
                            assistant.isLaidOut && !assistant.isLayoutRequested
                    }
                    rendered
                })
                scenario.onActivity { styles.homeSearchOptions = HomeSearchOptions(HomeSearchIcon.VESNA, true) }
                assertTrue(until {
                    var tinted = false
                    scenario.onActivity { activity ->
                        val preview = activity.window.decorView.findViewWithTag<View>(previewTag)
                        tinted = preview?.findViewById<ImageView>(R.id.home_assistant)?.imageTintList != null
                    }
                    tinted
                })
                scenario.onActivity { activity ->
                    val preview = requireNotNull(activity.window.decorView.findViewWithTag<View>(previewTag))
                    val reference = android.view.LayoutInflater.from(preview.context)
                        .cloneInContext(preview.context)
                        .inflate(R.layout.view_home_search_bar, null, false) as android.widget.LinearLayout
                    reference.layoutDirection = preview.layoutDirection
                    if ((preview as android.widget.LinearLayout).orientation == android.widget.LinearLayout.VERTICAL) {
                        reference.orientation = android.widget.LinearLayout.VERTICAL
                        dev.vladon.vesna.launcher.ui.configureLandscapeHomeSearchBar(reference)
                        dev.vladon.vesna.launcher.ui.applyHomeSearchSurfaceInset(reference, true)
                    }
                    dev.vladon.vesna.launcher.ui.applyHomeSearchBarStyle(
                        reference,
                        styles.getSearchBar(StyleSurface.HOME_SEARCH),
                        styles.homeSearchAppearance,
                        options = styles.homeSearchOptions,
                    )
                    val width = preview.width
                    val height = preview.height
                    val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
                    val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
                    reference.measure(widthSpec, heightSpec)
                    reference.layout(0, 0, width, height)
                    val previewBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val referenceBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    try {
                        preview.draw(Canvas(previewBitmap))
                        reference.draw(Canvas(referenceBitmap))
                        val matches = previewBitmap.sameAs(referenceBitmap)
                        var detail = ""
                        if (!matches) {
                            var differingPixels = 0
                            var firstDifference: String? = null
                            for (y in 0 until height) for (x in 0 until width) {
                                val previewPixel = previewBitmap.getPixel(x, y)
                                val referencePixel = referenceBitmap.getPixel(x, y)
                                if (previewPixel != referencePixel) {
                                    differingPixels++
                                    if (firstDifference == null) {
                                        firstDifference = "($x, $y): preview=0x${previewPixel.toUInt().toString(16)} reference=0x${referencePixel.toUInt().toString(16)}"
                                    }
                                }
                            }
                            fun imageViewDetails(view: View): String {
                                val image = view.findViewById<android.widget.ImageView>(R.id.home_assistant)
                                return if (image == null) "missing" else {
                                    val bounds = android.graphics.Rect().also(image.drawable::copyBounds)
                                    val values = FloatArray(9).also(image.imageMatrix::getValues)
                                    "bounds=${image.left},${image.top},${image.right},${image.bottom}, " +
                                        "padding=${image.paddingLeft},${image.paddingTop},${image.paddingRight},${image.paddingBottom}, " +
                                        "drawableBounds=$bounds, imageMatrix=${values.contentToString()}"
                                }
                            }
                            detail = "; differingPixels=$differingPixels, firstDifference=$firstDifference; " +
                                "previewAssistant={${imageViewDetails(preview)}}, " +
                                "referenceAssistant={${imageViewDetails(reference)}}"
                        }
                        assertTrue("The editor preview must match the real Home renderer$detail", matches)
                    } finally {
                        previewBitmap.recycle()
                        referenceBitmap.recycle()
                    }
                }
                assertEquals(HomeSearchAppearance(50, true, true, 8), styles.homeSearchAppearance)
                assertEquals(drawerAppearance, DrawerPreferences(context).searchAppearance)
                scenario.recreate()
                val restoredWireframe = requireNotNull(
                    reveal(automation, forward = false, maxAttempts = 32) { switchRow(wireframeLabel) },
                )
                assertTrue(restoredWireframe.isChecked)
                assertEquals(HomeSearchAppearance(50, true, true, 8), styles.homeSearchAppearance)
                assertTrue(requireNotNull(back()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Back must restore the Home reading position", until {
                    gear()?.let { Rect().also(it::getBoundsInScreen) == before } == true
                })
                assertEquals(HomeSearchBarPlacement.ABOVE_DOCK, WorkspacePreferences(context).searchBarPlacement)
                assertEquals(Color.BLACK, styles.get(StyleSurface.HOME_SEARCH).text)
                assertTrue(until {
                    placement()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == above
                })
                assertTrue(requireNotNull(gear()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { back() != null })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("System Back must also return to Home", until {
                    gear()?.let { Rect().also(it::getBoundsInScreen) == before } == true
                })
                val restoredOptions = requireNotNull(reveal(automation, forward = false, maxAttempts = 32) { options() })
                assertEquals(context.getString(R.string.settings_group_expanded),
                    AccessibilityNodeInfoCompat.wrap(restoredOptions).stateDescription?.toString())
            }
        } finally {
            restoreSettingsValues(raw, (raw.all.keys.filter(::affected) + saved.keys).distinct(), saved)
        }
    }

    @Test
    fun homeSearchAppearanceRestoresTheSearchHighlight() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            fun root() = automation.freshGridRoot()
            val title = context.getString(R.string.settings_search_bar)
            val match = context.getString(R.string.settings_search_match)
            assertTrue(until { root()?.findVisible { it.isEditable }?.setQuery(title) == true })
            val resultVisible = until { root()?.findVisibleClickableLabel(title) != null }
            val result = requireNotNull(if (resultVisible) root()?.findVisibleClickableLabel(title) else reveal(automation, maxAttempts = 32) { root()?.findVisibleClickableLabel(title) })
            assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            hideFixtureIme(scenario)
            automation.waitForIdle(250, 4_000)
            requireNotNull(reveal(automation, maxAttempts = 32) {
                root()?.findVisible { it.text?.toString() == match }
            }) { "Could not reveal initial search-match text: ${automation.visibleFixtureTree()}" }
            val gear = requireNotNull(reveal(automation, maxAttempts = 32) {
                root()?.findVisible { it.isClickable && it.contentDescription?.toString() == context.getString(R.string.settings_home_search_appearance) }
            })
            val before = Rect().also(gear::getBoundsInScreen)
            assertTrue(gear.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                root()?.findVisible { it.contentDescription?.toString() == context.getString(R.string.settings_dock_back_to_home) } != null
            })
            scenario.recreate()
            assertTrue(until {
                root()?.findVisible { it.contentDescription?.toString() == context.getString(R.string.settings_dock_back_to_home) } != null
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            val restored = until {
                root()?.findVisible {
                    it.isClickable && it.contentDescription?.toString() == context.getString(R.string.settings_home_search_appearance)
                }?.let { Rect().also(it::getBoundsInScreen) == before } == true
            }
            assertTrue(
                if (restored) "" else "Returning from the editor must retain the original search target and reading position: " +
                    "expected gear=$before\n${automation.visibleFixtureTree()}",
                restored,
            )
            requireNotNull(reveal(automation, forward = false, maxAttempts = 32) {
                root()?.findVisible { it.text?.toString() == match }
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            val labelDetail = context.getString(R.string.settings_label_shadow_detail)
            assertTrue(until { root()?.findVisible { it.isEditable }?.setQuery(labelDetail) == true })
            val shadowLabel = context.getString(R.string.settings_label_shadow)
            val labelResultVisible = until { root()?.findVisibleClickableLabel(shadowLabel) != null }
            val labelResult = requireNotNull(if (labelResultVisible) root()?.findVisibleClickableLabel(shadowLabel) else reveal(automation, maxAttempts = 32) {
                root()?.findVisibleClickableLabel(shadowLabel)
            })
            assertTrue(labelResult.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { root()?.findVisible { it.text?.toString() == match } != null })
            val options = requireNotNull(reveal(automation, forward = false, maxAttempts = 32) {
                root()?.findVisible {
                    it.contentDescription?.toString() == context.getString(R.string.settings_label_options)
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            })
            assertEquals(context.getString(R.string.settings_group_expanded),
                AccessibilityNodeInfoCompat.wrap(options).stateDescription?.toString())
        }
    }

    @Test
    fun homeSearchAppearanceStillReturnsToStyleWhenOpenedFromStyle() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen"))
            .setClass(context, SettingsActivity::class.java)
        ActivityScenario.launch<SettingsActivity>(intent).use {
            fun root() = automation.freshGridRoot()
            val gear = requireNotNull(reveal(automation, maxAttempts = 32) {
                root()?.findVisible {
                    it.isClickable && it.contentDescription?.toString() == context.getString(R.string.settings_home_search_appearance)
                }
            })
            assertTrue(gear.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val homeBack = context.getString(R.string.settings_dock_back_to_home)
            assertTrue(until { root()?.findVisible { it.isClickable && it.contentDescription?.toString() == homeBack } != null })
            assertTrue(requireNotNull(root()?.findVisible { it.isClickable && it.contentDescription?.toString() == homeBack })
                .performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                root()?.findVisible { it.isClickable && it.contentDescription?.toString() == context.getString(R.string.settings_home_search_appearance) } != null
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            val styleTab = context.getString(R.string.settings_tab_style)
            assertTrue(until { root()?.findVisibleClickableLabel(styleTab) != null })
            assertTrue(requireNotNull(root()?.findVisibleClickableLabel(styleTab)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val editor = requireNotNull(reveal(automation, maxAttempts = 32) {
                root()?.findVisibleClickableLabel(context.getString(R.string.settings_style_home_search))
            })
            assertTrue(editor.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val backLabel = context.getString(R.string.settings_style_back)
            assertTrue(until { root()?.findVisible { it.isClickable && it.contentDescription?.toString() == backLabel } != null })
            assertTrue(requireNotNull(root()?.findVisible { it.isClickable && it.contentDescription?.toString() == backLabel })
                .performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { root()?.findVisibleSelectedLabel(styleTab) != null })
        }
    }

    @Test
    fun homeSearchAppearanceEditorFitsLandscapeWithLargeTextAndRtl() =
        InstrumentationRegistry.getInstrumentation().uiAutomation.withFocusedSettingsWindow {
          val instrumentation = InstrumentationRegistry.getInstrumentation()
          val target = instrumentation.targetContext
          val automation = instrumentation.uiAutomation
          val file = "home-search-landscape-${java.util.UUID.randomUUID()}"
          try {
              for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                  lateinit var isolated: Context
                  ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                      scenario.onActivity { activity ->
                          isolated = object : android.content.ContextWrapper(activity) {
                              override fun getSharedPreferences(name: String?, mode: Int) = activity.getSharedPreferences(file, mode)
                          }
                          val configuration = Configuration(activity.resources.configuration).apply {
                              orientation = Configuration.ORIENTATION_LANDSCAPE
                              fontScale = 2f
                          }
                          activity.setContent {
                              CompositionLocalProvider(
                                  LocalContext provides isolated,
                                  LocalConfiguration provides configuration,
                                  LocalDensity provides Density(activity.resources.displayMetrics.density, 2f),
                                  LocalLayoutDirection provides direction,
                              ) {
                                  VesnaTheme(dark = direction == LayoutDirection.Rtl) {
                                      Box(Modifier.width(260.dp).height(300.dp)) {
                                          SurfaceStyleEditor(
                                              surface = StyleSurface.HOME_SEARCH,
                                              title = R.string.settings_style_home_search,
                                              style = SurfaceStyle(), legacyStyle = null,
                                              role = StyleColorRole.SURFACE, onRoleChange = {},
                                              palette = LauncherPalette.VESNA,
                                              themeMode = if (direction == LayoutDirection.Rtl) ThemeMode.DARK else ThemeMode.LIGHT,
                                              drawerBackground = DrawerBackgroundMode.THEME,
                                              apps = emptyList(), onColorChange = { _, _ -> },
                                              onMinimumTextToneDifferenceChange = {},
                                              openHomeAppearance = true, modifier = Modifier.fillMaxSize(),
                                          )
                                      }
                                  }
                              }
                          }
                      }
                      assertTrue(until {
                          var ready = false
                          scenario.onActivity { activity ->
                              val preview = activity.window.decorView.findViewWithTag<android.widget.LinearLayout>("home-search-style-preview")
                              ready = preview != null && preview.width > 0 && preview.height > 0
                          }
                          ready
                      })
                      scenario.onActivity { activity ->
                          val preview = requireNotNull(activity.window.decorView.findViewWithTag<android.widget.LinearLayout>("home-search-style-preview"))
                          val minimum = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                          assertEquals(android.widget.LinearLayout.VERTICAL, preview.orientation)
                          assertEquals(minimum, preview.width)
                          val inset = (dev.vladon.vesna.launcher.ui.LANDSCAPE_SEARCH_SURFACE_INSET_DP * activity.resources.displayMetrics.density + .5f).toInt()
                          val background = preview.background as android.graphics.drawable.LayerDrawable
                          assertEquals(inset, background.getLayerInsetLeft(0))
                          assertEquals(inset, background.getLayerInsetRight(0))
                      }
                      fun root() = automation.freshGridRoot()
                      fun slider() = root()?.findVisible {
                          it.rangeInfo != null && it.contentDescription?.toString() == target.getString(R.string.settings_drawer_search_transparency)
                      }
                      fun step(id: Int) = root()?.findVisible { it.contentDescription?.toString() == target.getString(id) }
                      val minimum = (48 * target.resources.displayMetrics.density).toInt() - 1
                      fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
                      val track = requireNotNull(reveal(automation, maxAttempts = 32) {
                          val viewport = root()?.findVisible { it.isScrollable } ?: return@reveal null
                          val viewportBounds = bounds(viewport)
                          val track = slider() ?: return@reveal null
                          val minus = step(R.string.settings_drawer_search_transparency_decrease) ?: return@reveal null
                          val plus = step(R.string.settings_drawer_search_transparency_increase) ?: return@reveal null
                          listOf(track, minus, plus).takeIf { nodes -> nodes.all { node ->
                              val area = bounds(node)
                              area.width() >= minimum && area.height() >= minimum &&
                                  area.top >= viewportBounds.top && area.bottom <= viewportBounds.bottom
                          } }?.let { track }
                      }) { "Could not reveal full transparency targets: ${automation.visibleFixtureTree()}" }
                      val minus = requireNotNull(step(R.string.settings_drawer_search_transparency_decrease))
                      val plus = requireNotNull(step(R.string.settings_drawer_search_transparency_increase))
                      for (node in listOf(track, minus, plus)) {
                          val area = bounds(node)
                          assertTrue(area.width() >= minimum && area.height() >= minimum)
                      }
                      if (direction == LayoutDirection.Ltr) assertTrue(bounds(minus).right <= bounds(plus).left)
                      else assertTrue(bounds(plus).right <= bounds(minus).left)
                      assertTrue(track.performAction(
                          AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                          Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 60f) },
                      ))
                      assertTrue(until { SurfaceStylePreferences(isolated).homeSearchAppearance.transparency == 60 })
                      assertTrue(until {
                          var applied = false
                          scenario.onActivity { activity ->
                              val preview = activity.window.decorView.findViewWithTag<android.widget.LinearLayout>("home-search-style-preview")
                              val icon = preview?.findViewById<ImageView>(R.id.home_search_icon)
                              applied = icon?.background != null
                          }
                          applied
                      })
                      val preferences = SurfaceStylePreferences(isolated)
                      val drawerOptions = DrawerPreferences(isolated).barOptions
                      fun option(icon: HomeSearchIcon): AccessibilityNodeInfo? =
                          root()?.findVisible { it.contentDescription?.toString() == isolated.getString(icon.title) }
                              ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isCheckable } }
                      fun fullOption(icon: HomeSearchIcon): AccessibilityNodeInfo? = option(icon)?.takeIf {
                          val area = bounds(it)
                          area.width() >= minimum && area.height() >= minimum
                      }
                      fun iconPixels(): Bitmap {
                          var bitmap: Bitmap? = null
                          scenario.onActivity { activity ->
                              val image = requireNotNull(activity.window.decorView.findViewWithTag<View>("home-search-style-preview")
                                  .findViewById<android.widget.ImageView>(R.id.home_search_icon))
                              bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also { image.draw(Canvas(it)) }
                          }
                          return requireNotNull(bitmap)
                      }
                      val beforeIcon = iconPixels()
                      val defaultOption = requireNotNull(reveal(automation, maxAttempts = 32) { fullOption(HomeSearchIcon.DEFAULT) }) {
                          "Default icon is missing: ${automation.visibleFixtureTree()}"
                      }
                      assertTrue("The default icon must initially be selected", defaultOption.isChecked)
                      for ((index, choice) in (HomeSearchIcon.entries.drop(1) + HomeSearchIcon.DEFAULT).withIndex()) {
                          val node = requireNotNull(reveal(automation, maxAttempts = 32) { fullOption(choice) }) {
                              "Icon $choice is missing: ${automation.visibleFixtureTree()}"
                          }
                          val area = bounds(node)
                          assertTrue(area.width() >= minimum && area.height() >= minimum)
                          assertTrue("An unselected icon must be actionable", !node.isChecked && node.isClickable)
                          assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                          assertTrue(until { preferences.homeSearchOptions.icon == choice && option(choice)?.isChecked == true })
                          if (index == 0) {
                              val selectedIcon = iconPixels()
                              try { assertFalse("Selecting an icon must update the preview", beforeIcon.sameAs(selectedIcon)) }
                              finally { selectedIcon.recycle() }
                          }
                      }
                      fun monochrome() = root()?.findVisible {
                          it.text?.toString() == isolated.getString(R.string.drawer_bar_monochrome) ||
                              it.contentDescription?.toString() == isolated.getString(R.string.drawer_bar_monochrome)
                      }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isCheckable && it.isClickable } }
                      val mono = requireNotNull(reveal(automation, maxAttempts = 32) { monochrome() })
                      assertTrue(mono.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                      assertTrue(until { preferences.homeSearchOptions.monochrome && monochrome()?.isChecked == true })
                      assertTrue(until {
                          var tinted = false
                          scenario.onActivity { activity ->
                              val preview = activity.window.decorView.findViewWithTag<View>("home-search-style-preview")
                              val image = preview?.findViewById<android.widget.ImageView>(R.id.home_assistant)
                              tinted = image?.imageTintList != null
                          }
                          tinted
                      })
                      assertEquals(drawerOptions, DrawerPreferences(isolated).barOptions)
                      scenario.onActivity { preferences.homeSearchOptions = HomeSearchOptions.Default }
                      requireNotNull(reveal(automation, forward = false, maxAttempts = 32) {
                          fullOption(HomeSearchIcon.DEFAULT)
                      })
                      assertTrue(until {
                          var restored = false
                          scenario.onActivity { activity ->
                              val preview = activity.window.decorView.findViewWithTag<View>("home-search-style-preview")
                              val assistant = preview?.findViewById<ImageView>(R.id.home_assistant)
                              restored = assistant != null && assistant.imageTintList == null &&
                                  preferences.homeSearchOptions == HomeSearchOptions.Default
                          }
                          restored && option(HomeSearchIcon.DEFAULT)?.isChecked == true
                      })
                      val restoredIcon = iconPixels()
                      try {
                          assertTrue("Restoring the default icon must restore the preview", beforeIcon.sameAs(restoredIcon))
                      } finally {
                          beforeIcon.recycle()
                          restoredIcon.recycle()
                      }
                  }
                  target.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
              }
          } finally {
              target.deleteSharedPreferences(file)
          }
      }

    @Test
    fun homeSearchPlacementAndAppearanceFitNarrowLargeTextInBothDirections() = InstrumentationRegistry.getInstrumentation().uiAutomation.withFocusedSettingsWindow {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        for (language in listOf("en", "ru")) {
            for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                val placement = mutableStateOf(HomeSearchBarPlacement.BELOW_DOCK)
                val destination = AtomicReference<SettingsPage?>(null)
                ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                    lateinit var localized: Context
                    scenario.onActivity { activity ->
                        localized = activity.createConfigurationContext(Configuration(activity.resources.configuration).apply {
                            setLocale(Locale.forLanguageTag(language))
                            fontScale = 2f
                            setLayoutDirection(if (direction == LayoutDirection.Rtl) Locale.forLanguageTag("ar") else Locale.ENGLISH)
                        })
                    }
                    composeGridFixture(
                        scenario, grid = mutableStateOf(null), height = mutableStateOf(600.dp),
                        width = 260.dp, fontScale = 2f, direction = direction,
                        dark = direction == LayoutDirection.Rtl,
                        searchTarget = R.string.settings_search_bar,
                        screenContext = localized, homeSearchPlacement = placement,
                        onNavigate = { page, _ -> destination.set(page) },
                    ) { GridResizeResult.APPLIED }
                    hideFixtureIme(scenario)
                    fun root() = automation.freshGridRoot()
                    fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
                    fun choice() = root()?.findVisible {
                        it.isClickable && it.contentDescription?.toString() == localized.getString(R.string.settings_search_bar)
                    }
                    fun gear() = root()?.findVisible {
                        it.isClickable && it.contentDescription?.toString() == localized.getString(R.string.settings_home_search_appearance)
                    }
                    val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                    requireNotNull(reveal(automation, maxAttempts = 32) {
                        val viewport = root()?.findVisible { it.isScrollable } ?: return@reveal null
                        val selected = choice() ?: return@reveal null
                        val settings = gear() ?: return@reveal null
                        val area = bounds(viewport)
                        settings.takeIf { area.contains(bounds(selected)) && area.contains(bounds(settings)) }
                    }) { "Placement and appearance must fit together ($language, $direction): ${automation.visibleFixtureTree()}" }
                    val selected = requireNotNull(choice())
                    val settingsWindowId = selected.windowId
                    val settings = requireNotNull(gear())
                    val selectionBounds = bounds(selected)
                    val gearBounds = bounds(settings)
                    assertTrue(selectionBounds.width() >= minimum && selectionBounds.height() >= minimum)
                    assertTrue(gearBounds.width() >= minimum && gearBounds.height() >= minimum)
                    if (direction == LayoutDirection.Ltr) assertTrue(selectionBounds.right <= gearBounds.left)
                    else assertTrue(gearBounds.right <= selectionBounds.left)
                    assertEquals(localized.getString(R.string.settings_search_bar_below),
                        AccessibilityNodeInfoCompat.wrap(selected).stateDescription?.toString())
                    if (language == "ru") assertTrue("Long Russian choice must wrap without clipping", selectionBounds.height() > minimum)
                    assertTrue(requireNotNull(choice()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    fun option(label: String) = root()?.findVisible {
                        it.windowId != settingsWindowId &&
                            (it.contentDescription?.toString() == label || it.text?.toString() == label)
                    }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable } }
                    fun choose(label: String) {
                        fun readyOption() = option(label)?.takeIf {
                            val optionBounds = bounds(it)
                            optionBounds.width() >= minimum && optionBounds.height() >= minimum
                        }
                        val visible = until { readyOption() != null }
                        if (!visible) requireNotNull(reveal(automation, maxAttempts = 16) { readyOption() }) {
                            "Option $label is missing or clipped ($language, $direction): ${automation.visibleFixtureTree()}"
                        }
                        if (language == "ru" && label == localized.getString(R.string.settings_search_bar_above)) {
                            assertTrue("Localized large-font option must not be clipped ($language, $direction)", until {
                                readyOption()?.let { bounds(it).height() > minimum } == true
                            })
                        }
                        assertTrue("Option $label must be actionable ($language, $direction)", until {
                            option(label)?.let { it.refresh() && it.isEnabled && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true
                        })
                    }
                    val above = localized.getString(R.string.settings_search_bar_above)
                    choose(above)
                    assertTrue("Placement value did not update to ABOVE_DOCK ($language, $direction): ${automation.visibleFixtureTree()}",
                        until { placement.value == HomeSearchBarPlacement.ABOVE_DOCK })
                    awaitSettingsWindow(scenario, automation, settingsWindowId)
                    val aboveChoice = reveal(automation, maxAttempts = 32) { choice() }
                        ?: reveal(automation, forward = false, maxAttempts = 32) { choice() }
                    assertTrue("Placement state did not update to above ($language, $direction): value=${placement.value}, choice=${aboveChoice?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription }}\n${automation.visibleFixtureTree()}",
                        aboveChoice?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == above)
                    assertTrue(requireNotNull(choice()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val off = localized.getString(R.string.settings_search_bar_off)
                    choose(off)
                    assertTrue("Placement value did not update to OFF ($language, $direction): ${automation.visibleFixtureTree()}",
                        until { placement.value == HomeSearchBarPlacement.OFF })
                    awaitSettingsWindow(scenario, automation, settingsWindowId)
                    val offChoice = reveal(automation, maxAttempts = 32) { choice() }
                        ?: reveal(automation, forward = false, maxAttempts = 32) { choice() }
                    assertTrue("Placement state did not update to off ($language, $direction): value=${placement.value}, choice=${offChoice?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription }}\n${automation.visibleFixtureTree()}",
                        offChoice?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == off)
                    requireNotNull(
                        reveal(automation, maxAttempts = 32) { gear() }
                            ?: reveal(automation, forward = false, maxAttempts = 32) { gear() },
                    )
                    var wasInTouchMode = false
                    scenario.onActivity { wasInTouchMode = it.window.decorView.isInTouchMode }
                    try {
                        instrumentation.setInTouchMode(false)
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                        assertTrue("Settings window must have focus outside touch mode", until {
                            var focusedOutsideTouchMode = false
                            scenario.onActivity { activity ->
                                val decor = activity.window.decorView
                                focusedOutsideTouchMode = decor.hasWindowFocus() && !decor.isInTouchMode
                            }
                            focusedOutsideTouchMode
                        })
                        assertTrue("Appearance must accept keyboard focus", until {
                            val node = gear() ?: return@until false
                            node.isFocusable && (node.isFocused || node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                        })
                        val retainedFocus = until { gear()?.isFocused == true }
                        assertTrue(
                            if (retainedFocus) "" else "Appearance must retain keyboard focus ($language, $direction): ${automation.visibleFixtureTree()}",
                            retainedFocus,
                        )
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
                        assertTrue("Enter must open the appearance editor", until {
                            destination.get() == SettingsPage.STYLE_HOME_SEARCH
                        })
                        destination.set(null)
                    } finally {
                        instrumentation.setInTouchMode(wasInTouchMode)
                    }
                    val appearance = requireNotNull(
                        reveal(automation, maxAttempts = 32) { gear() }
                            ?: reveal(automation, forward = false, maxAttempts = 32) { gear() },
                    )
                    assertTrue(appearance.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(SettingsPage.STYLE_HOME_SEARCH, destination.get())
                }
            }
        }
    }

    @Test
    fun dockRowOpensItsOwnPageAndBackReturnsToHomeAfterRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen"))
            .setClass(context, SettingsActivity::class.java)
        val dockTitle = context.getString(R.string.settings_section_dock)
        val homeTitle = context.getString(R.string.settings_home_screen)
        val dockBack = context.getString(R.string.settings_dock_back_to_home)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            fun root() = automation.freshGridRoot()
            fun backToHome() = root()?.findVisible { it.contentDescription?.toString() == dockBack }
            val row = requireNotNull(reveal(automation, maxAttempts = 24) {
                root()?.findVisible { it.text?.toString() == dockTitle }
            })
            val action = requireNotNull(generateSequence(row) { it.parent }.firstOrNull { it.isClickable })
            assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { backToHome() != null })
            scenario.recreate()
            assertTrue("Recreation must retain the Dock page", until { backToHome() != null })
            assertTrue(requireNotNull(backToHome()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                root()?.findVisible { it.text?.toString() == homeTitle } != null &&
                    root()?.findVisible { it.contentDescription?.toString() == context.getString(R.string.settings_back_to_root) } != null
            })
        }
    }

    @Test
    fun everyDockSearchResultOpensAndHighlightsItsOwnControl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val targets = listOf(
            R.string.settings_show_dock, R.string.settings_show_dock_labels,
            R.string.settings_dock_padding,
            R.string.settings_dock_icon_size, R.string.settings_dock_capacity, R.string.settings_dock_pages,
            R.string.settings_dock_background, R.string.settings_dock_background_color,
            R.string.settings_dock_background_navigation, R.string.settings_dock_background_padding,
            R.string.settings_dock_corner_top_left, R.string.settings_dock_corner_top_right,
            R.string.settings_dock_corner_bottom_left, R.string.settings_dock_corner_bottom_right,
        )
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            fun root() = automation.freshGridRoot()
            for (target in targets) {
                val title = context.getString(target)
                assertTrue(until { root()?.findVisible { it.isEditable } != null })
                assertTrue(requireNotNull(root()?.findVisible { it.isEditable }).setQuery(title))
                // Home and Dock both have a result titled "Padding"; identify the Dock card by its summary.
                val resultText = if (target == R.string.settings_dock_background_padding)
                    context.getString(R.string.settings_dock_background_padding_detail) else title
                val result = requireNotNull(reveal(automation, maxAttempts = 32) {
                    root()?.findVisible { !it.isEditable && it.text?.lineSequence()?.any { line -> line == resultText } == true }
                })
                val card = requireNotNull(generateSequence(result) { it.parent }.firstOrNull { it.isClickable })
                assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Search must open Dock for $title", until {
                    root()?.findVisible { it.contentDescription?.toString() == context.getString(R.string.settings_dock_back_to_home) } != null
                })
                assertTrue("Search must reveal $title", until {
                    root()?.findVisible { it.contentDescription?.toString() == title || it.text?.toString() == title } != null &&
                        root()?.findVisible { it.text?.toString() == context.getString(R.string.settings_search_match) } != null
                })
                if (target == R.string.settings_dock_pages) {
                    scenario.recreate()
                    assertTrue("The Dock search target must survive recreation", until {
                        root()?.findVisible { it.contentDescription?.toString() == title } != null &&
                            root()?.findVisible { it.text?.toString() == context.getString(R.string.settings_search_match) } != null
                    })
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until {
                    root()?.findVisible { it.contentDescription?.toString() == context.getString(R.string.settings_back_to_root) } != null
                })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            }
        }
    }

    @Test
    fun dockBackgroundSearchFindsDescriptiveTerms() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val searches = listOf(
            R.string.settings_dock_background_padding_detail to R.string.settings_dock_background_padding,
            R.string.settings_dock_background_navigation_detail to R.string.settings_dock_background_navigation,
            R.string.settings_dock_corner_detail to R.string.settings_dock_corner_top_left,
        )
        ActivityScenario.launch(SettingsActivity::class.java).use {
            fun root() = automation.freshGridRoot()
            for ((summary, title) in searches) {
                val query = context.getString(summary).substringBefore(':')
                assertTrue(until { root()?.findVisible { it.isEditable }?.setQuery(query) == true })
                requireNotNull(reveal(automation, maxAttempts = 32) {
                    root()?.findVisibleClickableLabel(context.getString(title))
                })
            }
        }
    }

    @Test
    fun dockCornerControlsWorkAtLargeFontInLtrAndRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            val background = mutableStateOf(DockBackgroundStyle(enabled = true))
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeGridFixture(
                    scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(520.dp),
                    width = 260.dp, fontScale = 2f, page = SettingsPage.DOCK, direction = direction,
                    dockBackground = background, searchTarget = R.string.settings_dock_corner_top_right,
                ) { GridResizeResult.APPLIED }
                val description = context.getString(R.string.settings_dock_corner_top_right)
                fun slider() = automation.freshGridRoot()?.findVisible {
                    it.contentDescription?.toString() == description && it.rangeInfo != null
                }
                assertTrue("Search must fully reveal the corner slider", until {
                    val control = slider() ?: return@until false
                    val scroll = automation.freshGridRoot()?.findVisible { it.isScrollable } ?: return@until false
                    val controlBounds = Rect().also(control::getBoundsInScreen)
                    val scrollBounds = Rect().also(scroll::getBoundsInScreen)
                    controlBounds.top >= scrollBounds.top && controlBounds.bottom <= scrollBounds.bottom
                })
                val initial = requireNotNull(slider())
                val viewport = requireNotNull(automation.freshGridRoot()?.findVisible { it.isScrollable })
                val bounds = Rect().also(initial::getBoundsInScreen)
                val viewportBounds = Rect().also(viewport::getBoundsInScreen)
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                assertTrue(bounds.top >= viewportBounds.top && bounds.bottom <= viewportBounds.bottom)
                assertEquals(0f, initial.rangeInfo.current, .001f)
                assertTrue(initial.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id })
                assertTrue(requireNotNull(slider()).performAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                    Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 63f) },
                ))
                assertTrue(until { background.value.topRight.percent == 63 && slider()?.rangeInfo?.current == 63f })
                assertEquals(IconCorner(percent = 0), background.value.topLeft)
            }
        }
    }

    @Test
    fun dockBackgroundControlsPersistIndependentlyAndCustomColorDraftCanBeCancelled() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val prefix = DockPreferences.BACKGROUND_KEY_PREFIX
        val saved = raw.all.filterKeys { it.startsWith(prefix) }
        val unrelatedKeys = listOf("dock_visible", "dock_show_labels", DockPreferences.ICON_SCALE_PERCENT, DockPreferences.FOLLOWS_HOME_ICON_SCALE)
        val preferences = DockPreferences(raw)
        val iconPadding = preferences.padding
        preferences.initializeIconScaleLink()
        val unrelated = raw.all.filterKeys { it in unrelatedKeys }
        val homeStyle = SurfaceStylePreferences(context).get(StyleSurface.HOME)
        val savedHomeStyle = raw.all.filterKeys { it.startsWith("style_home_") }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen/dock"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        try {
            preferences.backgroundStyle = DockBackgroundStyle()
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun root() = automation.freshGridRoot()
                fun node(label: String) = root()?.findVisible {
                    it.contentDescription?.toString() == label || it.text?.toString() == label
                }
                fun action(label: String, forward: Boolean = true): AccessibilityNodeInfo {
                    val found = requireNotNull(reveal(automation, forward, 32) { node(label) }) { "Could not reveal $label (forward=$forward)" }
                    return requireNotNull(generateSequence(found) { it.parent }.firstOrNull { it.isClickable || it.isCheckable })
                }
                fun click(label: String, forward: Boolean = true) {
                    assertTrue("Could not click $label", action(label, forward).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                fun label(id: Int) = context.getString(id)
                fun controlState(title: String): String? =
                    node(title)?.let { found ->
                        generateSequence(found) { it.parent }.firstOrNull { it.isClickable }
                    }?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() }
                fun setOptionsExpanded(expanded: Boolean, forward: Boolean = true) {
                    val title = label(R.string.settings_dock_background_options)
                    click(title, forward)
                    val expected = label(if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed)
                    assertTrue("Dock background options must report $expected", until { controlState(title) == expected })
                }
                fun setCorner(id: Int, percent: Float) {
                    val slider = requireNotNull(reveal(automation, true, 32) {
                        root()?.findVisible { it.contentDescription?.toString() == label(id) && it.rangeInfo != null }
                    }) { "Could not reveal ${label(id)}" }
                    assertTrue(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, percent)
                    }))
                }
                fun selectType(corner: Int, choice: Int) {
                    val typeLabel = context.getString(R.string.settings_dock_corner_type, label(corner))
                    click(typeLabel)
                    fun option() = root()?.findVisible {
                        it.isClickable && it.contentDescription == null &&
                            it.text?.lineSequence()?.any { line -> line == label(choice) } == true
                    }
                    assertTrue(until { option() != null })
                    val popupOption = requireNotNull(reveal(automation, maxAttempts = 32) { option() })
                    assertTrue(popupOption.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue("The corner type menu must close and show the chosen value", until {
                        root()?.findVisible {
                            it.contentDescription?.toString() == label(R.string.settings_dock_back_to_home)
                        } != null && controlState(typeLabel) == label(choice)
                    })
                }
                assertTrue(until { node(label(R.string.settings_dock_background_options)) != null })
                assertTrue("Options start collapsed", node(label(R.string.settings_dock_background_navigation)) == null)
                assertTrue("The dock background toggle must expose its checked state", until {
                    root()?.findVisible {
                        it.contentDescription?.toString() == label(R.string.settings_dock_background) && it.isCheckable
                    } != null
                })
                val backgroundSwitch = requireNotNull(root()?.findVisible {
                    it.contentDescription?.toString() == label(R.string.settings_dock_background) && it.isCheckable
                })
                val switchBounds = Rect().also(backgroundSwitch::getBoundsInScreen)
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                assertTrue("Dock background switch must have a 48dp target", switchBounds.width() >= minimum && switchBounds.height() >= minimum)
                assertFalse(backgroundSwitch.isChecked)
                assertTrue(backgroundSwitch.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { preferences.backgroundStyle.enabled })
                assertTrue(until {
                    root()?.findVisible {
                        it.contentDescription?.toString() == label(R.string.settings_dock_background) && it.isCheckable
                    }?.isChecked == true
                })
                setOptionsExpanded(true)
                click(label(R.string.settings_dock_background_navigation))
                assertTrue(until { preferences.backgroundStyle.drawBehindNavigationBar })
                fun backgroundPadding() = root()?.findVisible { candidate ->
                    val matchesLabel = listOf(candidate.text, candidate.contentDescription).any { value ->
                        value?.toString()?.lineSequence()?.any { it == label(R.string.settings_dock_background_padding) } == true
                    }
                    matchesLabel && generateSequence(candidate) { it.parent }.any { it.isCheckable }
                }?.let { candidate ->
                    generateSequence(candidate) { it.parent }.firstOrNull { it.isCheckable }
                }
                val paddingCheckbox = requireNotNull(reveal(automation, true, 32) { backgroundPadding() })
                assertFalse(paddingCheckbox.isChecked)
                assertTrue(paddingCheckbox.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { backgroundPadding()?.isChecked == true && preferences.backgroundStyle.padding })
                assertEquals(iconPadding, preferences.padding)
                setCorner(R.string.settings_dock_corner_top_left, 37f)
                click(context.getString(R.string.settings_dock_corner_increase, label(R.string.icon_corner_top_left)))
                assertTrue(until { preferences.backgroundStyle.topLeft.percent == 38 })
                click(context.getString(R.string.settings_dock_corner_decrease, label(R.string.icon_corner_top_left)))
                assertTrue(until { preferences.backgroundStyle.topLeft.percent == 37 })
                selectType(R.string.icon_corner_top_left, R.string.icon_shape_crop)
                setCorner(R.string.settings_dock_corner_top_right, 68f)
                selectType(R.string.icon_corner_top_right, R.string.icon_shape_squircle)
                assertTrue(until {
                    val style = preferences.backgroundStyle
                    style.enabled && style.drawBehindNavigationBar && style.padding &&
                        style.topLeft == IconCorner(IconCornerType.CROP, 37) &&
                        style.topRight == IconCorner(IconCornerType.SQUIRCLE, 68)
                })
                assertEquals(IconCorner(percent = 0), preferences.backgroundStyle.bottomLeft)
                assertEquals(IconCorner(percent = 0), preferences.backgroundStyle.bottomRight)
                setCorner(R.string.settings_dock_corner_bottom_left, 22f)
                selectType(R.string.icon_corner_bottom_left, R.string.icon_shape_crop)
                setCorner(R.string.settings_dock_corner_bottom_right, 91f)
                selectType(R.string.icon_corner_bottom_right, R.string.icon_shape_squircle)
                assertTrue(until {
                    preferences.backgroundStyle.bottomLeft == IconCorner(IconCornerType.CROP, 22) &&
                        preferences.backgroundStyle.bottomRight == IconCorner(IconCornerType.SQUIRCLE, 91)
                })
                assertEquals(IconCorner(IconCornerType.CROP, 37), preferences.backgroundStyle.topLeft)
                assertEquals(IconCorner(IconCornerType.SQUIRCLE, 68), preferences.backgroundStyle.topRight)
                click(label(R.string.settings_dock_background_color), forward = false)
                assertTrue("Color options must expand before scrolling to the picker", until {
                    controlState(label(R.string.settings_dock_background_color)) == label(R.string.settings_group_expanded)
                })
                click(label(R.string.settings_style_custom_color))
                assertTrue(until { root()?.findVisible { it.isEditable } != null })
                assertTrue(requireNotNull(root()?.findVisible { it.isEditable }).setQuery("123456"))
                click(label(android.R.string.cancel))
                assertEquals(null, preferences.backgroundStyle.color)
                assertTrue("Cancel must return to the color picker", until {
                    root()?.findVisible {
                        it.contentDescription?.toString() == label(R.string.settings_dock_back_to_home)
                    } != null && root()?.findVisible { it.isEditable } == null &&
                        node(label(R.string.settings_style_custom_color))?.let { found ->
                            generateSequence(found) { it.parent }.any { it.isClickable }
                        } == true
                })
                click(label(R.string.settings_style_custom_color))
                assertTrue(until { root()?.findVisible { it.isEditable } != null })
                assertTrue(requireNotNull(root()?.findVisible { it.isEditable }).setQuery("123456"))
                click(label(R.string.rename_save))
                assertTrue(until { preferences.backgroundStyle.color == 0xFF123456.toInt() })
                assertTrue("Saving must return to the color picker", until {
                    root()?.findVisible {
                        it.contentDescription?.toString() == label(R.string.settings_dock_back_to_home)
                    } != null && root()?.findVisible { it.isEditable } == null
                })
                val expected = preferences.backgroundStyle
                scenario.recreate()
                assertTrue(until { node(label(R.string.settings_dock_back_to_home)) != null })
                assertEquals(expected, DockPreferences(raw).backgroundStyle)
                setOptionsExpanded(false, forward = false)
                assertTrue(until { node(label(R.string.settings_dock_background_navigation)) == null })
                assertEquals(expected, DockPreferences(raw).backgroundStyle)
                setOptionsExpanded(true)
                click(label(R.string.settings_style_theme_default), forward = true)
                assertTrue(until { DockPreferences(raw).backgroundStyle.color == null })
                assertEquals(expected.copy(color = null), DockPreferences(raw).backgroundStyle)
                val restoredSwitch = requireNotNull(reveal(automation, false, 32) {
                    root()?.findVisible { it.contentDescription?.toString() == label(R.string.settings_dock_background) && it.isCheckable }
                })
                assertTrue(restoredSwitch.isChecked)
                assertTrue(restoredSwitch.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { !DockPreferences(raw).backgroundStyle.enabled })
                assertEquals(expected.copy(enabled = false, color = null), DockPreferences(raw).backgroundStyle)
                assertEquals(unrelated, raw.all.filterKeys { it in unrelatedKeys })
                assertEquals(homeStyle, SurfaceStylePreferences(context).get(StyleSurface.HOME))
            }
        } finally {
            val changedKeys = raw.all.keys.filter { it.startsWith(prefix) || it.startsWith("style_home_") }
            restoreSettingsValues(raw, (changedKeys + saved.keys + savedHomeStyle.keys + unrelatedKeys).distinct(), saved + savedHomeStyle + unrelated)
        }
    }

    @Test
    fun landscapeDockPreviewUsesRailPaddingAndKeepsSlotBounds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = DockEntry.App(DockPin(1, LauncherApp(AppKey("test.rail.first", "First", serial), "First pin", ColorDrawable(Color.RED))))
        val last = DockEntry.App(DockPin(2, LauncherApp(AppKey("test.rail.last", "Last", serial), "Last pin", ColorDrawable(Color.BLUE))))
        val layout = DockLayout(listOf(first.identity, last.identity), listOf(first, last), mapOf(0 to first.identity, 4 to last.identity))
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            for (railOnLeft in listOf(true, false)) {
                val padding = mutableStateOf(DockPadding())
                ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                    scenario.onActivity { activity ->
                        activity.setContent {
                            VesnaTheme(dark = false) {
                                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                                    DockSettingsPreview(
                                        layout, emptyMap(), true, 5, 1, 100, false, 100, LabelFont.INTER_MEDIUM,
                                        SurfaceStyle(), DockBackgroundStyle(), Color.MAGENTA,
                                        Modifier.width(320.dp).height(180.dp),
                                        padding = padding.value,
                                        landscapeRail = true,
                                        railOnLeft = railOnLeft,
                                    )
                                }
                            }
                        }
                    }
                    assertTrue(until { dockPreviewSnapshot(scenario)?.labels?.size == 2 })
                    val initial = requireNotNull(dockPreviewSnapshot(scenario))
                    assertTrue(initial.rail)
                    scenario.onActivity { padding.value = DockPadding(false, WorkspacePadding.LARGE, WorkspacePadding.LARGE) }
                    assertTrue(until {
                        val current = dockPreviewSnapshot(scenario)?.artworkOffsets?.firstOrNull()
                        current != null && kotlin.math.abs(current.first - initial.artworkOffsets.first().first) > .01f
                    })
                    val changed = requireNotNull(dockPreviewSnapshot(scenario))
                    val delta = changed.artworkOffsets.first().first - initial.artworkOffsets.first().first
                    assertTrue(if (railOnLeft) delta > 0f else delta < 0f)
                    assertEquals(initial.bounds, changed.bounds)
                    assertEquals(initial.centers, changed.centers)
                    assertEquals(initial.labels, changed.labels)
                }
            }
        }
    }

    @Test
    fun dockBackgroundPreviewUsesDrawableBehindIconsAndUpdatesEveryVisualOption() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val entry = DockEntry.App(DockPin(1, LauncherApp(AppKey("fixture.dock.background", "Main", serial), "Fixture", ColorDrawable(Color.GREEN))))
        val layout = DockLayout(listOf(entry.identity), listOf(entry), mapOf(2 to entry.identity))
        val background = mutableStateOf(DockBackgroundStyle())
        val defaultColor = mutableStateOf(Color.MAGENTA)
        data class Pixels(val width: Int, val height: Int, val values: IntArray) {
            fun at(x: Int, y: Int) = values[y * width + x]
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        DockSettingsPreview(
                            layout, emptyMap(), true, 4, 1, 100, false, 100, LabelFont.INTER_MEDIUM,
                            SurfaceStyle(), background.value, defaultColor.value,
                            Modifier.fillMaxWidth().height(180.dp),
                        )
                    }
                }
            }
            fun capture(): Pixels? {
                var result: Pixels? = null
                scenario.onActivity { activity ->
                    fun findDock(view: View): DockView? {
                        if (view is DockView) return view
                        if (view is ViewGroup) for (index in 0 until view.childCount) findDock(view.getChildAt(index))?.let { return it }
                        return null
                    }
                    val dock = findDock(activity.window.decorView) ?: return@onActivity
                    val frame = dock.parent as? FrameLayout ?: return@onActivity
                    val inset = frame.background as? InsetDrawable ?: return@onActivity
                    if (inset.drawable !is DockBackgroundDrawable || frame.width == 0 || frame.height == 0) return@onActivity
                    val bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
                    frame.draw(Canvas(bitmap))
                    val pixels = IntArray(frame.width * frame.height)
                    bitmap.getPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
                    bitmap.recycle()
                    result = Pixels(frame.width, frame.height, pixels)
                }
                return result
            }
            assertTrue(until { capture() != null })
            val initial = requireNotNull(capture())
            assertEquals(Color.TRANSPARENT, initial.at(0, initial.height / 2))
            assertTrue("Real icon must remain visible over the background layer", initial.values.any {
                Color.green(it) > 200 && Color.red(it) < 40 && Color.blue(it) < 40
            })
            scenario.onActivity { background.value = background.value.copy(enabled = true, color = Color.RED) }
            assertTrue(until { capture()?.let { it.at(0, it.height / 2) == Color.RED } == true })
            scenario.onActivity { background.value = background.value.copy(padding = true) }
            val inset = (10 * context.resources.displayMetrics.density).roundToInt() + 2
            assertTrue(until { capture()?.let { it.at(0, it.height / 2) == Color.TRANSPARENT && it.at(inset, it.height / 2) == Color.RED } == true })
            var pixels = requireNotNull(capture())
            assertEquals(Color.TRANSPARENT, pixels.at(pixels.width / 3, pixels.height - 2))
            scenario.onActivity { background.value = background.value.copy(drawBehindNavigationBar = true) }
            assertTrue(until { capture()?.let { it.at(it.width / 3, it.height - 2) == Color.RED } == true })
            scenario.onActivity { background.value = background.value.copy(topLeft = IconCorner(IconCornerType.CROP, 100)) }
            assertTrue(until { capture()?.let {
                it.at(inset, 1) == Color.TRANSPARENT && it.at(it.width - inset - 1, 1) == Color.RED
            } == true })
            val cropped = requireNotNull(capture())
            scenario.onActivity { background.value = background.value.copy(topLeft = IconCorner(IconCornerType.SQUIRCLE, 100)) }
            assertTrue("Changing the corner type must redraw the shared drawable", until {
                val changed = capture()
                changed != null && (0 until changed.height / 2).any { y ->
                    (inset until minOf(inset + changed.height / 2, changed.width / 2)).any { x ->
                        changed.at(x, y) != cropped.at(x, y)
                    }
                }
            })
            scenario.onActivity { background.value = background.value.copy(color = Color.BLUE) }
            assertTrue(until { capture()?.let { it.at(it.width / 3, it.height - 2) == Color.BLUE } == true })
            pixels = requireNotNull(capture())
            assertTrue("The background must not paint over the icon", pixels.values.any {
                Color.green(it) > 200 && Color.red(it) < 40 && Color.blue(it) < 40
            })
            scenario.onActivity { background.value = background.value.copy(color = null) }
            assertTrue(until { capture()?.let { it.at(it.width / 3, it.height - 2) == Color.MAGENTA } == true })
            scenario.onActivity { defaultColor.value = Color.CYAN }
            assertTrue(until { capture()?.let { it.at(it.width / 3, it.height - 2) == Color.CYAN } == true })
            scenario.onActivity { background.value = background.value.copy(enabled = false) }
            assertTrue(until { capture()?.let { it.at(it.width / 3, it.height - 2) == Color.TRANSPARENT } == true })
        }
    }

    @Test
    fun dockDeepLinkRestoresPreferencesAndRoomGeometryAfterRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("dock_visible", "dock_show_labels", "dock_icon_scale_percent", "dock_icon_follows_home_icon_scale")
        val saved = raw.all.filterKeys { it in keys }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen/dock"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        try {
            assertEquals(SettingsPage.DOCK, SettingsPage.fromIntent(intent))
            assertTrue(intent.resolveActivity(context.packageManager) != null)
            assertTrue(raw.edit().putBoolean("dock_visible", true).putBoolean("dock_show_labels", false)
                .putInt("dock_icon_scale_percent", 100).putBoolean("dock_icon_follows_home_icon_scale", false).commit())
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun root() = automation.freshGridRoot()
                fun described(id: Int) = root()?.findVisible { it.contentDescription?.toString() == context.getString(id) }
                val size = requireNotNull(reveal(automation, maxAttempts = 24) {
                    described(R.string.settings_dock_icon_size)?.takeIf { it.rangeInfo != null }
                })
                assertTrue(size.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                    putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 120f)
                }))
                val labels = requireNotNull(reveal(automation, maxAttempts = 24) { described(R.string.settings_show_dock_labels) })
                assertTrue(labels.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { DockPreferences(raw).iconScalePercent == 120 && DockPreferences(raw).showLabels })
                val capacity = requireNotNull(reveal(automation, maxAttempts = 24) {
                    described(R.string.settings_dock_capacity)?.takeIf { it.rangeInfo != null }
                }).rangeInfo.current
                val pages = requireNotNull(reveal(automation, maxAttempts = 24) {
                    described(R.string.settings_dock_pages)?.takeIf { it.rangeInfo != null }
                }).rangeInfo.current
                scenario.recreate()
                assertTrue(until { described(R.string.settings_dock_back_to_home) != null })
                val restoredPages = requireNotNull(reveal(automation, maxAttempts = 24) {
                    described(R.string.settings_dock_pages)?.takeIf { it.rangeInfo != null }
                })
                assertEquals(pages, restoredPages.rangeInfo.current, .001f)
                val restoredCapacity = requireNotNull(reveal(automation, forward = false, maxAttempts = 24) {
                    described(R.string.settings_dock_capacity)?.takeIf { it.rangeInfo != null }
                })
                assertEquals(capacity, restoredCapacity.rangeInfo.current, .001f)
                val restoredLabels = requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { described(R.string.settings_show_dock_labels) })
                assertTrue(restoredLabels.isChecked)
                val restoredSize = requireNotNull(reveal(automation, forward = false, maxAttempts = 24) {
                    described(R.string.settings_dock_icon_size)?.takeIf { it.rangeInfo != null }
                })
                assertEquals(120f, restoredSize.rangeInfo.current, .001f)
            }
        } finally {
            restoreSettingsValues(raw, keys, saved)
        }
    }

    @Test
    fun dockPaddingDialogCancelsAndPersistsIndependently() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val prefix = "dock_padding_"
        val saved = raw.all.filterKeys { it.startsWith(prefix) }
        val homePadding = WorkspacePreferences(raw).homePadding
        val preferences = DockPreferences(raw)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen/dock"))
            .setClass(context, SettingsActivity::class.java)
        try {
            preferences.padding = DockPadding()
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun root() = automation.freshGridRoot()
                fun label(id: Int) = context.getString(id)
                fun row() = root()?.findVisible {
                    it.contentDescription?.toString() == label(R.string.settings_dock_padding)
                }
                fun slider(id: Int) = root()?.findVisible {
                    it.contentDescription?.toString() == label(id) && it.rangeInfo != null
                }
                fun auto() = root()?.findVisible {
                    it.contentDescription?.toString() == label(R.string.settings_dock_padding_auto) && it.isCheckable
                } ?: automation.settingsChoice(label(R.string.settings_dock_padding_auto))
                fun button(id: Int) = root()?.findVisible {
                    it.text?.toString() == label(id) || it.contentDescription?.toString() == label(id)
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                fun open() {
                    val control = requireNotNull(reveal(automation, maxAttempts = 24) { row() })
                    val action = requireNotNull(generateSequence(control) { it.parent }.firstOrNull { it.isClickable })
                    assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { slider(R.string.settings_padding_horizontal) != null && slider(R.string.settings_padding_vertical) != null && auto() != null })
                }
                fun setLarge() {
                    val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
                    for (id in listOf(R.string.settings_padding_horizontal, R.string.settings_padding_vertical)) {
                        assertTrue(requireNotNull(slider(id)).performAction(action, Bundle().apply {
                            putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 3f)
                        }))
                        assertTrue(until { slider(id)?.rangeInfo?.current == 3f })
                    }
                }
                fun disableAuto() {
                    assertTrue(requireNotNull(auto()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { auto()?.isChecked == false && slider(R.string.settings_padding_horizontal)?.isEnabled == true })
                }
                fun press(id: Int) {
                    assertTrue(until { button(id) != null })
                    assertTrue(requireNotNull(button(id)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { slider(R.string.settings_padding_horizontal) == null })
                }

                open()
                assertTrue(requireNotNull(auto()).isChecked)
                assertFalse(requireNotNull(slider(R.string.settings_padding_horizontal)).isEnabled)
                assertTrue(requireNotNull(slider(R.string.settings_padding_vertical)).isEnabled)
                disableAuto()
                val supportedValues = listOf(0f, 1f, 2f, 3f)
                val progressAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
                for (id in listOf(R.string.settings_padding_horizontal, R.string.settings_padding_vertical)) {
                    for ((lower, upper) in supportedValues.zipWithNext()) {
                        val target = (lower + upper) / 2f
                        assertTrue(requireNotNull(slider(id)).performAction(progressAction, Bundle().apply {
                            putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, target)
                        }))
                        assertTrue(until { slider(id)?.rangeInfo?.current in supportedValues })
                    }
                }
                setLarge()
                assertTrue(requireNotNull(auto()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { auto()?.isChecked == true && slider(R.string.settings_padding_horizontal)?.isEnabled == false })
                disableAuto()
                assertEquals(3f, requireNotNull(slider(R.string.settings_padding_horizontal)).rangeInfo.current, .001f)
                press(R.string.settings_workspace_grid_cancel)
                assertEquals(DockPadding(), preferences.padding)
                assertEquals(homePadding, WorkspacePreferences(raw).homePadding)

                open()
                disableAuto()
                setLarge()
                press(R.string.drawer_groups_ok)
                assertTrue(until { preferences.padding == DockPadding(false, WorkspacePadding.LARGE, WorkspacePadding.LARGE) })
                assertEquals(homePadding, WorkspacePreferences(raw).homePadding)

                scenario.recreate()
                open()
                assertFalse(requireNotNull(auto()).isChecked)
                assertEquals(3f, requireNotNull(slider(R.string.settings_padding_horizontal)).rangeInfo.current, .001f)
                assertEquals(3f, requireNotNull(slider(R.string.settings_padding_vertical)).rangeInfo.current, .001f)
                press(R.string.settings_workspace_grid_cancel)
            }
        } finally {
            val keys = (raw.all.keys.filter { it.startsWith(prefix) } + saved.keys).distinct()
            restoreSettingsValues(raw, keys, saved)
        }
    }

    @Test
    fun dockIconsDialogCancelAndApplyRetainHiddenPins() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = DockEntry.App(DockPin(1, LauncherApp(AppKey("test.dock.first", "First", serial), "First pin", ColorDrawable(android.graphics.Color.RED))))
        val last = DockEntry.App(DockPin(2, LauncherApp(AppKey("test.dock.last", "Last", serial), "Last pin", ColorDrawable(android.graphics.Color.BLUE))))
        val layout = mutableStateOf<DockLayout?>(DockLayout(
            listOf(first.identity, last.identity), listOf(first, last),
            mapOf(0 to first.identity, 4 to last.identity),
        ))
        val capacity = mutableStateOf<Int?>(5)
        val pages = mutableStateOf<Int?>(2)
        val title = context.getString(R.string.settings_dock_capacity)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(600.dp),
                width = 320.dp, page = SettingsPage.DOCK, dockLayout = layout,
                dockCapacity = capacity, dockPages = pages,
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            fun click(label: String) {
                val node = requireNotNull(reveal(automation, maxAttempts = 24) {
                    root()?.findVisible { it.contentDescription?.toString() == label || it.text?.toString() == label }
                }) { "Could not reveal $label" }
                val action = requireNotNull(generateSequence(node) { it.parent }.firstOrNull { it.isClickable })
                assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            }
            val decreaseLabel = context.getString(R.string.settings_dock_count_decrease, title)
            fun decreaseButton() = root()?.findVisible {
                (it.contentDescription?.toString() == decreaseLabel || it.text?.toString() == decreaseLabel) && it.isClickable
            }
            fun open() {
                val row = requireNotNull(reveal(automation, maxAttempts = 24) {
                    root()?.findVisible { it.contentDescription?.toString() == title && it.rangeInfo != null }
                })
                val action = requireNotNull(generateSequence(row) { it.parent }.firstOrNull { it.isClickable })
                assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { decreaseButton() != null })
            }
            fun decrease() = click(decreaseLabel)
            fun increase() = click(context.getString(R.string.settings_dock_count_increase, title))
            fun labels() = dockPreviewSnapshot(scenario)?.labels?.map { it.first }
            val both = listOf("First pin", "Last pin")
            assertTrue(until { labels() == both })

            open()
            decrease()
            click(context.getString(R.string.settings_workspace_grid_cancel))
            assertTrue(until { decreaseButton() == null && capacity.value == 5 && labels() == both })

            open()
            decrease()
            click(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { decreaseButton() == null && capacity.value == 4 && labels() == listOf("First pin") })

            open()
            increase()
            click(context.getString(R.string.drawer_groups_ok))
            assertTrue(until { decreaseButton() == null && capacity.value == 5 && labels() == both })
        }
    }

    @Test
    fun dockPaddingChangesSharedPreviewInBothDirections() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = DockEntry.App(DockPin(1, LauncherApp(AppKey("test.dock.first", "First", serial), "First pin", ColorDrawable(Color.RED))))
        val last = DockEntry.App(DockPin(2, LauncherApp(AppKey("test.dock.last", "Last", serial), "Last pin", ColorDrawable(Color.BLUE))))
        val layout = mutableStateOf<DockLayout?>(DockLayout(
            listOf(first.identity, last.identity), listOf(first, last),
            mapOf(0 to first.identity, 4 to last.identity),
        ))
        val firstDeltas = mutableListOf<Float>()
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            val padding = mutableStateOf(DockPadding())
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeGridFixture(
                    scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(600.dp),
                    width = 320.dp, page = SettingsPage.DOCK, direction = direction,
                    dockLayout = layout, dockCapacity = mutableStateOf<Int?>(5), dockPadding = padding,
                ) { GridResizeResult.APPLIED }
                assertTrue(until { dockPreviewSnapshot(scenario)?.labels?.size == 2 })
                val initial = requireNotNull(dockPreviewSnapshot(scenario))
                assertEquals(listOf("First pin", "Last pin"), initial.labels.map { it.first })
                assertEquals(5, initial.capacity)
                scenario.onActivity { padding.value = DockPadding(false, WorkspacePadding.LARGE, WorkspacePadding.LARGE) }
                assertTrue(until {
                    val current = dockPreviewSnapshot(scenario)?.artworkOffsets?.firstOrNull()
                    current != null && kotlin.math.abs(current.first - initial.artworkOffsets.first().first) > .01f
                })
                val changed = requireNotNull(dockPreviewSnapshot(scenario))
                assertEquals(initial.bounds, changed.bounds)
                assertEquals(initial.centers, changed.centers)
                assertEquals(initial.capacity, changed.capacity)
                assertEquals(initial.labels, changed.labels)
                val delta = changed.artworkOffsets.first().first - initial.artworkOffsets.first().first
                assertTrue(delta != 0f)
                firstDeltas.add(delta)
                scenario.onActivity { padding.value = DockPadding() }
                assertTrue(until {
                    val restored = dockPreviewSnapshot(scenario)
                    restored != null && restored.artworkOffsets.size == 2 && initial.artworkOffsets.size == 2 &&
                        restored.artworkOffsets.zip(initial.artworkOffsets).all { (actual, expected) ->
                            kotlin.math.abs(actual.first - expected.first) < .01f &&
                                kotlin.math.abs(actual.second - expected.second) < .01f
                        } && restored.bounds == initial.bounds && restored.centers == initial.centers &&
                        restored.labels == initial.labels && restored.capacity == initial.capacity
                })
            }
        }
        assertTrue(firstDeltas[0] * firstDeltas[1] < 0f)
    }

    @Test
    fun dockPreviewTracksRealPinsScaleVisibilityAndStableGeometryWhilePinned() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = LauncherApp(AppKey("test.dock.first", "First", serial), "First pin", ColorDrawable(android.graphics.Color.RED))
        val last = LauncherApp(AppKey("test.dock.last", "Last", serial), "Last pin", ColorDrawable(android.graphics.Color.BLUE))
        val unpinned = LauncherApp(AppKey("test.dock.other", "Other", serial), "Unpinned app", ColorDrawable(android.graphics.Color.GREEN))
        val firstEntry = DockEntry.App(DockPin(1, first))
        val lastEntry = DockEntry.App(DockPin(2, last))
        val layout = mutableStateOf<DockLayout?>(
            DockLayout(listOf(firstEntry.identity, lastEntry.identity), listOf(firstEntry, lastEntry),
                mapOf(0 to firstEntry.identity, 4 to lastEntry.identity)),
        )
        val capacity = mutableStateOf<Int?>(5)
        val pages = mutableStateOf<Int?>(2)
        val scale = mutableStateOf(100)
        val visible = mutableStateOf(true)
        val labels = mutableStateOf(false)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(600.dp),
                width = 320.dp, page = SettingsPage.DOCK, drawerApps = listOf(unpinned),
                dockLayout = layout, dockCapacity = capacity, dockPages = pages,
                dockScale = scale, dockVisible = visible, dockLabels = labels,
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            fun viewport() = root()?.findVisible { it.isScrollable }
            fun described(id: Int) = root()?.findVisible { it.contentDescription?.toString() == context.getString(id) }
            fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
            assertTrue(until { dockPreviewSnapshot(scenario)?.labels?.size == 2 && viewport() != null })
            val initial = requireNotNull(dockPreviewSnapshot(scenario))
            assertEquals(listOf("First pin", "Last pin"), initial.labels.map { it.first })
            assertTrue(initial.labels.all { it.second == View.GONE })
            assertTrue(root()?.findVisible { it.text?.toString() == "First pin" || it.text?.toString() == "Unpinned app" } == null)
            val back = requireNotNull(described(R.string.settings_dock_back_to_home))
            assertTrue(bounds(back).bottom <= initial.bounds.top)
            assertTrue(initial.bounds.bottom <= bounds(requireNotNull(viewport())).top)
            requireNotNull(reveal(automation, maxAttempts = 24) { described(R.string.settings_dock_pages) })
            assertEquals(initial.bounds, requireNotNull(dockPreviewSnapshot(scenario)).bounds)

            val capacitySlider = requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { described(R.string.settings_dock_capacity) })
            val setProgress = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
            assertTrue(capacitySlider.performAction(setProgress, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 4f)
            }))
            assertTrue(until { capacity.value == 4 && dockPreviewSnapshot(scenario)?.labels?.map { it.first } == listOf("First pin") })
            assertTrue(requireNotNull(described(R.string.settings_dock_capacity)).performAction(setProgress, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 5f)
            }))
            assertTrue(until { capacity.value == 5 && dockPreviewSnapshot(scenario)?.labels?.map { it.first } == listOf("First pin", "Last pin") })

            val pageSlider = requireNotNull(reveal(automation, maxAttempts = 24) { described(R.string.settings_dock_pages) })
            assertTrue(pageSlider.performAction(setProgress, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 1f)
            }))
            assertTrue(until { pages.value == 1 && dockPreviewSnapshot(scenario)?.pages == 1 })

            val labelSwitch = requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { described(R.string.settings_show_dock_labels) })
            assertTrue(labelSwitch.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { labels.value && dockPreviewSnapshot(scenario)?.labels?.all { it.second == View.VISIBLE } == true })
            val sizeSlider = requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { described(R.string.settings_dock_icon_size) })
            assertTrue(sizeSlider.performAction(setProgress, Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 130f)
            }))
            assertTrue(until {
                scale.value == 130 && (dockPreviewSnapshot(scenario)?.artworkWidths?.firstOrNull() ?: 0) > initial.artworkWidths.first()
            })
            val visibleSwitch = requireNotNull(reveal(automation, forward = false, maxAttempts = 24) { described(R.string.settings_show_dock) })
            assertTrue(visibleSwitch.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { !visible.value && dockPreviewSnapshot(scenario) == null })
            scenario.onActivity {
                visible.value = true
                layout.value = DockLayout(emptyList(), emptyList())
            }
            assertTrue("An empty dock must not invent pins", until { dockPreviewSnapshot(scenario)?.labels?.isEmpty() == true })
        }
    }

    @Test
    fun dockGeometryWaitsForRoomAndPreviewAdaptsToLargeTextRtlAndShortWindows() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = DockEntry.App(DockPin(1, LauncherApp(AppKey("test.rtl.first", "First", serial), "First", ColorDrawable(android.graphics.Color.RED))))
        val last = DockEntry.App(DockPin(2, LauncherApp(AppKey("test.rtl.last", "Last", serial), "Last", ColorDrawable(android.graphics.Color.BLUE))))
        val end = DockEntry.App(DockPin(3, LauncherApp(AppKey("test.rtl.end", "End", serial), "End", ColorDrawable(android.graphics.Color.GREEN))))
        val layout = mutableStateOf<DockLayout?>(DockLayout(
            listOf(first.identity, last.identity, end.identity), listOf(first, last, end),
            mapOf(0 to first.identity, 4 to last.identity, 7 to end.identity),
        ))
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            val capacity = mutableStateOf<Int?>(null)
            val pages = mutableStateOf<Int?>(null)
            val height = mutableStateOf(520.dp)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeGridFixture(
                    scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), height,
                    width = 260.dp, fontScale = 2f, page = SettingsPage.DOCK, direction = direction,
                    dark = direction == LayoutDirection.Rtl, dockLayout = layout,
                    dockCapacity = capacity, dockPages = pages, searchTarget = R.string.settings_dock_capacity,
                ) { GridResizeResult.APPLIED }
                fun root() = automation.freshGridRoot()
                fun viewport() = root()?.findVisible { it.isScrollable }
                fun capacitySlider() = root()?.findVisible {
                    it.contentDescription?.toString() == context.getString(R.string.settings_dock_capacity) && it.rangeInfo != null
                }
                assertTrue(until { viewport() != null })
                assertTrue(capacitySlider() == null)
                assertTrue(dockPreviewSnapshot(scenario) == null)
                scenario.onActivity { capacity.value = 5; pages.value = 2 }
                assertTrue(until { capacitySlider() != null && dockPreviewSnapshot(scenario)?.labels?.size == 2 })
                val preview = requireNotNull(dockPreviewSnapshot(scenario))
                assertEquals(5, preview.capacity)
                if (direction == LayoutDirection.Ltr) assertTrue(preview.centers.first() < preview.centers.last())
                else assertTrue(preview.centers.first() > preview.centers.last())
                val scroll = Rect().also(requireNotNull(viewport())::getBoundsInScreen)
                assertTrue(preview.bounds.bottom <= scroll.top)
                scenario.onActivity { capacity.value = 8; height.value = 680.dp }
                assertTrue(until {
                    val expanded = dockPreviewSnapshot(scenario)
                    expanded != null && expanded.labels.size == 3 && expanded.capacity == 8 && viewport() != null
                })
                val expandedPreview = requireNotNull(dockPreviewSnapshot(scenario))
                val expandedScroll = Rect().also(requireNotNull(viewport())::getBoundsInScreen)
                assertTrue(expandedPreview.bounds.bottom <= expandedScroll.top)
                scenario.onActivity { height.value = 240.dp }
                assertTrue(until { dockPreviewSnapshot(scenario) == null && viewport() != null })
                val shortScroll = Rect().also(requireNotNull(viewport())::getBoundsInScreen)
                assertTrue(shortScroll.height() >= (48 * context.resources.displayMetrics.density).roundToInt() - 1)
                assertTrue(reveal(automation, maxAttempts = 32) {
                    root()?.findVisible { it.contentDescription?.toString() == context.getString(R.string.settings_dock_pages) && it.rangeInfo != null }
                } != null)
            }
        }
    }

    @Test
    fun drawerPreviewIsBelowTheRealAppBarAndPinnedAboveSettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val app = LauncherApp(AppKey("test.preview", "Preview", serial), "Preview fixture", ColorDrawable(android.graphics.Color.RED))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), mutableStateOf(560.dp),
                width = 320.dp, page = SettingsPage.APP_DRAWER, drawerApps = listOf(app),
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            fun viewport() = root()?.findVisible { it.isScrollable }
            fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
            assertTrue(until { previewTileBounds(scenario) != null && viewport() != null })
            val preview = requireNotNull(previewTileBounds(scenario))
            val up = requireNotNull(root()?.findVisible {
                it.contentDescription?.toString() == context.getString(R.string.settings_back_to_root)
            })
            assertTrue(bounds(up).bottom <= preview.top)
            assertTrue(preview.bottom <= bounds(requireNotNull(viewport())).top)
            assertTrue(root()?.findVisible { it.text?.toString() == app.label } == null)
            val advanced = context.getString(R.string.settings_drawer_advanced)
            val group = requireNotNull(reveal(automation, maxAttempts = 48) { root()?.findVisibleClickableLabel(advanced) })
            assertTrue(group.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            requireNotNull(reveal(automation, maxAttempts = 48) {
                root()?.findVisibleClickableLabel(context.getString(R.string.settings_drawer_close_on_launch))?.takeIf { it.isCheckable }
            })
            assertEquals(preview, previewTileBounds(scenario))
        }
    }

    @Test
    fun drawerReadingPositionSurvivesActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .setClass(context, SettingsActivity::class.java)
        val title = context.getString(R.string.settings_drawer_background)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            val advanced = context.getString(R.string.settings_drawer_advanced)
            val group = requireNotNull(reveal(automation, maxAttempts = 48) {
                automation.freshGridRoot()?.findVisibleClickableLabel(advanced)
            })
            assertTrue(group.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            fun heading() = automation.freshGridRoot()?.findVisible { node ->
                node.text?.lineSequence()?.any { it == title } == true
            }
            val before = Rect().also(requireNotNull(reveal(automation, maxAttempts = 48) { heading() })::getBoundsInScreen)
            scenario.recreate()
            assertTrue("The recreated drawer settings should preserve the reading position", until {
                heading()?.let { Rect().also(it::getBoundsInScreen) == before } == true
            })
        }
    }

    @Test
    fun homeControlsSurviveShortResizeAndLargeFontScale() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val height = mutableStateOf(520.dp)
        val label = context.getString(R.string.settings_widget_corner_radius)
        val lastTitle = context.getString(R.string.settings_reset)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(scenario, mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT), height, 260.dp, 2f, labelScale = 150, iconScale = 150) {
                GridResizeResult.APPLIED
            }
            fun root() = automation.freshGridRoot()
            fun viewport() = root()?.findVisible { it.isScrollable }
            fun slider() = root()?.findVisible {
                it.rangeInfo != null && it.contentDescription?.toString() == label
            }
            fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
            fun <T> settled(sample: () -> T?): T? {
                var previous: T? = null
                var stableSince = 0L
                val ready = until {
                    val current = sample()
                    val now = SystemClock.uptimeMillis()
                    if (current == null) {
                        previous = null
                        stableSince = 0L
                        false
                    } else {
                        if (current != previous) {
                            previous = current
                            stableSince = now
                        }
                        now - stableSince >= 300
                    }
                }
                return if (ready) previous else null
            }
            assertTrue(until { previewTileBounds(scenario) != null && viewport() != null })
            assertTrue(bounds(requireNotNull(viewport())).height() >= (180 * context.resources.displayMetrics.density).toInt() - 1)
            requireNotNull(reveal(automation, maxAttempts = 32) {
                val scroll = viewport() ?: return@reveal null
                val track = slider() ?: return@reveal null
                val area = bounds(scroll)
                val trackBounds = bounds(track)
                track.takeIf { !trackBounds.isEmpty && trackBounds.top >= area.top && trackBounds.bottom <= area.bottom }
            })
            data class HomeFrame(val preview: Rect, val viewport: Rect, val track: Rect)
            fun homeFrame(): HomeFrame? {
                val preview = previewTileBounds(scenario) ?: return null
                val viewportBounds = viewport()?.let(::bounds) ?: return null
                val track = slider()?.let(::bounds) ?: return null
                return HomeFrame(preview, viewportBounds, track).takeIf {
                    !track.isEmpty && viewportBounds.contains(track) && preview.bottom <= viewportBounds.top
                }
            }
            val initial = requireNotNull(settled { homeFrame() }) {
                "Initial Home frame did not settle\n${automation.visibleFixtureTree()}"
            }
            fun shortFrame(): Rect? {
                val viewportBounds = viewport()?.let(::bounds) ?: return null
                return viewportBounds.takeIf {
                    previewTileBounds(scenario) == null &&
                        it.height() >= (48 * context.resources.displayMetrics.density).toInt() - 1 &&
                        it.height() < initial.viewport.height()
                }
            }
            scenario.onActivity { height.value = 240.dp }
            val shortViewport = requireNotNull(settled { shortFrame() }) {
                "Short Home viewport did not settle below its initial height: initial=$initial\n${automation.visibleFixtureTree()}"
            }
            scenario.onActivity { height.value = 520.dp }
            val restored = settled { homeFrame()?.takeIf { it == initial } } != null
            assertTrue(
                if (restored) "" else "Resizing must preserve the reader's Home scroll position: initial=$initial shortViewport=$shortViewport current=${homeFrame()}\n${automation.visibleFixtureTree()}",
                restored,
            )
            scenario.onActivity { height.value = 240.dp }
            requireNotNull(settled { shortFrame() }) {
                "Short Home viewport did not settle after the second resize: initial=$initial shortViewport=$shortViewport\n${automation.visibleFixtureTree()}"
            }
            fun last(): AccessibilityNodeInfo? {
                val area = viewport()?.let(::bounds) ?: return null
                return root()?.findVisible { node ->
                    node.text?.lineSequence()?.any { it == lastTitle } == true &&
                        Rect.intersects(bounds(node), area)
                }
            }
            fun frame(): Pair<String?, Rect>? {
                val scroll = viewport() ?: return null
                val area = bounds(scroll)
                val node = scroll.findVisible {
                    (it.text != null || it.contentDescription != null || it.rangeInfo != null) &&
                        Rect.intersects(bounds(it), area)
                } ?: return null
                return (node.text ?: node.contentDescription)?.toString() to bounds(node)
            }
            var attempts = 0
            var lastFrame = frame()
            while (last() == null && attempts < 160) {
                attempts++
                val scroll = requireNotNull(viewport())
                val before = frame()
                assertTrue(scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                automation.waitForIdle(100, 2_000)
                val started = SystemClock.uptimeMillis()
                var previous = before
                var stableSince = started
                var moved = false
                assertTrue("Home settings scroll must settle", until {
                    val now = SystemClock.uptimeMillis()
                    val current = frame()
                    if (current != previous) {
                        if (current != null && current != before) moved = true
                        previous = current
                        stableSince = now
                    }
                    lastFrame = current
                    current != null && now - stableSince >= 200 && (moved || now - started >= 700)
                })
            }
            val item = requireNotNull(last()) {
                "The final Home setting must remain reachable: attempts=$attempts lastFrame=$lastFrame " +
                    "viewport=${viewport()?.let(::bounds)}\n${automation.visibleFixtureTree()}"
            }
            val action = requireNotNull(generateSequence(item) { it.parent }.firstOrNull { it.isClickable })
            assertTrue("The final Home setting must accept keyboard focus", action.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertTrue(until {
                val node = last() ?: return@until false
                generateSequence(node) { it.parent }.any { it.isFocused }
            })
        }
    }

    @Test
    fun widgetCornerPreferenceDefaultsPersistsEachStepAndClampsInvalidValues() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "widget-radius-${java.util.UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored)
        val key = WorkspacePreferences.WIDGET_CORNER_RADIUS
        try {
            assertEquals(16, preferences.widgetCornerRadiusDp)
            assertFalse(stored.contains(key))
            for (radius in 0..28) {
                preferences.widgetCornerRadiusDp = radius
                assertEquals(radius, WorkspacePreferences(stored).widgetCornerRadiusDp)
                assertEquals(radius, stored.getInt(key, -1))
            }
            stored.edit().putInt(key, -5).commit()
            assertEquals(0, preferences.widgetCornerRadiusDp)
            assertEquals(-5, stored.getInt(key, 0))
            stored.edit().putInt(key, 99).commit()
            assertEquals(28, preferences.widgetCornerRadiusDp)
            preferences.widgetCornerRadiusDp = 99
            assertEquals(28, stored.getInt(key, -1))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun paddingPreferencesKeepBothAxesAndUnknownValuesIndependent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "home-padding-${java.util.UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored)
        try {
            assertEquals(WorkspacePadding.NONE to WorkspacePadding.NONE, preferences.homePadding)
            assertFalse(stored.contains(WorkspacePreferences.HOME_PADDING_HORIZONTAL))
            assertFalse(stored.contains(WorkspacePreferences.HOME_PADDING_VERTICAL))
            val expectedDp = listOf(0, 4, 8, 12, 16, 24)
            assertEquals(expectedDp, WorkspacePadding.entries.map { it.dp })
            assertEquals(
                listOf(R.string.settings_padding_none, R.string.settings_padding_small,
                    R.string.settings_padding_medium, R.string.settings_padding_medium,
                    R.string.settings_padding_large, R.string.settings_padding_large),
                WorkspacePadding.entries.map { it.title },
            )
            for (horizontal in WorkspacePadding.entries) for (vertical in WorkspacePadding.entries) {
                preferences.homePadding = horizontal to vertical
                assertEquals(horizontal to vertical, WorkspacePreferences(stored).homePadding)
                assertEquals(horizontal.preferenceValue, stored.getString(WorkspacePreferences.HOME_PADDING_HORIZONTAL, null))
                assertEquals(vertical.preferenceValue, stored.getString(WorkspacePreferences.HOME_PADDING_VERTICAL, null))
            }
            stored.edit().putString(WorkspacePreferences.HOME_PADDING_HORIZONTAL, "future").remove(WorkspacePreferences.HOME_PADDING_VERTICAL).commit()
            assertEquals(WorkspacePadding.NONE to WorkspacePadding.NONE, preferences.homePadding)
            assertEquals("future", stored.getString(WorkspacePreferences.HOME_PADDING_HORIZONTAL, null))
            assertFalse(stored.contains(WorkspacePreferences.HOME_PADDING_VERTICAL))
            stored.edit().clear().commit()
            assertEquals(WorkspacePadding.NONE to WorkspacePadding.NONE, preferences.homePadding)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun pageIndicatorPreferencesKeepLegacyAndUnknownRawValues() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "page-indicator-${java.util.UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val preferences = WorkspacePreferences(stored)
        val key = WorkspacePreferences.PAGE_INDICATOR
        try {
            assertEquals(PageIndicator.LINE, preferences.pageIndicator)
            assertFalse(stored.contains(key))
            for ((raw, choice) in listOf(
                "none" to PageIndicator.NONE,
                "circle" to PageIndicator.CIRCLE,
                "dot" to PageIndicator.DOT,
                "line" to PageIndicator.LINE,
                "counter" to PageIndicator.COUNTER,
            )) {
                stored.edit().putString(key, raw).commit()
                assertEquals(choice, preferences.pageIndicator)
                assertEquals(raw, stored.getString(key, null))
                preferences.pageIndicator = choice
                assertEquals(raw, stored.getString(key, null))
            }
            stored.edit().putString(key, "future-style").commit()
            assertEquals(PageIndicator.LINE, preferences.pageIndicator)
            assertEquals("future-style", stored.getString(key, null))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun rootDirectoryPlacesFeedBetweenGesturesAndBadges() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, grid = mutableStateOf(null), height = mutableStateOf(520.dp),
                width = 360.dp, fontScale = 1f, page = SettingsPage.ROOT,
            ) { GridResizeResult.APPLIED }
            fun row(id: Int) = automation.freshGridRoot()?.findVisible {
                it.text?.lineSequence()?.any { line -> line == context.getString(id) } == true
            }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            requireNotNull(reveal(automation, maxAttempts = 32) {
                val gestures = row(R.string.settings_gestures)
                val feed = row(R.string.feed_settings_title)
                val badges = row(R.string.settings_notification_badges)
                if (gestures != null && feed != null && badges != null) badges else null
            }) { "Gestures, Feed and Notification badges must be visible together" }
            val rows = listOf(
                requireNotNull(row(R.string.settings_gestures)),
                requireNotNull(row(R.string.feed_settings_title)),
                requireNotNull(row(R.string.settings_notification_badges)),
            )
            val tops = rows.map { Rect().also(it::getBoundsInScreen).top }
            assertTrue("Expected Gestures < Feed < Notification badges: $tops", tops[0] < tops[1] && tops[1] < tops[2])
        }
    }

    @Test
    fun rootDirectoryKeepsBadgeAndCardsReachableAtLargeTextInRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val navigation = AtomicReference<SettingsPage?>(null)
        val target = AtomicReference<Int?>(null)
        val cardsCalls = AtomicInteger(0)
        val query = mutableStateOf("")
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var home: String
            lateinit var badges: String
            lateinit var cards: String
            lateinit var gestures: String
            lateinit var feed: String
            lateinit var backup: String
            lateinit var settingsTab: String
            lateinit var styleTab: String
            var minimum = 0
            scenario.onActivity { activity ->
                home = activity.getString(R.string.settings_home_screen)
                badges = activity.getString(R.string.settings_notification_badges)
                cards = activity.getString(R.string.settings_cards)
                gestures = activity.getString(R.string.settings_gestures)
                feed = activity.getString(R.string.feed_settings_title)
                backup = activity.getString(R.string.settings_backup_restore)
                settingsTab = activity.getString(R.string.settings_tab_settings)
                styleTab = activity.getString(R.string.settings_tab_style)
                minimum = (48 * activity.resources.displayMetrics.density).roundToInt() - 1
            }
            composeGridFixture(
                scenario, grid = mutableStateOf(null), height = mutableStateOf(520.dp),
                width = 260.dp, fontScale = 2f, page = SettingsPage.ROOT,
                direction = LayoutDirection.Rtl, dark = true, queryState = query,
                onNavigate = { page, destination -> navigation.set(page); target.set(destination) },
                onManageCards = { cardsCalls.incrementAndGet() },
            ) { GridResizeResult.APPLIED }
            hideFixtureIme(scenario)
            fun row(label: String) = automation.freshGridRoot()?.findVisible {
                it.text?.lineSequence()?.any { line -> line == label } == true
            }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                ?.takeIf { Rect().also(it::getBoundsInScreen).height() >= minimum }
            fun editor() = automation.freshGridRoot()?.findVisible { it.isEditable }
            fun tab(id: Int) = automation.freshGridRoot()?.let {
                if (id == R.string.settings_tab_settings) it.findVisibleSelectedLabel(settingsTab)
                else it.findVisibleClickableLabel(styleTab)
            }
            fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
            fun assertOrderedIfBothVisible(first: String, second: String) {
                val firstRow = row(first)
                val secondRow = row(second)
                if (firstRow != null && secondRow != null) {
                    assertTrue(bounds(firstRow).top < bounds(secondRow).top)
                }
            }
            assertTrue("Search must be visible", until { editor() != null })
            requireNotNull(reveal(automation, maxAttempts = 32) { row(home) }) {
                "Home must remain reachable below the default launcher warning"
            }
            val cardsRow = requireNotNull(reveal(automation, maxAttempts = 32) { row(cards) })
            val editorBounds = bounds(requireNotNull(editor()))
            assertTrue(editorBounds.height() >= minimum)
            val tabsReady = until { tab(R.string.settings_tab_settings) != null && tab(R.string.settings_tab_style) != null }
            assertTrue(if (tabsReady) "" else "Settings and Style tabs must be visible: ${automation.visibleFixtureTree()}", tabsReady)
            val settingsNode = requireNotNull(tab(R.string.settings_tab_settings))
            assertTrue(settingsNode.isSelected || (settingsNode.isCheckable && settingsNode.isChecked))
            val settingsBounds = bounds(settingsNode)
            val styleBounds = bounds(requireNotNull(tab(R.string.settings_tab_style)))
            assertTrue(Rect().also(cardsRow::getBoundsInScreen).height() >= minimum)
            assertTrue(cardsRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { cardsCalls.get() == 1 })
            val gesturesRow = requireNotNull(reveal(automation, maxAttempts = 32) { row(gestures) })
            assertOrderedIfBothVisible(cards, gestures)
            assertTrue(Rect().also(gesturesRow::getBoundsInScreen).height() >= minimum)
            val feedRow = requireNotNull(reveal(automation, maxAttempts = 32) { row(feed) })
            assertTrue(Rect().also(feedRow::getBoundsInScreen).height() >= minimum)
            assertOrderedIfBothVisible(gestures, feed)
            assertTrue(feedRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { navigation.get() == SettingsPage.FEED && target.get() == null })
            val badgeRow = requireNotNull(reveal(automation, maxAttempts = 32) { row(badges) })
            assertOrderedIfBothVisible(feed, badges)
            assertTrue(Rect().also(badgeRow::getBoundsInScreen).height() >= minimum)
            assertTrue(badgeRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { navigation.get() == SettingsPage.NOTIFICATION_BADGES })
            val backupRow = requireNotNull(reveal(automation, maxAttempts = 32) { row(backup) })
            assertOrderedIfBothVisible(badges, backup)
            for ((node, expected) in listOf(
                editor() to editorBounds,
                tab(R.string.settings_tab_settings) to settingsBounds,
                tab(R.string.settings_tab_style) to styleBounds,
            )) {
                val visible = requireNotNull(node)
                assertTrue(visible.isVisibleToUser && visible.isEnabled)
                assertEquals(expected, bounds(visible))
            }
            val scrolledSettings = requireNotNull(tab(R.string.settings_tab_settings))
            assertTrue(scrolledSettings.isSelected || (scrolledSettings.isCheckable && scrolledSettings.isChecked))
            assertTrue(Rect().also(backupRow::getBoundsInScreen).height() >= minimum)
            assertTrue(backupRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { navigation.get() == SettingsPage.HOME_SCREEN && target.get() == R.string.settings_layout_export })

            val descriptionQuery = instrumentation.targetContext.getString(R.string.settings_cards_detail).substringBefore('.')
            assertTrue(requireNotNull(editor()).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertTrue(until { editor()?.isFocused == true })
            assertTrue(requireNotNull(editor()).setQuery(descriptionQuery))
            assertTrue(until { query.value == descriptionQuery })
            requireNotNull(reveal(automation, maxAttempts = 32) { row(cards) })
            val clearLabel = instrumentation.targetContext.getString(R.string.drawer_clear_search)
            val clear = requireNotNull(automation.freshGridRoot()?.findVisible {
                it.contentDescription?.toString() == clearLabel || it.text?.toString() == clearLabel
            }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable } })
            assertTrue(clear.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { query.value.isEmpty() && editor()?.isFocused == true })
            val feedDescriptionQuery = instrumentation.targetContext.getString(
                R.string.settings_root_feed_detail,
                instrumentation.targetContext.getString(R.string.feed_settings_directory_detail),
            ).substringAfter(". ")
            var accepted = false
            var unexpectedInput: String? = null
            val submitted = until {
                val current = query.value
                val field = editor()
                val fieldText = field?.text?.toString().orEmpty()
                if (current == feedDescriptionQuery) {
                    true
                } else if (current.isNotEmpty() || (field != null && !field.isShowingHintText &&
                            fieldText.isNotEmpty() && fieldText != feedDescriptionQuery && fieldText != descriptionQuery)) {
                    unexpectedInput = "query=$current editor=$fieldText"
                    true
                } else {
                    if (!accepted && current.isEmpty() && field != null && field.isVisibleToUser &&
                        field.isEnabled && field.isFocused &&
                        field.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT } &&
                        (fieldText.isEmpty() || field.isShowingHintText)
                    ) {
                        accepted = field.setQuery(feedDescriptionQuery)
                        automation.waitForIdle(250, 4_000)
                    }
                    false
                }
            }
            var windowDiagnostic = ""
            scenario.onActivity { activity ->
                windowDiagnostic = "windowFocus=${activity.window.decorView.hasWindowFocus()}, " +
                    "imeVisible=${androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())}"
            }
            assertTrue(
                "Feed query submission failed: submitted=$submitted accepted=$accepted " +
                    "unexpectedInput=$unexpectedInput query=${query.value} $windowDiagnostic\n${automation.visibleFixtureTree()}",
                submitted && unexpectedInput == null && query.value == feedDescriptionQuery,
            )
            val feedResult = requireNotNull(reveal(automation, maxAttempts = 32) { row(feed) }) {
                "Feed search result must remain reachable"
            }
            assertTrue(feedResult.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { navigation.get() == SettingsPage.FEED && target.get() == null })
        }
    }

    @Test
    fun rootHeadingScrollsAwayWhileSearchAndTabsStayAccessible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var context: Context
            scenario.onActivity { activity -> context = activity }
            composeGridFixture(
                scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                width = 360.dp, fontScale = 1f, page = SettingsPage.ROOT,
            ) { GridResizeResult.APPLIED }
            hideFixtureIme(scenario)
            fun root() = automation.freshGridRoot()
            fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
            fun heading() = root()?.findVisible { node ->
                listOf(node.text, node.contentDescription).any { value ->
                    value?.lineSequence()?.any { it == context.getString(R.string.app_name) } == true
                } && generateSequence(node) { it.parent }.any {
                    it.isVisibleToUser && AccessibilityNodeInfoCompat.wrap(it).isHeading
                }
            }?.let { node ->
                generateSequence(node) { it.parent }.firstOrNull {
                    it.isVisibleToUser && AccessibilityNodeInfoCompat.wrap(it).isHeading
                }
            }
            fun editor() = root()?.findVisible { it.isEditable && it.isEnabled }
            fun tab(id: Int) = root()?.let {
                if (id == R.string.settings_tab_settings) it.findVisibleSelectedLabel(context.getString(id))
                else it.findVisibleClickableLabel(context.getString(id))
            }
            val ready = until { heading() != null && editor() != null &&
                tab(R.string.settings_tab_settings) != null && tab(R.string.settings_tab_style) != null }
            assertTrue(if (ready) "" else "Heading=${heading()}, editor=${editor()}, Settings tab=${tab(R.string.settings_tab_settings)}, Style tab=${tab(R.string.settings_tab_style)}\n${automation.visibleFixtureTree()}", ready)
            val initialEditor = bounds(requireNotNull(editor()))
            assertTrue(bounds(requireNotNull(heading())).bottom <= initialEditor.top)
            val settings = requireNotNull(tab(R.string.settings_tab_settings))
            val style = requireNotNull(tab(R.string.settings_tab_style))
            assertTrue(settings.isSelected || (settings.isCheckable && settings.isChecked))
            assertTrue(settings.isEnabled && style.isEnabled)
            val settingsBounds = bounds(settings)
            val styleBounds = bounds(style)
            requireNotNull(reveal(automation, maxAttempts = 24) {
                if (heading() == null) editor() else null
            })
            val gestures = context.getString(R.string.settings_gestures)
            requireNotNull(reveal(automation, maxAttempts = 24) {
                root()?.findVisible { it.text?.lineSequence()?.any { line -> line == gestures } == true }
            })
            val pinnedBounds = bounds(requireNotNull(editor()))
            assertTrue(pinnedBounds.top < initialEditor.top)
            val backup = context.getString(R.string.settings_backup_restore)
            requireNotNull(reveal(automation, maxAttempts = 24) {
                root()?.findVisible { it.text?.lineSequence()?.any { line -> line == backup } == true }
            })
            assertTrue(heading() == null)
            assertTrue(until {
                root()?.findVisible {
                    AccessibilityNodeInfoCompat.wrap(it).paneTitle?.toString() ==
                        context.getString(R.string.menu_launcher_settings)
                } != null
            })
            assertEquals(pinnedBounds, bounds(requireNotNull(editor())))
            assertEquals(settingsBounds, bounds(requireNotNull(tab(R.string.settings_tab_settings))))
            assertEquals(styleBounds, bounds(requireNotNull(tab(R.string.settings_tab_style))))
            val pinnedSettings = requireNotNull(tab(R.string.settings_tab_settings))
            assertTrue(pinnedSettings.isSelected || (pinnedSettings.isCheckable && pinnedSettings.isChecked))
            assertTrue(requireNotNull(tab(R.string.settings_tab_style)).isEnabled)
            requireNotNull(reveal(automation, forward = false, maxAttempts = 24) {
                heading()?.takeIf { editor()?.let(::bounds) == initialEditor }
            })
            assertEquals(initialEditor, bounds(requireNotNull(editor())))
            assertTrue(AccessibilityNodeInfoCompat.wrap(requireNotNull(heading())).isHeading)
            assertEquals(settingsBounds, bounds(requireNotNull(tab(R.string.settings_tab_settings))))
            assertEquals(styleBounds, bounds(requireNotNull(tab(R.string.settings_tab_style))))
        }
    }

    @Test
    fun backupActionsCanBeSearchedAndOpenTheirOwnControls() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val page = mutableStateOf(SettingsPage.ROOT)
        val target = mutableStateOf<Int?>(null)
        val query = mutableStateOf("")
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, grid = mutableStateOf(null), pageState = page,
                searchTargetState = target, queryState = query,
                onNavigate = { next, highlighted ->
                    page.value = next
                    target.value = highlighted
                    query.value = ""
                },
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            for (id in listOf(R.string.settings_layout_export, R.string.settings_layout_restore, R.string.settings_layout_nova)) {
                val title = context.getString(id)
                assertTrue(until { root()?.findVisible { it.isEditable }?.setQuery(title) == true })
                assertTrue(until { query.value == title })
                val result = requireNotNull(reveal(automation, maxAttempts = 32) {
                    root()?.findVisibleClickableLabel(title)
                })
                assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { page.value == SettingsPage.HOME_SCREEN && target.value == id })
                assertTrue(until {
                    root()?.findVisible { it.text?.toString() == context.getString(R.string.settings_search_match) } != null &&
                        root()?.findVisibleClickableLabel(title) != null
                })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { page.value == SettingsPage.ROOT && root()?.findVisible { it.isEditable } != null })
            }
        }
    }

    @Test
    fun resetSettingsFromSearchRequiresConfirmationAndRunsOnce() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val page = mutableStateOf(SettingsPage.ROOT)
        val target = mutableStateOf<Int?>(null)
        val query = mutableStateOf("")
        val resets = AtomicInteger()
        val attempts = AtomicInteger()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, grid = mutableStateOf(null), pageState = page,
                searchTargetState = target, queryState = query,
                onNavigate = { next, highlighted ->
                    page.value = next
                    target.value = highlighted
                    query.value = ""
                },
                onResetSettings = {
                    if (attempts.incrementAndGet() == 1) false else {
                        resets.incrementAndGet()
                        true
                    }
                },
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            fun visible(id: Int) = root()?.findVisible { it.text?.toString() == context.getString(id) } != null
            fun button(id: Int) = root()?.findVisibleClickableLabel(context.getString(id))
            fun click(id: Int) {
                assertTrue(requireNotNull(button(id)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            }

            val title = context.getString(R.string.settings_reset)
            assertTrue(until { root()?.findVisible { it.isEditable }?.setQuery(title) == true })
            assertTrue(until { query.value == title && button(R.string.settings_reset) != null })
            click(R.string.settings_reset)
            assertTrue(until {
                page.value == SettingsPage.HOME_SCREEN && target.value == R.string.settings_reset &&
                    visible(R.string.settings_search_match) && button(R.string.settings_reset) != null
            })
            click(R.string.settings_reset)
            assertTrue(until { visible(R.string.settings_reset_title) && visible(R.string.settings_reset_message) })
            assertEquals(0, resets.get())
            click(R.string.settings_workspace_grid_cancel)
            assertTrue(until { button(R.string.settings_reset) != null })
            assertEquals(0, attempts.get())
            assertEquals(0, resets.get())

            click(R.string.settings_reset)
            assertTrue(until { button(R.string.settings_reset_confirm) != null })
            click(R.string.settings_reset_confirm)
            assertTrue(until { visible(R.string.settings_reset_failed) })
            assertEquals(0, resets.get())
            click(R.string.settings_reset_confirm)
            assertTrue(until { button(R.string.settings_reset) != null })
            assertEquals(1, resets.get())
        }
    }

    @Test
    fun backupDirectoryOpensRealLayoutControlsAtLargeTextInRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val page = mutableStateOf(SettingsPage.ROOT)
        val target = mutableStateOf<Int?>(null)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, grid = mutableStateOf(null), height = mutableStateOf(520.dp),
                width = 260.dp, fontScale = 2f, direction = LayoutDirection.Rtl, dark = true,
                pageState = page, searchTargetState = target,
                onNavigate = { next, highlighted -> page.value = next; target.value = highlighted },
            ) { GridResizeResult.APPLIED }
            fun root() = automation.freshGridRoot()
            fun button(id: Int) = root()?.findVisible {
                it.text?.lineSequence()?.any { line -> line == context.getString(id) } == true
            }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            val backup = requireNotNull(reveal(automation, maxAttempts = 32) {
                button(R.string.settings_backup_restore)?.takeIf {
                    Rect().also(it::getBoundsInScreen).height() >= minimum
                }
            })
            val description = context.getString(R.string.settings_backup_restore_detail)
            val describedBackup = requireNotNull(reveal(automation, maxAttempts = 32) {
                root()?.findVisible { node ->
                    listOf(node.text, node.contentDescription).any { it?.toString()?.contains(description) == true } &&
                        generateSequence(node) { it.parent }.any {
                            it == backup && it.isVisibleToUser && it.isClickable &&
                                Rect().also(it::getBoundsInScreen).height() >= minimum
                        }
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it == backup && it.isVisibleToUser && it.isClickable } }
            }) { "Missing backup description: $description\n${automation.visibleFixtureTree()}" }
            assertTrue(describedBackup.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { page.value == SettingsPage.HOME_SCREEN &&
                target.value == R.string.settings_layout_export })
            val export = button(R.string.settings_layout_export)
                ?: reveal(automation, forward = false, maxAttempts = 32) { button(R.string.settings_layout_export) }
                ?: reveal(automation, maxAttempts = 32) { button(R.string.settings_layout_export) }
            assertTrue(requireNotNull(export).isEnabled)
            val restore = requireNotNull(reveal(automation, maxAttempts = 32) { button(R.string.settings_layout_restore) })
            assertTrue(restore.isEnabled)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { page.value == SettingsPage.ROOT && root()?.findVisible { it.isEditable } != null })
        }
    }

    @Test
    fun systemSearchAndResultsUseDistinctReadableWallpaperLayers() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val query = context.getString(R.string.settings_home_orientation)
        for (dark in listOf(false, true)) {
            val resolved = loadPalette(context, LauncherPalette.SYSTEM)
            val colors = settingsBaseColors(dark, LauncherPalette.SYSTEM, resolved, context).withSettingsStyle(SurfaceStyle())
            val scheme = mutableStateOf(colors)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeGridFixture(
                    scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                    width = 360.dp, page = SettingsPage.ROOT, dark = dark,
                    palette = LauncherPalette.SYSTEM, settingsColorsState = scheme,
                    queryState = mutableStateOf(query), defaultHome = mutableStateOf(DefaultHomeState.ACTIVE),
                ) { GridResizeResult.APPLIED }
                hideFixtureIme(scenario)
                fun fills(): Pair<Int, Int>? {
                    val root = automation.freshGridRoot() ?: return null
                    val editor = root.findVisible { it.isEditable } ?: return null
                    val card = root.findVisibleClickableLabel(query) ?: return null
                    val editorBounds = Rect().also(editor::getBoundsInScreen)
                    val cardBounds = Rect().also(card::getBoundsInScreen)
                    if (editorBounds.isEmpty || cardBounds.isEmpty) return null
                    val expected = settingsSystemChrome(scheme.value, SurfaceStyle(), LauncherPalette.SYSTEM) ?: return null
                    val image = automation.takeScreenshot() ?: return null
                    try {
                        val density = context.resources.displayMetrics.density
                        val horizontal = (16 * density).roundToInt()
                        val vertical = (8 * density).roundToInt()
                        fun sample(bounds: Rect, color: Int): Int? {
                            val left = (bounds.left + horizontal).coerceIn(0, image.width)
                            val right = (bounds.right - horizontal).coerceIn(0, image.width)
                            val top = (bounds.top + vertical).coerceIn(0, image.height)
                            val bottom = (bounds.bottom - vertical).coerceIn(0, image.height)
                            if (right <= left || bottom <= top) return null
                            var matches = 0
                            var red = 0L
                            var green = 0L
                            var blue = 0L
                            for (row in 0 until 10) for (column in 0 until 10) {
                                val x = left + (right - left - 1) * column / 9
                                val y = top + (bottom - top - 1) * row / 9
                                val pixel = image.getPixel(x, y)
                                if (Color.alpha(pixel) == 255 &&
                                    kotlin.math.abs(Color.red(pixel) - Color.red(color)) <= 3 &&
                                    kotlin.math.abs(Color.green(pixel) - Color.green(color)) <= 3 &&
                                    kotlin.math.abs(Color.blue(pixel) - Color.blue(color)) <= 3) {
                                    matches++
                                    red += Color.red(pixel)
                                    green += Color.green(pixel)
                                    blue += Color.blue(pixel)
                                }
                            }
                            if (matches < 75) return null
                            return Color.rgb((red / matches).toInt(), (green / matches).toInt(), (blue / matches).toInt())
                        }
                        return (sample(editorBounds, expected.search.toArgb()) ?: return null) to
                            (sample(cardBounds, expected.result.toArgb()) ?: return null)
                    } finally {
                        image.recycle()
                    }
                }
                var initial: Pair<Int, Int>? = null
                var previous: Pair<Int, Int>? = null
                assertTrue("System search and result fills must be visible and distinct (dark=$dark)", until {
                    val sampled = fills()?.takeIf { it.first != it.second }
                    val stable = sampled != null && sampled == previous
                    previous = sampled
                    if (stable) initial = sampled
                    stable
                })
                for (fill in listOf(requireNotNull(initial).first, requireNotNull(initial).second)) {
                    for (ink in listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary, colors.secondary)) {
                        assertTrue("System layer must have readable contrast (dark=$dark, fill=$fill, ink=$ink)",
                            ColorUtils.calculateContrast(ink.toArgb(), fill) >= 4.5)
                    }
                }
                scenario.onActivity {
                    scheme.value = colors.copy(primary = seedPalette(0xFFAE3728.toInt(), dark).primary)
                }
                val before = requireNotNull(initial)
                previous = null
                var changed: Pair<Int, Int>? = null
                assertTrue("Both System layers must update and remain distinct (dark=$dark)", until {
                    val sampled = fills()?.takeIf {
                        it.first != before.first && it.second != before.second && it.first != it.second
                    }
                    val stable = sampled != null && sampled == previous
                    previous = sampled
                    if (stable) changed = sampled
                    stable
                })
                for (fill in listOf(requireNotNull(changed).first, requireNotNull(changed).second)) {
                    for (ink in listOf(scheme.value.onSurface, scheme.value.onSurfaceVariant, scheme.value.primary, scheme.value.secondary)) {
                        assertTrue("Changed System layer must have readable contrast (dark=$dark, fill=$fill, ink=$ink)",
                            ColorUtils.calculateContrast(ink.toArgb(), fill) >= 4.5)
                    }
                }
            }
        }
    }

    @Test
    fun rootSystemDirectoryRendersSystemTitleAndIconInBothThemes() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        for (dark in listOf(false, true)) {
            val resolved = loadPalette(context, LauncherPalette.SYSTEM)
            val colors = settingsBaseColors(dark, LauncherPalette.SYSTEM, resolved, context).withSettingsStyle(SurfaceStyle())
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var appName: String
                scenario.onActivity { appName = it.getString(R.string.app_name) }
                composeGridFixture(
                    scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                    width = 360.dp, page = SettingsPage.ROOT, dark = dark,
                    palette = LauncherPalette.SYSTEM, settingsColors = colors,
                    defaultHome = mutableStateOf(DefaultHomeState.ACTIVE),
                ) { GridResizeResult.APPLIED }
                hideFixtureIme(scenario)
                fun rendersInk(expectedInk: Int, search: Boolean): Boolean {
                    val node = automation.freshGridRoot()?.findVisible {
                        if (search) it.isEditable else it.text?.lineSequence()?.any { line -> line == appName } == true
                    } ?: return false
                    val bounds = Rect().also(node::getBoundsInScreen)
                    if (search) bounds.right = bounds.left + bounds.width() / 3
                    val bitmap = automation.takeScreenshot() ?: return false
                    try {
                        if (!bounds.intersect(0, 0, bitmap.width, bitmap.height)) return false
                        var matches = 0
                        for (y in bounds.top until bounds.bottom) for (x in bounds.left until bounds.right) {
                            if (bitmap.getPixel(x, y) == expectedInk && ++matches >= 3) return true
                        }
                        return false
                    } finally {
                        bitmap.recycle()
                    }
                }
                assertTrue("System title ink must render (dark=$dark)", until { rendersInk(colors.onSurface.toArgb(), false) })
                assertTrue("System search icon ink must render (dark=$dark)", until { rendersInk(colors.primary.toArgb(), true) })
            }
        }
    }

    @Test
    fun rootDirectoryTextHonorsSettingsOverridesInBothThemes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        for (dark in listOf(false, true)) {
            val style = if (dark) {
                SurfaceStyle(surface = Color.rgb(20, 22, 32), text = Color.rgb(242, 234, 220),
                    accent = Color.rgb(160, 185, 240), minimumTextContrast = 70)
            } else {
                SurfaceStyle(surface = Color.rgb(250, 246, 238), text = Color.rgb(55, 25, 70),
                    accent = Color.rgb(35, 70, 130), minimumTextContrast = 70)
            }
            val colors = settingsBaseColors(dark, LauncherPalette.VESNA).withSettingsStyle(style)
            val ink = colors.onSurface.toArgb()
            val detailInk = colors.onSurfaceVariant.toArgb()
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var appName: String
                lateinit var home: String
                lateinit var homeDetail: String
                var wasInTouchMode = false
                scenario.onActivity { activity ->
                    wasInTouchMode = activity.window.decorView.isInTouchMode
                    appName = activity.getString(R.string.app_name)
                    home = activity.getString(R.string.settings_home_screen)
                    homeDetail = activity.getString(R.string.settings_home_screen_detail)
                }
                composeGridFixture(
                    scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                    width = 360.dp, fontScale = 1f, page = SettingsPage.ROOT,
                    dark = dark, settingsStyle = style,
                ) { GridResizeResult.APPLIED }
                fun rendersInk(label: String, expectedInk: Int): Boolean {
                    val node = automation.freshGridRoot()?.findVisible {
                        it.text?.lineSequence()?.any { line -> line == label } == true
                    } ?: return false
                    val bounds = Rect().also(node::getBoundsInScreen)
                    val bitmap = automation.takeScreenshot() ?: return false
                    try {
                        if (!bounds.intersect(0, 0, bitmap.width, bitmap.height)) return false
                        var matches = 0
                        for (y in bounds.top until bounds.bottom) for (x in bounds.left until bounds.right) {
                            if (bitmap.getPixel(x, y) == expectedInk && ++matches >= 3) return true
                        }
                        return false
                    } finally {
                        bitmap.recycle()
                    }
                }
                try {
                    assertTrue("Settings window must gain focus before keyboard navigation", until {
                        var windowFocused = false
                        scenario.onActivity { activity -> windowFocused = activity.window.decorView.hasWindowFocus() }
                        windowFocused
                    })
                    instrumentation.setInTouchMode(false)
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                    var focusDiagnostic = "not checked"
                    val parkedFocus = until {
                        var focused = false
                        scenario.onActivity { activity ->
                            val content = activity.findViewById<ViewGroup>(android.R.id.content)
                            val requested = content.requestFocus()
                            focused = !content.isInTouchMode && requested && content.isFocused
                            focusDiagnostic = "windowFocus=${activity.window.decorView.hasWindowFocus()}, " +
                                "isInTouchMode=${content.isInTouchMode}, isFocusable=${content.isFocusable}, " +
                                "isFocused=${content.isFocused}, requestFocus=$requested"
                        }
                        focused
                    }
                    assertTrue("Content must hold focus outside touch mode: $focusDiagnostic", parkedFocus)
                    assertTrue("Heading must render the Settings ink (dark=$dark)", until { rendersInk(appName, ink) })
                    assertTrue("Home row must render the Settings ink (dark=$dark)", until { rendersInk(home, ink) })
                    assertTrue("Home summary must render the Settings detail ink (dark=$dark)", until { rendersInk(homeDetail, detailInk) })
                } finally {
                    instrumentation.setInTouchMode(wasInTouchMode)
                }
            }
        }
    }

    @Test
    fun rootDefaultHomeWarningRemainsAccessibleOnNarrowDarkRtlWithLargeText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val title = context.getString(R.string.settings_default_home_warning)
        val summary = context.getString(R.string.settings_default_home_setup)
        val calls = AtomicInteger()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                width = 260.dp, fontScale = 2f, page = SettingsPage.ROOT,
                direction = LayoutDirection.Rtl, dark = true,
                defaultHome = mutableStateOf(DefaultHomeState.AVAILABLE),
                onSetDefaultHome = { calls.incrementAndGet() },
            ) { GridResizeResult.APPLIED }
            hideFixtureIme(scenario)
            fun label(text: String) = automation.freshGridRoot()?.findVisible {
                it.text?.toString()?.contains(text) == true
            }
            assertTrue("Warning title and summary must be visible", until {
                label(title) != null && label(summary) != null
            })
            val titleNode = requireNotNull(label(title))
            val summaryNode = requireNotNull(label(summary))
            val card = requireNotNull(generateSequence(titleNode) { it.parent }
                .firstOrNull { it.isClickable && it.isEnabled && it.isVisibleToUser })
            val cardBounds = Rect().also(card::getBoundsInScreen)
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            assertTrue("Warning must provide a usable touch target", cardBounds.width() >= minimum && cardBounds.height() >= minimum)
            for (node in listOf(titleNode, summaryNode)) {
                val bounds = Rect().also(node::getBoundsInScreen)
                assertTrue("Warning text must remain within the card: $bounds vs $cardBounds",
                    bounds.width() > 0 && bounds.left >= cardBounds.left && bounds.right <= cardBounds.right)
            }
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Warning action must invoke setup", until { calls.get() == 1 })
        }
    }

    @Test
    fun rootDefaultHomeWarningReflectsStateAndInvokesSetup() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val state = mutableStateOf(DefaultHomeState.AVAILABLE)
        val query = mutableStateOf("")
        val calls = AtomicInteger()
        val title = context.getString(R.string.settings_default_home_warning)
        val summary = context.getString(R.string.settings_default_home_setup)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                page = SettingsPage.ROOT, queryState = query, defaultHome = state,
                onSetDefaultHome = { calls.incrementAndGet() },
            ) { GridResizeResult.APPLIED }
            hideFixtureIme(scenario)
            fun warning() = automation.freshGridRoot()?.findVisible {
                it.text?.toString()?.contains(title) == true
            }
            assertTrue("Available state must show the setup warning", until { warning() != null })
            val node = requireNotNull(warning())
            val action = requireNotNull(generateSequence(node) { it.parent }.firstOrNull { it.isClickable })
            assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { calls.get() == 1 })
            assertTrue(until { automation.freshGridRoot()?.findVisible {
                it.text?.toString()?.contains(summary) == true
            } != null })
            val heading = context.getString(R.string.app_name)
            assertTrue("Directory must scroll to later settings", reveal(automation, maxAttempts = 24) {
                automation.freshGridRoot()?.findVisible {
                    it.text?.toString()?.contains(context.getString(R.string.settings_about)) == true
                }
            } != null)
            assertTrue("Search stays pinned when the heading scrolls away", until {
                automation.freshGridRoot()?.findVisible { it.isEditable } != null &&
                    automation.freshGridRoot()?.findVisible { it.text?.toString() == heading } == null
            })
            scenario.onActivity { query.value = context.getString(R.string.settings_theme) }
            assertTrue("Search retains the warning, heading and tabs", until {
                val root = automation.freshGridRoot()
                root?.findVisible { it.isEditable }?.text?.toString() == query.value &&
                    warning()?.let { node -> generateSequence(node) { it.parent }.any { it.isClickable && it.isEnabled } } == true &&
                    root?.findVisible { it.text?.toString() == heading } != null &&
                    root?.findVisibleSelectedLabel(context.getString(R.string.settings_tab_settings)) != null &&
                    root?.findVisibleClickableLabel(context.getString(R.string.settings_tab_style)) != null
            })
            val searchWarning = requireNotNull(warning())
            assertTrue(requireNotNull(generateSequence(searchWarning) { it.parent }.firstOrNull { it.isClickable })
                .performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { calls.get() == 2 })
            val nonmatchingQuery = "__vesna_no_matching_setting_971__"
            scenario.onActivity { query.value = nonmatchingQuery }
            assertTrue("The warning remains visible with no search results", until {
                val root = automation.freshGridRoot()
                root?.findVisible { it.isEditable }?.text?.toString() == nonmatchingQuery &&
                    warning() != null &&
                    root?.findVisible { it.text?.toString() == context.getString(R.string.settings_search_empty) } != null
            })
            scenario.onActivity { state.value = DefaultHomeState.ACTIVE }
            assertTrue(until { warning() == null && automation.freshGridRoot()?.findVisible { it.isEditable }?.text?.toString() == query.value })
            scenario.onActivity { state.value = DefaultHomeState.UNAVAILABLE }
            assertTrue(until { warning() == null && automation.freshGridRoot()?.findVisible { it.isEditable }?.text?.toString() == query.value })
            scenario.onActivity { query.value = "" }
            assertTrue(until { automation.freshGridRoot()?.findVisible {
                it.text?.toString() == context.getString(R.string.settings_home_screen)
            } != null && warning() == null })
            assertEquals(2, calls.get())
        }
    }

    @Test
    fun shortDirectoryKeepsSearchEditableAndRetainsQueryWhenItExpands() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val minimumHeight = (56 * context.resources.displayMetrics.density).roundToInt()
        val expanded = mutableStateOf(false)
        val draft = mutableStateOf("")
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        // Model the foreground space left by a docked keyboard, without
                        // depending on the height of the emulator's installed keyboard.
                        Box(Modifier.fillMaxWidth().height(if (expanded.value) 520.dp else 144.dp)) {
                            SettingsScreen(
                                page = SettingsPage.ROOT,
                                query = draft.value,
                                onQueryChange = { draft.value = it },
                                searchTarget = null,
                                onNavigate = { _, _ -> },
                                onManageCards = {},
                                onResetInputFocus = {},
                                versionName = "",
                                defaultHome = DefaultHomeState.AVAILABLE,
                                onSetDefaultHome = {},
homeButtonBinding = dev.vladon.vesna.launcher.settings.GestureAction.NONE,
                                        onHomeButtonBindingChanged = {},
                                        homeButtonMainPageOnly = true,
                                        onHomeButtonMainPageOnlyChanged = {},
                                        drawerOpening = DrawerOpening.SWIPE,
                                        onDrawerOpeningChanged = {},
                                themeMode = ThemeMode.SYSTEM,
                                onThemeSelected = {},
                                iconShape = IconShapeMode.SYSTEM,
                                onIconShapeSelected = {},
                                iconPack = AppearancePreferences.SYSTEM_ICON_PACK,
                                iconPackOptions = emptyList(),
                                onIconPackSelected = {},
                                palette = LauncherPalette.VESNA,
                                onPaletteSelected = {},
                                surfaceStyles = emptyMap(),
                                styleRole = StyleColorRole.SURFACE,
                                onStyleRoleChange = {},
                                onStyleColorChange = { _, _, _ -> },
                                onStyleMinimumTextToneDifferenceChange = { _, _ -> },
                                showAppNames = true,
                                onShowAppNamesChanged = {},
                                layoutLocked = false,
                                onLayoutLockedChanged = {},
                                autoRelock = false,
                                onAutoRelockChanged = {},
    searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK,
    onSearchBarPlacementChanged = {},
    pageTransition = PageTransition.SIMPLE,
    onPageTransitionChanged = {},
    pageLoop = false,
    onPageLoopChanged = {},
    pageIndicator = PageIndicator.COUNTER,
    onPageIndicatorChanged = {},
    wallpaperScroll = WallpaperScroll.ON,
    onWallpaperScrollChanged = {},
    gestureBindings = GestureId.ALL.associateWith { GestureAction.NONE },
    onGestureBindingChanged = { _, _ -> },
    labelFontScalePercent = 100,
    onLabelFontScaleChanged = {},
    labelFont = LabelFont.INTER_MEDIUM,
    onLabelFontChanged = {},
    labelShadow = true,
    onLabelShadowChanged = {},
    labelSingleLine = true,
    onLabelSingleLineChanged = {},
                                homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE,
                                onHomePaddingChanged = { _, _ -> },
                                widgetCornerRadiusDp = 16,
                                onWidgetCornerRadiusChanged = {},
                                widgetOverlapOnPlacement = false,
                                onWidgetOverlapOnPlacementChanged = {},
                                widgetOverlapOnResize = false,
                                onWidgetOverlapOnResizeChanged = {},
                                grid = GridCanvas.DEFAULT,
                                onApplyGridResize = { GridResizeResult.APPLIED },
                                pinNewApps = false,
                                onPinNewAppsChanged = {},
                                hideHomeAppNames = false,
                                onHideHomeAppNamesChanged = {},
                                showDock = true,
                                onShowDockChanged = {},
                                showDockLabels = false,
                                onShowDockLabelsChanged = {},
                                dockBackgroundStyle = DockBackgroundStyle(),
                                onDockBackgroundStyleChange = {},
                                dockCapacity = 4,
                                onDockCapacityChanged = {},
                                dockPageCount = 2,
                                onDockPageCountChanged = {},
                                homeOrientation = HomeOrientation.SYSTEM,
                                onHomeOrientationSelected = {},
                                homeIconPercent = 100,
                                onHomeIconPercentChanged = {},
                                dockIconPercent = 100,
                                onDockIconPercentChanged = {},
                                dockFollowsHome = false,
                                onDockFollowsHomeChanged = {},
                                onExportLayout = { true },
                                onRestoreLayout = { LayoutRestoreAttempt.Rejected() },
 onNovaRestoreLayout = { LayoutRestoreAttempt.Rejected() },
 folderHorizontalPaging = false,
 onFolderHorizontalPagingChanged = {},
                                onConfirmRestore = { true },
                                onResetSettings = { true },
                                drawerLayoutMode = DrawerLayoutMode.GRID,
                                onDrawerLayoutModeSelected = {},
                                drawerTabBarPlacement = DrawerTabBarPlacement.NONE,
                                onDrawerTabBarPlacementSelected = {},
                                closeDrawerOnLaunch = false,
                                onCloseDrawerOnLaunchChanged = {},
                                rememberDrawerPosition = false,
                                onRememberDrawerPositionChanged = {},
                                showKeyboardOnDrawerOpen = false,
                                onShowKeyboardOnDrawerOpenChanged = {},
                                drawerSearchActions = false,
                                onDrawerSearchActionsChanged = {},
                                drawerBackground = DrawerBackgroundMode.THEME,
                                onDrawerBackgroundSelected = {},
                                drawerIconPercent = 100,
                                onDrawerIconPercentChanged = {},
                                drawerFollowsHome = true,
                                onDrawerFollowsHomeChanged = {},
                                hasWorkProfile = true,
                                notificationDots = false,
                                onNotificationDotsChanged = {},
                                notificationAccessGranted = true,
                                onNotificationAccessClicked = {},
                                drawerApps = emptyList(),
                                hiddenDrawerApps = emptySet(),
                                onDrawerAppHiddenChanged = { _, _ -> },
                            )
                        }
                    }
                }
            }
            fun editor() = automation.freshGridRoot()?.findVisible { it.isEditable }
            assertTrue("The Settings editor did not fit in the short viewport", until {
                val field = editor() ?: return@until false
                val bounds = Rect().also(field::getBoundsInScreen)
                bounds.height() >= minimumHeight
            })
            val query = context.getString(R.string.settings_theme)
            assertTrue("The short editor should accept an accessibility text action", until {
                editor()?.setQuery(query) == true
            })
            assertTrue("The short editor did not accept the query", until { editor()?.text?.toString() == query })
            hideFixtureIme(scenario)
            scenario.onActivity { expanded.value = true }
            val queryReady = until { editor()?.text?.toString() == query }
            assertTrue(if (queryReady) "" else "Query must remain in the editor after expansion\n${automation.visibleFixtureTree()}", queryReady)
            val settingsReady = until {
                automation.freshGridRoot()?.findVisibleSelectedLabel(context.getString(R.string.settings_tab_settings)) != null
            }
            assertTrue(if (settingsReady) "" else "Settings tab must remain selected after expansion\n${automation.visibleFixtureTree()}", settingsReady)
            val styleReady = until {
                automation.freshGridRoot()?.findVisibleClickableLabel(context.getString(R.string.settings_tab_style)) != null
            }
            assertTrue(if (styleReady) "" else "Style tab must remain clickable after expansion\n${automation.visibleFixtureTree()}", styleReady)
            val heading = requireNotNull(reveal(automation, forward = false, maxAttempts = 32) {
                automation.freshGridRoot()?.findVisible { node ->
                    node.text?.toString() == context.getString(R.string.app_name) &&
                        generateSequence(node) { it.parent }.any { AccessibilityNodeInfoCompat.wrap(it).isHeading }
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { AccessibilityNodeInfoCompat.wrap(it).isHeading } }
            }) { "App heading must be reachable\n${automation.visibleFixtureTree()}" }
            assertTrue(AccessibilityNodeInfoCompat.wrap(heading).isHeading)
            requireNotNull(reveal(automation, maxAttempts = 32) {
                automation.freshGridRoot()?.findVisibleClickableLabel(query)
            })
            assertTrue("The query remains in the sticky editor", until { editor()?.text?.toString() == query })
        }
    }

    @Test
    fun queryResultsUseFilledCardsAndParentLabelsAcrossThemes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val title = context.getString(R.string.settings_home_orientation)
        val parent = context.getString(SettingsPage.APPEARANCE.title)
        val breadcrumb = context.getString(R.string.settings_search_breadcrumb, parent)
        for (dark in listOf(false, true)) {
            val style = if (dark) {
                SurfaceStyle(surface = Color.rgb(20, 22, 32), text = Color.rgb(242, 234, 220),
                    accent = Color.rgb(160, 185, 240), minimumTextContrast = 70)
            } else {
                SurfaceStyle(surface = Color.rgb(250, 246, 238), text = Color.rgb(55, 25, 70),
                    accent = Color.rgb(35, 70, 130), minimumTextContrast = 70)
            }
            val scheme = settingsBaseColors(dark, LauncherPalette.VESNA).withSettingsStyle(style)
            val query = mutableStateOf(title)
            val destination = java.util.concurrent.atomic.AtomicReference<SettingsPage>()
            val target = java.util.concurrent.atomic.AtomicReference<Int>()
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                composeGridFixture(
                    scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                    width = 360.dp, fontScale = if (dark) 1.4f else 1f,
                    direction = if (dark) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    dark = dark, page = SettingsPage.ROOT, queryState = query,
                    settingsStyle = style, defaultHome = mutableStateOf(DefaultHomeState.ACTIVE),
                    onNavigate = { page, id -> destination.set(page); target.set(id) },
                ) { GridResizeResult.APPLIED }
                hideFixtureIme(scenario)
                fun assertCardFill(label: String, findCard: () -> AccessibilityNodeInfo?) {
                    val expected = scheme.surfaceContainerHigh.toArgb()
                    var lastColor: Int? = null
                    var lastBounds: Rect? = null
                    var lastSamples = 0
                    var lastMatches = 0
                    var previousColor: Int? = null
                    var previousBounds: Rect? = null
                    val settled = until {
                        val card = findCard()
                        if (card == null) {
                            previousColor = null
                            previousBounds = null
                            false
                        } else {
                            val bounds = Rect().also(card::getBoundsInScreen)
                            val image = automation.takeScreenshot()
                            if (image == null) {
                                previousColor = null
                                previousBounds = null
                                false
                            } else {
                                try {
                                    val density = context.resources.displayMetrics.density
                                    val horizontal = (16 * density).roundToInt()
                                    val vertical = (8 * density).roundToInt()
                                    val left = (bounds.left + horizontal).coerceIn(0, image.width)
                                    val right = (bounds.right - horizontal).coerceIn(0, image.width)
                                    val top = (bounds.top + vertical).coerceIn(0, image.height)
                                    val bottom = (bounds.bottom - vertical).coerceIn(0, image.height)
                                    var samples = 0
                                    var matches = 0
                                    var red = 0L
                                    var green = 0L
                                    var blue = 0L
                                    if (right > left && bottom > top) {
                                        for (row in 0 until 10) for (column in 0 until 10) {
                                            val x = left + (right - left - 1) * column / 9
                                            val y = top + (bottom - top - 1) * row / 9
                                            val pixel = image.getPixel(x, y)
                                            samples++
                                            if (Color.alpha(pixel) == 255 &&
                                                kotlin.math.abs(Color.red(pixel) - Color.red(expected)) <= 3 &&
                                                kotlin.math.abs(Color.green(pixel) - Color.green(expected)) <= 3 &&
                                                kotlin.math.abs(Color.blue(pixel) - Color.blue(expected)) <= 3) {
                                                matches++
                                                red += Color.red(pixel)
                                                green += Color.green(pixel)
                                                blue += Color.blue(pixel)
                                            }
                                        }
                                    }
                                    val observed = if (matches > 0) Color.rgb(
                                        (red / matches).toInt(), (green / matches).toInt(), (blue / matches).toInt(),
                                    ) else null
                                    lastColor = observed
                                    lastBounds = bounds
                                    lastSamples = samples
                                    lastMatches = matches
                                    val valid = samples >= 12 && matches * 4 >= samples * 3 && observed != null
                                    val stable = valid && observed == previousColor && bounds == previousBounds
                                    previousColor = if (valid) observed else null
                                    previousBounds = if (valid) bounds else null
                                    stable
                                } finally {
                                    image.recycle()
                                }
                            }
                        }
                    }
                    assertTrue("$label card fill did not settle: expected=$expected observed=$lastColor " +
                        "matches=$lastMatches samples=$lastSamples bounds=$lastBounds\n${automation.visibleFixtureTree()}", settled)
                    val fill = requireNotNull(lastColor)
                    val minimumContrast = style.minimumTextContrast / 10.0
                    assertTrue("$label onSurface contrast is too low", ColorUtils.calculateContrast(scheme.onSurface.toArgb(), fill) >= minimumContrast)
                    assertTrue("$label onSurfaceVariant contrast is too low", ColorUtils.calculateContrast(scheme.onSurfaceVariant.toArgb(), fill) >= minimumContrast)
                    assertTrue("$label fill must contrast with the surface", ColorUtils.calculateContrast(fill, scheme.surface.toArgb()) > 1.1)
                }
                fun result() = automation.freshGridRoot()?.findVisibleClickableLabel(title)
                assertTrue("Search result must be visible", until { result() != null })
                val card = requireNotNull(result())
                fun contains(label: String) = card.findVisible { node ->
                    listOf(node.text, node.contentDescription).any { it?.toString()?.contains(label) == true }
                } != null
                assertTrue("Result must expose its parent", contains(parent))
                assertFalse("Result must not expose a breadcrumb", contains(breadcrumb))
                assertCardFill("orientation") { result() }
                assertTrue(requireNotNull(result()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { destination.get() == SettingsPage.APPEARANCE && target.get() == R.string.settings_home_orientation })

                val backupTitle = context.getString(R.string.settings_backup_restore)
                val rootBreadcrumb = context.getString(R.string.settings_search_breadcrumb, backupTitle)
                scenario.onActivity { query.value = backupTitle }
                val queryReady = until {
                    automation.freshGridRoot()?.findVisible { it.isEditable }?.text?.toString() == backupTitle
                }
                assertTrue(if (queryReady) "" else "Backup query must reach the search editor\n${automation.visibleFixtureTree()}", queryReady)
                fun backupResult() = automation.freshGridRoot()?.findVisibleClickableLabel(backupTitle)
                until { backupResult() != null }
                val backupCard = requireNotNull(backupResult() ?: reveal(automation, maxAttempts = 32) { backupResult() }) {
                    "Backup result must be reachable\n${automation.visibleFixtureTree()}"
                }
                fun backupContains(label: String) = backupCard.findVisible { node ->
                    listOf(node.text, node.contentDescription).any { it?.toString()?.contains(label) == true }
                } != null
                assertTrue("Backup result must expose its title", backupContains(backupTitle))
                assertFalse("Backup result must not expose a root breadcrumb", backupContains(rootBreadcrumb))
                assertCardFill("backup") { backupResult() }
                assertTrue(requireNotNull(backupResult()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { destination.get() == SettingsPage.HOME_SCREEN && target.get() == R.string.settings_layout_export })
            }
        }
    }

    @Test
    fun searchEditorFocusRingDistinguishesKeyboardFromTouch() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val style = SurfaceStyle(surface = Color.rgb(250, 246, 238), text = Color.rgb(55, 25, 70),
            accent = Color.rgb(35, 70, 130), minimumTextContrast = 70)
        val ring = settingsBaseColors(false, LauncherPalette.VESNA).withSettingsStyle(style).secondary.toArgb()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            var wasInTouchMode = false
            scenario.onActivity { wasInTouchMode = it.window.decorView.isInTouchMode }
            try {
                composeGridFixture(
                    scenario, grid = mutableStateOf(null), height = mutableStateOf(700.dp),
                    width = 360.dp, page = SettingsPage.ROOT, settingsStyle = style,
                    defaultHome = mutableStateOf(DefaultHomeState.ACTIVE),
                ) { GridResizeResult.APPLIED }
                hideFixtureIme(scenario)
                fun editor() = automation.freshGridRoot()?.findVisible { it.isEditable }
                assertTrue(until { editor() != null })
                instrumentation.setInTouchMode(false)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                assertTrue("Tab must focus search", until { editor()?.isFocused == true })
                fun hasRing(): Boolean {
                    val node = editor() ?: return false
                    val bounds = Rect().also(node::getBoundsInScreen)
                    val bitmap = automation.takeScreenshot() ?: return false
                    try {
                        val band = (4 * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
                        for (y in (bounds.top - band).coerceAtLeast(0) until bounds.top.coerceAtMost(bitmap.height)) {
                            for (x in (bounds.left + bounds.width() / 3).coerceAtLeast(0) until
                                (bounds.right - bounds.width() / 3).coerceAtMost(bitmap.width)) {
                                if (bitmap.getPixel(x, y) == ring) return true
                            }
                        }
                        return false
                    } finally {
                        bitmap.recycle()
                    }
                }
                assertTrue("Keyboard focus ring must be visible", until { hasRing() })
                val bounds = Rect().also(requireNotNull(editor())::getBoundsInScreen)
                val downTime = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                val up = MotionEvent.obtain(downTime, downTime + 50, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                try {
                    assertTrue(automation.injectInputEvent(down, true))
                    assertTrue(automation.injectInputEvent(up, true))
                } finally {
                    down.recycle()
                    up.recycle()
                }
                assertTrue("Touch keeps focus but hides the keyboard ring", until { editor()?.isFocused == true && !hasRing() })
                val editableField = requireNotNull(editor())
                assertTrue("Search editor must remain enabled", editableField.isEnabled)
                assertTrue("Search editor must expose ACTION_SET_TEXT", editableField.actionList.any {
                    it.id == AccessibilityNodeInfo.ACTION_SET_TEXT
                })
            } finally {
                instrumentation.setInTouchMode(wasInTouchMode)
            }
        }
    }

    @Test
    fun tabStartsInSearchAndKeyboardClearReturnsToTheEditor() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val clearLabel = instrumentation.targetContext.getString(R.string.drawer_clear_search)
        ActivityScenario.launch(SettingsActivity::class.java).use {
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)

            assertTrue(until { find { it.isEditable } != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            assertTrue("First Tab should reach Settings search", until {
                find { it.isEditable && it.isFocused } != null
            })
            instrumentation.sendStringSync("theme")
            assertTrue(until { find { it.isEditable && it.text?.toString() == "theme" } != null })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            assertTrue("Tab from the editor should reach Clear search", until {
                find { it.contentDescription?.toString() == clearLabel }
                    ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                    ?.isFocused == true
            })
            fun describe(node: AccessibilityNodeInfo?): String = node?.let {
                "className=${it.className}, text=${it.text}, contentDescription=${it.contentDescription}, " +
                    "isFocused=${it.isFocused}, isEditable=${it.isEditable}, isClickable=${it.isClickable}, " +
                    "isShowingHintText=${it.isShowingHintText}"
            } ?: "null"
            fun snapshot(): String {
                val focused = find { it.isFocused }
                val editable = find { it.isEditable }
                val clear = find { it.contentDescription?.toString() == clearLabel }
                val clearClickable = generateSequence(clear) { it.parent }.firstOrNull { it.isClickable }
                return "focused=${describe(focused)}; editable=${describe(editable)}; " +
                    "clear=${describe(clear)}; clearClickable=${describe(clearClickable)}"
            }
            val beforeEnter = snapshot()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            val restored = until {
                find { it.isEditable && it.isFocused && it.text.isNullOrEmpty() } != null
            }
            assertTrue("Clear search should return keyboard focus to the empty editor; before Enter: $beforeEnter; after Enter: ${snapshot()}", restored)
            instrumentation.sendStringSync("about")
            assertTrue("Typing should continue without another Tab", until {
                find { it.isEditable && it.text?.toString() == "about" } != null
            })
        }
    }

    @Test
    fun drawerSwipeChoiceSurvivesResumeRecreationAndReentry() = InstrumentationRegistry.getInstrumentation().uiAutomation.withFocusedSettingsWindow {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(
            WorkspacePreferences.DRAWER_OPENS_BY_SWIPE, WorkspacePreferences.DRAWER_OPENS_BY_ICON,
            WorkspacePreferences.DRAWER_SWIPE_HAPTIC, WorkspacePreferences.DRAWER_SWIPE_INDICATOR,
            GestureId.SWIPE_UP.preferenceKey,
        )
        val saved = stored.all.filterKeys { it in keys }
        val preferences = WorkspacePreferences(context)
        val title = context.getString(R.string.drawer_open)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/app-drawer"))
            .setClass(context, SettingsActivity::class.java)
        fun root() = automation.freshGridRoot()
        fun row() = root()?.findVisibleClickableLabel(title)
        fun gear() = root()?.findVisibleClickableLabel(context.getString(R.string.settings_drawer_swipe_options))
        fun show(label: Int) {
            assertTrue(until { root()?.findVisible { it.isScrollable } != null })
            requireNotNull(reveal(automation, maxAttempts = 32) { row() })
            assertTrue(context.getString(label), until {
                row()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == context.getString(label)
            })
        }
        fun select(id: Int) {
            val button = requireNotNull(row())
            assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                root()?.takeIf { it.windowId != button.windowId }?.findVisibleClickableLabel(context.getString(id))
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            })
        }
        try {
            val edit = stored.edit()
            keys.forEach { edit.remove(it) }
            assertTrue(edit.putString(GestureId.SWIPE_UP.preferenceKey, GestureAction.OPEN_SEARCH.preferenceValue).commit())
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                show(R.string.settings_gesture_swipe_up)
                assertTrue(requireNotNull(reveal(automation) { gear() }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val haptic = context.getString(R.string.settings_gesture_haptic_feedback)
                val indicator = context.getString(R.string.settings_drawer_swipe_indicator)
                assertTrue(until { automation.settingsChoice(haptic)?.isChecked == true && automation.settingsChoice(indicator)?.isChecked == false })
                assertTrue(requireNotNull(automation.settingsChoice(haptic)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(requireNotNull(automation.settingsChoice(indicator)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { !preferences.drawerSwipeHaptic && preferences.drawerSwipeIndicator })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { gear() != null })
                assertTrue(requireNotNull(gear()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { automation.settingsChoice(haptic)?.isChecked == false && automation.settingsChoice(indicator)?.isChecked == true })
                assertTrue(requireNotNull(root()?.findVisibleClickableLabel(context.getString(R.string.drawer_groups_ok))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { row() != null })
                select(R.string.settings_drawer_open_icon)
                assertTrue(until { root()?.findVisible { it.text?.toString() == context.getString(R.string.drawer_shortcut_instruction) } != null })
                assertEquals(DrawerOpening.SWIPE, preferences.drawerOpening)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { gear() != null })
                assertEquals(DrawerOpening.SWIPE, preferences.drawerOpening)
                select(R.string.settings_drawer_open_other)
                assertTrue(until { preferences.drawerOpening == DrawerOpening.OTHER && row() != null && gear() == null })
                assertFalse(stored.getBoolean(WorkspacePreferences.DRAWER_OPENS_BY_SWIPE, true))
                assertFalse(stored.contains(WorkspacePreferences.DRAWER_OPENS_BY_ICON))
                assertEquals(GestureAction.OPEN_SEARCH, preferences.gestureBinding(GestureId.SWIPE_UP))

                scenario.moveToState(Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                show(R.string.settings_drawer_open_other)
                scenario.recreate()
                show(R.string.settings_drawer_open_other)
            }
            ActivityScenario.launch<SettingsActivity>(intent).use {
                show(R.string.settings_drawer_open_other)
                assertFalse(WorkspacePreferences(context).drawerOpensBySwipe)
                select(R.string.settings_gesture_swipe_up)
                assertTrue(until { preferences.drawerOpensBySwipe && gear() != null })
                assertEquals(GestureAction.OPEN_SEARCH, WorkspacePreferences(context).gestureBinding(GestureId.SWIPE_UP))
            }
        } finally {
            restoreSettingsValues(stored, keys, saved)
        }
    }

    @Test
    fun legacyDrawerSwipeWritesReplaceTheIconChoice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test_drawer_opening"
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val workspace = WorkspacePreferences(raw)
        try {
            assertTrue(raw.edit().clear().putBoolean(WorkspacePreferences.DRAWER_OPENS_BY_SWIPE, false).commit())
            assertEquals(DrawerOpening.OTHER, workspace.drawerOpening)
            workspace.drawerOpening = DrawerOpening.ICON
            assertEquals(DrawerOpening.ICON, WorkspacePreferences(raw).drawerOpening)
            assertFalse(workspace.drawerOpensBySwipe)
            workspace.drawerOpensBySwipe = false
            assertEquals(DrawerOpening.OTHER, WorkspacePreferences(raw).drawerOpening)
            workspace.drawerOpening = DrawerOpening.ICON
            workspace.drawerOpensBySwipe = true
            assertEquals(DrawerOpening.SWIPE, WorkspacePreferences(raw).drawerOpening)
            assertFalse(raw.contains(WorkspacePreferences.DRAWER_OPENS_BY_ICON))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun drawerPullSearchAndKeyboardRespectModeAndPlacement() = InstrumentationRegistry.getInstrumentation().uiAutomation.withFocusedSettingsWindow {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(LauncherSearchPreferences.MODE, DrawerPreferences.SEARCH_BAR_PLACEMENT, DrawerPreferences.PULL_TO_SEARCH, "drawer_keyboard_on_open")
        val saved = stored.all.filterKeys { it in keys }
        val drawer = DrawerPreferences(context)
        val search = LauncherSearchPreferences(context)
        val pull = context.getString(R.string.settings_drawer_pull_to_search)
        val keyboard = context.getString(R.string.settings_drawer_show_keyboard)
        fun root() = automation.freshGridRoot()
        fun click(id: Int) {
            val label = context.getString(id)
            assertTrue(label, until { root()?.findVisibleClickableLabel(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
        }
        fun warning(id: Int) {
            assertTrue(until { root()?.findVisible { it.text?.toString() == context.getString(id) } != null })
            assertFalse(drawer.keyboardOnOpen)
        }
        try {
            search.mode = LauncherSearchMode.IMMERSIVE
            drawer.searchBarPlacement = DrawerTabBarPlacement.BOTTOM
            drawer.keyboardOnOpen = false
            assertTrue(stored.edit().remove(DrawerPreferences.PULL_TO_SEARCH).commit())
            ActivityScenario.launch(SettingsActivity::class.java).use {
                assertTrue(until { root()?.findVisible { it.isEditable }?.setQuery(pull) == true })
                val result = requireNotNull(reveal(automation, maxAttempts = 32) { root()?.findVisibleClickableLabel(pull) })
                assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    root()?.findVisible { it.text?.toString() == context.getString(R.string.settings_search_match) } != null &&
                        automation.settingsChoice(pull)?.isEnabled == false
                })
                search.mode = LauncherSearchMode.WINDOW
                assertTrue(until { automation.settingsChoice(pull)?.let { it.isEnabled && !it.isChecked } == true })
                click(R.string.settings_drawer_pull_to_search)
                assertTrue(until { drawer.pullToSearch && automation.settingsChoice(pull)?.isChecked == true })
                requireNotNull(reveal(automation) { automation.settingsChoice(keyboard) })
                click(R.string.settings_drawer_show_keyboard)
                warning(R.string.settings_drawer_keyboard_mode)
                click(R.string.drawer_groups_cancel)
                assertTrue(until { automation.settingsChoice(keyboard)?.isChecked == false })
                assertEquals(LauncherSearchMode.WINDOW, search.mode)
                assertEquals(DrawerTabBarPlacement.BOTTOM, drawer.searchBarPlacement)
                click(R.string.settings_drawer_show_keyboard)
                warning(R.string.settings_drawer_keyboard_mode)
                click(R.string.settings_drawer_keyboard_confirm)
                assertTrue(until { drawer.keyboardOnOpen && automation.settingsChoice(keyboard)?.isChecked == true })
                assertEquals(LauncherSearchMode.IMMERSIVE, search.mode)
                assertEquals(DrawerTabBarPlacement.BOTTOM, drawer.searchBarPlacement)
                assertTrue(until { automation.settingsChoice(pull)?.isEnabled == false })
                assertTrue(drawer.pullToSearch)

                drawer.searchBarPlacement = DrawerTabBarPlacement.NONE
                assertTrue(until { automation.settingsChoice(pull)?.isEnabled == true })
                click(R.string.settings_drawer_show_keyboard)
                assertTrue(until { !drawer.keyboardOnOpen && automation.settingsChoice(keyboard)?.isChecked == false })
                click(R.string.settings_drawer_show_keyboard)
                warning(R.string.settings_drawer_keyboard_bar)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { automation.settingsChoice(keyboard)?.isChecked == false })
                assertEquals(DrawerTabBarPlacement.NONE, drawer.searchBarPlacement)
                click(R.string.settings_drawer_show_keyboard)
                warning(R.string.settings_drawer_keyboard_bar)
                click(R.string.settings_drawer_keyboard_confirm)
                assertTrue(until { drawer.keyboardOnOpen && automation.settingsChoice(keyboard)?.isChecked == true })
                assertEquals(DrawerTabBarPlacement.TOP, drawer.searchBarPlacement)
                assertEquals(LauncherSearchMode.IMMERSIVE, search.mode)
                click(R.string.settings_drawer_show_keyboard)
                assertTrue(until { !drawer.keyboardOnOpen && automation.settingsChoice(keyboard)?.isChecked == false })
                click(R.string.settings_drawer_show_keyboard)
                assertTrue(until { drawer.keyboardOnOpen && automation.settingsChoice(keyboard)?.isChecked == true })
            }
        } finally {
            restoreSettingsValues(stored, keys, saved)
        }
    }

    @Test
    fun gestureSearchShowsExactlyOneHomeButtonSection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val gesturesTitle = context.getString(R.string.settings_gestures)
        val homeTitle = context.getString(R.string.settings_gesture_home_button)
        val scopeTitle = context.getString(R.string.settings_gesture_home_main_page_only)
        val lastGestureTitle = context.getString(R.string.settings_gesture_rotate_clockwise)
        val backLabel = context.getString(R.string.settings_back_to_root)
        ActivityScenario.launch(SettingsActivity::class.java).use {
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun gestureRoot(): AccessibilityNodeInfo? = automation.freshGridRoot()?.takeIf { root ->
                root.findVisible { it.contentDescription?.toString() == backLabel } != null
            }
            assertTrue(until { find { it.isEditable }?.setQuery(gesturesTitle) == true })
            val result = requireNotNull(reveal(automation, maxAttempts = 32) {
                automation.freshGridRoot()?.findVisibleClickableLabel(gesturesTitle)
            })
            assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { gestureRoot()?.findVisible { it.text?.toString() == homeTitle } != null })

            val homeNodes = mutableSetOf<AccessibilityNodeInfo>()
            val scopeNodes = mutableSetOf<AccessibilityNodeInfo>()
            var sawLastGesture = false
            fun snapshot(root: AccessibilityNodeInfo?): String {
                val result = StringBuilder()
                fun collect(node: AccessibilityNodeInfo?) {
                    if (node == null) return
                    if (node.isVisibleToUser) {
                        val text = node.text?.toString()
                        val description = node.contentDescription?.toString()
                        if (text == homeTitle) homeNodes.add(node)
                        if (text?.lineSequence()?.any { it == scopeTitle } == true) scopeNodes.add(node)
                        if ((text?.lineSequence()?.any { it == lastGestureTitle } == true || description == lastGestureTitle) &&
                            generateSequence(node) { it.parent }.any { it.isClickable }
                        ) sawLastGesture = true
                        if (text != null || description != null) {
                            val bounds = Rect().also(node::getBoundsInScreen)
                            result.append(text).append('|').append(description).append(':')
                                .append(bounds.flattenToString()).append(';')
                        }
                    }
                    for (index in 0 until node.childCount) collect(node.getChild(index))
                }
                collect(root)
                return result.toString()
            }
            var reachedEnd = false
            repeat(40) {
                if (!reachedEnd) {
                    automation.waitForIdle(100, 2_000)
                    assertTrue("Gesture settings window should remain active", until { gestureRoot() != null })
                    val root = requireNotNull(gestureRoot())
                    val before = snapshot(root)
                    val scroll = root.findVisible { it.isScrollable && !it.isEditable }
                    if (scroll == null || scroll.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) {
                        if (sawLastGesture) {
                            reachedEnd = true
                        } else {
                            assertTrue("Gesture list should remain scrollable until the last gesture", until {
                                val currentRoot = gestureRoot() ?: return@until false
                                snapshot(currentRoot)
                                sawLastGesture || currentRoot.findVisible {
                                    it.isScrollable && !it.isEditable &&
                                        it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
                                } != null
                            })
                        }
                    } else {
                        assertTrue("Gesture list should accept scrolling", scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                        var previous = before
                        var moved = false
                        var stableSamples = 0
                        assertTrue("Gesture list should finish scrolling", until {
                            val currentRoot = gestureRoot() ?: return@until false
                            val current = snapshot(currentRoot)
                            if (current != before) moved = true
                            stableSamples = if (current == previous) stableSamples + 1 else 0
                            previous = current
                            moved && stableSamples >= 2
                        })
                    }
                }
            }
            assertTrue("Gesture settings should be scanned to the end", reachedEnd)
            assertTrue("Gesture settings should include the last gesture", sawLastGesture)
            assertEquals("Home button heading should occur once", 1, homeNodes.size)
            assertEquals("Home button scope should occur once", 1, scopeNodes.size)
        }
    }

    @Test
    fun accentContrastSearchOpensTheAccentControl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        ActivityScenario.launch(SettingsActivity::class.java).use {
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) = automation.freshGridRoot()?.findVisible(predicate)
            val query = context.getString(R.string.settings_style_accent_contrast)
            assertTrue(until { find { it.isEditable }?.setQuery(query) == true })
            val title = context.getString(R.string.settings_style_search_title, context.getString(R.string.menu_launcher_settings))
            val result = requireNotNull(reveal(automation, maxAttempts = 32) {
                automation.freshGridRoot()?.findVisibleClickableLabel(title)
            })
            assertTrue(result.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until {
                find { it.rangeInfo?.min == 20f && it.rangeInfo?.max == 50f } != null
            })
            val accent = context.getString(R.string.settings_style_accent)
            assertTrue(until {
                find { it.text?.toString() == accent }?.let { node ->
                    generateSequence(node) { it.parent }.any { it.isSelected || it.isChecked }
                } == true
            })
        }
    }

    @Test
    fun searchBarStyleResultsEditIndependentlyAndResetAfterRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val prefixes = listOf(
            "style_home_search_", "style_drawer_search_", SurfaceStylePreferences.FEED_SEARCH_PREFIX,
            "style_swatch_surface_HOME_SEARCH_", "style_swatch_surface_DRAWER_SEARCH_", "style_swatch_surface_FEED_SEARCH_",
        )
        fun isSearchStyle(key: String) = prefixes.any { key.startsWith(it) }
        val saved = raw.all.filterKeys(::isSearchStyle)
        val styles = SurfaceStylePreferences(context)
        val surfaces = listOf(
            StyleSurface.HOME_SEARCH to R.string.settings_style_home_search,
            StyleSurface.DRAWER_SEARCH to R.string.settings_style_drawer_search,
            StyleSurface.FEED_SEARCH to R.string.settings_style_feed_search,
        )
        try {
            for ((surface, _) in surfaces) {
                styles.set(surface, StyleColorRole.SURFACE, android.graphics.Color.WHITE)
                styles.set(surface, StyleColorRole.TEXT, null)
                styles.resetMinimumTextContrast(surface)
                styles.resetMinimumTextToneDifference(surface)
            }
            styles.setMinimumTextToneDifference(StyleSurface.FEED_SEARCH, 49)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) = automation.freshGridRoot()?.findVisible(predicate)
                fun action(label: String) = find {
                    it.refresh() && !it.isEditable && (it.text?.lineSequence()?.any { line -> line == label } == true || it.contentDescription?.toString() == label)
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                fun tap(label: String) {
                    assertTrue("Could not open $label", until {
                        action(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    })
                }
                for ((index, entry) in surfaces.withIndex()) {
                    val (surface, labelId) = entry
                    val label = context.getString(labelId)
                    val resultTitle = context.getString(R.string.settings_style_search_title, label)
                    assertTrue(until { find { it.isEditable }?.setQuery(resultTitle) == true })
                    val shown = until { action(resultTitle) != null } ||
                        reveal(automation, maxAttempts = 32) { action(resultTitle) } != null
                    assertTrue(if (shown) "" else "Missing $resultTitle: ${automation.visibleFixtureTree()}", shown)
                    tap(resultTitle)
                    if (surface == StyleSurface.FEED_SEARCH) tap(context.getString(R.string.settings_style_colors))
                    val textTab = context.getString(R.string.settings_style_text)
                    tap(textTab)
                    // Selected tabs need not expose a click action.
                    val selected = until {
                        find { it.refresh() && it.text?.toString() == textTab }?.let { node ->
                            generateSequence(node) { it.parent }.any { it.refresh() && (it.isSelected || it.isChecked) }
                        } == true
                    }
                    assertTrue(if (selected) "" else "Text not selected for $surface: ${automation.visibleFixtureTree()}", selected)
                    val black = context.getString(R.string.settings_style_color_value, "#000000")
                    val swatch = requireNotNull(reveal(automation) { action(black) }) {
                        "No black text swatch on $surface: ${automation.visibleFixtureTree()}"
                    }
                    assertTrue(swatch.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { styles.get(surface).text == android.graphics.Color.BLACK })
                    for ((otherIndex, other) in surfaces.withIndex()) {
                        assertEquals(if (otherIndex <= index) android.graphics.Color.BLACK else null, styles.get(other.first).text)
                        assertEquals(android.graphics.Color.WHITE, styles.get(other.first).surface)
                    }
                    if (index < surfaces.lastIndex) tap(context.getString(R.string.settings_style_back))
                }
                scenario.recreate()
                assertTrue(until { action(context.getString(R.string.settings_style_back)) != null })
                assertEquals(android.graphics.Color.BLACK, styles.get(StyleSurface.FEED_SEARCH).text)
                val resetLabel = context.getString(R.string.settings_style_theme_default)
                val reset = requireNotNull(
                    reveal(automation, find = { action(resetLabel) })
                        ?: reveal(automation, forward = false, find = { action(resetLabel) }),
                )
                assertTrue(reset.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { styles.get(StyleSurface.FEED_SEARCH).text == null })
                assertEquals(20, styles.get(StyleSurface.FEED_SEARCH).minimumTextToneDifference)
                assertEquals(android.graphics.Color.BLACK, styles.get(StyleSurface.HOME_SEARCH).text)
                assertEquals(android.graphics.Color.BLACK, styles.get(StyleSurface.DRAWER_SEARCH).text)
                assertEquals(android.graphics.Color.WHITE, styles.get(StyleSurface.FEED_SEARCH).surface)
            }
        } finally {
            restoreSettingsValues(raw, (raw.all.keys.filter(::isSearchStyle) + saved.keys).distinct(), saved)
        }
    }

    @Test
    fun compactStyleEditorsKeepHeaderAndTabsPinnedAndResetOnlyCurrentRole() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val preferencesName = "compact-style-editor-${java.util.UUID.randomUUID()}"
        val isolatedContext = object : android.content.ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
                context.getSharedPreferences(preferencesName, mode)
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                for (surface in listOf(StyleSurface.SETTINGS, StyleSurface.HOME)) {
                    val role = mutableStateOf(StyleColorRole.SURFACE)
                    val textColor = 0xFF654321.toInt()
                    val style = mutableStateOf(SurfaceStyle(surface = 0xFF123456.toInt(), text = textColor))
                    scenario.onActivity { activity ->
                        activity.setContent {
                            VesnaTheme(dark = false) {
                                CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides isolatedContext) {
                                    Box(Modifier.width(360.dp).height(540.dp)) {
                                        SurfaceStyleEditor(
                                            surface = surface,
                                            title = if (surface == StyleSurface.SETTINGS) R.string.menu_launcher_settings else R.string.settings_home_screen,
                                            style = style.value,
                                            legacyStyle = null,
                                            role = role.value,
                                            onRoleChange = { role.value = it },
                                            palette = LauncherPalette.VESNA,
                                            themeMode = ThemeMode.LIGHT,
                                            drawerBackground = DrawerBackgroundMode.THEME,
                                            apps = emptyList(),
                                            onColorChange = { selectedRole, color ->
                                                style.value = when (selectedRole) {
                                                    StyleColorRole.SURFACE -> style.value.copy(surface = color)
                                                    StyleColorRole.TEXT -> style.value.copy(text = color)
                                                    else -> style.value.copy(accent = color)
                                                }
                                            },
                                            onMinimumTextToneDifferenceChange = { style.value = style.value.copy(minimumTextToneDifference = it) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    fun node(label: String) = automation.freshGridRoot()?.findVisible {
                        it.text?.toString() == label || it.contentDescription?.toString() == label
                    }
                    fun action(label: String) = node(label)?.let { item ->
                        generateSequence(item) { it.parent }.firstOrNull { it.isClickable }
                    }
                    fun tab(label: String) = node(label)?.let { item ->
                        generateSequence(item) { it.parent }
                            .firstOrNull { it.isSelected || it.isCheckable || it.isClickable }
                    }
                    val surfaceLabel = context.getString(R.string.settings_style_surface)
                    val textLabel = context.getString(R.string.settings_style_text)
                    val colorPickerLabel = context.getString(R.string.settings_style_color_picker)
                    assertTrue(until { action(colorPickerLabel) != null && tab(surfaceLabel) != null })
                    val previewDescription = context.getString(
                        R.string.settings_style_preview,
                        context.getString(if (surface == StyleSurface.SETTINGS) R.string.menu_launcher_settings else R.string.settings_home_screen),
                    )
                    assertTrue("Compact $surface must not repeat the preview", node(previewDescription) == null)
                    assertTrue("Pinned layout must settle before recording bounds", until {
                        val heading = action(colorPickerLabel)?.let { Rect().also(it::getBoundsInScreen) }
                        val surfaceTab = tab(surfaceLabel)?.let { Rect().also(it::getBoundsInScreen) }
                        val viewport = automation.freshGridRoot()?.findVisible { it.isScrollable }
                            ?.let { Rect().also(it::getBoundsInScreen) }
                        heading != null && surfaceTab != null && viewport != null &&
                            viewport.top >= heading.bottom && viewport.bottom <= surfaceTab.top
                    })
                    val headingBounds = Rect().also(requireNotNull(action(colorPickerLabel))::getBoundsInScreen)
                    val tabBounds = Rect().also(requireNotNull(tab(surfaceLabel))::getBoundsInScreen)
                    val systemPaletteLabel = context.getString(R.string.settings_style_system_palette)
                    fun viewportBounds() = automation.freshGridRoot()?.findVisible { it.isScrollable }
                        ?.let { Rect().also(it::getBoundsInScreen) }
                    fun paletteBounds() = node(systemPaletteLabel)?.let { Rect().also(it::getBoundsInScreen) }
                    fun inViewport(palette: Rect?, viewport: Rect?) =
                        palette != null && viewport != null && Rect.intersects(palette, viewport)
                    assertTrue("System palette must initially be visible", until {
                        inViewport(paletteBounds(), viewportBounds())
                    })
                    var position = requireNotNull(paletteBounds())
                    var attempts = 0
                    while (inViewport(position, viewportBounds()) && attempts++ < 12) {
                        val scroll = requireNotNull(automation.freshGridRoot()?.findVisible { it.isScrollable })
                        val viewport = Rect().also(scroll::getBoundsInScreen)
                        val before = position
                        assertTrue(scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                        var after: Rect? = before
                        val moved = until {
                            after = paletteBounds()
                            val currentViewport = viewportBounds()
                            !inViewport(after, currentViewport) ||
                                (after?.top ?: before.top) < before.top ||
                                (after?.bottom ?: before.bottom) < before.bottom
                        }
                        assertTrue("System palette did not move: surface=$surface viewport=$viewport before=$before after=$after", moved)
                        position = after ?: break
                    }
                    assertTrue("System palette must scroll out of view", !inViewport(paletteBounds(), viewportBounds()))
                    assertEquals(headingBounds, Rect().also(requireNotNull(action(colorPickerLabel))::getBoundsInScreen))
                    assertEquals(tabBounds, Rect().also(requireNotNull(tab(surfaceLabel))::getBoundsInScreen))
                    val resetLabel = context.getString(R.string.settings_style_theme_default)
                    val reset = requireNotNull(reveal(automation, find = { action(resetLabel) })
                        ?: reveal(automation, forward = false, find = { action(resetLabel) }))
                    assertTrue(reset.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { style.value.surface == null && style.value.text == textColor })
                    assertTrue(requireNotNull(action(colorPickerLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(requireNotNull(tab(textLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until {
                        role.value == StyleColorRole.TEXT &&
                            tab(textLabel)?.let { it.isSelected || it.isChecked } == true
                    })
                    val contrastLabel = context.getString(R.string.settings_style_minimum_contrast)
                    assertTrue("Text contrast control must be visible", until { node(contrastLabel) != null })
                }
            }
        } finally {
            context.deleteSharedPreferences(preferencesName)
        }
    }

    @Test
    fun popupStyleEditorRemainsUsableInShortAndNarrowWindows() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val preferencesName = "popup-style-editor-${java.util.UUID.randomUUID()}"
        val isolatedContext = object : android.content.ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
                context.getSharedPreferences(preferencesName, mode)
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                data class Case(val width: Dp, val height: Dp, val fontScale: Float, val direction: LayoutDirection)
                for ((width, height, fontScale, direction) in listOf(
                    Case(360.dp, 370.dp, 1f, LayoutDirection.Ltr),
                    Case(160.dp, 180.dp, 2f, LayoutDirection.Ltr),
                    Case(160.dp, 180.dp, 2f, LayoutDirection.Rtl),
                )) {
                    val role = mutableStateOf(StyleColorRole.SURFACE)
                    val textColor = 0xFF654321.toInt()
                    val style = mutableStateOf(SurfaceStyle(surface = 0xFF123456.toInt(), text = textColor, minimumTextContrast = 70))
                    scenario.onActivity { activity ->
                        activity.setContent {
                            VesnaTheme(dark = false) {
                                CompositionLocalProvider(
                                    androidx.compose.ui.platform.LocalContext provides isolatedContext,
                                    LocalDensity provides Density(activity.resources.displayMetrics.density, fontScale),
                                    LocalLayoutDirection provides direction,
                                ) {
                                    Box(Modifier.width(width).height(height)) {
                                        SurfaceStyleEditor(
                                            surface = StyleSurface.POPUP,
                                            title = R.string.settings_style_popup,
                                            style = style.value,
                                            legacyStyle = null,
                                            role = role.value,
                                            onRoleChange = { role.value = it },
                                            palette = LauncherPalette.VESNA,
                                            themeMode = ThemeMode.LIGHT,
                                            drawerBackground = DrawerBackgroundMode.THEME,
                                            apps = emptyList(),
                                            onColorChange = { selectedRole, color ->
                                                style.value = when (selectedRole) {
                                                    StyleColorRole.SURFACE -> style.value.copy(surface = color)
                                                    StyleColorRole.TEXT -> style.value.copy(text = color)
                                                    else -> style.value.copy(accent = color)
                                                }
                                            },
                                            onMinimumTextToneDifferenceChange = { style.value = style.value.copy(minimumTextToneDifference = it) },
                                            onMinimumTextContrastChange = { style.value = style.value.copy(minimumTextContrast = it) },
                                            onMinimumTextContrastReset = { style.value = style.value.copy(minimumTextContrast = 45) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    fun root() = automation.freshGridRoot()
                    fun node(label: String) = root()?.findVisible {
                        it.text?.toString() == label || it.contentDescription?.toString() == label
                    }
                    fun action(label: String) = node(label)?.let { item ->
                        generateSequence(item) { it.parent }.firstOrNull { it.isClickable }
                    }
                    fun tab(label: String) = node(label)?.let { item ->
                        generateSequence(item) { it.parent }.firstOrNull { it.isSelected || it.isCheckable || it.isClickable }
                    }
                    fun bounds(item: AccessibilityNodeInfo) = Rect().also(item::getBoundsInScreen)
                    var scrollTrace = mutableListOf<String>()
                    fun markerSummary(snapshot: AccessibilityNodeInfo?): String {
                        fun marker(label: String, exactLine: Boolean = false): String {
                            val item = snapshot?.findVisible { candidate ->
                                listOf(candidate.text, candidate.contentDescription).any { value ->
                                    if (exactLine) value?.toString()?.lineSequence()?.any { it == label } == true
                                    else value?.toString() == label
                                }
                            }
                            return if (item == null) "visible=false bounds=null" else "visible=true bounds=${bounds(item)}"
                        }
                        val preview = context.getString(
                            R.string.settings_style_preview,
                            context.getString(R.string.settings_style_popup),
                        )
                        val range = snapshot?.findVisible { candidate ->
                            candidate.rangeInfo?.let {
                                it.min == MIN_STYLE_TEXT_TONE_DIFFERENCE.toFloat() &&
                                    it.max == MAX_STYLE_TEXT_TONE_DIFFERENCE.toFloat()
                            } == true
                        }
                        val rangeSummary = range?.let {
                            "visible=true bounds=${bounds(it)} min=${it.rangeInfo.min} max=${it.rangeInfo.max} " +
                                "current=${it.rangeInfo.current} description=${it.contentDescription} " +
                                "stateDescription=${AccessibilityNodeInfoCompat.wrap(it).stateDescription} actions=${it.actionList.map { action -> action.id }}"
                        } ?: "visible=false bounds=null"
                        val wcagRange = snapshot?.findVisible { candidate ->
                            candidate.rangeInfo?.let { it.min == 45f && it.max == 70f } == true
                        }
                        val wcagSummary = wcagRange?.let {
                            "visible=true bounds=${bounds(it)} min=${it.rangeInfo.min} max=${it.rangeInfo.max} " +
                                "current=${it.rangeInfo.current} description=${it.contentDescription} " +
                                "stateDescription=${AccessibilityNodeInfoCompat.wrap(it).stateDescription} actions=${it.actionList.map { action -> action.id }}"
                        } ?: "visible=false bounds=null"
                        return "wcagMinimum=${marker(context.getString(R.string.settings_style_accessibility_minimum), exactLine = true)} wcagRange=$wcagSummary " +
                            "colors=${marker(context.getString(R.string.settings_style_colors))} " +
                            "preview=${marker(preview)} " +
                            "surface=${marker(context.getString(R.string.settings_style_surface))} " +
                            "text=${marker(context.getString(R.string.settings_style_text))} " +
                            "palette=${marker(context.getString(R.string.settings_style_system_palette), exactLine = true)} " +
                            "minimumContrast=${marker(context.getString(R.string.settings_style_minimum_contrast), exactLine = true)} " +
                            "toneRange=$rangeSummary"
                    }
                    data class ScrollFrame(
                        val scroller: AccessibilityNodeInfo,
                        val bounds: Rect,
                        val anchor: AccessibilityNodeInfo?,
                        val anchorBounds: Rect?,
                    )
                    fun scrollFrame(snapshot: AccessibilityNodeInfo?): ScrollFrame? {
                        val scroller = snapshot?.findVisible { it.isScrollable } ?: return null
                        var anchor: AccessibilityNodeInfo? = null
                        for (index in 0 until scroller.childCount) {
                            anchor = scroller.getChild(index)?.findVisible {
                                it.text != null || it.contentDescription != null || it.rangeInfo != null
                            }
                            if (anchor != null) break
                        }
                        return ScrollFrame(scroller, bounds(scroller), anchor, anchor?.let(::bounds))
                    }
                    fun awaitScrollSettled(before: ScrollFrame?, trace: Boolean, source: String) {
                        automation.waitForIdle(100, 2_000)
                        val started = SystemClock.uptimeMillis()
                        var previous = before
                        var stableSince = started
                        var changed = false
                        val settled = until {
                            val now = SystemClock.uptimeMillis()
                            val frame = scrollFrame(root())
                            if (frame == null || frame != previous) {
                                if (trace) scrollTrace.add(
                                    "source=$source elapsed=${now - started}ms " +
                                        "scroller=${frame?.scroller?.hashCode()} viewport=${frame?.bounds} " +
                                        "anchor=${frame?.anchor?.hashCode()} " +
                                        "anchorText=${frame?.anchor?.let { (it.text ?: it.contentDescription)?.toString()?.take(80) }} " +
                                        "anchorBounds=${frame?.anchorBounds}",
                                )
                                if (frame != before) changed = true
                                previous = frame
                                stableSince = now
                            }
                            frame != null && now - stableSince >= 200 && (changed || now - started >= 500)
                        }
                        assertTrue(if (settled) "" else "Scroll did not settle (width=$width, height=$height, fontScale=$fontScale, direction=$direction, source=$source)\nScroll trace: $scrollTrace\n${automation.visibleFixtureTree()}", settled)
                    }
                    fun scrollTo(trace: Boolean = false, find: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                        if (trace) scrollTrace = mutableListOf()
                        for (directionAction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                            for (attempt in 0 until 80) {
                                find()?.let { return it }
                                var snapshot = root()
                                var scroll = snapshot?.findVisible { it.isScrollable }
                                if (scroll == null) {
                                    if (trace) scrollTrace.add("direction=$directionAction attempt=$attempt snapshot=$snapshot bounds=null actions=[] result=no scroller ${markerSummary(snapshot)}")
                                    automation.waitForIdle(100, 2_000)
                                    snapshot = root()
                                    scroll = snapshot?.findVisible { it.isScrollable }
                                    if (scroll == null) {
                                        if (trace) scrollTrace.add("direction=$directionAction attempt=$attempt snapshot=$snapshot bounds=null actions=[] result=no scroller after retry ${markerSummary(snapshot)}")
                                        break
                                    }
                                }
                                val details = if (trace) markerSummary(snapshot) else ""
                                val scrollBounds = if (trace) bounds(scroll) else null
                                val actions = if (trace) scroll.actionList.map { it.id } else null
                                val before = scrollFrame(snapshot)
                                val succeeded = scroll.performAction(directionAction)
                                if (trace) scrollTrace.add("direction=$directionAction attempt=$attempt bounds=$scrollBounds actions=$actions result=$succeeded $details")
                                if (!succeeded) break
                                awaitScrollSettled(before, trace, "accessibility direction=$directionAction attempt=$attempt")
                            }
                        }
                        return find()
                    }
                    val headerLabel = context.getString(R.string.settings_style_colors)
                    val surfaceLabel = context.getString(R.string.settings_style_surface)
                    val textLabel = context.getString(R.string.settings_style_text)
                    val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                    assertTrue("Editor layout must settle", until {
                        val heading = action(headerLabel)?.let(::bounds)
                        val viewport = root()?.findVisible { it.isScrollable }?.let(::bounds)
                        if (heading == null || viewport == null) {
                            false
                        } else if (height == 370.dp) {
                            val surfaceTab = tab(surfaceLabel)?.let(::bounds)
                            val textTab = tab(textLabel)
                            surfaceTab != null && textTab != null &&
                                viewport.top >= heading.bottom && viewport.bottom <= surfaceTab.top
                        } else {
                            viewport.contains(heading)
                        }
                    })
                    val header = bounds(requireNotNull(action(headerLabel)))
                    val viewport = bounds(requireNotNull(root()?.findVisible { it.isScrollable }))
                    val surfaceBounds = bounds(requireNotNull(scrollTo { tab(surfaceLabel) }))
                    val textBounds = bounds(requireNotNull(scrollTo { tab(textLabel) }))
                    assertTrue(viewport.height() >= minimum)
                    for (target in listOf(surfaceBounds, textBounds)) {
                        assertTrue(target.width() >= minimum && target.height() >= minimum)
                        assertTrue(target.left >= header.left && target.right <= header.right)
                    }
                    val palette = context.getString(R.string.settings_style_system_palette)
                    fun paletteHeading() = root()?.findVisible { candidate ->
                        listOf(candidate.text, candidate.contentDescription).any { value ->
                            value?.toString()?.lineSequence()?.any { it == palette } == true
                        }
                    }
                    requireNotNull(scrollTo(trace = true) { paletteHeading() }) {
                        "Missing System palette heading (width=$width, height=$height, fontScale=$fontScale, direction=$direction, header=$header, viewport=$viewport)\nScroll trace: $scrollTrace\n${automation.visibleFixtureTree()}"
                    }
                    if (height == 370.dp) {
                        assertEquals(header, bounds(requireNotNull(action(headerLabel))))
                        assertEquals(surfaceBounds, bounds(requireNotNull(tab(surfaceLabel))))
                        assertEquals(textBounds, bounds(requireNotNull(tab(textLabel))))
                    }
                    val reset = context.getString(R.string.settings_style_theme_default)
                    assertTrue(requireNotNull(scrollTo { action(reset) }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { style.value.surface == null && style.value.text == textColor })
                    val textTab = requireNotNull(scrollTo { tab(textLabel) })
                    assertTrue(textTab.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    val textEditorReady = until {
                        role.value == StyleColorRole.TEXT &&
                            root()?.findVisibleSelectedLabel(textLabel) != null &&
                            root()?.findVisible { it.isScrollable } != null
                    }
                    assertTrue(if (textEditorReady) "" else "Text editor did not settle (width=$width, height=$height, fontScale=$fontScale, direction=$direction)\n${automation.visibleFixtureTree()}", textEditorReady)
                    val contrastLabel = context.getString(R.string.settings_style_minimum_contrast)
                    fun slider() = root()?.findVisible { candidate ->
                        val range = candidate.rangeInfo
                        range != null && range.min == MIN_STYLE_TEXT_TONE_DIFFERENCE.toFloat() &&
                            range.max == MAX_STYLE_TEXT_TONE_DIFFERENCE.toFloat() &&
                            (candidate.contentDescription?.toString() == contrastLabel ||
                                candidate.findVisible { it.contentDescription?.toString() == contrastLabel } != null ||
                                generateSequence(candidate.parent) { it.parent }.any { it.contentDescription?.toString() == contrastLabel })
                    }
                    val initialTrack = scrollTo(trace = true) { slider() }
                    val initialTrace = if (initialTrack == null) scrollTrace.toList() else emptyList()
                    val track = if (initialTrack != null) {
                        initialTrack
                    } else {
                        val geometry = "width=$width, height=$height, fontScale=$fontScale, direction=$direction"
                        requireNotNull(scrollTo { root()?.findVisibleSelectedLabel(textLabel) }) {
                            "Cannot re-reveal selected Text tab ($geometry)\nInitial trace: $initialTrace\n${automation.visibleFixtureTree()}"
                        }
                        var lastScroller: AccessibilityNodeInfo? = null
                        var lastBounds: Rect? = null
                        var stableSince = 0L
                        val settled = until {
                            val snapshot = root()
                            val scroller = snapshot?.findVisible { it.isScrollable }
                            val currentBounds = scroller?.let(::bounds)?.takeUnless { it.isEmpty }
                            if (role.value != StyleColorRole.TEXT || snapshot?.findVisibleSelectedLabel(textLabel) == null || scroller == null || currentBounds == null) {
                                lastScroller = null
                                lastBounds = null
                                stableSince = 0L
                                false
                            } else {
                                val now = SystemClock.uptimeMillis()
                                if (scroller != lastScroller || currentBounds != lastBounds) {
                                    lastScroller = scroller
                                    lastBounds = currentBounds
                                    stableSince = now
                                }
                                now - stableSince >= 200
                            }
                        }
                        assertTrue(if (settled) "" else "Viewport did not settle ($geometry)\nInitial trace: $initialTrace\n${automation.visibleFixtureTree()}", settled)
                        requireNotNull(scrollTo(trace = true) { slider() }) {
                            "Missing tone slider ($geometry) expected label=$contrastLabel " +
                                "range=$MIN_STYLE_TEXT_TONE_DIFFERENCE..$MAX_STYLE_TEXT_TONE_DIFFERENCE\n" +
                                "Initial trace: $initialTrace\nRetry trace: $scrollTrace\n${automation.visibleFixtureTree()}"
                        }
                    }
                    val trackBounds = bounds(track)
                    assertTrue(trackBounds.width() >= minimum)
                    assertTrue(trackBounds.left >= header.left && trackBounds.right <= header.right)
                    val progressAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
                    assertTrue(track.actionList.any { it.id == progressAction })
                    val requested = MIN_STYLE_TEXT_TONE_DIFFERENCE + 5
                    assertTrue(track.performAction(progressAction, Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, requested.toFloat())
                    }))
                    assertTrue(until { style.value.minimumTextToneDifference == requested })
                    val accessibilityLabel = context.getString(R.string.settings_style_accessibility_contrast)
                    val accessibilityRow = requireNotNull(scrollTo { action(accessibilityLabel) })
                    val ratio = context.getString(R.string.settings_style_contrast_ratio, 7.0f)
                    val ratioRow = requireNotNull(scrollTo {
                        root()?.findVisible { node ->
                            listOf(node.text, node.contentDescription).any { it?.toString()?.contains(ratio) == true } &&
                                generateSequence(node) { it.parent }.any { it == accessibilityRow && it.isVisibleToUser && it.isClickable }
                        }?.let { node ->
                            generateSequence(node) { it.parent }.firstOrNull { it == accessibilityRow && it.isVisibleToUser && it.isClickable }
                        }
                    }) { "Missing ratio $ratio (width=$width, height=$height, fontScale=$fontScale, direction=$direction)\n${automation.visibleFixtureTree()}" }
                    val geometry = "width=$width, height=$height, fontScale=$fontScale, direction=$direction"
                    fun rowDetails(row: AccessibilityNodeInfo?) = row?.let {
                        "bounds=${bounds(it)} actions=${it.actionList.map { action -> action.id }} state=${AccessibilityNodeInfoCompat.wrap(it).stateDescription} enabled=${it.isEnabled} clickable=${it.isClickable}"
                    } ?: "null"
                    val ratioClicked = ratioRow.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    assertTrue(if (ratioClicked) "" else "Ratio click failed ($geometry), row=${rowDetails(ratioRow)}, style=${style.value}\n${automation.visibleFixtureTree()}", ratioClicked)
                    val expanded = until {
                        root()?.findVisible { it == ratioRow }?.let {
                            AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() ==
                                context.getString(R.string.settings_group_expanded)
                        } == true
                    }
                    assertTrue(if (expanded) "" else "WCAG row did not expand ($geometry)\n${automation.visibleFixtureTree()}", expanded)
                    val minimumLabel = context.getString(R.string.settings_style_accessibility_minimum)
                    fun accessibilitySlider(snapshot: AccessibilityNodeInfo? = root()) = snapshot?.findVisible { candidate ->
                        val range = candidate.rangeInfo
                        range != null && range.min == 45f && range.max == 70f &&
                            (candidate.contentDescription?.toString() == minimumLabel ||
                                candidate.findVisible { it.contentDescription?.toString() == minimumLabel } != null ||
                                generateSequence(candidate.parent) { it.parent }.any { it.contentDescription?.toString() == minimumLabel })
                    }
                    requireNotNull(scrollTo(trace = true) { accessibilitySlider() }) {
                        "Missing WCAG slider ($geometry), label=$minimumLabel style=${style.value} trace=$scrollTrace\n${automation.visibleFixtureTree()}"
                    }
                    fun fullyVisibleWcagSlider(): AccessibilityNodeInfo? {
                        val snapshot = root() ?: return null
                        val viewportNode = snapshot.findVisible { it.isScrollable } ?: return null
                        val node = accessibilitySlider(snapshot) ?: return null
                        val target = bounds(node)
                        return node.takeIf { target.width() >= minimum && target.height() >= minimum && bounds(viewportNode).contains(target) }
                    }
                    repeat(12) { attempt ->
                        if (fullyVisibleWcagSlider() == null) {
                            val snapshot = root()
                            val frame = requireNotNull(scrollFrame(snapshot)) {
                                "Missing fresh scroll frame ($geometry), trace=$scrollTrace\n${automation.visibleFixtureTree()}"
                            }
                            val node = requireNotNull(accessibilitySlider(snapshot)) {
                                "Missing WCAG slider ($geometry), trace=$scrollTrace\n${automation.visibleFixtureTree()}"
                            }
                            val target = bounds(node)
                            val viewportBounds = frame.bounds
                            val wideEnough = target.width() >= minimum
                            assertTrue(if (wideEnough) "" else "WCAG slider too narrow ($geometry), range=$target viewport=$viewportBounds\n${automation.visibleFixtureTree()}", wideEnough)
                            val downward = target.top <= viewportBounds.top
                            val upward = !downward && target.bottom >= viewportBounds.bottom
                            val tallEnough = target.height() >= minimum || downward || upward
                            assertTrue(if (tallEnough) "" else "WCAG slider undersized inside viewport ($geometry), range=$target viewport=$viewportBounds\n${automation.visibleFixtureTree()}", tallEnough)
                            if (downward || upward) {
                                val edge = (8 * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
                                val x = viewportBounds.left + edge / 2
                                val middle = viewportBounds.centerY()
                                val distance = (viewportBounds.height() / 6).coerceAtLeast(1)
                                val start = if (upward) middle + distance else middle - distance
                                val end = if (upward) middle - distance else middle + distance
                                ParcelFileDescriptor.AutoCloseInputStream(
                                    automation.executeShellCommand("input swipe $x $start $x $end 720"),
                                ).use { it.readBytes() }
                                awaitScrollSettled(frame, true, "edge swipe attempt=$attempt")
                            }
                        }
                    }
                    val revealedTrack = fullyVisibleWcagSlider()
                    assertTrue(if (revealedTrack != null) "" else "WCAG 48dp target not fully visible ($geometry), rangeBounds=${accessibilitySlider()?.let(::bounds)}, viewportBounds=${scrollFrame(root())?.bounds}, trace=$scrollTrace\n${automation.visibleFixtureTree()}", revealedTrack != null)
                    val savedEvidence = if (width == 160.dp && height == 180.dp) {
                        "viewport=${scrollFrame(root())?.bounds} slider=${revealedTrack?.let(::bounds)}\n${automation.visibleFixtureTree()}"
                    } else null
                    fun sliderDetails(node: AccessibilityNodeInfo?): String = node?.let {
                        val range = it.rangeInfo
                        "node=$it bounds=${bounds(it)} range=${range?.min}..${range?.max}/${range?.current} description=${it.contentDescription} state=${AccessibilityNodeInfoCompat.wrap(it).stateDescription} actions=${it.actionList.map { action -> action.id }} enabled=${it.isEnabled} visible=${it.isVisibleToUser}"
                    } ?: "null"
                    var stableNode: AccessibilityNodeInfo? = null
                    var stableBounds: Rect? = null
                    var consecutive = 0
                    val settled = until {
                        val node = fullyVisibleWcagSlider()
                        val nodeBounds = node?.let(::bounds)
                        val valid = node != null && node.isVisibleToUser && node.isEnabled &&
                            nodeBounds != null && !nodeBounds.isEmpty &&
                            node.rangeInfo?.let { it.min == 45f && it.max == 70f && it.current == 70f } == true &&
                            AccessibilityNodeInfoCompat.wrap(node).stateDescription?.toString() == ratio &&
                            node.actionList.any { it.id == progressAction } &&
                            style.value.minimumTextContrast == 70 && style.value.minimumTextToneDifference == requested
                        if (valid) {
                            consecutive = if (node == stableNode && nodeBounds == stableBounds) consecutive + 1 else 1
                            stableNode = node
                            stableBounds = nodeBounds
                        } else {
                            consecutive = 0
                            stableNode = null
                            stableBounds = null
                        }
                        consecutive >= 3
                    }
                    assertTrue(if (settled) "" else "WCAG slider did not settle ($geometry), style=${style.value}, slider=${sliderDetails(accessibilitySlider())}, trace=$scrollTrace\n${automation.visibleFixtureTree()}", settled)
                    val accessibilityTrack = requireNotNull(stableNode)
                    val beforeDetails = sliderDetails(accessibilityTrack)
                    val performed = accessibilityTrack.performAction(progressAction, Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 60f)
                    })
                    val progressFailure = if (!performed) {
                        automation.waitForIdle(100, 2_000)
                        val after = accessibilitySlider()
                        "WCAG SET_PROGRESS failed ($geometry), before=$beforeDetails, after=${sliderDetails(after)}, sameSource=${accessibilityTrack == after}, style=${style.value}\n${automation.visibleFixtureTree()}"
                    } else ""
                    assertTrue(progressFailure, performed)
                    val applied = until { style.value.minimumTextContrast == 60 && style.value.minimumTextToneDifference == requested }
                    assertTrue(if (applied) "" else "WCAG style did not update ($geometry), before=$beforeDetails, slider=${sliderDetails(accessibilitySlider())}, style=${style.value}\n${automation.visibleFixtureTree()}", applied)
                    if (savedEvidence != null) {
                        println("WCAG evidence ($geometry):\n$savedEvidence\nstable=$beforeDetails\nsuccessful 70→60 style=${style.value}, slider=${sliderDetails(accessibilitySlider())}")
                    }
                    val accessibilityReset = context.getString(R.string.settings_style_accessibility_reset)
                    val resetRow = requireNotNull(scrollTo { action(accessibilityReset) }) {
                        "Missing WCAG reset ($geometry), label=$accessibilityReset, row=${rowDetails(action(accessibilityReset))}, style=${style.value}\n${automation.visibleFixtureTree()}"
                    }
                    val resetClicked = resetRow.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    assertTrue(if (resetClicked) "" else "WCAG reset click failed ($geometry), row=${rowDetails(resetRow)}, style=${style.value}\n${automation.visibleFixtureTree()}", resetClicked)
                    val resetApplied = until { style.value.minimumTextContrast == 45 && style.value.minimumTextToneDifference == requested }
                    assertTrue(if (resetApplied) "" else "WCAG reset did not restore style ($geometry), row=${rowDetails(action(accessibilityReset))}, style=${style.value}\n${automation.visibleFixtureTree()}", resetApplied)
                }
            }
        } finally {
            context.deleteSharedPreferences(preferencesName)
        }
    }

    @Test
    fun feedSearchPreviewRendersTheMutedAccessibleHint() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val background = 0xff2a3042.toInt()
        val expected = 0xff9698a2.toInt()
        val label = context.getString(R.string.settings_style_preview, context.getString(R.string.settings_style_feed_search))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        Box(Modifier.width(360.dp).height(540.dp)) {
                            SurfaceStyleEditor(
                                surface = StyleSurface.FEED_SEARCH,
                                title = R.string.settings_style_feed_search,
                                style = SurfaceStyle(surface = background, text = Color.WHITE),
                                legacyStyle = null,
                                role = StyleColorRole.SURFACE,
                                onRoleChange = {},
                                palette = LauncherPalette.VESNA,
                                themeMode = ThemeMode.LIGHT,
                                drawerBackground = DrawerBackgroundMode.THEME,
                                apps = emptyList(),
                                onColorChange = { _, _ -> },
                                onMinimumTextToneDifferenceChange = {},
                            )
                        }
                    }
                }
            }
            assertTrue(until {
                val preview = automation.freshGridRoot()?.findVisible { it.contentDescription?.toString() == label }
                    ?: return@until false
                val bounds = Rect().also(preview::getBoundsInScreen)
                val density = context.resources.displayMetrics.density
                val left = bounds.left + (84 * density).toInt()
                val top = bounds.top + (24 * density).toInt()
                val bottom = bounds.bottom - (24 * density).toInt()
                val image = automation.takeScreenshot() ?: return@until false
                try {
                    (top.coerceAtLeast(0) until bottom.coerceAtMost(image.height)).any { y ->
                        (left.coerceAtLeast(0) until bounds.right.coerceAtMost(image.width)).any { x ->
                            val pixel = image.getPixel(x, y)
                            kotlin.math.abs(Color.red(pixel) - Color.red(expected)) <= 8 &&
                                kotlin.math.abs(Color.green(pixel) - Color.green(expected)) <= 8 &&
                                kotlin.math.abs(Color.blue(pixel) - Color.blue(expected)) <= 8 &&
                                androidx.core.graphics.ColorUtils.calculateContrast(pixel, background) >= 4.5
                        }
                    }
                } finally {
                    image.recycle()
                }
            })
        }
    }

    @Test
    fun searchBarStyleEditorsKeepAccessibleControlsAtLargeFontInRtlAndBothThemes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val surfaces = listOf(
            StyleSurface.HOME_SEARCH to R.string.settings_style_home_search,
            StyleSurface.DRAWER_SEARCH to R.string.settings_style_drawer_search,
            StyleSurface.FEED_SEARCH to R.string.settings_style_feed_search,
        )
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            for ((surface, title) in surfaces) {
                for (dark in listOf(false, true)) {
                    for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                        val role = mutableStateOf(StyleColorRole.SURFACE)
                        val contrast = mutableStateOf(MIN_STYLE_TEXT_TONE_DIFFERENCE)
                        scenario.onActivity { activity ->
                            activity.setContent {
                                VesnaTheme(dark = dark) {
                                    CompositionLocalProvider(
                                        LocalLayoutDirection provides direction,
                                        LocalDensity provides Density(activity.resources.displayMetrics.density, 2f),
                                    ) {
                                        key(surface, dark, direction) {
                                            Box(Modifier.width(260.dp).height(520.dp)) {
                                                SurfaceStyleEditor(
                                                    surface = surface,
                                                    title = title,
                                                    style = SurfaceStyle(minimumTextToneDifference = contrast.value),
                                                    legacyStyle = null,
                                                    role = role.value,
                                                    onRoleChange = { role.value = it },
                                                    palette = LauncherPalette.VESNA,
                                                    themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT,
                                                    drawerBackground = DrawerBackgroundMode.THEME,
                                                    apps = emptyList(),
                                                    onColorChange = { _, _ -> },
                                                    onMinimumTextToneDifferenceChange = { contrast.value = it },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        fun node(label: String) = automation.freshGridRoot()?.findVisible {
                            it.refresh() && (it.text?.toString() == label || it.contentDescription?.toString() == label)
                        }
                        fun tab(label: String) = node(label)?.let { item ->
                            generateSequence(item) { it.parent }
                                .firstOrNull { it.refresh() && (it.isSelected || it.isCheckable || it.isClickable) }
                        }
                        if (surface == StyleSurface.FEED_SEARCH) {
                            val previewLabel = context.getString(R.string.settings_style_preview, context.getString(title))
                            assertTrue(until { node(previewLabel) != null })
                            val previewBounds = Rect().also(requireNotNull(node(previewLabel))::getBoundsInScreen)
                            assertTrue("Feed search preview must use the available width", previewBounds.width() >=
                                (220 * context.resources.displayMetrics.density).toInt())
                            val colorsLabel = context.getString(R.string.settings_style_colors)
                            fun colorsRow() = node(colorsLabel)?.let { item ->
                                generateSequence(item) { it.parent }.firstOrNull { it.isClickable }
                            }
                            val colors = requireNotNull(
                                reveal(automation, find = ::colorsRow)
                                    ?: reveal(automation, forward = false, find = ::colorsRow),
                            )
                            if (AccessibilityNodeInfoCompat.wrap(colors).stateDescription?.toString() ==
                                context.getString(R.string.settings_group_collapsed)) {
                                assertTrue(colors.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                            }
                        }
                        val surfaceLabel = context.getString(R.string.settings_style_surface)
                        val textLabel = context.getString(R.string.settings_style_text)
                        assertTrue("Selected Surface and available Text tabs must be visible for $surface, $dark, $direction", until {
                            tab(surfaceLabel)?.let { it.isSelected || it.isChecked } == true &&
                                tab(textLabel)?.isClickable == true
                        })
                        val minimum = (48 * context.resources.displayMetrics.density).toInt() - 1
                        for (label in listOf(surfaceLabel, textLabel)) {
                            val bounds = Rect().also(requireNotNull(tab(label))::getBoundsInScreen)
                            assertTrue("The $label tab must remain a 48dp target", bounds.width() >= minimum && bounds.height() >= minimum)
                        }
                        assertTrue(requireNotNull(tab(textLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        assertTrue(until { role.value == StyleColorRole.TEXT &&
                            tab(textLabel)?.let { it.isSelected || it.isChecked } == true })
                        if (surface == StyleSurface.FEED_SEARCH) {
                            val accentLabel = context.getString(R.string.settings_style_accent)
                            val accent = requireNotNull(tab(accentLabel))
                            val bounds = Rect().also(accent::getBoundsInScreen)
                            assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                            assertTrue(accent.isClickable)
                        } else {
                            assertTrue("Accent must not be offered for $surface", node(context.getString(R.string.settings_style_accent)) == null)
                        }
                        val label = context.getString(R.string.settings_style_minimum_contrast)
                        fun slider() = automation.freshGridRoot()?.findVisible { candidate ->
                            val range = candidate.rangeInfo
                            range != null &&
                                range.min == MIN_STYLE_TEXT_TONE_DIFFERENCE.toFloat() &&
                                range.max == MAX_STYLE_TEXT_TONE_DIFFERENCE.toFloat() &&
                                (candidate.contentDescription?.toString() == label ||
                                    candidate.findVisible { it.contentDescription?.toString() == label } != null ||
                                    generateSequence(candidate.parent) { it.parent }
                                        .any { it.contentDescription?.toString() == label })
                        }
                        val track = requireNotNull(
                            reveal(automation, find = ::slider) ?: reveal(automation, forward = false, find = ::slider),
                        ) { "Labeled contrast slider must be visible for $surface, $dark, $direction" }
                        assertTrue(track.isEnabled)
                        val progressAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
                        assertTrue(track.actionList.any { it.id == progressAction })
                        val requestedContrast = MIN_STYLE_TEXT_TONE_DIFFERENCE + 5
                        assertTrue(track.performAction(progressAction, Bundle().apply {
                            putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, requestedContrast.toFloat())
                        }))
                        assertTrue(until { contrast.value == requestedContrast && slider()?.rangeInfo?.current == requestedContrast.toFloat() })
                        val increaseLabel = context.getString(R.string.settings_style_contrast_increase)
                        fun increase() = automation.freshGridRoot()?.findVisible {
                            it.contentDescription?.toString() == increaseLabel && it.isClickable
                        }
                        val increase = requireNotNull(
                            reveal(automation, find = ::increase) ?: reveal(automation, forward = false, find = ::increase),
                        ) { "Contrast increase must be visible for $surface, $dark, $direction" }
                        assertTrue(increase.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        assertTrue(until { contrast.value == requestedContrast + 1 })
                    }
                }
            }
        }
    }

    @Test
    fun popupStyleSearchEditsAndResetsOnlyTheSelectedRole() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val preferences = SurfaceStylePreferences(context)
        val original = preferences.get(StyleSurface.POPUP)
        val white = 0xFFFFFFFF.toInt()
        preferences.set(StyleSurface.POPUP, StyleColorRole.SURFACE, white)
        preferences.set(StyleSurface.POPUP, StyleColorRole.TEXT, null)
        preferences.setMinimumTextToneDifference(StyleSurface.POPUP, MIN_STYLE_TEXT_TONE_DIFFERENCE)
        preferences.setMinimumTextContrast(StyleSurface.POPUP, 70)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) = automation.freshGridRoot()?.findVisible(predicate)
                fun action(label: String) = find { it.text?.lineSequence()?.any { line -> line == label } == true || it.contentDescription?.toString() == label }
                    ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                fun tap(label: String) {
                    assertTrue("Could not open $label", until { action(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                }
                val popup = context.getString(R.string.settings_style_popup)
                assertTrue(until { find { it.isEditable }?.setQuery(popup) == true })
                val resultTitle = context.getString(R.string.settings_style_search_title, popup)
                requireNotNull(reveal(automation, maxAttempts = 32) { action(resultTitle) })
                tap(resultTitle)
                tap(context.getString(R.string.settings_style_text))
                tap(context.getString(R.string.settings_style_contrast_increase))
                assertTrue("Increasing contrast must save the Popup threshold", until {
                    preferences.get(StyleSurface.POPUP).minimumTextToneDifference == MIN_STYLE_TEXT_TONE_DIFFERENCE + 1
                })
                val black = context.getString(R.string.settings_style_color_value, "#000000")
                tap(black)
                assertTrue("Selecting black must save the Text role before recreation", until { preferences.get(StyleSurface.POPUP).text == 0xFF000000.toInt() })
                val accessibilityLabel = context.getString(R.string.settings_style_accessibility_contrast)
                val accessibilityRow = requireNotNull(reveal(automation, find = { action(accessibilityLabel) })
                    ?: reveal(automation, forward = false, find = { action(accessibilityLabel) }))
                assertTrue(accessibilityRow.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val minimumLabel = context.getString(R.string.settings_style_accessibility_minimum)
                fun minimumSlider() = find { candidate ->
                    val range = candidate.rangeInfo
                    range != null && range.min == 45f && range.max == 70f &&
                        (candidate.contentDescription?.toString() == minimumLabel ||
                            candidate.findVisible { it.contentDescription?.toString() == minimumLabel } != null ||
                            generateSequence(candidate.parent) { it.parent }.any { it.contentDescription?.toString() == minimumLabel })
                }
                val sliderNode = requireNotNull(reveal(automation, find = ::minimumSlider)
                    ?: reveal(automation, forward = false, find = ::minimumSlider))
                assertTrue(sliderNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                    putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 60f)
                }))
                assertTrue(until {
                    preferences.get(StyleSurface.POPUP).let { it.minimumTextContrast == 60 && it.minimumTextToneDifference == 21 }
                })
                val accessibilityReset = context.getString(R.string.settings_style_accessibility_reset)
                val resetContrast = requireNotNull(reveal(automation, find = { action(accessibilityReset) })
                    ?: reveal(automation, forward = false, find = { action(accessibilityReset) }))
                assertTrue(resetContrast.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    preferences.get(StyleSurface.POPUP).let { it.minimumTextContrast == 45 && it.minimumTextToneDifference == 21 }
                })
                scenario.recreate()
                assertTrue("The Popup editor must reopen after recreation", until { action(context.getString(R.string.settings_style_back)) != null })
                assertTrue("Popup should not expose an Accent tab",
                    action(context.getString(R.string.settings_style_accent)) == null)
                assertEquals(original.copy(surface = white, text = 0xFF000000.toInt(), minimumTextToneDifference = MIN_STYLE_TEXT_TONE_DIFFERENCE + 1, minimumTextContrast = 45, popupIconPaletteIndex = null),
                    preferences.get(StyleSurface.POPUP))
                val resetLabel = context.getString(R.string.settings_style_theme_default)
                val reset = requireNotNull(
                    reveal(automation, find = { action(resetLabel) })
                        ?: reveal(automation, forward = false, find = { action(resetLabel) }),
                )
                assertTrue(reset.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Reset after recreation must clear Text, not Surface", until { preferences.get(StyleSurface.POPUP).text == null })
                assertEquals(original.copy(surface = white, text = null, minimumTextToneDifference = MIN_STYLE_TEXT_TONE_DIFFERENCE + 1, minimumTextContrast = 45, popupIconPaletteIndex = null), preferences.get(StyleSurface.POPUP))
            }
        } finally {
            preferences.set(StyleSurface.POPUP, StyleColorRole.TEXT, original.text)
            preferences.set(StyleSurface.POPUP, StyleColorRole.SURFACE, original.surface)
            original.popupIconPaletteIndex?.let(preferences::setPopupIconPaletteIndex)
            preferences.setMinimumTextToneDifference(StyleSurface.POPUP, original.minimumTextToneDifference)
            preferences.setMinimumTextContrast(StyleSurface.POPUP, original.minimumTextContrast)
        }
    }

    @Test
    fun cardsSearchOpensManagement() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val homeActivity = dev.vladon.vesna.launcher.ui.HomeActivity::class.java
        val monitor = instrumentation.addMonitor(IntentFilter("dev.vladon.vesna.launcher.action.MANAGE_CARDS"), null, false)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var query: String
                scenario.onActivity { query = it.getString(R.string.settings_cards) }
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                    automation.freshGridRoot()?.findVisible(predicate)
                assertTrue(until { find { it.isEditable }?.setQuery(query) == true })
                assertTrue("The filtered Cards result must be ready before navigation", until {
                    val root = automation.freshGridRoot() ?: return@until false
                    root.findVisible { it.isEditable }?.text?.toString() == query &&
                        root.findVisibleClickableLabel(query)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                val activity = requireNotNull(monitor.waitForActivityWithTimeout(3000)) {
                    "Managing cards should launch HomeActivity"
                }
                assertEquals(homeActivity.name, activity.javaClass.name)
                assertEquals(instrumentation.targetContext.packageName, activity.packageName)
                val manager = instrumentation.targetContext.getString(R.string.feed_cards_manager)
                val addCard = instrumentation.targetContext.getString(R.string.feed_add_card)
                assertTrue(
                    "Back must target the focused manager, not the identically titled search result",
                    until {
                        var focused = false
                        instrumentation.runOnMainSync { focused = activity.hasWindowFocus() }
                        val root = automation.freshGridRoot() ?: return@until false
                        focused && root.findVisible { it.text?.toString() == manager } != null &&
                            root.findVisibleClickableLabel(addCard) != null
                    },
                )
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("Back from Cards must return directly to the original Settings query", until {
                    find { it.isEditable }?.text?.toString() == query &&
                        automation.freshGridRoot()?.findVisibleClickableLabel(query) != null
                })
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun layoutExportDisclosesBackupLimitsInBothLanguages() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val details = mapOf(
            "en" to "Android backup and device transfer may include the launcher database, settings and saved-layout icon artwork, including cropped custom icons. Set up app and shortcut gesture targets again after restoring an Android backup or transferring to a new device. Layout exports include cropped custom icons, but not original photos, widgets, work-profile items, or app and shortcut actions assigned to icons or folders. Set those actions up again after importing a layout. Configured legacy shortcuts must be recreated after restore.",
            "ru" to "Резервная копия Android и перенос на другое устройство могут включать базу данных лаунчера, настройки и изображения сохранённых значков макета, включая обрезанные пользовательские значки. После восстановления копии Android или переноса на другое устройство заново настройте жесты, открывающие приложения и ярлыки. Экспорт макета включает обрезанные пользовательские значки, но не исходные фотографии, виджеты, элементы рабочего профиля и действия приложений или ярлыков, назначенные значкам и папкам. После импорта макета настройте эти действия заново. Настроенные старые ярлыки после восстановления нужно создать заново.",
        )
        val shortcuts = mapOf(
            "en" to "Configured legacy shortcuts must be recreated after restore. App and shortcut actions assigned to icons or folders must be set up again.",
            "ru" to "Настроенные старые ярлыки после восстановления нужно создать заново. Действия приложений и ярлыков, назначенные значкам и папкам, нужно настроить заново.",
        )
        for (language in listOf("en", "ru")) {
            val configuration = Configuration(context.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            }
            val localized = context.createConfigurationContext(configuration)
            assertEquals(details.getValue(language), localized.getString(R.string.settings_layout_export_detail))
            assertEquals(shortcuts.getValue(language), localized.getString(R.string.layout_restore_legacy_shortcuts))
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var expected: String
            scenario.onActivity { activity ->
                val language = activity.resources.configuration.locales[0].language
                expected = details.getValue(if (language == "ru") "ru" else "en")
            }
            composeGridFixture(
                scenario,
                grid = mutableStateOf<GridCanvas?>(null),
                searchTarget = R.string.settings_layout_export,
            ) { GridResizeResult.APPLIED }
            assertTrue("The rendered export detail should disclose backup limits", until {
                automation.freshGridRoot()?.findVisible { it.text?.toString() == expected } != null
            })
            val exportLabel = context.getString(R.string.settings_layout_export)
            val export = requireNotNull(reveal(automation, maxAttempts = 24) {
                automation.freshGridRoot()?.findVisibleClickableLabel(exportLabel)
            })
            assertTrue(export.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val disclosure = context.getString(R.string.layout_export_photo_disclosure)
            assertTrue("Disclosure must appear before the file picker", until {
                automation.freshGridRoot()?.findVisible { it.text?.toString() == disclosure } != null
            })
            val cancel = context.getString(R.string.settings_workspace_grid_cancel)
            assertTrue(requireNotNull(automation.freshGridRoot()?.findVisibleClickableLabel(cancel))
                .performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { automation.freshGridRoot()?.findVisible { it.text?.toString() == disclosure } == null })
        }
    }

    @Test
    fun queryAndMatchingRowsSurviveRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val query = instrumentation.targetContext.getString(R.string.settings_theme)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            fun editor() = automation.rootInActiveWindow?.findVisible { it.isEditable }
            assertTrue(until { editor() != null })
            assertTrue(editor()!!.setQuery(query))
            requireNotNull(reveal(automation, maxAttempts = 32) {
                automation.freshGridRoot()?.findVisibleClickableLabel(query)
            })
            fun showsMatch() = editor()?.text?.toString() == query &&
                automation.freshGridRoot()?.findVisibleClickableLabel(query) != null

            assertTrue(until { showsMatch() })
            scenario.recreate()
            assertTrue("Recreation should retain the query and its result", until { showsMatch() })
        }
    }

    @Test
    fun equivalentSearchQueriesKeepTheTypedTextAndOpenTheCorrectSetting() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var query: String
            lateinit var theme: String
            lateinit var appearance: String
            lateinit var highlight: String
            scenario.onActivity { activity ->
                query = if (activity.resources.configuration.locales[0].language == "ru") {
                    "темная\u00a0  тема"
                } else {
                    "dark\u00a0  theme"
                }
                theme = activity.getString(R.string.settings_theme)
                appearance = activity.getString(R.string.settings_appearance)
                highlight = activity.getString(R.string.settings_search_match)
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun editor() = find { it.isEditable }
            fun result() = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == theme } == true }

            assertTrue(until { editor() != null })
            assertTrue(editor()!!.setQuery(query))
            assertTrue("The editor should preserve the typed query", until { editor()?.text?.toString() == query })
            val resultNode = requireNotNull(reveal(automation, maxAttempts = 32) { result() }) {
                "Missing result for query=$query\n${automation.visibleFixtureTree()}"
            }
            val card = generateSequence(resultNode) { it.parent }.first { it.isClickable }
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The result should open Appearance and highlight Theme", until {
                find { it.text?.toString() == appearance } != null &&
                    find { it.text?.toString() == highlight } != null
            })
        }
    }

    @Test
    fun highlightedResultSurvivesRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val query = instrumentation.targetContext.getString(R.string.settings_theme)
        val highlight = instrumentation.targetContext.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            fun result() = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == query } == true }
            fun isHighlighted() = find { it.text?.toString() == highlight } != null

            assertTrue(until { find { it.isEditable } != null })
            assertTrue(find { it.isEditable }!!.setQuery(query))
            requireNotNull(reveal(automation, maxAttempts = 32) { result() })
            val card = generateSequence(result()) { it.parent }.first { it.isClickable }
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Opening the result should highlight the matching setting", until { isHighlighted() })
            scenario.recreate()
            assertTrue("Recreation should retain the highlighted setting", until { isHighlighted() })
        }
    }

    @Test
    fun notificationResultsOpenAndHighlightTheirControls() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        for (resource in listOf(R.string.settings_notification_dots, R.string.settings_notification_access)) {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                lateinit var title: String
                lateinit var drawerPage: String
                lateinit var highlight: String
                scenario.onActivity { activity ->
                    title = activity.getString(resource)
                    drawerPage = activity.getString(R.string.settings_app_drawer)
                    highlight = activity.getString(R.string.settings_search_match)
                }
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                    automation.rootInActiveWindow?.findVisible(predicate)
                fun result() = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == title } == true }

                assertTrue(until { find { it.isEditable }?.setQuery(title) == true })
                requireNotNull(reveal(automation, maxAttempts = 32) { result() })
                val card = generateSequence(result()) { it.parent }.first { it.isClickable }
                assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("The result should open the drawer page and highlight $title", until {
                    find { it.text?.toString() == drawerPage } != null &&
                        result() != null && find { it.text?.toString() == highlight } != null
                })
                scenario.recreate()
                assertTrue("Recreation should retain the highlighted $title", until {
                    result() != null && find { it.text?.toString() == highlight } != null
                })
            }
        }
    }

    @Test
    fun badgePermissionRequestSurvivesCancellationAndRecreationWithoutGrantingAccess() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("notification_dots_enabled", "badge_popup_content")
        val saved = raw.all.filterKeys { it in keys }
        val systemListenersBefore = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        NotificationBadges.init(context)
        val oldEnabled = NotificationBadges.enabled
        val oldPopup = NotificationBadges.popupContent
        val oldRefresh = NotificationBadges.refresh
        val access = AtomicBoolean(false)
        val rejectDetail = AtomicBoolean(false)
        val attempts = CopyOnWriteArrayList<Intent>()
        val detailAction = Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS
        val listAction = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != detailAction && intent.action != listAction) return null
                attempts.add(Intent(intent))
                if (intent.action == detailAction && rejectDetail.get()) throw ActivityNotFoundException()
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            instrumentation.runOnMainSync {
                NotificationBadges.refresh = null
                NotificationBadges.enabled = false
                NotificationBadges.popupContent = true
                NotificationBadges.clear()
            }
            val serial = context.getSystemService(UserManager::class.java)
                .getSerialNumberForUser(Process.myUserHandle())
            assertTrue(serial >= 0)
            val key = AppKey("qa.permission.denied", "Main", serial)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/notification-badges"))
                .setClass(context, SettingsActivity::class.java)
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun installAccessCheck() {
                    scenario.onActivity { it.notificationListenerAccessCheck = { access.get() } }
                    scenario.moveToState(Lifecycle.State.CREATED)
                    scenario.moveToState(Lifecycle.State.RESUMED)
                }
                installAccessCheck()
                val masterLabel = context.getString(R.string.settings_notification_dots)
                val warningLabel = context.getString(R.string.settings_notification_permission_required)
                fun root() = automation.freshGridRoot()
                fun master() = root()?.findVisibleClickableLabel(masterLabel)?.takeIf { it.isCheckable }
                fun warning() = root()?.findVisible {
                    it.isClickable && it.contentDescription?.toString()?.contains(warningLabel) == true
                }
                fun click(node: AccessibilityNodeInfo?) {
                    assertTrue(requireNotNull(node).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                assertTrue(until { master()?.isChecked == false })
                assertNull(warning())
                assertTrue(attempts.isEmpty())

                instrumentation.runOnMainSync {
                    NotificationBadges.replace(mapOf(
                        (key.packageName to serial) to BadgeData(1, popups = listOf(BadgePopup("Private", "Secret"))),
                    ))
                }
                click(master())
                val requested = until { attempts.size == 1 && master()?.isChecked == true && warning() != null }
                assertTrue(if (requested) "" else "Permission request did not settle: actions=${attempts.map { it.action }}, enabled=${NotificationBadges.enabled}, masterChecked=${master()?.isChecked}, warning=${warning()}\n${automation.visibleFixtureTree()}", requested)
                assertTrue(NotificationBadges.enabled)
                assertNull("Enabling without access must not reveal a stale badge", NotificationBadges.badge(key))
                assertTrue("Enabling without access must not reveal stale popup content",
                    NotificationBadges.popupNotifications(key).isEmpty())
                val expectedAction = if (Build.VERSION.SDK_INT >= 30) detailAction else listAction
                assertEquals(expectedAction, attempts[0].action)
                if (Build.VERSION.SDK_INT >= 30) {
                    assertEquals(ComponentName(context, VesnaNotificationListener::class.java).flattenToString(),
                        attempts[0].getStringExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME))
                }

                installAccessCheck()
                assertTrue("Returning from cancelled access must keep the switch on and warning visible",
                    until { master()?.isChecked == true && warning() != null })
                assertEquals("Returning from cancelled access must not reopen system settings", 1, attempts.size)
                scenario.recreate()
                installAccessCheck()
                assertTrue("Cancelling access must leave the persisted switch on with the warning",
                    until { master()?.isChecked == true && warning() != null })
                assertEquals("Recreation must not reopen system settings", 1, attempts.size)
                val warningBounds = Rect().also(requireNotNull(warning())::getBoundsInScreen)
                val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                assertTrue(warningBounds.width() >= minimum && warningBounds.height() >= minimum)
                click(warning())
                assertTrue(until { attempts.size == 2 })
                assertEquals(expectedAction, attempts[1].action)

                if (Build.VERSION.SDK_INT >= 30) {
                    rejectDetail.set(true)
                    click(warning())
                    assertTrue(until { attempts.size == 4 })
                    assertEquals(detailAction, attempts[2].action)
                    assertEquals(listAction, attempts[3].action)
                    rejectDetail.set(false)
                }
                val previousAttempts = attempts.size
                access.set(true)
                installAccessCheck()
                assertTrue(until { master()?.isChecked == true && warning() == null })
                click(master())
                assertTrue(until { master()?.isChecked == false && warning() == null })
                click(master())
                assertTrue(until { master()?.isChecked == true && warning() == null })
                assertEquals("Already granted access must not relaunch settings", previousAttempts, attempts.size)

                access.set(false)
                installAccessCheck()
                assertTrue(until { master()?.isChecked == true && warning() != null })
                click(master())
                assertTrue(until { master()?.isChecked == false && warning() == null })
                assertEquals(previousAttempts, attempts.size)
                assertEquals("The test must not grant notification access",
                    systemListenersBefore,
                    Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners"))
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            instrumentation.runOnMainSync {
                NotificationBadges.refresh = null
                NotificationBadges.enabled = oldEnabled
                NotificationBadges.popupContent = oldPopup
                NotificationBadges.clear()
            }
            try {
                restoreSettingsValues(raw, keys, saved)
            } finally {
                instrumentation.runOnMainSync {
                    NotificationBadges.refresh = oldRefresh
                    oldRefresh?.invoke()
                }
            }
        }
    }

    @Test
    fun badgePermissionWarningRemainsAccessibleAtLargeTextInDarkRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val enabled = mutableStateOf(true)
        val access = mutableStateOf(false)
        val accessCalls = AtomicInteger()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(
                scenario, grid = mutableStateOf(null), height = mutableStateOf(520.dp),
                width = 260.dp, fontScale = 2f, page = SettingsPage.NOTIFICATION_BADGES,
                direction = LayoutDirection.Rtl, dark = true,
                badgeEnabled = enabled, badgeAccessGranted = access,
                onBadgeAccess = { accessCalls.incrementAndGet() },
            ) { GridResizeResult.APPLIED }
            hideFixtureIme(scenario)
            val title = context.getString(R.string.settings_notification_permission_required)
            val detail = context.getString(R.string.settings_notification_access_needed)
            fun root() = automation.freshGridRoot()
            fun warning() = root()?.findVisible {
                it.isClickable && it.contentDescription?.toString()?.contains(title) == true
            }
            val master = context.getString(R.string.settings_notification_dots)
            assertTrue(until { root()?.findVisibleClickableLabel(master)?.isCheckable == true })
            val target = requireNotNull(reveal(automation, maxAttempts = 32) { warning() }) {
                automation.visibleFixtureTree()
            }
            val bounds = Rect().also(target::getBoundsInScreen)
            val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
            assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
            assertTrue(target.contentDescription.toString().contains(detail))
            assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(1, accessCalls.get())

            instrumentation.runOnMainSync { access.value = true }
            assertTrue(until { warning() == null })
            instrumentation.runOnMainSync {
                access.value = false
                enabled.value = false
            }
            assertTrue(until { warning() == null })
            val toggle = requireNotNull(reveal(automation, forward = false, maxAttempts = 32) {
                root()?.findVisibleClickableLabel(master)?.takeIf { it.isCheckable }
            })
            assertTrue(toggle.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { enabled.value && accessCalls.get() == 2 && warning() != null })
        }
    }

    @Test
    fun badgeControlsRemainUsableInLightAndDarkRtlWithLargeText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        NotificationBadges.init(context)
        val oldStyle = NotificationBadges.style
        val oldSize = NotificationBadges.size
        val oldPosition = NotificationBadges.position
        val oldImages = NotificationBadges.dynamicImages
        val oldPopup = NotificationBadges.popupContent
        val oldRefresh = NotificationBadges.refresh
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("badge_style", "badge_size", "badge_position", "badge_dynamic_images", "badge_popup_content")
        val saved = stored.all.filterKeys { it in keys }
        try {
            for ((direction, scale, dark) in listOf(
                Triple(LayoutDirection.Ltr, 1f, false),
                Triple(LayoutDirection.Rtl, 2f, true),
            )) {
                instrumentation.runOnMainSync {
                    NotificationBadges.refresh = null
                    NotificationBadges.style = BadgeStyle.DYNAMIC
                    NotificationBadges.size = BadgeSize.SMALL
                    NotificationBadges.position = BadgePosition.TOP_RIGHT
                    NotificationBadges.dynamicImages = false
                    NotificationBadges.popupContent = false
                }
                val accessCalls = AtomicInteger()
                val testCalls = AtomicInteger()
                ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                    composeGridFixture(
                        scenario, grid = mutableStateOf(null), height = mutableStateOf(520.dp),
                        width = if (dark) 260.dp else 360.dp, fontScale = scale,
                        page = SettingsPage.NOTIFICATION_BADGES, direction = direction, dark = dark,
                        onBadgeAccess = { accessCalls.incrementAndGet() },
                        onBadgeTest = { testCalls.incrementAndGet() },
                    ) { GridResizeResult.APPLIED }
                    hideFixtureIme(scenario)
                    val minimum = (48 * context.resources.displayMetrics.density).roundToInt() - 1
                    val positions = listOf(
                        R.string.settings_badge_top_left,
                        R.string.settings_badge_top_right,
                        R.string.settings_badge_bottom_left,
                        R.string.settings_badge_bottom_right,
                    )
                    fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
                    fun position(id: Int) = automation.freshGridRoot()?.findVisible {
                        it.contentDescription?.toString() == context.getString(id) &&
                            bounds(it).width() >= minimum && bounds(it).height() >= minimum
                    }
                    requireNotNull(reveal(automation, maxAttempts = 32) {
                        positions.mapNotNull(::position).takeIf { it.size == positions.size }?.lastOrNull()
                    }) { "All four 48dp badge positions must be visible\n${automation.visibleFixtureTree()}" }
                    val controls = positions.map { requireNotNull(position(it)) }
                    val rectangles = controls.map(::bounds)
                    assertTrue(controls.all { it.isCheckable })
                    assertTrue(controls[1].isChecked)
                    assertTrue(rectangles[0].centerX() < rectangles[1].centerX())
                    assertTrue(rectangles[2].centerX() < rectangles[3].centerX())
                    assertTrue(rectangles[0].centerY() < rectangles[2].centerY())
                    assertTrue(rectangles[1].centerY() < rectangles[3].centerY())
                    for ((id, selected) in listOf(
                        R.string.settings_badge_bottom_left to BadgePosition.BOTTOM_LEFT,
                        R.string.settings_badge_top_left to BadgePosition.TOP_LEFT,
                        R.string.settings_badge_top_right to BadgePosition.TOP_RIGHT,
                        R.string.settings_badge_bottom_right to BadgePosition.BOTTOM_RIGHT,
                        R.string.settings_badge_bottom_left to BadgePosition.BOTTOM_LEFT,
                    )) {
                        val control = requireNotNull(position(id))
                        assertFalse(control.isChecked)
                        assertTrue(control.isClickable)
                        assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        assertTrue(until { NotificationBadges.position == selected && position(id)?.isChecked == true })
                    }

                    fun clickLabel(id: Int) {
                        val label = context.getString(id)
                        val node = requireNotNull(reveal(automation, maxAttempts = 32) {
                            automation.freshGridRoot()?.findVisibleClickableLabel(label)?.takeIf {
                                bounds(it).width() >= minimum && bounds(it).height() >= minimum
                            }
                        })
                        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    }
                    clickLabel(R.string.settings_badge_large)
                    assertTrue(until { NotificationBadges.size == BadgeSize.LARGE })
                    clickLabel(R.string.settings_badge_popup)
                    clickLabel(R.string.settings_badge_popup_disclosure_enable)
                    assertTrue(until { NotificationBadges.popupContent && NotificationBadges.popupContentAllowed })
                    clickLabel(R.string.settings_badge_test)
                    assertEquals(1, testCalls.get())
                    clickLabel(R.string.feed_more)
                    clickLabel(R.string.settings_badge_images)
                    assertTrue(until { NotificationBadges.dynamicImages })
                    clickLabel(R.string.settings_notification_access)
                    assertEquals(1, accessCalls.get())
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                NotificationBadges.refresh = null
                NotificationBadges.style = oldStyle
                NotificationBadges.size = oldSize
                NotificationBadges.position = oldPosition
                NotificationBadges.dynamicImages = oldImages
                NotificationBadges.popupContent = oldPopup
            }
            try {
                restoreSettingsValues(stored, keys, saved)
            } finally {
                instrumentation.runOnMainSync { NotificationBadges.refresh = oldRefresh }
            }
        }
    }

    @Test
    fun badgeImageSearchRevealsItsGroupedControl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val label = context.getString(R.string.settings_badge_images)
        val highlight = context.getString(R.string.settings_search_match)
        ActivityScenario.launch(SettingsActivity::class.java).use {
            fun root() = automation.freshGridRoot()
            fun result() = root()?.findVisibleClickableLabel(label)
            assertTrue(until { root()?.findVisible { it.isEditable }?.setQuery(label) == true })
            requireNotNull(reveal(automation, maxAttempts = 32) { result() })
            assertTrue(requireNotNull(result()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val opened = until {
                root()?.findVisible { it.text?.toString() == context.getString(R.string.settings_notification_badges) } != null &&
                    root()?.findVisible { it.text?.toString() == highlight } != null &&
                    root()?.findVisibleClickableLabel(label) != null
            }
            assertTrue("Search must open and highlight the image setting without expanding it manually\n${automation.visibleFixtureTree()}", opened)
        }
    }

    @Test
    fun badgePagePersistsTheSelectedStyleSizeAndPosition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        NotificationBadges.init(context)
        val previousStyle = NotificationBadges.style
        val previousSize = NotificationBadges.size
        val previousPosition = NotificationBadges.position
        val previousImages = NotificationBadges.dynamicImages
        val previousPopup = NotificationBadges.popupContent
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val badgeKeys = listOf("badge_style", "badge_size", "badge_position")
        val saved = stored.all.filterKeys { it in badgeKeys }
        try {
            instrumentation.runOnMainSync {
                NotificationBadges.style = BadgeStyle.DYNAMIC
                NotificationBadges.size = BadgeSize.SMALL
                NotificationBadges.position = BadgePosition.TOP_RIGHT
            }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/notification-badges"))
                .setClass(context, SettingsActivity::class.java)
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                    automation.freshGridRoot()?.findVisible(predicate)
                fun clickable(text: String) = find { it.text?.lineSequence()?.any { line -> line == text } == true }
                    ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                val chooseStyle = context.getString(R.string.settings_badge_style)
                val dynamic = context.getString(R.string.settings_badge_dynamic)
                val dots = context.getString(R.string.settings_badge_dots)
                val cancel = context.getString(R.string.settings_workspace_grid_cancel)
                val ok = context.getString(R.string.drawer_groups_ok)
                val numeric = context.getString(R.string.settings_badge_numeric)
                val large = context.getString(R.string.settings_badge_large)
                val bottomLeft = context.getString(R.string.settings_badge_bottom_left)
                assertTrue(until { clickable(chooseStyle)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { automation.settingsChoice(dynamic)?.isChecked == true })
                assertTrue(until { automation.settingsChoice(numeric)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { automation.settingsChoice(numeric)?.isChecked == true })
                assertEquals(BadgeStyle.DYNAMIC, NotificationBadges.style)
                assertEquals(BadgeStyle.DYNAMIC.name, stored.getString("badge_style", null))
                scenario.recreate()
                assertTrue("The uncommitted selection must survive recreation", until {
                    automation.settingsChoice(numeric)?.isChecked == true
                })
                assertEquals(BadgeStyle.DYNAMIC, NotificationBadges.style)
                assertEquals(BadgeStyle.DYNAMIC.name, stored.getString("badge_style", null))
                assertTrue(until { clickable(cancel)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { clickable(chooseStyle) != null })
                assertEquals(BadgeStyle.DYNAMIC, NotificationBadges.style)
                assertEquals(BadgeStyle.DYNAMIC.name, stored.getString("badge_style", null))

                assertTrue(until { clickable(chooseStyle)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { automation.settingsChoice(dynamic)?.isChecked == true })
                assertTrue(until { automation.settingsChoice(dots)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue(until { clickable(chooseStyle) != null })
                assertEquals(BadgeStyle.DYNAMIC, NotificationBadges.style)
                assertEquals(BadgeStyle.DYNAMIC.name, stored.getString("badge_style", null))

                assertTrue(until { clickable(chooseStyle)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { automation.settingsChoice(numeric)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { automation.settingsChoice(numeric)?.isChecked == true })
                scenario.recreate()
                assertTrue("The dialog must restore its uncommitted selection", until {
                    automation.settingsChoice(numeric)?.isChecked == true
                })
                assertEquals(BadgeStyle.DYNAMIC, NotificationBadges.style)
                assertEquals(BadgeStyle.DYNAMIC.name, stored.getString("badge_style", null))
                assertTrue(until { clickable(ok)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { NotificationBadges.style == BadgeStyle.NUMERIC })
                assertEquals(BadgeStyle.NUMERIC.name, stored.getString("badge_style", null))
                assertEquals(previousImages, NotificationBadges.dynamicImages)
                assertEquals(previousPopup, NotificationBadges.popupContent)
                assertTrue(until { clickable(large)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until {
                    find { it.contentDescription?.toString() == bottomLeft }
                        ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertEquals(BadgeSize.LARGE, NotificationBadges.size)
                assertEquals(BadgePosition.BOTTOM_LEFT, NotificationBadges.position)
                scenario.recreate()
                assertTrue(until { find { it.text?.lineSequence()?.any { line -> line == numeric } == true } != null })
                assertEquals(BadgeStyle.NUMERIC, NotificationBadges.style)
                assertEquals(BadgeSize.LARGE, NotificationBadges.size)
                assertEquals(BadgePosition.BOTTOM_LEFT, NotificationBadges.position)
                assertTrue(until { clickable(chooseStyle)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue("The saved style must be selected when the dialog reopens", until {
                    automation.settingsChoice(numeric)?.isChecked == true
                })
                assertTrue(until { clickable(cancel)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until {
                    var focused = false
                    scenario.onActivity { activity -> focused = activity.window.decorView.hasWindowFocus() }
                    automation.settingsChoice(numeric) == null && clickable(chooseStyle) != null && focused
                })
            }
        } finally {
            instrumentation.runOnMainSync {
                NotificationBadges.style = previousStyle
                NotificationBadges.size = previousSize
                NotificationBadges.position = previousPosition
            }
            restoreSettingsValues(stored, badgeKeys, saved)
        }
    }

    @Test
    fun circleIndicatorCanBeFoundInSettingsSearch() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var title: String
            lateinit var circle: String
            scenario.onActivity {
                title = it.getString(R.string.settings_page_indicator)
                circle = it.getString(R.string.settings_page_indicator_circle)
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            fun result() = automation.freshGridRoot()?.findVisibleClickableLabel(title)
            assertTrue(until { find { it.isEditable } != null })
            assertTrue(requireNotNull(find { it.isEditable }).setQuery(circle))
            requireNotNull(reveal(automation, maxAttempts = 32) { result() })
            assertTrue(requireNotNull(result()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            fun selector() = find { it.contentDescription?.toString() == title && it.isClickable }
            assertTrue("The search result must reveal its selector", until { selector() != null })
            scenario.recreate()
            assertTrue("The selector must remain visible after recreation", until { selector() != null })
            assertTrue(requireNotNull(selector()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Circle must be available in the selector", until {
                find { it.contentDescription?.toString() == circle && it.isClickable } != null
            })
        }
    }

    @Test
    fun folderDirectoryAndPagingSearchOpenTheFolderSettingsPage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        lateinit var folders: String
        lateinit var paging: String
        lateinit var direction: String
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                folders = activity.getString(R.string.settings_directory_folders)
                paging = activity.getString(R.string.settings_folder_paging)
                direction = activity.getString(R.string.folder_scroll_direction)
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun clickable(label: String) = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == label } == true }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            assertTrue(until { find { it.isEditable } != null })
            val row = reveal(automation) { clickable(folders) }
            assertTrue("Folders must be reachable in the directory", row != null)
            assertTrue(row!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == folders } != null && find { it.isEditable } == null })
            assertTrue("Folders must open its own settings", reveal(automation) {
                find { it.contentDescription?.toString() == direction && it.isClickable }
            } != null)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { find { it.isEditable } != null })
            assertTrue(find { it.isEditable }!!.setQuery(paging))
            requireNotNull(reveal(automation, maxAttempts = 32) { clickable(paging) })
            assertTrue(clickable(paging)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == folders } != null && find { it.isEditable } == null })
            assertTrue("Folder paging search must open Folders", reveal(automation) {
                find { it.contentDescription?.toString() == direction && it.isClickable }
            } != null)
        }
    }

    @Test
    fun keyboardOptionIsFoundFromSearchAndHighlightedOnTheDrawerPage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        // Read the strings from the activity so a per-app locale, such as Russian, is honored.
        lateinit var title: String
        lateinit var detail: String
        lateinit var highlight: String
        var query = "keyboard"
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                title = activity.getString(R.string.settings_drawer_show_keyboard)
                detail = activity.getString(R.string.settings_drawer_show_keyboard_detail)
                highlight = activity.getString(R.string.settings_search_match)
                if (activity.resources.configuration.locales[0].language == "ru") query = "клавиатур"
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            fun editor() = find { it.isEditable }
            fun result() = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == title } == true }

            assertTrue(until { editor() != null })
            assertTrue(editor()!!.setQuery(query))
            requireNotNull(reveal(automation, maxAttempts = 32) { result() })
            val card = generateSequence(result()) { it.parent }.first { it.isClickable }
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The result should open the app drawer page and highlight its switch", until {
                find { it.text?.toString() == detail } != null && find { it.text?.toString() == highlight } != null
            })
        }
    }

    @Test
    fun iconSizeSettingsAreFoundFromSearchAndOpenTheHomeScreenSlider() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        lateinit var homeSize: String
        lateinit var dockSize: String
        lateinit var drawerSize: String
        lateinit var matchHome: String
        lateinit var homePage: String
        var query = "icon size"
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                homeSize = activity.getString(R.string.settings_home_icon_size)
                dockSize = activity.getString(R.string.settings_dock_icon_size)
                drawerSize = activity.getString(R.string.settings_drawer_icon_size)
                matchHome = activity.getString(R.string.settings_drawer_follow_home)
                homePage = activity.getString(R.string.settings_home_screen)
                if (activity.resources.configuration.locales[0].language == "ru") query = "значк"
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            fun editor() = find { it.isEditable }
            fun result(title: String) = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == title } == true }

            assertTrue(until { editor() != null })
            assertTrue(editor()!!.setQuery(query))
            for (title in listOf(homeSize, dockSize, matchHome, drawerSize)) {
                requireNotNull(reveal(automation, maxAttempts = 32) { result(title) })
            }
            val homeResult = requireNotNull(reveal(automation, forward = false, maxAttempts = 32) { result(homeSize) })
            val card = generateSequence(homeResult) { it.parent }.first { it.isClickable }
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The Home size should open the Home screen page at its slider", until {
                find { it.text?.toString() == homePage } != null && find { it.rangeInfo != null } != null
            })
        }
    }

    @Test
    fun settingsDirectoryKeepsScrollPositionAfterRestoration() {
        verifyRestoredScroll(SettingsPage.ROOT, target = null, anchor = R.string.settings_about_detail)
    }

    @Test
    fun highlightedPageKeepsTheReadersPositionAfterRestoration() {
        verifyRestoredScroll(SettingsPage.APPEARANCE, target = R.string.settings_theme, anchor = R.string.settings_show_app_names_detail)
    }

    @Test
    fun iconShapeIsFoundFromSearchAndOpensTheAppearanceChoices() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        lateinit var title: String
        lateinit var pageTitle: String
        lateinit var square: String
        var query = "shape"
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                title = activity.getString(R.string.settings_icon_shape)
                pageTitle = activity.getString(R.string.settings_icon_style)
                square = activity.getString(R.string.settings_icon_shape_rounded_square)
                if (activity.resources.configuration.locales[0].language == "ru") query = "форм"
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            fun editor() = find { it.isEditable }
            fun result() = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == title } == true }

            assertTrue(until { editor() != null })
            assertTrue(editor()!!.setQuery(query))
            requireNotNull(reveal(automation, maxAttempts = 32) { result() })
            val card = generateSequence(result()) { it.parent }.first { it.isClickable }
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The icon style page should show the shape choices", until {
                find { it.text?.toString() == pageTitle } != null &&
                    find { it.text?.toString() == title } != null &&
                    find { it.text?.toString() == square } != null
            })
        }
    }

    @Test
    fun iconPackIsFoundFromSearchAndShowsTheSystemChoice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        lateinit var title: String
        lateinit var theme: String
        lateinit var system: String
        var query = "pack"
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                title = activity.getString(R.string.settings_icon_pack)
                theme = activity.getString(R.string.settings_icon_theme)
                system = activity.getString(R.string.settings_icon_pack_system)
                if (activity.resources.configuration.locales[0].language == "ru") query = "набор"
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.rootInActiveWindow?.findVisible(predicate)
            fun editor() = find { it.isEditable }
            fun result() = find { !it.isEditable && it.text?.lineSequence()?.any { line -> line == title } == true }

            assertTrue(until { editor() != null })
            assertTrue(editor()!!.setQuery(query))
            requireNotNull(reveal(automation, maxAttempts = 32) { result() })
            val card = generateSequence(result()) { it.parent }.first { it.isClickable }
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The result should open the icon theme control", until {
                find { it.text?.toString() == theme } != null
            })
            val themeControl = generateSequence(find { it.text?.toString() == theme }) { it.parent }
                .first { it.isClickable }
            assertTrue(themeControl.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The icon theme picker should offer System artwork", until {
                find { it.text?.toString() == system } != null
            })
        }
    }

    @Test
    fun iconStyleDeepLinkAndAppearanceRowKeepTheirBackPath() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/appearance/icon-style"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
        val appearanceIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/appearance"))
        assertTrue(intent.resolveActivity(context.packageManager) != null)
        assertEquals(SettingsPage.ICON_STYLE, SettingsPage.fromIntent(intent))
        assertEquals(SettingsPage.APPEARANCE, SettingsPage.fromIntent(appearanceIntent))
        val childTitle = context.getString(R.string.settings_icon_style)
        val appearanceTitle = context.getString(R.string.settings_appearance)
        val backLabel = context.getString(R.string.settings_style_back)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun back() = find { it.contentDescription?.toString() == backLabel || it.text?.toString() == backLabel }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            fun row() = find { it.text?.toString() == childTitle }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            assertTrue(until { find { it.text?.toString() == childTitle } != null && back() != null })
            scenario.recreate()
            assertTrue(until { find { it.text?.toString() == childTitle } != null && back() != null })
            assertTrue(requireNotNull(back()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == appearanceTitle } != null && row() != null })
            assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == childTitle } != null && back() != null })
            assertTrue(requireNotNull(back()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == appearanceTitle } != null })
        }
    }

    @Test
    fun iconStyleShapeSelectionIsAccessibleAndSurvivesRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val key = AppearancePreferences.ICON_SHAPE
        val saved = stored.all.filterKeys { it == key }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/appearance/icon-style"))
            .setClass(context, SettingsActivity::class.java)
        val title = context.getString(R.string.icon_shape_squircle)
        val pageTitle = context.getString(R.string.settings_icon_style)
        try {
            assertTrue(stored.edit().putString(key, IconShapeMode.SYSTEM.preferenceValue).commit())
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun control() = automation.settingsChoice(title)
                assertTrue(until { automation.freshGridRoot()?.findVisible { it.text?.toString() == pageTitle } != null })
                assertTrue(until { control() != null || automation.freshGridRoot()?.findVisible { it.isScrollable } != null })
                val choice = requireNotNull(reveal(automation) { control() })
                assertTrue(choice.isCheckable)
                assertTrue(choice.isClickable)
                assertTrue(choice.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { stored.getString(key, null) == "squircle" })
                scenario.recreate()
                assertTrue(until { automation.freshGridRoot()?.findVisible { it.text?.toString() == pageTitle } != null })
                assertTrue(until { control() != null || automation.freshGridRoot()?.findVisible { it.isScrollable } != null })
                val restored = requireNotNull(reveal(automation) { control() })
                assertTrue(restored.isChecked || restored.isSelected)
                assertEquals("squircle", stored.getString(key, null))
                val moreTitle = context.getString(R.string.icon_shape_more)
                val more = requireNotNull(reveal(automation) {
                    automation.freshGridRoot()?.findVisible { it.text?.toString() == moreTitle }
                        ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                })
                assertTrue(more.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val systemTitle = context.getString(R.string.settings_icon_shape_system)
                assertTrue(until { automation.freshGridRoot()?.findVisible { it.text?.toString() == systemTitle } != null })
                val system = requireNotNull(reveal(automation) { automation.settingsChoice(systemTitle) })
                assertTrue(system.isClickable)
                assertTrue(system.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { stored.getString(key, null) == IconShapeMode.SYSTEM.preferenceValue })
                assertEquals(IconShapeMode.SYSTEM, AppearancePreferences(context).iconShape)
            }
        } finally {
            restoreSettingsValues(stored, listOf(key), saved)
        }
    }

    @Test
    fun iconShapeChoicesRemainUsableInRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val selected = mutableStateOf(IconShapeMode.ROUND)
        val custom = mutableStateOf(CustomIconShape())
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            IconShapePicker(shape = selected.value, custom = custom.value, onSelect = { selected.value = it }, onCustomChange = { custom.value = it })
                        }
                    }
                }
            }
            fun choice(label: String) = automation.settingsChoice(label)
            assertTrue(until {
                choice(context.getString(R.string.icon_shape_round)) != null &&
                    choice(context.getString(R.string.icon_shape_squircle)) != null
            })
            val round = requireNotNull(reveal(automation) { choice(context.getString(R.string.icon_shape_round)) })
            val squircle = requireNotNull(reveal(automation) { choice(context.getString(R.string.icon_shape_squircle)) })
            val roundBounds = Rect().also(round::getBoundsInScreen)
            val squircleBounds = Rect().also(squircle::getBoundsInScreen)
            assertTrue(roundBounds.width() > 0 && roundBounds.height() > 0)
            assertTrue(squircleBounds.width() > 0 && squircleBounds.height() > 0)
            assertTrue(roundBounds.centerX() > squircleBounds.centerX())
            assertTrue(round.isChecked || round.isSelected)
            assertFalse(squircle.isChecked || squircle.isSelected)
            assertTrue(squircle.isClickable)
            assertTrue(squircle.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val squircleLabel = context.getString(R.string.icon_shape_squircle)
            assertTrue(until {
                selected.value == IconShapeMode.SQUIRCLE &&
                    choice(squircleLabel)?.let { it.isChecked || it.isSelected } == true
            })
        }
    }

    @Test
    fun selectedCustomShapeCanReopenItsEditorWithAccessibility() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val customLabel = context.getString(R.string.icon_shape_custom)
        val cornerLabel = context.getString(R.string.icon_corner_top_left)
        val okLabel = context.getString(android.R.string.ok)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        IconShapePicker(shape = IconShapeMode.CUSTOM, custom = CustomIconShape(), onSelect = {}, onCustomChange = {})
                    }
                }
            }
            fun custom() = automation.settingsChoice(customLabel)
            fun corner() = automation.freshGridRoot()?.findVisible { it.text?.toString()?.startsWith(cornerLabel) == true }
            fun ok() = automation.freshGridRoot()?.findVisible { it.text?.toString() == okLabel }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            assertTrue(until { custom()?.let { (it.isChecked || it.isSelected) && it.isClickable } == true })
            val selected = requireNotNull(custom())
            assertTrue(selected.isChecked || selected.isSelected)
            assertTrue(selected.isClickable)
            repeat(2) {
                assertTrue(requireNotNull(custom()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { corner() != null })
                assertTrue(until { ok() != null })
                assertTrue(requireNotNull(ok()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { corner() == null })
            }
        }
    }

    @Test
    fun iconStyleFromStyleTabReturnsToStyleTab() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val styleTab = context.getString(R.string.settings_tab_style)
        val iconStyle = context.getString(R.string.settings_icon_style)
        val backLabel = context.getString(R.string.settings_style_back)
        val styleMode = context.getString(R.string.settings_style_mode)
        ActivityScenario.launch(SettingsActivity::class.java).use {
            fun find(label: String) = automation.freshGridRoot()?.findVisible { node ->
                node.text?.toString() == label || node.contentDescription?.toString() == label
            }
            fun clickable(label: String) = find(label)?.let { node ->
                generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
            }
            assertTrue(until { clickable(styleTab) != null })
            assertTrue(requireNotNull(clickable(styleTab)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find(styleMode) != null })
            val row = requireNotNull(reveal(automation) { clickable(iconStyle) })
            assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { clickable(backLabel) != null })
            assertTrue(requireNotNull(clickable(backLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Returning from icon style should show the Style tab", until { find(styleMode) != null })
        }
    }

    @Test
    fun workspaceGridRowHidesUntilThePersistedGridLoads() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val title = context.getString(R.string.settings_workspace_grid)
        val iconSize = context.getString(R.string.settings_home_icon_size)
        val grid = mutableStateOf<GridCanvas?>(null)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(scenario, grid) { GridResizeResult.APPLIED }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            assertTrue("Home Screen settings should be visible before the grid loads", until { find { it.text?.toString() == iconSize } != null })
            assertTrue("The row must wait for the persisted grid instead of flashing the default", until {
                find { it.text?.toString() == title } == null
            })
            scenario.onActivity { grid.value = GridCanvas.DEFAULT }
            assertTrue("The loaded grid should appear with its localized dimensions", until {
                find { it.text?.toString() == title } != null &&
                    find { it.text?.toString() == gridSummary(context, 4, 5) } != null
            })
        }
    }

    @Test
    fun workspaceGridEditorCancelKeepsTheCurrentGridWithoutResizing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val title = context.getString(R.string.settings_workspace_grid)
        val hint = context.getString(R.string.settings_workspace_grid_editor_hint)
        val apply = context.getString(R.string.settings_workspace_grid_apply)
        val cancel = context.getString(R.string.settings_workspace_grid_cancel)
        val summary = gridSummary(context, 4, 5)
        val grid = mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT)
        val submissions = AtomicInteger(0)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(scenario, grid) { submissions.incrementAndGet(); GridResizeResult.APPLIED }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun clickable(text: String) = find { it.text?.toString() == text }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }

            val row = requireNotNull(reveal(automation, maxAttempts = 32) {
                clickable(title)?.takeIf { Rect().also(it::getBoundsInScreen).height() >= (48 * context.resources.displayMetrics.density).roundToInt() - 1 }
            })
            assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Choosing the row should open the choice editor", until {
                find { it.text?.toString() == hint } != null
            })
            val column = reveal(automation) { clickable("2") }
            assertTrue("The column choices should include 2", column != null)
            assertTrue(column!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val discard = reveal(automation) { clickable(cancel) }
            assertTrue("Cancel should stay reachable while scrolled", discard != null)
            assertTrue(discard!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Cancel should close the editor", reveal(automation, forward = false) { clickable(title) } != null)
            assertTrue("Cancel must not submit a resize", submissions.get() == 0)
            assertTrue("Cancel should keep the current dimensions", reveal(automation, forward = false) {
                find { it.text?.toString() == summary }
            } != null)
        }
    }

    @Test
    fun workspaceGridEditorKeyboardApplyReportsRejectionInPlace() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val title = context.getString(R.string.settings_workspace_grid)
        val hint = context.getString(R.string.settings_workspace_grid_editor_hint)
        val apply = context.getString(R.string.settings_workspace_grid_apply)
        val failure = context.getString(R.string.settings_workspace_grid_too_many_items)
        val summary = gridSummary(context, 4, 5)
        val grid = mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT)
        val submissions = AtomicInteger(0)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(scenario, grid) { submissions.incrementAndGet(); GridResizeResult.TOO_MANY_ITEMS }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun clickable(text: String) = find { it.text?.toString() == text }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }

            val row = requireNotNull(reveal(automation, maxAttempts = 32) {
                clickable(title)?.takeIf { Rect().also(it::getBoundsInScreen).height() >= (48 * context.resources.displayMetrics.density).roundToInt() - 1 }
            })
            assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            val hintVisible = until { find { it.text?.toString() == hint } != null }
            assertTrue(if (hintVisible) "" else "Grid editor hint did not appear\n${automation.visibleFixtureTree()}", hintVisible)
            val button = requireNotNull(reveal(automation) { clickable(apply) }) {
                "Apply should stay reachable in a short viewport"
            }
            assertTrue("Apply should accept input focus", button.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertTrue("Apply should hold input focus before Enter", until { clickable(apply)?.isFocused == true })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            assertTrue("Enter on the focused Apply should submit the draft", until { submissions.get() == 1 })
            // Keyboard focus can scroll Apply below the rejection notice, which precedes it.
            assertTrue("A rejected grid should report in place and leave the editor open", reveal(automation, forward = false) {
                find { it.text?.toString() == failure }
            } != null)
            assertTrue("A rejection must not change the current dimensions",
                reveal(automation, forward = false) {
                    find { it.text?.toString() == summary }
                } != null)
        }
    }

    @Test
    fun workspaceGridApplyGuardsAgainstDuplicateSubmits() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val title = context.getString(R.string.settings_workspace_grid)
        val hint = context.getString(R.string.settings_workspace_grid_editor_hint)
        val apply = context.getString(R.string.settings_workspace_grid_apply)
        val summary = gridSummary(context, 4, 5)
        val grid = mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT)
        val submissions = AtomicInteger(0)
        // The fake suspends (never blocks) on the gate, so the window keeps
        // answering accessibility queries while one resize is in flight.
        val gate = CompletableDeferred<Unit>()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(scenario, grid) {
                submissions.incrementAndGet()
                gate.await()
                GridResizeResult.APPLIED
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun clickable(text: String) = find { it.text?.toString() == text }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }

            assertTrue(until { clickable(title) != null })
            assertTrue(clickable(title)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { find { it.text?.toString() == hint } != null })
            val button = reveal(automation) { clickable(apply) }
            assertTrue(button != null)
            assertTrue(button!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("The resize should start exactly once", until { submissions.get() == 1 })
            assertTrue("Apply should disable while a resize is pending", until {
                clickable(apply)?.isEnabled == false
            })
            gate.complete(Unit)
            assertTrue("A successful resize should close the editor", reveal(automation, forward = false) { clickable(title) } != null)
            assertTrue("A disabled Apply must not submit again", submissions.get() == 1)
            assertTrue("The saved dimensions should remain reachable after Apply", reveal(automation, forward = false) {
                find { it.text?.toString() == summary }
            } != null)
        }
    }

    @Test
    fun subgridCheckboxAppliesAndReopensWithTheSavedValue() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val title = context.getString(R.string.settings_workspace_grid)
        val label = context.getString(R.string.settings_workspace_subgrid)
        val apply = context.getString(R.string.settings_workspace_grid_apply)
        val grid = mutableStateOf<GridCanvas?>(GridCanvas.DEFAULT)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            composeGridFixture(scenario, grid) { requested ->
                grid.value = requested
                GridResizeResult.APPLIED
            }
            fun find(predicate: (AccessibilityNodeInfo) -> Boolean) =
                automation.freshGridRoot()?.findVisible(predicate)
            fun clickable(text: String) = find { it.text?.toString() == text }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
            fun openEditor() {
                val row = requireNotNull(reveal(automation, forward = false) { clickable(title) })
                assertTrue(row.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            }
            fun checkbox(): AccessibilityNodeInfo? = find { it.text?.toString() == label }
                ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isCheckable } }
            fun applyDraft() {
                val button = requireNotNull(reveal(automation) { clickable(apply) })
                assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            }

            openEditor()
            val initial = requireNotNull(reveal(automation) { checkbox() })
            assertFalse(initial.isChecked)
            assertTrue(initial.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            applyDraft()
            assertTrue(until { grid.value?.subgrid == true })

            openEditor()
            val saved = requireNotNull(reveal(automation) { checkbox() })
            assertTrue(saved.isChecked)
            assertTrue(saved.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            applyDraft()
            assertTrue(until { grid.value?.subgrid == false })

            openEditor()
            val reset = requireNotNull(reveal(automation) { checkbox() })
            assertFalse(reset.isChecked)
        }
    }

    @Test
    fun homeLabelOptionsToggleAndSurviveActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val context = instrumentation.targetContext
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(WorkspacePreferences.LABEL_SHADOW, WorkspacePreferences.LABEL_SINGLE_LINE, WorkspacePreferences.LABEL_FONT, "workspace_hide_app_names")
        val saved = raw.all.filterKeys { it in keys }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/home-screen")).setClass(context, SettingsActivity::class.java)
        try {
            raw.edit().remove(WorkspacePreferences.LABEL_SHADOW).remove(WorkspacePreferences.LABEL_SINGLE_LINE)
                .remove(WorkspacePreferences.LABEL_FONT)
                .putBoolean("workspace_hide_app_names", false).commit()
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                val optionsTitle = context.getString(R.string.settings_label_options)
                val shadowTitle = context.getString(R.string.settings_label_shadow)
                val singleTitle = context.getString(R.string.settings_label_single_line)
                fun options() = automation.freshGridRoot()?.findVisible {
                    it.contentDescription?.toString() == optionsTitle
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                assertTrue(until { automation.freshGridRoot()?.findVisible { it.isScrollable } != null })
                val expand = requireNotNull(reveal(automation) { options() })
                assertTrue(expand.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue("Label options should report their expanded state", until {
                    options()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } ==
                        context.getString(R.string.settings_group_expanded)
                })
                val fontTitle = context.getString(R.string.settings_label_font)
                fun fontButton() = automation.freshGridRoot()?.findVisible {
                    it.contentDescription?.toString() == fontTitle
                }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                val fontControl = requireNotNull(reveal(automation) { fontButton() })
                assertTrue(fontControl.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val lightTitle = context.getString(R.string.label_typography_light)
                fun lightChoice() = automation.freshGridRoot()?.findVisible { it.text?.toString() == lightTitle }
                    ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                assertTrue(until { lightChoice() != null })
                assertTrue(requireNotNull(lightChoice()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { WorkspacePreferences(context).labelFont == LabelFont.LIGHT })
                assertTrue("The font menu must close and show the selected font before using label controls", until {
                    fontButton()?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == lightTitle
                })
                for (title in listOf(shadowTitle, singleTitle)) {
                    val minimumHeight = (48 * context.resources.displayMetrics.density).roundToInt()
                    val control = requireNotNull(reveal(automation) {
                        automation.settingsChoice(title)?.takeIf {
                            Rect().also(it::getBoundsInScreen).height() >= minimumHeight
                        }
                    }) { "Could not reveal the full 48dp checkbox: $title" }
                    assertTrue(control.isChecked)
                    assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { automation.settingsChoice(title)?.isChecked == false })
                }
                assertFalse(WorkspacePreferences(context).labelShadow)
                assertFalse(WorkspacePreferences(context).labelSingleLine)
                scenario.recreate()
                automation.waitForIdle(250, 4_000)
                assertEquals(LabelFont.LIGHT, WorkspacePreferences(context).labelFont)
                for ((index, title) in listOf(shadowTitle, singleTitle).withIndex()) {
                    val control = requireNotNull(reveal(automation, forward = index != 0) { automation.settingsChoice(title) })
                    assertFalse(control.isChecked)
                }
                assertFalse(WorkspacePreferences(context).labelShadow)
                assertFalse(WorkspacePreferences(context).labelSingleLine)
            }
        } finally {
            restoreSettingsValues(raw, keys, saved)
        }
    }

    private fun verifyRestoredScroll(page: SettingsPage, target: Int?, anchor: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val title = instrumentation.targetContext.getString(anchor)
        val registry = mutableStateOf(SaveableStateRegistry(null) { true })
        val visible = mutableStateOf(true)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    // Recreate the composition at a fixed short height with the values Android saves.
                    if (visible.value) {
                        CompositionLocalProvider(LocalSaveableStateRegistry provides registry.value) {
                            VesnaTheme(dark = false) {
                                Box(Modifier.fillMaxWidth().height(224.dp)) {
                                    SettingsScreen(
                                        page = page,
                                        query = "",
                                        onQueryChange = {},
                                        searchTarget = target,
                                        onNavigate = { _, _ -> },
                                        onManageCards = {},
                                        onResetInputFocus = {},
                                        versionName = "",
                                        defaultHome = DefaultHomeState.AVAILABLE,
                                        onSetDefaultHome = {},
homeButtonBinding = dev.vladon.vesna.launcher.settings.GestureAction.NONE,
                                        onHomeButtonBindingChanged = {},
                                        homeButtonMainPageOnly = true,
                                        onHomeButtonMainPageOnlyChanged = {},
                                        drawerOpening = DrawerOpening.SWIPE,
                                        onDrawerOpeningChanged = {},
                                        themeMode = ThemeMode.SYSTEM,
                                        onThemeSelected = {},
                                        iconShape = IconShapeMode.SYSTEM,
                                        onIconShapeSelected = {},
                                        iconPack = AppearancePreferences.SYSTEM_ICON_PACK,
                                        iconPackOptions = emptyList(),
                                        onIconPackSelected = {},
                                        palette = LauncherPalette.VESNA,
                                        onPaletteSelected = {},
                                        surfaceStyles = emptyMap(),
                                        styleRole = StyleColorRole.SURFACE,
                                        onStyleRoleChange = {},
                                        onStyleColorChange = { _, _, _ -> },
                                        onStyleMinimumTextToneDifferenceChange = { _, _ -> },
                                        showAppNames = true,
                                        onShowAppNamesChanged = {},
                                        layoutLocked = false,
                                        onLayoutLockedChanged = {},
                                        autoRelock = false,
                                        onAutoRelockChanged = {},
    searchBarPlacement = HomeSearchBarPlacement.BELOW_DOCK,
    onSearchBarPlacementChanged = {},
    pageTransition = PageTransition.SIMPLE,
    onPageTransitionChanged = {},
    pageLoop = false,
    onPageLoopChanged = {},
    pageIndicator = PageIndicator.COUNTER,
    onPageIndicatorChanged = {},
    wallpaperScroll = WallpaperScroll.ON,
    onWallpaperScrollChanged = {},
    gestureBindings = GestureId.ALL.associateWith { GestureAction.NONE },
    onGestureBindingChanged = { _, _ -> },
    labelFontScalePercent = 100,
    onLabelFontScaleChanged = {},
    labelFont = LabelFont.INTER_MEDIUM,
    onLabelFontChanged = {},
    labelShadow = true,
    onLabelShadowChanged = {},
    labelSingleLine = true,
    onLabelSingleLineChanged = {},
                                        homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE,
                                        onHomePaddingChanged = { _, _ -> },
                                        widgetCornerRadiusDp = 16,
                                        onWidgetCornerRadiusChanged = {},
                                        widgetOverlapOnPlacement = false,
                                        onWidgetOverlapOnPlacementChanged = {},
                                        widgetOverlapOnResize = false,
                                        onWidgetOverlapOnResizeChanged = {},
                                        grid = GridCanvas.DEFAULT,
                                        onApplyGridResize = { GridResizeResult.APPLIED },
                                        pinNewApps = false,
                                        onPinNewAppsChanged = {},
                                        hideHomeAppNames = false,
                                        onHideHomeAppNamesChanged = {},
                                        showDock = true,
                                        onShowDockChanged = {},
                                        showDockLabels = false,
                                        onShowDockLabelsChanged = {},
                                        dockBackgroundStyle = DockBackgroundStyle(),
                                        onDockBackgroundStyleChange = {},
                                        dockCapacity = 4,
                                        onDockCapacityChanged = {},
                                        dockPageCount = 2,
                                        onDockPageCountChanged = {},
                                        homeOrientation = HomeOrientation.SYSTEM,
                                        onHomeOrientationSelected = {},
                                        homeIconPercent = 100,
                                        onHomeIconPercentChanged = {},
                                        dockIconPercent = 100,
                                        onDockIconPercentChanged = {},
                                        dockFollowsHome = false,
                                        onDockFollowsHomeChanged = {},
                                        onExportLayout = { true },
                                        onRestoreLayout = { LayoutRestoreAttempt.Rejected() },
 onNovaRestoreLayout = { LayoutRestoreAttempt.Rejected() },
 folderHorizontalPaging = false,
 onFolderHorizontalPagingChanged = {},
                                        onConfirmRestore = { true },
                                        onResetSettings = { true },
                                        drawerLayoutMode = DrawerLayoutMode.GRID,
                                        onDrawerLayoutModeSelected = {},
                                        drawerTabBarPlacement = DrawerTabBarPlacement.NONE,
                                        onDrawerTabBarPlacementSelected = {},
                                        closeDrawerOnLaunch = false,
                                        onCloseDrawerOnLaunchChanged = {},
                                        rememberDrawerPosition = false,
                                        onRememberDrawerPositionChanged = {},
                                        showKeyboardOnDrawerOpen = false,
                                        onShowKeyboardOnDrawerOpenChanged = {},
                                        drawerSearchActions = false,
                                        onDrawerSearchActionsChanged = {},
                                        drawerBackground = DrawerBackgroundMode.THEME,
                                        onDrawerBackgroundSelected = {},
                                        drawerIconPercent = 100,
                                        onDrawerIconPercentChanged = {},
                                        drawerFollowsHome = true,
                                        onDrawerFollowsHomeChanged = {},
                                        hasWorkProfile = true,
                                        notificationDots = false,
                                        onNotificationDotsChanged = {},
                                        notificationAccessGranted = true,
                                        onNotificationAccessClicked = {},
                                        drawerApps = emptyList(),
                                        hiddenDrawerApps = emptySet(),
                                        onDrawerAppHiddenChanged = { _, _ -> },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            fun scroller() = automation.rootInActiveWindow?.findVisible {
                it.isScrollable && AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD in it.actionList
            }
            fun anchorBounds() = automation.rootInActiveWindow
                ?.findVisible { it.text?.lineSequence()?.any { line -> line == title } == true }
                ?.let { Rect().also(it::getBoundsInScreen) }

            assertTrue("The fixture must have more Settings content below the viewport", until { scroller() != null })
            automation.waitForIdle(250, 4_000)
            val initialBounds = anchorBounds()
            // The Appearance page grew with the Palette group; keep scrolling to its limit.
            for (step in 0 until 20) {
                val region = scroller() ?: break
                val bounds = Rect().also(region::getBoundsInScreen)
                val x = bounds.centerX()
                val margin = bounds.height() / 8
                val swipe = "input swipe $x ${bounds.bottom - margin} $x ${bounds.top + margin} 300"
                ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(swipe)).use { it.readBytes() }
                automation.waitForIdle(300, 4_000)
            }
            assertTrue("The Settings list must be at its scroll limit before saving", until { scroller() == null })
            val scrolledBounds = requireNotNull(anchorBounds()) { "Scrolling should reveal $title" }
            assertTrue("Scrolling must move the anchor before saving", scrolledBounds != initialBounds)

            scenario.onActivity {
                registry.value = SaveableStateRegistry(registry.value.performSave()) { true }
                visible.value = false
            }
            assertTrue("The initial composition must leave the window", until { anchorBounds() == null })
            scenario.onActivity { visible.value = true }
            automation.waitForIdle(250, 4_000)
            val restored = until { anchorBounds() == scrolledBounds }
            assertTrue("Settings should restore the scrolled position on $page: expected $scrolledBounds, got ${anchorBounds()}", restored)
        }
    }

    private fun UiAutomation.settingsChoice(label: String): AccessibilityNodeInfo? =
        freshGridRoot()?.findVisible { node ->
            node.text?.lineSequence()?.any { it == label } == true
        }?.let { node ->
            generateSequence(node) { it.parent }.firstOrNull { it.isCheckable }
        }

    private fun restoreSettingsValues(stored: SharedPreferences, keys: List<String>, saved: Map<String, *>) {
        val edit = stored.edit()
        keys.forEach { edit.remove(it) }
        saved.forEach { (key, value) ->
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is String -> edit.putString(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        assertTrue(edit.commit())
    }

    private fun AccessibilityNodeInfo.setQuery(query: String) =
        performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
        })

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT == 26 && !refresh()) return null
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.findVisibleClickableLabel(label: String): AccessibilityNodeInfo? =
        findVisible { node ->
            listOf(node.text, node.contentDescription).any { value ->
                value?.lineSequence()?.any { it == label } == true
            } && generateSequence(node) { it.parent }.none { it.isEditable } &&
                generateSequence(node) { it.parent }.any { it.isVisibleToUser && it.isClickable }
        }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isVisibleToUser && it.isClickable } }

    private fun AccessibilityNodeInfo.findVisibleSelectedLabel(label: String): AccessibilityNodeInfo? =
        findVisible { node ->
            listOf(node.text, node.contentDescription).any { value ->
                value?.lineSequence()?.any { it == label } == true
            } && generateSequence(node) { it.parent }.any {
                if (Build.VERSION.SDK_INT == 26 && !it.refresh()) false
                else it.isVisibleToUser && (it.isSelected || (it.isCheckable && it.isChecked))
            }
        }?.let { node ->
            generateSequence(node) { it.parent }.firstOrNull {
                if (Build.VERSION.SDK_INT == 26 && !it.refresh()) false
                else it.isVisibleToUser && (it.isSelected || (it.isCheckable && it.isChecked))
            }
        }

    private fun AccessibilityNodeInfo.countVisible(predicate: (AccessibilityNodeInfo) -> Boolean): Int {
        var count = if (isVisibleToUser && predicate(this)) 1 else 0
        for (index in 0 until childCount) count += getChild(index)?.countVisible(predicate) ?: 0
        return count
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    private fun awaitSettingsWindow(
        scenario: ActivityScenario<SettingsActivity>,
        automation: UiAutomation,
        windowId: Int,
    ) {
        assertTrue("Settings window must regain focus after the menu closes", until {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused && automation.freshGridRoot()?.windowId == windowId
        })
    }

    private fun hideFixtureIme(scenario: ActivityScenario<SettingsActivity>) {
        scenario.onActivity { activity ->
            androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        }
        assertTrue("Fixture IME must be hidden", until {
            var hidden = false
            scenario.onActivity { activity ->
                hidden = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
                    ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == false
            }
            hidden
        })
    }

    /** Composes only the Home screen page with a caller-controlled grid and resize callback. */
    private fun composeGridFixture(
        scenario: ActivityScenario<SettingsActivity>,
        grid: MutableState<GridCanvas?>,
        height: MutableState<Dp> = mutableStateOf(480.dp),
        width: Dp? = null,
        fontScale: Float? = null,
        radius: MutableState<Int> = mutableStateOf(16),
        labelScale: Int = 100,
        iconScale: Int = 100,
        homeScale: MutableState<Int> = mutableStateOf(iconScale),
        page: SettingsPage = SettingsPage.HOME_SCREEN,
        pageState: MutableState<SettingsPage>? = null,
        queryState: MutableState<String>? = null,
        drawerApps: List<LauncherApp> = emptyList(),
        searchTarget: Int? = null,
        searchTargetState: MutableState<Int?>? = null,
        dockScale: MutableState<Int> = mutableStateOf(100),
        dockFollowHome: MutableState<Boolean> = mutableStateOf(false),
        direction: LayoutDirection = LayoutDirection.Ltr,
        dark: Boolean = false,
        dockLayout: MutableState<DockLayout?> = mutableStateOf(null),
        dockCapacity: MutableState<Int?> = mutableStateOf(4),
        dockPages: MutableState<Int?> = mutableStateOf(2),
        dockVisible: MutableState<Boolean> = mutableStateOf(true),
        dockLabels: MutableState<Boolean> = mutableStateOf(false),
        dockBackground: MutableState<DockBackgroundStyle> = mutableStateOf(DockBackgroundStyle()),
        dockPadding: MutableState<DockPadding> = mutableStateOf(DockPadding()),
        settingsStyle: SurfaceStyle? = null,
        onNavigate: (SettingsPage, Int?) -> Unit = { _, _ -> },
        onManageCards: () -> Unit = {},
        dockScaleMaximum: MutableState<Int?> = mutableStateOf(null),
        badgeEnabled: MutableState<Boolean> = mutableStateOf(false),
        badgeAccessGranted: MutableState<Boolean> = mutableStateOf(true),
        onBadgeAccess: () -> Unit = {},
        onBadgeTest: () -> Unit = {},
        defaultHome: MutableState<DefaultHomeState> = mutableStateOf(DefaultHomeState.AVAILABLE),
        onSetDefaultHome: () -> Unit = {},
        palette: LauncherPalette = LauncherPalette.VESNA,
        settingsColors: ColorScheme? = null,
        settingsColorsState: MutableState<ColorScheme>? = null,
        screenContext: Context? = null,
        homeSearchPlacement: MutableState<HomeSearchBarPlacement> = mutableStateOf(HomeSearchBarPlacement.BELOW_DOCK),
        onResetSettings: suspend () -> Boolean = { true },
        resize: suspend (GridCanvas) -> GridResizeResult,
    ) {
        scenario.onActivity { activity ->
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides activity,
                    LocalConfiguration provides (screenContext?.resources?.configuration ?: LocalConfiguration.current),
                    LocalContext provides (screenContext ?: LocalContext.current),
                    LocalDensity provides (if (fontScale == null) density else Density(density.density, fontScale)),
                    LocalLayoutDirection provides direction,
                ) {
                    VesnaTheme(
                        dark = dark,
                        colorScheme = settingsColorsState?.value ?: settingsColors ?: settingsStyle?.let { settingsBaseColors(dark, LauncherPalette.VESNA).withSettingsStyle(it) },
                    ) {
                    Box((if (width == null) Modifier.fillMaxWidth() else Modifier.width(width)).height(height.value)) {
                        SettingsScreen(
                            page = pageState?.value ?: page,
                            query = queryState?.value.orEmpty(),
                            onQueryChange = { queryState?.value = it },
                            searchTarget = searchTargetState?.value ?: searchTarget,
                            onNavigate = onNavigate,
                            onManageCards = onManageCards,
                            onResetInputFocus = {},
                            versionName = "",
                            defaultHome = defaultHome.value,
                            onSetDefaultHome = onSetDefaultHome,
homeButtonBinding = dev.vladon.vesna.launcher.settings.GestureAction.NONE,
                                        onHomeButtonBindingChanged = {},
                                        homeButtonMainPageOnly = true,
                                        onHomeButtonMainPageOnlyChanged = {},
                                        drawerOpening = DrawerOpening.SWIPE,
                                        onDrawerOpeningChanged = {},
                            themeMode = ThemeMode.SYSTEM,
                            onThemeSelected = {},
                            iconShape = IconShapeMode.SYSTEM,
                            onIconShapeSelected = {},
                            iconPack = AppearancePreferences.SYSTEM_ICON_PACK,
                            iconPackOptions = emptyList(),
                            onIconPackSelected = {},
                            palette = palette,
                            onPaletteSelected = {},
                            surfaceStyles = settingsStyle?.let { mapOf(StyleSurface.SETTINGS to it) } ?: emptyMap(),
                            styleRole = StyleColorRole.SURFACE,
                            onStyleRoleChange = {},
                            onStyleColorChange = { _, _, _ -> },
                            onStyleMinimumTextToneDifferenceChange = { _, _ -> },
                            showAppNames = true,
                            onShowAppNamesChanged = {},
                            layoutLocked = false,
                            onLayoutLockedChanged = {},
                            autoRelock = false,
                            onAutoRelockChanged = {},
    searchBarPlacement = homeSearchPlacement.value,
    onSearchBarPlacementChanged = { homeSearchPlacement.value = it },
    pageTransition = PageTransition.SIMPLE,
    onPageTransitionChanged = {},
    pageLoop = false,
    onPageLoopChanged = {},
    pageIndicator = PageIndicator.COUNTER,
    onPageIndicatorChanged = {},
    wallpaperScroll = WallpaperScroll.ON,
    onWallpaperScrollChanged = {},
    gestureBindings = GestureId.ALL.associateWith { GestureAction.NONE },
    onGestureBindingChanged = { _, _ -> },
    labelFontScalePercent = labelScale,
    onLabelFontScaleChanged = {},
    labelFont = LabelFont.INTER_MEDIUM,
    onLabelFontChanged = {},
    labelShadow = true,
    onLabelShadowChanged = {},
    labelSingleLine = true,
    onLabelSingleLineChanged = {},
                            homePadding = WorkspacePadding.NONE to WorkspacePadding.NONE,
                            onHomePaddingChanged = { _, _ -> },
                            widgetCornerRadiusDp = radius.value,
                            onWidgetCornerRadiusChanged = { radius.value = it },
                            widgetOverlapOnPlacement = false,
                            onWidgetOverlapOnPlacementChanged = {},
                            widgetOverlapOnResize = false,
                            onWidgetOverlapOnResizeChanged = {},
                            grid = grid.value,
                            onApplyGridResize = resize,
                            pinNewApps = false,
                            onPinNewAppsChanged = {},
                            hideHomeAppNames = false,
                            onHideHomeAppNamesChanged = {},
                            showDock = dockVisible.value,
                            onShowDockChanged = { dockVisible.value = it },
                            showDockLabels = dockLabels.value,
                            onShowDockLabelsChanged = { dockLabels.value = it },
                            dockBackgroundStyle = dockBackground.value,
                            onDockBackgroundStyleChange = { dockBackground.value = it(dockBackground.value) },
                            dockPadding = dockPadding.value,
                            onDockPaddingChanged = { dockPadding.value = it },
                            dockCapacity = dockCapacity.value,
                            onDockCapacityChanged = { dockCapacity.value = it },
                            dockPageCount = dockPages.value,
                            onDockPageCountChanged = { dockPages.value = it },
                            dockPreviewLayout = dockLayout.value,
                            homeOrientation = HomeOrientation.SYSTEM,
                            onHomeOrientationSelected = {},
                            homeIconPercent = homeScale.value,
                            onHomeIconPercentChanged = {},
                            dockIconPercent = dockScale.value,
                            onDockIconPercentChanged = { dockScale.value = it },
                            dockScaleMaximum = dockScaleMaximum.value,
                            dockFollowsHome = dockFollowHome.value,
                            onDockFollowsHomeChanged = { dockFollowHome.value = it },
                            onExportLayout = { true },
                            onRestoreLayout = { LayoutRestoreAttempt.Rejected() },
 onNovaRestoreLayout = { LayoutRestoreAttempt.Rejected() },
 folderHorizontalPaging = false,
 onFolderHorizontalPagingChanged = {},
                            onConfirmRestore = { true },
                            onResetSettings = onResetSettings,
                            drawerLayoutMode = DrawerLayoutMode.GRID,
                            onDrawerLayoutModeSelected = {},
                            drawerTabBarPlacement = DrawerTabBarPlacement.NONE,
                            onDrawerTabBarPlacementSelected = {},
                            closeDrawerOnLaunch = false,
                            onCloseDrawerOnLaunchChanged = {},
                            rememberDrawerPosition = false,
                            onRememberDrawerPositionChanged = {},
                            showKeyboardOnDrawerOpen = false,
                            onShowKeyboardOnDrawerOpenChanged = {},
                            drawerSearchActions = false,
                            onDrawerSearchActionsChanged = {},
                            drawerBackground = DrawerBackgroundMode.THEME,
                            onDrawerBackgroundSelected = {},
                            drawerIconPercent = 100,
                            onDrawerIconPercentChanged = {},
                            drawerFollowsHome = true,
                            onDrawerFollowsHomeChanged = {},
                            hasWorkProfile = true,
                            notificationDots = badgeEnabled.value,
                            onNotificationDotsChanged = { badgeEnabled.value = it },
                            notificationAccessGranted = badgeAccessGranted.value,
                            onNotificationAccessClicked = onBadgeAccess,
                            onTestNotification = onBadgeTest,
                            drawerApps = drawerApps,
                            hiddenDrawerApps = emptySet(),
                            onDrawerAppHiddenChanged = { _, _ -> },
                        )
                    }
                    }
                }
            }
        }
    }

    private data class DockPreviewSnapshot(
        val bounds: Rect,
        val labels: List<Pair<String, Int>>,
        val artworkWidths: List<Int>,
        val artworkOffsets: List<Pair<Float, Float>>,
        val centers: List<Int>,
        val capacity: Int,
        val pages: Int,
        val rail: Boolean,
    )

    private fun dockPreviewSnapshot(scenario: ActivityScenario<SettingsActivity>): DockPreviewSnapshot? {
        var result: DockPreviewSnapshot? = null
        scenario.onActivity { activity ->
            fun findDock(view: View): DockView? {
                if (view is DockView) return view
                if (view is ViewGroup) {
                    for (index in 0 until view.childCount) findDock(view.getChildAt(index))?.let { return it }
                }
                return null
            }
            findDock(activity.window.decorView)?.let { dock ->
                val bounds = Rect()
                if (dock.getGlobalVisibleRect(bounds)) {
                    val tiles = (0 until dock.childCount).mapNotNull { dock.getChildAt(it) as? AppIconView }
                    result = DockPreviewSnapshot(
                        bounds = bounds,
                        labels = tiles.map { tile ->
                            tile.findViewById<TextView>(R.id.app_label).let { it.text.toString() to it.visibility }
                        },
                        artworkWidths = tiles.map { it.findViewById<View>(R.id.app_icon).layoutParams.width },
                        artworkOffsets = tiles.map { tile ->
                            tile.findViewById<View>(R.id.app_icon).let { it.translationX to it.translationY }
                        },
                        centers = tiles.map { tile ->
                            val location = IntArray(2)
                            tile.getLocationOnScreen(location)
                            location[0] + tile.width / 2
                        },
                        capacity = dock.capacity,
                        pages = dock.pageCount,
                        rail = dock.landscapeRail,
                    )
                }
            }
        }
        return result
    }

    private fun previewTileBounds(scenario: ActivityScenario<SettingsActivity>): Rect? {
        var result: Rect? = null
        scenario.onActivity { activity ->
            fun findTile(view: View): AppIconView? {
                if (view is AppIconView) return view
                if (view is ViewGroup) {
                    for (index in 0 until view.childCount) findTile(view.getChildAt(index))?.let { return it }
                }
                return null
            }
            findTile(activity.window.decorView)?.let { tile ->
                val bounds = Rect()
                if (tile.getGlobalVisibleRect(bounds)) result = bounds
            }
        }
        return result
    }

    private fun gridSummary(context: Context, columns: Int, rows: Int): String {
        val resources = context.resources
        return resources.getString(
            R.string.settings_workspace_grid_summary_fmt,
            resources.getQuantityString(R.plurals.workspace_grid_columns, columns, columns),
            resources.getQuantityString(R.plurals.workspace_grid_rows, rows, rows),
        )
    }

    private fun UiAutomation.freshGridRoot(): AccessibilityNodeInfo? {
        // After scrolling or moving focus, Compose nodes in the accessibility
        // cache can still describe the previous viewport.
        if (Build.VERSION.SDK_INT >= 34) clearCache()
        return settingsRoot(InstrumentationRegistry.getInstrumentation().targetContext.packageName)
    }

    private fun UiAutomation.visibleFixtureTree(): String {
        val root = freshGridRoot() ?: return "No active accessibility root"
        val result = StringBuilder()
        var visited = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (visited >= 180) return
            visited++
            val compat = AccessibilityNodeInfoCompat.wrap(node)
            if (node.isVisibleToUser && (node.text != null || node.contentDescription != null || node.isClickable || node.isSelected || node.isCheckable || node.isScrollable || node.rangeInfo != null || compat.isHeading || compat.paneTitle != null)) {
                val bounds = Rect().also(node::getBoundsInScreen)
                result.append("depth=$depth class=${node.className} text=${node.text} ")
                    .append("description=${node.contentDescription} enabled=${node.isEnabled} ")
                    .append("editable=${node.isEditable} showingHint=${node.isShowingHintText} ")
                    .append("clickable=${node.isClickable} selected=${node.isSelected} checkable=${node.isCheckable} checked=${node.isChecked} scrollable=${node.isScrollable} ")
                    .append("heading=${compat.isHeading} paneTitle=${compat.paneTitle} stateDescription=${compat.stateDescription} bounds=$bounds ")
                    .append("focused=${node.isFocused} accessibilityFocused=${node.isAccessibilityFocused} range=${node.rangeInfo?.let { "${it.min}..${it.max}/${it.current}" }} actions=${node.actionList.map { it.id }}\n")
            }
            for (index in 0 until node.childCount) {
                if (visited >= 180) break
                node.getChild(index)?.let { visit(it, depth + 1) }
            }
        }
        visit(root, 0)
        if (visited >= 180) result.append("Tree truncated after 180 nodes\n")
        return result.toString().ifEmpty { "No matching visible accessibility nodes" }
    }

    /** Scrolls the page until the node appears, or gives up after several steps. */
    private fun reveal(
        automation: UiAutomation,
        forward: Boolean = true,
        maxAttempts: Int = 12,
        find: () -> AccessibilityNodeInfo?,
    ): AccessibilityNodeInfo? {
        automation.waitForIdle(150, 3_000)
        var attempts = 0
        while (true) {
            find()?.let { return it }
            val scrollArea = automation.freshGridRoot()?.findVisible { it.isScrollable }
            if (scrollArea == null) {
                if (!until { find() != null || automation.freshGridRoot()?.findVisible { it.isScrollable } != null }) return null
                if (++attempts > maxAttempts) return null
                continue
            }
            if (attempts++ >= maxAttempts) return null
            val bounds = Rect().also(scrollArea::getBoundsInScreen)
            val x = bounds.centerX()
            val middle = bounds.centerY()
            // Move less than one viewport without a fling so a control
            // cannot be skipped between accessibility snapshots.
            val lower = middle + bounds.height() / 6
            val upper = middle - bounds.height() / 6
            val start = if (forward) lower else upper
            val end = if (forward) upper else lower
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input swipe $x $start $x $end 720"),
            ).use { it.readBytes() }
            automation.waitForIdle(250, 4_000)
        }
    }
}
