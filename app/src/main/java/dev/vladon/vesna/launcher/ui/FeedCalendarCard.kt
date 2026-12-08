package dev.vladon.vesna.launcher.ui

import android.Manifest
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.sqlite.SQLiteException
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OperationCanceledException
import android.provider.CalendarContract
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.vladon.vesna.launcher.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

internal sealed class FeedCalendarState {
    data object Permission : FeedCalendarState()
    data object Loading : FeedCalendarState()
    data object Unavailable : FeedCalendarState()
    data class Events(val events: List<FeedCalendarEvent>) : FeedCalendarState()
}

internal class FeedCalendarCard(context: Context, private val onConnect: () -> Unit) : LinearLayout(context) {
    private val consent = FeedCalendarConsent(context)
    private val appOps = context.getSystemService(AppOpsManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var executor: ExecutorService? = null
    private var cancellation: CancellationSignal? = null
    private var generation = 0
    private var observing = false
    private var feedColors: FeedColors? = null
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = refresh()
    }
    private val permissionListener = AppOpsManager.OnOpChangedListener { _, _ -> handler.post { refresh() } }

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply { setColor(0xff101f5b.toInt()); cornerRadius = dp(16).toFloat() }
        render(if (canReadCalendar()) FeedCalendarState.Loading else FeedCalendarState.Permission)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        executor = Executors.newSingleThreadExecutor()
        appOps?.startWatchingMode(AppOpsManager.OPSTR_READ_CALENDAR, context.packageName, permissionListener)
        refresh()
    }

    override fun onDetachedFromWindow() {
        appOps?.stopWatchingMode(permissionListener)
        generation++
        cancellation?.cancel()
        cancellation = null
        stopObserving()
        executor?.shutdownNow()
        executor = null
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) refresh()
    }

    fun refresh() {
        if (!isAttachedToWindow) return
        val request = ++generation
        cancellation?.cancel()
        cancellation = null
        if (!canReadCalendar()) {
            stopObserving()
            render(FeedCalendarState.Permission)
            return
        }
        try {
            if (!observing) {
                context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
                observing = true
            }
        } catch (_: SecurityException) {
            render(FeedCalendarState.Permission)
            return
        } catch (_: IllegalArgumentException) {
            render(FeedCalendarState.Unavailable)
            return
        }
        render(FeedCalendarState.Loading)
        val signal = CancellationSignal()
        cancellation = signal
        executor?.execute {
            val state = if (!canReadCalendar()) FeedCalendarState.Permission else try {
                queryFeedCalendar(context.contentResolver, System.currentTimeMillis(), signal)?.let { FeedCalendarState.Events(it) }
                    ?: FeedCalendarState.Unavailable
            } catch (_: SecurityException) {
                FeedCalendarState.Permission
            } catch (_: OperationCanceledException) {
                return@execute
            } catch (_: SQLiteException) {
                FeedCalendarState.Unavailable
            } catch (_: IllegalArgumentException) {
                FeedCalendarState.Unavailable
            }
            handler.post {
                if (isAttachedToWindow && generation == request) {
                    cancellation = null
                    val allowed = canReadCalendar()
                    if (!allowed || state == FeedCalendarState.Permission) stopObserving()
                    render(if (allowed) state else FeedCalendarState.Permission)
                }
            }
        }
    }

    internal fun applyFeedColors(colors: FeedColors) {
        feedColors = colors
        (background as GradientDrawable).setColor(colors.card)
        for (index in 0 until childCount) {
            (getChildAt(index) as? TextView)?.let { it.setTextColor(foreground(it.isClickable)) }
        }
    }

    private fun foreground(action: Boolean): Int {
        val colors = feedColors ?: return Color.WHITE
        val background = colors.card
        return if (action && colors.hasCustomAccent) colors.accent(background)
        else colors.text(Color.WHITE, background)
    }

    private fun stopObserving() {
        if (observing) context.contentResolver.unregisterContentObserver(observer)
        observing = false
    }

    private fun hasPermission() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    private fun canReadCalendar() = hasPermission() && consent.isConnected()

    internal fun render(state: FeedCalendarState) {
        removeAllViews()
        addView(label(context.getString(R.string.feed_calendar_title), 18f, true))
        when (state) {
            FeedCalendarState.Permission -> {
                addView(message(R.string.feed_calendar_permission))
                addView(button(context.getString(R.string.feed_calendar_connect)) {
                    if (consent.disconnect()) onConnect() else render(FeedCalendarState.Unavailable)
                })
            }
            FeedCalendarState.Loading -> addView(message(R.string.feed_calendar_loading))
            FeedCalendarState.Unavailable -> addView(message(R.string.feed_calendar_unavailable))
            is FeedCalendarState.Events -> if (state.events.isEmpty()) {
                addView(message(R.string.feed_calendar_empty))
            } else state.events.forEach { event ->
                val title = event.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.feed_calendar_untitled)
                val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or
                    if (event.allDay) DateUtils.FORMAT_UTC else DateUtils.FORMAT_SHOW_TIME
                val date = DateUtils.formatDateTime(context, event.begin, flags)
                val description = if (event.allDay) "$title\n$date · ${context.getString(R.string.feed_calendar_all_day)}" else "$title\n$date"
                addView(button(description) {
                    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id)
                    launch(Intent(Intent.ACTION_VIEW, uri).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin)
                        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end))
                })
            }
        }
        addView(button(context.getString(R.string.feed_calendar_new_event)) {
            launch(Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI))
        })
    }

    private fun launch(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.feed_calendar_action_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.feed_calendar_action_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun message(id: Int) = label(context.getString(id), 14f).apply { setPadding(0, dp(10), 0, dp(8)) }
    private fun label(value: String, size: Float, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(foreground(false))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    private fun button(value: String, action: () -> Unit) = object : TextView(context) {
        override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
    }.apply {
        text = value
        textSize = 14f
        setTextColor(foreground(true))
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(dp(8), 0, dp(8), 0)
        isFocusable = true
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { action() }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
