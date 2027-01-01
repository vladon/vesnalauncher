package dev.vladon.vesna.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import dev.vladon.vesna.launcher.R
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

internal class HomeDateView(
    context: Context,
    private val now: () -> Calendar = { Calendar.getInstance() },
) : ImageView(context) {
    private val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.inter_medium)
    }
    private var dayText = ""
    private var lastDay = -1
    private var lastMonth = -1
    private var lastYear = -1
    private var lastEra = -1
    private var lastLocale: Locale? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshDate()
    }

    init {
        setImageResource(R.drawable.ic_home_calendar)
        refreshDate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        refreshDate()
    }

    override fun onDetachedFromWindow() {
        context.unregisterReceiver(receiver)
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) refreshDate()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) refreshDate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshDate()
    }

    private fun refreshDate() {
        val current = now()
        val locale = resources.configuration.locales[0]
        val date = Calendar.getInstance(current.timeZone, locale).apply { timeInMillis = current.timeInMillis }
        val day = date.get(Calendar.DAY_OF_MONTH)
        val month = date.get(Calendar.MONTH)
        val year = date.get(Calendar.YEAR)
        val era = date.get(Calendar.ERA)
        if (day == lastDay && month == lastMonth && year == lastYear && era == lastEra && locale == lastLocale) return
        lastDay = day
        lastMonth = month
        lastYear = year
        lastEra = era
        lastLocale = locale
        dayText = NumberFormat.getIntegerInstance(locale).format(day)
        val fullDate = DateFormat.getDateInstance(DateFormat.FULL, locale).apply { timeZone = date.timeZone }.format(date.time)
        contentDescription = context.getString(R.string.home_search_date_description, fullDate)
        tooltipText = contentDescription
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val contentWidth = width - paddingLeft - paddingRight
        val contentHeight = height - paddingTop - paddingBottom
        val iconWidth = minOf(contentWidth, drawable.intrinsicWidth).toFloat()
        val iconHeight = minOf(contentHeight, drawable.intrinsicHeight).toFloat()
        if (iconWidth <= 0f || iconHeight <= 0f) return
        val tint = imageTintList
        dayPaint.color = tint?.getColorForState(drawableState, tint.defaultColor) ?: Color.rgb(66, 133, 244)
        dayPaint.textSize = iconHeight * 0.36f
        val maxWidth = iconWidth * 0.58f
        val textWidth = dayPaint.measureText(dayText)
        if (textWidth > maxWidth) dayPaint.textSize *= maxWidth / textWidth
        val centerX = paddingLeft + contentWidth / 2f
        val iconTop = paddingTop + (contentHeight - iconHeight) / 2f
        val baseline = iconTop + iconHeight * (15.5f / 24f) - (dayPaint.ascent() + dayPaint.descent()) / 2f
        canvas.drawText(dayText, centerX, baseline, dayPaint)
    }
}
