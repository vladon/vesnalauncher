package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import dev.vladon.vesna.launcher.R
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

internal class FeedWeatherCard(
    context: Context,
    private val city: FeedWeatherCity?,
    private val snapshot: FeedWeatherSnapshot?,
    private val managing: Boolean,
    private val updating: Boolean,
    private val refreshFailed: Boolean,
    private val onChooseCity: () -> Unit,
    private val onRefresh: () -> Unit,
    private val onRemove: () -> Unit,
    private val onOpenSource: (String) -> Unit,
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

    private fun refresh() {
        removeAllViews()
        val title = TextView(context).apply {
            text = context.getString(R.string.feed_weather_title)
            textSize = 18f
            typeface = resources.getFont(R.font.inter_medium)
            setTextColor(textColor())
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
        }
        ViewCompat.setAccessibilityHeading(title, true)
        addView(title)

        if (city == null) {
            addView(detail(context.getString(R.string.feed_weather_manual_detail)))
            addView(action(context.getString(R.string.feed_weather_choose_city), onChooseCity))
            return
        }

        addView(detail(city.displayName))
        val current = snapshot?.takeIf { it.city == city }
        if (current == null) {
            addView(detail(context.getString(if (updating) R.string.feed_weather_loading else R.string.feed_weather_location_error)))
        } else {
            val temperature = NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 0 }
                .format(current.temperatureC)
            addView(detail(context.getString(
                R.string.feed_weather_summary,
                context.getString(R.string.feed_weather_temperature, temperature),
                context.getString(weatherCondition(current.weatherCode)),
            )))
            addView(detail(context.getString(
                R.string.feed_weather_updated,
                DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault()).format(Date.from(current.fetchedAt)),
            )))
            if (refreshFailed) {
                addView(detail(context.getString(R.string.feed_weather_location_error)))
            }
        }

        if (managing) {
            addView(action(context.getString(R.string.feed_weather_change_city), onChooseCity))
            addView(action(context.getString(R.string.feed_weather_remove_city), onRemove))
        } else {
            addView(action(context.getString(R.string.feed_weather_refresh), onRefresh, enabled = !updating))
        }
        addView(action(context.getString(R.string.feed_weather_attribution), { onOpenSource("https://open-meteo.com/") }))
        addView(action(context.getString(R.string.feed_weather_city_attribution), { onOpenSource("https://www.geonames.org/") }))
    }

    private fun detail(value: String) = TextView(context).apply {
        text = value
        textSize = 14f
        typeface = resources.getFont(R.font.inter_regular)
        setTextColor(mutedColor())
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(36)
        maxLines = 3
    }

    private fun action(label: String, click: () -> Unit, enabled: Boolean = true) =
        object : TextView(context) {
            override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
        }.apply {
            text = label
            contentDescription = label
            textSize = 14f
            typeface = resources.getFont(R.font.inter_medium)
            setTextColor(actionColor())
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            minWidth = dp(48)
            setPaddingRelative(dp(8), dp(4), dp(8), dp(4))
            isFocusable = true
            isClickable = enabled
            this.isEnabled = enabled
            background = RippleDrawable(ColorStateList.valueOf(0x338590ae), rounded(Color.TRANSPARENT, 12), null)
            setOnClickListener { if (enabled) click() }
        }

    private fun weatherCondition(code: Int) = when (code) {
        0 -> R.string.feed_weather_condition_clear
        1 -> R.string.feed_weather_condition_mainly_clear
        2 -> R.string.feed_weather_condition_partly_cloudy
        3 -> R.string.feed_weather_condition_overcast
        45, 48 -> R.string.feed_weather_condition_fog
        51, 53, 55, 56, 57 -> R.string.feed_weather_condition_drizzle
        61, 63, 65, 66, 67, 80, 81, 82 -> R.string.feed_weather_condition_rain
        71, 73, 75, 77, 85, 86 -> R.string.feed_weather_condition_snow
        95, 96, 99 -> R.string.feed_weather_condition_thunderstorm
        else -> R.string.feed_weather_condition_unknown
    }

    private fun surface() = colors?.card ?: 0xff101f5b.toInt()
    private fun textColor() = colors?.text(Color.WHITE, surface()) ?: Color.WHITE
    private fun mutedColor() = colors?.text(0xffd0d0d0.toInt(), surface()) ?: 0xffd0d0d0.toInt()
    private fun actionColor() = colors?.accent(surface()) ?: Color.WHITE
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
