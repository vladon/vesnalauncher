package dev.vladon.vesna.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.workspace.FolderPin
import kotlinx.coroutines.Job

/** Adapter and shared tile binding for drawer surfaces. */
internal class DrawerAppsAdapter(
    private val onItemClick: (LauncherApp) -> Unit,
    private val onItemOptions: (LauncherApp, View) -> Unit,
    private val onItemTouchHold: (LauncherApp, View) -> Unit,
    private val onAppsCommitted: () -> Unit,
) : ListAdapter<DrawerEntry, DrawerAppsAdapter.Holder>(DIFF) {

    class Holder(val view: View) : RecyclerView.ViewHolder(view) {
        var iconJob: Job? = null
        var boundShortcut: DrawerEntry.Shortcut? = null
    }

    var canShowOptions: ((LauncherApp) -> Boolean)? = null
    var onFolderClick: ((DrawerEntry.Folder, View) -> Unit)? = null
    var onShortcutClick: ((DrawerEntry.Shortcut) -> Unit)? = null
    var isShortcutVisible: ((DrawerEntry.Shortcut) -> Boolean)? = null
    var onShortcutIcon: ((DrawerEntry.Shortcut, ImageView) -> Job?)? = null
    var actionsView: LinearLayout? = null
    var labelStyle = DrawerLabelStyle()

    internal var labelColors: ColorStateList? = null
        set(value) {
            field = value
            notifyItemRangeChanged(0, itemCount, value)
        }

    var singleColumn = false
        set(value) {
            if (value == field) return
            field = value
            notifyDataSetChanged()
        }

    internal var gridCellHeight = 0
        set(value) {
            if (value == field) return
            field = value
            notifyDataSetChanged()
        }

    /** Scales only the artwork of every tile; cells and labels keep their size. */
    var iconScale = 1f
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is DrawerEntry.Shortcut -> SHORTCUT
        is DrawerEntry.Status -> STATUS
        is DrawerEntry.Actions -> ACTIONS
        else -> (if (singleColumn) ROW else TILE) + if (getItem(position) is DrawerEntry.Folder) FOLDER else 0
    }

    override fun onCurrentListChanged(previousList: List<DrawerEntry>, currentList: List<DrawerEntry>) {
        onAppsCommitted()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        fun dp(value: Int) = (value * context.resources.displayMetrics.density + 0.5f).toInt()
        val view = when (viewType) {
            SHORTCUT -> LinearLayout(context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                orientation = LinearLayout.HORIZONTAL
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(16), 0, dp(16), 0)
                setBackgroundResource(R.drawable.app_tile_states)
                isFocusable = true
                isClickable = true
                addView(ImageView(context), LinearLayout.LayoutParams(dp(32), dp(32)))
                addView(TextView(context).apply {
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    textSize = 16f
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(16)
                })
            }
            STATUS -> TextView(context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(24), 0, dp(24), 0)
                isClickable = false
            }
            ACTIONS -> FrameLayout(context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            else -> AppIconView(context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                useSurfaceLabel()
                if (viewType % FOLDER == ROW) useDrawerListRow() else keepDefaultTileHeight()
                artworkScale = iconScale
            }
        }
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        when (val entry = getItem(position)) {
            is DrawerEntry.Shortcut -> {
                holder.iconJob?.cancel()
                holder.iconJob = null
                holder.boundShortcut = entry
                val row = holder.view as LinearLayout
                row.visibility = View.VISIBLE
                val image = row.getChildAt(0) as ImageView
                if (isShortcutVisible?.invoke(entry) != true) {
                    image.setImageDrawable(null)
                    image.tag = null
                    row.visibility = View.INVISIBLE
                    return
                }
                val text = row.getChildAt(1) as TextView
                image.setImageDrawable(null)
                image.tag = entry
                val label = row.context.getString(R.string.search_shortcut_label, entry.entry.publisherLabel, entry.label)
                text.text = label
                row.contentDescription = label
                labelColors?.let { setShortcutLabelColors(row, it) }
                row.setOnClickListener {
                    if (holder.boundShortcut === entry &&
                        holder.bindingAdapterPosition != RecyclerView.NO_POSITION && row.isShown
                    ) {
                        onShortcutClick?.invoke(entry)
                    }
                }
                holder.iconJob = onShortcutIcon?.invoke(entry, image)
            }
            is DrawerEntry.Status -> {
                val text = holder.view as TextView
                text.text = entry.label
                labelColors?.let(text::setTextColor)
            }
            is DrawerEntry.Actions -> {
                val frame = holder.view as FrameLayout
                actionsView?.let { actions ->
                    if (actions.parent !== frame) {
                        (actions.parent as? ViewGroup)?.removeView(actions)
                        frame.addView(actions)
                    }
                }
            }
            else -> {
                val tile = holder.view as AppIconView
                val height = if (singleColumn || gridCellHeight == 0) ViewGroup.LayoutParams.WRAP_CONTENT else gridCellHeight
                if (tile.layoutParams.height != height) tile.layoutParams = tile.layoutParams.apply { this.height = height }
                bindEntry(tile, entry)
            }
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        val colors = payloads.lastOrNull() as? ColorStateList ?: return onBindViewHolder(holder, position)
        when (val view = holder.view) {
            is AppIconView -> view.setDrawerLabelColors(colors)
            is LinearLayout -> setShortcutLabelColors(view, colors)
            is TextView -> view.setTextColor(colors)
            is FrameLayout -> Unit
        }
    }

    private fun setShortcutLabelColors(row: LinearLayout, colors: ColorStateList) {
        val label = row.getChildAt(1) as TextView
        fun apply(focused: Boolean) {
            label.setTextColor(if (focused) colors.getColorForState(drawerTileFocused, colors.defaultColor) else colors.defaultColor)
        }
        row.onFocusChangeListener = View.OnFocusChangeListener { _, focused -> apply(focused) }
        apply(row.isFocused)
    }

    override fun onViewRecycled(holder: Holder) {
        holder.iconJob?.cancel()
        holder.iconJob = null
        if (holder.boundShortcut != null) {
            val row = holder.view as LinearLayout
            row.setOnClickListener(null)
            (row.getChildAt(0) as ImageView).apply {
                setImageDrawable(null)
                tag = null
            }
        }
        holder.boundShortcut = null
        super.onViewRecycled(holder)
    }

    fun maskShortcutRows(list: RecyclerView): Boolean {
        var hadFocus = false
        for (i in 0 until list.childCount) {
            val holder = list.getChildViewHolder(list.getChildAt(i)) as? Holder ?: continue
            if (holder.boundShortcut != null) {
                holder.iconJob?.cancel()
                holder.iconJob = null
                val row = holder.view as LinearLayout
                (row.getChildAt(0) as ImageView).apply {
                    setImageDrawable(null)
                    tag = null
                }
                if (row.hasFocus()) hadFocus = true
                row.visibility = View.INVISIBLE
            }
        }
        return hadFocus
    }

    internal fun bindEntry(tile: AppIconView, entry: DrawerEntry) {
        when (entry) {
            is DrawerEntry.App -> bindTile(tile, entry.app)
            is DrawerEntry.Folder -> bindFolder(tile, entry)
            else -> error("Search-only entries cannot be bound as app tiles")
        }
    }

    private fun bindFolder(tile: AppIconView, entry: DrawerEntry.Folder) {
        tile.clearOptions()
        tile.artworkScale = iconScale
        tile.setDrawerLabelStyle(labelStyle)
        val pins = entry.pins()
        val artwork = entry.folderArtwork(tile.context, pins)
        val accessibilityLabel = if (entry.label.isBlank()) {
            tile.context.getString(R.string.drawer_folder_unnamed)
        } else {
            tile.context.getString(R.string.drawer_folder_accessibility, entry.label)
        }
        tile.bindContent(artwork, entry.label, accessibilityLabel)
        tile.refreshFolderNotificationBadge(pins)
        labelColors?.let(tile::setDrawerLabelColors)
        tile.setTag(R.id.drawer_folder_identity, entry.id)
        tile.setOnClickListener { onFolderClick?.invoke(entry, tile) }
    }

    fun bindTile(tile: AppIconView, app: LauncherApp) {
        tile.setTag(R.id.drawer_folder_identity, null)
        // A recycled tile may keep the scale from an earlier bind.
        tile.artworkScale = iconScale
        tile.setDrawerLabelStyle(labelStyle)
        tile.bind(app)
        labelColors?.let(tile::setDrawerLabelColors)
        tile.setOnClickListener { onItemClick(app) }
        if (canShowOptions?.invoke(app) != false) {
            tile.bindOptions(
                onOptions = { anchor -> onItemOptions(app, anchor) },
                onTouchHold = { anchor -> onItemTouchHold(app, anchor) },
            )
        } else {
            tile.clearOptions()
        }
    }

    private companion object {
        const val TILE = 0
        const val ROW = 1
        const val FOLDER = 2
        const val SHORTCUT = 4
        const val STATUS = 5
        const val ACTIONS = 6

        val DIFF = object : DiffUtil.ItemCallback<DrawerEntry>() {
            override fun areItemsTheSame(oldItem: DrawerEntry, newItem: DrawerEntry): Boolean =
                when {
                    oldItem is DrawerEntry.App && newItem is DrawerEntry.App -> oldItem.app.key == newItem.app.key
                    oldItem is DrawerEntry.Folder && newItem is DrawerEntry.Folder -> oldItem.id == newItem.id
                    oldItem is DrawerEntry.Shortcut && newItem is DrawerEntry.Shortcut -> oldItem.entry === newItem.entry
                    oldItem is DrawerEntry.Status && newItem is DrawerEntry.Status -> true
                    oldItem is DrawerEntry.Actions && newItem is DrawerEntry.Actions -> true
                    else -> false
                }

            // Drawables with ConstantState can share artwork; stateless drawables
            // must be compared by identity so distinct icons are not treated as equal.
            @SuppressLint("DiffUtilEquals")
            override fun areContentsTheSame(oldItem: DrawerEntry, newItem: DrawerEntry): Boolean =
                when {
                    oldItem is DrawerEntry.App && newItem is DrawerEntry.App ->
                        oldItem.app.label == newItem.app.label &&
                            oldItem.app.accessibilityLabel == newItem.app.accessibilityLabel &&
                            sameIconArtwork(oldItem.app.icon, newItem.app.icon)
                    oldItem is DrawerEntry.Folder && newItem is DrawerEntry.Folder -> oldItem == newItem
                    oldItem is DrawerEntry.Shortcut && newItem is DrawerEntry.Shortcut -> oldItem == newItem
                    oldItem is DrawerEntry.Status && newItem is DrawerEntry.Status -> oldItem == newItem
                    oldItem is DrawerEntry.Actions && newItem is DrawerEntry.Actions -> true
                    else -> false
                }
        }
    }
}

