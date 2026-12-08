package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import kotlin.math.ceil

/** A drawer folder is a view of saved app identities, not a workspace folder. */
internal class DrawerFolderDialog(
    context: Context,
    private val host: View,
    private var anchor: View,
    folder: DrawerEntry.Folder,
    contents: List<DrawerEntry>,
    private val resolve: (List<String>) -> Pair<DrawerEntry.Folder, List<DrawerEntry>>?,
    initialLabelStyle: DrawerLabelStyle,
    scale: Float,
    onLaunch: (LauncherApp) -> Unit,
    onOptions: (LauncherApp, View) -> Unit,
    private val canEdit: () -> Boolean,
    onSelectApps: () -> Unit,
    onSort: () -> Unit,
    onDismiss: (DrawerFolderDialog) -> Unit,
) {
    val anchorFolderId = folder.id
    private val navigationPath = folder.path.toMutableList()
    val path: List<String> get() = navigationPath
    val folderId: String get() = navigationPath.last()
    private val levelStates = MutableList(navigationPath.size) { Bundle() }
    private fun dp(value: Int) = (value * host.resources.displayMetrics.density + 0.5f).toInt()
    private val list = RecyclerView(context)
    private val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val title = TextView(context)
    private val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val options = ImageButton(context, null, android.R.attr.borderlessButtonStyle)
    private val back = ImageButton(context, null, android.R.attr.borderlessButtonStyle)
    private var actionsPopup: PopupWindow? = null
    private var memberCount = 0
    private val anchorBounds = Rect()
    private val visibleBounds = Rect()
    private val frameBounds = Rect()
    private val safeBounds = Rect()
    private val rootLocation = IntArray(2)
    private val anchorLocation = IntArray(2)
    private val hostLocation = IntArray(2)
    private var lastPopupX = Int.MIN_VALUE
    private var lastPopupY = Int.MIN_VALUE
    private var lastPopupWidth = 0
    private var lastPopupHeight = 0
    private var forceDismiss = false
    private var outsideDismiss = false
    private var updateGeneration = 0
    private var displayedFolderId = folder.id
    private val popup = object : PopupWindow(context) {
        override fun dismiss() {
            if (forceDismiss || outsideDismiss || !goBack()) super.dismiss()
        }
    }.apply {
        isFocusable = true
        isOutsideTouchable = true
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        elevation = dp(8).toFloat()
        setTouchInterceptor { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE ||
                (event.action == MotionEvent.ACTION_DOWN &&
                    (event.x < 0 || event.y < 0 || event.x >= contentView.width || event.y >= contentView.height))) {
                outsideDismiss = true
            }
            false
        }
    }
    private val adapter = DrawerAppsAdapter(
        onItemClick = onLaunch,
        onItemOptions = onOptions,
        onItemTouchHold = onOptions,
        onAppsCommitted = {},
    )
    private val names = GridAppNames(list) { it.setDrawerLabelStyle(adapter.labelStyle) }
    private val grid = GridLayoutManager(context, 1)
    private var pendingState: Bundle? = null
    private var profileMasked = false
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { dismiss() }
    }
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        if (popup.isShowing) positionPopup()
    }

    init {
        for (index in 0 until navigationPath.lastIndex) {
            levelStates[index].putIdentity("focus", DrawerIdentity.Folder(navigationPath[index + 1]))
        }
        adapter.onFolderClick = { clicked, _ ->
            val current = resolve(navigationPath.toList())
            val child = current?.second?.filterIsInstance<DrawerEntry.Folder>()
                ?.firstOrNull { it.id == clicked.id }
            if (child != null) {
                val childPath = navigationPath + child.id
                val resolved = resolve(childPath)
                if (resolved != null) {
                    levelStates[levelStates.lastIndex] = captureViewport().apply {
                        putIdentity("focus", DrawerIdentity.Folder(child.id))
                    }
                    actionsPopup?.dismiss()
                    actionsPopup = null
                    navigationPath.add(child.id)
                    levelStates.add(Bundle())
                    pendingState = null
                    update(resolved.first, resolved.second)
                }
            }
        }
        val style = SurfaceStylePreferences(context).get(StyleSurface.FOLDER)
        val surface = context.paletteFolderSurface(style)
        val foreground = context.paletteFolderForeground(style, surface)
        container.background = GradientDrawable().apply {
            setColor(surface)
            cornerRadius = dp(20).toFloat()
        }
        container.setPadding(dp(8), dp(8), dp(8), dp(8))
        container.clipToOutline = true
        container.layoutDirection = host.layoutDirection
        adapter.labelColors = ColorStateList.valueOf(foreground)
        title.apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            textSize = 14f
            setTextColor(foreground)
        }
        back.apply {
            isFocusable = true
            setImageResource(R.drawable.ic_settings_back)
            scaleType = ImageView.ScaleType.CENTER
            imageTintList = ColorStateList.valueOf(foreground)
            contentDescription = context.getString(R.string.settings_style_back)
            tooltipText = contentDescription
            setOnClickListener { goBack() }
        }
        options.apply {
            isFocusable = true
            setImageResource(R.drawable.ic_popup_more)
            scaleType = ImageView.ScaleType.CENTER
            imageTintList = ColorStateList.valueOf(foreground)
            contentDescription = context.getString(R.string.folder_options)
            tooltipText = contentDescription
            setOnClickListener {
                if (!profileMasked && canEdit()) {
                    actionsPopup?.dismiss()
                    val menuPath = navigationPath.toList()
                    actionsPopup = showFolderActionsMenu(options, {
                        if (!profileMasked && navigationPath == menuPath && resolve(menuPath) != null && canEdit()) {
                            onSelectApps()
                        }
                    }, {
                        if (!profileMasked && navigationPath == menuPath && resolve(menuPath) != null && canEdit()) {
                            onSort()
                        }
                    }) { actionsPopup = null }
                }
            }
        }
        ViewCompat.setAccessibilityHeading(title, true)
        ViewCompat.setAccessibilityPaneTitle(container, folder.label)
        header.addView(back, LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT))
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        header.addView(options, LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT))
        container.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        container.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        popup.contentView = container
        adapter.labelStyle = initialLabelStyle
        names.visible = initialLabelStyle.visible
        adapter.iconScale = scale
        popup.setOnDismissListener {
            actionsPopup?.dismiss()
            actionsPopup = null
            host.removeOnAttachStateChangeListener(attachListener)
            if (host.viewTreeObserver.isAlive) host.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
            onDismiss(this)
        }
    }

    var labelStyle: DrawerLabelStyle
        get() = adapter.labelStyle
        set(value) {
            if (adapter.labelStyle == value) return
            adapter.labelStyle = value
            names.visible = value.visible
            for (i in 0 until list.childCount) {
                (list.getChildAt(i) as? AppIconView)?.setDrawerLabelStyle(value)
            }
        }

    var iconScale: Float
        get() = adapter.iconScale
        set(value) { adapter.iconScale = value }

    init {
        list.layoutManager = grid
        list.adapter = adapter
        update(folder, contents)
    }

    fun update(folder: DrawerEntry.Folder, contents: List<DrawerEntry>) {
        if (displayedFolderId == folder.id && adapter.currentList != contents &&
            pendingState == null && !profileMasked) {
            pendingState = captureViewport()
        }
        title.text = folder.label
        val accessibilityTitle = folder.label.ifBlank { container.context.getString(R.string.drawer_folder_unnamed) }
        title.contentDescription = if (folder.label.isBlank()) accessibilityTitle else null
        ViewCompat.setAccessibilityPaneTitle(container, accessibilityTitle)
        back.visibility = if (navigationPath.size <= 1) View.GONE else if (profileMasked) View.INVISIBLE else View.VISIBLE
        if (popup.isShowing) options.isEnabled = !profileMasked && canEdit()
        memberCount = contents.size
        if (popup.isShowing) positionPopup()
        val generation = ++updateGeneration
        adapter.submitList(contents) {
            if (generation != updateGeneration) return@submitList
            displayedFolderId = folder.id
            restorePendingState()
            if (profileMasked) {
                profileMasked = false
                options.isEnabled = canEdit()
                title.visibility = View.VISIBLE
                back.visibility = if (navigationPath.size > 1) View.VISIBLE else View.GONE
                list.visibility = View.VISIBLE
            }
        }
    }

    fun maskProfileContent() {
        if (!profileMasked) {
            if (pendingState == null) pendingState = captureViewport()
            levelStates[levelStates.lastIndex] = requireNotNull(pendingState)
        }
        updateGeneration++
        profileMasked = true
        actionsPopup?.dismiss()
        actionsPopup = null
        options.isEnabled = false
        title.visibility = View.INVISIBLE
        back.visibility = View.INVISIBLE
        list.visibility = View.INVISIBLE
        list.swapAdapter(null, true)
        // Prevent stale accessibility node IDs from being rebound to different members.
        list.recycledViewPool.clear()
        adapter.submitList(null)
        list.swapAdapter(adapter, true)
    }

    fun saveState(): Bundle {
        if (!profileMasked) {
            levelStates[levelStates.lastIndex] = pendingState ?: captureViewport()
        }
        val state = Bundle()
        state.putString(FOLDER_ID, anchorFolderId)
        state.putStringArrayList(PATH, ArrayList(navigationPath))
        levelStates.forEachIndexed { index, level -> state.putBundle("level_$index", level) }
        return state
    }

    private fun captureViewport(): Bundle {
        val state = Bundle()
        val position = grid.findFirstVisibleItemPosition()
        if (position in adapter.currentList.indices) {
            state.putInt(POSITION, position)
            val view = grid.findViewByPosition(position)
            if (view != null) {
                state.putInt(OFFSET, grid.getDecoratedTop(view) - list.paddingTop)
            }
            adapter.currentList[position].identity?.let { state.putIdentity("anchor", it) }
        }
        val focusedPosition = list.focusedChild?.let(list::getChildAdapterPosition)
        if (focusedPosition != null && focusedPosition in adapter.currentList.indices) {
            adapter.currentList[focusedPosition].identity?.let { state.putIdentity("focus", it) }
        }
        return state
    }

    fun restoreState(state: Bundle) {
        val savedPath = state.getStringArrayList(PATH)
            ?: state.getString(FOLDER_ID)?.let { arrayListOf(it) }
            ?: arrayListOf()
        if (savedPath.isEmpty() || savedPath.size != savedPath.toSet().size) {
            dismiss()
            return
        }
        val path = savedPath.toMutableList()
        var resolved = resolve(path.toList())
        while (resolved == null && path.isNotEmpty()) {
            path.removeAt(path.lastIndex)
            if (path.isNotEmpty()) resolved = resolve(path.toList())
        }
        if (resolved == null) {
            dismiss()
            return
        }
        navigationPath.clear()
        navigationPath.addAll(path)
        levelStates.clear()
        path.forEachIndexed { index, _ ->
            val level = state.getBundle("level_$index")
                ?: if (index == path.lastIndex) state else Bundle()
            if (index < path.lastIndex && level.readIdentity("focus") == null) {
                level.putIdentity("focus", DrawerIdentity.Folder(path[index + 1]))
            }
            levelStates.add(level)
        }
        pendingState = levelStates.last()
        update(resolved.first, resolved.second)
    }

    fun refresh() {
        var resolved = if (navigationPath.isNotEmpty()) resolve(navigationPath.toList()) else null
        if (resolved == null) {
            actionsPopup?.dismiss()
            actionsPopup = null
        }
        while (resolved == null && navigationPath.isNotEmpty()) {
            navigationPath.removeAt(navigationPath.lastIndex)
            levelStates.removeAt(levelStates.lastIndex)
            if (navigationPath.isNotEmpty()) {
                pendingState = levelStates.last()
                resolved = resolve(navigationPath.toList())
            }
        }
        if (resolved == null) {
            dismiss()
            return
        }
        update(resolved.first, resolved.second)
    }

    private fun goBack(): Boolean {
        if (profileMasked || navigationPath.size <= 1) return false
        val parent = resolve(navigationPath.dropLast(1))
        if (parent == null) {
            dismiss()
            return true
        }
        levelStates[levelStates.lastIndex] = pendingState ?: captureViewport()
        actionsPopup?.dismiss()
        actionsPopup = null
        navigationPath.removeAt(navigationPath.lastIndex)
        levelStates.removeAt(levelStates.lastIndex)
        pendingState = levelStates.last()
        update(parent.first, parent.second)
        return true
    }

    private fun restorePendingState() {
        val state = pendingState ?: return
        if (adapter.currentList.isEmpty()) return
        pendingState = null
        val anchor = state.readIdentity("anchor")
        val anchorPosition = if (anchor == null) -1 else adapter.currentList.indexOfFirst {
            it.identity == anchor
        }
        val position = if (anchorPosition >= 0) anchorPosition else
            state.getInt(POSITION).coerceIn(0, adapter.currentList.lastIndex)
        grid.scrollToPositionWithOffset(position, state.getInt(OFFSET))

        val focus = state.readIdentity("focus")
        if (focus != null && !list.isInTouchMode) {
            list.doOnPreDraw {
                val focusPosition = adapter.currentList.indexOfFirst { entry ->
                    entry.identity == focus
                }
                if (focusPosition >= 0 && !list.isInTouchMode) {
                    val holder = list.findViewHolderForAdapterPosition(focusPosition)
                    if (holder != null) {
                        holder.itemView.requestFocus()
                    } else {
                        grid.scrollToPosition(focusPosition)
                        list.doOnPreDraw {
                            val currentPosition = adapter.currentList.indexOfFirst { entry ->
                                entry.identity == focus
                            }
                            if (currentPosition >= 0 && !list.isInTouchMode) {
                                list.findViewHolderForAdapterPosition(currentPosition)?.itemView?.requestFocus()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun Bundle.putIdentity(prefix: String, identity: DrawerIdentity) {
        when (identity) {
            is DrawerIdentity.Folder -> putString(prefix + "_folder", identity.id)
            is DrawerIdentity.App -> putKey(prefix, identity.key)
        }
    }

    private fun Bundle.readIdentity(prefix: String): DrawerIdentity? {
        getString(prefix + "_folder")?.let { return DrawerIdentity.Folder(it) }
        return readKey(prefix)?.let { DrawerIdentity.App(it) }
    }

    private fun Bundle.putKey(prefix: String, key: AppKey) {
        putString(prefix + "_package", key.packageName)
        putString(prefix + "_class", key.className)
        putLong(prefix + "_user", key.userSerial)
        putString(prefix + "_shortcut", key.shortcutId)
        putString(prefix + "_legacy", key.legacyId)
    }

    private fun Bundle.readKey(prefix: String): AppKey? {
        val packageName = getString(prefix + "_package") ?: return null
        val className = getString(prefix + "_class") ?: return null
        return AppKey(packageName, className, getLong(prefix + "_user"), getString(prefix + "_shortcut"), getString(prefix + "_legacy"))
    }

    private fun isValidAnchor(view: View): Boolean =
        view.isAttachedToWindow && view.isShown &&
            view.getTag(R.id.drawer_folder_identity) == anchorFolderId &&
            view.getLocalVisibleRect(visibleBounds) && !visibleBounds.isEmpty

    private fun findVisibleAnchor(view: View): View? {
        if (!view.isAttachedToWindow || !view.isShown) return null
        if (isValidAnchor(view)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findVisibleAnchor(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun positionPopup(): Boolean {
        if (!host.isAttachedToWindow || !host.isShown) return false
        if (container.layoutDirection != host.layoutDirection) {
            container.layoutDirection = host.layoutDirection
        }
        val frame = frameBounds
        host.getWindowVisibleDisplayFrame(frame)
        if (frame.isEmpty) return false
        val insets = ViewCompat.getRootWindowInsets(host)?.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        if (insets != null) {
            val root = host.rootView
            root.getLocationOnScreen(rootLocation)
            safeBounds.set(rootLocation[0] + insets.left, rootLocation[1] + insets.top,
                rootLocation[0] + root.width - insets.right, rootLocation[1] + root.height - insets.bottom)
            if (!frame.intersect(safeBounds)) return false
        }
        if (!isValidAnchor(anchor)) {
            findVisibleAnchor(host)?.let { anchor = it }
        }
        if (isValidAnchor(anchor)) {
            val artwork = anchor.popupArtworkAnchor()
            artwork.getLocationOnScreen(anchorLocation)
            if (artwork.width > 0 && artwork.height > 0) {
                anchorBounds.set(anchorLocation[0], anchorLocation[1],
                    anchorLocation[0] + artwork.width, anchorLocation[1] + artwork.height)
            }
        }
        if (anchorBounds.isEmpty) return false
        val margin = minOf(dp(8), ((minOf(frame.width(), frame.height()) - 1) / 2).coerceAtLeast(0))
        val availableWidth = (frame.width() - 2 * margin).coerceAtLeast(1)
        val availableHeight = (frame.height() - 2 * margin).coerceAtLeast(1)
        val padding = minOf(dp(8), (minOf(availableWidth, availableHeight) - 1).coerceAtLeast(0) / 2)
        if (container.paddingLeft != padding || container.paddingTop != padding ||
            container.paddingRight != padding || container.paddingBottom != padding) {
            container.setPadding(padding, padding, padding, padding)
        }
        val innerWidth = (availableWidth - 2 * padding).coerceAtLeast(1)
        val fit = (innerWidth / dp(80).coerceAtLeast(1)).coerceAtLeast(1)
        val columns = minOf(MAX_APP_GRID_COLUMNS, fit, memberCount.coerceAtLeast(2))
        if (grid.spanCount != columns) grid.spanCount = columns
        val rows = ((memberCount + columns - 1) / columns).coerceIn(1, 4)
        val metrics = host.resources.displayMetrics
        val rowHeight = ceil(80f * metrics.density + 16f * metrics.scaledDensity).toInt()
        val titleHeight = minOf(maxOf(dp(48), ceil(32f * metrics.scaledDensity).toInt()), (availableHeight - 2 * padding).coerceAtLeast(0))
        val listHeight = minOf(rows * rowHeight, (availableHeight - 2 * padding - titleHeight).coerceAtLeast(0))
        val width = minOf(availableWidth, columns * dp(80) + 2 * padding)
        val height = minOf(availableHeight, listHeight + titleHeight + 2 * padding)
        if (list.layoutParams.height != listHeight) {
            list.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listHeight)
        }
        if (header.layoutParams.height != titleHeight) {
            header.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, titleHeight)
        }
        val left = (if (host.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            anchorBounds.right + dp(16) - width else anchorBounds.left - dp(16))
            .coerceIn(frame.left + margin, frame.right - margin - width)
        val top = (anchorBounds.top - dp(16)).coerceIn(frame.top + margin, frame.bottom - margin - height)
        host.getLocationOnScreen(hostLocation)
        val xOffset = left - hostLocation[0]
        val yOffset = top - hostLocation[1] - host.height
        if (popup.isShowing) {
            if (xOffset != lastPopupX || yOffset != lastPopupY ||
                width != lastPopupWidth || height != lastPopupHeight) {
                actionsPopup?.dismiss()
                actionsPopup = null
                popup.update(host, xOffset, yOffset, width, height)
                lastPopupX = xOffset
                lastPopupY = yOffset
                lastPopupWidth = width
                lastPopupHeight = height
            }
        } else {
            popup.width = width
            popup.height = height
            popup.showAsDropDown(host, xOffset, yOffset, Gravity.LEFT)
            lastPopupX = xOffset
            lastPopupY = yOffset
            lastPopupWidth = width
            lastPopupHeight = height
        }
        return true
    }

    fun show(): Boolean {
        if (!positionPopup()) return false
        options.isEnabled = !profileMasked && canEdit()
        host.addOnAttachStateChangeListener(attachListener)
        host.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        return true
    }

    fun dismiss() {
        forceDismiss = true
        try {
            popup.dismiss()
        } finally {
            forceDismiss = false
        }
    }

    fun refreshNotificationDots() = adapter.notifyDataSetChanged()

    companion object {
        const val FOLDER_ID = "drawer_folder_id"
        private const val PATH = "path"
        private const val POSITION = "position"
        private const val OFFSET = "offset"
    }
}
