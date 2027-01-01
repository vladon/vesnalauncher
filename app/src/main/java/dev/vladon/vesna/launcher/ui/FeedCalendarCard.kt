package dev.vladon.vesna.launcher.ui

import android.Manifest
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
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
import androidx.core.view.descendants
import androidx.core.view.isVisible
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.search.searchKey
import dev.vladon.vesna.launcher.settings.readableStyleColor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

internal fun calendarSearchMatches(query: String, title: String): Boolean {
    val needle = searchKey(query)
    return needle.isNotEmpty() && (searchKey(title).contains(needle) || "calendar".contains(needle))
}

internal sealed class FeedCalendarState {
    data object Permission : FeedCalendarState()
    data object Loading : FeedCalendarState()
    data object Unavailable : FeedCalendarState()
    data class Events(val events: List<FeedCalendarEvent>) : FeedCalendarState()
}

internal class FeedCalendarCard(
    context: Context,
    private val consent: FeedCalendarConsent = FeedCalendarConsent(context),
    private val allowRead: () -> Boolean = { true },
    private val onIgnore: (() -> Unit)? = null,
    private val onConnect: () -> Unit,
) : LinearLayout(context) {
    private val appOps = context.getSystemService(AppOpsManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var executor: ExecutorService? = null
    private var cancellation: CancellationSignal? = null
    private var generation = 0
    private var observing = false
    private var showingPermission = false
    private var searchGrouped = false
    private var newEventLabel = R.string.feed_calendar_new_event
    private lateinit var newEventButton: TextView
    private var titleView: TextView? = null
    private var feedColors: FeedColors? = null
    private var drawerTextColor: Int? = null
    private var drawerActionColor: Int? = null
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
        drawerTextColor = null
        drawerActionColor = null
        feedColors = colors
        (background as GradientDrawable).setColor(colors.card)
        for (index in 0 until childCount) {
            (getChildAt(index) as? TextView)?.let { it.setTextColor(foreground(it.isClickable)) }
        }
    }

    internal fun applyDrawerColors(background: Int, text: Int, action: Int) {
        if (drawerTextColor == text && drawerActionColor == action &&
            (this.background as GradientDrawable).color?.defaultColor == background) return
        feedColors = null
        drawerTextColor = text
        drawerActionColor = action
        (this.background as GradientDrawable).setColor(background)
        for (child in descendants) {
            if (child !is TextView) continue
            if (child.isClickable) styleDrawerButton(child) else child.setTextColor(text)
        }
    }

    internal fun setSearchPresentation(grouped: Boolean, sameNamedShortcut: Boolean) {
        if (searchGrouped != grouped) {
            searchGrouped = grouped
            val radius = dp(16).toFloat()
            val top = if (grouped) 0f else radius
            (background as GradientDrawable).cornerRadii = floatArrayOf(top, top, top, top, radius, radius, radius, radius)
            setPadding(dp(16), dp(if (grouped) 8 else 16), dp(16), dp(16))
            titleView?.isVisible = !grouped
        }
        val label = if (sameNamedShortcut) R.string.search_calendar_create_event else R.string.feed_calendar_new_event
        if (newEventLabel != label) {
            newEventLabel = label
            newEventButton.setText(label)
        }
    }

    private fun foreground(action: Boolean): Int {
        drawerTextColor?.let { return if (action) drawerActionColor ?: it else it }
        val colors = feedColors ?: return Color.WHITE
        val background = colors.card
        return if (action && colors.hasCustomAccent) colors.accent(background)
        else colors.text(Color.WHITE, background)
    }

    private fun styleDrawerButton(button: TextView) {
        val action = drawerActionColor ?: return
        button.setTextColor(ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(readableStyleColor(action, context.vesnaPaletteColor(R.attr.home_control_surface)), action)
        ))
        button.setBackgroundResource(R.drawable.app_tile_states)
    }

    private fun stopObserving() {
        if (observing) context.contentResolver.unregisterContentObserver(observer)
        observing = false
    }

    private fun hasPermission() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    private fun canReadCalendar() = allowRead() && hasPermission() && consent.isConnected()

    // Invalidate buttons from a previous matching query without restarting an event read.
    internal fun renewPermissionPrompt() {
        if (showingPermission) render(FeedCalendarState.Permission)
    }

    internal fun render(state: FeedCalendarState) {
        showingPermission = state == FeedCalendarState.Permission
        removeAllViews()
        addView(label(context.getString(R.string.feed_calendar_title), 18f, true).also { titleView = it; it.isVisible = !searchGrouped })
        var connectId = View.NO_ID
        when (state) {
            FeedCalendarState.Permission -> {
                addView(message(R.string.feed_calendar_permission))
                val connectLabel = if (onIgnore == null) R.string.feed_calendar_connect else R.string.search_calendar_connect
                val connect = button(context.getString(connectLabel)) {
                    if (consent.disconnect()) {
                        onConnect()
                    } else {
                        render(FeedCalendarState.Unavailable)
                    }
                }
                if (onIgnore == null) {
                    addView(connect)
                } else {
                    connect.id = View.generateViewId()
                    connectId = connect.id
                    val ignore = button(context.getString(R.string.search_calendar_ignore), onIgnore)
                    val actions = LinearLayout(context).apply {
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        isBaselineAligned = false
                        orientation = HORIZONTAL
                    }
                    for (action in listOf(ignore, connect)) {
                        action.gravity = Gravity.CENTER
                        action.minWidth = dp(64)
                        actions.addView(action, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f))
                    }
                    addView(actions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }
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
        newEventButton = button(context.getString(newEventLabel)) {
            launch(Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI))
        }.apply {
            if (connectId != View.NO_ID) nextFocusUpId = connectId
        }
        addView(newEventButton)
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
        if (drawerTextColor != null) styleDrawerButton(this) else setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener {
            val parent = it.parent
            if ((parent === this@FeedCalendarCard || parent?.parent === this@FeedCalendarCard) && allowRead()) action()
        }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
