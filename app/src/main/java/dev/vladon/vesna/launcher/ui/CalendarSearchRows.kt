package dev.vladon.vesna.launcher.ui

import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import dev.vladon.vesna.launcher.R
import java.text.DateFormat
import java.util.Date

internal fun appendCalendarTitleSearchRows(
    container: LinearLayout,
    query: String,
    events: List<FeedCalendarEvent>,
    searching: Boolean,
    textColor: Int,
    onOpen: (Intent) -> Unit,
) {
    if (query.isBlank()) return
    val context = container.context
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + 0.5f).toInt()
    fun row(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(textColor)
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(dp(16), dp(4), dp(16), dp(4))
    }
    container.addView(row(context.getString(R.string.calendar_event_label)))
    if (searching) {
        container.addView(row(context.getString(R.string.feed_calendar_loading)))
        return
    }
    if (events.isEmpty()) {
        container.addView(row(context.getString(R.string.calendar_no_events)))
        return
    }
    events.forEach { event ->
        val title = event.title?.takeIf(String::isNotBlank) ?: context.getString(R.string.calendar_no_title)
        container.addView(row("$title · ${DateFormat.getDateTimeInstance().format(Date(event.begin))}").apply {
            contentDescription = "$title, ${DateFormat.getDateTimeInstance().format(Date(event.begin))}"
            isFocusable = true
            setOnClickListener {
                onOpen(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id)))
            }
        })
    }
}
