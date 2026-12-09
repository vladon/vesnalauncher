package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.ColorUtils
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.IconPopupPalette
import dev.vladon.vesna.launcher.ui.popupArtworkAvailable
import dev.vladon.vesna.launcher.ui.shapedIconDrawable
import dev.vladon.vesna.launcher.ui.snapshotPopupArtwork
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SystemStyleSwatchesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val shades = listOf(10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900)

    private fun resourceFamilies(context: Context): List<List<Int>> = (1..3).map { family ->
        shades.map { shade ->
            context.resources.getIdentifier("system_accent${family}_$shade", "color", "android")
                .also { assertNotEquals("Missing platform accent resource", 0, it) }
        }
    }

    @Test
    fun filteredTextSwatchKeepsSavedIdentityAndReportsEffectiveColor() {
        val file = "text-swatch-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val prefs = SurfaceStylePreferences(context)
        val surface = StyleSurface.POPUP
        val style = mutableStateOf(prefs.get(surface))
        val background = mutableStateOf(Color(0xFFFBFBFB))
        val requested = textToneSuggestions(background.value, 20).last().toArgb()
        val automation = instrumentation.uiAutomation
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.isVisibleToUser && predicate(node)) return node
                for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it)?.let { found -> return found } }
                return null
            }
            return automation.rootInActiveWindow?.let(::visit)
        }
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5000
            do { if (condition()) return true; SystemClock.sleep(25) } while (SystemClock.uptimeMillis() < deadline)
            return condition()
        }
        fun swatch(): AccessibilityNodeInfo? {
            val shown = effectiveTextColor(requested, background.value.toArgb(), style.value.minimumTextToneDifference, style.value.minimumTextContrast)
            fun hex(value: Int) = "#%06X".format(Locale.ROOT, value and 0xFFFFFF)
            val label = if (shown == requested) target.getString(R.string.settings_style_color_value, hex(requested))
                else target.getString(R.string.settings_style_text_color_effective, hex(requested), hex(shown))
            val labelNode = find { it.contentDescription?.toString() == label } ?: return null
            return generateSequence(labelNode) { it.parent }.firstOrNull {
                it.isVisibleToUser && it.isCheckable
            }
        }
        fun revealSwatch(): AccessibilityNodeInfo? {
            swatch()?.let { return it }
            for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                for (step in 0 until 8) {
                    val scroll = find { it.isScrollable } ?: break
                    if (!scroll.performAction(action)) break
                    automation.waitForIdle(100, 2_000)
                    swatch()?.let { return it }
                }
            }
            return null
        }
        fun diagnostics(phase: String): String {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val dump = StringBuilder()
            dump.append("phase=").append(phase)
                .append(" requested=").append(requested)
                .append(" background=").append(background.value)
                .append(" style=").append(style.value)
                .append(" persisted=").append(prefs.get(surface))
                .append(" selection=").append(StyleSwatchSelections(context, "text_identity", StyleColorRole.TEXT).get())
                .append('\n')
            fun visit(node: AccessibilityNodeInfo, path: String) {
                val bounds = Rect().also(node::getBoundsInScreen)
                dump.append(path).append(" class=").append(node.className)
                    .append(" text=").append(node.text)
                    .append(" contentDescription=").append(node.contentDescription)
                    .append(" stateDescription=").append(AccessibilityNodeInfoCompat.wrap(node).stateDescription)
                    .append(" visible=").append(node.isVisibleToUser)
                    .append(" enabled=").append(node.isEnabled)
                    .append(" clickable=").append(node.isClickable)
                    .append(" checkable=").append(node.isCheckable)
                    .append(" checked=").append(node.isChecked)
                    .append(" selected=").append(node.isSelected)
                    .append(" scrollable=").append(node.isScrollable)
                    .append(" bounds=").append(bounds)
                    .append(" actions=").append(node.actionList.map { it.id })
                    .append('\n')
                for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it, "$path/$index") }
            }
            automation.rootInActiveWindow?.let { visit(it, "0") } ?: dump.append("No active accessibility root\n")
            return dump.toString()
        }
        fun expect(phase: String, condition: () -> Boolean) {
            val passed = until(condition)
            assertTrue(if (passed) "" else diagnostics(phase), passed)
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            CompositionLocalProvider(LocalContext provides context) {
                                VesnaTheme(dark = false) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        StyleColorPicker(
                                            role = StyleColorRole.TEXT,
                                            selected = style.value.text,
                                            previewSurface = background.value,
                                            palette = LauncherPalette.VESNA,
                                            minimumContrast = style.value.minimumTextContrast,
                                            minimumTextToneDifference = style.value.minimumTextToneDifference,
                                            onMinimumTextToneDifferenceChange = {
                                                prefs.setMinimumTextToneDifference(surface, it)
                                                style.value = prefs.get(surface)
                                            },
                                            selectionKey = "text_identity",
                                            onSelect = {
                                                prefs.set(surface, StyleColorRole.TEXT, it)
                                                style.value = prefs.get(surface)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                }
                install()
                expect("initial click") { revealSwatch()?.let { it.isClickable && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true }
                expect("initial selection and persisted color") { revealSwatch()?.let { it.isChecked || it.isSelected } == true && prefs.get(surface).text == requested }
                scenario.onActivity {
                    prefs.setMinimumTextToneDifference(surface, 50)
                    style.value = prefs.get(surface)
                }
                expect("filtered selection and persisted color") { revealSwatch()?.let { it.isChecked || it.isSelected } == true && prefs.get(surface).text == requested }
                scenario.onActivity { background.value = Color.Black }
                expect("background change selection and stored identity") {
                    revealSwatch()?.let { it.isChecked || it.isSelected } == true &&
                        StyleSwatchSelections(context, "text_identity", StyleColorRole.TEXT).get()?.color == requested
                }
                assertNotEquals(requested, effectiveTextColor(requested, android.graphics.Color.BLACK, 50, 45))
                scenario.recreate()
                style.value = SurfaceStylePreferences(context).get(surface)
                install()
                expect("recreated selection") { revealSwatch()?.let { it.isChecked || it.isSelected } == true }
                scenario.onActivity {
                    background.value = Color(0xFFFBFBFB)
                    prefs.setMinimumTextToneDifference(surface, 20)
                    style.value = prefs.get(surface)
                }
                expect("restored selection and persisted color") { revealSwatch()?.let { it.isChecked || it.isSelected } == true && prefs.get(surface).text == requested }
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun duplicateIconShadesKeepTheirPositionAcrossRecreation() {
        val file = "icon-swatch-${UUID.randomUUID()}"
        val stored = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val styles = SurfaceStylePreferences(stored)
        val selected = mutableStateOf<Int?>(null)
        val shades = IntArray(36) { android.graphics.Color.BLACK }
        val automation = instrumentation.uiAutomation
        fun node(index: Int): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val normal = target.getString(R.string.settings_style_icon_swatch_position, index / 12 + 1, index % 12 + 1)
            val checked = target.getString(R.string.settings_style_icon_swatch_position_selected, index / 12 + 1, index % 12 + 1)
            fun visit(value: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                val description = AccessibilityNodeInfoCompat.wrap(value).stateDescription?.toString()
                if (value.isVisibleToUser && value.isCheckable && (description == normal || description == checked)) return value
                for (i in 0 until value.childCount) value.getChild(i)?.let { visit(it)?.let { found -> return found } }
                return null
            }
            return automation.rootInActiveWindow?.let(::visit)
        }
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return true
                SystemClock.sleep(25)
            } while (SystemClock.uptimeMillis() < deadline)
            return false
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        selected.value = styles.get(StyleSurface.POPUP).popupIconPaletteIndex
                        val context = object : ContextWrapper(activity) {
                            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
                        }
                        activity.setContent {
                            CompositionLocalProvider(LocalContext provides context) {
                                VesnaTheme(dark = false) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        StyleColorPicker(
                                            role = StyleColorRole.SURFACE,
                                            selected = null,
                                            previewSurface = Color.White,
                                            palette = LauncherPalette.SYSTEM,
                                            minimumContrast = MIN_STYLE_TEXT_CONTRAST,
                                            onMinimumTextToneDifferenceChange = {},
                                            selectionKey = "surface_POPUP",
                                            iconPaletteEnabled = true,
                                            iconPalette = shades,
                                            iconPaletteIndex = selected.value,
                                            onIconPaletteSelect = { index ->
                                                styles.setPopupIconPaletteIndex(index)
                                                selected.value = index
                                            },
                                            onSelect = { color ->
                                                styles.set(StyleSurface.POPUP, StyleColorRole.SURFACE, color)
                                                selected.value = null
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                install()
                assertTrue(until { node(12)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { node(12)?.let { it.isChecked || it.isSelected } == true })
                assertFalse(requireNotNull(node(0)).let { it.isChecked || it.isSelected })
                assertEquals(12, SurfaceStylePreferences(stored).get(StyleSurface.POPUP).popupIconPaletteIndex)
                scenario.recreate()
                install()
                assertTrue(until { node(12)?.let { it.isChecked || it.isSelected } == true })
                assertFalse(requireNotNull(node(0)).let { it.isChecked || it.isSelected })
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun popupPreviewSkipsUnavailableCandidatesAndUsesFreshSelectedPackArtwork() {
        val serial = target.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val valid = AppKey(target.packageName, SettingsActivity::class.java.name, serial)
        val missing = AppKey("missing.${UUID.randomUUID()}", "MissingActivity", serial)
        assumeTrue(popupArtworkAvailable(target, valid))
        val candidates = listOf(
            LauncherApp(missing, "Missing", ColorDrawable(android.graphics.Color.RED)),
            LauncherApp(valid, "Available", ColorDrawable(android.graphics.Color.TRANSPARENT)),
        )
        val graph = VesnaApplication.graph(target)
        val observed = AtomicReference<IntArray?>()
        val expected = AtomicReference<IntArray?>()
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return true
                SystemClock.sleep(25)
            } while (SystemClock.uptimeMillis() < deadline)
            return false
        }
        val file = "popup-preview-${UUID.randomUUID()}"
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val isolatedContext = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
                    }
                    val actualAppearance = AppearancePreferences(activity)
                    val isolatedAppearance = AppearancePreferences(isolatedContext)
                    isolatedAppearance.iconPack = actualAppearance.iconPack
                    isolatedAppearance.iconShape = actualAppearance.iconShape
                    isolatedAppearance.customIconShape = actualAppearance.customIconShape
                    activity.lifecycleScope.launch {
                        val app = withContext(Dispatchers.IO) { graph.discovery.resolveSavedActivities(setOf(valid))[valid] }
                            ?: return@launch
                        val icon = app.icon ?: return@launch
                        val appearance = AppearancePreferences(isolatedContext)
                        val drawable = if (icon.constantState != null) {
                            shapedIconDrawable(icon, appearance.iconShape, appearance.customIconShape)
                        } else icon
                        val bitmap = snapshotPopupArtwork(drawable) ?: return@launch
                        try {
                            expected.set(withContext(Dispatchers.Default) { IconPopupPalette.fromBitmap(bitmap) })
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides isolatedContext) {
                            VesnaTheme(dark = false) {
                                val palette = rememberPopupIconPalette(candidates, emptySet())
                                androidx.compose.runtime.SideEffect { observed.set(palette) }
                            }
                        }
                    }
                }
                assertTrue("A later available personal app must supply the live selected-pack preview",
                    until { expected.get() != null && observed.get() != null })
                assertArrayEquals(expected.get(), observed.get())
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun fixedSurfacePaletteKeepsObservedOrderAndSelectionAfterRecreation() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val expected = listOf(
            0xFFFFFFFF, 0xFFF1F1F1, 0xFFE2E2E2, 0xFFC6C6C6, 0xFFABABAB, 0xFF919191,
            0xFFFCFCFC, 0xFFFEEDEE, 0xFFFFD9DF, 0xFFFFB2C0, 0xFFFF859F, 0xFFFE4E7F,
            0xFFFFFBF8, 0xFFFFEFD0, 0xFFFFDF99, 0xFFFABD00, 0xFFD8A200, 0xFFB88900,
            0xFFF5FFED, 0xFFC6FFBE, 0xFF94FA90, 0xFF78DC77, 0xFF5CC05E, 0xFF41A446,
            0xFFFCFCFF, 0xFFE8F1FF, 0xFFD0E4FE, 0xFF9CCAFF, 0xFF60B0FE, 0xFF1D95F1,
            0xFFFFFBFC, 0xFFF8EDFF, 0xFFECDCFF, 0xFFD4BAFF, 0xFFBD99FF, 0xFFA479F6,
            0xFFE61B61, 0xFFBC0049, 0xFF900036, 0xFF670024, 0xFF400013, 0xFF2B000A,
            0xFF987100, 0xFF785900, 0xFF5B4300, 0xFF402D00, 0xFF261A00, 0xFF180F00,
            0xFF21892F, 0xFF006E17, 0xFF00530F, 0xFF003907, 0xFF002203, 0xFF001501,
            0xFF007ACE, 0xFF0061A6, 0xFF00497F, 0xFF00325A, 0xFF001D36, 0xFF001226,
            0xFF895EDA, 0xFF6F43C0, 0xFF5727A6, 0xFF3E008E, 0xFF25005A, 0xFF170040,
            0xFF777777, 0xFF5E5E5E, 0xFF474747, 0xFF313030, 0xFF1B1B1B, 0xFF000000,
        ).map(Long::toInt)
        val deepGreen = 0xFF003907.toInt()
        val selectedIndex = 51
        val file = "fixed-surface-picker-${UUID.randomUUID()}"
        val automation = instrumentation.uiAutomation
        val ids = resourceFamilies(target).flatten()
        val replacements = ids.mapIndexed { index, id -> id to (0xFF102000.toInt() or index) }.toMap().toMutableMap()
        replacements[ids[0]] = deepGreen
        val resources = object : Resources(target.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getColor(id: Int, theme: Resources.Theme?): Int = replacements[id] ?: super.getColor(id, theme)
        }
        val storedContext = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val styles = SurfaceStylePreferences(storedContext)
        val selected = mutableStateOf<Int?>(null)
        val pickerScroll = java.util.concurrent.atomic.AtomicReference<androidx.compose.foundation.ScrollState?>()
        val labels = expected.map { argb ->
            target.getString(R.string.settings_style_color_value, String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF))
        }
        val systemStates = (0 until 36).flatMap { index ->
            listOf(R.string.settings_style_swatch_position, R.string.settings_style_swatch_position_selected).map {
                target.getString(it, index / 12 + 1, index % 12 + 1)
            }
        }.toSet()
        fun nodes(): List<AccessibilityNodeInfo> {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val result = mutableListOf<AccessibilityNodeInfo>()
            fun visit(node: AccessibilityNodeInfo) {
                if (node.isVisibleToUser) result.add(node)
                for (index in 0 until node.childCount) node.getChild(index)?.let(::visit)
            }
            automation.rootInActiveWindow?.let(::visit)
            return result
        }
        fun scroll(action: Int): Boolean {
            val state = requireNotNull(pickerScroll.get()) { "Picker scroll state was not installed" }
            val previous = state.value
            val step = (target.resources.displayMetrics.density * 50).toInt().coerceAtLeast(1)
            val destination = when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> (previous - step).coerceAtLeast(0)
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> (previous + step).coerceAtMost(state.maxValue)
                else -> error("Unexpected scroll action: $action")
            }
            if (destination == previous) return false
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { state.scrollTo(destination) }
            }
            instrumentation.waitForIdleSync()
            automation.waitForIdle(100, 2_000)
            return true
        }
        fun resetScroll() {
            val state = requireNotNull(pickerScroll.get()) { "Picker scroll state was not installed" }
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { state.scrollTo(0) }
            }
            instrumentation.waitForIdleSync()
            automation.waitForIdle(100, 2_000)
        }
        fun label(node: AccessibilityNodeInfo): String? {
            node.contentDescription?.toString()?.let { return it }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { label(it)?.let { value -> return value } }
            }
            return null
        }
        fun fixedNodes() = nodes().filter {
            it.isCheckable && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() !in systemStates &&
                label(it) != null
        }.sortedWith(compareBy(
            { Rect().also(it::getBoundsInScreen).centerY() },
            { Rect().also(it::getBoundsInScreen).centerX() },
        ))
        fun scanFixed(): Pair<List<String>, List<String>> {
            resetScroll()
            val seen = linkedSetOf<String>()
            val checked = linkedSetOf<String>()
            do {
                for (node in fixedNodes()) {
                    val label = requireNotNull(label(node))
                    seen.add(label)
                    if (node.isChecked || node.isSelected) checked.add(label)
                }
            } while (scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
            return seen.toList() to checked.toList()
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        val context = object : ContextWrapper(activity) {
                            override fun getResources() = resources
                            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
                        }
                        pickerScroll.set(null)
                        activity.setContent {
                            CompositionLocalProvider(LocalContext provides context) {
                                VesnaTheme(dark = false) {
                                    val scrollState = rememberScrollState()
                                    androidx.compose.runtime.SideEffect { pickerScroll.set(scrollState) }
                                    Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                                        StyleColorPicker(
                                            role = StyleColorRole.SURFACE,
                                            selected = selected.value,
                                            previewSurface = Color.White,
                                            palette = LauncherPalette.SYSTEM,
                                            minimumContrast = MIN_STYLE_TEXT_CONTRAST,
                                            onMinimumTextToneDifferenceChange = {},
                                            selectionKey = "surface_SETTINGS",
                                            onSelect = { color ->
                                                styles.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, color)
                                                selected.value = color
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    while (SystemClock.uptimeMillis() < deadline &&
                        (pickerScroll.get()?.viewportSize == null || pickerScroll.get()?.viewportSize == 0 ||
                            pickerScroll.get()?.maxValue == Int.MAX_VALUE)
                    ) {
                        SystemClock.sleep(25)
                    }
                    val measured = pickerScroll.get()
                    assertTrue("Picker must finish measuring its content",
                        measured != null && measured.viewportSize > 0 && measured.maxValue < Int.MAX_VALUE)
                }
                install()
                val deadline = SystemClock.uptimeMillis() + 5_000
                while (SystemClock.uptimeMillis() < deadline && nodes().none {
                        it.isCheckable && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() in systemStates
                    }) {
                    SystemClock.sleep(25)
                }
                assertTrue("System swatches must be rendered before scanning", nodes().any {
                    it.isCheckable && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() in systemStates
                })
                val (observed, initiallyChecked) = scanFixed()
                assertEquals("Fixed swatch count; observed=$observed", labels.size, observed.size)
                for (index in labels.indices) {
                    assertEquals("Fixed swatch position $index", labels[index], observed[index])
                }
                assertTrue(initiallyChecked.isEmpty())

                resetScroll()
                var tapped = false
                do {
                    val swatch = fixedNodes().firstOrNull { label(it) == labels[selectedIndex] }
                    if (swatch != null) {
                        tapped = swatch.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        break
                    }
                } while (scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                assertTrue("Deep green fixed swatch must be tappable", tapped)
                instrumentation.waitForIdleSync()
                assertEquals(deepGreen, SurfaceStylePreferences(storedContext).get(StyleSurface.SETTINGS).surface)
                assertEquals(
                    StyleSwatchSelection(StyleSwatchGroup.FIXED, selectedIndex, deepGreen),
                    StyleSwatchSelections(storedContext, "surface_SETTINGS", StyleColorRole.SURFACE).get(),
                )

                scenario.recreate()
                scenario.onActivity { selected.value = SurfaceStylePreferences(storedContext).get(StyleSurface.SETTINGS).surface }
                install()
                val (reopened, checked) = scanFixed()
                assertEquals("Reopened fixed swatch count; observed=$reopened", labels.size, reopened.size)
                for (index in labels.indices) {
                    assertEquals("Reopened fixed swatch position $index", labels[index], reopened[index])
                }
                assertEquals(listOf(labels[selectedIndex]), checked)
                resetScroll()
                val systemDuplicate = nodes().firstOrNull {
                    it.isCheckable && AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() in systemStates &&
                        label(it) == labels[selectedIndex]
                }
                assertTrue("The matching system swatch must be visible", systemDuplicate != null)
                assertFalse("The matching system swatch must not also be checked", systemDuplicate!!.isChecked || systemDuplicate.isSelected)
                assertEquals(deepGreen, SurfaceStylePreferences(storedContext).get(StyleSurface.SETTINGS).surface)
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun api31PaletteUsesAllNativeTonesInFamilyOrder() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val context = target.createConfigurationContext(Configuration(target.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            })
            val families = resourceFamilies(context)
            val swatches = loadSystemStyleSwatches(context, lightColorScheme())
            assertEquals(36, swatches.size)
            assertEquals("Repeated loads must yield the same ordered tones", swatches, loadSystemStyleSwatches(context, lightColorScheme()))
            for ((familyIndex, family) in families.withIndex()) {
                for ((shadeIndex, id) in family.withIndex()) {
                    assertEquals("family $familyIndex shade $shadeIndex", context.getColor(id), swatches[familyIndex * 12 + shadeIndex].toArgb())
                }
                val hct = FloatArray(3)
                ColorUtils.colorToM3HCT(context.getColor(family[6]), hct)
                val fallback = swatches[familyIndex * 12 + 11].toArgb()
                assertEquals("The final shade must be HCT tone 5 from native shade 500",
                    ColorUtils.M3HCTToColor(hct[0], hct[1], 5f), fallback)
                val lab = DoubleArray(3)
                ColorUtils.colorToLAB(fallback, lab)
                assertTrue("The missing shade must be a near-black tone", abs(lab[0] - 5.0) < 1.0)
            }
            val nativeValues = families.flatMap { family -> family.map(context::getColor) }
            for (indices in nativeValues.indices.groupBy { nativeValues[it] }.values.filter { it.size > 1 }) {
                for (index in indices) {
                    assertEquals(nativeValues[index], swatches[(index / 11) * 12 + index % 11].toArgb())
                }
            }
        }
    }

    @Test
    fun pre31KeepsTheExistingGeneratedFallback() {
        val scheme = lightColorScheme(primary = Color.Red, onSurfaceVariant = Color.Green, tertiary = Color.Blue)
        val expected = listOf(scheme.primary, scheme.onSurfaceVariant, scheme.tertiary).flatMap { seed ->
            List(12) { index ->
                val amount = 0.08f + 0.86f * index / 11
                if (amount < 0.5f) lerp(Color.White, seed, amount * 2) else lerp(seed, Color.Black, (amount - 0.5f) * 2)
            }
        }.distinct()
        assertEquals(expected, loadSystemStyleSwatches(target, scheme, Build.VERSION_CODES.R))
        assertNotEquals(expected, loadSystemStyleSwatches(target, scheme.copy(primary = Color.Cyan), Build.VERSION_CODES.R))
    }

    @Test
    fun recordedHctFixtureReportsExactComparisonWithoutAssumingConvergence() {
        val fixture = listOf(
            0xFF6076AC.toInt() to 0xFF000F32.toInt(),
            0xFF70778B.toInt() to 0xFF0A1121.toInt(),
            0xFF8C6D8C.toInt() to 0xFF1F0721.toInt(),
        )
        fun channelDeltas(candidate: Int, observed: Int) = intArrayOf(
            abs(android.graphics.Color.red(candidate) - android.graphics.Color.red(observed)),
            abs(android.graphics.Color.green(candidate) - android.graphics.Color.green(observed)),
            abs(android.graphics.Color.blue(candidate) - android.graphics.Color.blue(observed)),
        )
        val comparisons = fixture.map { (tone500, observed) ->
            val hct = FloatArray(3)
            ColorUtils.colorToM3HCT(tone500, hct)
            val candidate = ColorUtils.M3HCTToColor(hct[0], hct[1], 5f)
            val lab = DoubleArray(3)
            ColorUtils.colorToLAB(candidate, lab)
            assertEquals(255, android.graphics.Color.alpha(candidate))
            assertTrue("Candidate must actually be tone 5", abs(lab[0] - 5.0) < 1.0)
            val deltas = channelDeltas(candidate, observed)
            assertTrue(
                String.format(Locale.ROOT, "Recorded fixture: candidate=%08X observed=%08X RGB deltas=%s", candidate, observed, deltas.contentToString()),
                deltas.all { it <= 1 },
            )
            candidate to observed
        }
        Log.i("SystemStyleSwatchesTest", comparisons.joinToString { (candidate, observed) ->
            val deltas = channelDeltas(candidate, observed)
            String.format(Locale.ROOT, "HCT=%08X observed=%08X matches=%s RGB deltas=(%d,%d,%d) maxDelta=%d",
                candidate, observed, candidate == observed, deltas[0], deltas[1], deltas[2],
                deltas.maxOrNull())
        })
    }

    @Test
    fun legacyFixedSelectionStaysInItsGroupAfterPaletteReorder() {
        val file = "legacy-fixed-selection-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val black = Color.Black.toArgb()
            val role = StyleColorRole.SURFACE
            val legacy = StyleSwatchSelection(StyleSwatchGroup.FIXED, 5, black)
            SurfaceStylePreferences(context).set(StyleSurface.SETTINGS, role, black)
            StyleSwatchSelections(context, "surface_SETTINGS", role).set(legacy)

            val groups = listOf(
                StyleSwatchGroup.SYSTEM to listOf(Color.Black),
                StyleSwatchGroup.FIXED to novaFixedStyleColors,
            )
            val selected = SurfaceStylePreferences(context).get(StyleSurface.SETTINGS).surface
            val preferred = StyleSwatchSelections(context, "surface_SETTINGS", role).get()
            assertEquals(black, selected)
            assertEquals(legacy, preferred)
            assertEquals(StyleSwatchSelection(StyleSwatchGroup.FIXED, 71, black),
                selectedStyleSwatch(selected, preferred, groups))
            assertNull(selectedStyleSwatch(selected, StyleSwatchSelection(StyleSwatchGroup.CUSTOM, -1, black), groups))

            val withoutFixedBlack = listOf(
                StyleSwatchGroup.SYSTEM to listOf(Color.Black),
                StyleSwatchGroup.FIXED to listOf(Color.White),
            )
            assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 0, black),
                selectedStyleSwatch(selected, preferred, withoutFixedBlack))
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun duplicateIdentitySurvivesReopenAndFallsBackWithoutChangingTheColor() {
        val file = "swatch-selection-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        try {
            val styles = SurfaceStylePreferences(context)
            val appearance = AppearancePreferences(context)
            val role = StyleColorRole.SURFACE
            val duplicate = 0xFF123456.toInt()
            val system = MutableList(36) { Color(0xFF000000.toInt() or it) }.apply {
                this[0] = Color(duplicate)
                this[12] = Color(duplicate)
                this[24] = Color(duplicate)
            }
            val fixed = listOf(Color(duplicate), Color.White)
            val groups = listOf(StyleSwatchGroup.SYSTEM to system, StyleSwatchGroup.FIXED to fixed)
            styles.set(StyleSurface.SETTINGS, role, duplicate)
            val store = StyleSwatchSelections(context, "surface_SETTINGS", role)
            assertNull(store.get())
            assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 0, duplicate),
                selectedStyleSwatch(styles.get(StyleSurface.SETTINGS).surface, null, groups))

            val clicked = StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 12, duplicate)
            store.set(clicked)
            val reopened = StyleSwatchSelections(context, "surface_SETTINGS", role)
            assertEquals(clicked, selectedStyleSwatch(SurfaceStylePreferences(context).get(StyleSurface.SETTINGS).surface, reopened.get(), groups))
            appearance.palette = LauncherPalette.CUSTOM
            appearance.themeMode = ThemeMode.DARK
            assertEquals(duplicate, SurfaceStylePreferences(context).get(StyleSurface.SETTINGS).surface)
            assertEquals(clicked, selectedStyleSwatch(duplicate, reopened.get(), groups))
            assertNull(StyleSwatchSelections(context, "surface_HOME", role).get())
            assertNull(StyleSwatchSelections(context, "surface_SETTINGS", StyleColorRole.ACCENT).get())

            val changedSystem = system.toMutableList().apply { this[12] = Color.Yellow }
            val changedGroups = listOf(StyleSwatchGroup.SYSTEM to changedSystem, StyleSwatchGroup.FIXED to fixed)
            assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 0, duplicate), selectedStyleSwatch(duplicate, reopened.get(), changedGroups))
            assertNull(selectedStyleSwatch(null, reopened.get(), groups))
            assertNull(selectedStyleSwatch(0xFF654321.toInt(), reopened.get(), groups))
            assertEquals(duplicate, SurfaceStylePreferences(context).get(StyleSurface.SETTINGS).surface)

            val customChoice = StyleSwatchSelection(StyleSwatchGroup.CUSTOM, -1, duplicate)
            reopened.set(customChoice)
            assertEquals(customChoice, StyleSwatchSelections(context, "surface_SETTINGS", role).get())
            assertNull(selectedStyleSwatch(duplicate, customChoice, groups))
            assertNull(selectedStyleSwatch(duplicate, customChoice, changedGroups))
            assertEquals(duplicate, SurfaceStylePreferences(context).get(StyleSurface.SETTINGS).surface)
            styles.set(StyleSurface.SETTINGS, role, null)
            reopened.set(null)
            assertNull(selectedStyleSwatch(styles.get(StyleSurface.SETTINGS).surface, reopened.get(), groups))
            styles.set(StyleSurface.SETTINGS, role, duplicate)
            assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 0, duplicate),
                selectedStyleSwatch(styles.get(StyleSurface.SETTINGS).surface, reopened.get(), groups))
            val fixedChoice = StyleSwatchSelection(StyleSwatchGroup.FIXED, 0, duplicate)
            reopened.set(fixedChoice)
            assertEquals(fixedChoice, selectedStyleSwatch(duplicate, StyleSwatchSelections(context, "surface_SETTINGS", role).get(), groups))
            reopened.set(null)
            assertNull(reopened.get())
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun accentFixedSwatchesFollowThemeAndThreshold() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val file = "accent-fixed-${UUID.randomUUID()}"
        val ids = resourceFamilies(target).flatten().toSet()
        val resources = object : Resources(target.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getColor(id: Int, theme: Resources.Theme?): Int =
                if (id in ids) android.graphics.Color.GRAY else super.getColor(id, theme)
        }
        val context = object : ContextWrapper(target) {
            override fun getResources() = resources
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val dark = mutableStateOf(false)
        val minimum = mutableStateOf(20)
        val automation = instrumentation.uiAutomation
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.isVisibleToUser && predicate(node)) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it)?.let { found -> return found } }
                return null
            }
            return automation.rootInActiveWindow?.let(::visit)
        }
        fun label(node: AccessibilityNodeInfo): String? {
            node.contentDescription?.toString()?.let { return it }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { label(it)?.let { value -> return value } }
            }
            return null
        }
        fun diagnostics(): String {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val lines = mutableListOf<String>()
            fun visit(node: AccessibilityNodeInfo, path: String) {
                if (lines.size >= 250) return
                if (node.isVisibleToUser && (node.isScrollable || node.isCheckable || node.contentDescription != null)) {
                    val bounds = Rect().also(node::getBoundsInScreen)
                    lines.add("$path bounds=$bounds scrollable=${node.isScrollable} checkable=${node.isCheckable} checked=${node.isChecked} label=${label(node)} stateDescription=${AccessibilityNodeInfoCompat.wrap(node).stateDescription} actions=${node.actionList.map { it.id }}")
                }
                for (i in 0 until node.childCount) {
                    if (lines.size >= 250) break
                    node.getChild(i)?.let { visit(it, "$path/$i") }
                }
            }
            automation.rootInActiveWindow?.let { visit(it, "0") }
            return lines.joinToString("\n")
        }
        fun hasColor(color: String): Boolean {
            val expected = target.getString(R.string.settings_style_color_value, color)
            for (i in 0 until 40) {
                val scroll = find { it.isScrollable } ?: break
                if (!scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) break
                automation.waitForIdle(50, 2000)
            }
            for (i in 0 until 40) {
                if (find { it.isCheckable && label(it) == expected } != null) return true
                val scroll = find { it.isScrollable } ?: break
                if (!scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break
                automation.waitForIdle(50, 2000)
            }
            return find { it.isCheckable && label(it) == expected } != null
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalContext provides context) {
                            VesnaTheme(dark = dark.value) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                    StyleColorPicker(
                                        role = StyleColorRole.ACCENT, selected = null,
                                        previewSurface = if (dark.value) Color.Black else Color.White,
                                        palette = LauncherPalette.SYSTEM, minimumContrast = 45,
                                        onMinimumTextToneDifferenceChange = {}, selectionKey = "accent_fixed",
                                        minimumAccentContrast = minimum.value,
                                        onMinimumAccentContrastChange = { minimum.value = it },
                                        dark = dark.value, onSelect = {},
                                    )
                                }
                            }
                        }
                    }
                }
                instrumentation.waitForIdleSync()
                fun assertColor(color: String, expected: Boolean) {
                    val actual = hasColor(color)
                    if (actual != expected) {
                        val message = "Expected $color ${if (expected) "present" else "absent"}; dark=${dark.value}, threshold=${minimum.value}\n${diagnostics()}"
                        assertEquals(message, expected, actual)
                    }
                }
                assertColor("#FE4E7F", true)
                assertColor("#BC0049", true)
                scenario.onActivity { minimum.value = 50 }
                instrumentation.waitForIdleSync()
                assertColor("#FE4E7F", false)
                assertColor("#BC0049", true)
                scenario.onActivity { dark.value = true; minimum.value = 20 }
                instrumentation.waitForIdleSync()
                assertColor("#FFD9DF", true)
                assertColor("#BC0049", true)
                scenario.onActivity { minimum.value = 50 }
                instrumentation.waitForIdleSync()
                assertColor("#FFD9DF", true)
                assertColor("#BC0049", false)
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun duplicateAdjustedAccentSwatchesKeepTheChosenIdentity() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val file = "accent-duplicates-${UUID.randomUUID()}"
        val ids = resourceFamilies(target).first()
        val original = 0xFF999999.toInt()
        val resources = object : Resources(target.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getColor(id: Int, theme: Resources.Theme?): Int =
                if (id == ids[3] || id == ids[4]) original else super.getColor(id, theme)
        }
        val context = object : ContextWrapper(target) {
            override fun getResources() = resources
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val prefs = SurfaceStylePreferences(context)
        val surface = StyleSurface.SETTINGS
        prefs.setMinimumAccentContrast(surface, 50)
        val style = mutableStateOf(prefs.get(surface))
        val automation = instrumentation.uiAutomation
        fun node(shade: Int): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val position = target.getString(R.string.settings_style_swatch_position, 1, shade)
            val selectedPosition = target.getString(R.string.settings_style_swatch_position_selected, 1, shade)
            fun visit(value: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                val description = AccessibilityNodeInfoCompat.wrap(value).stateDescription?.toString().orEmpty()
                if (value.isVisibleToUser && value.isCheckable && (description.contains(position) || description.contains(selectedPosition))) return value
                for (i in 0 until value.childCount) value.getChild(i)?.let { visit(it)?.let { found -> return found } }
                return null
            }
            return automation.rootInActiveWindow?.let(::visit)
        }
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5000
            do { if (condition()) return true; SystemClock.sleep(25) } while (SystemClock.uptimeMillis() < deadline)
            return condition()
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            CompositionLocalProvider(LocalContext provides context) {
                                VesnaTheme(dark = false) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        StyleColorPicker(
                                            role = StyleColorRole.ACCENT, selected = style.value.accent,
                                            previewSurface = style.value.surface?.let(::Color) ?: Color.White, palette = LauncherPalette.SYSTEM,
                                            minimumContrast = style.value.minimumTextContrast, onMinimumTextToneDifferenceChange = {},
                                            selectionKey = "accent_duplicate",
                                            minimumAccentContrast = style.value.minimumAccentContrast, dark = false,
                                            onSelect = { prefs.set(surface, StyleColorRole.ACCENT, it); style.value = prefs.get(surface) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                }
                install()
                assertTrue(until { node(4) != null && node(5) != null })
                assertTrue(requireNotNull(node(5)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { prefs.get(surface).accent == original && node(5)?.isChecked == true })
                assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 4, original),
                    StyleSwatchSelections(context, "accent_duplicate", StyleColorRole.ACCENT).get())
                assertFalse(requireNotNull(node(4)).isChecked)
                scenario.recreate()
                style.value = SurfaceStylePreferences(context).get(surface)
                install()
                assertTrue(until { node(5)?.isChecked == true && node(4)?.isChecked == false })
                scenario.onActivity { prefs.set(surface, StyleColorRole.SURFACE, android.graphics.Color.BLACK); style.value = prefs.get(surface) }
                assertTrue(until { node(5)?.isChecked == true && node(4)?.isChecked == false })
                scenario.onActivity { prefs.setMinimumAccentContrast(surface, 20); style.value = prefs.get(surface) }
                assertTrue(until { node(5)?.isChecked == true && node(4)?.isChecked == false })
                assertEquals(original, prefs.get(surface).accent)
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun accentContrastControlsPersistAndRestoreCustomSelectionAcrossRecreation() {
        val file = "accent-picker-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val prefs = SurfaceStylePreferences(context)
        val surface = StyleSurface.SETTINGS
        val original = 0xFF999999.toInt()
        prefs.set(surface, StyleColorRole.ACCENT, original)
        prefs.setMinimumTextContrast(surface, 63)
        StyleSwatchSelections(context, "accent_test", StyleColorRole.ACCENT)
            .set(StyleSwatchSelection(StyleSwatchGroup.CUSTOM, -1, original))
        val style = mutableStateOf(prefs.get(surface))
        val dark = mutableStateOf(false)
        val direction = mutableStateOf(LayoutDirection.Rtl)
        val automation = instrumentation.uiAutomation
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.isVisibleToUser && predicate(node)) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it)?.let { found -> return found } }
                return null
            }
            return automation.rootInActiveWindow?.let(::visit)
        }
        fun slider() = find {
            it.rangeInfo?.min == 20f && it.rangeInfo?.max == 50f &&
                it.actionList.any { action -> action.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id }
        }
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5000
            do {
                if (condition()) return true
                SystemClock.sleep(25)
            } while (SystemClock.uptimeMillis() < deadline)
            return condition()
        }
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            CompositionLocalProvider(LocalContext provides context, LocalLayoutDirection provides direction.value) {
                                VesnaTheme(dark = dark.value) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        StyleColorPicker(
                                            role = StyleColorRole.ACCENT,
                                            selected = style.value.accent,
                                            previewSurface = if (dark.value) Color.Black else Color.White,
                                            palette = LauncherPalette.VESNA,
                                            minimumContrast = style.value.minimumTextContrast,
                                            onMinimumTextToneDifferenceChange = { prefs.setMinimumTextToneDifference(surface, it); style.value = prefs.get(surface) },
                                            selectionKey = "accent_test",
                                            minimumAccentContrast = style.value.minimumAccentContrast,
                                            onMinimumAccentContrastChange = { prefs.setMinimumAccentContrast(surface, it); style.value = prefs.get(surface) },
                                            dark = dark.value,
                                            onSelect = { prefs.set(surface, StyleColorRole.ACCENT, it); style.value = prefs.get(surface) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                }
                fun setProgress(value: Int) {
                    assertTrue(until { slider() != null })
                    assertTrue(requireNotNull(slider()).performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                        Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value.toFloat()) },
                    ))
                    assertTrue(until { prefs.get(surface).minimumAccentContrast == value })
                }
                install()
                assertTrue(until { slider()?.rangeInfo?.current == 20f })
                val increaseLabel = target.getString(R.string.settings_style_contrast_increase)
                assertTrue(requireNotNull(find { it.contentDescription?.toString() == increaseLabel }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { prefs.get(surface).minimumAccentContrast == 21 })
                setProgress(50)
                assertEquals(original, prefs.get(surface).accent)
                assertEquals(63, prefs.get(surface).minimumTextContrast)
                assertNotEquals(original, prefs.get(surface).effectiveAccent(original, android.graphics.Color.WHITE))
                scenario.recreate()
                style.value = SurfaceStylePreferences(context).get(surface)
                install()
                assertTrue(until { slider()?.rangeInfo?.current == 50f })
                assertEquals(StyleSwatchSelection(StyleSwatchGroup.CUSTOM, -1, original),
                    StyleSwatchSelections(context, "accent_test", StyleColorRole.ACCENT).get())
                setProgress(20)
                assertEquals(original, prefs.get(surface).accent)
                assertEquals(original, prefs.get(surface).effectiveAccent(original, android.graphics.Color.WHITE))
                for (isDark in listOf(false, true)) {
                    for (layout in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                        scenario.onActivity { dark.value = isDark; direction.value = layout }
                        assertTrue(until { slider()?.rangeInfo?.current == 20f })
                        val bounds = Rect().also(requireNotNull(slider())::getBoundsInScreen)
                        assertTrue(bounds.width() >= (48 * target.resources.displayMetrics.density).toInt() - 1)
                    }
                }
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }

    @Test
    fun duplicateTapAndReopenKeepOneAccessibleSelectionInRtlAndBothThemes() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val automation = instrumentation.uiAutomation
        val file = "swatch-picker-${UUID.randomUUID()}"
        val ids = resourceFamilies(target)
        val duplicate = 0xFF123456.toInt()
        val replacements = ids.flatten().associateWith { target.getColor(it) }.toMutableMap()
        for (family in ids) replacements[family[0]] = duplicate
        val resources = object : Resources(target.assets, target.resources.displayMetrics, target.resources.configuration) {
            override fun getColor(id: Int, theme: Resources.Theme?): Int = replacements[id] ?: super.getColor(id, theme)
        }
        val storedContext = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
        }
        val styles = SurfaceStylePreferences(storedContext)
        val selected = mutableStateOf<Int?>(null)
        val dark = mutableStateOf(false)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val palette = mutableStateOf(LauncherPalette.SYSTEM)
        val configuration = mutableStateOf(Configuration(target.resources.configuration))
        fun state(index: Int, checked: Boolean) = target.getString(
            if (checked) R.string.settings_style_swatch_position_selected else R.string.settings_style_swatch_position,
            index / 12 + 1, index % 12 + 1,
        )
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.isVisibleToUser && predicate(node)) return node
                for (index in 0 until node.childCount) node.getChild(index)?.let { search(it)?.let { result -> return result } }
                return null
            }
            return automation.rootInActiveWindow?.let(::search)
        }
        fun hasVisibleLabel(node: AccessibilityNodeInfo, label: String): Boolean {
            if (node.isVisibleToUser && node.contentDescription?.toString() == label) return true
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { if (hasVisibleLabel(it, label)) return true }
            }
            return false
        }
        fun swatch(index: Int, color: Int? = duplicate): AccessibilityNodeInfo? {
            val label = color?.let { argb ->
                target.getString(R.string.settings_style_color_value, String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF))
            }
            return find { node ->
                val description = AccessibilityNodeInfoCompat.wrap(node).stateDescription?.toString()
                node.isEnabled && node.isCheckable && (node.isClickable || node.isChecked || node.isSelected) &&
                    (description == state(index, false) || description == state(index, true)) &&
                    (label == null || hasVisibleLabel(node, label))
            }
        }
        fun reveal(index: Int, color: Int? = duplicate): AccessibilityNodeInfo? {
            for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                for (step in 0..24) {
                    swatch(index, color)?.let { return it }
                    val scroll = find { it.isScrollable } ?: break
                    if (!scroll.performAction(action)) break
                    automation.waitForIdle(100, 2_000)
                }
            }
            return swatch(index, color)
        }
        fun control(text: String): AccessibilityNodeInfo? = find {
            it.text?.toString() == text || it.contentDescription?.toString() == text
        }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
        fun revealControl(text: String): AccessibilityNodeInfo? {
            for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                for (step in 0..24) {
                    control(text)?.let { return it }
                    val scroll = find { it.isScrollable } ?: break
                    if (!scroll.performAction(action)) break
                    automation.waitForIdle(100, 2_000)
                }
            }
            return control(text)
        }
        fun hierarchy(index: Int): String {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val description = StringBuilder("targetIndex=$index targetState=${state(index, false)}\n")
            val resource = ids.getOrNull(index / 12)?.getOrNull(index % 12)
            if (resource != null) {
                description.append("fixtureResource=").append(resource)
                    .append(" fixtureColor=").append(replacements[resource]?.let { String.format(Locale.ROOT, "#%08X", it) })
                    .append('\n')
            }
            fun append(node: AccessibilityNodeInfo, path: String) {
                val bounds = Rect().also(node::getBoundsInScreen)
                description.append(path)
                    .append(" class=").append(node.className)
                    .append(" visible=").append(node.isVisibleToUser)
                    .append(" enabled=").append(node.isEnabled)
                    .append(" clickable=").append(node.isClickable)
                    .append(" checkable=").append(node.isCheckable)
                    .append(" checked=").append(node.isChecked)
                    .append(" selected=").append(node.isSelected)
                    .append(" scrollable=").append(node.isScrollable)
                    .append(" bounds=").append(bounds)
                    .append(" text=").append(node.text)
                    .append(" contentDescription=").append(node.contentDescription)
                    .append(" stateDescription=").append(AccessibilityNodeInfoCompat.wrap(node).stateDescription)
                    .append(" actions=").append(node.actionList.joinToString { "${it.id}:${it.label}" })
                    .append('\n')
                for (child in 0 until node.childCount) node.getChild(child)?.let { append(it, "$path/$child") }
            }
            val root = automation.rootInActiveWindow
            if (root == null) description.append("No active accessibility root\n") else append(root, "0")
            return description.toString()
        }
        fun until(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do {
                if (condition()) return true
                SystemClock.sleep(25)
            } while (SystemClock.uptimeMillis() < deadline)
            return false
        }
        fun isChecked(node: AccessibilityNodeInfo?) = node?.let { it.isChecked || it.isSelected } == true
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun install() {
                    scenario.onActivity { activity ->
                        val context = object : ContextWrapper(activity) {
                            override fun getResources() = resources
                            override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
                        }
                        assertEquals(
                            "The injected second-family color must reach the picker fixture",
                            duplicate,
                            loadSystemStyleSwatches(context, lightColorScheme())[12].toArgb(),
                        )
                        activity.setContent {
                            CompositionLocalProvider(
                                LocalContext provides context,
                                LocalConfiguration provides configuration.value,
                                LocalLayoutDirection provides direction.value,
                            ) {
                                VesnaTheme(dark = dark.value) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        StyleColorPicker(
                                            role = StyleColorRole.SURFACE,
                                            selected = selected.value,
                                            previewSurface = Color.White,
                                            palette = palette.value,
                                            minimumContrast = MIN_STYLE_TEXT_CONTRAST,
                                            onMinimumTextToneDifferenceChange = {},
                                            selectionKey = "surface_SETTINGS",
                                            onSelect = { color ->
                                                styles.set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, color)
                                                selected.value = color
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                install()
                val initialHierarchy = hierarchy(12)
                val tappedSecond = until { reveal(12)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
                assertTrue(
                    if (tappedSecond) "" else "Second duplicate must be tappable\nBefore search:\n$initialHierarchy\nAfter search:\n${hierarchy(12)}",
                    tappedSecond,
                )
                assertEquals(duplicate, styles.get(StyleSurface.SETTINGS).surface)
                assertTrue(until { isChecked(reveal(12)) })
                assertFalse(isChecked(requireNotNull(reveal(0))))
                assertFalse(isChecked(requireNotNull(reveal(24))))
                assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 12, duplicate),
                    StyleSwatchSelections(storedContext, "surface_SETTINGS", StyleColorRole.SURFACE).get())
                assertTrue("Tapping the same color in another family must move the check", until {
                    reveal(0)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertTrue(until { isChecked(reveal(0)) })
                assertFalse(isChecked(requireNotNull(reveal(12))))
                assertEquals(duplicate, styles.get(StyleSurface.SETTINGS).surface)
                assertEquals(StyleSwatchSelection(StyleSwatchGroup.SYSTEM, 0, duplicate),
                    StyleSwatchSelections(storedContext, "surface_SETTINGS", StyleColorRole.SURFACE).get())
                assertTrue(until { reveal(12)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { isChecked(reveal(12)) })

                scenario.onActivity {
                    direction.value = LayoutDirection.Rtl
                    dark.value = true
                    palette.value = LauncherPalette.CUSTOM
                }
                assertTrue(until { isChecked(reveal(12)) })
                assertFalse(isChecked(requireNotNull(reveal(0))))
                val firstBounds = Rect().also { requireNotNull(reveal(0)).getBoundsInScreen(it) }
                val secondBounds = Rect().also { requireNotNull(swatch(1, null)).getBoundsInScreen(it) }
                assertTrue("RTL must lay out the first shade to the right of the second", firstBounds.centerX() > secondBounds.centerX())
                scenario.recreate()
                scenario.onActivity { selected.value = SurfaceStylePreferences(storedContext).get(StyleSurface.SETTINGS).surface }
                install()
                assertTrue("The same duplicate must stay selected after recreation", until { isChecked(reveal(12)) })
                assertFalse(isChecked(requireNotNull(reveal(0))))

                scenario.onActivity {
                    for (family in ids) replacements[family[0]] = 0xFF654321.toInt()
                    configuration.value = Configuration(configuration.value).apply { fontScale += 0.01f }
                }
                val changedColor = 0xFF654321.toInt()
                assertTrue("Updated platform resources must reach the picker", until { reveal(12, changedColor) != null })
                assertFalse("A changed system shade must not select a different ARGB", isChecked(requireNotNull(reveal(12, changedColor))))
                assertEquals(duplicate, styles.get(StyleSurface.SETTINGS).surface)
                scenario.onActivity {
                    for (family in ids) replacements[family[0]] = duplicate
                    configuration.value = Configuration(configuration.value).apply { fontScale += 0.01f }
                }
                assertTrue("Restoring the palette should restore the chosen position", until { isChecked(reveal(12)) })
                val customLabel = target.getString(R.string.settings_style_custom_color)
                assertTrue("Custom color must open", until {
                    revealControl(customLabel)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertTrue(until { find { it.isEditable } != null })
                assertTrue(requireNotNull(find { it.isEditable }).performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "123456") },
                ))
                assertTrue("The custom value must save", until {
                    control(target.getString(R.string.rename_save))?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertTrue(until { find { it.isEditable } == null })
                assertEquals(duplicate, styles.get(StyleSurface.SETTINGS).surface)
                assertEquals(StyleSwatchSelection(StyleSwatchGroup.CUSTOM, -1, duplicate),
                    StyleSwatchSelections(storedContext, "surface_SETTINGS", StyleColorRole.SURFACE).get())
                scenario.onActivity {
                    for (family in ids) replacements[family[0]] = changedColor
                    configuration.value = Configuration(configuration.value).apply { fontScale += 0.01f }
                }
                assertTrue(until { reveal(12, changedColor) != null })
                assertFalse(isChecked(requireNotNull(reveal(12, changedColor))))
                assertEquals(duplicate, styles.get(StyleSurface.SETTINGS).surface)
                scenario.onActivity {
                    for (family in ids) replacements[family[0]] = duplicate
                    configuration.value = Configuration(configuration.value).apply { fontScale += 0.01f }
                }
                assertTrue(until { reveal(12) != null })
                for (index in listOf(0, 12, 24)) {
                    assertFalse("A custom value must not claim any matching swatch", isChecked(requireNotNull(reveal(index))))
                }

                // Closing and reopening the picker must not turn an explicit custom value into a legacy choice.
                scenario.onActivity { it.setContent { } }
                install()
                for (index in listOf(0, 12, 24)) assertFalse(isChecked(requireNotNull(reveal(index))))
                scenario.onActivity {
                    palette.value = LauncherPalette.SYSTEM
                    dark.value = false
                }
                scenario.recreate()
                scenario.onActivity { selected.value = SurfaceStylePreferences(storedContext).get(StyleSurface.SETTINGS).surface }
                install()
                assertEquals(duplicate, styles.get(StyleSurface.SETTINGS).surface)
                for (index in listOf(0, 12, 24)) assertFalse(isChecked(requireNotNull(reveal(index))))

                val themeDefault = target.getString(R.string.settings_style_theme_default)
                assertTrue("Reset must select the theme default", until {
                    revealControl(themeDefault)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                })
                assertTrue(until { styles.get(StyleSurface.SETTINGS).surface == null })
                assertNull(StyleSwatchSelections(storedContext, "surface_SETTINGS", StyleColorRole.SURFACE).get())
                assertTrue(until { reveal(12)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true })
                assertTrue(until { isChecked(reveal(12)) })
                assertEquals(duplicate, styles.get(StyleSurface.SETTINGS).surface)
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }
}
