package dev.vladon.vesna.launcher.ui

import android.annotation.SuppressLint
import android.graphics.Outline
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.FolderAppearance
import dev.vladon.vesna.launcher.settings.FolderMode
import dev.vladon.vesna.launcher.settings.paletteScheme
import dev.vladon.vesna.launcher.workspace.FolderPin

/**
 * Grid adapter for the contents of an open folder. Touch holds route through
 * [onItemHold] so the grid can decide between the menu and a drag; keyboard and
 * accessibility still open [onItemOptions].
 */
internal class FolderContentsAdapter(
    private val onItemClick: (LauncherApp) -> Unit,
    private val onItemOptions: (FolderPin, View) -> Unit,
    private val onItemHold: (FolderPin, View) -> Unit,
    private val onItemSwipe: (FolderPin, Boolean) -> Unit,
) : ListAdapter<FolderPin, FolderContentsAdapter.Holder>(DIFF) {

    class Holder(val view: AppIconView, val parent: ViewGroup) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.app_label)
        val icon: ImageView = view.findViewById(R.id.app_icon)
        var fittedWidth = -1
        var fittedText: CharSequence? = null
        var fittedTextSize = -1f
    }

    var labelColor: Int? = null
    var appearance: FolderAppearance? = null
    var iconPercent: Int = 100

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val holder = Holder(AppIconView(parent.context).apply {
            useSurfaceLabel()
            clipToPadding = false
            findViewById<ImageView>(R.id.app_icon).apply {
                outlineProvider = object : ViewOutlineProvider() {
                    private val mask = Path()
                    @Suppress("DEPRECATION")
                    override fun getOutline(view: View, outline: Outline) {
                        val image = view as ImageView
                        val drawable = image.drawable as? AdaptiveIconDrawable ?: return
                        mask.set(drawable.iconMask)
                        mask.transform(image.imageMatrix)
                        mask.offset(image.paddingLeft.toFloat(), image.paddingTop.toFloat())
                        if (Build.VERSION.SDK_INT >= 30) outline.setPath(mask) else outline.setConvexPath(mask)
                        outline.alpha = drawable.alpha / 255f
                    }
                }
                // ImageView configures its drawable after View rebuilds the outline.
                addOnLayoutChangeListener { image, _, _, _, _, _, _, _, _ ->
                    if ((image as ImageView).drawable is AdaptiveIconDrawable) image.invalidateOutline()
                }
            }
            minimumHeight = resources.getDimensionPixelSize(R.dimen.folder_grid_row_min_height)
            val topPadding = (3 * resources.displayMetrics.density + 0.5f).toInt()
            val horizontalPadding = (4 * resources.displayMetrics.density + 0.5f).toInt()
            setPaddingRelative(horizontalPadding, topPadding, horizontalPadding, resources.getDimensionPixelSize(R.dimen.folder_grid_tile_bottom_padding))
            findViewById<TextView>(R.id.app_label).apply {
                typeface = resources.getFont(R.font.inter_medium)
                letterSpacing = 0f
                setPaddingRelative(0, paddingTop, 0, paddingBottom)
            }
        }, parent)
        holder.view.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) fitLabel(holder, right - left)
            if (holder.bindingAdapterPosition != RecyclerView.NO_POSITION) {
                positionRowContent(holder, holder.bindingAdapterPosition)
            }
        }
        return holder
    }

    fun measurePreferredCellWidth(parent: ViewGroup, members: List<FolderPin>): Int {
        if (members.isEmpty()) return 0
        val holder = onCreateViewHolder(parent, 0)
        applySizes(holder)
        val maxWidth = members.maxOf { holder.label.paint.measureText(it.app.label.toString()) }
        return kotlin.math.ceil(maxWidth).toInt() + holder.view.paddingLeft + holder.view.paddingRight +
            holder.label.compoundPaddingLeft + holder.label.compoundPaddingRight
    }

    fun measureRowHeight(parent: ViewGroup, cellWidth: Int, members: List<FolderPin>): Int {
        val holder = onCreateViewHolder(parent, 0)
        applySizes(holder)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(cellWidth, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var maxHeight = 0
        if (members.isEmpty()) {
            holder.label.text = ""
            fitLabel(holder, cellWidth)
            holder.view.measure(widthSpec, heightSpec)
            maxHeight = holder.view.measuredHeight
        } else {
            for (member in members) {
                holder.label.text = member.app.label
                fitLabel(holder, cellWidth)
                holder.view.measure(widthSpec, heightSpec)
                maxHeight = maxOf(maxHeight, holder.view.measuredHeight)
            }
        }
        return maxHeight
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val pin = getItem(position)
        holder.view.bind(pin.app)
        applySizes(holder)
        val parent = holder.parent
        val manager = (parent as? RecyclerView)?.layoutManager as? FolderPageLayoutManager
        val availableWidth = parent.width - parent.paddingLeft - parent.paddingRight
        val cellWidth = if (manager != null && availableWidth > 0) {
            availableWidth / manager.viewportColumns
        } else {
            holder.view.width
        }
        fitLabel(holder, cellWidth)
        positionRowContent(holder, position)
        val density = holder.view.resources.displayMetrics.density
        if (appearance?.labelShadow == true) holder.label.setShadowLayer(density, 0f, density, android.graphics.Color.GRAY)
        else holder.label.setShadowLayer(0f, 0f, 0f, android.graphics.Color.TRANSPARENT)
        val icon = holder.icon
        icon.elevation = if (icon.drawable is AdaptiveIconDrawable) icon.resources.displayMetrics.density else 0f
        icon.invalidateOutline()
        holder.label.setTextColor(labelColor ?: holder.view.context.paletteScheme().onSurface.toArgb())
        holder.view.setOnClickListener { onItemClick(pin.app) }
        holder.view.bindOptions(
            onOptions = { anchor -> onItemOptions(pin, anchor) },
            onTouchHold = { anchor -> onItemHold(pin, anchor) },
        )
        holder.view.bindFolderAccessibility(
            null,
            if (pin.app.key.shortcutId == null && pin.app.key.legacyId == null && pin.swipeTarget != null) ({ onItemSwipe(pin, false) }) else null,
            if (pin.app.key.shortcutId == null && pin.app.key.legacyId == null && pin.swipeDownTarget != null) ({ onItemSwipe(pin, true) }) else null,
        )
    }

    private fun applySizes(holder: Holder) {
        holder.view.artworkScale = iconPercent / 100f
        holder.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * (appearance?.labelPercent ?: 100) / 100f)
    }

    internal fun positionAttachedRowContents(parent: RecyclerView) {
        for (index in 0 until parent.childCount) {
            val holder = parent.getChildViewHolder(parent.getChildAt(index)) as? Holder ?: continue
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) positionRowContent(holder, position)
        }
    }

    private fun positionRowContent(holder: Holder, position: Int) {
        val parent = holder.parent as? RecyclerView
        val manager = parent?.layoutManager as? FolderPageLayoutManager
        val availableHeight = if (parent != null) parent.height - parent.paddingTop - parent.paddingBottom else 0
        val offset = if (manager == null || appearance?.mode != FolderMode.WINDOW ||
            manager.viewportColumns <= 0 || manager.pageItems <= 0 || availableHeight <= 0
        ) {
            0
        } else {
            val rows = manager.pageItems / manager.viewportColumns
            if (rows <= 1) {
                0
            } else {
                val row = (position % manager.pageItems) / manager.viewportColumns
                val cellHeight = availableHeight / rows
                val slack = (cellHeight - manager.preferredRowHeight).coerceAtLeast(0)
                slack * row / (rows - 1)
            }
        }.toFloat()
        // Translate children to distribute existing slack without requesting layout inside RecyclerView layout.
        if (holder.icon.translationY != offset) holder.icon.translationY = offset
        if (holder.label.translationY != offset) holder.label.translationY = offset
    }

    private fun fitLabel(holder: Holder, cellWidth: Int) {
        if (cellWidth <= 0) {
            holder.fittedWidth = -1
            holder.fittedText = null
            if (holder.label.textScaleX != 1f) holder.label.textScaleX = 1f
            return
        }
        val available = (cellWidth - holder.view.paddingLeft - holder.view.paddingRight -
            holder.label.compoundPaddingLeft - holder.label.compoundPaddingRight).coerceAtLeast(0)
        val text = holder.label.text
        val textSize = holder.label.textSize
        if (holder.fittedWidth == available && holder.fittedText == text && holder.fittedTextSize == textSize) return
        holder.fittedWidth = available
        holder.fittedText = text
        holder.fittedTextSize = textSize
        // The source label is a plain String with zero letter spacing, so scale factors out.
        val naturalWidth = holder.label.paint.measureText(text, 0, text.length) / holder.label.textScaleX
        var scale = 1f
        if (naturalWidth > available) {
            val candidate = (available - 1f).coerceAtLeast(0f) / naturalWidth
            if (candidate >= 0.9f) scale = candidate
        }
        if (holder.label.textScaleX != scale) holder.label.textScaleX = scale
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<FolderPin>() {
            override fun areItemsTheSame(oldItem: FolderPin, newItem: FolderPin): Boolean =
                oldItem.id == newItem.id

            // Stateless drawables must be compared by identity; drawables with
            // ConstantState can share artwork through the same state instance.
            @SuppressLint("DiffUtilEquals")
            override fun areContentsTheSame(oldItem: FolderPin, newItem: FolderPin): Boolean =
                oldItem.app.label == newItem.app.label &&
                    oldItem.app.accessibilityLabel == newItem.app.accessibilityLabel &&
                    oldItem.app.key == newItem.app.key &&
                    oldItem.app.pinIconOverride == newItem.app.pinIconOverride &&
                    oldItem.swipeTarget == newItem.swipeTarget &&
                    oldItem.swipeDownTarget == newItem.swipeDownTarget &&
                    sameIconArtwork(oldItem.app.icon, newItem.app.icon)
        }
    }
}
