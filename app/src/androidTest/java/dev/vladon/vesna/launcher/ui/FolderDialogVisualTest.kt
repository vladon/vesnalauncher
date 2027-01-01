package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.text.Layout
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.LifecycleOwner
import androidx.core.graphics.ColorUtils
import androidx.core.os.HandlerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.FolderMode
import dev.vladon.vesna.launcher.settings.FolderPreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.StyleColorRole
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.accentToneDifference
import dev.vladon.vesna.launcher.settings.installPalette
import dev.vladon.vesna.launcher.settings.paletteScheme
import dev.vladon.vesna.launcher.settings.resolvePalette
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class FolderDialogVisualTest {
    @Test
    fun unnamedHintStaysSubtleAndReadableForFolderStyles() {
        val cases = listOf(0xFFFEFBFF.toInt() to 0xFF1C1B1F.toInt(), 0xFFF2DCDD.toInt() to 0xFF281944.toInt(), 0xFF17101A.toInt() to 0xFFF0ECF3.toInt())
        for ((surface, requested) in cases) for (minimum in listOf(45, 70)) for (toneMinimum in listOf(20, 50)) {
            val style = SurfaceStyle(minimumTextContrast = minimum, minimumTextToneDifference = toneMinimum)
            val text = style.readableText(requested, surface)
            val hint = folderHintColor(style, text, surface)
            assertTrue(ColorUtils.calculateContrast(hint, surface) >= minimum / 10.0)
            assertTrue(ColorUtils.calculateContrast(hint, surface) <= ColorUtils.calculateContrast(text, surface))
            if (accentToneDifference(text, surface) >= toneMinimum) {
                assertTrue(accentToneDifference(hint, surface) >= toneMinimum)
            }
        }
        val (surface, text) = cases.first()
        val hint = folderHintColor(SurfaceStyle(), text, surface)
        assertTrue(ColorUtils.calculateLuminance(hint) > ColorUtils.calculateLuminance(ColorUtils.blendARGB(text, surface, 0.35f)))
        assertTrue(hint != Color.BLACK)
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation

    @Test
    fun folderActionsUseMenuSurfaceAndPreservePopupOverrides() {
        val target = instrumentation.targetContext
        val preferenceFile = "folder-actions-test-${UUID.randomUUID()}"
        val seed = 0xFF7166B7.toInt()
        val palette = resolvePalette(LauncherPalette.CUSTOM, seed, null, null)
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var anchor: View
                lateinit var isolated: Context
                var anchorAdded = false
                var popup: PopupWindow? = null
                try {
                    check(pollActivity(scenario) { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        isolated = object : ContextWrapper(activity) {
                            override fun getSharedPreferences(name: String?, mode: Int) =
                                super.getSharedPreferences(preferenceFile, Context.MODE_PRIVATE)
                        }
                        isolated.installPalette(palette)
                        anchor = View(isolated)
                        val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(
                            anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                        )
                        anchorAdded = true
                        true
                    })
                    assertTrue("Menu anchor did not lay out", until {
                        pollActivity(scenario) { anchor.isShown && anchor.isLaidOut }
                    })
                    data class Case(
                        val palette: LauncherPalette,
                        val mode: ThemeMode,
                        val surface: Int? = null,
                        val iconPalette: Boolean = false,
                    )
                    val cases = listOf(
                        Case(LauncherPalette.CUSTOM, ThemeMode.LIGHT),
                        Case(LauncherPalette.CUSTOM, ThemeMode.DARK),
                        Case(LauncherPalette.CUSTOM, ThemeMode.LIGHT, iconPalette = true),
                        Case(LauncherPalette.CUSTOM, ThemeMode.DARK, surface = Color.rgb(214, 235, 221)),
                        Case(LauncherPalette.VESNA, ThemeMode.LIGHT),
                    )
                    val appearance = AppearancePreferences(isolated)
                    val styles = SurfaceStylePreferences(isolated)
                    for (case in cases) {
                        check(pollActivity(scenario) {
                            popup?.dismiss()
                            appearance.palette = case.palette
                            appearance.themeMode = case.mode
                            styles.set(StyleSurface.POPUP, StyleColorRole.SURFACE, case.surface)
                            if (case.iconPalette) styles.setPopupIconPaletteIndex(0)
                            popup = showFolderActionsMenu(anchor, {}, {}, onDismiss = {})
                            true
                        })
                        var renderedSurface: Int? = null
                        var renderedText: Int? = null
                        assertTrue("Folder menu did not render for $case", until {
                            pollActivity(scenario) {
                                val window = popup ?: return@pollActivity false
                                val content = window.contentView
                                if (!window.isShowing || !content.isAttachedToWindow || !content.isLaidOut) return@pollActivity false
                                val root = content.rootView
                                val rootLocation = IntArray(2)
                                val contentLocation = IntArray(2)
                                root.getLocationOnScreen(rootLocation)
                                content.getLocationOnScreen(contentLocation)
                                val sampleX = contentLocation[0] - rootLocation[0] + content.width / 2
                                val sampleY = contentLocation[1] - rootLocation[1] +
                                    (4 * isolated.resources.displayMetrics.density + .5f).toInt()
                                val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                                try {
                                    val canvas = Canvas(bitmap)
                                    canvas.translate(-sampleX.toFloat(), -sampleY.toFloat())
                                    root.draw(canvas)
                                    renderedSurface = bitmap.getPixel(0, 0)
                                } finally { bitmap.recycle() }
                                val column = (content as ViewGroup).getChildAt(0) as ViewGroup
                                renderedText = (column.getChildAt(0) as TextView).currentTextColor
                                true
                            }
                        })
                        val expected = case.surface ?: isolated.paletteScheme().surfaceContainer.toArgb()
                        assertEquals("Incorrect menu surface for $case", expected, renderedSurface)
                        assertTrue("Folder menu text must remain readable for $case",
                            ColorUtils.calculateContrast(requireNotNull(renderedText), requireNotNull(renderedSurface)) >= 4.5)
                    }
                } finally {
                    check(pollActivity(scenario) {
                        popup?.dismiss()
                        if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                        true
                    })
                }
            }
        } finally {
            target.deleteSharedPreferences(preferenceFile)
        }
    }

    @Test
    fun windowFolderTracksWorkspaceCellButDockFolderTracksArtwork() {
        val preferences = FolderPreferences(instrumentation.targetContext)
        val savedMode = preferences.mode
        if (savedMode != FolderMode.WINDOW) preferences.mode = FolderMode.WINDOW
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var anchor: FrameLayout
                lateinit var artwork: View
                var dialog: FolderDialog? = null
                var anchorAdded = false
                try {
                    check(pollActivity(scenario) { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        val density = activity.resources.displayMetrics.density
                        fun dp(value: Int) = (value * density + .5f).toInt()
                        anchor = FrameLayout(activity)
                        artwork = View(activity).apply { id = R.id.app_icon }
                        anchor.addView(artwork, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(
                            anchor, FrameLayout.LayoutParams(dp(160), dp(180), Gravity.CENTER),
                        )
                        anchorAdded = true
                        true
                    })
                    for (dock in listOf(false, true)) {
                        check(pollActivity(scenario) { activity ->
                            dialog = fixture(activity, anchor, isDock = dock, onDismiss = {})
                            true
                        })
                        fun isCentered(): Boolean = pollActivity(scenario) {
                            val window = dialog?.memberWindow ?: return@pollActivity false
                            val decor = window.decorView
                            val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                            if (!decor.isLaidOut || grid?.adapter?.itemCount != 2 || !anchor.isLaidOut) {
                                return@pollActivity false
                            }
                            val target = if (dock) artwork else anchor
                            val targetLocation = IntArray(2)
                            val panelLocation = IntArray(2)
                            val frame = Rect()
                            target.getLocationOnScreen(targetLocation)
                            decor.getLocationOnScreen(panelLocation)
                            anchor.getWindowVisibleDisplayFrame(frame)
                            val margin = (8 * anchor.resources.displayMetrics.density + .5f).toInt()
                            val expectedX = (targetLocation[0] + target.width / 2 - decor.width / 2)
                                .coerceIn(frame.left + margin, (frame.right - margin - decor.width).coerceAtLeast(frame.left + margin))
                            val expectedY = (targetLocation[1] + target.height / 2 - decor.height / 2)
                                .coerceIn(frame.top + margin, (frame.bottom - margin - decor.height).coerceAtLeast(frame.top + margin))
                            kotlin.math.abs(panelLocation[0] - expectedX) <= 1 &&
                                kotlin.math.abs(panelLocation[1] - expectedY) <= 1
                        }
                        assertTrue("${if (dock) "Dock" else "Workspace"} folder used the wrong anchor", until { isCentered() })
                        var originalY = 0
                        check(pollActivity(scenario) {
                            val position = IntArray(2)
                            anchor.getLocationOnScreen(position)
                            originalY = position[1]
                            val params = anchor.layoutParams as FrameLayout.LayoutParams
                            params.topMargin += (24 * anchor.resources.displayMetrics.density + .5f).toInt()
                            anchor.layoutParams = params
                            anchor.layoutDirection = View.LAYOUT_DIRECTION_RTL
                            true
                        })
                        assertTrue("Folder did not follow its moved RTL anchor", until {
                            pollActivity(scenario) {
                                val position = IntArray(2)
                                anchor.getLocationOnScreen(position)
                                position[1] != originalY
                            } && isCentered()
                        })
                        check(pollActivity(scenario) { dialog?.dismiss(); dialog = null; true })
                    }
                } finally {
                    check(pollActivity(scenario) {
                        try {
                            dialog?.dismiss()
                        } finally {
                            if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                        }
                        true
                    })
                }
            }
        } finally {
            if (savedMode != FolderMode.WINDOW) preferences.mode = savedMode
        }
    }

    @Test
    fun folderActionsMenuUsesOptionsCenterInLtrAndRtlAndClampsToScreen() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var anchor: ImageButton
            var popup: PopupWindow? = null
            var anchorAdded = false
            try {
                check(pollActivity(scenario) { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    val density = activity.resources.displayMetrics.density
                    val size = (48 * density + .5f).toInt()
                    anchor = ImageButton(activity).apply {
                        setPaddingRelative((10 * density + .5f).toInt(), 0, 0, 0)
                    }
                    activity.findViewById<FrameLayout>(R.id.home_content).addView(
                        anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                    )
                    anchorAdded = true
                    true
                })
                data class Case(val direction: Int, val gravity: Int, val offscreen: Boolean)
                val cases = listOf(
                    Case(View.LAYOUT_DIRECTION_LTR, Gravity.CENTER, false),
                    Case(View.LAYOUT_DIRECTION_RTL, Gravity.CENTER, false),
                    Case(View.LAYOUT_DIRECTION_LTR, Gravity.RIGHT or Gravity.BOTTOM, true),
                    Case(View.LAYOUT_DIRECTION_RTL, Gravity.LEFT or Gravity.TOP, true),
                )
                for (case in cases) {
                    check(pollActivity(scenario) {
                        popup?.dismiss()
                        popup = null
                        val density = anchor.resources.displayMetrics.density
                        val params = anchor.layoutParams as FrameLayout.LayoutParams
                        params.gravity = case.gravity
                        val outside = if (case.offscreen) -(40 * density + .5f).toInt() else 0
                        params.setMargins(
                            if (case.gravity and Gravity.LEFT == Gravity.LEFT) outside else 0,
                            if (case.gravity and Gravity.TOP == Gravity.TOP) outside else 0,
                            if (case.gravity and Gravity.RIGHT == Gravity.RIGHT) outside else 0,
                            if (case.gravity and Gravity.BOTTOM == Gravity.BOTTOM) outside else 0,
                        )
                        anchor.layoutDirection = case.direction
                        anchor.layoutParams = params
                        true
                    })
                    assertTrue("Options anchor did not lay out", until {
                        pollActivity(scenario) { anchor.isLaidOut && !anchor.isLayoutRequested }
                    })
                    check(pollActivity(scenario) {
                        popup = showFolderActionsMenu(anchor, {}, {}, onDismiss = {})
                        true
                    })
                    assertTrue("Menu did not appear in the expected position for $case", until {
                        pollActivity(scenario) {
                            val window = popup ?: return@pollActivity false
                            val content = window.contentView
                            if (!content.isAttachedToWindow || !content.isLaidOut) return@pollActivity false
                            val density = anchor.resources.displayMetrics.density
                            fun dp(value: Float) = (value * density + .5f).toInt()
                            val location = IntArray(2)
                            val actual = IntArray(2)
                            val frame = Rect()
                            anchor.getLocationOnScreen(location)
                            content.getLocationOnScreen(actual)
                            anchor.getWindowVisibleDisplayFrame(frame)
                            val centerX = location[0] + anchor.paddingLeft + (anchor.width - anchor.paddingLeft - anchor.paddingRight) / 2
                            val centerY = location[1] + anchor.height / 2
                            val margin = dp(8f)
                            val desiredX = if (case.direction == View.LAYOUT_DIRECTION_RTL) {
                                centerX + dp(15.5f) - window.width
                            } else centerX - dp(15.5f)
                            val expectedX = desiredX.coerceIn(frame.left + margin, (frame.right - margin - window.width).coerceAtLeast(frame.left + margin))
                            val desiredY = centerY - dp(7.5f)
                            val expectedY = desiredY.coerceIn(frame.top + margin, (frame.bottom - margin - window.height).coerceAtLeast(frame.top + margin))
                            if (case.offscreen) {
                                if (case.direction == View.LAYOUT_DIRECTION_RTL) {
                                    assertTrue("RTL case must exercise the left edge", desiredX < frame.left + margin)
                                    assertTrue("Top case must exercise the top edge", desiredY < frame.top + margin)
                                } else {
                                    assertTrue("LTR case must exercise the right edge", desiredX > frame.right - margin - window.width)
                                    assertTrue("Bottom case must exercise the bottom edge", desiredY > frame.bottom - margin - window.height)
                                }
                            }
                            kotlin.math.abs(actual[0] - expectedX) <= 1 && kotlin.math.abs(actual[1] - expectedY) <= 1
                        }
                    })
                }
            } finally {
                check(pollActivity(scenario) {
                    try {
                        popup?.dismiss()
                    } finally {
                        if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                    }
                    true
                })
            }
        }
    }

    @Test
    fun folderLabelScaleKeepsWorkProfileDescriptionAndVisibleText() {
        val context = instrumentation.targetContext
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(
            "folder_mode", "folder_show_labels", "folder_label_percent",
            "folder_match_desktop_size", "folder_icon_percent",
        )
        val saved = keys.associateWith { stored.all[it] }
        val preferences = FolderPreferences(context)
        try {
            preferences.mode = FolderMode.WINDOW
            preferences.showLabels = true
            preferences.labelPercent = 100
            preferences.matchDesktopSize = false
            preferences.iconPercent = 100
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var anchor: View
                var anchorAdded = false
                var dialog: FolderDialog? = null
                var normalSize = 0f
                try {
                    check(pollActivity(scenario) { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        anchor = View(activity)
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(
                            anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                        )
                        anchorAdded = true
                        dialog = fixture(activity, anchor, firstLabel = "Nova Settings", onDismiss = {})
                        true
                    })
                    var diagnostic = "Folder member was not polled"
                    val memberReady = until {
                        pollActivity(scenario) {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            val member = grid?.findViewHolderForAdapterPosition(0)?.itemView
                            val label = member?.findViewById<TextView>(R.id.app_label)
                            val layout = label?.layout
                            val ellipsis = if (layout != null && layout.lineCount > 0) layout.getEllipsisCount(0) else null
                            diagnostic = "grid present=${grid != null} shown=${grid?.isShown}, " +
                                "member present=${member != null} shown=${member?.isShown}, " +
                                "label present=${label != null} shown=${label?.isShown}, " +
                                "label width=${label?.width}, tile width=${member?.width}, " +
                                "ellipsis=$ellipsis, icon percent=${preferences.iconPercent}, " +
                                "content description=${member?.contentDescription}, " +
                                "text size px=${label?.textSize}, textScaleX=${label?.textScaleX}, " +
                                "letterSpacing=${label?.letterSpacing}, typeface=${label?.typeface}, " +
                                "shaped width=${label?.let { Layout.getDesiredWidth(it.text, it.paint) }}, " +
                                "paint width=${label?.let { it.paint.measureText(it.text, 0, it.text.length) }}, " +
                                "density=${grid?.resources?.displayMetrics?.density}, " +
                                "font scale=${grid?.resources?.configuration?.fontScale}"
                            if (label == null || !label.isShown || layout == null || layout.lineCount == 0) return@pollActivity false
                            normalSize = label.textSize
                            label.layout.getEllipsisCount(0) == 0 &&
                                member?.contentDescription?.toString() == "Nova Settings (work)"
                        }
                    }
                    assertTrue("Folder member did not appear: $diagnostic", memberReady)
                    preferences.labelPercent = 140
                    check(pollActivity(scenario) { dialog?.refreshAppearance(); true })
                    assertTrue("Scaled label was clipped or lost its work-profile description", until {
                        pollActivity(scenario) {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            val member = grid?.findViewHolderForAdapterPosition(0)?.itemView ?: return@pollActivity false
                            val label = member.findViewById<TextView>(R.id.app_label)
                            val layout = label.layout ?: return@pollActivity false
                            label.isShown && label.textSize >= normalSize * 1.39f &&
                                label.height >= layout.getLineBottom(0) + label.compoundPaddingTop + label.compoundPaddingBottom &&
                                member.contentDescription.toString() == "Nova Settings (work)"
                        }
                    })
                } finally {
                    check(pollActivity(scenario) {
                        try {
                            dialog?.dismiss()
                        } finally {
                            if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                        }
                        true
                    })
                }
            }
        } finally {
            val edit = stored.edit()
            saved.forEach { (key, value) ->
                when (value) {
                    is String -> edit.putString(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    null -> edit.remove(key)
                }
            }
            edit.commit()
        }
    }

    @Test
    fun firstOpenAfterRotationKeepsHomeVisibleAndRepositionsWithItsAnchor() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            var originalConfiguration = Configuration.ORIENTATION_UNDEFINED
            lateinit var marker: View
            lateinit var anchor: View
            lateinit var dialog: FolderDialog
            var dialogCreated = false
            var viewsAdded = false
            val dismissed = AtomicInteger()
            var failure: Throwable? = null
            try {
                assertTrue("Could not prepare Home landmark", pollActivity(scenario) { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    previousOrientation = activity.requestedOrientation
                    originalConfiguration = activity.resources.configuration.orientation
                    val home = activity.findViewById<FrameLayout>(R.id.home_content)
                    val density = activity.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density + 0.5f).toInt()
                    marker = View(activity).apply { setBackgroundColor(Color.rgb(31, 137, 93)) }
                    home.addView(marker, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.LEFT).apply {
                        leftMargin = dp(16)
                        topMargin = dp(90)
                    })
                    anchor = View(activity)
                    home.addView(anchor, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.LEFT).apply {
                        leftMargin = dp(120)
                        topMargin = dp(240)
                    })
                    viewsAdded = true
                    true
                })
                val other = if (originalConfiguration == Configuration.ORIENTATION_LANDSCAPE) {
                    Configuration.ORIENTATION_PORTRAIT
                } else Configuration.ORIENTATION_LANDSCAPE
                rotate(scenario, other)
                rotate(scenario, originalConfiguration)
                assertTrue("The Home landmark never laid out", until {
                    pollActivity(scenario) { marker.isShown && marker.width > 0 }
                })
                val markerColor = Color.rgb(31, 137, 93)
                var rawMarker: Int? = null
                val rawMarkerDrawn = until {
                    pollActivity(scenario) {
                        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                        try {
                            marker.draw(Canvas(bitmap))
                            rawMarker = bitmap.getPixel(0, 0)
                            rawMarker == markerColor
                        } finally { bitmap.recycle() }
                    }
                }
                assertTrue(
                    "Home landmark raw color: expected=${colorDescription(markerColor)}, actual=${colorDescription(rawMarker)}",
                    rawMarkerDrawn,
                )
                var baseline: MarkerFrame? = null
                fun markerIsStable(requireDistinctNeighbor: Boolean = false): Boolean {
                    var consecutive = 0
                    return until {
                        baseline = markerFrame(scenario, marker)
                        val frame = baseline
                        consecutive = if (frame != null && frame.marker == markerColor &&
                            (!requireDistinctNeighbor || frame.marker != frame.neighbor)
                        ) consecutive + 1 else 0
                        consecutive >= 2
                    }
                }
                val landmarkDrawn = markerIsStable(requireDistinctNeighbor = true)
                assertTrue(
                    "Home landmark was not visible: marker=${colorDescription(baseline?.marker)}, " +
                        "neighbor=${colorDescription(baseline?.neighbor)}",
                    landmarkDrawn,
                )
                assertTrue("Could not create folder", pollActivity(scenario) { activity ->
                    dialog = fixture(activity, anchor, onDismiss = { dismissed.incrementAndGet() })
                    dialogCreated = true
                    true
                })
                assertTrue("Folder window did not open", until { pollActivity(scenario) { dialog.memberWindow != null } })
                assertTrue("Could not inspect folder window", pollActivity(scenario) {
                    val window = requireNotNull(dialog.memberWindow)
                    assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
                    assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                    assertEquals(.32f, window.attributes.dimAmount, 0f)
                    val source = window.decorView.background
                    if (source != null) {
                        val background = requireNotNull(source.constantState?.newDrawable()?.mutate())
                        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
                        background.setBounds(0, 0, 4, 4)
                        background.draw(Canvas(bitmap))
                        assertEquals("The dialog window background must be transparent", 0, Color.alpha(bitmap.getPixel(2, 2)))
                        bitmap.recycle()
                    }
                    assertNotNull(window.decorView.findViewById<View>(R.id.folder_list))
                    true
                })
                assertTrue("Folder grid did not display both members", until {
                    pollActivity(scenario) {
                        val grid = requireNotNull(dialog.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                        grid.adapter?.itemCount == 2
                    }
                })
                fun markerIsDimmed(): Boolean {
                    var consecutive = 0
                    return until {
                        val frame = markerFrame(scenario, marker)
                        val color = frame?.marker
                        consecutive = if (color != null && Color.alpha(color) > 0 &&
                            Color.red(color) < Color.red(markerColor) &&
                            Color.green(color) < Color.green(markerColor) &&
                            Color.blue(color) < Color.blue(markerColor) && color != frame?.neighbor
                        ) consecutive + 1 else 0
                        consecutive >= 2
                    }
                }
                assertTrue("Opening the folder must leave Home visible and dimmed", markerIsDimmed())
                var oldX = 0
                var oldY = 0
                assertTrue("Could not move the folder anchor", pollActivity(scenario) { activity ->
                    val attrs = requireNotNull(dialog.memberWindow).attributes
                    oldX = attrs.x
                    oldY = attrs.y
                    val params = anchor.layoutParams as FrameLayout.LayoutParams
                    val shift = (64 * activity.resources.displayMetrics.density + 0.5f).toInt()
                    params.leftMargin += shift
                    params.topMargin += shift
                    anchor.layoutParams = params
                    true
                })
                assertTrue("The open panel did not follow its moved anchor", until {
                    pollActivity(scenario) {
                        val attrs = requireNotNull(dialog.memberWindow).attributes
                        attrs.x != oldX || attrs.y != oldY
                    }
                })
                lateinit var openWindow: android.view.Window
                assertTrue("Could not capture the folder window", pollActivity(scenario) { openWindow = requireNotNull(dialog.memberWindow); true })
                rotate(scenario, other)
                rotate(scenario, originalConfiguration)
                assertTrue("Could not inspect the folder after rotation", pollActivity(scenario) {
                    val window = requireNotNull(dialog.memberWindow)
                    assertSame(openWindow, window)
                    assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
                    assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                    assertEquals(.32f, window.attributes.dimAmount, 0f)
                    val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                    assertEquals(2, grid.adapter?.itemCount)
                    true
                })
                assertTrue("Rotation must leave Home visible and dimmed", markerIsDimmed())
                var tapX = 0
                var tapY = 0
                assertTrue("Could not locate Home landmark", pollActivity(scenario) {
                    val location = IntArray(2)
                    marker.getLocationOnScreen(location)
                    tapX = location[0] + marker.width / 2
                    tapY = location[1] + marker.height / 2
                    true
                })
                tap(tapX, tapY)
                assertTrue("A tap outside must close the folder", until { dismissed.get() == 1 })
                assertTrue("Home must return to its original color after dismissal", markerIsStable())
            } catch (error: Throwable) {
                failure = error
                throw error
            } finally {
                try {
                    assertTrue("Could not clean up the folder and Home landmark", pollActivity(scenario) { activity ->
                        if (dialogCreated) dialog.dismiss()
                        if (viewsAdded) {
                            (marker.parent as? ViewGroup)?.removeView(marker)
                            (anchor.parent as? ViewGroup)?.removeView(anchor)
                        }
                        activity.requestedOrientation = previousOrientation
                        true
                    })
                } catch (cleanup: Throwable) {
                    failure?.addSuppressed(cleanup) ?: throw cleanup
                }
            }
        }
    }

    @Test
    fun memberMenuOrdersEditAfterAppInfoAndHidesItWhenLocked() {
        val context = instrumentation.targetContext
        val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(android.os.Process.myUserHandle())
        org.junit.Assume.assumeTrue(serial == 0L)
        val info = automation.serviceInfo
        val oldFlags = info.flags
        info.flags = oldFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var dialog: FolderDialog
                lateinit var anchor: View
                val edited = AtomicReference<FolderPin?>(null)
                val memberPopup = AtomicReference<VesnaPopupMenu?>(null)
                val popupOnShow = AtomicReference("member popup callback not invoked")
                var savedTouchMode: Boolean? = null
                try {
                    scenario.onActivity { activity ->
                        savedTouchMode = activity.window.decorView.isInTouchMode
                    }
                    instrumentation.setInTouchMode(true)
                    scenario.onActivity { activity ->
                        anchor = View(activity)
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(anchor, FrameLayout.LayoutParams(64, 64, Gravity.CENTER))
                        dialog = fixture(activity, anchor, onEdit = { edited.set(it) }, onMemberPopup = {
                            memberPopup.set(it)
                            val popup = it.popupForTesting
                            popupOnShow.set("showing=${popup.isShowing} width=${popup.width} height=${popup.height} contentAttached=${popup.contentView?.isAttachedToWindow}")
                        }, onDismiss = {})
                    }
                    var folderWindowId = -1
                    fun node(label: String): AccessibilityNodeInfo? {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        return automation.windows.asSequence().filter { it.isFocused && it.id != folderWindowId }
                            .mapNotNull { it.root }.filter { it.packageName?.toString() == context.packageName }
                            .mapNotNull { root -> root.findVisible { it.text?.toString() == label || it.contentDescription?.toString() == label } }.firstOrNull()
                    }
                    fun openMemberMenu() {
                        assertTrue(until { pollActivity(scenario) {
                            val decor = dialog.memberWindow?.decorView
                            val grid = decor?.findViewById<FolderGridView>(R.id.folder_list)
                            val item = grid?.findViewHolderForItemId(1L)?.itemView
                            decor?.isAttachedToWindow == true && decor.isLaidOut && decor.hasWindowFocus() &&
                                grid?.isLaidOut == true && !grid.isLayoutRequested && item?.isAttachedToWindow == true && item.isShown
                        } })
                        scenario.onActivity {
                            val info = requireNotNull(dialog.memberWindow?.decorView?.createAccessibilityNodeInfo()); try { folderWindowId = info.windowId } finally { info.recycle() }
                            assertTrue("Invalid folder window ID: $folderWindowId", folderWindowId >= 0)
                            val grid = requireNotNull(dialog.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list))
                            assertTrue(requireNotNull(grid.findViewHolderForItemId(1L)).itemView.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                        }
                        val visible = until { node(context.getString(R.string.menu_app_info)) != null }
                        if (!visible) {
                            assertTrue("App info menu not found: ${memberPopupDiagnostics(scenario, dialog, memberPopup.get(), folderWindowId, 1L, popupOnShow.get())}", visible)
                        }
                    }
                    openMemberMenu()
                    scenario.onActivity {
                        val grid = requireNotNull(dialog.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                        val tile = requireNotNull(grid.findViewHolderForItemId(1L)).itemView
                        val frame = Rect()
                        tile.getWindowVisibleDisplayFrame(frame)
                        val content = memberPopup.get()!!.popupForTesting.contentView
                        val location = IntArray(2)
                        content.getLocationOnScreen(location)
                        val popupBounds = Rect(location[0], location[1], location[0] + content.width, location[1] + content.height)
                        assertTrue("Member popup $popupBounds must be contained in visible display frame $frame", frame.contains(popupBounds))
                    }
                    val remove = requireNotNull(node(context.getString(R.string.menu_remove)))
                    val infoNode = requireNotNull(node(context.getString(R.string.menu_app_info)))
                    val edit = requireNotNull(node(context.getString(R.string.icon_swipe_edit)))
                    fun top(node: AccessibilityNodeInfo) = Rect().also { node.getBoundsInScreen(it) }.top
                    assertTrue(top(remove) < top(infoNode) && top(infoNode) < top(edit))
                    val button = generateSequence(edit) { it.parent }.first { it.isClickable && it.isEnabled }
                    assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue(until { edited.get()?.id == 1L })
                    scenario.onActivity { dialog.layoutLocked = true }
                    openMemberMenu()
                    assertNull(node(context.getString(R.string.icon_swipe_edit)))
                    assertNull(node(context.getString(R.string.menu_remove)))
                } finally {
                    try {
                        scenario.onActivity { dialog.dismiss(); (anchor.parent as? ViewGroup)?.removeView(anchor) }
                    } finally {
                        savedTouchMode?.let { instrumentation.setInTouchMode(it) }
                    }
                }
            }
        } finally { info.flags = oldFlags; automation.serviceInfo = info }
    }

    @Test
    fun shortcutMembersExposeNameOnlyEdit() {
        val context = instrumentation.targetContext
        val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(android.os.Process.myUserHandle())
        org.junit.Assume.assumeTrue(serial == 0L)
        val info = automation.serviceInfo
        val oldFlags = info.flags
        info.flags = oldFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        try {
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var dialog: FolderDialog
                lateinit var anchor: View
                val edited = AtomicReference<FolderPin?>(null)
                val memberPopup = AtomicReference<VesnaPopupMenu?>(null)
                val popupOnShow = AtomicReference("member popup callback not invoked")
                var savedTouchMode: Boolean? = null
                val members = listOf(
                    FolderPin(1, LauncherApp(AppKey("fixture.one", "Main", shortcutId = "published"), "Published")),
                    FolderPin(2, LauncherApp(AppKey("fixture.two", "Main", legacyId = "legacy"), "Legacy")),
                )
                try {
                    scenario.onActivity { activity ->
                        savedTouchMode = activity.window.decorView.isInTouchMode
                    }
                    instrumentation.setInTouchMode(true)
                    scenario.onActivity { activity ->
                        anchor = View(activity)
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(anchor, FrameLayout.LayoutParams(64, 64, Gravity.CENTER))
                        dialog = fixture(activity, anchor, members = members, onEdit = { edited.set(it) }, onMemberPopup = {
                            memberPopup.set(it)
                            val popup = it.popupForTesting
                            popupOnShow.set("showing=${popup.isShowing} width=${popup.width} height=${popup.height} contentAttached=${popup.contentView?.isAttachedToWindow}")
                        }, onDismiss = {})
                    }
                    for (member in members) {
                        assertTrue(until { pollActivity(scenario) {
                            val decor = dialog.memberWindow?.decorView
                            val grid = decor?.findViewById<FolderGridView>(R.id.folder_list)
                            val item = grid?.findViewHolderForItemId(member.id)?.itemView
                            decor?.isAttachedToWindow == true && decor.isLaidOut && decor.hasWindowFocus() &&
                                grid?.isLaidOut == true && !grid.isLayoutRequested && item?.isAttachedToWindow == true && item.isShown
                        } })
                        var folderWindowId = -1
                        scenario.onActivity {
                            val info = requireNotNull(dialog.memberWindow?.decorView?.createAccessibilityNodeInfo()); try { folderWindowId = info.windowId } finally { info.recycle() }
                            assertTrue("Invalid folder window ID: $folderWindowId", folderWindowId >= 0)
                            val grid = requireNotNull(dialog.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list))
                            assertTrue(requireNotNull(grid.findViewHolderForItemId(member.id)).itemView.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                        }
                        fun node(label: String): AccessibilityNodeInfo? {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            return automation.windows.asSequence().filter { it.isFocused && it.id != folderWindowId }
                                .mapNotNull { it.root }.filter { it.packageName?.toString() == context.packageName }
                                .mapNotNull { root -> root.findVisible { it.text?.toString() == label || it.contentDescription?.toString() == label } }.firstOrNull()
                        }
                        val label = context.getString(R.string.menu_edit_name)
                        val visible = until { node(label) != null }
                        if (!visible) {
                            assertTrue("Menu item $label not found: ${memberPopupDiagnostics(scenario, dialog, memberPopup.get(), folderWindowId, member.id, popupOnShow.get())}", visible)
                        }
                        assertNull(node(context.getString(R.string.icon_swipe_edit)))
                        val button = generateSequence(node(label)) { it.parent }.first { it.isClickable && it.isEnabled }
                        assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        assertTrue(until { edited.get()?.id == member.id })
                    }
                } finally {
                    try {
                        scenario.onActivity { dialog.dismiss(); (anchor.parent as? ViewGroup)?.removeView(anchor) }
                    } finally {
                        savedTouchMode?.let { instrumentation.setInTouchMode(it) }
                    }
                }
            }
        } finally { info.flags = oldFlags; automation.serviceInfo = info }
    }

    @Test
    fun unnamedFolderMenuUsesRealCallbacksAndRespectsPopupStyle() {
        val context = instrumentation.targetContext
        val styles = SurfaceStylePreferences(context)
        val saved = styles.get(StyleSurface.POPUP)
        val serviceInfo = automation.serviceInfo
        val savedFlags = serviceInfo.flags
        var savedTouchMode: Boolean? = null
        val customSurface = Color.rgb(214, 235, 221)
        val selected = AtomicInteger()
        val sorted = AtomicInteger()
        val renamed = AtomicInteger()
        val dismissed = AtomicInteger()
        styles.set(StyleSurface.POPUP, StyleColorRole.SURFACE, customSurface)
        styles.set(StyleSurface.POPUP, StyleColorRole.TEXT, Color.BLACK)
        try {
            serviceInfo.flags = savedFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var dialog: FolderDialog
                lateinit var anchor: View
                var anchorAdded = false
                var dialogCreated = false
                lateinit var editName: String
                lateinit var selectApps: String
                lateinit var sort: String
                lateinit var rename: String
                lateinit var ungroup: String
                try {
                    scenario.onActivity { activity ->
                        savedTouchMode = activity.window.decorView.isInTouchMode
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        editName = activity.getString(R.string.folder_edit_name_hint)
                        selectApps = activity.getString(R.string.folder_action_select_apps)
                        sort = activity.getString(R.string.folder_action_sort)
                        rename = activity.getString(R.string.folder_rename)
                        ungroup = activity.getString(R.string.folder_ungroup)
                        val home = activity.findViewById<FrameLayout>(R.id.home_content)
                        val density = activity.resources.displayMetrics.density
                        anchor = View(activity)
                        home.addView(anchor, FrameLayout.LayoutParams((48 * density).toInt(), (48 * density).toInt(), Gravity.CENTER))
                        anchorAdded = true
                        dialog = fixture(activity, anchor,
                            onSelect = { selected.incrementAndGet() },
                            onSort = { sorted.incrementAndGet() },
                            onRename = { renamed.incrementAndGet() },
                            onDismiss = { dismissed.incrementAndGet() },
                        )
                        dialogCreated = true
                    }
                    var dialogWindowId = -1
                    assertTrue("Folder window did not open", until {
                        scenario.onActivity {
                            val decor = dialog.memberWindow?.decorView
                            if (decor != null && decor.isAttachedToWindow && decor.isLaidOut) {
                                val node = decor.createAccessibilityNodeInfo()
                                try { dialogWindowId = node.windowId } finally { node.recycle() }
                            }
                        }
                        dialogWindowId >= 0
                    })
                    var popupWindowId = -1
                    fun windowRoot(id: Int): AccessibilityNodeInfo? {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        return automation.windows.firstOrNull { it.id == id }?.root
                    }
                    fun namedAction(root: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? = root?.findVisible {
                        it.isEnabled && it.isClickable && (it.text?.toString() == label || it.contentDescription?.toString() == label)
                    }
                    fun dialogAction(label: String): AccessibilityNodeInfo? = namedAction(windowRoot(dialogWindowId), label)
                    fun action(label: String): AccessibilityNodeInfo? = namedAction(windowRoot(popupWindowId), label)
                    assertTrue("Folder window has no accessibility root", until { windowRoot(dialogWindowId) != null })
                    scenario.onActivity { dialog.layoutLocked = true }
                    fun nameNode(): AccessibilityNodeInfo? = windowRoot(dialogWindowId)?.findVisible {
                        it.text?.toString() == editName
                    }
                    assertTrue("Locked folder must show a non-clickable, non-editable Edit Name node", until {
                        nameNode()?.let { !it.isClickable && !it.isEditable } == true
                    })
                    scenario.onActivity { dialog.layoutLocked = false }
                    assertTrue("Unnamed folder must expose an enabled, clickable, non-editable name node", until {
                        nameNode()?.let { it.isEnabled && it.isClickable && !it.isEditable } == true
                    })
                    val editNameField = requireNotNull(nameNode())
                    val editNameBounds = Rect().apply { editNameField.getBoundsInScreen(this) }
                    val optionsAction = requireNotNull(dialogAction(context.getString(R.string.folder_options)))
                    val optionsBounds = Rect().apply { optionsAction.getBoundsInScreen(this) }
                    val minimumTouchSize = (48 * context.resources.displayMetrics.density + .5f).toInt()
                    assertTrue(optionsAction.isClickable)
                    assertTrue(optionsBounds.width() >= minimumTouchSize)
                    assertTrue(optionsBounds.height() >= minimumTouchSize)
                    assertTrue(editNameBounds.width() >= minimumTouchSize)
                    assertTrue(editNameBounds.height() >= minimumTouchSize)
                    fun sendBack() {
                        ParcelFileDescriptor.AutoCloseInputStream(
                            automation.executeShellCommand("input keyevent ${KeyEvent.KEYCODE_BACK}"),
                        ).use { it.readBytes() }
                    }
                    fun openMenu() {
                        instrumentation.setInTouchMode(true)
                        assertTrue("Folder must enter touch mode before opening the menu", until {
                            pollActivity(scenario) { dialog.memberWindow?.decorView?.isInTouchMode == true }
                        })
                        popupWindowId = -1
                        scenario.onActivity { activity ->
                            val button = requireNotNull(dialog.memberWindow).decorView.findDescription(activity.getString(R.string.folder_options))
                            assertTrue("Folder options button did not accept a click", requireNotNull(button).performClick())
                        }
                        assertTrue("Folder menu actions were not exposed", until {
                            scenario.onActivity {
                                val content = dialog.actionsPopup?.contentView
                                if (content != null && content.isAttachedToWindow && content.isLaidOut) {
                                    val node = content.createAccessibilityNodeInfo()
                                    try { popupWindowId = node.windowId } finally { node.recycle() }
                                }
                            }
                            popupWindowId >= 0 && popupWindowId != dialogWindowId &&
                                action(selectApps) != null && action(sort) != null &&
                                pollActivity(scenario) { dialog.actionsPopup?.contentView?.isInTouchMode == true }
                        })
                    }
                    openMenu()
                    assertTrue("Rename must appear in the overflow menu", action(rename) != null)
                    assertTrue("Ungroup must not appear in the overflow menu", action(ungroup) == null)
                    assertTrue("Popup must have input focus before Back", until {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        val popupFocused = automation.windows.any { it.id == popupWindowId && it.isFocused }
                        popupFocused && pollActivity(scenario) {
                            dialog.actionsPopup?.contentView?.let { content ->
                                content.isAttachedToWindow && content.hasWindowFocus()
                            } == true
                        }
                    })
                    sendBack()
                    assertTrue("Back must close only the menu", until { action(selectApps) == null })
                    assertEquals(0, dismissed.get())
                    assertTrue("Clickable name node must remain accessible after closing the menu", until {
                        nameNode()?.let { it.isEnabled && it.isClickable && !it.isEditable } == true
                    })
                    openMenu()
                    assertTrue("Rename must remain available after reopening the menu", action(rename) != null)
                    assertTrue(requireNotNull(action(rename)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertTrue("Rename callback must fire", until { renamed.get() == 1 })
                    assertTrue("Renaming must dismiss only the menu", until { action(rename) == null })
                    assertEquals(0, dismissed.get())
                    openMenu()
                    val bounds = Rect().apply { requireNotNull(action(selectApps)).getBoundsInScreen(this) }
                    val density = context.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density + .5f).toInt()
                    val sampleX = bounds.centerX()
                    val sampleY = bounds.top - dp(4)
                    val referenceX = sampleX + dp(20)
                    val referenceY = sampleY
                    var popupDecor: ViewGroup? = null
                    var reference: View? = null
                    var rawSurface: Int? = null
                    try {
                        scenario.onActivity { activity ->
                            val root = requireNotNull(dialog.actionsPopup?.contentView?.rootView) as ViewGroup
                            popupDecor = root
                            val location = IntArray(2)
                            root.getLocationOnScreen(location)
                            val localX = sampleX - location[0]
                            val localY = sampleY - location[1]
                            val referenceLocalX = referenceX - location[0]
                            val referenceLocalY = referenceY - location[1]
                            val size = dp(4).coerceAtLeast(1)
                            assertTrue("Popup sample is outside its decor", localX in 0 until root.width && localY in 0 until root.height)
                            assertTrue("Popup reference is outside its decor",
                                referenceLocalX - size / 2 >= 0 && referenceLocalX + (size + 1) / 2 <= root.width &&
                                    referenceLocalY - size / 2 >= 0 && referenceLocalY + (size + 1) / 2 <= root.height)
                            val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = Canvas(bitmap)
                                canvas.translate(-localX.toFloat(), -localY.toFloat())
                                root.draw(canvas)
                                rawSurface = bitmap.getPixel(0, 0)
                            } finally { bitmap.recycle() }
                            reference = View(activity).apply {
                                setBackgroundColor(customSurface)
                                measure(
                                    View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
                                )
                                val left = referenceLocalX - size / 2
                                val top = referenceLocalY - size / 2
                                layout(left, top, left + size, top + size)
                            }
                            root.overlay.add(requireNotNull(reference))
                        }
                        assertEquals("Popup background must draw the selected surface color", customSurface, rawSurface)
                        var screenSurface: Int? = null
                        var screenReference: Int? = null
                        val matched = until {
                            val screenshot = automation.takeScreenshot()
                            if (screenshot == null) {
                                screenSurface = null
                                screenReference = null
                            } else {
                                try {
                                    screenSurface = screenshot.pixelOrNull(sampleX, sampleY)
                                    screenReference = screenshot.pixelOrNull(referenceX, referenceY)
                                } finally { screenshot.recycle() }
                            }
                            screenSurface != null && screenSurface == screenReference
                        }
                        assertTrue(
                            "Popup surface mismatch: expected=${colorDescription(customSurface)}, " +
                                "raw=${colorDescription(rawSurface)}, screen=${colorDescription(screenSurface)}, " +
                                "reference=${colorDescription(screenReference)} at ($sampleX,$sampleY)/($referenceX,$referenceY)",
                            matched,
                        )
                    } finally {
                        scenario.onActivity { popupDecor?.let { root -> reference?.let(root.overlay::remove) } }
                    }
                    assertTrue(requireNotNull(action(selectApps)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(1, selected.get())
                    assertTrue("Selecting apps must dismiss only the menu", until { action(selectApps) == null })
                    openMenu()
                    assertTrue(requireNotNull(action(sort)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertEquals(1, sorted.get())
                    assertEquals(0, dismissed.get())
                    assertTrue("Sorting must close the popup and return focus to the folder", until {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        val windows = automation.windows
                        windows.none { it.id == popupWindowId } &&
                            windows.any { it.id == dialogWindowId && it.isFocused } &&
                            pollActivity(scenario) {
                                dialog.memberWindow?.decorView?.let { decor ->
                                    decor.isAttachedToWindow && decor.hasWindowFocus()
                                } == true
                            }
                    })
                    sendBack()
                    val closed = until { dismissed.get() == 1 }
                    if (!closed) {
                        val dismissedAtDeadline = dismissed.get()
                        var state = "main thread did not respond"
                        pollActivity(scenario) {
                            val window = dialog.memberWindow
                            val decor = window?.decorView
                            val owner = decor?.findViewTreeOnBackPressedDispatcherOwner()
                            val lifecycle = (owner as? LifecycleOwner)?.lifecycle?.currentState
                            state = "attached=${decor?.isAttachedToWindow}, windowFocus=${decor?.hasWindowFocus()}, " +
                                "popupShowing=${dialog.actionsPopup?.isShowing}, owner=${owner?.javaClass?.name}, " +
                                "lifecycle=$lifecycle, callbacksEnabled=${owner?.onBackPressedDispatcher?.hasEnabledCallbacks()}"
                            true
                        }
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        val windows = automation.windows.joinToString { window ->
                            "id=${window.id}:focused=${window.isFocused}:active=${window.isActive}:type=${window.type}"
                        }
                        assertTrue(
                            "Back must close the open folder: dismissedAtDeadline=$dismissedAtDeadline, " +
                                "dismissedNow=${dismissed.get()}, $state, windows=[$windows]",
                            closed,
                        )
                    }
                } finally {
                    scenario.onActivity {
                        if (dialogCreated) dialog.dismiss()
                        if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                    }
                }
            }
        } finally {
            try {
                serviceInfo.flags = savedFlags
                automation.serviceInfo = serviceInfo
            } finally {
                try {
                    styles.set(StyleSurface.POPUP, StyleColorRole.SURFACE, saved.surface)
                    saved.popupIconPaletteIndex?.let(styles::setPopupIconPaletteIndex)
                    styles.set(StyleSurface.POPUP, StyleColorRole.TEXT, saved.text)
                } finally {
                    savedTouchMode?.let { instrumentation.setInTouchMode(it) }
                }
            }
        }
    }

    @Test
    fun inputLockInterruptsTheWholeTapEvenIfReleasedBeforeUp() {
        val launches = AtomicInteger()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var anchor: View
            var anchorAdded = false
            var dialog: FolderDialog? = null
            var locked = false
            try {
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                    anchor = View(activity)
                    activity.findViewById<FrameLayout>(R.id.home_content).addView(
                        anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                    )
                    anchorAdded = true
                    dialog = fixture(activity, anchor, onLaunch = { launches.incrementAndGet() }, onDismiss = {})
                }
                assertTrue("First folder tile did not lay out", until {
                    pollActivity(scenario) {
                        val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                        val tile = grid?.findViewHolderForItemId(1L)?.itemView
                        grid?.isLaidOut == true && tile?.isLaidOut == true && tile.isShown
                    }
                })
                scenario.onActivity {
                    val grid = requireNotNull(dialog?.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val tile = requireNotNull(grid.findViewHolderForItemId(1L)).itemView
                    grid.isMemberInputLocked = { locked }
                    val x = tile.x + tile.width / 2f
                    val y = tile.y + tile.height / 2f
                    fun dispatch(downTime: Long, action: Int) {
                        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
                        try { grid.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    val downTime = SystemClock.uptimeMillis()
                    dispatch(downTime, MotionEvent.ACTION_DOWN)
                    locked = true
                    dispatch(downTime, MotionEvent.ACTION_MOVE)
                    locked = false
                    dispatch(downTime, MotionEvent.ACTION_UP)
                    assertEquals(0, launches.get())
                    val freshDownTime = SystemClock.uptimeMillis()
                    dispatch(freshDownTime, MotionEvent.ACTION_DOWN)
                    dispatch(freshDownTime, MotionEvent.ACTION_UP)
                    assertEquals(1, launches.get())
                }
            } finally {
                scenario.onActivity {
                    try {
                        dialog?.dismiss()
                    } finally {
                        if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                    }
                }
            }
        }
    }

    @Test
    fun removedMemberCannotLaunchOrSwipeWhileItsOldTileIsStillBound() {
        val first = FolderPin(1L, LauncherApp(AppKey("fixture.one", "fixture.one.Main"), "First"), swipeTarget = AppKey("fixture.target", "fixture.target.Main"))
        val second = FolderPin(2L, LauncherApp(AppKey("fixture.two", "fixture.two.Main"), "Second"))
        val launches = AtomicInteger()
        val swipes = AtomicInteger()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var anchor: View
            var anchorAdded = false
            var dialog: FolderDialog? = null
            try {
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                    anchor = View(activity)
                    activity.findViewById<FrameLayout>(R.id.home_content).addView(
                        anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                    )
                    anchorAdded = true
                    dialog = fixture(activity, anchor, members = listOf(first, second),
                        onLaunch = { launches.incrementAndGet() },
                        onMemberSwipe = { _, _ -> swipes.incrementAndGet() }, onDismiss = {})
                }
                assertTrue("Both folder tiles did not lay out", until {
                    pollActivity(scenario) {
                        val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                        val firstTile = grid?.findViewHolderForItemId(first.id)?.itemView
                        val secondTile = grid?.findViewHolderForItemId(second.id)?.itemView
                        grid?.isLaidOut == true && firstTile?.isLaidOut == true && secondTile?.isLaidOut == true
                    }
                })
                scenario.onActivity {
                    val currentDialog = requireNotNull(dialog)
                    val grid = requireNotNull(currentDialog.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val tile = requireNotNull(grid.findViewHolderForItemId(first.id)).itemView
                    tile.performClick()
                    tile.performAccessibilityAction(R.id.folder_accessibility_swipe_up, null)
                    assertEquals(1, launches.get())
                    assertEquals(1, swipes.get())
                    currentDialog.update(LauncherUiState(
                        folders = mapOf(812345L to Folder(812345L, "", 0)),
                        folderContents = mapOf(812345L to listOf(second)),
                    ))
                    tile.performClick()
                    tile.performAccessibilityAction(R.id.folder_accessibility_swipe_up, null)
                    assertEquals(1, launches.get())
                    assertEquals(1, swipes.get())
                }
            } finally {
                scenario.onActivity {
                    try {
                        dialog?.dismiss()
                    } finally {
                        if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                    }
                }
            }
        }
    }

    @Test
    fun pendingReorderBlocksKeyboardAndAccessibilityMemberActions() {
        val first = FolderPin(1L, LauncherApp(AppKey("fixture.one", "fixture.one.Main"), "First"), swipeTarget = AppKey("fixture.target", "fixture.target.Main"))
        val second = FolderPin(2L, LauncherApp(AppKey("fixture.two", "fixture.two.Main"), "Second"))
        val started = AtomicInteger()
        val reordered = AtomicInteger()
        val launches = AtomicInteger()
        val swipes = AtomicInteger()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var anchor: View
            var anchorAdded = false
            var dialog: FolderDialog? = null
            var pointerDown = false
            var x = 0
            var y = 0
            var downTime = 0L
            fun inject(action: Int) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
            }
            try {
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                    anchor = View(activity)
                    activity.findViewById<FrameLayout>(R.id.home_content).addView(
                        anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                    )
                    anchorAdded = true
                    dialog = fixture(activity, anchor, members = listOf(first, second),
                        onDragStarted = { started.incrementAndGet(); true },
                        onMemberReordered = { reordered.incrementAndGet(); true },
                        onLaunch = { launches.incrementAndGet() },
                        onMemberSwipe = { _, _ -> swipes.incrementAndGet() },
                        onDismiss = {},
                    )
                }
                var secondX = 0
                var secondY = 0
                assertTrue("Both folder tiles did not lay out", until {
                    pollActivity(scenario) {
                        val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                        val firstTile = grid?.findViewHolderForItemId(first.id)?.itemView
                        val secondTile = grid?.findViewHolderForItemId(second.id)?.itemView
                        if (grid?.isLaidOut == true && firstTile?.isLaidOut == true && secondTile?.isLaidOut == true &&
                            firstTile.isShown && secondTile.isShown) {
                            val location = IntArray(2)
                            firstTile.getLocationOnScreen(location)
                            x = location[0] + firstTile.width / 2
                            y = location[1] + firstTile.height / 2
                            secondTile.getLocationOnScreen(location)
                            secondX = location[0] + secondTile.width / 2
                            secondY = location[1] + secondTile.height / 2
                            true
                        } else false
                    }
                })
                downTime = SystemClock.uptimeMillis()
                pointerDown = true
                inject(MotionEvent.ACTION_DOWN)
                assertTrue("Long press did not start member drag", until { started.get() > 0 })
                x = secondX
                y = secondY
                inject(MotionEvent.ACTION_MOVE)
                inject(MotionEvent.ACTION_UP)
                pointerDown = false
                assertTrue("Member reorder was not accepted", until { reordered.get() > 0 })
                scenario.onActivity {
                    val currentDialog = requireNotNull(dialog)
                    val grid = requireNotNull(currentDialog.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val tile = requireNotNull(grid.findViewHolderForItemId(first.id)).itemView
                    tile.performClick()
                    tile.performAccessibilityAction(R.id.folder_accessibility_swipe_up, null)
                    assertEquals(0, launches.get())
                    assertEquals(0, swipes.get())
                    currentDialog.finishMemberReorder()
                    tile.performClick()
                    tile.performAccessibilityAction(R.id.folder_accessibility_swipe_up, null)
                    assertEquals(1, launches.get())
                    assertEquals(1, swipes.get())
                }
            } finally {
                try {
                    if (pointerDown) inject(MotionEvent.ACTION_CANCEL)
                } finally {
                    scenario.onActivity {
                        try {
                            dialog?.dismiss()
                        } finally {
                            if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun draggingAMemberOutAndRejectingTheDropRestoresTheSamePanel() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val started = AtomicInteger()
            val moved = AtomicInteger()
            val finished = AtomicInteger()
            lateinit var dialog: FolderDialog
            var dialogCreated = false
            lateinit var anchor: View
            var anchorAdded = false
            var pointerDown = false
            var x = 0
            var y = 0
            var downTime = 0L
            fun inject(action: Int) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
            }
            try {
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    val home = activity.findViewById<FrameLayout>(R.id.home_content)
                    val size = (48 * activity.resources.displayMetrics.density + 0.5f).toInt()
                    anchor = View(activity)
                    home.addView(anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                    anchorAdded = true
                    dialog = fixture(activity, anchor,
                        onDragStarted = { started.incrementAndGet(); true },
                        onDragMoved = { moved.incrementAndGet() },
                        onDragFinished = { cancelled -> if (!cancelled) finished.incrementAndGet(); false },
                        onDismiss = {},
                    )
                    dialogCreated = true
                }
                assertTrue("Folder grid did not bind both members", until {
                    var ready = false
                    scenario.onActivity {
                        val grid = dialog.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                        ready = grid != null && grid.adapter?.itemCount == 2 && grid.childCount >= 2
                    }
                    ready
                })
                lateinit var window: Window
                var outsideX = 0
                scenario.onActivity { activity ->
                    window = requireNotNull(dialog.memberWindow)
                    val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val child = requireNotNull(grid.getChildAt(0))
                    val location = IntArray(2)
                    child.getLocationOnScreen(location)
                    x = location[0] + child.width / 2
                    y = location[1] + child.height / 2
                    window.decorView.getLocationOnScreen(location)
                    outsideX = location[0] - (24 * activity.resources.displayMetrics.density + 0.5f).toInt()
                }
                downTime = SystemClock.uptimeMillis()
                pointerDown = true
                inject(MotionEvent.ACTION_DOWN)
                assertTrue("Long press did not start member drag", until { started.get() > 0 })
                x = outsideX
                inject(MotionEvent.ACTION_MOVE)
                assertTrue("Drag did not hide the folder panel", until {
                    var hidden = false
                    scenario.onActivity {
                        hidden = window.decorView.alpha == 0f &&
                            window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND == 0
                    }
                    moved.get() > 0 && hidden
                })
                inject(MotionEvent.ACTION_UP)
                pointerDown = false
                assertTrue("Rejected drop did not restore the folder panel", until {
                    var visible = false
                    scenario.onActivity {
                        visible = window.decorView.alpha == 1f &&
                            window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0 &&
                            window.attributes.dimAmount == .32f
                    }
                    finished.get() > 0 && visible
                })
                scenario.onActivity {
                    assertSame(window, dialog.memberWindow)
                    val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                    assertEquals(2, grid.adapter?.itemCount)
                    assertTrue(grid.childCount >= 2)
                }
            } finally {
                try {
                    if (pointerDown) inject(MotionEvent.ACTION_UP)
                } finally {
                    scenario.onActivity {
                        if (dialogCreated) dialog.dismiss()
                        if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                    }
                }
            }
        }
    }

    @Test
    fun defaultAndSavedDirectionDriveFolderPaging() {
        val context = instrumentation.targetContext
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("folder_horizontal_paging", "folder_grid_rows", "folder_grid_columns")
        val saved = keys.associateWith { stored.all[it] }
        try {
            stored.edit().remove(keys[0]).putInt(keys[1], 1).putInt(keys[2], 1).commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var anchor: View
                var anchorAdded = false
                var dialog: FolderDialog? = null
                fun visibleMembers(grid: FolderGridView): List<Long> {
                    val viewport = Rect()
                    if (!grid.getGlobalVisibleRect(viewport)) return emptyList()
                    return (0 until grid.childCount).map(grid::getChildAt)
                        .filter { child ->
                            val bounds = Rect()
                            grid.getChildAdapterPosition(child) != RecyclerView.NO_POSITION &&
                                child.isShown && child.alpha > 0f && child.getGlobalVisibleRect(bounds) &&
                                Rect.intersects(viewport, bounds)
                        }
                        .sortedBy(grid::getChildAdapterPosition)
                        .map { grid.getChildViewHolder(it).itemId }
                }
                fun geometry(grid: FolderGridView, manager: FolderPageLayoutManager) =
                    listOf(grid.width, grid.height, manager.viewportColumns, manager.preferredRowHeight, manager.pageItems)
                fun describe(grid: FolderGridView?): String {
                    if (grid == null) return "grid=null"
                    val manager = grid.layoutManager as? FolderPageLayoutManager
                    val focused = grid.focusedChild?.let(grid::getChildAdapterPosition)
                    return "size=${grid.width}x${grid.height}, columns=${manager?.viewportColumns}, " +
                        "rowHeight=${manager?.preferredRowHeight}, pageItems=${manager?.pageItems}, " +
                        "pageStart=${manager?.currentPageStart()}, snap=${manager?.pageSnapTarget()}, " +
                        "horizontal=${manager?.horizontalPaging}, focused=$focused, visible=${visibleMembers(grid)}, " +
                        "count=${grid.adapter?.itemCount}, state=${grid.scrollState}, animatorRunning=${grid.itemAnimator?.isRunning}, " +
                        "layoutRequested=${grid.isLayoutRequested}, pending=${grid.hasPendingAdapterUpdates()}"
                }
                var diagnostics = "grid not observed"
                var originalGeometry = emptyList<Int>()
                var visibleBeforeChange = emptyList<Long>()
                var firstPageMembers = emptyList<Long>()
                try {
                    check(pollActivity(scenario) { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        anchor = View(activity)
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(
                            anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                        )
                        anchorAdded = true
                        val members = (1..30).map { index ->
                            FolderPin(index.toLong(), LauncherApp(
                                AppKey("fixture.$index", "fixture.$index.Main"),
                                "App $index", ColorDrawable(Color.RED),
                            ))
                        }
                        dialog = fixture(activity, anchor, members = members, onDismiss = {})
                        true
                    })
                    val ready = until {
                        pollActivity(scenario) {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            diagnostics = describe(grid)
                            val manager = grid?.layoutManager as? FolderPageLayoutManager
                            grid != null && grid.isLaidOut && !grid.isLayoutRequested &&
                                !grid.hasPendingAdapterUpdates() && grid.adapter?.itemCount == 30 &&
                                grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                manager != null && manager.pageItems in 1 until 30 &&
                                manager.currentPageStart() == 0 && manager.pageSnapTarget() == null &&
                                visibleMembers(grid) == (1..manager.pageItems).map(Int::toLong)
                        }
                    }
                    assertTrue("Default 30-member paging grid did not settle: $diagnostics", ready)
                    assertFalse(stored.contains("folder_horizontal_paging"))
                    check(pollActivity(scenario) {
                        val grid = requireNotNull(dialog?.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                        val manager = grid.layoutManager as FolderPageLayoutManager
                        grid.scrollToPosition(manager.pageItems)
                        true
                    })
                    val nextPageReady = until {
                        pollActivity(scenario) {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            diagnostics = describe(grid)
                            val manager = grid?.layoutManager as? FolderPageLayoutManager
                            if (grid != null && grid.isLaidOut && !grid.isLayoutRequested &&
                                !grid.hasPendingAdapterUpdates() && grid.adapter?.itemCount == 30 &&
                                grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                manager != null && manager.pageSnapTarget() == null && manager.currentPageStart() > 0 &&
                                manager.canScrollHorizontally() && !manager.canScrollVertically()) {
                                visibleBeforeChange = visibleMembers(grid)
                                originalGeometry = geometry(grid, manager)
                                visibleBeforeChange == (manager.currentPageStart() until
                                    minOf(manager.currentPageStart() + manager.pageItems, 30)).map { (it + 1).toLong() }
                            } else false
                        }
                    }
                    assertTrue("Folder did not settle on the next page: $diagnostics", nextPageReady)
                    FolderPreferences(context).horizontalPaging = false
                    check(pollActivity(scenario) { dialog?.refreshAppearance(); true })
                    val verticalReady = until {
                        pollActivity(scenario) {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            diagnostics = describe(grid)
                            val manager = grid?.layoutManager as? FolderPageLayoutManager
                            grid != null && grid.isLaidOut && !grid.isLayoutRequested &&
                                !grid.hasPendingAdapterUpdates() && grid.adapter?.itemCount == 30 &&
                                grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                manager != null && manager.pageSnapTarget() == null && manager.canScrollVertically() &&
                                !manager.canScrollHorizontally() && geometry(grid, manager) == originalGeometry &&
                                visibleMembers(grid) == visibleBeforeChange
                        }
                    }
                    assertTrue("Saved vertical direction did not settle: expected geometry=$originalGeometry, " +
                        "IDs=$visibleBeforeChange; $diagnostics", verticalReady)
                    check(pollActivity(scenario) {
                        val grid = requireNotNull(dialog?.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                        grid.scrollBy(0, -grid.height)
                        true
                    })
                    val firstPageReady = until {
                        pollActivity(scenario) {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            diagnostics = describe(grid)
                            val manager = grid?.layoutManager as? FolderPageLayoutManager
                            if (grid != null && grid.isLaidOut && !grid.isLayoutRequested &&
                                !grid.hasPendingAdapterUpdates() &&
                                grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                manager != null && manager.pageSnapTarget() == null &&
                                manager.currentPageStart() == 0 && geometry(grid, manager) == originalGeometry) {
                                firstPageMembers = visibleMembers(grid)
                                firstPageMembers == (1..manager.pageItems).map(Int::toLong)
                            } else false
                        }
                    }
                    assertTrue("Folder did not settle on the first member: $diagnostics", firstPageReady)
                    FolderPreferences(context).horizontalPaging = true
                    check(pollActivity(scenario) { dialog?.refreshAppearance(); true })
                    val horizontalReady = until {
                        pollActivity(scenario) {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            diagnostics = describe(grid)
                            val manager = grid?.layoutManager as? FolderPageLayoutManager
                            grid != null && grid.isLaidOut && !grid.isLayoutRequested &&
                                !grid.hasPendingAdapterUpdates() && grid.adapter?.itemCount == 30 &&
                                grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                manager != null && manager.pageSnapTarget() == null && manager.canScrollHorizontally() &&
                                !manager.canScrollVertically() && geometry(grid, manager) == originalGeometry &&
                                visibleMembers(grid) == firstPageMembers
                        }
                    }
                    assertTrue("Saved horizontal direction did not settle: expected geometry=$originalGeometry, " +
                        "IDs=$firstPageMembers; $diagnostics", horizontalReady)
                } finally {
                    check(pollActivity(scenario) {
                        try {
                            dialog?.dismiss()
                        } finally {
                            if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                        }
                        true
                    })
                }
            }
        } finally {
            val edit = stored.edit()
            saved.forEach { (key, value) ->
                when (value) {
                    null -> edit.remove(key)
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is String -> edit.putString(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
            edit.commit()
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun openWindowFolderKeepsLinkedArtworkSizeAcrossNightConfigurationChanges() {
        val context = instrumentation.targetContext
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val saved = stored.all.filterKeys { it.startsWith("folder_") || it == "workspace_icon_scale_percent" }
        val preferences = FolderPreferences(context)
        val desktop = WorkspacePreferences(context)
        try {
            preferences.mode = FolderMode.WINDOW
            preferences.matchDesktopSize = true
            desktop.iconScalePercent = 125
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var anchor: View
                var anchorAdded = false
                var dialog: FolderDialog? = null
                var original: Configuration? = null
                try {
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        original = Configuration(activity.resources.configuration)
                        val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        anchor = View(activity)
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(
                            anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER),
                        )
                        anchorAdded = true
                        dialog = fixture(activity, anchor, onDismiss = {})
                    }
                    var measured = 0
                    var requested = 0
                    var expected = 0
                    assertTrue("Folder artwork did not reach the linked 125% size", until {
                        pollActivity(scenario) { activity ->
                            expected = (activity.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * 125 / 100f + .5f).toInt()
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            val image = grid?.getChildAt(0)?.findViewById<ImageView>(R.id.app_icon)
                            if (grid?.adapter?.itemCount == 2 && grid.childCount >= 2 && image != null) {
                                measured = image.width
                                requested = image.layoutParams.width
                                measured == expected && requested == expected
                            } else false
                        }
                    })
                    val originalMode = requireNotNull(original).uiMode
                    val oppositeNight = if (originalMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) {
                        Configuration.UI_MODE_NIGHT_NO
                    } else Configuration.UI_MODE_NIGHT_YES
                    val oppositeMode = (originalMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or oppositeNight
                    for (mode in listOf(oppositeMode, originalMode)) {
                        scenario.onActivity { activity ->
                            val configuration = Configuration(activity.resources.configuration).apply { uiMode = mode }
                            activity.resources.updateConfiguration(configuration, activity.resources.displayMetrics)
                            activity.findViewById<View>(R.id.home_content).dispatchConfigurationChanged(configuration)
                        }
                        instrumentation.waitForIdleSync()
                        assertTrue("Linked artwork size changed after uiMode=$mode", until {
                            pollActivity(scenario) {
                                val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                val image = grid?.getChildAt(0)?.findViewById<ImageView>(R.id.app_icon)
                                grid?.adapter?.itemCount == 2 && image != null &&
                                    image.width == measured && image.layoutParams.width == requested
                            }
                        })
                    }
                } finally {
                    scenario.onActivity { activity ->
                        try {
                            original?.let { configuration ->
                                activity.resources.updateConfiguration(configuration, activity.resources.displayMetrics)
                                activity.findViewById<View>(R.id.home_content).dispatchConfigurationChanged(configuration)
                            }
                        } finally {
                            try {
                                dialog?.dismiss()
                            } finally {
                                if (anchorAdded) (anchor.parent as? ViewGroup)?.removeView(anchor)
                            }
                        }
                    }
                }
            }
        } finally {
            val edit = stored.edit()
            stored.all.keys.filter { it.startsWith("folder_") || it == "workspace_icon_scale_percent" }.forEach(edit::remove)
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
            edit.commit()
        }
    }

    @Test
    fun immersiveNoCardHidesHomeAndRefreshRestoresWindowWithoutLosingMembers() {
        val context = instrumentation.targetContext
        val preferences = FolderPreferences(context)
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val saved = stored.all.filterKeys { it.startsWith("folder_") || it == "workspace_icon_scale_percent" }
        val desktop = WorkspacePreferences(context)
        val serviceInfo = automation.serviceInfo
        val savedFlags = serviceInfo.flags
        try {
            serviceInfo.flags = savedFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            preferences.mode = FolderMode.IMMERSIVE
            preferences.cardBackground = false
            preferences.alignBottom = false
            preferences.showLabels = false
            preferences.showName = true
            preferences.horizontalPaging = false
            preferences.rows = 3
            preferences.columns = 4
            preferences.matchDesktopSize = false
            preferences.iconPercent = 80
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var marker: View
                lateinit var anchor: View
                lateinit var dialog: FolderDialog
                var created = false
                var added = false
                try {
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        val home = activity.findViewById<FrameLayout>(R.id.home_content)
                        val density = activity.resources.displayMetrics.density
                        fun dp(value: Int) = (value * density + .5f).toInt()
                        marker = View(activity).apply { setBackgroundColor(Color.MAGENTA) }
                        anchor = View(activity)
                        home.addView(marker, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.LEFT).apply {
                            leftMargin = dp(16); topMargin = dp(90)
                        })
                        home.addView(anchor, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
                        added = true
                        dialog = fixture(activity, anchor, onDismiss = {})
                        dialog.layoutLocked = true
                        created = true
                    }
                    assertTrue(until {
                        var ready = false
                        scenario.onActivity {
                            val grid = dialog.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            ready = marker.visibility == View.INVISIBLE && grid != null && grid.childCount >= 2
                        }
                        ready
                    })
                    lateinit var window: Window
                    scenario.onActivity {
                        window = requireNotNull(dialog.memberWindow)
                        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS != 0)
                        assertEquals(Color.TRANSPARENT, window.statusBarColor)
                        assertEquals(Color.TRANSPARENT, window.navigationBarColor)
                        val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                        val gridNode = grid.createAccessibilityNodeInfo()
                        try {
                            assertEquals(4, gridNode.collectionInfo.columnCount)
                        } finally { gridNode.recycle() }
                        assertEquals(2, grid.adapter?.itemCount)
                        val child = grid.getChildAt(0) as AppIconView
                        assertEquals(View.INVISIBLE, child.findViewById<TextView>(R.id.app_label).visibility)
                        val node = child.createAccessibilityNodeInfo()
                        try {
                            assertTrue(node.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_LONG_CLICK })
                        } finally { node.recycle() }
                        assertFalse(window.decorView.findDescription(it.getString(R.string.folder_options))?.isShown == true)
                    }
                    var dialogWindowId = -1
                    lateinit var editName: String
                    scenario.onActivity {
                        editName = it.getString(R.string.folder_edit_name_hint)
                        val node = window.decorView.createAccessibilityNodeInfo()
                        try { dialogWindowId = node.windowId } finally { node.recycle() }
                    }
                    fun nameNode(): AccessibilityNodeInfo? {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        return automation.windows.firstOrNull { it.id == dialogWindowId }?.root?.findVisible {
                            it.text?.toString() == editName
                        }
                    }
                    assertTrue("Locked immersive folder must keep its name non-editable", until {
                        nameNode()?.isEditable == false
                    })
                    scenario.onActivity { dialog.layoutLocked = false }
                    assertTrue("Immersive name must be enabled, clickable and non-editable", until {
                        nameNode()?.let { it.isEnabled && it.isClickable && !it.isEditable } == true
                    })
                    scenario.onActivity { dialog.layoutLocked = true }
                    var expected = 0
                    var bodyX = 0
                    var bodyY = 0
                    var bodyWindowX = 0
                    var bodyWindowY = 0
                    var referenceWindowX = 0
                    var referenceWindowY = 0
                    var referenceX = 0
                    var referenceY = 0
                    var statusY = 0
                    lateinit var reference: View
                    scenario.onActivity { activity ->
                        expected = activity.paletteFolderSurface(SurfaceStylePreferences(activity).get(StyleSurface.FOLDER))
                        val decor = window.decorView as ViewGroup
                        val decorLocation = IntArray(2)
                        val markerLocation = IntArray(2)
                        decor.getLocationOnScreen(decorLocation)
                        marker.getLocationOnScreen(markerLocation)
                        bodyX = markerLocation[0] + marker.width / 2
                        bodyY = markerLocation[1] + marker.height / 2
                        bodyWindowX = bodyX - decorLocation[0]
                        bodyWindowY = bodyY - decorLocation[1]
                        assertTrue("Body sample is outside its decor", bodyWindowX in 0 until decor.width && bodyWindowY in 0 until decor.height)
                        val size = (12 * activity.resources.displayMetrics.density + .5f).toInt().coerceAtLeast(1)
                        val left = decor.width - size * 2
                        val top = decor.height / 4
                        reference = View(activity).apply {
                            setBackgroundColor(expected)
                            measure(
                                View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
                            )
                            layout(left, top, left + size, top + size)
                        }
                        decor.overlay.add(reference)
                        referenceWindowX = left + size / 2
                        referenceWindowY = top + size / 2
                        referenceX = decorLocation[0] + referenceWindowX
                        referenceY = decorLocation[1] + referenceWindowY
                        val statusHeight = ViewCompat.getRootWindowInsets(decor)
                            ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
                        assertTrue("The status bar must remain visible", statusHeight > 0)
                        statusY = statusHeight / 2
                    }
                    try {
                        val copyThread = HandlerThread("folder-pixel-copy").apply { start() }
                        try {
                            val copyHandler = Handler(copyThread.looper)
                            var copy = WindowPixels("not attempted", null, null)
                            var screenBody: Int? = null
                            var screenReference: Int? = null
                            val covered = until {
                                copy = windowPixels(
                                    window, bodyWindowX, bodyWindowY, referenceWindowX, referenceWindowY, copyHandler,
                                )
                                val screenshot = automation.takeScreenshot()
                                if (screenshot == null) {
                                    screenBody = null
                                    screenReference = null
                                } else {
                                    try {
                                        screenBody = screenshot.pixelOrNull(bodyX, bodyY)
                                        screenReference = screenshot.pixelOrNull(referenceX, referenceY)
                                    } finally { screenshot.recycle() }
                                }
                                copy.status == "SUCCESS" && copy.body == expected && copy.reference == expected &&
                                    screenBody != null && screenBody == screenReference
                            }
                            assertTrue(
                                "No-card mode must cover Home with the folder surface: expected=${colorDescription(expected)}, " +
                                    "pixelCopy=${copy.status}, rawBody=${colorDescription(copy.body)}, " +
                                    "rawReference=${colorDescription(copy.reference)}, screenBody=${colorDescription(screenBody)}, " +
                                    "screenReference=${colorDescription(screenReference)}, " +
                                    "windowBody=($bodyWindowX,$bodyWindowY), windowReference=($referenceWindowX,$referenceWindowY), " +
                                    "screenBody=($bodyX,$bodyY), screenReference=($referenceX,$referenceY)",
                                covered,
                            )
                        } finally {
                            copyThread.quitSafely()
                            copyThread.join(2_000)
                        }
                        assertTrue("No-card surface must extend behind the status bar", until {
                            val screenshot = automation.takeScreenshot() ?: return@until false
                            try {
                                screenshot.getPixel(screenshot.width / 3, statusY) == screenshot.getPixel(referenceX, referenceY)
                            } finally { screenshot.recycle() }
                        })
                    } finally {
                        scenario.onActivity { (window.decorView as ViewGroup).overlay.remove(reference) }
                    }
                    var smallIcon = 0
                    scenario.onActivity {
                        val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                        smallIcon = grid.getChildAt(0).findViewById<ImageView>(R.id.app_icon).layoutParams.width
                    }
                    preferences.iconPercent = 130
                    scenario.onActivity { dialog.refreshAppearance() }
                    assertTrue("Folder icon size must update an open folder", until {
                        var width = 0
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            width = grid.getChildAt(0)?.findViewById<ImageView>(R.id.app_icon)?.layoutParams?.width ?: 0
                        }
                        width > smallIcon
                    })
                    desktop.iconScalePercent = 90
                    preferences.matchDesktopSize = true
                    scenario.onActivity { dialog.refreshAppearance() }
                    assertTrue("Matching desktop size must replace the independent size", until {
                        var width = 0
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            width = grid.getChildAt(0)?.findViewById<ImageView>(R.id.app_icon)?.layoutParams?.width ?: 0
                        }
                        width > smallIcon && width < smallIcon * 130 / 80
                    })
                    preferences.columns = 2
                    desktop.iconScalePercent = 120
                    val expected120 = ((43.5f * context.resources.displayMetrics.density + .5f).toInt() * 120 / 100f + .5f).toInt()
                    scenario.onActivity { dialog.refreshAppearance() }
                    var width120 = 0
                    assertTrue("120% folder artwork must be laid out without clipping", until {
                        var ready = false
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            val image = grid.getChildAt(0)?.findViewById<ImageView>(R.id.app_icon)
                            if (image != null && image.width == expected120 && image.layoutParams.width == expected120) {
                                width120 = image.width
                                ready = true
                            }
                        }
                        ready
                    })
                    desktop.iconScalePercent = 125
                    val expected125 = ((43.5f * context.resources.displayMetrics.density + .5f).toInt() * 125 / 100f + .5f).toInt()
                    scenario.onActivity { dialog.refreshAppearance() }
                    assertTrue("125% must produce larger real folder artwork than 120%", until {
                        var ready = false
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            val tile = grid.getChildAt(0)
                            val image = tile?.findViewById<ImageView>(R.id.app_icon)
                            val label = tile?.findViewById<View>(R.id.app_label)
                            ready = image != null && label != null && image.width == expected125 && image.width > width120 &&
                                image.bottom <= label.top && label.bottom <= tile.height
                        }
                        ready
                    })
                    desktop.iconScalePercent = 214
                    val expected214 = ((43.5f * context.resources.displayMetrics.density + .5f).toInt() * 214 / 100f + .5f).toInt()
                    scenario.onActivity { dialog.refreshAppearance() }
                    assertTrue("214% requested artwork and label must fit inside the tile without overlapping", until {
                        var ready = false
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            val tile = grid.getChildAt(0)
                            val image = tile?.findViewById<ImageView>(R.id.app_icon)
                            val label = tile?.findViewById<View>(R.id.app_label)
                            ready = image != null && label != null && image.layoutParams.width == expected214 &&
                                image.width > 0 && image.height > 0 &&
                                image.left >= 0 && image.top >= 0 && image.right <= tile.width && image.bottom <= tile.height &&
                                label.left >= 0 && label.top >= 0 && label.right <= tile.width && label.bottom <= tile.height &&
                                image.bottom <= label.top
                        }
                        ready
                    })
                    assertEquals(130, preferences.iconPercent)
                    preferences.columns = 6
                    scenario.onActivity { dialog.refreshAppearance() }
                    val minimumTileWidth = (48 * context.resources.displayMetrics.density + .5f).toInt()
                    assertTrue("Visible folder tiles must be at least 48dp wide and not overlap", until {
                        var ready = false
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            val children = (0 until grid.childCount).map { grid.getChildAt(it) }
                                .filter { it.visibility == View.VISIBLE }
                            ready = children.size >= 2 && children.all { it.width >= minimumTileWidth } &&
                                children.indices.all { i ->
                                    (i + 1 until children.size).all { j ->
                                        val a = children[i]
                                        val b = children[j]
                                        a.right <= b.left || b.right <= a.left ||
                                            a.bottom <= b.top || b.bottom <= a.top
                                    }
                                }
                        }
                        ready
                    })
                    var originalY = 0
                    scenario.onActivity {
                        val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                        val location = IntArray(2)
                        grid.getLocationOnScreen(location)
                        originalY = location[1]
                    }
                    preferences.alignBottom = true
                    scenario.onActivity { dialog.refreshAppearance() }
                    assertTrue("Bottom alignment must move the grid down", until {
                        var y = 0
                        scenario.onActivity {
                            val location = IntArray(2)
                            window.decorView.findViewById<FolderGridView>(R.id.folder_list).getLocationOnScreen(location)
                            y = location[1]
                        }
                        y > originalY
                    })
                    preferences.horizontalPaging = true
                    scenario.onActivity { dialog.refreshAppearance() }
                    assertTrue("Horizontal paging must update the open grid", until {
                        var paging = false
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            paging = grid.layoutManager is FolderPageLayoutManager && grid.childCount >= 2
                        }
                        paging
                    })
                    preferences.horizontalPaging = false
                    preferences.mode = FolderMode.WINDOW
                    preferences.showLabels = true
                    scenario.onActivity { dialog.layoutLocked = false; dialog.refreshAppearance() }
                    assertTrue("Switching back to Window must reveal Home and labels", until {
                        var ready = false
                        scenario.onActivity {
                            val grid = dialog.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            ready = marker.visibility == View.VISIBLE && grid != null && grid.childCount >= 2 &&
                                (grid.getChildAt(0) as AppIconView).findViewById<TextView>(R.id.app_label).visibility == View.VISIBLE
                        }
                        ready
                    })
                    scenario.onActivity {
                        assertSame(window, dialog.memberWindow)
                        assertEquals(2, window.decorView.findViewById<FolderGridView>(R.id.folder_list).adapter?.itemCount)
                        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
                        assertEquals(.32f, window.attributes.dimAmount, 0f)
                        assertEquals(0, window.attributes.flags and
                            (WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER or
                                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR))
                    }
                    var width150 = 0
                    for (scale in listOf(150, 200)) {
                        desktop.iconScalePercent = scale
                        val requestedWidth = ((43.5f * context.resources.displayMetrics.density + .5f).toInt() *
                            scale / 100f + .5f).toInt()
                        scenario.onActivity { dialog.refreshAppearance() }
                        assertTrue("Window folder artwork at $scale% must fit and grow", until {
                            var ready = false
                            scenario.onActivity {
                                val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                                val tile = grid.getChildAt(0)
                                val image = tile?.findViewById<ImageView>(R.id.app_icon)
                                val label = tile?.findViewById<View>(R.id.app_label)
                                if (image != null && label != null && image.layoutParams.width == requestedWidth &&
                                    !grid.isLayoutRequested && !tile.isLayoutRequested && !image.isLayoutRequested &&
                                    image.width > 0 && image.height > 0 &&
                                    image.left >= 0 && image.top >= 0 && image.right <= tile.width && image.bottom <= tile.height &&
                                    label.left >= 0 && label.top >= 0 && label.right <= tile.width && label.bottom <= tile.height &&
                                    image.bottom <= label.top && (scale == 150 || image.width > width150)) {
                                    if (scale == 150) width150 = image.width
                                    ready = true
                                }
                            }
                            ready
                        })
                    }
                    preferences.mode = FolderMode.IMMERSIVE
                    scenario.onActivity { dialog.refreshAppearance() }
                    assertTrue("Switching back to Immersive must retain the window and members", until {
                        var ready = false
                        scenario.onActivity {
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            ready = dialog.memberWindow === window && marker.visibility == View.INVISIBLE &&
                                window.attributes.width == ViewGroup.LayoutParams.MATCH_PARENT &&
                                window.attributes.height == ViewGroup.LayoutParams.MATCH_PARENT &&
                                window.attributes.flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS != 0 &&
                                grid.adapter?.itemCount == 2
                        }
                        ready
                    })
                } finally {
                    scenario.onActivity {
                        if (created) dialog.dismiss()
                        if (added) {
                            (marker.parent as? ViewGroup)?.removeView(marker)
                            (anchor.parent as? ViewGroup)?.removeView(anchor)
                        }
                    }
                }
            }
        } finally {
            try {
                serviceInfo.flags = savedFlags
                automation.serviceInfo = serviceInfo
            } finally {
                val edit = stored.edit()
                stored.all.keys.filter { it.startsWith("folder_") || it == "workspace_icon_scale_percent" }.forEach(edit::remove)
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
                edit.commit()
            }
        }
    }

    @Test
    fun immersiveMemberDragRevealsHomeAndRejectedDropRestoresFolder() {
        val context = instrumentation.targetContext
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val saved = stored.all.filterKeys { it.startsWith("folder_") }
        val preferences = FolderPreferences(context)
        try {
            preferences.mode = FolderMode.IMMERSIVE
            preferences.cardBackground = true
            preferences.alignBottom = false
            preferences.horizontalPaging = false
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                lateinit var marker: View
                lateinit var anchor: View
                lateinit var dialog: FolderDialog
                lateinit var window: Window
                var added = false
                var created = false
                var pointerDown = false
                var x = 0
                var y = 0
                var downTime = 0L
                val started = AtomicInteger()
                val moved = AtomicInteger()
                val finished = AtomicInteger()
                fun inject(action: Int) {
                    val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
                }
                try {
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        val home = activity.findViewById<FrameLayout>(R.id.home_content)
                        val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        marker = View(activity)
                        anchor = View(activity)
                        home.addView(marker, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT))
                        home.addView(anchor, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                        added = true
                        dialog = fixture(activity, anchor,
                            onDragStarted = { started.incrementAndGet(); true },
                            onDragMoved = { moved.incrementAndGet() },
                            onDragFinished = { cancelled -> if (!cancelled) finished.incrementAndGet(); false },
                            onDismiss = {},
                        )
                        created = true
                    }
                    assertTrue(until {
                        var ready = false
                        scenario.onActivity {
                            val grid = dialog.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                            ready = marker.visibility == View.INVISIBLE && grid != null && grid.childCount >= 2
                        }
                        ready
                    })
                    var outsideX = 0
                    scenario.onActivity { activity ->
                        window = requireNotNull(dialog.memberWindow)
                        val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                        val location = IntArray(2)
                        grid.getLocationOnScreen(location)
                        outsideX = (location[0] - (12 * activity.resources.displayMetrics.density).toInt()).coerceAtLeast(1)
                        val child = requireNotNull(grid.getChildAt(0))
                        child.getLocationOnScreen(location)
                        x = location[0] + child.width / 2
                        y = location[1] + child.height / 2
                    }
                    downTime = SystemClock.uptimeMillis()
                    pointerDown = true
                    inject(MotionEvent.ACTION_DOWN)
                    assertTrue(until { started.get() > 0 })
                    x = outsideX
                    inject(MotionEvent.ACTION_MOVE)
                    assertTrue("Dragging out must reveal Home", until {
                        var revealed = false
                        scenario.onActivity { revealed = window.decorView.alpha == 0f && marker.visibility == View.VISIBLE }
                        moved.get() > 0 && revealed
                    })
                    inject(MotionEvent.ACTION_UP)
                    pointerDown = false
                    assertTrue("Rejected drop must restore the same immersive folder", until {
                        var restored = false
                        scenario.onActivity { restored = dialog.memberWindow === window && window.decorView.alpha == 1f && marker.visibility == View.INVISIBLE }
                        finished.get() > 0 && restored
                    })
                } finally {
                    try {
                        if (pointerDown) inject(MotionEvent.ACTION_UP)
                    } finally {
                        scenario.onActivity {
                            if (created) dialog.dismiss()
                            if (added) {
                                (marker.parent as? ViewGroup)?.removeView(marker)
                                (anchor.parent as? ViewGroup)?.removeView(anchor)
                            }
                        }
                    }
                }
            }
        } finally {
            val edit = stored.edit()
            stored.all.keys.filter { it.startsWith("folder_") }.forEach(edit::remove)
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
            edit.commit()
        }
    }

    private fun memberPopupDiagnostics(
        scenario: ActivityScenario<HomeActivity>,
        dialog: FolderDialog,
        menu: VesnaPopupMenu?,
        folderWindowId: Int,
        memberId: Long,
        popupOnShow: String,
    ): String {
        val native = StringBuilder()
        scenario.onActivity {
            val grid = dialog.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
            val anchor = grid?.findViewHolderForItemId(memberId)?.itemView
            if (anchor == null) {
                native.append("member anchor missing; ")
            } else {
                val location = IntArray(2)
                val frame = Rect()
                anchor.getLocationOnScreen(location)
                anchor.getWindowVisibleDisplayFrame(frame)
                native.append("member anchor attached=${anchor.isAttachedToWindow} shown=${anchor.isShown} ")
                    .append("location=${location.toList()} size=${anchor.width}x${anchor.height} frame=$frame; ")
            }
            val popup = menu?.popupForTesting
            if (popup == null) {
                native.append("popup missing (menu=${menu != null}); ")
            } else {
                val content = popup.contentView
                native.append("popup showing=${popup.isShowing} size=${popup.width}x${popup.height} ")
                    .append("contentAttached=${content?.isAttachedToWindow}; ")
                var count = 0
                fun visit(view: View, depth: Int) {
                    if (depth > 8 || count >= 80) return
                    count++
                    val location = IntArray(2)
                    view.getLocationOnScreen(location)
                    val bounds = Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
                    val visible = Rect()
                    val hasVisible = view.getGlobalVisibleRect(visible)
                    native.append("\n view depth=$depth class=${view.javaClass.name} ")
                        .append("text=${(view as? TextView)?.text?.toString()?.take(200)} ")
                        .append("attached=${view.isAttachedToWindow} shown=${view.isShown} bounds=$bounds ")
                        .append("visibleRect=${if (hasVisible) visible.toString() else "none"}")
                    if (view is ListView) native.append(" adapterCount=${view.adapter?.count} first=${view.firstVisiblePosition} last=${view.lastVisiblePosition} children=${view.childCount}")
                    if (view is ViewGroup) for (index in 0 until view.childCount) {
                        if (count >= 80) break
                        visit(view.getChildAt(index), depth + 1)
                    }
                }
                if (content == null) native.append("content missing") else visit(content, 0)
            }
        }
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val accessibility = StringBuilder()
        val windows = automation.windows.sortedByDescending { it.isFocused }
        if (windows.isEmpty()) accessibility.append("windows missing")
        var count = 0
        for (window in windows) {
            val root = window.root
            accessibility.append("\n window id=${window.id} type=${window.type} title=${window.title?.toString()?.take(200)} ")
                .append("focused=${window.isFocused} active=${window.isActive} rootPackage=${root?.packageName} ")
            if (root == null) {
                accessibility.append("root missing")
                continue
            }
            fun visit(node: AccessibilityNodeInfo, depth: Int) {
                if (count >= 100 || depth > 20) return
                count++
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                accessibility.append("\n node depth=$depth class=${node.className?.toString()?.take(200)} ")
                    .append("text=${node.text?.toString()?.take(200)} description=${node.contentDescription?.toString()?.take(200)} ")
                    .append("visible=${node.isVisibleToUser} clickable=${node.isClickable} selected=${node.isSelected} ")
                    .append("children=${node.childCount} bounds=$bounds")
                for (index in 0 until node.childCount) {
                    if (count >= 100) break
                    node.getChild(index)?.let { child ->
                        try { visit(child, depth + 1) } finally { child.recycle() }
                    }
                }
            }
            try { visit(root, 0) } finally { root.recycle() }
        }
        return "folderWindowId=$folderWindowId memberId=$memberId popupOnShow=$popupOnShow native=${native.toString().take(24000)} accessibility=${accessibility.toString().take(32000)}"
    }

    private fun fixture(
        activity: HomeActivity,
        anchor: View,
        onSelect: () -> Unit = {},
        onSort: () -> Unit = {},
        onRename: () -> Unit = {},
        onDragStarted: () -> Boolean = { false },
        onDragMoved: () -> Unit = {},
        onDragFinished: (Boolean) -> Boolean = { false },
        isDock: Boolean = false,
        firstLabel: String = "First app",
        members: List<FolderPin>? = null,
        onEdit: (FolderPin) -> Unit = {},
        onMemberPopup: (VesnaPopupMenu) -> Unit = {},
        onLaunch: (LauncherApp) -> Unit = {},
        onMemberSwipe: (FolderPin, Boolean) -> Unit = { _, _ -> },
        onMemberReordered: (Long) -> Boolean = { false },
        onDismiss: () -> Unit,
    ): FolderDialog {
        val folder = Folder(812345L, "", 0).let { if (isDock) it.copy(pageId = null) else it }
        val fixtureMembers = members ?: listOf(
            FolderPin(1, LauncherApp(AppKey("fixture.one", "fixture.one.Main"), firstLabel, ColorDrawable(Color.RED), badgedLabel = "$firstLabel (work)")),
            FolderPin(2, LauncherApp(AppKey("fixture.two", "fixture.two.Main"), "Second app", ColorDrawable(Color.BLUE))),
        )
        return FolderDialog(
            context = activity,
            folder = folder,
            pendingMemberFocus = null,
            onLaunch = onLaunch,
            onAppInfo = {},
            onAddAppActions = { _, _ -> },
            onPrepareItemMenu = { _, _, show -> show(null) },
            onRemoveFromFolder = {},
            onEditMember = onEdit,
            onMemberSwipe = onMemberSwipe,
            onRename = onRename,
            onSelectApps = onSelect,
            onSort = onSort,
            onShowPopup = { popup -> popup.show {}; onMemberPopup(popup) },
            onDismissed = onDismiss,
            onMemberDragStarted = { onDragStarted() },
            onMemberDragMoved = { _, _ -> onDragMoved() },
            onMemberDragFinished = { _, _, cancelled -> onDragFinished(cancelled) },
            onMemberReordered = onMemberReordered,
        ).also { dialog ->
            dialog.show(activity.findViewById(R.id.home_content), ThemeMode.LIGHT, LauncherPalette.VESNA, anchor)
            dialog.update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to fixtureMembers)))
        }
    }

    private fun rotate(scenario: ActivityScenario<HomeActivity>, orientation: Int) {
        assertTrue("Could not request rotation to $orientation", pollActivity(scenario) { activity ->
            activity.requestedOrientation = if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            } else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            true
        })
        assertTrue("Home did not rotate to $orientation", until {
            pollActivity(scenario) { activity ->
                val home = activity.findViewById<View>(R.id.home_content)
                activity.resources.configuration.orientation == orientation &&
                    home.isLaidOut && home.width > 0 && home.height > 0 &&
                    activity.findViewById<DockView>(R.id.dock).landscapeRail == (orientation == Configuration.ORIENTATION_LANDSCAPE)
            }
        })
    }

    private data class WindowPixels(val status: String, val body: Int?, val reference: Int?)

    private fun windowPixels(
        window: Window,
        bodyX: Int,
        bodyY: Int,
        referenceX: Int,
        referenceY: Int,
        handler: Handler,
    ): WindowPixels {
        val left = minOf(bodyX, referenceX)
        val top = minOf(bodyY, referenceY)
        val bounds = Rect(left, top, maxOf(bodyX, referenceX) + 1, maxOf(bodyY, referenceY) + 1)
        val bitmap = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
        val result = AtomicReference(WindowPixels("callback pending", null, null))
        val done = CountDownLatch(1)
        PixelCopy.request(window, bounds, bitmap, { status ->
            try {
                val name = when (status) {
                    PixelCopy.SUCCESS -> "SUCCESS"
                    PixelCopy.ERROR_UNKNOWN -> "ERROR_UNKNOWN"
                    PixelCopy.ERROR_TIMEOUT -> "ERROR_TIMEOUT"
                    PixelCopy.ERROR_SOURCE_NO_DATA -> "ERROR_SOURCE_NO_DATA"
                    PixelCopy.ERROR_SOURCE_INVALID -> "ERROR_SOURCE_INVALID"
                    PixelCopy.ERROR_DESTINATION_INVALID -> "ERROR_DESTINATION_INVALID"
                    else -> "ERROR_$status"
                }
                result.set(if (status == PixelCopy.SUCCESS) WindowPixels(
                    name,
                    bitmap.getPixel(bodyX - left, bodyY - top),
                    bitmap.getPixel(referenceX - left, referenceY - top),
                ) else WindowPixels(name, null, null))
            } finally {
                bitmap.recycle()
                done.countDown()
            }
        }, handler)
        return if (done.await(2, TimeUnit.SECONDS)) result.get() else WindowPixels("callback timeout", null, null)
    }

    private fun colorDescription(color: Int?): String =
        color?.let { "0x%08X".format(it) } ?: "null"

    private fun Bitmap.pixelOrNull(x: Int, y: Int): Int? =
        if (x in 0 until width && y in 0 until height) getPixel(x, y) else null

    private data class MarkerFrame(val marker: Int, val neighbor: Int)

    private fun markerFrame(scenario: ActivityScenario<HomeActivity>, marker: View): MarkerFrame? {
        val location = IntArray(2)
        var x = 0
        var y = 0
        var neighborX = 0
        if (!pollActivity(scenario) {
                if (!marker.isShown || marker.width <= 0 || marker.height <= 0) {
                    false
                } else {
                    marker.getLocationOnScreen(location)
                    x = location[0] + marker.width / 2
                    y = location[1] + marker.height / 2
                    val gap = (4 * marker.resources.displayMetrics.density + .5f).toInt().coerceAtLeast(1)
                    neighborX = if (location[0] >= gap) location[0] - gap
                        else location[0] + marker.width + gap
                    true
                }
            }) return null
        val image = automation.takeScreenshot() ?: return null
        return try {
            val markerColor = image.pixelOrNull(x, y)
            val neighborColor = image.pixelOrNull(neighborX, y)
            if (markerColor != null && neighborColor != null) MarkerFrame(markerColor, neighborColor) else null
        } finally { image.recycle() }
    }

    private fun tap(x: Int, y: Int) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
    }

    private fun View.findDescription(description: String): View? {
        if (contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).findDescription(description)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.hasVisibleChildText(text: String): Boolean = (0 until childCount).any { index -> getChild(index)?.findVisible { it.text?.toString() == text } != null }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun pollActivity(
        scenario: ActivityScenario<HomeActivity>,
        predicate: (HomeActivity) -> Boolean,
    ): Boolean {
        val handler = HandlerCompat.createAsync(Looper.getMainLooper())
        val done = CountDownLatch(1)
        val matched = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>(null)
        val action = Runnable {
            try {
                scenario.onActivity { matched.set(predicate(it)) }
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                done.countDown()
            }
        }
        check(handler.post(action)) { "Could not post activity polling to the main thread" }
        if (!done.await(15, TimeUnit.SECONDS)) {
            handler.removeCallbacks(action)
            return false
        }
        failure.get()?.let { throw it }
        return matched.get()
    }

    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
