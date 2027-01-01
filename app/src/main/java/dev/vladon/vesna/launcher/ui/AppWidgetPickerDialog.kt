package dev.vladon.vesna.launcher.ui

import android.app.KeyguardManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.UserManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import dev.vladon.vesna.launcher.R
import kotlin.math.roundToInt

/** The selected app's providers and shortcut configuration activities, without binding either. */
internal class AppWidgetPickerDialog(
    context: Context,
    title: CharSequence,
    content: AppWidgetPickerContent,
    onWidget: (AppWidgetProviderInfo) -> Unit,
    onShortcut: (LauncherActivityInfo) -> Unit,
) : ComponentDialog(context) {
    private val profile = content.widgets.firstOrNull()?.info?.profile ?: content.shortcuts.firstOrNull()?.user
    private val sheetColors = context.widgetSheetColors()
    private val surfaceColor = sheetColors?.surfaceContainerHigh?.toArgb() ?: context.palettePopupSurface()
    private val textColor = sheetColors?.onSurface?.toArgb() ?: context.palettePopupForeground()
    private val supportingColor = sheetColors?.onSurfaceVariant?.toArgb() ?: context.vesnaPaletteColor(R.attr.vesna_on_surface_variant)
    private var receiverRegistered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE,
                Intent.ACTION_MANAGED_PROFILE_REMOVED,
                "android.intent.action.PROFILE_INACCESSIBLE" -> dismiss()
            }
        }
    }

    private fun dp(value: Int) = (context.resources.displayMetrics.density * value).roundToInt()

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction("android.intent.action.PROFILE_INACCESSIBLE")
        }
        try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        } catch (_: SecurityException) {
            dismiss()
            return
        } catch (_: IllegalStateException) {
            dismiss()
            return
        }
        try {
            val userManager = context.getSystemService(UserManager::class.java)
            val keyguardManager = context.getSystemService(KeyguardManager::class.java)
            val selectedProfile = profile
            if (selectedProfile == null || userManager == null || keyguardManager == null ||
                !userManager.isUserUnlocked(selectedProfile) || userManager.isQuietModeEnabled(selectedProfile) ||
                keyguardManager.isDeviceLocked
            ) {
                dismiss()
            }
        } catch (_: SecurityException) {
            dismiss()
        } catch (_: IllegalStateException) {
            dismiss()
        }
    }

    override fun onStop() {
        if (receiverRegistered) {
            context.unregisterReceiver(receiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = FrameLayout(context).apply {
            setOnClickListener { cancel() }
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val horizontalPadding = dp(16)
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val radius = dp(28).toFloat()
            background = GradientDrawable().apply {
                setColor(surfaceColor)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(horizontalPadding, dp(20), horizontalPadding, 0)
        }
        sheet.addView(View(context).apply {
            background = GradientDrawable().apply { setColor(supportingColor); cornerRadius = dp(2).toFloat() }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(24), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        sheet.addView(TextView(context).apply {
            text = title
            textSize = 22f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            ViewCompat.setAccessibilityHeading(this, true)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8); bottomMargin = dp(24) })
        val entries = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(24))
        }
        val availableWidth = (context.resources.displayMetrics.widthPixels - dp(64)).coerceAtLeast(dp(64))
        val maxHeight = dp(424)
        for (entry in content.widgets) {
            val maxWidth = minOf(dp(entry.previewWidthDp), availableWidth)
            val (preview, isPreview) = widgetPreview(context, entry, content.appIcon)
            val image = ImageView(context).apply {
                setImageDrawable(preview)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val width = if (isPreview && preview != null && preview.intrinsicWidth > 0 && preview.intrinsicHeight > 0) {
                minOf(maxWidth, (maxHeight.toFloat() * preview.intrinsicWidth / preview.intrinsicHeight).roundToInt()).coerceAtLeast(1)
            } else if (isPreview) maxWidth else dp(64)
            val height = if (isPreview && preview != null && preview.intrinsicWidth > 0 && preview.intrinsicHeight > 0) {
                (width.toFloat() * preview.intrinsicHeight / preview.intrinsicWidth).roundToInt().coerceIn(1, maxHeight)
            } else if (isPreview) dp(200) else dp(64)
            entries.addView(entryView(entry.widgetLabel, entry.spanText, image, width, height, entry.description) {
                if (!isShowing) return@entryView
                dismiss()
                onWidget(entry.info)
            })
        }
        val columns = if (context.resources.configuration.screenWidthDp >= 320 && context.resources.configuration.fontScale < 1.5f) 2 else 1
        for (shortcuts in content.shortcuts.chunked(columns)) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            for (shortcut in shortcuts) {
                val icon = try {
                    shortcut.getBadgedIcon(context.resources.displayMetrics.densityDpi)
                } catch (_: android.content.res.Resources.NotFoundException) {
                    content.appIcon
                } catch (_: SecurityException) {
                    content.appIcon
                } catch (_: IllegalStateException) {
                    content.appIcon
                }
                val label = try {
                    context.packageManager.getUserBadgedLabel(shortcut.label, shortcut.user).toString()
                } catch (_: android.content.res.Resources.NotFoundException) {
                    shortcut.componentName.shortClassName
                } catch (_: SecurityException) {
                    shortcut.componentName.shortClassName
                } catch (_: IllegalStateException) {
                    shortcut.componentName.shortClassName
                }
                val image = ImageView(context).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                row.addView(entryView(label, context.getString(R.string.widget_picker_shortcut), image, dp(56), dp(56)) {
                    if (!isShowing) return@entryView
                    dismiss()
                    onShortcut(shortcut)
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            entries.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        sheet.addView(ScrollView(context).apply {
            isFillViewport = false
            addView(entries, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f))
        root.addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        // Side navigation can extend above a short sheet.
        val sideBar = View(context).apply { setBackgroundColor(surfaceColor) }
        root.addView(sideBar, FrameLayout.LayoutParams(0, MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(0, safe.top, 0, 0)
            sheet.setPadding(horizontalPadding + safe.left, sheet.paddingTop, horizontalPadding + safe.right, safe.bottom)
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            sideBar.updateLayoutParams<FrameLayout.LayoutParams> {
                width = nav.left + nav.right
                gravity = if (nav.left > 0) Gravity.LEFT else Gravity.RIGHT
            }
            insets
        }
        setContentView(root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
            )
            setDimAmount(0.48f)
            WindowCompat.setDecorFitsSystemWindows(this, false)
            if (Build.VERSION.SDK_INT >= 30) attributes = attributes.apply { fitInsetsTypes = 0 }
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(this, root).isAppearanceLightNavigationBars =
                ColorUtils.calculateLuminance(surfaceColor) > .5
            // Android 8 forces white navigation icons for a dimming, non-fullscreen window.
            setLayout(MATCH_PARENT, MATCH_PARENT)
        }
    }

    private fun entryView(
        label: String,
        detail: String,
        image: ImageView,
        width: Int,
        height: Int,
        description: String? = null,
        action: () -> Unit,
    ): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            val states = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    cornerRadius = dp(8).toFloat()
                    setStroke(dp(2), sheetColors?.secondary?.toArgb() ?: context.vesnaPaletteColor(R.attr.home_control_secondary))
                })
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
            background = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(textColor, 26)), states, null)
            contentDescription = if (description == null) "$label, $detail" else "$label, $detail, $description"
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Button::class.java.name
                }
            }
            setOnClickListener { action() }
            addView(image, LinearLayout.LayoutParams(width, height))
            addView(TextView(context).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(textColor)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            addView(TextView(context).apply {
                text = if (description == null) detail else "$detail\n$description"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(supportingColor)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2); bottomMargin = dp(36) })
        }
}
