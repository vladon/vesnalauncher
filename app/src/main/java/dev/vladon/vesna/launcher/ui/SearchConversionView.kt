package dev.vladon.vesna.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import dev.vladon.vesna.launcher.R
import kotlin.math.roundToInt

internal fun TextView.setSearchResultLines(title: String, subtitle: String?, icon: Int, ink: Int) {
    fun dp(size: Int) = (resources.displayMetrics.density * size).roundToInt()

    gravity = Gravity.START or Gravity.CENTER_VERTICAL
    minHeight = dp(48)
    typeface = resources.getFont(R.font.inter_regular)
    textSize = 16f
    compoundDrawablePadding = dp(12)
    isFocusable = true
    val background = TypedValue()
    if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, background, true)) {
        setBackgroundResource(background.resourceId)
    }
    setPaddingRelative(dp(16), dp(4), dp(16), dp(4))
    setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
    compoundDrawableTintList = ColorStateList.valueOf(ink)
    setTextColor(ink)
    text = if (subtitle == null) title else SpannableStringBuilder(title).append('\n')
        .append(subtitle, RelativeSizeSpan(14f / 16f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}

private fun Context.quantityLabel(number: String, unit: SearchUnit): String {
    val label = when (unit) {
        SearchUnit.CELSIUS, SearchUnit.FAHRENHEIT -> return number + unit.symbol
        SearchUnit.MILLIMETRE -> R.string.search_unit_millimetre
        SearchUnit.CENTIMETRE -> R.string.search_unit_centimetre
        SearchUnit.METRE -> R.string.search_unit_metre
        SearchUnit.KILOMETRE -> R.string.search_unit_kilometre
        SearchUnit.INCH -> R.string.search_unit_inch
        SearchUnit.FOOT -> R.string.search_unit_foot
        SearchUnit.YARD -> R.string.search_unit_yard
        SearchUnit.MILE -> R.string.search_unit_mile
        SearchUnit.GRAM -> R.string.search_unit_gram
        SearchUnit.KILOGRAM -> R.string.search_unit_kilogram
        SearchUnit.POUND -> R.string.search_unit_pound
        SearchUnit.OUNCE -> R.string.search_unit_ounce
        SearchUnit.MILLILITRE -> R.string.search_unit_millilitre
        SearchUnit.LITRE -> R.string.search_unit_litre
    }
    return "$number ${getString(label)}"
}

internal fun SearchCalculation.displayTitle(context: Context): String = unit?.let { context.quantityLabel(result, it) } ?: "= $exact"

internal class SearchConversionView(context: Context) : TextView(context) {
    fun bind(calculation: SearchCalculation, ink: Int): String {
        val unit = requireNotNull(calculation.unit)
        val result = calculation.displayTitle(context)
        val source = context.quantityLabel(requireNotNull(calculation.source), requireNotNull(calculation.sourceUnit))
        val icon = if (unit == SearchUnit.CELSIUS || unit == SearchUnit.FAHRENHEIT) {
            R.drawable.ic_search_temperature
        } else R.drawable.ic_search_conversion
        setSearchResultLines(result, source, icon, ink)
        // Round for readability only: the clipboard keeps the full calculation.
        contentDescription = context.getString(R.string.search_copy_conversion, result, source, calculation.exact)
        setOnClickListener {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", calculation.exact))
        }
        return result
    }
}
