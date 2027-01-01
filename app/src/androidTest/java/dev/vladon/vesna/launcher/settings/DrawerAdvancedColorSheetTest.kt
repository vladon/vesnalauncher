package dev.vladon.vesna.launcher.settings

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerAdvancedColorSheetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation
    private val commits = AtomicInteger()
    private val dismissals = AtomicInteger()
    private val committedColor = AtomicInteger()
    private var showing by mutableStateOf(true)
    private var showReferenceDialog by mutableStateOf(false)
    private var registry = SaveableStateRegistry(null) { true }
    private var initialColor = Color.RED
    private var rtl = false
    private var largeText = false
    private var dark = false
    private var keepOpenOnConfirm = false
    private var localizedContext: Context? = null

    @Test
    fun sheetUsesNaturalHeightAndKeepsControlsReachable() {
        launch(Color.WHITE, waitForSheet = false).use { scenario ->
            val labels = listOf(
                R.string.settings_style_hue,
                R.string.settings_style_saturation,
                R.string.settings_style_brightness,
            ).map(::text)
            var density = 0f
            var fontScale = 0f
            val frame = Rect()
            var previous: List<Rect>? = null
            var stableSince = 0L
            var headerBounds: Rect? = null
            var viewportBounds: Rect? = null
            var initiallyScrollable = false
            assertTrue("Sheet did not settle", until {
                val nodes = visibleNodes()
                val header = nodes.firstOrNull {
                    it.isClickable && it.contentDescription?.toString() == text(R.string.rename_save)
                } ?: return@until false
                val hex = nodes.firstOrNull {
                    it.isClickable && !it.isEditable && it.contentDescription?.toString() == text(R.string.drawer_color_hex)
                } ?: return@until false
                val viewport = nodes.firstOrNull {
                    it.className?.toString() == "android.widget.ScrollView" && it.rangeInfo == null
                } ?: return@until false
                val current = listOf(
                    Rect().also(header::getBoundsInScreen),
                    Rect().also(hex::getBoundsInScreen),
                    Rect().also(viewport::getBoundsInScreen),
                )
                if (current != previous) {
                    previous = current
                    stableSince = SystemClock.uptimeMillis()
                    return@until false
                }
                val stable = SystemClock.uptimeMillis() - stableSince >= 300
                if (stable) {
                    headerBounds = current[0]
                    viewportBounds = current[2]
                    initiallyScrollable = viewport.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
                }
                stable
            })
            scenario.onActivity {
                density = it.resources.displayMetrics.density
                fontScale = it.resources.configuration.fontScale
                it.window.decorView.getWindowVisibleDisplayFrame(frame)
            }
            val viewport = requireNotNull(viewportBounds)
            val header = requireNotNull(headerBounds)
            val minimum = ceil(48f * density).toInt() - 1
            fun fullyVisible(node: AccessibilityNodeInfo): Boolean {
                val bounds = Rect().also(node::getBoundsInScreen)
                return bounds.width() >= minimum && bounds.height() >= minimum && viewport.contains(bounds)
            }
            fun slider(nodes: List<AccessibilityNodeInfo>, label: String): AccessibilityNodeInfo? =
                nodes.firstOrNull { it.rangeInfo != null && it.contentDescription?.toString() == label }

            // At ordinary text size, this window has room for the complete sheet without scrolling.
            if (fontScale <= 1f && frame.height() >= 650f * density && frame.width() >= 360f * density) {
                var lastBounds = ""
                val allVisible = until {
                    val nodes = visibleNodes()
                    val targets = labels.map { slider(nodes, it) }
                    lastBounds = targets.joinToString { node ->
                        node?.let { Rect().also(it::getBoundsInScreen).toString() } ?: "missing"
                    }
                    targets.all { it != null && fullyVisible(it) }
                }
                assertTrue("Sliders were not fully visible without scrolling: $lastBounds viewport=$viewport frame=$frame", allVisible)
            }

            for (label in labels) {
                val target = await("$label fully visible") {
                    it.rangeInfo != null && it.contentDescription?.toString() == label && fullyVisible(it)
                }
                assertTrue("$label is disabled", target.isEnabled)
            }

            focusHex()
            if (initiallyScrollable) {
                val hexBefore = Rect().also(button(R.string.drawer_color_hex)::getBoundsInScreen)
                var scrollable: AccessibilityNodeInfo? = null
                assertTrue("Overflow did not offer forward accessibility scrolling", until {
                    scrollable = visibleNodes().firstOrNull {
                        it.isScrollable && it.rangeInfo == null &&
                            it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
                    }
                    scrollable != null
                })
                assertTrue(
                    "Could not scroll overflowing sheet",
                    requireNotNull(scrollable).performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD),
                )
                assertTrue("Accessibility scroll did not move content while keeping the header anchored", until {
                    val nodes = visibleNodes()
                    val currentHeader = nodes.firstOrNull {
                        it.isClickable && it.contentDescription?.toString() == text(R.string.rename_save)
                    } ?: return@until false
                    val currentHex = nodes.firstOrNull {
                        it.isClickable && !it.isEditable && it.contentDescription?.toString() == text(R.string.drawer_color_hex)
                    }
                    val currentHeaderBounds = Rect().also(currentHeader::getBoundsInScreen)
                    val currentHexBounds = currentHex?.let { Rect().also(it::getBoundsInScreen) }
                    currentHeaderBounds == header && (currentHexBounds == null || currentHexBounds != hexBefore)
                })
                focusHex()
            }
            assertEquals("Scrolling dismissed the sheet", 0, dismissals.get())
        }
    }

    @Test
    fun previewNamesFollowHexAndSliderChangesAccessibly() {
        launch(0x00FFFFFF).use {
            assertPreview(R.string.settings_style_color_white, Color.WHITE)
            setSlider(R.string.settings_style_brightness, 0f)
            assertPreview(R.string.settings_style_color_black, Color.BLACK)
            setHex("000001")
            assertPreview(R.string.drawer_color_description_almost_black, 0xFF000001.toInt())
            setHex("FFFFFE")
            assertPreview(R.string.drawer_color_description_almost_white, 0xFFFFFFFE.toInt())
            setHex("808080")
            assertPreview(R.string.drawer_color_description_gray, 0xFF808080.toInt())
            setHex("123456")
            assertPreview(R.string.drawer_color_description_blue, 0xFF123456.toInt())
            setHex("FF0080")
            assertPreview(R.string.drawer_color_description_pink, 0xFFFF0080.toInt())
            setSlider(R.string.settings_style_hue, 0f)
            assertPreview(R.string.drawer_color_description_red, Color.RED)
            setSlider(R.string.settings_style_hue, 30f)
            assertPreview(R.string.drawer_color_description_orange, 0xFFFF8000.toInt())
            setSlider(R.string.settings_style_hue, 60f)
            assertPreview(R.string.drawer_color_description_yellow, Color.YELLOW)
            setSlider(R.string.settings_style_hue, 120f)
            assertPreview(R.string.drawer_color_description_green, Color.GREEN)
            setSlider(R.string.settings_style_hue, 180f)
            assertPreview(R.string.drawer_color_description_cyan, Color.CYAN)
            setSlider(R.string.settings_style_hue, 240f)
            assertPreview(R.string.drawer_color_description_blue, Color.BLUE)
            setSlider(R.string.settings_style_hue, 300f)
            assertPreview(R.string.drawer_color_description_purple, Color.MAGENTA)
            setSlider(R.string.settings_style_hue, 360f)
            assertPreview(R.string.drawer_color_description_red, Color.RED)
        }
    }

    @Test
    fun previewClassificationUsesRgbAndDeterministicBoundaries() {
        val cases = listOf(
            "000000" to R.string.settings_style_color_black,
            "000001" to R.string.drawer_color_description_almost_black,
            "140000" to R.string.drawer_color_description_almost_black,
            "150000" to R.string.drawer_color_description_red,
            "141414" to R.string.drawer_color_description_almost_black,
            "151515" to R.string.drawer_color_description_gray,
            "808080" to R.string.drawer_color_description_gray,
            "80808B" to R.string.drawer_color_description_gray,
            "80808C" to R.string.drawer_color_description_blue,
            "F4F4F4" to R.string.drawer_color_description_gray,
            "F5F5F5" to R.string.drawer_color_description_almost_white,
            "F5F5E2" to R.string.drawer_color_description_almost_white,
            "F5F5E1" to R.string.drawer_color_description_yellow,
            "FFFFFE" to R.string.drawer_color_description_almost_white,
            "FFFFFF" to R.string.settings_style_color_white,
            "FF3F00" to R.string.drawer_color_description_red,
            "FF4000" to R.string.drawer_color_description_orange,
            "FFBF00" to R.string.drawer_color_description_orange,
            "FFC000" to R.string.drawer_color_description_yellow,
            "C0FF00" to R.string.drawer_color_description_yellow,
            "BFFF00" to R.string.drawer_color_description_green,
            "00FFBF" to R.string.drawer_color_description_green,
            "00FFC0" to R.string.drawer_color_description_cyan,
            "0095FF" to R.string.drawer_color_description_cyan,
            "0094FF" to R.string.drawer_color_description_blue,
            "3F00FF" to R.string.drawer_color_description_blue,
            "4000FF" to R.string.drawer_color_description_purple,
            "FF00C0" to R.string.drawer_color_description_purple,
            "FF00BF" to R.string.drawer_color_description_pink,
            "FF0040" to R.string.drawer_color_description_pink,
            "FF003F" to R.string.drawer_color_description_red,
            "FF7373" to R.string.drawer_color_description_pink,
            "FF7272" to R.string.drawer_color_description_red,
            "C06060" to R.string.drawer_color_description_pink,
            "BF5F5F" to R.string.drawer_color_description_red,
            "FFC0CB" to R.string.drawer_color_description_pink,
            "FF0000" to R.string.drawer_color_description_red,
            "FF8000" to R.string.drawer_color_description_orange,
            "FFFF00" to R.string.drawer_color_description_yellow,
            "00FF00" to R.string.drawer_color_description_green,
            "00FFFF" to R.string.drawer_color_description_cyan,
            "00BFFF" to R.string.drawer_color_description_cyan,
            "0000FF" to R.string.drawer_color_description_blue,
            "FF00FF" to R.string.drawer_color_description_purple,
            "FF0080" to R.string.drawer_color_description_pink,
        )
        val hsv = FloatArray(3)
        for ((hex, expected) in cases) {
            assertEquals("RGB $hex", expected, advancedColorDescription(0xFF000000.toInt() or hex.toInt(16), hsv))
        }
        assertEquals(R.string.settings_style_color_white, advancedColorDescription(0x00FFFFFF, hsv))
        assertEquals(R.string.settings_style_color_black, advancedColorDescription(0x00000000, hsv))
    }

    @Test
    fun previewDescriptionsAreLocalizedAndAccessibleInEnglishAndRussian() {
        val labels = listOf(
            Triple(R.string.settings_style_color_black, "Black", "Чёрный"),
            Triple(R.string.settings_style_color_white, "White", "Белый"),
            Triple(R.string.drawer_color_description_almost_black, "Almost black", "Почти чёрный"),
            Triple(R.string.drawer_color_description_almost_white, "Almost white", "Почти белый"),
            Triple(R.string.drawer_color_description_gray, "Gray", "Серый"),
            Triple(R.string.drawer_color_description_red, "Red", "Красный"),
            Triple(R.string.drawer_color_description_orange, "Orange", "Оранжевый"),
            Triple(R.string.drawer_color_description_yellow, "Yellow", "Жёлтый"),
            Triple(R.string.drawer_color_description_green, "Green", "Зелёный"),
            Triple(R.string.drawer_color_description_cyan, "Cyan", "Голубой"),
            Triple(R.string.drawer_color_description_blue, "Blue", "Синий"),
            Triple(R.string.drawer_color_description_purple, "Purple", "Фиолетовый"),
            Triple(R.string.drawer_color_description_pink, "Pink", "Розовый"),
        )
        for (language in listOf("en", "ru")) {
            val configuration = Configuration(context.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            }
            localizedContext = context.createConfigurationContext(configuration)
            for ((id, english, russian) in labels) {
                assertEquals("$language resource $id", if (language == "en") english else russian, text(id))
            }
            launch(Color.RED).use {
                assertPreview(R.string.drawer_color_description_red, Color.RED)
                setHex("FFC0CB")
                assertPreview(R.string.drawer_color_description_pink, 0xFFFFC0CB.toInt())
                setHex("808080")
                assertPreview(R.string.drawer_color_description_gray, 0xFF808080.toInt())
                setHex("000001")
                assertPreview(R.string.drawer_color_description_almost_black, 0xFF000001.toInt())
                setHex("FFFFFE")
                assertPreview(R.string.drawer_color_description_almost_white, 0xFFFFFFFE.toInt())
            }
        }
    }

    @Test
    fun hexDialogKeepsDraftAndAccessibleActionsAcrossLocaleChanges() {
        val englishConfiguration = Configuration(context.resources.configuration).apply { setLocale(Locale.US) }
        val russianConfiguration = Configuration(context.resources.configuration).apply { setLocale(Locale("ru")) }
        val english = context.createConfigurationContext(englishConfiguration)
        val russian = context.createConfigurationContext(russianConfiguration)
        val useRussian = mutableStateOf(false)
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(
                            LocalContext provides if (useRussian.value) russian else english,
                            LocalConfiguration provides if (useRussian.value) russianConfiguration else englishConfiguration,
                        ) {
                            VesnaTheme(dark = false) {
                                DrawerAdvancedColorSheet(
                                    initialColor = Color.RED,
                                    onConfirm = { committedColor.set(it); commits.incrementAndGet() },
                                    onDismiss = { dismissals.incrementAndGet() },
                                )
                            }
                        }
                    }
                }
                fun findNode(description: String, editable: Boolean = false, slider: Boolean = false): AccessibilityNodeInfo? {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                        if (!node.refresh() || !node.isVisibleToUser) return null
                        if (node.contentDescription?.toString() == description &&
                            when {
                                editable -> node.isEditable
                                slider -> node.rangeInfo != null
                                else -> node.isClickable && !node.isEditable
                            }
                        ) return node
                        for (index in 0 until node.childCount) {
                            node.getChild(index)?.let { search(it)?.let { found -> return found } }
                        }
                        return null
                    }
                    return automation.windows.asSequence()
                        .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                        .sortedByDescending { it.layer }
                        .mapNotNull { it.root }
                        .filter { it.packageName?.toString() == context.packageName }
                        .mapNotNull(::search)
                        .firstOrNull()
                }
                fun requireNode(description: String, editable: Boolean = false): AccessibilityNodeInfo {
                    var found: AccessibilityNodeInfo? = null
                    assertTrue(until { findNode(description, editable).also { found = it } != null })
                    return requireNotNull(found)
                }
                val englishHex = english.getString(R.string.drawer_color_hex)
                assertTrue(until { findNode(english.getString(R.string.settings_style_hue), slider = true) != null })
                assertTrue(requireNode(englishHex).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val draft = requireNode(englishHex, editable = true)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "123456") }
                assertTrue(draft.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
                assertTrue(until { findNode(englishHex, editable = true)?.text?.toString() == "123456" })

                scenario.onActivity { useRussian.value = true }
                val russianHex = russian.getString(R.string.drawer_color_hex)
                assertTrue(until { findNode(russianHex, editable = true)?.text?.toString() == "123456" })
                val set = requireNode(russian.getString(R.string.drawer_color_set))
                assertEquals("android.widget.Button", set.className.toString())
                assertTrue(set.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    findNode(russianHex)?.let { AccessibilityNodeInfoCompat.wrap(it).stateDescription?.toString() } == "#123456"
                })
                assertTrue(until {
                    findNode(russian.getString(R.string.settings_style_hue), slider = true)
                        ?.rangeInfo?.current?.let { abs(it - 210f) < .02f } == true
                })
                assertTrue(requireNode(russian.getString(R.string.rename_save)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { commits.get() == 1 })
                assertEquals(0xFF123456.toInt(), committedColor.get())
                assertEquals(0, dismissals.get())
            }
        } finally {
            serviceInfo.flags = originalFlags
            automation.serviceInfo = serviceInfo
        }
    }

    @Test
    fun hexAndSlidersStaySynchronizedWithoutRoundingDrift() {
        launch(Color.RED).use {
            setHex("123456")
            val hsv = FloatArray(3).also { values -> Color.colorToHSV(0xFF123456.toInt(), values) }
            assertSlider(R.string.settings_style_hue, hsv[0])
            assertSlider(R.string.settings_style_saturation, hsv[1] * 100f)
            assertSlider(R.string.settings_style_brightness, hsv[2] * 100f)

            setSlider(R.string.settings_style_hue, 211.5f)
            setSlider(R.string.settings_style_saturation, 37.5f)
            setSlider(R.string.settings_style_brightness, 83.5f)
            val expected = Color.HSVToColor(floatArrayOf(211.5f, .375f, .835f))
            assertHex(expected)
            setHex(String.format(Locale.ROOT, "%06X", expected and 0xFFFFFF))
            assertSlider(R.string.settings_style_hue, 211.5f)
            assertSlider(R.string.settings_style_saturation, 37.5f)
            assertSlider(R.string.settings_style_brightness, 83.5f)
            repeat(3) {
                setSlider(R.string.settings_style_brightness, 0f)
                setSlider(R.string.settings_style_brightness, 83.5f)
            }
            assertSlider(R.string.settings_style_hue, 211.5f)
            assertSlider(R.string.settings_style_saturation, 37.5f)
            assertHex(expected)
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(expected, committedColor.get())
        }
    }

    @Test
    fun grayAndBlackKeepHueAndBlackKeepsSaturation() {
        launch(Color.BLUE).use {
            setHex("808080")
            assertPreview(R.string.drawer_color_description_gray, 0xFF808080.toInt())
            assertSlider(R.string.settings_style_hue, 240f)
            assertSlider(R.string.settings_style_saturation, 0f)
            setSlider(R.string.settings_style_saturation, 100f)
            assertHex(0xFF000080.toInt())
            assertPreview(R.string.drawer_color_description_blue, 0xFF000080.toInt())

            setHex("000000")
            assertPreview(R.string.settings_style_color_black, Color.BLACK)
            assertSlider(R.string.settings_style_hue, 240f)
            assertSlider(R.string.settings_style_saturation, 100f)
            assertSlider(R.string.settings_style_brightness, 0f)
            setSlider(R.string.settings_style_brightness, 100f)
            assertHex(Color.BLUE)
            assertPreview(R.string.drawer_color_description_blue, Color.BLUE)
        }
    }

    @Test
    fun sliderEndpointsProduceOpaqueRgb() {
        launch(0x00123456).use {
            setSlider(R.string.settings_style_saturation, 100f)
            setSlider(R.string.settings_style_brightness, 100f)
            setSlider(R.string.settings_style_hue, 0f)
            assertHex(Color.RED)
            setSlider(R.string.settings_style_hue, 120f)
            assertHex(Color.GREEN)
            setSlider(R.string.settings_style_hue, 240f)
            assertHex(Color.BLUE)
            setSlider(R.string.settings_style_hue, 360f)
            assertHex(Color.RED)
            setSlider(R.string.settings_style_brightness, 0f)
            assertHex(Color.BLACK)
            assertSlider(R.string.settings_style_hue, 360f)
            assertSlider(R.string.settings_style_saturation, 100f)
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(Color.BLACK, committedColor.get())
        }
    }

    @Test
    fun hexDialogFiltersAndAppliesNumericInputWithoutPrematureCommit() {
        launch(0xFF123456.toInt()).use {
            val hexButton = button(R.string.drawer_color_hex)
            assertEquals("android.widget.Button", hexButton.className.toString())
            assertTrue(hexButton.isFocusable)
            assertHex(0xFF123456.toInt())
            openHex()
            setDraft("12xG?3", "123")
            click(android.R.string.cancel)
            assertHex(0xFF123456.toInt())
            val hsv = FloatArray(3).also { Color.colorToHSV(0xFF123456.toInt(), it) }
            assertSlider(R.string.settings_style_hue, hsv[0])
            assertSlider(R.string.settings_style_saturation, hsv[1] * 100f)
            assertSlider(R.string.settings_style_brightness, hsv[2] * 100f)
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())

            openHex()
            assertText("123456")
            setDraft("12")
            click(R.string.drawer_color_set)
            assertHex(0xFF000012.toInt())
            setHex("11223344")
            assertHex(0xFF223344.toInt())
            openHex()
            setDraft("")
            click(R.string.drawer_color_set)
            assertHex(0xFF223344.toInt())
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 })
            assertEquals(0xFF223344.toInt(), committedColor.get())
        }
    }

    @Test
    fun closeBackAndScrimDiscardDraftButCheckConfirmsOnce() {
        launch(Color.RED).use {
            setHex("abcdef")
            click(android.R.string.cancel)
            assertTrue(until { dismissals.get() == 1 })
            assertEquals(0, commits.get())
        }
        launch(Color.RED).use {
            setHex("abcdef")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { dismissals.get() == 2 })
            assertEquals(0, commits.get())
        }
        launch(Color.RED).use { scenario ->
            setHex("abcdef")
            tapScrim(scenario)
            assertTrue(until { dismissals.get() == 3 })
            assertEquals(0, commits.get())
        }
        keepOpenOnConfirm = true
        launch(Color.RED).use {
            setHex("abcdef")
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 && !button(R.string.rename_save).isEnabled })
            assertEquals(0xFFABCDEF.toInt(), committedColor.get())
            assertFalse(button(R.string.rename_save).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(1, commits.get())
            assertEquals(3, dismissals.get())
        }
    }

    @Test
    fun swipingDownFromHeaderAndBodyDismissesWithoutCommit() {
        for ((index, fromBody) in listOf(false, true).withIndex()) {
            launch(Color.RED).use { scenario ->
                focusHex()
                val header = Rect().also(button(R.string.rename_save)::getBoundsInScreen)
                val visibleFrame = Rect()
                scenario.onActivity { it.window.decorView.getWindowVisibleDisplayFrame(visibleFrame) }
                val density = context.resources.displayMetrics.density
                val startY = if (fromBody) header.bottom + 16f * density else header.exactCenterY()
                val endY = visibleFrame.bottom - 48f * density
                assertTrue("Not enough room for ${if (fromBody) "body" else "header"} swipe", endY - startY >= 48f * density)
                swipeDown(visibleFrame.exactCenterX(), startY, endY)
                assertTrue("${if (fromBody) "Body" else "Header"} swipe did not dismiss the sheet",
                    until { dismissals.get() == index + 1 })
                assertEquals(0, commits.get())
            }
        }
    }

    @Test
    fun tappingHexOpensAccessibleEditorAndKeyboard() {
        launch(Color.RED).use {
            val bounds = Rect().also(button(R.string.drawer_color_hex)::getBoundsInScreen)
            tap(bounds.exactCenterX(), bounds.exactCenterY())
            awaitHexDialog()
            awaitIme(false)
            assertTrue("Hex was not selected on opening", until {
                val node = field()
                node.textSelectionStart == 0 && node.textSelectionEnd == node.text?.length
            })
            val editor = field()
            assertEquals("android.widget.EditText", editor.className.toString())
            assertTrue(editor.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT })
            assertTrue(editor.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_SELECTION })
            val selection = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 1)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, 3)
            }
            assertTrue(editor.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection))
            assertTrue(until { field().textSelectionStart == 1 && field().textSelectionEnd == 3 })

            val editorBounds = Rect().also(field()::getBoundsInScreen)
            tap(editorBounds.exactCenterX(), editorBounds.exactCenterY())
            awaitIme(true)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            awaitIme(false)
            assertTrue("Back should leave the editor focused", field().isFocused)
            showHexIme()
            for (id in listOf(android.R.string.cancel, R.string.drawer_color_set)) {
                val node = button(id)
                assertEquals("android.widget.Button", node.className.toString())
                assertTrue(node.isFocusable)
            }
            click(android.R.string.cancel)
            awaitSheetAfterHex("touch Cancel", expectHexFocus = false)
            assertHex(Color.RED)
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())
        }
    }

    @Test
    fun hexDialogDimsBackdropOnceAndBlocksUnderlyingSave() {
        showing = false
        showReferenceDialog = false
        initialColor = Color.RED
        registry = SaveableStateRegistry(null) { true }
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            fun windowDiagnostics(): String = automation.windows.joinToString { window ->
                val root = window.root
                val bounds = Rect().also(window::getBoundsInScreen)
                val hexVisible = root?.let {
                    containsVisible(it) { node ->
                        node.isClickable && !node.isEditable &&
                            node.contentDescription?.toString() == text(R.string.drawer_color_hex)
                    }
                } == true
                "id=${window.id} type=${window.type} layer=${window.layer} active=${window.isActive} " +
                    "focused=${window.isFocused} bounds=$bounds package=${root?.packageName} " +
                    "rootVisible=${root?.isVisibleToUser} hexVisible=$hexVisible"
            }
            fun visibleHex(): AccessibilityNodeInfo = try {
                button(R.string.drawer_color_hex)
            } catch (error: AssertionError) {
                throw AssertionError("Hex button not visible: ${windowDiagnostics()}", error)
            }
            fun colorDifference(first: Int, second: Int): Int = maxOf(
                abs(Color.red(first) - Color.red(second)),
                abs(Color.green(first) - Color.green(second)),
                abs(Color.blue(first) - Color.blue(second)),
            )
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                install(scenario)
                // An idle main thread doesn't guarantee the previous screen has left the compositor.
                val visible = Rect()
                scenario.onActivity {
                    it.window.setBackgroundDrawableResource(android.R.color.white)
                    it.window.decorView.getWindowVisibleDisplayFrame(visible)
                }
                lateinit var undimmed: Bitmap
                assertTrue("The undimmed host never reached the display", until {
                    val image = automation.takeScreenshot() ?: return@until false
                    if (image.getPixel(visible.centerX(), visible.centerY()) == Color.WHITE) {
                        undimmed = image
                        true
                    } else {
                        image.recycle()
                        false
                    }
                })
                var referenceImage: Bitmap? = null
                try {
                    scenario.onActivity { showReferenceDialog = true }
                    var referenceWindow: AccessibilityWindowInfo? = null
                    val referenceFocused = until {
                        referenceWindow = automation.windows.firstOrNull { window ->
                            window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isFocused &&
                                window.root?.let { root ->
                                    root.packageName?.toString() == context.packageName &&
                                        containsVisible(root) {
                                            !it.isEditable && it.text?.toString() == text(R.string.drawer_color_hex)
                                        }
                                } == true
                        }
                        referenceWindow != null
                    }
                    assertTrue("Reference dialog did not gain focus: ${windowDiagnostics()}", referenceFocused)
                    val referenceBounds = Rect().also(requireNotNull(referenceWindow)::getBoundsInScreen)
                    assertTrue("No backdrop above reference dialog", referenceBounds.top > visible.top)
                    val probeX = visible.centerX()
                    val probeY = (visible.top + referenceBounds.top) / 2
                    assertTrue("Reference sample outside screenshot",
                        probeX in 0 until undimmed.width && probeY in 0 until undimmed.height)
                    val baseProbe = undimmed.getPixel(probeX, probeY)
                    var previousProbe: Int? = null
                    var stableReferenceFrames = 0
                    assertTrue("Reference dialog dim did not settle", until {
                        val image = automation.takeScreenshot() ?: return@until false
                        val pixel = image.getPixel(probeX, probeY)
                        stableReferenceFrames = if (pixel != baseProbe && pixel == previousProbe) stableReferenceFrames + 1 else 0
                        previousProbe = pixel
                        if (stableReferenceFrames >= 2) {
                            referenceImage = image
                            true
                        } else {
                            image.recycle()
                            false
                        }
                    })
                    scenario.onActivity { showReferenceDialog = false }
                    assertTrue("Reference dialog dim did not clear", until {
                        val image = automation.takeScreenshot() ?: return@until false
                        try {
                            colorDifference(image.getPixel(probeX, probeY), baseProbe) <= 4
                        } finally {
                            image.recycle()
                        }
                    })
                    scenario.onActivity { showing = true }
                    visibleHex()
                    var saveBounds = Rect()
                    var lastBounds = Rect()
                    assertTrue("Advanced sheet did not settle", until {
                        val bounds = Rect().also(button(R.string.rename_save)::getBoundsInScreen)
                        val settled = bounds == lastBounds
                        lastBounds = bounds
                        if (settled) saveBounds = bounds
                        settled
                    })
                    val x = visible.centerX()
                    val y = (visible.top + saveBounds.top) / 2
                    assertTrue("No visible backdrop above the sheet", y in visible.top until saveBounds.top)
                    assertTrue("Backdrop sample outside screenshot", x in 0 until undimmed.width && y in 0 until undimmed.height)
                    val base = undimmed.getPixel(x, y)
                    assertFalse("Reference dialog covers backdrop sample", referenceBounds.contains(x, y))
                    val referencePixel = requireNotNull(referenceImage).getPixel(x, y)
                    assertTrue("Reference dialog did not dim ($x,$y): base=$base reference=$referencePixel", Color.red(referencePixel) < Color.red(base))
                    val sheetImage = requireNotNull(automation.takeScreenshot())
                    val backdropBefore: Int
                    try {
                        backdropBefore = sheetImage.getPixel(x, y)
                    } finally {
                        sheetImage.recycle()
                    }
                    assertTrue("Sheet scrim did not dim the backdrop", Color.red(base) > Color.red(backdropBefore))
                    fun combined(reference: Int, sheet: Int, original: Int): Int =
                        (reference * sheet.toFloat() / original.coerceAtLeast(1)).roundToInt().coerceIn(0, 255)
                    val doubleDim = Color.rgb(
                        combined(Color.red(referencePixel), Color.red(backdropBefore), Color.red(base)),
                        combined(Color.green(referencePixel), Color.green(backdropBefore), Color.green(base)),
                        combined(Color.blue(referencePixel), Color.blue(backdropBefore), Color.blue(base)),
                    )
                    assertTrue("Backdrop samples cannot distinguish one dim from two", colorDifference(referencePixel, doubleDim) > 4)
                    val hexBounds = Rect().also(visibleHex()::getBoundsInScreen)
                    try {
                        tap(hexBounds.exactCenterX(), hexBounds.exactCenterY())
                        awaitHexDialog()
                    } catch (error: AssertionError) {
                        throw AssertionError("Could not open Hex using the visible button: ${windowDiagnostics()}", error)
                    }
                    awaitIme(false)
                    val dialog = automation.windows.first { window ->
                        window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isFocused &&
                            window.root?.let { root ->
                                containsVisible(root) { it.isEditable && it.contentDescription?.toString() == text(R.string.drawer_color_hex) }
                            } == true
                    }
                    val dialogBounds = Rect().also(dialog::getBoundsInScreen)
                    assertFalse("Dialog covers backdrop sample", dialogBounds.contains(x, y))
                    assertFalse("Dialog covers underlying Save target", dialogBounds.contains(saveBounds.centerX(), saveBounds.centerY()))
                    var lastBackdrop = 0
                    var previousBackdrop: Int? = null
                    var stableNestedFrames = 0
                    val nestedSettled = until {
                        val image = automation.takeScreenshot() ?: return@until false
                        try {
                            lastBackdrop = image.getPixel(x, y)
                            stableNestedFrames = if (lastBackdrop != base && lastBackdrop == previousBackdrop) stableNestedFrames + 1 else 0
                            previousBackdrop = lastBackdrop
                            stableNestedFrames >= 2
                        } finally {
                            image.recycle()
                        }
                    }
                    assertTrue("Nested dialog dim did not settle", nestedSettled)
                    assertTrue(
                        "Nested dialog backdrop differs from a single Dialog: actual=$lastBackdrop reference=$referencePixel",
                        colorDifference(lastBackdrop, referencePixel) <= 4,
                    )
                    tap(saveBounds.exactCenterX(), saveBounds.exactCenterY())
                    awaitSheetAfterHex("outside Hex dialog", expectHexFocus = false)
                    assertEquals(0, commits.get())
                    assertEquals(0, dismissals.get())
                    assertHex(Color.RED)
                    assertTrue("Sheet scrim was not restored after closing Hex", until {
                        val image = automation.takeScreenshot() ?: return@until false
                        try {
                            val restored = image.getPixel(x, y)
                            colorDifference(restored, backdropBefore) <= 4
                        } finally {
                            image.recycle()
                        }
                    })
                } finally {
                    referenceImage?.recycle()
                    undimmed.recycle()
                }
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    @Test
    fun syntheticKeyReplacesInitiallySelectedHexAndShowsIme() {
        launch(Color.RED).use {
            openHex()
            assertTrue("Hex was not selected on opening", until {
                val node = field()
                node.textSelectionStart == 0 && node.textSelectionEnd == node.text?.length
            })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_1)
            assertText("1")
            awaitIme(true)
            click(android.R.string.cancel)
            awaitSheetAfterHex("synthetic-key Cancel")
            assertHex(Color.RED)
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())
        }
    }

    @Test
        fun hexKeyboardRevealsMoreOfSheetAndDoesNotForceCapitals() {
            launch(Color.WHITE).use { scenario ->
                val info = automation.serviceInfo
                val flags = info.flags
                info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                automation.serviceInfo = info
                try {
                    val sheetWindowId = button(R.string.rename_save).windowId
                    focusHex()
                    instrumentation.waitForIdleSync()
                    val sheetWindow = automation.windows.first { it.id == sheetWindowId }
                    val windowBounds = Rect().also(sheetWindow::getBoundsInScreen)
                    val saveBounds = Rect().also(button(R.string.rename_save)::getBoundsInScreen)
                    val hexBounds = Rect().also(button(R.string.drawer_color_hex)::getBoundsInScreen)
                    val viewport = Rect()
                    scenario.onActivity { it.window.decorView.getWindowVisibleDisplayFrame(viewport) }
                    assertTrue("Sheet window does not intersect the usable display", viewport.intersect(windowBounds))

                    val sampleX = saveBounds.left + saveBounds.width() / 6
                    val beforeImage = requireNotNull(automation.takeScreenshot()) { "Could not capture the advanced sheet" }
                    val (surfaceColor, originalEdge) = try {
                        assertTrue("Sheet sample is outside the screenshot", sampleX in 0 until beforeImage.width &&
                            saveBounds.centerY() in 0 until beforeImage.height)
                        val color = beforeImage.getPixel(sampleX, saveBounds.centerY())
                        var edge = saveBounds.centerY()
                        while (edge > windowBounds.top.coerceAtLeast(0) &&
                            beforeImage.getPixel(sampleX, edge - 1) == color
                        ) edge--
                        assertTrue("Could not locate the rendered sheet edge", edge > windowBounds.top &&
                            saveBounds.centerY() - edge >= saveBounds.height() / 3)
                        color to edge
                    } finally {
                        beforeImage.recycle()
                    }

                    click(R.string.drawer_color_hex)
                    awaitHexDialog()
                    awaitIme(false)
                    val titleBefore = await("hex title") {
                        !it.isEditable && it.text?.toString() == text(R.string.drawer_color_hex)
                    }
                    val titleBoundsBefore = Rect().also(titleBefore::getBoundsInScreen)
                    assertTrue("Hex dialog covers the sheet edge sample",
                        sampleX < titleBoundsBefore.left || sampleX >= titleBoundsBefore.right)

                    fun sheetEdge(bottom: Int, phase: String): Int {
                        var result = -1
                        var previous = -1
                        var stableSince = 0L
                        assertTrue("Could not measure the rendered sheet edge $phase", until {
                            val image = automation.takeScreenshot() ?: return@until false
                            try {
                                val start = windowBounds.top.coerceAtLeast(0)
                                val end = minOf(bottom, image.height)
                                if (sampleX !in 0 until image.width || end <= start) return@until false
                                var white = 0
                                for (y in start until end) {
                                    val pixel = image.getPixel(sampleX, y)
                                    white = maxOf(white, minOf(Color.red(pixel), Color.green(pixel), Color.blue(pixel)))
                                }
                                if (white == 0) return@until false
                                val dim = white / 255f
                                val red = (Color.red(surfaceColor) * dim).roundToInt()
                                val green = (Color.green(surfaceColor) * dim).roundToInt()
                                val blue = (Color.blue(surfaceColor) * dim).roundToInt()
                                if (maxOf(abs(white - red), abs(white - green), abs(white - blue)) <= 4) return@until false
                                val minimumRun = maxOf(1, saveBounds.height() / 3)
                                var run = 0
                                var edge = -1
                                for (y in start until end) {
                                    val pixel = image.getPixel(sampleX, y)
                                    if (abs(Color.red(pixel) - red) <= 2 &&
                                        abs(Color.green(pixel) - green) <= 2 &&
                                        abs(Color.blue(pixel) - blue) <= 2
                                    ) {
                                        run++
                                        if (run >= minimumRun) {
                                            edge = y - run + 1
                                            break
                                        }
                                    } else {
                                        run = 0
                                    }
                                }
                                if (edge < 0) return@until false
                                if (edge != previous) {
                                    previous = edge
                                    stableSince = SystemClock.uptimeMillis()
                                    false
                                } else if (SystemClock.uptimeMillis() - stableSince >= 300) {
                                    result = edge
                                    true
                                } else false
                            } finally {
                                image.recycle()
                            }
                        })
                        return result
                    }

                    val beforeEdge = sheetEdge(windowBounds.bottom, "before the keyboard")
                    showHexIme()
                    val editor = field()
                    val capitalizationFlags = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                        InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    assertEquals(0, editor.inputType and capitalizationFlags)
                    val title = await("hex title") {
                        !it.isEditable && it.text?.toString() == text(R.string.drawer_color_hex)
                    }
                    val titleBounds = Rect().also(title::getBoundsInScreen)
                    val minimumDialogWidth = minOf(
                        windowBounds.width() * .8f,
                        480f * context.resources.displayMetrics.density,
                    )
                    assertTrue("Hex dialog is too narrow: $titleBounds", titleBounds.width() >= minimumDialogWidth)
                    assertTrue("Hex dialog covers the sheet edge sample", sampleX < titleBounds.left || sampleX >= titleBounds.right)

                    val imeBounds = Rect()
                    var previousImeBounds: Rect? = null
                    var stableSince = 0L
                    assertTrue("Could not obtain stable IME bounds", until {
                        val ime = automation.windows.firstOrNull {
                            it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                        } ?: return@until false
                        val current = Rect().also(ime::getBoundsInScreen)
                        if (current != previousImeBounds) {
                            previousImeBounds = current
                            stableSince = SystemClock.uptimeMillis()
                            false
                        } else if (SystemClock.uptimeMillis() - stableSince >= 300) {
                            imeBounds.set(current)
                            true
                        } else false
                    })
                    assumeTrue(
                        "Unsupported or floating IME: bounds=$imeBounds viewport=$viewport",
                        !imeBounds.isEmpty && imeBounds.left <= viewport.left && imeBounds.right >= viewport.right &&
                            imeBounds.bottom >= viewport.bottom && imeBounds.top > viewport.top,
                    )
                    assumeTrue(
                        "IME does not overlap the original sheet: IME=$imeBounds edge=$originalEdge viewport=$viewport",
                        imeBounds.top < viewport.bottom && imeBounds.bottom > originalEdge,
                    )
                    assumeTrue(
                        "No room above the original sheet: edge=$beforeEdge viewport=$viewport IME=$imeBounds",
                        originalEdge > viewport.top && beforeEdge > viewport.top && imeBounds.top > viewport.top,
                    )
                    val afterEdge = sheetEdge(imeBounds.top, "with the keyboard visible")
                    val visibleBottom = minOf(imeBounds.top, viewport.bottom)
                    val visibleBefore = (visibleBottom - maxOf(beforeEdge, viewport.top)).coerceAtLeast(0)
                    val visibleAfter = (visibleBottom - maxOf(afterEdge, viewport.top)).coerceAtLeast(0)
                    assertTrue(
                        "IME did not reveal more of the sheet: edge=$beforeEdge -> $afterEdge " +
                            "visible=$visibleBefore -> $visibleAfter IME=$imeBounds viewport=$viewport",
                        visibleAfter > visibleBefore,
                    )

                    setDraft("aBcD09g", "aBcD09")
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    awaitIme(false)
                    awaitHexDialog()
                    assertText("aBcD09")
                    click(android.R.string.cancel)
                    awaitSheetAfterHex("keyboard Back then Cancel")
                    var restoredSave = Rect()
                    var restoredHex = Rect()
                    val restored = until {
                        restoredSave = Rect().also(button(R.string.rename_save)::getBoundsInScreen)
                        restoredHex = Rect().also(button(R.string.drawer_color_hex)::getBoundsInScreen)
                        restoredSave == saveBounds && restoredHex == hexBounds
                    }
                    assertTrue(
                        "Sheet position did not return: save=$saveBounds -> $restoredSave hex=$hexBounds -> $restoredHex",
                        restored,
                    )
                    assertTrue("Save is not accessible after closing Hex", button(R.string.rename_save).isEnabled)
                    assertPreview(R.string.settings_style_color_white, Color.WHITE)
                    assertSlider(R.string.settings_style_hue, 0f)
                    assertSlider(R.string.settings_style_saturation, 0f)
                    assertSlider(R.string.settings_style_brightness, 100f)
                    assertEquals(0, commits.get())
                    assertEquals(0, dismissals.get())
                } finally {
                    info.flags = flags
                    automation.serviceInfo = info
                }
            }
        }

    @Test
    fun imeDoneAppliesOnlyTheDialogDraft() {
        keepOpenOnConfirm = true
        launch(Color.RED).use {
            openHex()
            setDraft("abcdef")
            showHexIme()
            val doneKeyBounds = imeDone()
            awaitSheetAfterHex("IME Done key=$doneKeyBounds")
            assertHex(0xFFABCDEF.toInt())
            assertEquals(0, commits.get())
            assertEquals(0, dismissals.get())
            click(R.string.rename_save)
            assertTrue(until { commits.get() == 1 && !button(R.string.rename_save).isEnabled })
            assertEquals(0xFFABCDEF.toInt(), committedColor.get())
            assertEquals(0, dismissals.get())
            assertFalse(button(R.string.rename_save).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(1, commits.get())
        }
    }

    @Test
    fun rotationPreservesFilteredHexDialogDraftAndSliderValues() {
        launch(Color.BLUE).use { scenario ->
            setSlider(R.string.settings_style_hue, 218f)
            setSlider(R.string.settings_style_saturation, 70f)
            openHex()
            showHexIme()
            setDraft("12x", "12")
            var saved: Map<String, List<Any?>>? = null
            var original: SettingsActivity? = null
            var originalRequest = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            var target = Configuration.ORIENTATION_UNDEFINED
            scenario.onActivity { activity ->
                original = activity
                originalRequest = activity.requestedOrientation
                target = if (activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
                    Configuration.ORIENTATION_LANDSCAPE
                } else {
                    Configuration.ORIENTATION_PORTRAIT
                }
                saved = registry.performSave()
                activity.requestedOrientation = if (target == Configuration.ORIENTATION_LANDSCAPE) {
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            try {
                val rotated = until {
                    var matches = false
                    scenario.onActivity { activity ->
                        matches = activity !== original && activity.resources.configuration.orientation == target
                    }
                    matches
                }
                assumeTrue("The device did not allow activity rotation", rotated)
                registry = SaveableStateRegistry(saved) { true }
                install(scenario)
                awaitHexDialog()
                awaitIme(true)
                assertText("12")
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                awaitIme(false)
                awaitHexDialog()
                instrumentation.waitForIdleSync()
                recreate(scenario)
                awaitHexDialog()
                awaitIme(false)
                assertText("12")
                click(android.R.string.cancel)
                awaitSheetAfterHex()
                assertSlider(R.string.settings_style_hue, 218f)
                assertSlider(R.string.settings_style_saturation, 70f)
                assertTrue(until { button(R.string.rename_save).isEnabled })
            } finally {
                scenario.onActivity { it.requestedOrientation = originalRequest }
            }
        }
    }

    @Test
    fun recreationPreservesHexDialogDraftAndAccessibleSlidersAtLargeTextInRtlDarkMode() {
        rtl = true
        largeText = true
        dark = true
        launch(Color.BLUE).use { scenario ->
            var initialHexOffset = 0
            val initialHeader = Rect()
            var previousBounds: Pair<Rect, Rect>? = null
            assertTrue("Initial sheet position did not settle", until {
                val hexBounds = Rect().also(button(R.string.drawer_color_hex)::getBoundsInScreen)
                val headerBounds = Rect().also(button(R.string.rename_save)::getBoundsInScreen)
                val bounds = hexBounds to headerBounds
                val settled = bounds == previousBounds
                previousBounds = bounds
                if (settled) {
                    initialHexOffset = hexBounds.top - headerBounds.bottom
                    initialHeader.set(headerBounds)
                }
                settled
            })
            val visibleFrame = Rect()
            scenario.onActivity { it.window.decorView.getWindowVisibleDisplayFrame(visibleFrame) }
            val sampleX = visibleFrame.centerX()
            val sampleY = (visibleFrame.top + initialHeader.top) / 2
            val hasBackdrop = sampleY in visibleFrame.top until initialHeader.top
            var previousScrim: Int? = null
            var matchingScrimComparisons = 0
            var baselineScrim: Int? = null
            if (hasBackdrop) {
                assertTrue("Sheet scrim did not settle", until {
                    val image = automation.takeScreenshot() ?: return@until false
                    try {
                        assertTrue("Scrim sample outside screenshot", sampleX in 0 until image.width && sampleY in 0 until image.height)
                        val pixel = image.getPixel(sampleX, sampleY)
                        matchingScrimComparisons = if (pixel == previousScrim) matchingScrimComparisons + 1 else 0
                        val settled = matchingScrimComparisons >= 2
                        previousScrim = pixel
                        if (settled) baselineScrim = pixel
                        settled
                    } finally {
                        image.recycle()
                    }
                })
            }
            setSlider(R.string.settings_style_hue, 135f)
            openHex()
            assertTrue(until { field().isFocused })
            setDraft("f0")
            recreate(scenario)
            awaitHexDialog()
            awaitIme(false)
            assertText("f0")
            click(android.R.string.cancel)
            awaitSheetAfterHex()
            assertSlider(R.string.settings_style_hue, 135f)

            val sheetWindowId = button(R.string.rename_save).windowId
            var lastHeaderBounds: Rect? = null
            var lastScrimPixel: Int? = null
            val restored = until {
                val header = visibleNodes().firstOrNull {
                    it.windowId == sheetWindowId && it.isClickable && !it.isEditable &&
                        it.contentDescription?.toString() == text(R.string.rename_save)
                }
                lastHeaderBounds = header?.let { Rect().also(it::getBoundsInScreen) }
                val baseline = baselineScrim
                if (baseline != null) {
                    val image = automation.takeScreenshot()
                    lastScrimPixel = if (image == null) null else try {
                        if (sampleX in 0 until image.width && sampleY in 0 until image.height) {
                            image.getPixel(sampleX, sampleY)
                        } else null
                    } finally {
                        image.recycle()
                    }
                }
                val bounds = lastHeaderBounds
                val pixel = lastScrimPixel
                bounds != null &&
                    abs(bounds.top - initialHeader.top) <= 1 && abs(bounds.bottom - initialHeader.bottom) <= 1 &&
                    (baseline == null || (pixel != null && maxOf(
                        abs(Color.red(pixel) - Color.red(baseline)),
                        abs(Color.green(pixel) - Color.green(baseline)),
                        abs(Color.blue(pixel) - Color.blue(baseline)),
                    ) <= 4))
            }
            assertTrue("Sheet did not return to its baseline: bounds=$lastHeaderBounds pixel=$lastScrimPixel", restored)

            fun assertAnchored(stage: String) {
                val header = visibleNodes().firstOrNull {
                    it.windowId == sheetWindowId && it.isClickable && !it.isEditable &&
                        it.contentDescription?.toString() == text(R.string.rename_save)
                }
                assertTrue("$stage: sheet header disappeared", header != null)
                val bounds = Rect().also(requireNotNull(header)::getBoundsInScreen)
                assertTrue("$stage: sheet header moved from $initialHeader to $bounds",
                    abs(bounds.top - initialHeader.top) <= 1 && abs(bounds.bottom - initialHeader.bottom) <= 1)
                val baseline = baselineScrim
                if (baseline != null) {
                    val image = requireNotNull(automation.takeScreenshot())
                    try {
                        val pixel = image.getPixel(sampleX, sampleY)
                        val difference = maxOf(
                            abs(Color.red(pixel) - Color.red(baseline)),
                            abs(Color.green(pixel) - Color.green(baseline)),
                            abs(Color.blue(pixel) - Color.blue(baseline)),
                        )
                        assertTrue("$stage: sheet scrim changed from $baseline to $pixel", difference <= 4)
                    } finally {
                        image.recycle()
                    }
                }
            }
            val scrollLabels = setOf(
                text(R.string.drawer_color_hex),
                text(R.string.settings_style_hue),
                text(R.string.settings_style_saturation),
                text(R.string.settings_style_brightness),
            )
            fun contentBounds(): List<String> = visibleNodes().asSequence()
                .filter { it.windowId == sheetWindowId && it.contentDescription?.toString() in scrollLabels }
                .map { node ->
                    val bounds = Rect().also(node::getBoundsInScreen)
                    "${node.contentDescription}=$bounds"
                }
                .sorted()
                .toList()
            fun scrollToBoundary(action: Int, stage: String): Int {
                var accepted = 0
                var lastAccepted: Boolean? = null
                var scrollableFound = false
                var lastActions: List<Int> = emptyList()
                var before: List<String> = emptyList()
                var after: List<String> = emptyList()
                fun diagnostics() =
                    "accepted=$accepted lastAccepted=$lastAccepted scrollableFound=$scrollableFound actions=$lastActions before=$before after=$after"
                val reached = until {
                    assertAnchored(stage)
                    val scrollable = visibleNodes().firstOrNull {
                        it.windowId == sheetWindowId && it.isScrollable && it.rangeInfo == null
                    }
                    scrollableFound = scrollable != null
                    lastActions = scrollable?.actionList?.map { it.id }.orEmpty()
                    if (scrollable == null) {
                        false
                    } else if (scrollable.actionList.any { it.id == action }) {
                        before = contentBounds()
                        assertTrue("$stage: no observable scroll content; ${diagnostics()}", before.isNotEmpty())
                        val actionAccepted = scrollable.performAction(action)
                        lastAccepted = actionAccepted
                        assertTrue("$stage: scroll action rejected; ${diagnostics()}", actionAccepted)
                        accepted++
                        val progressed = until {
                            assertAnchored(stage)
                            after = contentBounds()
                            val current = visibleNodes().firstOrNull {
                                it.windowId == sheetWindowId && it.isScrollable && it.rangeInfo == null
                            }
                            after != before || (current != null && current.actionList.none { it.id == action })
                        }
                        assertTrue("$stage: accepted scroll made no observable progress; ${diagnostics()}", progressed)
                        false
                    } else {
                        val boundaryAccepted = scrollable.performAction(action)
                        lastAccepted = boundaryAccepted
                        assertFalse("$stage: boundary scroll was accepted; ${diagnostics()}", boundaryAccepted)
                        true
                    }
                }
                assertTrue("$stage: could not reach scroll boundary; ${diagnostics()}", reached)
                assertAnchored(stage)
                return accepted
            }
            assertAnchored("after dialog recreation")

            val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
            for (id in listOf(R.string.settings_style_hue, R.string.settings_style_saturation, R.string.settings_style_brightness)) {
                val label = text(id)
                val node = await("$label fully visible") {
                    if (it.rangeInfo == null || it.contentDescription?.toString() != label) {
                        false
                    } else {
                        val bounds = Rect().also(it::getBoundsInScreen)
                        bounds.width() >= minimum && bounds.height() >= minimum
                    }
                }
                val bounds = Rect().also(node::getBoundsInScreen)
                assertTrue("${text(id)} touch target is too narrow", bounds.width() >= minimum)
                assertTrue("${text(id)} touch target is too short", bounds.height() >= minimum)
                assertEquals(0f, node.rangeInfo.min, 0f)
                assertEquals(if (id == R.string.settings_style_hue) 360f else 100f, node.rangeInfo.max, 0f)
                val next = if (node.rangeInfo.current < node.rangeInfo.max / 2f) node.rangeInfo.max else node.rangeInfo.min
                val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, next) }
                assertTrue("Could not set $label", node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
                assertSlider(id, next)
                assertAnchored("after ${text(id)}")
            }
            val sheetNodes = visibleNodes().filter { it.windowId == sheetWindowId }
            val viewport = sheetNodes.firstOrNull {
                it.className?.toString() == "android.widget.ScrollView" && it.rangeInfo == null
            }
            assertTrue(
                "Visible sheet ScrollView not found: " + sheetNodes.joinToString { node ->
                    val bounds = Rect().also(node::getBoundsInScreen)
                    "${node.className}(${node.contentDescription}, scrollable=${node.isScrollable}, bounds=$bounds, actions=${node.actionList.map { it.id }})"
                },
                viewport != null,
            )
            val scrollView = requireNotNull(viewport)
            if (scrollView.isScrollable) {
                scrollToBoundary(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, "initial return to top")
                repeat(2) { cycle ->
                    assertTrue("cycle $cycle: no forward accessibility scroll",
                        scrollToBoundary(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, "cycle $cycle down") > 0)
                    val brightness = visibleNodes().firstOrNull {
                        it.windowId == sheetWindowId && it.rangeInfo != null &&
                            it.contentDescription?.toString() == text(R.string.settings_style_brightness)
                    }
                    assertTrue("cycle $cycle: Brightness is not visible at the bottom", brightness != null)
                    val bounds = Rect().also(requireNotNull(brightness)::getBoundsInScreen)
                    assertTrue("cycle $cycle: Brightness target is clipped", bounds.width() >= minimum && bounds.height() >= minimum)
                    assertTrue("cycle $cycle: no backward accessibility scroll",
                        scrollToBoundary(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, "cycle $cycle up") > 0)
                }
            } else {
                val actions = scrollView.actionList.map { it.id }
                for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
                    assertFalse("No-overflow ScrollView advertised scroll action $action: $actions", action in actions)
                    assertFalse("No-overflow ScrollView accepted scroll action $action", scrollView.performAction(action))
                }
                val viewportBounds = Rect().also(scrollView::getBoundsInScreen)
                val fullTargetMinimum = (48 * context.resources.displayMetrics.density).roundToInt()
                for (id in listOf(
                    R.string.drawer_color_hex,
                    R.string.settings_style_hue,
                    R.string.settings_style_saturation,
                    R.string.settings_style_brightness,
                )) {
                    val label = text(id)
                    val target = sheetNodes.firstOrNull {
                        it.contentDescription?.toString() == label &&
                            if (id == R.string.drawer_color_hex) it.isClickable && !it.isEditable else it.rangeInfo != null
                    }
                    assertTrue("No visible $label target in no-overflow sheet", target != null)
                    val bounds = Rect().also(requireNotNull(target)::getBoundsInScreen)
                    assertTrue("$label is outside the no-overflow viewport $viewportBounds: $bounds", viewportBounds.contains(bounds))
                    assertTrue(
                        "$label target is smaller than 48dp in no-overflow viewport: $bounds",
                        bounds.width() >= fullTargetMinimum && bounds.height() >= fullTargetMinimum,
                    )
                }
                assertAnchored("no-overflow viewport")
            }
            focusHex()
            val returnedHex = Rect().also(button(R.string.drawer_color_hex)::getBoundsInScreen)
            val returnedHeader = Rect().also(button(R.string.rename_save)::getBoundsInScreen)
            val returnedHexOffset = returnedHex.top - returnedHeader.bottom
            assertTrue(
                "Hex did not return to the top of the sheet: initial=$initialHexOffset returned=$returnedHexOffset",
                abs(returnedHexOffset - initialHexOffset) <= 1,
            )
            setHex("00ffff")
            val hue = slider(R.string.settings_style_hue)
            assertTrue("Hue rejected keyboard focus after HEX", hue.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            assertTrue("Hue did not retain keyboard focus after HEX", until { slider(R.string.settings_style_hue).isFocused })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSlider(R.string.settings_style_hue, 181f)
            assertTrue(button(R.string.rename_save).isEnabled)
        }
    }

    @Test
    fun keyboardActivatedHexRestoresFocusAfterSetCancelBackAndImeDone() {
        launch(Color.RED).use {
            for (exit in 0..4) {
                focusHex()
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                awaitHexDialog()
                awaitIme(false)
                setDraft("abcdef")
                when (exit) {
                    0 -> click(R.string.drawer_color_set)
                    1 -> click(android.R.string.cancel)
                    2 -> {
                        showHexIme()
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        val info = automation.serviceInfo
                        val flags = info.flags
                        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                        automation.serviceInfo = info
                        try {
                            assertTrue("Keyboard did not close while the Hex dialog remained open", until {
                                automation.windows.none {
                                    it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                                } && visibleNodes().any {
                                    it.isEditable && it.contentDescription?.toString() == text(R.string.drawer_color_hex)
                                }
                            })
                        } finally {
                            info.flags = flags
                            automation.serviceInfo = info
                        }
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    }
                    3 -> {
                        showHexIme()
                        imeDone()
                    }
                    else -> instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                }
                awaitSheetAfterHex(when (exit) {
                    0 -> "Set"
                    1 -> "Cancel"
                    2 -> "Back"
                    3 -> "IME Done"
                    else -> "Back without IME"
                })
            }
        }
    }

    private fun launch(color: Int, waitForSheet: Boolean = true): ActivityScenario<SettingsActivity> {
        initialColor = color
        showing = true
        registry = SaveableStateRegistry(null) { true }
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            install(scenario)
            if (waitForSheet) button(R.string.drawer_color_hex)
            return scenario
        } catch (error: Throwable) {
            scenario.close()
            throw error
        }
    }

    private fun install(scenario: ActivityScenario<SettingsActivity>) {
        scenario.onActivity { activity ->
            val screenContext = localizedContext ?: activity
            activity.setContent {
                val density = LocalDensity.current
                val configuration = if (localizedContext != null) screenContext.resources.configuration else LocalConfiguration.current
                CompositionLocalProvider(
                    LocalContext provides screenContext,
                    LocalConfiguration provides configuration,
                    LocalSaveableStateRegistry provides registry,
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalDensity provides Density(density.density, if (largeText) 2f else density.fontScale),
                ) {
                    VesnaTheme(dark = dark) {
                        if (showing) {
                            DrawerAdvancedColorSheet(
                                initialColor = initialColor,
                                onConfirm = { color ->
                                    committedColor.set(color)
                                    commits.incrementAndGet()
                                    if (!keepOpenOnConfirm) showing = false
                                },
                                onDismiss = {
                                    dismissals.incrementAndGet()
                                    showing = false
                                },
                            )
                        }
                        if (showReferenceDialog) {
                            Dialog(
                                onDismissRequest = { showReferenceDialog = false },
                                properties = DialogProperties(usePlatformDefaultWidth = false),
                            ) {
                                Surface(
                                    modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(.87f),
                                    shape = RoundedCornerShape(2.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(text(R.string.drawer_color_hex))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun recreate(scenario: ActivityScenario<SettingsActivity>) {
        var saved: Map<String, List<Any?>>? = null
        scenario.onActivity { saved = registry.performSave() }
        scenario.recreate()
        registry = SaveableStateRegistry(saved) { true }
        install(scenario)
    }

    private fun openHex() {
        focusHex()
        click(R.string.drawer_color_hex)
        awaitHexDialog()
        awaitIme(false)
    }

    private fun containsVisible(node: AccessibilityNodeInfo, predicate: (AccessibilityNodeInfo) -> Boolean): Boolean {
        if (node.isVisibleToUser && predicate(node)) return true
        return (0 until node.childCount).any { index ->
            node.getChild(index)?.let { containsVisible(it, predicate) } == true
        }
    }

    private fun focusHex() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            val hex = text(R.string.drawer_color_hex)
            val save = text(R.string.rename_save)
            var sheetWindowId: Int? = null
            assertTrue("Advanced sheet did not gain window focus", until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val window = automation.windows.firstOrNull { candidate ->
                    candidate.type == AccessibilityWindowInfo.TYPE_APPLICATION && candidate.isFocused &&
                        candidate.root?.let { root ->
                            root.packageName?.toString() == context.packageName &&
                                containsVisible(root) { it.isClickable && !it.isEditable && it.contentDescription?.toString() == save }
                        } == true
                }
                sheetWindowId = window?.id
                window != null
            })
            val windowId = requireNotNull(sheetWindowId)
            val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
            fun nodeDiagnostics(): String {
                val nodes = visibleNodes(windowId, includeInvisible = true)
                val relevant = nodes.filter {
                    it.isFocused || (it.isScrollable && it.rangeInfo == null) || it.contentDescription?.toString() == hex
                }
                return "nodeCount=${nodes.size} nodes=" + relevant.joinToString { node ->
                    val bounds = Rect().also(node::getBoundsInScreen)
                    "class=${node.className} desc=${node.contentDescription} visible=${node.isVisibleToUser} " +
                        "focused=${node.isFocused} bounds=$bounds " +
                        "back=${node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }} " +
                        "forward=${node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }}"
                }
            }
            var target: AccessibilityNodeInfo? = null
            var previousBounds: Rect? = null
            var stableTopReads = 0
            val scrolled = until {
                val nodes = visibleNodes(windowId)
                val scrollable = nodes.asReversed().firstOrNull { it.isScrollable && it.rangeInfo == null }
                val candidate = nodes.firstOrNull {
                    it.isClickable && !it.isEditable && it.contentDescription?.toString() == hex
                }
                if (scrollable != null && scrollable.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }) {
                    previousBounds = null
                    stableTopReads = 0
                    scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    false
                } else {
                    val bounds = candidate?.let { Rect().also(it::getBoundsInScreen) }
                    if (bounds == null || bounds.width() < minimum || bounds.height() < minimum) {
                        previousBounds = null
                        stableTopReads = 0
                        false
                    } else {
                        stableTopReads = if (bounds == previousBounds) stableTopReads + 1 else 0
                        previousBounds = bounds
                        if (stableTopReads >= 1) {
                            target = candidate
                            true
                        } else false
                    }
                }
            }
            if (!scrolled) {
                assertTrue("Could not scroll the focused advanced sheet back to Hex: windowId=$windowId ${nodeDiagnostics()}", scrolled)
            }
            val hexTarget = requireNotNull(target)
            assertEquals("Hex belongs to another window", windowId, hexTarget.windowId)
            assertTrue("Hex is disabled", hexTarget.isEnabled)
            val beforeFocus = Rect().also(hexTarget::getBoundsInScreen)
            val focusRequested = !hexTarget.isFocused
            val focusAccepted = !focusRequested || hexTarget.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (!focusAccepted) {
                assertTrue("Hex rejected keyboard focus: windowId=$windowId bounds=$beforeFocus ${nodeDiagnostics()}", focusAccepted)
            }
            var windowFound = false
            var appWindow = false
            var windowFocused = false
            var hexVisible = false
            var hexFocused = false
            var hexLargeEnough = false
            val focused = until {
                val node = visibleNodes(windowId).firstOrNull {
                    it.isClickable && !it.isEditable && it.contentDescription?.toString() == hex
                }
                hexVisible = node != null
                hexFocused = node?.isFocused == true
                val bounds = node?.let { Rect().also(it::getBoundsInScreen) }
                hexLargeEnough = bounds != null && bounds.width() >= minimum && bounds.height() >= minimum
                val window = automation.windows.firstOrNull {
                    it.id == windowId && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
                }
                windowFound = window != null
                appWindow = window?.root?.packageName?.toString() == context.packageName
                windowFocused = window?.isFocused == true
                windowFound && appWindow && windowFocused && hexVisible && hexFocused && hexLargeEnough
            }
            if (!focused) {
                assertTrue(
                    "Hex did not gain keyboard focus in the focused sheet: windowId=$windowId " +
                        "windowFound=$windowFound appWindow=$appWindow windowFocused=$windowFocused " +
                        "hexVisible=$hexVisible hexFocused=$hexFocused hexLargeEnough=$hexLargeEnough " +
                        "beforeFocus=$beforeFocus focusRequested=$focusRequested focusAccepted=$focusAccepted ${nodeDiagnostics()}",
                    focused,
                )
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun awaitHexDialog() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            val hex = text(R.string.drawer_color_hex)
            assertTrue("Hex editor did not gain focus", until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.windows.any { window ->
                    window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isFocused &&
                        window.root?.let { root ->
                            root.packageName?.toString() == context.packageName &&
                                containsVisible(root) { it.isEditable && it.isFocused && it.contentDescription?.toString() == hex }
                        } == true
                }
            })
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun awaitIme(visible: Boolean) {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            assertTrue("IME visibility did not become $visible", until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                automation.windows.any {
                    it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                } == visible
            })
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun showHexIme() {
        assertTrue("Hex field did not accept accessibility click", field().performAction(AccessibilityNodeInfo.ACTION_CLICK))
        awaitIme(true)
    }

    private fun setDraft(value: String, expected: String = value) {
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        assertTrue("Could not edit hex", field().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        assertText(expected)
    }

    private fun setHex(value: String) {
        openHex()
        setDraft(value)
        click(R.string.drawer_color_set)
        awaitSheetAfterHex()
    }

    private fun awaitSheetAfterHex(exitName: String = "unspecified", expectHexFocus: Boolean = true) {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            var lastWindows: List<AccessibilityWindowInfo> = emptyList()
            var imeVisible = false
            var editorVisible = false
            var sheetFocused = false
            val hexDescription = text(R.string.drawer_color_hex)
            val settled = until {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val windows = automation.windows
                lastWindows = windows
                imeVisible = windows.any {
                    it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                }
                val appWindows = windows.filter {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        it.root?.let { root -> root.isVisibleToUser && root.packageName?.toString() == context.packageName } == true
                }
                editorVisible = appWindows.any { window ->
                    window.root?.let { root ->
                        containsVisible(root) { it.isEditable && it.contentDescription?.toString() == hexDescription }
                    } == true
                }
                sheetFocused = appWindows.any { window ->
                    window.isFocused && window.root?.let { root ->
                        containsVisible(root) {
                            it.isClickable && !it.isEditable && it.isFocused == expectHexFocus &&
                                it.contentDescription?.toString() == hexDescription
                        }
                    } == true
                }
                !imeVisible && !editorVisible && sheetFocused
            }
            if (!settled) {
                val windows = lastWindows.joinToString { window ->
                    val root = window.root
                    val hexVisible = root?.let {
                        containsVisible(it) { node ->
                            node.isClickable && !node.isEditable && node.contentDescription?.toString() == hexDescription
                        }
                    } == true
                    val hexFocused = root?.let {
                        containsVisible(it) { node ->
                            node.isClickable && !node.isEditable && node.isFocused &&
                                node.contentDescription?.toString() == hexDescription
                        }
                    } == true
                    val editorInWindow = root?.let {
                        containsVisible(it) { node -> node.isEditable && node.contentDescription?.toString() == hexDescription }
                    } == true
                    "id=${window.id} type=${window.type} layer=${window.layer} active=${window.isActive} " +
                        "focused=${window.isFocused} rootVisible=${root?.isVisibleToUser} package=${root?.packageName} " +
                        "editor=$editorInWindow hex=$hexVisible hexFocused=$hexFocused"
                }
                assertTrue(
                    "Hex dialog, keyboard or sheet focus did not settle: exit=$exitName " +
                        "imeVisible=$imeVisible editorVisible=$editorVisible sheetFocused=$sheetFocused expectedHexFocus=$expectHexFocus windows=[$windows]",
                    settled,
                )
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun assertText(value: String) {
        assertTrue("Expected hex $value", until { (field().text?.toString() ?: "") == value })
    }

    private fun assertPreview(label: Int, color: Int) {
        val preview = await("preview ${text(label)}") { it.text?.toString() == text(label) }
        assertTrue("Preview label is not visible to accessibility", preview.isVisibleToUser)
        assertHex(color)
        val hex = button(R.string.drawer_color_hex)
        assertTrue("Hex button is not focusable", hex.isFocusable && hex.isEnabled)
    }

    private fun assertHex(color: Int) {
        val expected = String.format(Locale.ROOT, "#%06x", color and 0xFFFFFF)
        assertTrue("Expected hex $expected", until {
            AccessibilityNodeInfoCompat.wrap(button(R.string.drawer_color_hex)).stateDescription?.toString() == expected
        })
    }

    private fun setSlider(id: Int, value: Float) {
        val node = slider(id)
        if (abs(node.rangeInfo.current - value) < .001f) return
        val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value) }
        assertTrue("Could not set ${text(id)}", node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
        assertSlider(id, value)
    }

    private fun assertSlider(id: Int, expected: Float) {
        assertTrue("Expected ${text(id)} to be $expected", until { abs(slider(id).rangeInfo.current - expected) < .02f })
    }

    private fun slider(id: Int) = await(text(id)) { it.rangeInfo != null && it.contentDescription?.toString() == text(id) }
    private fun field() = await("hex field") { it.isEditable && it.contentDescription?.toString() == text(R.string.drawer_color_hex) }
    private fun button(id: Int) = await(text(id)) { it.isClickable && !it.isEditable && it.contentDescription?.toString() == text(id) }
    private fun text(id: Int) = (localizedContext ?: context).getString(id)

    private fun click(id: Int) {
        val node = button(id)
        assertTrue("${text(id)} is disabled", node.isEnabled)
        assertTrue("Could not click ${text(id)}", node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun imeDone(): Rect {
        val previousInfo = automation.serviceInfo
        val info = automation.serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            var keyBounds: Rect? = null
            var windowId: Int? = null
            var stableSince = 0L
            val settled = until {
                val ime = automation.windows.firstOrNull {
                    it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
                }
                fun findDone(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                    val label = node.contentDescription?.toString() ?: node.text?.toString()
                    if (node.isVisibleToUser && (label.equals("Done", ignoreCase = true) ||
                            label?.startsWith("Done,", ignoreCase = true) == true)) return node
                    for (index in 0 until node.childCount) {
                        node.getChild(index)?.let { findDone(it)?.let { found -> return found } }
                    }
                    return null
                }
                val current = ime?.root?.let(::findDone)?.let { Rect().also(it::getBoundsInScreen) }
                if (current == null || current.isEmpty) {
                    keyBounds = null
                    windowId = ime?.id
                    false
                } else if (current != keyBounds || ime?.id != windowId) {
                    keyBounds = current
                    windowId = ime?.id
                    stableSince = SystemClock.uptimeMillis()
                    false
                } else {
                    SystemClock.uptimeMillis() - stableSince >= 300
                }
            }
            assertTrue("Visible IME Done key did not settle: windowId=$windowId bounds=$keyBounds", settled)
            val bounds = requireNotNull(keyBounds)
            tap(bounds.exactCenterX(), bounds.exactCenterY())
            instrumentation.waitForIdleSync()
            return bounds
        } finally {
            automation.serviceInfo = previousInfo
        }
    }

    private fun tapScrim(scenario: ActivityScenario<SettingsActivity>) {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            fun imeVisible() = automation.windows.any {
                it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.isVisibleToUser == true
            }
            if (imeVisible()) {
                val before = dismissals.get()
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                assertTrue("Keyboard did not close before scrim tap", until { !imeVisible() })
                assertEquals("Closing the keyboard must not dismiss the sheet", before, dismissals.get())
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
        var insets = Rect()
        scenario.onActivity { activity ->
            activity.window.decorView.rootWindowInsets?.let {
                insets = Rect(it.systemWindowInsetLeft, it.systemWindowInsetTop, it.systemWindowInsetRight, it.systemWindowInsetBottom)
            }
        }
        var bounds: Rect? = null
        var since = 0L
        assertTrue("Sheet scrim did not settle", until {
            val current = Rect().also(await("sheet scrim") {
                it.contentDescription?.toString() == "Close sheet" && !it.isFocusable
            }::getBoundsInScreen)
            val now = SystemClock.uptimeMillis()
            if (current != bounds) {
                bounds = current
                since = now
                false
            } else {
                now - since >= 300
            }
        })
        val metrics = context.resources.displayMetrics
        val margin = ceil(24f * metrics.density).toInt()
        val safe = Rect(
            maxOf(margin, insets.left),
            maxOf(margin, insets.top),
            metrics.widthPixels - maxOf(margin, insets.right),
            metrics.heightPixels - maxOf(margin, insets.bottom),
        )
        assertTrue("No safe area inside sheet scrim", safe.intersect(requireNotNull(bounds)))
        tap(safe.exactCenterX(), safe.top + safe.height() * .75f)
    }

    private fun swipeDown(x: Float, startY: Float, endY: Float) {
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("Touch injection failed", automation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
        var y = startY
        send(MotionEvent.ACTION_DOWN, y)
        try {
            repeat(8) { step ->
                SystemClock.sleep(16)
                y = startY + (endY - startY) * (step + 1) / 8f
                send(MotionEvent.ACTION_MOVE, y)
            }
        } finally {
            send(MotionEvent.ACTION_UP, y)
        }
    }

    private fun tap(x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(time, time + 40, MotionEvent.ACTION_UP, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue(automation.injectInputEvent(down, true))
            assertTrue(automation.injectInputEvent(up, true))
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun await(description: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        do {
            val nodes = visibleNodes()
            nodes.firstOrNull(predicate)?.let { return it }
            if (nodes.filter { it.isScrollable }.asReversed().none { it.performAction(direction) }) {
                direction = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        logWindows()
        throw AssertionError("Could not find $description")
    }

    private fun visibleNodes(windowId: Int? = null, includeInvisible: Boolean = false): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun collect(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
            (if (node.refresh() && (includeInvisible || node.isVisibleToUser)) listOf(node) else emptyList()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::collect).orEmpty() }
        if (windowId != null) {
            val root = automation.windows.firstOrNull {
                it.id == windowId && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
            }?.root
            return root?.takeIf { it.packageName?.toString() == context.packageName }?.let(::collect).orEmpty()
        }
        fun isSheet(nodes: List<AccessibilityNodeInfo>) = nodes.any {
            it.isEditable || it.contentDescription?.toString() == "Close sheet" ||
                (it.isClickable && it.contentDescription?.toString() == text(R.string.drawer_color_hex))
        } || (nodes.any { it.isScrollable && it.rangeInfo == null } && nodes.any {
            it.isEnabled && it.isClickable && !it.isEditable &&
                it.contentDescription?.toString() == text(R.string.rename_save)
        })
        val root = automation.rootInActiveWindow
        val active = root?.takeIf { it.packageName?.toString() == context.packageName }?.let(::collect).orEmpty()
        if (isSheet(active)) return active

        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            return automation.windows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
                .mapNotNull { it.root }
                .filter { it.packageName?.toString() == context.packageName }
                .map(::collect)
                .firstOrNull(::isSheet).orEmpty()
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun logWindows() {
        val info = automation.serviceInfo
        val flags = info.flags
        info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            for (window in automation.windows) {
                val bounds = Rect().also(window::getBoundsInScreen)
                val root = window.root
                Log.e("DrawerAdvancedColorTest", "window id=${window.id} type=${window.type} layer=${window.layer} active=${window.isActive} focused=${window.isFocused} bounds=$bounds package=${root?.packageName}")
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        logWindows()
        return false
    }
}
