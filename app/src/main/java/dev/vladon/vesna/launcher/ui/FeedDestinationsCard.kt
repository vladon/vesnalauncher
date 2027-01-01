package dev.vladon.vesna.launcher.ui

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.search.searchKey
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

internal data class FeedDestination(val id: String, val name: String)

internal class FeedDestinations(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("feed_destinations", Context.MODE_PRIVATE))

    fun load(): List<FeedDestination> = synchronized(preferences) {
        val raw = preferences.getString(KEY, null) ?: return@synchronized emptyList()
        try {
            val data = JSONArray(raw)
            buildList {
                for (index in 0 until data.length()) {
                    val item = data.optJSONObject(index) ?: continue
                    val id = item.optString("id").takeIf(String::isNotBlank) ?: continue
                    val name = item.optString("name").trim().takeIf(String::isNotBlank) ?: continue
                    add(FeedDestination(id, name))
                }
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    fun add(name: String): Boolean {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return false
        val current = load()
        if (current.any { searchKey(it.name) == searchKey(cleaned) }) return false
        return save(current + FeedDestination(UUID.randomUUID().toString(), cleaned))
    }

    fun rename(id: String, name: String): Boolean {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return false
        val current = load()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0 || current.any { it.id != id && searchKey(it.name) == searchKey(cleaned) }) return false
        if (current[index].name == cleaned) return true
        return save(current.toMutableList().apply { this[index] = current[index].copy(name = cleaned) })
    }

    fun remove(id: String): Boolean {
        val current = load()
        if (current.none { it.id == id }) return false
        return save(current.filterNot { it.id == id })
    }

    private fun save(items: List<FeedDestination>): Boolean = synchronized(preferences) {
        val encoded = JSONArray().apply {
            items.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
        }.toString()
        preferences.edit().putString(KEY, encoded).commit()
    }

    companion object {
        private const val KEY = "locations"
    }
}

internal fun savedDestinationIntent(name: String) =
    Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(name)}"))

internal class FeedDestinationsCard(
    context: Context,
    private val store: FeedDestinations,
    private val managing: Boolean,
    private val query: String? = null,
    private val onNavigate: (FeedDestination) -> Unit,
    private val onChanged: () -> Unit = {},
) : LinearLayout(context) {
    private var colors: FeedColors? = null

    init {
        orientation = VERTICAL
        setPadding(dp(14), dp(6), dp(14), dp(10))
        background = rounded(surface(), 16)
        refresh()
    }

    internal fun applyFeedColors(feedColors: FeedColors) {
        colors = feedColors
        (background as GradientDrawable).setColor(surface())
        refresh()
    }

    internal fun refresh() {
        removeAllViews()
        val heading = TextView(context).apply {
            text = context.getString(R.string.feed_destinations_title)
            textSize = 18f
            typeface = resources.getFont(R.font.inter_medium)
            setTextColor(textColor())
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
        }
        ViewCompat.setAccessibilityHeading(heading, true)
        addView(heading)

        val needle = query?.let(::searchKey).orEmpty()
        val destinations = store.load().filter { needle.isEmpty() || searchKey(it.name).contains(needle) }
        if (destinations.isEmpty()) {
            addView(TextView(context).apply {
                text = context.getString(if (managing) R.string.feed_destinations_empty else R.string.feed_destinations_no_match)
                textSize = 14f
                setTextColor(mutedColor())
                setPadding(0, dp(4), 0, dp(8))
            })
        } else destinations.forEach { destination ->
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(textButton(destination.name, context.getString(R.string.feed_destination_open, destination.name)) {
                    onNavigate(destination)
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                if (managing) {
                    addView(iconButton(R.drawable.ic_home_edit_settings, context.getString(R.string.feed_destination_edit, destination.name)) {
                        edit(destination)
                    })
                    addView(iconButton(R.drawable.ic_popup_remove, context.getString(R.string.feed_destination_remove, destination.name)) {
                        if (store.remove(destination.id)) onChanged()
                    })
                }
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        if (managing) {
            addView(textButton(context.getString(R.string.feed_destination_add), context.getString(R.string.feed_destination_add)) {
                edit(null)
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun edit(destination: FeedDestination?) {
        val field = EditText(context).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            hint = context.getString(R.string.feed_destination_name)
            setText(destination?.name.orEmpty())
            setSelection(text.length)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(if (destination == null) R.string.feed_destination_add else R.string.feed_destination_edit_title)
            .setView(field)
            .setNegativeButton(R.string.drawer_groups_cancel, null)
            .setPositiveButton(R.string.feed_save, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = field.text.toString().trim()
                if (name.isEmpty()) {
                    field.error = context.getString(R.string.feed_destination_name_required)
                    return@setOnClickListener
                }
                val saved = if (destination == null) store.add(name) else store.rename(destination.id, name)
                if (!saved) {
                    field.error = context.getString(R.string.feed_destination_duplicate)
                    return@setOnClickListener
                }
                dialog.dismiss()
                onChanged()
            }
        }
        dialog.show()
        field.requestFocus()
    }

    private fun textButton(text: String, description: String, click: () -> Unit) =
        TextView(context).apply {
            this.text = text
            contentDescription = description
            textSize = 16f
            setTextColor(actionColor())
            typeface = resources.getFont(R.font.inter_medium)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
            isFocusable = true
            background = ripple()
            setOnClickListener { click() }
        }

    private fun iconButton(icon: Int, description: String, click: () -> Unit) =
        ImageButton(context, null, android.R.attr.borderlessButtonStyle).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(actionColor())
            contentDescription = description
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            background = ripple()
            setOnClickListener { click() }
        }

    private fun surface() = colors?.card ?: 0xff101f5b.toInt()
    private fun textColor() = colors?.text(Color.WHITE, surface()) ?: Color.WHITE
    private fun mutedColor() = colors?.text(0xffd0d0d0.toInt(), surface()) ?: 0xffd0d0d0.toInt()
    private fun actionColor() = colors?.accent(surface()) ?: Color.WHITE
    private fun ripple() = RippleDrawable(ColorStateList.valueOf(0x338590ae), rounded(Color.TRANSPARENT, 12), null)
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
