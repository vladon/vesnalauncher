package dev.vladon.vesna.launcher.ui

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.platform.ShortcutSearchEntry.AndroidShortcut

internal fun AndroidShortcut.hasVisiblePublisher(entries: List<DrawerEntry>, hidden: Set<AppKey>): Boolean {
    if (hidden.any { it.userSerial == key.userSerial && it.packageName == key.packageName && it.shortcutId == key.shortcutId }) return false
    return entries.any { item ->
        item is DrawerEntry.App && item.app.key.userSerial == key.userSerial &&
            item.app.key.packageName == key.packageName && item.app.key !in hidden &&
            (activity == null || activity.className == item.app.key.className)
    }
}

internal fun LinearLayout.bindShortcutChips(entries: List<AndroidShortcut>, launch: (AndroidShortcut) -> Unit) {
    val density = resources.displayMetrics.density
    for (entry in entries) {
        val chip = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            tag = entry
            text = entry.label
            contentDescription = context.getString(R.string.search_shortcut_label, entry.publisherLabel, entry.label)
            isAllCaps = false
            textSize = 14f
            typeface = resources.getFont(R.font.inter_medium)
            minHeight = (48 * density + .5f).toInt()
            compoundDrawablePadding = (8 * density + .5f).toInt()
            setPaddingRelative((8 * density + .5f).toInt(), 0, (12 * density + .5f).toInt(), 0)
            setOnClickListener { if (isShown && parent === this@bindShortcutChips) launch(entry) }
        }
        addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (8 * density).toInt()
        })
    }
}

internal fun LinearLayout.styleShortcutChips(style: DrawerSurfaceStyling) {
    val density = resources.displayMetrics.density
    val inset = (6 * density).toInt()
    for (i in 0 until childCount) {
        val chip = getChildAt(i) as Button
        chip.setTextColor(style.calendarTextColor)
        val fill = GradientDrawable().apply {
            setColor(style.calendarBackground)
            cornerRadius = 24 * density
        }
        val feedback = ColorStateList.valueOf(ColorUtils.setAlphaComponent(style.calendarTextColor, 40))
        chip.background = InsetDrawable(RippleDrawable(feedback, fill, null), 0, inset, 0, inset)
    }
}
