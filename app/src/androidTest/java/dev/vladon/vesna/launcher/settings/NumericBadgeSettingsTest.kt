package dev.vladon.vesna.launcher.settings

import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.notifications.BadgePosition
import dev.vladon.vesna.launcher.notifications.BadgeSize
import dev.vladon.vesna.launcher.notifications.BadgeStyle
import dev.vladon.vesna.launcher.notifications.NotificationBadgeDrawable
import dev.vladon.vesna.launcher.notifications.NotificationBadges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NumericBadgeSettingsTest {
    @Test
    fun controlsChangeThePreviewAndSurviveRecreationWithoutNotificationAccess() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        NotificationBadges.init(context)
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(
            "badge_style", "badge_size", "badge_position", "badge_numeric_corner_radius", "badge_numeric_outline",
            "badge_numeric_surface_color", "badge_numeric_text_color", "badge_numeric_accent_color",
            "badge_numeric_minimum_text_contrast", "badge_numeric_minimum_accent_contrast",
            "badge_numeric_minimum_text_tone_difference"
        )
        val saved = preferences.all.filterKeys { it in keys }
        val oldStyle = NotificationBadges.style
        val oldSize = NotificationBadges.size
        val oldPosition = NotificationBadges.position
        val oldRadius = NotificationBadges.numericCornerRadius
        val oldOutline = NotificationBadges.numericOutline
        val oldSurfaceColor = NotificationBadges.numericSurfaceColor
        val oldTextColor = NotificationBadges.numericTextColor
        val oldAccentColor = NotificationBadges.numericAccentColor
        val oldMinimumTextContrast = NotificationBadges.numericMinimumTextContrast
        val oldMinimumTextToneDifference = NotificationBadges.numericMinimumTextToneDifference
        val oldMinimumAccentContrast = NotificationBadges.numericMinimumAccentContrast
        val refresh = NotificationBadges.refresh
        try {
            instrumentation.runOnMainSync {
                NotificationBadges.refresh = null
                NotificationBadges.style = BadgeStyle.NUMERIC
                NotificationBadges.size = BadgeSize.LARGE
                NotificationBadges.position = BadgePosition.TOP_RIGHT
                NotificationBadges.numericCornerRadius = 50
                NotificationBadges.numericOutline = false
                NotificationBadges.numericSurfaceColor = null
                NotificationBadges.numericTextColor = null
                NotificationBadges.numericAccentColor = null
                NotificationBadges.numericMinimumTextContrast = 45
                NotificationBadges.numericMinimumTextToneDifference = 20
                NotificationBadges.numericMinimumAccentContrast = 20
            }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/notification-badges"))
                .setClass(context, SettingsActivity::class.java)
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                fun findPreview(view: View): ImageView? {
                    if (view is ImageView && view.foreground is NotificationBadgeDrawable) return view
                    if (view is ViewGroup) {
                        for (index in 0 until view.childCount) findPreview(view.getChildAt(index))?.let { return it }
                    }
                    return null
                }
                fun preview(): Bitmap {
                    lateinit var bitmap: Bitmap
                    scenario.onActivity { activity ->
                        val drawable = checkNotNull(findPreview(activity.window.decorView)?.foreground)
                        val oldBounds = Rect(drawable.bounds)
                        bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        try {
                            drawable.setBounds(0, 0, 100, 100)
                            drawable.draw(Canvas(bitmap))
                        } finally {
                            drawable.bounds = oldBounds
                        }
                    }
                    return bitmap
                }
                val label = context.getString(R.string.settings_badge_corner_radius)
                val decrease = context.getString(R.string.settings_badge_corner_radius_decrease)
                val increase = context.getString(R.string.settings_badge_corner_radius_increase)
                val outlineLabel = context.getString(R.string.settings_badge_outline)
                fun described(label: String) = automation.root()?.findVisible { it.contentDescription?.toString() == label }
                fun outline() = automation.root()?.findVisible { it.text?.toString() == outlineLabel }
                    ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isCheckable } }
                fun radiusSlider() = automation.root()?.findVisible { node ->
                    val range = node.rangeInfo
                    range != null && range.min == 0f && range.max == 100f &&
                        node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id } &&
                        (node.findVisible { it.contentDescription?.toString() == label } != null ||
                            generateSequence(node.parent) { it.parent }.any { it.contentDescription?.toString() == label })
                }

                val pageTitle = context.getString(R.string.settings_notification_badges)
                val ready = until {
                    var focused = false
                    scenario.onActivity {
                        focused = it.window.decorView.hasWindowFocus()
                    }
                    focused && automation.root()?.findVisible {
                        it.text?.toString() == pageTitle || it.contentDescription?.toString() == pageTitle
                    } != null
                }
                assertTrue("Notification badge settings must be visible and the Activity window focused before changing the radius", ready)
                fun clickRadiusControl(description: String) {
                    fun control() = described(description)?.let { node ->
                        generateSequence(node) { it.parent }.firstOrNull { it.isEnabled && it.isClickable }
                    }
                    val node = reveal(automation, find = ::control)
                        ?: reveal(automation, forward = false, find = ::control)
                    assertTrue(if (node != null) "" else "Missing enabled clickable radius control $description: ${automation.radiusDiagnostics(label)}", node != null)
                    val clicked = requireNotNull(node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    assertTrue(if (clicked) "" else "Could not click radius control $description: ${automation.radiusDiagnostics(label)}", clicked)
                }
                clickRadiusControl(increase)
                assertTrue(until { NotificationBadges.numericCornerRadius == 55 })
                clickRadiusControl(decrease)
                assertTrue(until { NotificationBadges.numericCornerRadius == 50 })
                val before = preview()
                try {
                    var slider: AccessibilityNodeInfo? = null
                    val sliderFound = until {
                        slider = reveal(automation) { radiusSlider()?.takeIf { it.rangeInfo?.current == 50f } }
                        slider != null
                    }
                    assertTrue(if (sliderFound) "" else automation.radiusDiagnostics(label), sliderFound)
                    val actualSlider = requireNotNull(slider)
                    val progressSet = actualSlider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0f)
                    })
                    assertTrue(if (progressSet) "" else automation.radiusDiagnostics(label), progressSet)
                    assertTrue(until { NotificationBadges.numericCornerRadius == 0 })
                    val progressUpdated = until { radiusSlider()?.rangeInfo?.current == 0f }
                    assertTrue(if (progressUpdated) "" else automation.radiusDiagnostics(label), progressUpdated)
                    assertTrue("The sample must redraw when the radius changes", until {
                        val changed = preview()
                        try { !before.sameAs(changed) } finally { changed.recycle() }
                    })
                } finally {
                    before.recycle()
                }
                val square = preview()
                try {
                    assertTrue(Color.alpha(square.getPixel(55, 1)) > 0)
                    assertTrue(reveal(automation) { outline() }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
                    assertTrue(until { NotificationBadges.numericOutline && outline()?.isChecked == true })
                    assertTrue("The outline must be visible in the sample", until {
                        val changed = preview()
                        try { !square.sameAs(changed) } finally { changed.recycle() }
                    })
                    val outlined = preview()
                    try {
                        scenario.recreate()
                        scenario.onActivity { NotificationBadges.init(it) }
                        assertEquals(0, NotificationBadges.numericCornerRadius)
                        assertTrue(NotificationBadges.numericOutline)
                        assertTrue(reveal(automation) { outline() }?.isChecked == true)
                        val recreatedSliderFound = until {
                            reveal(automation, forward = false) { radiusSlider()?.takeIf { it.rangeInfo?.current == 0f } } != null
                        }
                        assertTrue(if (recreatedSliderFound) "" else automation.radiusDiagnostics(label), recreatedSliderFound)
                        assertTrue("Recreated settings must retain the actual sample appearance", until {
                            val recreated = preview()
                            try { outlined.sameAs(recreated) } finally { recreated.recycle() }
                        })
                    } finally {
                        outlined.recycle()
                    }
                } finally {
                    square.recycle()
                }
                val colorsLabel = context.getString(R.string.settings_style_colors)
                assertTrue(reveal(automation) {
                    automation.root()?.findVisible { it.text?.toString() == colorsLabel }
                        ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)

                fun selectSwatch(exclude: Int? = null): Int {
                    val colorPattern = Regex("#[0-9A-Fa-f]{6}")
                    fun actionable(node: AccessibilityNodeInfo): Boolean =
                        node.isVisibleToUser && node.isEnabled && node.isCheckable && !node.isChecked &&
                            node.isClickable && node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                    fun radio(label: AccessibilityNodeInfo): AccessibilityNodeInfo? =
                        label.findVisible(::actionable)
                            ?: generateSequence(label.parent) { it.parent }.firstOrNull(::actionable)
                    fun findSwatch(description: String? = null) = automation.root()?.findVisible { node ->
                        val value = node.contentDescription?.toString() ?: return@findVisible false
                        val match = colorPattern.find(value) ?: return@findVisible false
                        (description == null || value == description) &&
                            value == context.getString(R.string.settings_style_color_value, match.value) &&
                            Color.parseColor(match.value) != exclude && radio(node) != null
                    }
                    val swatch = reveal(automation) { findSwatch() }
                        ?: reveal(automation, forward = false) { findSwatch() }
                    assertTrue(if (swatch != null) "" else automation.swatchDiagnostics(null), swatch != null)
                    val description = requireNotNull(swatch).contentDescription.toString()
                    val hex = requireNotNull(colorPattern.find(description)).value
                    val color = Color.parseColor(hex)
                    val clicked = until {
                        findSwatch(description)?.let { radio(it) }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    }
                    assertTrue(if (clicked) "" else automation.swatchDiagnostics(description), clicked)
                    return color
                }
                fun selectTab(label: String, vararg expectedControls: Int) {
                    fun findTab() = automation.root()?.findVisible {
                        it.text?.toString() == label || it.contentDescription?.toString() == label
                    }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isEnabled && it.isClickable } }
                    val tab = reveal(automation, find = ::findTab)
                        ?: reveal(automation, forward = false, find = ::findTab)
                    assertTrue(if (tab != null) "" else "Missing enabled clickable tab $label: ${automation.pickerDiagnostics()}", tab != null)
                    val clickedTab = requireNotNull(tab)
                    val clicked = clickedTab.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    assertTrue(if (clicked) "" else "Could not click tab $label: ${automation.pickerDiagnostics()}", clicked)
                    fun selected(node: AccessibilityNodeInfo): Boolean =
                        node.refresh() && (node.isSelected || (node.isCheckable && node.isChecked))
                    val observed = until {
                        selected(clickedTab) || automation.root()?.findVisible {
                            it.text?.toString() == label || it.contentDescription?.toString() == label
                        }?.let { node -> generateSequence(node) { it.parent }.any(::selected) } == true
                    }
                    if (!observed) {
                        for (control in expectedControls) {
                            val controlLabel = context.getString(control)
                            fun findControl() = automation.root()?.findVisible {
                                it.text?.toString() == controlLabel || it.contentDescription?.toString() == controlLabel
                            }
                            val found = reveal(automation, find = ::findControl)
                                ?: reveal(automation, forward = false, find = ::findControl)
                            assertTrue(if (found != null) "" else "Missing control $controlLabel after selecting tab $label: ${automation.pickerDiagnostics()}", found != null)
                        }
                    }
                }
                val surface = selectSwatch(context.getColor(R.color.notification_dot))
                assertTrue(until { NotificationBadges.numericSurfaceColor == surface })
                selectTab(context.getString(R.string.settings_style_text), R.string.settings_style_text_color)
                val contrastIncrease = context.getString(R.string.settings_style_contrast_increase)
                fun findContrastIncrease() = described(contrastIncrease)
                val increaseContrast = requireNotNull(
                    reveal(automation, find = ::findContrastIncrease)
                        ?: reveal(automation, forward = false, find = ::findContrastIncrease)
                )
                assertTrue(increaseContrast.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until { NotificationBadges.numericMinimumTextToneDifference == 21 })
                assertEquals(45, NotificationBadges.numericMinimumTextContrast)
                val text = selectSwatch()
                assertTrue(until { NotificationBadges.numericTextColor == text })
                val accessibilityContrast = context.getString(R.string.settings_style_accessibility_contrast)
                assertTrue(reveal(automation) {
                    automation.root()?.findVisible { it.text?.toString() == accessibilityContrast }
                        ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
                val minimumLabel = context.getString(R.string.settings_style_accessibility_minimum)
                fun minimumSlider() = automation.root()?.findVisible { node ->
                    val range = node.rangeInfo
                    range != null && range.min == 45f && range.max == 70f &&
                        node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id } &&
                        (node.findVisible { it.contentDescription?.toString() == minimumLabel || it.text?.toString() == minimumLabel } != null ||
                            generateSequence(node.parent) { it.parent }.any {
                                it.contentDescription?.toString() == minimumLabel ||
                                    it.findVisible { child -> child.text?.toString() == minimumLabel } != null
                            })
                }
                val minimum = requireNotNull(reveal(automation) { minimumSlider() }
                    ?: reveal(automation, forward = false) { minimumSlider() })
                assertTrue(minimum.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {
                    putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 70f)
                }))
                assertTrue(until { NotificationBadges.numericMinimumTextContrast == 70 })
                assertEquals(21, NotificationBadges.numericMinimumTextToneDifference)
                val resetLabel = context.getString(R.string.settings_style_accessibility_reset)
                assertTrue(reveal(automation) {
                    automation.root()?.findVisible { it.text?.toString() == resetLabel || it.contentDescription?.toString() == resetLabel }
                        ?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
                assertTrue(until { NotificationBadges.numericMinimumTextContrast == 45 })
                assertEquals(21, NotificationBadges.numericMinimumTextToneDifference)
                selectTab(context.getString(R.string.settings_style_accent), R.string.settings_style_contrast_increase, R.string.settings_style_fixed_colors)
                val accent = selectSwatch(surface)
                assertTrue(until { NotificationBadges.numericAccentColor?.let { effectiveAccentColor(it, surface, NotificationBadges.numericMinimumAccentContrast) } == accent })
                val requestedAccent = NotificationBadges.numericAccentColor

                fun previewHasColors(): Boolean {
                    val bitmap = preview()
                    return try {
                        bitmap.getPixel(58, 5) == surface && bitmap.getPixel(70, 1) == accent
                    } finally {
                        bitmap.recycle()
                    }
                }
                assertTrue("The sample must show the selected fill and outline", until { previewHasColors() })
                scenario.recreate()
                scenario.onActivity { NotificationBadges.init(it) }
                assertEquals(surface, NotificationBadges.numericSurfaceColor)
                assertEquals(text, NotificationBadges.numericTextColor)
                assertEquals(requestedAccent, NotificationBadges.numericAccentColor)
                assertEquals(21, NotificationBadges.numericMinimumTextToneDifference)
                assertEquals(45, NotificationBadges.numericMinimumTextContrast)
                assertTrue("The recreated sample must retain the selected fill and outline", until { previewHasColors() })
                assertTrue(reveal(automation, forward = false) { described(label) } != null)
                scenario.onActivity { NotificationBadges.style = BadgeStyle.DOTS }
                assertTrue(until { described(label) == null && outline() == null })
                assertTrue("Dots must remain unchanged by numeric settings", until {
                    val actual = preview()
                    val expected = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                    try {
                        NotificationBadgeDrawable(
                            context.getColor(R.color.notification_dot), 3, BadgeStyle.DOTS,
                            BadgeSize.LARGE, BadgePosition.TOP_RIGHT
                        ).apply {
                            setBounds(0, 0, 100, 100)
                            draw(Canvas(expected))
                        }
                        actual.sameAs(expected)
                    } finally {
                        actual.recycle()
                        expected.recycle()
                    }
                })
                scenario.onActivity { NotificationBadges.style = BadgeStyle.DYNAMIC }
                assertTrue(until { described(label) == null && outline() == null })
                val dynamicColor = context.getColor(R.color.badge_preview_dynamic)
                assertTrue("Dynamic preview must show its fill and glyph", until {
                    val bitmap = preview()
                    try {
                        bitmap.getPixel(62, 23) == dynamicColor &&
                            bitmap.getPixel(77, 13) == Color.WHITE && bitmap.getPixel(77, 30) == Color.WHITE
                    } finally {
                        bitmap.recycle()
                    }
                })
                scenario.onActivity {
                    NotificationBadges.position = BadgePosition.BOTTOM_LEFT
                    NotificationBadges.size = BadgeSize.SMALL
                }
                assertTrue("Dynamic preview must respect position and size", until {
                    val bitmap = preview()
                    try {
                        bitmap.getPixel(6, 84) == dynamicColor && bitmap.getPixel(16, 77) == Color.WHITE &&
                            bitmap.getPixel(99, 0) == Color.TRANSPARENT
                    } finally {
                        bitmap.recycle()
                    }
                })
                for (size in BadgeSize.entries) {
                    for (position in BadgePosition.entries) {
                        scenario.onActivity {
                            NotificationBadges.size = size
                            NotificationBadges.position = position
                        }
                        val fraction = when (size) {
                            BadgeSize.SMALL -> 0.32f
                            BadgeSize.MEDIUM -> 0.39f
                            BadgeSize.LARGE -> 0.46f
                        }
                        val left = position == BadgePosition.TOP_LEFT || position == BadgePosition.BOTTOM_LEFT
                        val top = position == BadgePosition.TOP_LEFT || position == BadgePosition.TOP_RIGHT
                        val centerX = ((if (left) fraction / 2 else 1 - fraction / 2) * 100).toInt()
                        val centerY = ((if (top) fraction / 2 else 1 - fraction / 2) * 100).toInt()
                        assertTrue("Dynamic preview must respect $size and $position", until {
                            val bitmap = preview()
                            try {
                                Color.alpha(bitmap.getPixel(centerX, centerY)) > 0 &&
                                    Color.alpha(bitmap.getPixel(if (left) 99 else 0, if (top) 99 else 0)) == 0
                            } finally {
                                bitmap.recycle()
                            }
                        })
                    }
                }
                scenario.onActivity {
                    NotificationBadges.size = BadgeSize.SMALL
                    NotificationBadges.position = BadgePosition.BOTTOM_LEFT
                }
                assertTrue(until {
                    val bitmap = preview()
                    try { bitmap.getPixel(6, 84) == dynamicColor } finally { bitmap.recycle() }
                })
                val styleLabel = context.getString(R.string.settings_badge_style)
                for (step in 0 until 12) {
                    val scroll = automation.root()?.findVisible { it.isScrollable } ?: break
                    if (!scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) break
                    automation.waitForIdle(250, 4_000)
                }
                val styleNode = requireNotNull(reveal(automation, forward = false) {
                    automation.root()?.findVisible { it.text?.toString() == styleLabel }
                })
                val styleRow = requireNotNull(generateSequence(styleNode) { it.parent }.firstOrNull { it.isClickable })
                val styleBounds = Rect().also { styleRow.getBoundsInScreen(it) }
                var wasInTouchMode = false
                scenario.onActivity { wasInTouchMode = it.window.decorView.isInTouchMode }
                try {
                    assertTrue("Activity window must be focused before changing input mode", until {
                        var focused = false
                        scenario.onActivity { focused = it.window.decorView.hasWindowFocus() }
                        focused
                    })
                    instrumentation.setInTouchMode(false)
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                    var focusDiagnostics = ""
                    val parked = until {
                        var focused = false
                        scenario.onActivity { activity ->
                            val decor = activity.window.decorView
                            val content = activity.findViewById<View>(android.R.id.content)
                            val requested = content.requestFocus()
                            focused = requested && !content.isInTouchMode && content.isFocused
                            focusDiagnostics = "windowFocused=${decor.hasWindowFocus()}, isInTouchMode=${content.isInTouchMode}, " +
                                "isFocusable=${content.isFocusable}, isFocused=${content.isFocused}, requestFocus=$requested"
                        }
                        focused
                    }
                    assertTrue("Content must hold focus outside touch mode: $focusDiagnostics", parked)
                    var previewDiagnostics = ""
                    val previewMatches = until {
                        val location = IntArray(2)
                        var width = 0
                        var height = 0
                        val visibleBounds = Rect()
                        var fullyVisible = false
                        var windowFocused = false
                        var rtl = false
                        scenario.onActivity { activity ->
                            windowFocused = activity.window.decorView.hasWindowFocus()
                            val image = checkNotNull(findPreview(activity.window.decorView))
                            image.getLocationOnScreen(location)
                            width = image.width
                            height = image.height
                            fullyVisible = image.getGlobalVisibleRect(visibleBounds) &&
                                visibleBounds.width() >= width && visibleBounds.height() >= height
                            rtl = image.layoutDirection == View.LAYOUT_DIRECTION_RTL
                        }
                        if (!windowFocused) {
                            previewDiagnostics = "Activity window is not focused: location=${location.contentToString()}, width=$width, height=$height, visibleBounds=$visibleBounds"
                            return@until false
                        }
                        if (!fullyVisible) {
                            previewDiagnostics = "Preview not fully visible: location=${location.contentToString()}, width=$width, height=$height, visibleBounds=$visibleBounds"
                            return@until false
                        }
                        val screenshot = automation.takeScreenshot() ?: return@until false
                        try {
                            val sampleColor = context.getColor(R.color.badge_style_dynamic)
                            var magenta = false
                            var white = false
                            val left = if (rtl) styleBounds.left else styleBounds.centerX()
                            val right = if (rtl) styleBounds.centerX() else styleBounds.right
                            for (y in maxOf(0, styleBounds.top) until minOf(screenshot.height, styleBounds.bottom)) {
                                for (x in maxOf(0, left) until minOf(screenshot.width, right)) {
                                    when (screenshot.getPixel(x, y)) {
                                        sampleColor -> magenta = true
                                        Color.WHITE -> white = true
                                    }
                                }
                            }
                            fun envelopePixel(x: Float, y: Float): Int =
                                screenshot.getPixel(location[0] + (width * x).toInt(), location[1] + (height * y).toInt())
                            val pixels = listOf(
                                envelopePixel(0.50f, 0.05f), envelopePixel(0.50f, 0.20f),
                                envelopePixel(0.50f, 0.55f), envelopePixel(0.15f, 0.60f),
                                envelopePixel(0.85f, 0.75f)
                            )
                            previewDiagnostics = "rowBounds=$styleBounds, rtl=$rtl, magenta=$magenta, white=$white, " +
                                "visiblePreviewBounds=$visibleBounds, pixels=${pixels.joinToString { "0x%08X".format(it) }}"
                            magenta && white &&
                                pixels[0] == Color.rgb(0x7e, 0x81, 0x80) &&
                                pixels[1] == Color.rgb(0xde, 0xdf, 0xdd) &&
                                pixels[2] == Color.rgb(0xde, 0xdf, 0xdd) &&
                                pixels[3] == Color.rgb(0x7e, 0x81, 0x80) &&
                                pixels[4] == Color.rgb(0xb8, 0xba, 0xb9)
                        } finally {
                            screenshot.recycle()
                        }
                    }
                    assertTrue("Style sample and envelope must match the preview with focus parked: $previewDiagnostics", previewMatches)
                } finally {
                    instrumentation.setInTouchMode(wasInTouchMode)
                }
                assertEquals(0, NotificationBadges.numericCornerRadius)
                assertTrue(NotificationBadges.numericOutline)
            }
        } finally {
            instrumentation.runOnMainSync {
                NotificationBadges.style = oldStyle
                NotificationBadges.size = oldSize
                NotificationBadges.position = oldPosition
                NotificationBadges.numericCornerRadius = oldRadius
                NotificationBadges.numericOutline = oldOutline
                NotificationBadges.numericSurfaceColor = oldSurfaceColor
                NotificationBadges.numericTextColor = oldTextColor
                NotificationBadges.numericAccentColor = oldAccentColor
                NotificationBadges.numericMinimumTextContrast = oldMinimumTextContrast
                NotificationBadges.numericMinimumTextToneDifference = oldMinimumTextToneDifference
                NotificationBadges.numericMinimumAccentContrast = oldMinimumAccentContrast
                val editor = preferences.edit()
                keys.forEach { editor.remove(it) }
                saved.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is String -> editor.putString(key, value)
                    }
                }
                editor.commit()
                NotificationBadges.refresh = refresh
                refresh?.invoke()
            }
        }
    }

    @Test
    fun numericAccentPaletteUsesThemeRatherThanCustomSettingsSurface() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        NotificationBadges.init(context)
        val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(
            AppearancePreferences.THEME_MODE, "style_settings_surface", "badge_style",
            "badge_numeric_surface_color", "badge_numeric_accent_color", "badge_numeric_minimum_accent_contrast",
        )
        val saved = raw.all.filterKeys { it in keys }
        val refresh = NotificationBadges.refresh
        try {
            for (dark in listOf(false, true)) {
                instrumentation.runOnMainSync {
                    NotificationBadges.refresh = null
                    AppearancePreferences(context).themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
                    SurfaceStylePreferences(context).set(StyleSurface.SETTINGS, StyleColorRole.SURFACE, if (dark) Color.WHITE else Color.BLACK)
                    NotificationBadges.style = BadgeStyle.NUMERIC
                    NotificationBadges.numericSurfaceColor = if (dark) Color.BLACK else Color.WHITE
                    NotificationBadges.numericAccentColor = null
                    NotificationBadges.numericMinimumAccentContrast = 20
                }
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("vesna://settings/notification-badges"))
                    .setClass(context, SettingsActivity::class.java)
                ActivityScenario.launch<SettingsActivity>(intent).use {
                    fun action(label: String) = automation.root()?.findVisible {
                        it.text?.toString() == label || it.contentDescription?.toString() == label
                    }?.let { node -> generateSequence(node) { it.parent }.firstOrNull { it.isClickable } }
                    fun tap(label: String) {
                        val node = reveal(automation, find = { action(label) })
                            ?: reveal(automation, forward = false, find = { action(label) })
                        assertTrue(requireNotNull(node).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    }
                    tap(context.getString(R.string.settings_style_colors))
                    tap(context.getString(R.string.settings_style_accent))
                    val hex = if (dark) "#FFD9DF" else "#900036"
                    val color = context.getString(R.string.settings_style_color_value, hex)
                    val palettePrefix = context.getString(R.string.settings_style_swatch_position, 1, 1).substringBefore("1")
                    fun label(node: AccessibilityNodeInfo): String? {
                        node.contentDescription?.toString()?.let { return it }
                        for (i in 0 until node.childCount) {
                            node.getChild(i)?.let { label(it) }?.let { return it }
                        }
                        return null
                    }
                    fun fixed() = automation.root()?.findVisible { node ->
                        val state = AccessibilityNodeInfoCompat.wrap(node).stateDescription?.toString().orEmpty()
                        node.isCheckable && label(node) == color && !state.contains(palettePrefix)
                    }
                    fun revealFixed(): AccessibilityNodeInfo? {
                        for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                            for (step in 0 until 40) {
                                fixed()?.let { return it }
                                val scrollables = mutableListOf<AccessibilityNodeInfo>()
                                fun collect(node: AccessibilityNodeInfo) {
                                    for (i in 0 until node.childCount) node.getChild(i)?.let(::collect)
                                    if (node.isVisibleToUser && node.isScrollable) scrollables.add(node)
                                }
                                automation.root()?.let(::collect)
                                if (!scrollables.any { it.performAction(action) }) break
                                automation.waitForIdle(50, 2_000)
                            }
                        }
                        return fixed()
                    }
                    val found = revealFixed()
                    assertNotNull(if (found == null) "Missing color=$color dark=$dark\n${automation.pickerDiagnostics()}" else "", found)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                val edit = raw.edit()
                keys.forEach { edit.remove(it) }
                saved.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> edit.putBoolean(key, value)
                        is Int -> edit.putInt(key, value)
                        is String -> edit.putString(key, value)
                    }
                }
                edit.commit()
                NotificationBadges.refresh = refresh
                refresh?.invoke()
            }
        }
    }

    private fun UiAutomation.pickerDiagnostics(): String {
        val root = root() ?: return "Accessibility root is absent"
        val lines = mutableListOf<String>()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (lines.size >= 250) return
            if (node.isVisibleToUser && (node.isScrollable || node.isCheckable || node.contentDescription != null)) {
                val bounds = Rect().also(node::getBoundsInScreen)
                lines.add("depth=$depth class=${node.className} bounds=$bounds scrollable=${node.isScrollable} checkable=${node.isCheckable} checked=${node.isChecked} description=${node.contentDescription} state=${AccessibilityNodeInfoCompat.wrap(node).stateDescription} actions=${node.actionList.joinToString { it.id.toString() }}")
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, depth + 1) }
        }
        visit(root, 0)
        return lines.joinToString("\n")
    }

    private fun UiAutomation.root(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) clearCache()
        return rootInActiveWindow
    }

    private fun UiAutomation.radiusDiagnostics(label: String): String {
        val root = root() ?: return "Radius diagnostics: accessibility root is absent (label=$label)"
        fun details(node: AccessibilityNodeInfo): String {
            val range = node.rangeInfo
            val actions = node.actionList.joinToString { "${it.id}:${it.label}" }
            return "class=${node.className}, text=${node.text}, contentDescription=${node.contentDescription}, " +
                "visible=${node.isVisibleToUser}, enabled=${node.isEnabled}, focusable=${node.isFocusable}, " +
                "range=${if (range == null) "null" else "min=${range.min}, max=${range.max}, current=${range.current}"}, " +
                "actions=[$actions]"
        }
        val matches = mutableListOf<AccessibilityNodeInfo>()
        fun collect(node: AccessibilityNodeInfo) {
            if (node.isVisibleToUser &&
                (node.text?.toString() == label || node.contentDescription?.toString() == label || node.rangeInfo != null)) {
                matches.add(node)
            }
            for (index in 0 until node.childCount) node.getChild(index)?.let { collect(it) }
        }
        collect(root)
        if (matches.isEmpty()) return "Radius diagnostics: no visible label or range matches (label=$label)"
        return buildString {
            appendLine("Radius diagnostics (label=$label):")
            fun children(node: AccessibilityNodeInfo, depth: Int) {
                if (depth > 2) return
                for (index in 0 until node.childCount) {
                    val child = node.getChild(index) ?: continue
                    appendLine("  child depth=$depth: ${details(child)}")
                    children(child, depth + 1)
                }
            }
            matches.forEach { node ->
                appendLine("match: ${details(node)}")
                var ancestor = node.parent
                var depth = 1
                while (ancestor != null) {
                    appendLine("  ancestor depth=$depth: ${details(ancestor)}")
                    ancestor = ancestor.parent
                    depth++
                }
                children(node, 1)
            }
        }
    }

    private fun UiAutomation.swatchDiagnostics(description: String?): String {
        val root = root() ?: return "Swatch diagnostics: accessibility root is absent (description=$description)"
        val colorPattern = Regex("#[0-9A-Fa-f]{6}")
        fun details(node: AccessibilityNodeInfo): String {
            val actions = node.actionList.joinToString { "${it.id}:${it.label}" }
            return "class=${node.className}, text=${node.text}, contentDescription=${node.contentDescription}, " +
                "visible=${node.isVisibleToUser}, enabled=${node.isEnabled}, clickable=${node.isClickable}, " +
                "checkable=${node.isCheckable}, checked=${node.isChecked}, selected=${node.isSelected}, actions=[$actions]"
        }
        val matches = mutableListOf<AccessibilityNodeInfo>()
        fun collect(node: AccessibilityNodeInfo) {
            val value = node.contentDescription?.toString()
            if (matches.size < 6 && node.isVisibleToUser && value != null &&
                (if (description == null) colorPattern.containsMatchIn(value) else value == description)) {
                matches.add(node)
            }
            for (index in 0 until node.childCount) node.getChild(index)?.let { collect(it) }
        }
        collect(root)
        if (matches.isEmpty()) return "Swatch diagnostics: no visible color-description matches (description=$description)"
        return buildString {
            appendLine("Swatch diagnostics (description=$description):")
            fun children(node: AccessibilityNodeInfo, depth: Int) {
                if (depth > 2) return
                for (index in 0 until node.childCount) {
                    val child = node.getChild(index) ?: continue
                    appendLine("  child depth=$depth: ${details(child)}")
                    children(child, depth + 1)
                }
            }
            matches.forEach { node ->
                appendLine("match: ${details(node)}")
                var ancestor = node.parent
                var depth = 1
                while (ancestor != null) {
                    appendLine("  ancestor depth=$depth: ${details(ancestor)}")
                    ancestor = ancestor.parent
                    depth++
                }
                children(node, 1)
            }
        }
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun reveal(automation: UiAutomation, forward: Boolean = true, find: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        repeat(20) {
            find()?.let { return it }
            val scrollables = mutableListOf<AccessibilityNodeInfo>()
            fun collect(node: AccessibilityNodeInfo) {
                for (index in 0 until node.childCount) node.getChild(index)?.let(::collect)
                if (node.isVisibleToUser && node.isScrollable) scrollables.add(node)
            }
            automation.root()?.let(::collect)
            if (scrollables.isEmpty()) {
                SystemClock.sleep(50)
                return@repeat
            }
            if (!scrollables.any { it.performAction(action) }) return find()
            automation.waitForIdle(250, 4_000)
        }
        return find()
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
