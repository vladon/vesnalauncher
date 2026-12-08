package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.core.graphics.Insets
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.DockView
import dev.vladon.vesna.launcher.ui.LANDSCAPE_SEARCH_INNER_GAP_DP
import dev.vladon.vesna.launcher.ui.LANDSCAPE_SEARCH_OUTER_GAP_DP
import dev.vladon.vesna.launcher.ui.LANDSCAPE_SEARCH_SURFACE_INSET_DP
import dev.vladon.vesna.launcher.ui.WorkspaceView
import dev.vladon.vesna.launcher.workspace.GridCanvas

internal data class IconScaleGeometryInput(
    val width: Int,
    val height: Int,
    val insets: Insets,
    val grid: GridCanvas,
    val padding: Pair<WorkspacePadding, WorkspacePadding>,
    val landscape: Boolean,
    val dockCapacity: Int,
    val dockVisible: Boolean,
    val dockLabels: Boolean,
    val dockPercent: Int,
    val labelPercent: Int,
    val labelFont: LabelFont,
    val labelShadow: Boolean,
    val labelSingleLine: Boolean,
    val searchPlacement: HomeSearchBarPlacement,
)

internal data class IconScaleGeometryResult(val homeMaximum: Int?, val dockMaximum: Int?)

/** Measures unattached launcher views when no current Home layout is available. */
internal class IconScaleGeometry(private val context: Context) {
    private val workspace = WorkspaceView(context)
    private val dock = DockView(context).apply { bind(emptyList()) }
    private val searchParams = (LayoutInflater.from(context)
        .inflate(R.layout.view_home_search_bar, LinearLayout(context), false)
        .layoutParams as LinearLayout.LayoutParams)
    private val density = context.resources.displayMetrics.density

    private fun dp(value: Int) = (value * density + 0.5f).toInt()

    fun measure(input: IconScaleGeometryInput): IconScaleGeometryResult {
        val rotateToPortrait = !input.landscape && input.width > input.height
        val width = if (rotateToPortrait) input.height else input.width
        val height = if (rotateToPortrait) input.width else input.height
        val rotatedInset = maxOf(input.insets.left, input.insets.top, input.insets.right, input.insets.bottom)
        val horizontalInsets = if (rotateToPortrait) 2 * rotatedInset else input.insets.left + input.insets.right
        val verticalInsets = if (rotateToPortrait) 2 * rotatedInset else input.insets.top + input.insets.bottom
        val availableWidth = (width - horizontalInsets).coerceAtLeast(1)
        val availableHeight = (height - verticalInsets).coerceAtLeast(1)

        dock.capacity = input.dockCapacity
        dock.landscapeRail = input.landscape
        dock.showAppNames = input.dockLabels
        dock.labelFontScalePercent = input.labelPercent
        dock.labelFont = input.labelFont
        dock.iconScale = input.dockPercent / 100f
        dock.measure(
            View.MeasureSpec.makeMeasureSpec(availableWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(availableHeight, View.MeasureSpec.EXACTLY),
        )
        dock.layout(0, 0, dock.measuredWidth, dock.measuredHeight)

        val target = dp(48)
        val searchReserve = if (input.searchPlacement == HomeSearchBarPlacement.OFF) {
            0
        } else if (input.landscape) {
            val inner = dp(LANDSCAPE_SEARCH_INNER_GAP_DP) - dp(LANDSCAPE_SEARCH_SURFACE_INSET_DP)
            val outer = dp(LANDSCAPE_SEARCH_OUTER_GAP_DP) - dp(LANDSCAPE_SEARCH_SURFACE_INSET_DP)
            val budget = (availableWidth - target - if (input.dockVisible) target else 0).coerceAtLeast(0)
            val usedInner = minOf(inner, budget)
            target + usedInner + minOf(outer, budget - usedInner)
        } else {
            val top = if (input.searchPlacement == HomeSearchBarPlacement.BELOW_DOCK && input.dockVisible) dp(21)
                else searchParams.topMargin
            searchParams.height + top + searchParams.bottomMargin
        }
        val dockReserve = if (!input.dockVisible) 0 else if (input.landscape) {
            dock.railWidthForHeight(availableHeight)
        } else {
            dock.projectedPortraitHeight(input.dockCapacity, input.dockLabels, input.dockPercent)
        }
        val workspaceWidth = (availableWidth - if (input.landscape) searchReserve + dockReserve else 0).coerceAtLeast(1)
        val workspaceHeight = (availableHeight - if (input.landscape) 0 else searchReserve + dockReserve).coerceAtLeast(1)
        workspace.setPadding(0, 0, 0, 0)
        workspace.setWorkspacePadding(input.padding.first.dp, input.padding.second.dp)
        workspace.refreshLabelTypography(input.labelPercent, input.labelFont)
        workspace.refreshLabelOptions(input.labelShadow, input.labelSingleLine)
        workspace.bind(input.grid, emptyMap())
        workspace.measure(
            View.MeasureSpec.makeMeasureSpec(workspaceWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(workspaceHeight, View.MeasureSpec.EXACTLY),
        )
        workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)

        val homeMaximum = workspace.maximumIconScalePercent(input.grid, input.padding.first.dp, input.padding.second.dp)
        val dockWidth = if (input.landscape) {
            (availableWidth - searchReserve - workspace.minimumGridWidthForDock()).coerceAtLeast(0)
        } else availableWidth
        val dockHeight = if (input.landscape) availableHeight else {
            (availableHeight - searchReserve - workspace.minimumGridHeightForDock()).coerceAtLeast(0)
        }
        val dockMaximum = dock.maximumIconScalePercent(input.dockCapacity, input.dockLabels, dockWidth, dockHeight)
        return IconScaleGeometryResult(homeMaximum, dockMaximum)
    }
}
