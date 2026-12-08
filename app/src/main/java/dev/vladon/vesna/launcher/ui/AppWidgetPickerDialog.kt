package dev.vladon.vesna.launcher.ui

import android.app.KeyguardManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherActivityInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.UserManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.core.content.ContextCompat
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
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val radius = dp(28).toFloat()
            background = GradientDrawable().apply {
                setColor(0xFF121212.toInt())
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(16), dp(20), dp(16), 0)
        }
        sheet.addView(View(context).apply {
            background = GradientDrawable().apply { setColor(0xFF929292.toInt()); cornerRadius = dp(2).toFloat() }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(24), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        sheet.addView(TextView(context).apply {
            text = title
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8); bottomMargin = dp(24) })
        val entries = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(24))
        }
        for (entry in content.widgets) {
            val (preview, isPreview) = widgetPreview(context, entry, content.appIcon)
            val image = ImageView(context).apply {
                setImageDrawable(preview)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val maxWidth = minOf(dp(280), (context.resources.displayMetrics.widthPixels - dp(80)).coerceAtLeast(dp(64)))
            val maxHeight = dp(340)
            val width = if (isPreview && preview != null && preview.intrinsicWidth > 0 && preview.intrinsicHeight > 0) {
                minOf(maxWidth, (maxHeight.toFloat() * preview.intrinsicWidth / preview.intrinsicHeight).roundToInt()).coerceAtLeast(1)
            } else if (isPreview) maxWidth else dp(64)
            val height = if (isPreview && preview != null && preview.intrinsicWidth > 0 && preview.intrinsicHeight > 0) {
                (width.toFloat() * preview.intrinsicHeight / preview.intrinsicWidth).roundToInt().coerceAtLeast(1)
            } else if (isPreview) dp(200) else dp(64)
            entries.addView(entryView(entry.widgetLabel, entry.spanText, image, width, height) {
                dismiss()
                onWidget(entry.info)
            })
        }
        for (shortcut in content.shortcuts) {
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
            entries.addView(entryView(label, context.getString(R.string.widget_picker_shortcut), image, dp(56), dp(56)) {
                dismiss()
                onShortcut(shortcut)
            })
        }
        sheet.addView(ScrollView(context).apply {
            isFillViewport = false
            addView(entries, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(sheet)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.48f)
            setGravity(Gravity.BOTTOM)
            setLayout(MATCH_PARENT, (context.resources.displayMetrics.heightPixels * 0.8f).roundToInt())
        }
    }

    private fun entryView(label: String, detail: String, image: ImageView, width: Int, height: Int, action: () -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            contentDescription = "$label, $detail"
            setOnClickListener { action() }
            addView(image, LinearLayout.LayoutParams(width, height))
            addView(TextView(context).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            addView(TextView(context).apply {
                text = detail
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(0xFF969696.toInt())
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2); bottomMargin = dp(36) })
        }
}
