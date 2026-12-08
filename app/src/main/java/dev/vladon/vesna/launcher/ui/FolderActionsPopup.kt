package dev.vladon.vesna.launcher.ui

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.settings.popupSurface
import dev.vladon.vesna.launcher.settings.paletteScheme
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The compact, text-only overflow menu of an open folder. */
internal fun showFolderActionsMenu(
    anchor: View,
    onSelectApps: () -> Unit,
    onSort: () -> Unit,
    onRename: (() -> Unit)? = null,
    onDismiss: () -> Unit,
): PopupWindow? {
    val frame = Rect()
    anchor.getWindowVisibleDisplayFrame(frame)
    if (!anchor.isAttachedToWindow || !anchor.isShown || frame.isEmpty) return null

    val context = ContextThemeWrapper(anchor.context, R.style.ThemeOverlay_Vesna_PopupMenu)
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).roundToInt()
    fun dp(value: Float) = (value * density).roundToInt()
    val style = SurfaceStylePreferences(context).get(StyleSurface.POPUP)
    val surface = style.popupSurface(null) ?: context.paletteScheme().surfaceContainer.toArgb()
    val text = style.readableText(style.text ?: context.paletteScheme().onSurface.toArgb(), surface)
    val popup = PopupWindow(context)
    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        layoutDirection = anchor.layoutDirection
    }
    val actions = buildList {
        if (onRename != null) add(R.string.folder_rename to onRename)
        add(R.string.folder_action_select_apps to onSelectApps)
        add(R.string.folder_action_sort to onSort)
    }
    var width = dp(142)
    for ((label, action) in actions) {
        val row = TextView(context).apply {
            setText(label)
            setTextColor(text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = resources.getFont(R.font.inter_regular)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setPaddingRelative(dp(16), dp(4), dp(16), dp(4))
            isFocusable = true
            val selectable = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, selectable, true) && selectable.resourceId != 0) {
                setBackgroundResource(selectable.resourceId)
            }
            setOnClickListener {
                popup.dismiss()
                action()
            }
        }
        width = maxOf(width, ceil(row.paint.measureText(row.text.toString())).toInt() + dp(32))
        column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    val margin = dp(8)
    width = width.coerceAtMost((frame.width() - 2 * margin).coerceAtLeast(1))
    column.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
    val height = column.measuredHeight.coerceAtMost((frame.height() - 2 * margin).coerceAtLeast(1))
    popup.contentView = ScrollView(context).apply { addView(column) }
    popup.width = width
    popup.height = height
    popup.isFocusable = true
    popup.isOutsideTouchable = true
    popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
    popup.elevation = dp(8).toFloat()
    popup.setBackgroundDrawable(GradientDrawable().apply {
        setColor(surface)
        cornerRadius = dp(4).toFloat()
    })
    val listener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = popup.dismiss()
    }
    popup.setOnDismissListener {
        anchor.removeOnAttachStateChangeListener(listener)
        onDismiss()
    }
    anchor.addOnAttachStateChangeListener(listener)
    val location = IntArray(2)
    anchor.getLocationOnScreen(location)
    val centerX = location[0] + anchor.paddingLeft + (anchor.width - anchor.paddingLeft - anchor.paddingRight) / 2
    val centerY = location[1] + anchor.paddingTop + (anchor.height - anchor.paddingTop - anchor.paddingBottom) / 2
    val desiredLeft = if (anchor.layoutDirection == View.LAYOUT_DIRECTION_RTL) centerX + dp(15.5f) - width else centerX - dp(15.5f)
    val left = desiredLeft.coerceIn(frame.left + margin, (frame.right - margin - width).coerceAtLeast(frame.left + margin))
    val top = (centerY - dp(7.5f)).coerceIn(frame.top + margin, (frame.bottom - margin - height).coerceAtLeast(frame.top + margin))
    popup.showAsDropDown(anchor, left - location[0], top - location[1] - anchor.height, Gravity.LEFT)
    return popup
}