internal fun DrawerEntry.Folder.pins(): List<FolderPin> = members.mapIndexed { index, app -> FolderPin(index.toLong(), app) }

internal fun DrawerEntry.Folder.folderArtwork(context: Context, previewPins: List<FolderPin> = pins()): Drawable? =
    if (hasChildFolders && previewPins.isEmpty()) {
        context.getDrawable(R.drawable.ic_drawer_nested_folder)
    } else {
        FolderPreviewDrawable(context.resources, previewPins)
    }

private val drawerTileFocused = intArrayOf(android.R.attr.state_focused)
private val drawerTileFocusListener = View.OnFocusChangeListener { view, focused ->
    val label = view.findViewById<TextView>(R.id.app_label)
    val colors = label.getTag(R.id.app_label) as ColorStateList
    label.setTextColor(if (focused) colors.getColorForState(drawerTileFocused, colors.defaultColor) else colors.defaultColor)
}

internal fun AppIconView.setDrawerLabelColors(colors: ColorStateList) {
    val label = findViewById<TextView>(R.id.app_label)
    val previous = label.getTag(R.id.app_label)
    if (previous === colors) return
    label.setTag(R.id.app_label, colors)
    if (previous == null) onFocusChangeListener = drawerTileFocusListener
    label.setTextColor(if (isFocused) colors.getColorForState(drawerTileFocused, colors.defaultColor) else colors.defaultColor)
}
