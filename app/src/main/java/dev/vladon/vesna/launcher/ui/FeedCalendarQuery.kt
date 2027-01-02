package dev.vladon.vesna.launcher.ui

import android.content.ContentResolver
import android.content.ContentUris
import android.os.CancellationSignal
import android.provider.CalendarContract
import dev.vladon.vesna.launcher.search.searchKey

internal data class FeedCalendarEvent(val id: Long, val title: String?, val begin: Long, val end: Long, val allDay: Boolean)

internal fun feedCalendarWindow(now: Long): LongRange = now..(now + 30L * 24 * 60 * 60 * 1000)

internal fun queryFeedCalendar(
    resolver: ContentResolver,
    now: Long,
    cancellation: CancellationSignal,
    titleQuery: String? = null,
    resultLimit: Int = 3,
): List<FeedCalendarEvent>? {
    val window = feedCalendarWindow(now)
    val normalizedQuery = titleQuery?.takeIf { it.isNotBlank() }?.let(::searchKey)
    val limit = resultLimit.coerceAtLeast(0)
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
        ContentUris.appendId(this, window.first)
        ContentUris.appendId(this, window.last)
    }.build()
    val columns = arrayOf(
        CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
    )
    return resolver.query(
        uri, columns,
        "${CalendarContract.Instances.VISIBLE} = 1 AND ${CalendarContract.Instances.END} > ? AND (${CalendarContract.Instances.STATUS} IS NULL OR ${CalendarContract.Instances.STATUS} != ?)",
        arrayOf(now.toString(), CalendarContract.Events.STATUS_CANCELED.toString()),
        "${CalendarContract.Instances.BEGIN} ASC", cancellation,
    )?.use { cursor ->
        buildList {
            var rowsScanned = 0
            while (size < limit && cursor.moveToNext()) {
                if (rowsScanned++ % 32 == 0) cancellation.throwIfCanceled()
                val event = FeedCalendarEvent(
                    cursor.getLong(0), cursor.getString(1), cursor.getLong(2), cursor.getLong(3), cursor.getInt(4) != 0,
                )
                if (normalizedQuery == null || searchKey(event.title.orEmpty()).contains(normalizedQuery)) {
                    add(event)
                }
            }
        }
    }
}
