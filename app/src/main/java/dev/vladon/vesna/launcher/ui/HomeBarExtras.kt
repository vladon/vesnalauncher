package dev.vladon.vesna.launcher.ui

import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.HomeBarAction
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.launchDrawerBarAction

private const val ACTION_STRIP = "home:bar-actions"
private data class HomeBarBinding(val actions: List<HomeBarAction>, val orientation: Int)

/** Keeps the main search target usable while the selected actions scroll on the bar's axis. */
internal fun bindHomeBarActions(
    bar: LinearLayout,
    actions: List<HomeBarAction>,
    onExternalLaunch: (() -> Unit)?,
    onOpenDrawer: (() -> Unit)?,
) {
    val assistant = bar.findViewById<HomeAssistantView>(R.id.home_assistant)
    assistant.onLaunched = onExternalLaunch
    val binding = HomeBarBinding(actions, bar.orientation)
    if (bar.getTag(R.id.home_search_action) == binding) return
    val focused = bar.findFocus()?.let {
        if (it === assistant) "home:bar-action:${HomeBarAction.ASSISTANT.name}" else it.tag
    }
    (assistant.parent as ViewGroup).removeView(assistant)
    bar.findViewWithTag<View>(ACTION_STRIP)?.let { bar.removeView(it) }
    assistant.visibility = if (HomeBarAction.ASSISTANT in actions) View.VISIBLE else View.GONE
    assistant.tag = "home:bar-action:${HomeBarAction.ASSISTANT.name}"
    val target = (48 * bar.resources.displayMetrics.density + .5f).toInt()
    val vertical = bar.orientation == LinearLayout.VERTICAL
    val preferences = if (onOpenDrawer != null && actions.any { it != HomeBarAction.ASSISTANT }) WorkspacePreferences(bar.context) else null
    if (actions.isEmpty() || actions == listOf(HomeBarAction.ASSISTANT)) {
        bar.addView(assistant, LinearLayout.LayoutParams(target, target))
    } else {
        val row = LinearLayout(bar.context).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        for (action in actions) {
            val button = if (action == HomeBarAction.ASSISTANT) assistant else (if (action == HomeBarAction.DATE) HomeDateView(bar.context) else ImageView(bar.context)).apply {
                tag = "home:bar-action:${action.name}"
                if (action != HomeBarAction.DATE) {
                    contentDescription = context.getString(action.title)
                    tooltipText = contentDescription
                }
                isFocusable = onOpenDrawer != null
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(target / 4, target / 4, target / 4, target / 4)
                if (action != HomeBarAction.DATE) setImageResource(action.icon)
                if (onOpenDrawer != null) setOnClickListener {
                    if (isAttachedToWindow && isShown && windowVisibility == View.VISIBLE && hasWindowFocus() &&
                        action in requireNotNull(preferences).homeSearchBarActions
                    ) {
                        if (action == HomeBarAction.DRAWER) onOpenDrawer()
                        else if (launchDrawerBarAction(context, requireNotNull(action.drawerAction))) onExternalLaunch?.invoke()
                    }
                }
            }
            row.addView(button, LinearLayout.LayoutParams(target, target))
        }
        val strip: ViewGroup = if (vertical) {
            object : ScrollView(bar.context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    super.onMeasure(widthMeasureSpec, reserveSearchTarget(heightMeasureSpec, target))
                }
            }.apply { isVerticalScrollBarEnabled = false; addView(row) }
        } else {
            object : HorizontalScrollView(bar.context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    super.onMeasure(reserveSearchTarget(widthMeasureSpec, target), heightMeasureSpec)
                }
            }.apply { isHorizontalScrollBarEnabled = false; addView(row) }
        }
        strip.tag = ACTION_STRIP
        strip.isFocusable = false
        bar.addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (HomeBarAction.ASSISTANT !in actions) bar.addView(assistant, LinearLayout.LayoutParams(target, target))
    }
    bar.setTag(R.id.home_search_action, binding)
    if (focused != null && bar.findViewWithTag<View>(focused)?.requestFocus() != true) {
        bar.findViewById<View>(R.id.home_search_action).requestFocus()
    }
}

private fun reserveSearchTarget(spec: Int, target: Int): Int {
    if (View.MeasureSpec.getMode(spec) == View.MeasureSpec.UNSPECIFIED) return spec
    val available = (View.MeasureSpec.getSize(spec) - target).coerceAtLeast(0)
    val wholeTargets = if (available >= target) available / target * target else available
    return View.MeasureSpec.makeMeasureSpec(wholeTargets, View.MeasureSpec.AT_MOST)
}
