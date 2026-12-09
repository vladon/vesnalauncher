package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.applyHomeSearchBarStyle
import java.util.Collections
import java.util.Locale
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccentParityRegressionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val shades = listOf(10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900)

    private fun families(): List<List<Int>> = (1..3).map { family ->
        shades.map { shade ->
            target.resources.getIdentifier("system_accent${family}_$shade", "color", "android")
                .also { assertTrue(it != 0) }
        }
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && predicate(node)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it)?.let { found -> return found } }
            return null
        }
        return automation.rootInActiveWindow?.let(::visit)
    }

    private fun reveal(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            for (i in 0 until 40) {
                find(predicate)?.let { return it }
                val scroll = find { it.isScrollable } ?: break
                if (!scroll.performAction(action)) break
                automation.waitForIdle(50, 2000)
            }
        }
        return find(predicate)
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5000
        do {
            if (condition()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return condition()
    }

    private fun colorLabel(argb: Int) = target.getString(
        R.string.settings_style_color_value, String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF),
    )

    private fun currentAccent(original: Int, displayed: Int) = target.getString(
        R.string.settings_style_current_accent,
        String.format(Locale.ROOT, "#%06X", original and 0xFFFFFF),
        String.format(Locale.ROOT, "#%06X", displayed and 0xFFFFFF),
    )

    private fun state(node: AccessibilityNodeInfo) = AccessibilityNodeInfoCompat.wrap(node).stateDescription?.toString()

    private fun label(node: AccessibilityNodeInfo): String? {
        node.contentDescription?.toString()?.let { return it }
        for (i in 0 until node.childCount) node.getChild(i)?.let { label(it)?.let { value -> return value } }
        return null
    }

    private fun diagnostics(): String {
        val root = automation.rootInActiveWindow ?: return "Accessibility root is absent"
        val lines = mutableListOf<String>()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (lines.size >= 250) return
            if (node.isVisibleToUser && (node.isScrollable || node.isCheckable || node.contentDescription != null || state(node) != null)) {
                val bounds = Rect().also(node::getBoundsInScreen)
                lines.add("depth=$depth class=${node.className} bounds=$bounds scrollable=${node.isScrollable} checkable=${node.isCheckable} checked=${node.isChecked} selected=${node.isSelected} label=${label(node)} state=${state(node)} actions=${node.actionList.joinToString { it.id.toString() }}")
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, depth + 1) }
        }
        visit(root, 0)
        return lines.joinToString("\n")
    }

    private fun setAccentMinimum(value: Int) {
        val slider = requireNotNull(reveal { it.rangeInfo?.min == 20f && it.rangeInfo?.max == 50f })
        assertTrue(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
            putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value.toFloat())
        }))
    }

    private fun touch(startX: Float, startY: Float, endX: Float = startX, endY: Float = startY) {
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("Pointer injection failed", automation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        send(MotionEvent.ACTION_DOWN, startX, startY)
        SystemClock.sleep(50)
        if (startX != endX || startY != endY) {
            for (step in 1..10) {
                SystemClock.sleep(10)
                val fraction = step / 10f
                send(MotionEvent.ACTION_MOVE, startX + (endX - startX) * fraction, startY + (endY - startY) * fraction)
            }
        }
        send(MotionEvent.ACTION_UP, endX, endY)
    }

    @Test
    fun sampledAccentPaletteFitsOneRowAndWrapsWithAccessibleTargets() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val file = "accent-palette-layout-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val prefs = SurfaceStylePreferences(context)
        val surface = StyleSurface.SETTINGS
        val selected = mutableStateOf<Int?>(null)
        val selectionKey = "accent_palette_layout"
        val store = StyleSwatchSelections(context, selectionKey, StyleColorRole.ACCENT)
        val metrics = target.resources.displayMetrics
        val density = minOf(metrics.density, metrics.widthPixels / 420f, metrics.heightPixels / 700f)
        data class Case(val width: Int, val fontScale: Float, val direction: LayoutDirection, val singleRow: Boolean)
        val cases = listOf(
            Case(400, 1f, LayoutDirection.Ltr, true),
            Case(400, 1f, LayoutDirection.Rtl, true),
            Case(260, 2f, LayoutDirection.Ltr, false),
            Case(260, 2f, LayoutDirection.Rtl, false),
        )
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                for (case in cases) {
                    prefs.set(surface, StyleColorRole.ACCENT, null)
                    store.set(null)
                    scenario.onActivity { activity ->
                        selected.value = null
                        activity.setContent {
                            CompositionLocalProvider(
                                LocalContext provides context,
                                LocalDensity provides Density(density, case.fontScale),
                                LocalLayoutDirection provides case.direction,
                            ) {
                                VesnaTheme(dark = false) {
                                    Box(Modifier.safeDrawingPadding().width(case.width.dp).height(600.dp)) {
                                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                            StyleColorPicker(
                                                role = StyleColorRole.ACCENT, selected = selected.value,
                                                previewSurface = Color.White, palette = LauncherPalette.SYSTEM,
                                                minimumContrast = MIN_STYLE_TEXT_CONTRAST, onMinimumTextToneDifferenceChange = {},
                                                minimumAccentContrast = MIN_STYLE_ACCENT_CONTRAST,
                                                selectionKey = selectionKey, dark = false,
                                                onSelect = { color ->
                                                    prefs.set(surface, StyleColorRole.ACCENT, color)
                                                    selected.value = color
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    fun swatch(index: Int): AccessibilityNodeInfo? {
                        val position = target.getString(R.string.settings_style_swatch_position, 1, index + 1)
                        return find { it.isCheckable && state(it)?.contains(position) == true }
                    }
                    assertTrue("All system accents must be visible: $case", until { (3..10).all { swatch(it) != null } })
                    val bounds = (3..10).map { index -> Rect().also(requireNotNull(swatch(index))::getBoundsInScreen) }
                    val minimum = (48 * density).toInt() - 1
                    for (bound in bounds) {
                        assertTrue("Each swatch needs a 48dp target: $case $bound", bound.width() >= minimum && bound.height() >= minimum)
                    }
                    for (first in bounds.indices) for (second in first + 1 until bounds.size) {
                        assertFalse("Swatch targets must not overlap: $case", Rect.intersects(bounds[first], bounds[second]))
                    }
                    val rows = bounds.map { it.centerY() }.distinct()
                    if (case.singleRow) assertEquals("Eight accents should fit in one row: $case", 1, rows.size)
                    else assertTrue("Constrained or large-text layouts must wrap: $case", rows.size > 1)
                    if (case.direction == LayoutDirection.Ltr) assertTrue(bounds[0].centerX() < bounds[1].centerX())
                    else assertTrue(bounds[0].centerX() > bounds[1].centerX())

                    val choice = bounds[6]
                    touch(choice.exactCenterX(), choice.exactCenterY())
                    assertTrue("The tapped system accent must be selected: $case", until {
                        swatch(9)?.isChecked == true && selected.value != null &&
                            prefs.get(surface).accent == selected.value
                    })
                    assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 9, requireNotNull(selected.value)), store.get())
                }
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun contrastSlidersSupportTouchStepsKeyboardAndAccessibleRanges() {
        val file = "contrast-control-input-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val prefs = SurfaceStylePreferences(context)
        val surface = StyleSurface.SETTINGS
        val metrics = target.resources.displayMetrics
        val density = minOf(metrics.density, metrics.widthPixels / 420f, metrics.heightPixels / 700f)
        val title = target.getString(R.string.settings_style_minimum_contrast)
        val decrease = target.getString(R.string.settings_style_contrast_decrease)
        val increase = target.getString(R.string.settings_style_contrast_increase)
        val progressAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                for (role in listOf(StyleColorRole.ACCENT, StyleColorRole.TEXT)) {
                    val min = if (role == StyleColorRole.ACCENT) MIN_STYLE_ACCENT_CONTRAST else MIN_STYLE_TEXT_TONE_DIFFERENCE
                    val max = if (role == StyleColorRole.ACCENT) MAX_STYLE_ACCENT_CONTRAST else MAX_STYLE_TEXT_TONE_DIFFERENCE
                    val initial = (min + max) / 2
                    for (dark in listOf(false, true)) for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                        if (role == StyleColorRole.ACCENT) prefs.setMinimumAccentContrast(surface, initial)
                        else prefs.setMinimumTextToneDifference(surface, initial)
                        val style = mutableStateOf(prefs.get(surface))
                        val width = if (role == StyleColorRole.ACCENT && direction == LayoutDirection.Rtl) 120 else 260
                        val fontScale = if (dark) 1.8f else 1f
                        val pointerTrace = Collections.synchronizedList(mutableListOf<String>())
                        val traceKey = Any()
                        fun install() {
                            scenario.onActivity { activity ->
                                activity.setContent {
                                    CompositionLocalProvider(
                                        LocalContext provides context,
                                        LocalDensity provides Density(density, fontScale),
                                        LocalLayoutDirection provides direction,
                                    ) {
                                        VesnaTheme(dark = dark) {
                                            Box(Modifier.safeDrawingPadding().width(width.dp).height(600.dp).pointerInput(traceKey) {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                                        if (pointerTrace.size < 20) {
                                                            pointerTrace.add("${event.type}: " + event.changes.joinToString {
                                                                "${it.position} pressed=${it.pressed} consumed=${it.isConsumed}"
                                                            })
                                                        }
                                                    }
                                                }
                                            }) {
                                                key(traceKey) {
                                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                                        StyleColorPicker(
                                                            role = role, selected = null,
                                                            previewSurface = if (dark) Color.Black else Color.White,
                                                            palette = LauncherPalette.SYSTEM,
                                                            minimumContrast = style.value.minimumTextContrast,
                                                            minimumTextToneDifference = style.value.minimumTextToneDifference,
                                                            onMinimumTextToneDifferenceChange = {
                                                                prefs.setMinimumTextToneDifference(surface, it)
                                                                style.value = prefs.get(surface)
                                                            },
                                                            minimumAccentContrast = style.value.minimumAccentContrast,
                                                            onMinimumAccentContrastChange = {
                                                                prefs.setMinimumAccentContrast(surface, it)
                                                                style.value = prefs.get(surface)
                                                            },
                                                            selectionKey = "contrast_input", dark = dark, onSelect = {},
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            instrumentation.waitForIdleSync()
                        }
                        fun value() = prefs.get(surface).let {
                            if (role == StyleColorRole.ACCENT) it.minimumAccentContrast else it.minimumTextToneDifference
                        }
                        fun slider() = find {
                            it.contentDescription?.toString() == title && it.rangeInfo?.min == min.toFloat() &&
                                it.rangeInfo?.max == max.toFloat()
                        }
                        fun button(label: String) = find { it.contentDescription?.toString() == label }
                        fun setProgress(value: Float) {
                            val node = requireNotNull(reveal { it.contentDescription?.toString() == title && it.rangeInfo?.min == min.toFloat() })
                            assertTrue(node.performAction(progressAction, Bundle().apply {
                                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value)
                            }))
                        }
                        fun reports(expected: Int): Boolean {
                            val node = slider() ?: return false
                            val expectedState = target.getString(R.string.settings_style_contrast_delta, expected)
                            return value() == expected && node.rangeInfo.current == expected.toFloat() && state(node) == expectedState
                        }

                        install()
                        val caseInfo = "role=$role dark=$dark direction=$direction width=$width fontScale=$fontScale"
                        val initialState = target.getString(R.string.settings_style_contrast_delta, initial)
                        var targets: List<Rect>? = null
                        var previousBounds: List<Rect>? = null
                        var stableSamples = 0
                        var hasProgressAction = false
                        val controlsReady = until {
                            if (reveal { it.contentDescription?.toString() == title && it.rangeInfo?.min == min.toFloat() } == null) {
                                false
                            } else {
                                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                                val nodes = mutableListOf<AccessibilityNodeInfo>()
                                fun visit(node: AccessibilityNodeInfo) {
                                    if (node.isVisibleToUser) nodes.add(node)
                                    for (index in 0 until node.childCount) node.getChild(index)?.let(::visit)
                                }
                                automation.rootInActiveWindow?.let(::visit)
                                val seek = nodes.firstOrNull {
                                    it.contentDescription?.toString() == title && it.rangeInfo?.min == min.toFloat() &&
                                        it.rangeInfo?.max == max.toFloat()
                                }
                                val minus = nodes.firstOrNull { it.contentDescription?.toString() == decrease }
                                val plus = nodes.firstOrNull { it.contentDescription?.toString() == increase }
                                if (seek == null || minus == null || plus == null || value() != initial ||
                                    seek.rangeInfo.current != initial.toFloat() || state(seek) != initialState) {
                                    previousBounds = null
                                    stableSamples = 0
                                    false
                                } else {
                                    val bounds = listOf(seek, minus, plus).map { Rect().also(it::getBoundsInScreen) }
                                    stableSamples = if (bounds == previousBounds) stableSamples + 1 else 1
                                    previousBounds = bounds
                                    val disjoint = bounds.indices.all { first ->
                                        (first + 1 until bounds.size).all { second -> !Rect.intersects(bounds[first], bounds[second]) }
                                    }
                                    if (stableSamples < 3 || !disjoint) {
                                        false
                                    } else {
                                        targets = bounds
                                        hasProgressAction = seek.actionList.any { it.id == progressAction }
                                        true
                                    }
                                }
                            }
                        }
                        assertTrue(if (controlsReady) "" else "Controls did not settle into disjoint targets: $caseInfo bounds=$previousBounds\n${diagnostics()}", controlsReady)
                        assertTrue("Slider lacks its progress action: $caseInfo", hasProgressAction)
                        val targetBounds = requireNotNull(targets)
                        val minimum = (48 * density).toInt() - 1
                        for (bound in targetBounds) {
                            val largeEnough = bound.width() >= minimum && bound.height() >= minimum
                            assertTrue(if (largeEnough) "" else "Control must have a 48dp target: $caseInfo $bound\n${diagnostics()}", largeEnough)
                        }
                        for (first in targetBounds.indices) for (second in first + 1 until targetBounds.size) {
                            val overlaps = Rect.intersects(targetBounds[first], targetBounds[second])
                            assertFalse(if (!overlaps) "" else "Control targets must not overlap: $caseInfo\n${diagnostics()}", overlaps)
                        }
                        val minusBounds = targetBounds[1]
                        val plusBounds = targetBounds[2]
                        if (minusBounds.centerY() == plusBounds.centerY()) {
                            val ordered = if (direction == LayoutDirection.Ltr) {
                                minusBounds.centerX() < plusBounds.centerX()
                            } else {
                                minusBounds.centerX() > plusBounds.centerX()
                            }
                            assertTrue("Step buttons must follow layout direction: $caseInfo bounds=$targetBounds", ordered)
                        }
                        pointerTrace.clear()
                        touch(plusBounds.exactCenterX(), plusBounds.exactCenterY())
                        val tappedPlus = until { reports(initial + 1) }
                        assertTrue(if (tappedPlus) "" else "Increase target did not respond: $caseInfo bounds=$targetBounds pointerEvents=$pointerTrace\n${diagnostics()}", tappedPlus)
                        pointerTrace.clear()
                        touch(minusBounds.exactCenterX(), minusBounds.exactCenterY())
                        val tappedMinus = until { reports(initial) }
                        assertTrue(if (tappedMinus) "" else "Decrease target did not respond: $caseInfo bounds=$targetBounds pointerEvents=$pointerTrace\n${diagnostics()}", tappedMinus)
                        assertTrue(requireNotNull(button(increase)) { "Missing increase button: $caseInfo\n${diagnostics()}" }.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        assertTrue(until { reports(initial + 1) })
                        assertTrue(requireNotNull(button(decrease)) { "Missing decrease button: $caseInfo\n${diagnostics()}" }.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        assertTrue(until { reports(initial) })
                        setProgress(max.toFloat())
                        assertTrue(until { reports(max) && button(increase)?.isEnabled == false })
                        setProgress(49f)
                        assertTrue(until { reports(49) && button(increase)?.isEnabled == true })
                        setProgress(min.toFloat())
                        assertTrue(until { reports(min) && button(decrease)?.isEnabled == false })
                        setProgress(initial + 0.6f)
                        assertTrue(until { reports(initial + 1) })

                        val area = Rect().also(requireNotNull(slider()) { "Missing slider: $caseInfo\n${diagnostics()}" }::getBoundsInScreen)
                        val highX = if (direction == LayoutDirection.Ltr) area.left + area.width() * .8f else area.right - area.width() * .8f
                        val lowX = if (direction == LayoutDirection.Ltr) area.left + area.width() * .2f else area.right - area.width() * .2f
                        pointerTrace.clear()
                        touch(highX, area.exactCenterY())
                        val tappedHigh = until { value() > initial + 1 }
                        assertTrue(
                            if (tappedHigh) "" else "Track tap failed: role=$role dark=$dark direction=$direction " +
                                "width=$width fontScale=$fontScale bounds=$area x=$highX before=${initial + 1} " +
                                "after=${value()} pointerEvents=$pointerTrace\n${diagnostics()}",
                            tappedHigh,
                        )
                        val tapped = value()
                        pointerTrace.clear()
                        touch(highX, area.exactCenterY(), lowX, area.exactCenterY())
                        val draggedLow = until { value() < tapped }
                        assertTrue(
                            if (draggedLow) "" else "Thumb drag failed: role=$role dark=$dark direction=$direction " +
                                "width=$width fontScale=$fontScale bounds=$area start=$highX end=$lowX " +
                                "before=$tapped after=${value()} pointerEvents=$pointerTrace\n${diagnostics()}",
                            draggedLow,
                        )

                        setProgress(initial.toFloat())
                        assertTrue(until { reports(initial) })
                        assertTrue(until {
                            val node = slider() ?: return@until false
                            node.isFocusable && (node.isFocused || node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                        })
                        assertTrue(until { slider()?.isFocused == true })
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                        val afterRight = initial + if (direction == LayoutDirection.Ltr) 1 else -1
                        assertTrue("Right arrow must follow layout direction", until { reports(afterRight) })
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                        assertTrue(until { reports(initial) })
                        assertEquals(initial, if (role == StyleColorRole.ACCENT) {
                            SurfaceStylePreferences(context).get(surface).minimumAccentContrast
                        } else {
                            SurfaceStylePreferences(context).get(surface).minimumTextToneDifference
                        })
                    }
                }
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun selectedFixedAccentIsFilteredButRemainsAccessibleAndReturnsAfterLowering() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val file = "fixed-accent-regression-${UUID.randomUUID()}"
        val ids = families().flatten().toSet()
        val resources = object : Resources(target.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getColor(id: Int, theme: Resources.Theme?): Int =
                if (id in ids) AndroidColor.GRAY else super.getColor(id, theme)
        }
        val context = object : ContextWrapper(target) {
            override fun getResources() = resources
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val prefs = SurfaceStylePreferences(context)
        val surface = StyleSurface.SETTINGS
        val current = mutableStateOf(prefs.get(surface))
        val pink = 0xFFFE4E7F.toInt()
        val selectionStore = StyleSwatchSelections(context, "fixed_accent_regression", StyleColorRole.ACCENT)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            CompositionLocalProvider(LocalContext provides context) {
                                VesnaTheme(dark = false) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        StyleColorPicker(
                                            role = StyleColorRole.ACCENT, selected = current.value.accent,
                                            previewSurface = Color.White, palette = LauncherPalette.SYSTEM,
                                            minimumContrast = current.value.minimumTextContrast, onMinimumTextToneDifferenceChange = {},
                                            selectionKey = "fixed_accent_regression", dark = false,
                                            minimumAccentContrast = current.value.minimumAccentContrast,
                                            onMinimumAccentContrastChange = { prefs.setMinimumAccentContrast(surface, it); current.value = prefs.get(surface) },
                                            onSelect = { prefs.set(surface, StyleColorRole.ACCENT, it); current.value = prefs.get(surface) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                }
                fun pinkNode() = reveal { it.isCheckable && label(it) == colorLabel(pink) }
                install()
                val pinkChoice = pinkNode()
                assertNotNull(if (pinkChoice == null) "Missing pink fixed swatch:\n${diagnostics()}" else "", pinkChoice)
                assertTrue(requireNotNull(pinkChoice).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { prefs.get(surface).accent == pink })
                assertTrue(requireNotNull(pinkNode()).isChecked)
                assertEquals(StyleSwatchSelection(StyleSwatchGroup.FIXED, 11, pink), selectionStore.get())
                setAccentMinimum(50)
                assertTrue(until { prefs.get(surface).minimumAccentContrast == 50 })
                assertNull(pinkNode())
                assertNull(reveal { it.isCheckable && it.isChecked })
                val adjusted = effectiveAccentColor(pink, AndroidColor.WHITE, 50)
                assertNotNull(reveal { state(it) == currentAccent(pink, adjusted) })
                assertEquals(pink, prefs.get(surface).accent)

                scenario.recreate()
                current.value = SurfaceStylePreferences(context).get(surface)
                install()
                assertNull(pinkNode())
                assertNotNull(reveal { state(it) == currentAccent(pink, adjusted) })
                setAccentMinimum(20)
                assertTrue(until { prefs.get(surface).minimumAccentContrast == 20 })
                assertTrue(requireNotNull(pinkNode()).isChecked)
                assertEquals(StyleSwatchSelection(StyleSwatchGroup.FIXED, 11, pink), selectionStore.get())
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun savedSecondAndThirdPaletteAccentsRemainCheckedThroughThresholdAndWallpaperChanges() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val file = "system-accent-regression-${UUID.randomUUID()}"
        val ids = families()
        val replacements = mutableMapOf<Int, Int>()
        for ((family, row) in ids.withIndex()) for ((shade, id) in row.withIndex()) {
            replacements[id] = AndroidColor.rgb(35 + family * 50, 35 + shade * 8, 100 + family * 25)
        }
        val resources = object : Resources(target.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getColor(id: Int, theme: Resources.Theme?): Int = replacements[id] ?: super.getColor(id, theme)
        }
        val context = object : ContextWrapper(target) {
            override fun getResources() = resources
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val prefs = SurfaceStylePreferences(context)
        val surface = StyleSurface.SETTINGS
        val current = mutableStateOf(prefs.get(surface))
        val configuration = mutableStateOf(Configuration(target.resources.configuration))
        val store = StyleSwatchSelections(context, "system_accent_regression", StyleColorRole.ACCENT)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides configuration.value) {
                                VesnaTheme(dark = false) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        StyleColorPicker(
                                            role = StyleColorRole.ACCENT, selected = current.value.accent,
                                            previewSurface = Color.White, palette = LauncherPalette.SYSTEM,
                                            minimumContrast = current.value.minimumTextContrast, onMinimumTextToneDifferenceChange = {},
                                            selectionKey = "system_accent_regression", dark = false,
                                            minimumAccentContrast = current.value.minimumAccentContrast,
                                            onMinimumAccentContrastChange = { prefs.setMinimumAccentContrast(surface, it); current.value = prefs.get(surface) },
                                            onSelect = { prefs.set(surface, StyleColorRole.ACCENT, it); current.value = prefs.get(surface) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                }
                for (family in 1..2) {
                    val original = checkNotNull(replacements[ids[family][4]])
                    val saved = StyleSwatchSelection(StyleSwatchGroup.SYSTEM, family * 12 + 4, original)
                    if (family == 2) {
                        scenario.onActivity {
                            replacements[ids[family][4]] = AndroidColor.rgb(180, 150, 110)
                            configuration.value = Configuration(configuration.value).apply { fontScale += .1f }
                        }
                    }
                    prefs.set(surface, StyleColorRole.ACCENT, original)
                    prefs.setMinimumAccentContrast(surface, 20)
                    store.set(saved)
                    current.value = prefs.get(surface)
                    install()
                    val position = target.getString(R.string.settings_style_swatch_position_selected, family + 1, 5)
                    fun checked() = reveal { it.isCheckable && it.isChecked && state(it)?.contains(position) == true }
                    fun assertCheckedColor(expected: Int) {
                        val node = checked()
                        assertNotNull(if (node == null) "Missing checked swatch for family=$family saved=$saved:\n${diagnostics()}" else "", node)
                        val actual = label(requireNotNull(node))
                        assertEquals(if (actual != colorLabel(expected)) "Wrong checked swatch color for family=$family saved=$saved:\n${diagnostics()}" else "", colorLabel(expected), actual)
                    }
                    val checkedChoice = checked()
                    assertNotNull(if (checkedChoice == null) "Missing checked swatch for family=$family saved=$saved:\n${diagnostics()}" else "", checkedChoice)
                    setAccentMinimum(50)
                    assertTrue(until { prefs.get(surface).minimumAccentContrast == 50 })
                    val adjusted = effectiveAccentColor(original, AndroidColor.WHITE, 50)
                    assertCheckedColor(adjusted)
                    assertEquals(saved, store.get())
                    assertEquals(original, prefs.get(surface).accent)
                    scenario.onActivity {
                        replacements[ids[family][4]] = AndroidColor.rgb(220, 180, 140)
                        configuration.value = Configuration(configuration.value).apply { fontScale += .1f }
                    }
                    val remainsChecked = until { checked() != null }
                    assertTrue(if (!remainsChecked) "Missing checked swatch for family=$family saved=$saved:\n${diagnostics()}" else "", remainsChecked)
                    assertCheckedColor(adjusted)
                    scenario.recreate()
                    current.value = SurfaceStylePreferences(context).get(surface)
                    install()
                    val recreatedChoice = checked()
                    assertNotNull(if (recreatedChoice == null) "Missing checked swatch for family=$family saved=$saved:\n${diagnostics()}" else "", recreatedChoice)
                    setAccentMinimum(20)
                    assertTrue(until { prefs.get(surface).minimumAccentContrast == 20 })
                    assertCheckedColor(original)
                    assertEquals(saved, store.get())
                }
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun feedPickerUsesDarkDefaultAndCustomSurfaceInBothThemes() {
        val file = "feed-picker-regression-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val original = 0xFF999999.toInt()
        val feed = mutableStateOf(SurfaceStyle(text = original, accent = original, minimumTextToneDifference = 50, minimumAccentContrast = 50))
        val role = mutableStateOf(StyleColorRole.ACCENT)
        val dark = mutableStateOf(false)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides context) {
                            VesnaTheme(dark = dark.value) {
                                SurfaceStyleEditor(
                                    surface = StyleSurface.FEED, title = R.string.feed_settings_title,
                                    style = feed.value, legacyStyle = null, homeSearchStyle = null,
                                    role = role.value, onRoleChange = { role.value = it }, palette = LauncherPalette.VESNA,
                                    themeMode = if (dark.value) ThemeMode.DARK else ThemeMode.LIGHT,
                                    drawerBackground = DrawerBackgroundMode.THEME, apps = emptyList(),
                                    onColorChange = { _, _ -> }, onMinimumTextToneDifferenceChange = {},
                                )
                            }
                        }
                    }
                }
                instrumentation.waitForIdleSync()
                fun expectAccent(background: Int) {
                    val expected = currentAccent(original, effectiveAccentColor(original, background, 50))
                    assertNotNull(reveal { state(it) == expected })
                }
                fun expectText(background: Int) {
                    val effective = effectiveTextColor(original, background, 50, MIN_STYLE_TEXT_CONTRAST)
                    val sourceHex = String.format(Locale.ROOT, "#%06X", original and 0xFFFFFF)
                    val effectiveHex = String.format(Locale.ROOT, "#%06X", effective and 0xFFFFFF)
                    val expected = target.getString(R.string.settings_style_text_color_effective, sourceHex, effectiveHex)
                    assertNotNull(reveal { state(it) == expected })
                }
                expectAccent(defaultFeedSurface(context, true))
                scenario.onActivity { dark.value = true }
                instrumentation.waitForIdleSync()
                expectAccent(defaultFeedSurface(context, true))
                scenario.onActivity { feed.value = feed.value.copy(surface = AndroidColor.WHITE) }
                instrumentation.waitForIdleSync()
                expectAccent(AndroidColor.WHITE)
                scenario.onActivity { role.value = StyleColorRole.TEXT }
                instrumentation.waitForIdleSync()
                expectText(AndroidColor.WHITE)
                scenario.onActivity { feed.value = feed.value.copy(surface = null) }
                instrumentation.waitForIdleSync()
                expectText(defaultFeedSurface(context, true))
                scenario.onActivity { dark.value = false }
                instrumentation.waitForIdleSync()
                expectText(defaultFeedSurface(context, true))
                assertEquals(original, feed.value.text)
                assertEquals(original, feed.value.accent)
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun systemHomeSearchPreviewMatchesRuntimeAndUpdates() {
        val file = "home-system-preview-${UUID.randomUUID()}"
        fun contextFor(night: Int): Context {
            val configuration = Configuration(target.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            }
            val base = ContextThemeWrapper(target.createConfigurationContext(configuration), R.style.Theme_Vesna)
            return object : ContextWrapper(base) {
                override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
            }
        }
        val lightContext = contextFor(Configuration.UI_MODE_NIGHT_NO)
        val darkContext = contextFor(Configuration.UI_MODE_NIGHT_YES)
        var systemPalette = ResolvedPalette(
            LauncherPalette.SYSTEM,
            LauncherPalette.VESNA.lightScheme.copy(surfaceContainerHigh = Color(0xFFE8CFA8)),
            LauncherPalette.VESNA.darkScheme.copy(surfaceContainerHigh = Color(0xFF293A69)),
        )
        lightContext.installPalette(systemPalette)
        darkContext.installPalette(systemPalette)
        AppearancePreferences(lightContext).apply { palette = LauncherPalette.SYSTEM; themeMode = ThemeMode.LIGHT }
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val surface = mutableStateOf(StyleSurface.HOME_SEARCH)
        val home = mutableStateOf(SurfaceStyle())
        val search = mutableStateOf(SurfaceStyle())
        val scheme = mutableStateOf(LauncherPalette.VESNA.lightScheme)
        fun configurationFor(night: Int) = Configuration(target.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
        val systemConfiguration = mutableStateOf(configurationFor(Configuration.UI_MODE_NIGHT_YES))
        fun defaultColor(context: Context, dark: Boolean): Int =
            context.paletteColors(LauncherPalette.SYSTEM).scheme(dark).surfaceContainerHigh.toArgb()
        val previewLabel = target.getString(
            R.string.settings_style_preview, target.getString(R.string.settings_style_home_search),
        )
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        val context = if (mode.value == ThemeMode.DARK) darkContext else lightContext
                        CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides systemConfiguration.value) {
                            VesnaTheme(dark = mode.value == ThemeMode.DARK, colorScheme = scheme.value) {
                                key(surface.value) {
                                    SurfaceStyleEditor(
                                        surface = surface.value,
                                        title = if (surface.value == StyleSurface.HOME) R.string.settings_home_screen else R.string.settings_style_home_search,
                                        style = if (surface.value == StyleSurface.HOME) home.value else search.value,
                                        legacyStyle = if (surface.value == StyleSurface.HOME_SEARCH) home.value else null,
                                        homeSearchStyle = search.value,
                                        role = if (surface.value == StyleSurface.HOME) StyleColorRole.ACCENT else StyleColorRole.SURFACE,
                                        onRoleChange = {}, palette = LauncherPalette.SYSTEM, themeMode = mode.value,
                                        drawerBackground = DrawerBackgroundMode.THEME, apps = emptyList(),
                                        onColorChange = { _, _ -> }, onMinimumTextToneDifferenceChange = {},
                                    )
                                }
                            }
                        }
                    }
                }

                fun activeWindowReady(): Boolean {
                    var focused = false
                    scenario.onActivity { focused = it.window.decorView.hasWindowFocus() }
                    return focused && automation.rootInActiveWindow?.packageName?.toString() == target.packageName
                }

                fun fixtureDiagnostics(expected: String): String {
                    var window = ""
                    scenario.onActivity {
                        val decor = it.window.decorView
                        window = "windowFocused=${decor.hasWindowFocus()}, touchMode=${decor.isInTouchMode}, " +
                            "focusedView=${decor.findFocus()?.javaClass?.simpleName}"
                    }
                    val root = automation.rootInActiveWindow
                    val tree = diagnostics()
                    val relevant = tree.lineSequence().filter {
                        it.contains("scrollable=true") || it.contains("#999999", ignoreCase = true) ||
                            it.contains("class=android.widget.SeekBar") || it.contains(previewLabel)
                    }.take(24).joinToString("\n")
                    return "expected=$expected, mode=${mode.value}, surface=${surface.value}, $window, " +
                        "activePackage=${root?.packageName}, activeWindowId=${root?.windowId}\n" +
                        if (relevant.isNotEmpty()) relevant else tree.lineSequence().take(24).joinToString("\n")
                }

                fun previewContains(expected: Int): Boolean {
                    val node = find { it.contentDescription?.toString() == previewLabel } ?: return false
                    val bounds = Rect().also(node::getBoundsInScreen)
                    val image = automation.takeScreenshot() ?: return false
                    try {
                        var matches = 0
                        for (y in maxOf(0, bounds.top) until minOf(image.height, bounds.bottom) step 4) {
                            for (x in maxOf(0, bounds.left) until minOf(image.width, bounds.right) step 4) {
                                if (image.getPixel(x, y) == expected && ++matches >= 20) return true
                            }
                        }
                        return false
                    } finally {
                        image.recycle()
                    }
                }

                fun checkSearch(expected: Int) {
                    var actual = 0
                    scenario.onActivity {
                        val context = if (mode.value == ThemeMode.DARK) darkContext else lightContext
                        val bar = LayoutInflater.from(context).cloneInContext(context)
                            .inflate(R.layout.view_home_search_bar, null) as LinearLayout
                        applyHomeSearchBarStyle(bar, search.value.withSearchBarFallback(StyleSurface.HOME_SEARCH, home.value))
                        actual = bar.backgroundTintList!!.defaultColor
                    }
                    assertEquals(expected, actual)
                    val shown = until { activeWindowReady() && previewContains(expected) }
                    assertTrue(
                        if (shown) "" else fixtureDiagnostics("search fill ${String.format(Locale.ROOT, "#%08X", expected)}"),
                        shown,
                    )
                }

                checkSearch(defaultColor(lightContext, false))
                scenario.onActivity { home.value = SurfaceStyle(surface = 0xFF166140.toInt()) }
                checkSearch(0xFF166140.toInt())
                scenario.onActivity { search.value = SurfaceStyle(surface = 0xFF92466B.toInt()) }
                checkSearch(0xFF92466B.toInt())
                scenario.onActivity { search.value = SurfaceStyle() }
                checkSearch(0xFF166140.toInt())
                scenario.onActivity {
                    home.value = SurfaceStyle()
                    mode.value = ThemeMode.DARK
                    AppearancePreferences(darkContext).themeMode = ThemeMode.DARK
                    systemConfiguration.value = configurationFor(Configuration.UI_MODE_NIGHT_NO)
                }
                checkSearch(defaultColor(darkContext, true))
                scenario.onActivity {
                    systemPalette = systemPalette.copy(
                        dark = systemPalette.dark.copy(surfaceContainerHigh = Color(0xFF315477)),
                    )
                    lightContext.installPalette(systemPalette)
                    darkContext.installPalette(systemPalette)
                    scheme.value = scheme.value.copy(primary = Color(0xFF315477))
                }
                checkSearch(defaultColor(darkContext, true))

                val original = 0xFF999999.toInt()
                scenario.onActivity {
                    home.value = SurfaceStyle(accent = original, minimumAccentContrast = 50)
                    surface.value = StyleSurface.HOME
                }
                val sliderLabel = target.getString(R.string.settings_style_minimum_contrast)
                val homeFrameReady = until {
                    activeWindowReady() && find { node ->
                        val range = node.rangeInfo
                        node.contentDescription?.toString() == sliderLabel && range != null &&
                            range.min == MIN_STYLE_ACCENT_CONTRAST.toFloat() &&
                            range.max == MAX_STYLE_ACCENT_CONTRAST.toFloat() && range.current == 50f
                    } != null
                }
                assertTrue(if (homeFrameReady) "" else fixtureDiagnostics("HOME accent slider at 50"), homeFrameReady)

                fun checkHomeAccent(background: Int) {
                    val expected = currentAccent(original, effectiveAccentColor(original, background, 50))
                    instrumentation.waitForIdleSync()
                    val focused = until { activeWindowReady() }
                    assertTrue(if (focused) "" else fixtureDiagnostics(expected), focused)
                    var match = reveal { state(it) == expected }
                    if (match == null) {
                        until {
                            if (activeWindowReady()) match = find { state(it) == expected }
                            match != null
                        }
                    }
                    assertNotNull(
                        if (match != null) "" else fixtureDiagnostics("$expected on ${String.format(Locale.ROOT, "#%08X", background)}"),
                        match,
                    )
                }
                checkHomeAccent(defaultColor(darkContext, true))
                scenario.onActivity {
                    mode.value = ThemeMode.LIGHT
                    AppearancePreferences(lightContext).themeMode = ThemeMode.LIGHT
                    systemConfiguration.value = configurationFor(Configuration.UI_MODE_NIGHT_YES)
                }
                checkHomeAccent(defaultColor(lightContext, false))
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun homeAccentPreviewUsesIndependentSearchSurfaceInLightAndDarkThemes() {
        val file = "home-accent-regression-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val original = 0xFF999999.toInt()
        val home = mutableStateOf(SurfaceStyle(surface = AndroidColor.WHITE, accent = original, minimumAccentContrast = 50))
        val search = mutableStateOf(SurfaceStyle(surface = AndroidColor.BLACK))
        val dark = mutableStateOf(false)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides context) {
                            VesnaTheme(dark = dark.value) {
                                SurfaceStyleEditor(
                                    surface = StyleSurface.HOME, title = R.string.settings_home_screen,
                                    style = home.value, legacyStyle = null, homeSearchStyle = search.value,
                                    role = StyleColorRole.ACCENT, onRoleChange = {}, palette = LauncherPalette.VESNA,
                                    themeMode = if (dark.value) ThemeMode.DARK else ThemeMode.LIGHT,
                                    drawerBackground = DrawerBackgroundMode.THEME, apps = emptyList(),
                                    onColorChange = { _, _ -> }, onMinimumTextToneDifferenceChange = {},
                                )
                            }
                        }
                    }
                }
                instrumentation.waitForIdleSync()
                fun expectSearchBackground(background: Int) {
                    val expected = currentAccent(original, effectiveAccentColor(original, background, 50))
                    assertNotNull(reveal { state(it) == expected })
                }
                expectSearchBackground(AndroidColor.BLACK)
                scenario.onActivity { search.value = SurfaceStyle(surface = AndroidColor.WHITE) }
                expectSearchBackground(AndroidColor.WHITE)
                scenario.onActivity { home.value = home.value.copy(minimumAccentContrast = 20) }
                assertNotNull(reveal { state(it) == currentAccent(original, original) })
                assertEquals(AndroidColor.BLACK, readableStyleColor(original, AndroidColor.WHITE))
                val englishConfig = Configuration(target.resources.configuration).apply { setLocale(Locale.ENGLISH) }
                val englishContext = target.createConfigurationContext(englishConfig)
                assertEquals(
                    "Current accent #999999, adjusted to #999999",
                    englishContext.getString(R.string.settings_style_current_accent, "#999999", "#999999"),
                )
                scenario.onActivity {
                    home.value = home.value.copy(minimumAccentContrast = 50)
                    dark.value = true
                    home.value = home.value.copy(surface = AndroidColor.BLACK)
                    search.value = SurfaceStyle(surface = AndroidColor.WHITE)
                }
                expectSearchBackground(AndroidColor.WHITE)
                scenario.onActivity { search.value = SurfaceStyle(surface = AndroidColor.BLACK) }
                expectSearchBackground(AndroidColor.BLACK)
                assertEquals(original, home.value.accent)
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }
}
