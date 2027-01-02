package dev.vladon.vesna.launcher.ui

import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences
import dev.vladon.vesna.launcher.settings.SearchProviderHistory
import dev.vladon.vesna.launcher.settings.SearchProviderPreferences
import dev.vladon.vesna.launcher.settings.currentSearchProfileSerial
import dev.vladon.vesna.launcher.settings.searchProviderLabel

internal fun appendProviderSearchHistory(
    container: LinearLayout,
    query: String,
    searchOpen: Boolean,
    workSelected: Boolean,
    preferences: LauncherSearchPreferences,
    textColor: Int,
    onUse: (providerId: String, query: String) -> Unit,
    onRemove: () -> Unit,
) {
    if (query.isNotBlank() || !searchOpen || workSelected || !preferences.providerHistoryEnabled) return
    val context = container.context
    val providers = SearchProviderPreferences(context).load().filter { it.enabled }
    val names = providers.associate { provider ->
        provider.id to (provider.name ?: searchProviderLabel(provider.id).takeIf { it != 0 }?.let(context::getString) ?: provider.id)
    }
    val serial = currentSearchProfileSerial(context)
    val history = SearchProviderHistory(context)
    val entries = history.entries(serial, names.keys)
    if (entries.isEmpty()) return
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + 0.5f).toInt()
    container.addView(TextView(context).apply {
        setText(R.string.provider_history_title)
        setTextColor(textColor)
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(dp(16), 0, dp(16), 0)
    })
    entries.forEach { entry ->
        val providerName = names[entry.providerId] ?: return@forEach
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(TextView(context).apply {
            text = "${entry.query}\n$providerName"
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(textColor)
            textSize = 14f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(56)
            setPadding(dp(16), dp(4), dp(8), dp(4))
            contentDescription = context.getString(R.string.provider_history_use) + ": $providerName, ${entry.query}"
            isFocusable = true
            setOnClickListener { onUse(entry.providerId, entry.query) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(context).apply {
            setText(R.string.provider_history_remove)
            setTextColor(textColor)
            textSize = 14f
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(8), 0, dp(12), 0)
            contentDescription = context.getString(R.string.provider_history_remove) + ": ${entry.query}"
            isFocusable = true
            setOnClickListener {
                history.remove(serial, entry)
                onRemove()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        container.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
}
