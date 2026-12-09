package dev.vladon.vesna.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.readableStyleColor

internal fun applyHomeSearchBarStyle(bar: LinearLayout, style: SurfaceStyle) {
    val context = bar.context
    val fill = style.surface ?: context.vesnaPaletteColor(R.attr.home_control_surface)
    val customInk = style.accent?.let { style.effectiveAccent(it, fill) } ?: style.text
    val ink = customInk ?: context.vesnaPaletteColor(R.attr.home_control_on_surface)
    val accent = customInk ?: context.vesnaPaletteColor(R.attr.home_control_secondary)
    val dotTint = if (style.accent == null) style.readableText(ink, fill)
        else readableStyleColor(ink, fill)
    val accentTint = if (style.accent == null) style.readableText(style.effectiveAccent(accent, fill), fill)
        else readableStyleColor(accent, fill)

    bar.backgroundTintList = ColorStateList.valueOf(fill)
    bar.findViewById<View>(R.id.home_search_action).foregroundTintList = ColorStateList.valueOf(dotTint)
    val icon = bar.findViewById<ImageView>(R.id.home_search_icon)
    icon.imageTintList = null
    val layers = icon.drawable.mutate() as LayerDrawable
    layers.findDrawableByLayerId(R.id.home_search_dots).setTint(dotTint)
    layers.findDrawableByLayerId(R.id.home_search_magnifier).setTint(accentTint)
    bar.findViewById<HomeAssistantView>(R.id.home_assistant).backgroundTintList =
        ColorStateList.valueOf(dotTint)
}

internal fun launchHomeAssistant(context: Context) {
    val intent = Intent(Intent.ACTION_ASSIST)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.home_assistant_unavailable, Toast.LENGTH_SHORT).show()
    }
}

class HomeAssistantView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ImageView(context, attrs) {
    private val preferences = WorkspacePreferences(context)
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == WorkspacePreferences.SEARCH_BAR_ASSISTANT_ENABLED) updateVisibility()
    }

    init {
        updateVisibility()
        isFocusable = true
        setOnClickListener { launchHomeAssistant(context) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        preferences.registerListener(preferenceListener)
        updateVisibility()
    }

    override fun onDetachedFromWindow() {
        preferences.unregisterListener(preferenceListener)
        super.onDetachedFromWindow()
    }

    private fun updateVisibility() {
        visibility = if (preferences.searchBarAssistantEnabled) View.VISIBLE else View.GONE
    }
}
