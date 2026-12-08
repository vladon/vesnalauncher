package dev.vladon.vesna.launcher.ui

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp

internal class FeedMediaPreferences(context: Context) {
    val values: SharedPreferences = context.getSharedPreferences("feed_media_options", Context.MODE_PRIVATE)
    fun enabled(key: String) = values.getBoolean(key, key != DRAWER && key != COMPACT)
    fun set(key: String, value: Boolean) { values.edit().putBoolean(key, value).apply() }
    fun excluded() = values.getStringSet(EXCLUDED, emptySet()).orEmpty()
    fun setExcluded(packages: Set<String>) { values.edit().putStringSet(EXCLUDED, packages.toSet()).apply() }

    companion object {
        const val FEED = "feed"
        const val DRAWER = "drawer"
        const val COMPACT = "compact"
        const val SEARCH = "search"
        const val SHARE = "share"
        const val EXCLUDED = "excluded"
    }
}

internal fun mediaPackageAllowed(packageName: String, excluded: Set<String>) = packageName !in excluded

internal fun mediaIsVisible(enabled: Boolean, preview: Boolean, needsPermission: Boolean, playing: Boolean): Boolean =
    preview || (enabled && (needsPermission || playing))

internal class FeedMediaSettings(context: Context, apps: List<LauncherApp>) : LinearLayout(context) {
    private val options = FeedMediaPreferences(context)
    private val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val foreground = if (dark) Color.WHITE else 0xff172b50.toInt()
    private val secondary = if (dark) 0xffc4cde1.toInt() else 0xff43577f.toInt()
    private val preview = FeedMediaCard(context, preview = true)
    private val switches = mutableMapOf<String, Switch>()
    private var choices = eligibleChoices(apps)
    private var chooser: AlertDialog? = null
    private var choicesGeneration = 0

    init {
        orientation = VERTICAL
        addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(24) })
        heading(R.string.feed_media_feed)
        toggle(R.string.feed_media_show_playing, null, FeedMediaPreferences.FEED)
        heading(R.string.feed_media_drawer)
        toggle(R.string.feed_media_show_playing, null, FeedMediaPreferences.DRAWER)
        addView(object : TextView(context) {
            override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
        }.apply {
            setText(R.string.feed_media_excluded)
            textSize = 18f
            setTextColor(this@FeedMediaSettings.foreground)
            minHeight = dp(64)
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            contentDescription = context.getString(R.string.feed_media_excluded)
            setOnClickListener {
                val current = choices
                val generation = choicesGeneration
                val dialog = if (current.isEmpty()) {
                    AlertDialog.Builder(context).setMessage(R.string.feed_no_available_apps)
                        .setPositiveButton(android.R.string.ok, null).create()
                } else {
                    val selected = options.excluded().toMutableSet()
                    AlertDialog.Builder(context).setTitle(R.string.feed_media_excluded)
                        .setMultiChoiceItems(current.map { it.accessibilityLabel }.toTypedArray(),
                            current.map { it.key.packageName in selected }.toBooleanArray()) { _, index, checked ->
                            if (generation == choicesGeneration && choices.any { it.key == current[index].key }) {
                                if (checked) selected.add(current[index].key.packageName) else selected.remove(current[index].key.packageName)
                            }
                        }.setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            if (generation == choicesGeneration) {
                                val allowed = choices.mapTo(mutableSetOf()) { it.key.packageName }
                                options.setExcluded((options.excluded() - allowed) + selected.intersect(allowed))
                            }
                        }.create()
                }
                chooser = dialog
                dialog.setOnDismissListener { if (chooser === dialog) chooser = null }
                dialog.show()
            }
        })
        addView(detail(R.string.feed_media_excluded_detail))
        heading(R.string.feed_media_layout)
        toggle(R.string.feed_media_compact, R.string.feed_media_compact_detail, FeedMediaPreferences.COMPACT)
        heading(R.string.feed_media_actions)
        toggle(R.string.feed_media_search, R.string.feed_media_search_detail, FeedMediaPreferences.SEARCH)
        toggle(R.string.feed_media_share, R.string.feed_media_share_detail, FeedMediaPreferences.SHARE)
    }

    fun updateApps(apps: List<LauncherApp>, invalidate: Boolean = false) {
        val next = eligibleChoices(apps)
        if (!invalidate && next.size == choices.size && next.indices.all {
                next[it].key == choices[it].key && next[it].accessibilityLabel == choices[it].accessibilityLabel
            }) return
        choicesGeneration++
        chooser?.dismiss()
        chooser = null
        choices = next
    }

    private fun eligibleChoices(apps: List<LauncherApp>) = apps.filter { it.key.shortcutId == null }
        .distinctBy { it.key.packageName }.sortedBy { it.accessibilityLabel.lowercase() }

    internal fun applyFeedColors(colors: FeedColors) { preview.applyFeedColors(colors) }

    fun refresh() { preview.refresh() }

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null) return@OnSharedPreferenceChangeListener
        switches[key]?.let { it.isChecked = options.enabled(key) }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        options.values.registerOnSharedPreferenceChangeListener(preferenceListener)
    }
    override fun onDetachedFromWindow() {
        choicesGeneration++
        chooser?.dismiss()
        chooser = null
        options.values.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onDetachedFromWindow()
    }

    private fun heading(id: Int) {
        addView(TextView(context).apply {
            setText(id); textSize = 15f; setTextColor(secondary); setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(24), 0, dp(8))
        })
    }

    private fun toggle(title: Int, description: Int?, key: String) {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64) }
        val labels = LinearLayout(context).apply { orientation = VERTICAL }
        labels.addView(TextView(context).apply { setText(title); textSize = 18f; setTextColor(this@FeedMediaSettings.foreground) })
        if (description != null) labels.addView(detail(description))
        row.addView(labels, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val control = Switch(context).apply {
            isChecked = options.enabled(key)
            contentDescription = context.getString(title)
            setOnCheckedChangeListener { _, checked -> options.set(key, checked) }
        }
        switches[key] = control
        row.addView(control)
        addView(row)
    }

    private fun detail(id: Int) = TextView(context).apply { setText(id); textSize = 14f; setTextColor(secondary) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
