package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.Region
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.notifications.BadgeData
import dev.vladon.vesna.launcher.notifications.BadgeStyle
import dev.vladon.vesna.launcher.notifications.NotificationBadgeDrawable
import dev.vladon.vesna.launcher.notifications.NotificationBadges
import dev.vladon.vesna.launcher.settings.CustomIconShape
import dev.vladon.vesna.launcher.settings.DrawerLabelStyle
import dev.vladon.vesna.launcher.settings.IconShapeMode
import dev.vladon.vesna.launcher.settings.LabelFont
import dev.vladon.vesna.launcher.settings.MIN_STYLE_ACCENT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_TONE_DIFFERENCE
import dev.vladon.vesna.launcher.settings.effectiveAccentColor
import dev.vladon.vesna.launcher.settings.effectiveTextColor
import dev.vladon.vesna.launcher.settings.homeLabelReferenceBackground
import dev.vladon.vesna.launcher.settings.wallpaperStyleLabelBacking
import dev.vladon.vesna.launcher.workspace.FolderPin
import kotlin.math.ceil
import kotlin.math.floor

internal fun sameIconArtwork(old: Drawable?, new: Drawable?): Boolean {
    if (old === new) return true
    if (old == null || new == null) return false
    val state = old.constantState ?: return false
    return state === new.constantState
}

internal fun shapedIconDrawable(source: Drawable?, mode: IconShapeMode, custom: CustomIconShape): Drawable? {
    val fresh = source?.constantState?.newDrawable() ?: source
    return if (mode != IconShapeMode.SYSTEM && fresh is AdaptiveIconDrawable) RoundedSquareIcon(fresh, mode, custom) else fresh
}

/**
 * An app icon with its label, used by the workspace, the dock, and the drawer.
 * Renders each app's icon from a fresh drawable so views never share one
 * mutable Drawable instance.
 */
class AppIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private companion object {
        private val systemLabelTypefaces = LabelFont.NOVA_CHOICES.associateWith {
            Typeface.create(it.fontFamily, Typeface.NORMAL)
        }
    }

    private val iconView: ImageView
    private val labelView: TextView
    private var boundAppKey: AppKey? = null
    internal val popupBoundAppKey: AppKey? get() = boundAppKey
    internal var onPopupArtworkRebound: (() -> Unit)? = null
    private var popupLabelRestore: (() -> Unit)? = null
    private val labelGap: Int
    private var inlineLabel = false
    private var pointerDown = false
    private val baseArtSize: Int
    private var baseLabelTextSizePx = 0f
    private var workspaceLabelLayout = false
    private var workspaceLabelSingleLine = true
    private var wallpaperLabelShadow = true
    private var drawerLabelStyle: DrawerLabelStyle? = null
    private var wallpaperLabelColor: Int? = null
    private var wallpaperLabelContrast = MIN_STYLE_TEXT_CONTRAST
    private var wallpaperLabelToneDifference = MIN_STYLE_TEXT_TONE_DIFFERENCE
    private var wallpaperLabelReferenceBackground = homeLabelReferenceBackground(null)
    private var workspaceLabelLineHeight = 0
    private var keepsDefaultHeight = false
    private var showOptions: ((View) -> Unit)? = null
    private var folderOpenAction: (() -> Unit)? = null
    private var folderUpAction: (() -> Unit)? = null
    private var folderDownAction: (() -> Unit)? = null
    private var folderEditingAllowed: (() -> Boolean)? = null
    private var folderRenameAction: (() -> Unit)? = null
    private var folderUngroupAction: (() -> Unit)? = null
    private var workspaceCanAddToDock: (() -> Boolean)? = null
    private var workspaceAddToDock: (() -> Unit)? = null
    private var workspaceCanMoveToPage: (() -> Boolean)? = null
    private var workspaceMoveToPage: (() -> Unit)? = null

    internal fun bindFolderAccessibility(
        open: (() -> Unit)?, up: (() -> Unit)?, down: (() -> Unit)?,
        editingAllowed: (() -> Boolean)? = null,
        rename: (() -> Unit)? = null,
        ungroup: (() -> Unit)? = null,
    ) {
        folderOpenAction = open
        folderUpAction = up
        folderDownAction = down
        folderEditingAllowed = editingAllowed
        folderRenameAction = rename
        folderUngroupAction = ungroup
    }

    internal fun bindWorkspaceAccessibility(
        canAddToDock: (() -> Boolean)?,
        addToDock: (() -> Unit)?,
        canMoveToPage: (() -> Boolean)?,
        moveToPage: (() -> Unit)?,
    ) {
        workspaceCanAddToDock = canAddToDock
        workspaceAddToDock = addToDock
        workspaceCanMoveToPage = canMoveToPage
        workspaceMoveToPage = moveToPage
    }

    private var dragOnHold: ((View) -> Unit)? = null
    private var notificationBadgeCount: Int? = null
    private var notificationBadgeStyle: BadgeStyle? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = resources.getDimension(R.dimen.app_icon_tile_padding).toInt()
        setBackgroundResource(R.drawable.app_tile_states)
        setPadding(pad, pad, pad, pad)
        inflate(context, R.layout.view_app_icon, this)
        iconView = findViewById(R.id.app_icon)
        baseArtSize = iconView.layoutParams.width
        labelView = findViewById(R.id.app_label)
        baseLabelTextSizePx = labelView.textSize
        labelGap = (labelView.layoutParams as MarginLayoutParams).topMargin
    }

    /** Scales only the artwork; the tile, its label and its touch target keep their size. */
    internal var artworkScale = 1f
        set(value) {
            if (field == value) return
            field = value
            val size = (baseArtSize * value + 0.5f).toInt()
            iconView.layoutParams = iconView.layoutParams.apply {
                width = size
                height = size
            }
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        inlineLabel = false
        val artwork = iconView.layoutParams
        val preferredWidth = artwork.width
        val uncappedHeight = artwork.height
        var widthLimit = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
        if (orientation == HORIZONTAL && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && labelView.visibility != GONE) {
            for (i in 2 until childCount) {
                val action = getChildAt(i)
                if (action.visibility != GONE) widthLimit -= action.layoutParams.width.coerceAtLeast(0)
            }
            val margin = (labelView.layoutParams as MarginLayoutParams).marginStart
            widthLimit = (widthLimit - margin).coerceAtLeast(0)
            if (labelView.visibility == VISIBLE) {
                val textWidth = labelView.paint.measureText(labelView.text, 0, labelView.text.length) +
                    labelView.compoundPaddingLeft + labelView.compoundPaddingRight
                val reservedWidth = kotlin.math.ceil(textWidth.toDouble()).toInt().coerceAtMost(widthLimit / 2)
                widthLimit = (widthLimit - reservedWidth).coerceAtLeast(0)
            }
        }
        // A fixed-width child would overflow the tile's padded content, and a list
        // row keeps its label beside a square artwork.
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            artwork.width = minOf(preferredWidth, widthLimit, artwork.height)
        }
        artwork.height = minOf(artwork.height, artwork.width)
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            val heightLimit = (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom).coerceAtLeast(0)
            artwork.height = minOf(artwork.height, heightLimit)
        }
        artwork.width = minOf(artwork.width, artwork.height)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)

        // Reserve the full scaled label line in short, fixed-height Home cells.
        // FIT_CENTER scales the art to either limit without cropping it.
        val line = if (labelView.visibility != GONE && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) labelView.layout else null
        if (line != null) {
            val lineHeight = line.getLineBottom(0) + labelView.compoundPaddingTop + labelView.compoundPaddingBottom
            if (labelView.measuredHeight < lineHeight) {
                val contentHeight = (measuredHeight - paddingTop - paddingBottom).coerceAtLeast(0)
                val preferredHeight = artwork.height
                val stackedArtHeight = contentHeight - lineHeight - labelGap
                val contentWidth = measuredWidth - paddingLeft - paddingRight
                val inlineArtSize = minOf(preferredWidth, preferredHeight, contentHeight, (contentWidth - labelGap).coerceAtLeast(0) / 2)
                val fullSizeBesideLabel = workspaceLabelLayout && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && inlineArtSize == preferredWidth
                if ((stackedArtHeight <= labelGap || fullSizeBesideLabel) && contentHeight >= lineHeight &&
                    inlineArtSize > 0 && contentWidth >= 2 * inlineArtSize + labelGap
                ) {
                    // Short, wide cells can fit full artwork beside the label.
                    inlineLabel = true
                    val artSpec = MeasureSpec.makeMeasureSpec(inlineArtSize, MeasureSpec.EXACTLY)
                    iconView.measure(artSpec, artSpec)
                    labelView.measure(
                        MeasureSpec.makeMeasureSpec(contentWidth - inlineArtSize - labelGap, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(contentHeight, MeasureSpec.AT_MOST),
                    )
                } else {
                    artwork.height = stackedArtHeight.coerceIn(minOf(1, contentHeight, preferredHeight), preferredHeight)
                    artwork.width = minOf(artwork.width, artwork.height)
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                    artwork.height = preferredHeight
                }
            }
        }
        artwork.width = preferredWidth
        artwork.height = uncappedHeight
        // A drawer grid tile never shrinks below its default-size cell when the artwork is scaled down.
        if (keepsDefaultHeight && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
            val labelLine = labelView.layout
                ?.let { it.getLineBottom(0) + labelView.compoundPaddingTop + labelView.compoundPaddingBottom }
                ?: labelView.measuredHeight
            val defaultHeight = paddingTop + paddingBottom + baseArtSize + labelGap + labelLine
            if (measuredHeight < defaultHeight) setMeasuredDimension(measuredWidth, defaultHeight)
        }
        if (workspaceLabelLayout) {
            val metrics = labelView.paint.fontMetricsInt
            workspaceLabelLineHeight = metrics.bottom - metrics.top +
                labelView.compoundPaddingTop + labelView.compoundPaddingBottom
            if (!workspaceLabelSingleLine) {
                val contentHeight = (measuredHeight - paddingTop - paddingBottom).coerceAtLeast(0)
                val contentWidth = (measuredWidth - paddingLeft - paddingRight).coerceAtLeast(0)
                val labelWidth = if (inlineLabel) (contentWidth - iconView.measuredWidth - labelGap).coerceAtLeast(0) else contentWidth
                val labelHeight = if (inlineLabel) contentHeight else {
                    val top = paddingTop + ((contentHeight - iconView.measuredHeight - labelGap - workspaceLabelLineHeight).coerceAtLeast(0) / 2)
                    (measuredHeight - paddingBottom - top - iconView.measuredHeight - labelGap).coerceAtLeast(0)
                }
                labelView.measure(
                    MeasureSpec.makeMeasureSpec(labelWidth, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(labelHeight, MeasureSpec.AT_MOST),
                )
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!inlineLabel) {
            super.onLayout(changed, left, top, right, bottom)
            if (workspaceLabelLayout) {
                val contentHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
                val artTop = paddingTop +
                    ((contentHeight - iconView.measuredHeight - labelGap - workspaceLabelLineHeight).coerceAtLeast(0) / 2)
                iconView.layout(iconView.left, artTop, iconView.right, artTop + iconView.measuredHeight)
                val labelTop = artTop + iconView.measuredHeight + labelGap
                if (workspaceLabelSingleLine) {
                    labelView.layout(labelView.left, labelTop, labelView.right, labelTop + labelView.measuredHeight)
                } else {
                    layoutWrappedWorkspaceLabel(labelView.left, labelTop)
                }
            }
            return
        }
        val artWidth = iconView.measuredWidth
        val labelWidth = labelView.measuredWidth
        val start = paddingLeft + (width - paddingLeft - paddingRight - artWidth - labelGap - labelWidth) / 2
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val artLeft = if (rtl) start + labelWidth + labelGap else start
        val labelLeft = if (rtl) start else start + artWidth + labelGap
        val artTop = paddingTop + (height - paddingTop - paddingBottom - iconView.measuredHeight) / 2
        val labelTop = paddingTop + (height - paddingTop - paddingBottom - labelView.measuredHeight) / 2
        iconView.layout(artLeft, artTop, artLeft + artWidth, artTop + iconView.measuredHeight)
        if (workspaceLabelLayout && !workspaceLabelSingleLine) {
            layoutWrappedWorkspaceLabel(labelLeft, labelTop)
        } else {
            labelView.layout(labelLeft, labelTop, labelLeft + labelWidth, labelTop + labelView.measuredHeight)
        }
    }

    private fun layoutWrappedWorkspaceLabel(left: Int, top: Int) {
        val bottom = (height - paddingBottom).coerceAtLeast(0)
        val boundedTop = top.coerceIn(paddingTop.coerceAtMost(bottom), bottom)
        val visibleHeight = minOf(labelView.measuredHeight, bottom - boundedTop)
        labelView.layout(left, boundedTop, left + labelView.measuredWidth, boundedTop + visibleHeight)
        labelView.clipBounds = if (visibleHeight < labelView.measuredHeight) {
            Rect(0, 0, labelView.measuredWidth, visibleHeight)
        } else null
    }

    /** Home artwork and labels sit on the wallpaper, with an opt-in solid label backing; drawer and folder tiles keep their own style. */
    internal fun useWallpaperStyle() {
        labelView.letterSpacing = 0f
        setWallpaperLabelColor(null)
    }

    internal fun setWorkspaceContentOffset(offset: Float) {
        iconView.translationX = offset
        labelView.translationX = offset
        clipChildren = false
    }

    internal fun setWorkspaceLabelOptions(shadow: Boolean, singleLine: Boolean) {
        if (workspaceLabelLayout && wallpaperLabelShadow == shadow && workspaceLabelSingleLine == singleLine) return
        workspaceLabelLayout = true
        workspaceLabelSingleLine = singleLine
        labelView.maxLines = if (singleLine) 1 else 2
        if (singleLine) labelView.clipBounds = null
        if (wallpaperLabelShadow != shadow) {
            wallpaperLabelShadow = shadow
            setWallpaperLabelColor(wallpaperLabelColor, wallpaperLabelContrast, wallpaperLabelToneDifference, wallpaperLabelReferenceBackground)
        }
        requestLayout()
    }

    internal fun setWallpaperLabelColor(
        color: Int?,
        minimumContrast: Int = MIN_STYLE_TEXT_CONTRAST,
        minimumToneDifference: Int = MIN_STYLE_TEXT_TONE_DIFFERENCE,
        referenceBackground: Int = homeLabelReferenceBackground(null)
    ) {
        wallpaperLabelColor = color
        wallpaperLabelContrast = minimumContrast
        wallpaperLabelToneDifference = minimumToneDifference
        wallpaperLabelReferenceBackground = referenceBackground
        val density = resources.displayMetrics.density
        val requested = color ?: android.graphics.Color.WHITE
        val backing = wallpaperStyleLabelBacking(requested, minimumContrast)
        if (backing != null) {
            labelView.setBackgroundResource(R.drawable.workspace_label_backing)
            labelView.backgroundTintList = ColorStateList.valueOf(backing)
            labelView.setTextColor(effectiveTextColor(requested, backing, minimumToneDifference, minimumContrast))
            labelView.setShadowLayer(0f, 0f, 0f, android.graphics.Color.TRANSPARENT)
            return
        }
        labelView.backgroundTintList = null
        labelView.background = null
        val displayedColor = effectiveAccentColor(requested, referenceBackground, minimumToneDifference)
        labelView.setTextColor(displayedColor)
        val shadowColor = if (androidx.core.graphics.ColorUtils.calculateLuminance(displayedColor) < 0.25) {
            android.graphics.Color.WHITE
        } else {
            android.graphics.Color.BLACK
        }
        if (wallpaperLabelShadow) labelView.setShadowLayer(2 * density, 0f, density, shadowColor) else labelView.setShadowLayer(0f, 0f, 0f, android.graphics.Color.TRANSPARENT)
    }

    /** Tiles on an opaque drawer or folder surface don't need wallpaper label treatment. */
    internal fun useSurfaceLabel() {
        labelView.setTextColor(context.vesnaPaletteColor(R.attr.home_control_on_surface))
        labelView.background = null
    }

    /** Drawer grid tiles keep the default-size cell, so smaller artwork leaves the cell as it was. */
    internal fun keepDefaultTileHeight() {
        keepsDefaultHeight = true
        gravity = Gravity.CENTER
        // Adjacent tiles share one gap between their labels.
        val inset = (labelGap + 1) / 2
        setPaddingRelative(inset, paddingTop, inset, paddingBottom)
        labelView.setPaddingRelative(0, labelView.paddingTop, 0, labelView.paddingBottom)
    }

    internal fun useDrawerListRow() {
        val density = resources.displayMetrics.density
        orientation = HORIZONTAL
        iconView.layoutParams = (iconView.layoutParams as LayoutParams).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        minimumHeight = (64 * density + 0.5f).toInt()
        val inset = (16 * density + 0.5f).toInt()
        setPaddingRelative(inset, paddingTop, inset, paddingBottom)
        labelView.typeface = resources.getFont(R.font.inter_regular)
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        baseLabelTextSizePx = labelView.textSize
        labelView.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        labelView.layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = inset
        }
    }

    internal fun setDrawerLabelStyle(style: DrawerLabelStyle) {
        if (drawerLabelStyle == style) return
        drawerLabelStyle = style
        setLabelTypography(style.fontScalePercent, style.font)
        labelView.maxLines = if (style.singleLine) 1 else 2
        labelView.minLines = if (style.singleLine) 1 else 2
        setAppNameVisible(style.visible)
        val density = resources.displayMetrics.density
        if (style.shadow) {
            labelView.setShadowLayer(2 * density, 0f, density, android.graphics.Color.BLACK)
        } else {
            labelView.setShadowLayer(0f, 0f, 0f, android.graphics.Color.TRANSPARENT)
        }
        requestLayout()
    }

    internal fun hideLabelForPopup(menuRegion: Region): (() -> Unit)? {
        if (!labelView.isShown || labelView.alpha == 0f) return null
        val visibleRect = Rect()
        if (!labelView.getLocalVisibleRect(visibleRect) || visibleRect.isEmpty) return null
        val location = IntArray(2)
        labelView.getLocationOnScreen(location)
        val intersection = Region()
        fun overlaps(bounds: Rect): Boolean {
            if (!bounds.intersect(visibleRect)) return false
            bounds.offset(location[0], location[1])
            intersection.set(menuRegion)
            return intersection.op(bounds, Region.Op.INTERSECT)
        }
        val overlapsLabel = if (labelView.background != null) {
            overlaps(Rect(visibleRect))
        } else {
            val layout = labelView.layout ?: return null
            val left = labelView.totalPaddingLeft - labelView.scrollX
            val top = labelView.totalPaddingTop - labelView.scrollY
            val radius = labelView.shadowRadius
            (0 until layout.lineCount).any { line ->
                layout.getLineVisibleEnd(line) > layout.getLineStart(line) && overlaps(Rect(
                    floor(left + layout.getLineLeft(line) + minOf(0f, labelView.shadowDx - radius)).toInt(),
                    floor(top + layout.getLineTop(line) + minOf(0f, labelView.shadowDy - radius)).toInt(),
                    ceil(left + layout.getLineRight(line) + maxOf(0f, labelView.shadowDx + radius)).toInt(),
                    ceil(top + layout.getLineBottom(line) + maxOf(0f, labelView.shadowDy + radius)).toInt(),
                ))
            }
        }
        if (!overlapsLabel) return null
        val savedAlpha = labelView.alpha
        lateinit var restore: () -> Unit
        restore = {
            if (popupLabelRestore === restore) {
                popupLabelRestore = null
                labelView.alpha = savedAlpha
            }
        }
        popupLabelRestore = restore
        labelView.alpha = 0f
        return restore
    }

    internal fun setAppNameVisible(visible: Boolean) {
        // Keep the label's space so neither the artwork nor the touch target moves.
        labelView.visibility = if (visible) VISIBLE else INVISIBLE
    }

    internal fun bindOptions(
        onOptions: (View) -> Unit,
        onTouchHold: ((View) -> Unit)? = null,
    ) {
        if (showOptions == null) {
            setOnLongClickListener { anchor ->
                // A drag needs a real pointer stream to deliver MOVE, UP, or CANCEL.
                val drag = dragOnHold
                if (pointerDown && drag != null) {
                    drag(anchor)
                    true
                } else {
                    openOptions()
                }
            }
        }
        showOptions = onOptions
        dragOnHold = onTouchHold
    }

    internal fun clearOptions() {
        cancelLongPress()
        pointerDown = false
        showOptions = null
        dragOnHold = null
        setOnTouchListener(null)
        setOnLongClickListener(null)
        isLongClickable = false
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> pointerDown = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pointerDown = false
        }
        val handled = super.dispatchTouchEvent(event)
        if (!handled && event.actionMasked == MotionEvent.ACTION_DOWN) pointerDown = false
        return handled
    }

    override fun onDetachedFromWindow() {
        pointerDown = false
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        notificationBadgeCount?.let { count ->
            val badgeDescription = if (notificationBadgeStyle == BadgeStyle.NUMERIC) {
                resources.getQuantityString(R.plurals.accessibility_notification_count, count, count)
            } else {
                context.getString(R.string.accessibility_notification_dot)
            }
            info.contentDescription = listOfNotNull(contentDescription, badgeDescription).joinToString(", ")
        }
        if (isEnabled && showOptions != null) {
            info.removeAction(AccessibilityAction.ACTION_LONG_CLICK)
            info.addAction(AccessibilityAction(
                AccessibilityAction.ACTION_LONG_CLICK.id,
                context.getText(R.string.shortcut_options),
            ))
        }
        if (isEnabled) {
            if (workspaceCanAddToDock?.invoke() == true && workspaceAddToDock != null) {
                info.addAction(AccessibilityAction(R.id.workspace_accessibility_add_to_dock, context.getText(R.string.menu_add_to_dock)))
            }
            if (workspaceCanMoveToPage?.invoke() == true && workspaceMoveToPage != null) {
                info.addAction(AccessibilityAction(R.id.workspace_accessibility_move_to_page, context.getText(R.string.menu_move_to_page)))
            }
            if (folderOpenAction != null) {
                info.addAction(AccessibilityAction(R.id.folder_accessibility_open, context.getText(R.string.folder_open_action)))
            }
            if (folderUpAction != null) {
                info.addAction(AccessibilityAction(R.id.folder_accessibility_swipe_up, context.getText(R.string.folder_swipe_up_action)))
            }
            if (folderDownAction != null) {
                info.addAction(AccessibilityAction(R.id.folder_accessibility_swipe_down, context.getText(R.string.folder_swipe_down_action)))
            }
            if (folderEditingAllowed?.invoke() == true) {
                if (folderRenameAction != null) {
                    info.addAction(AccessibilityAction(R.id.folder_accessibility_rename, context.getText(R.string.folder_rename)))
                }
                if (folderUngroupAction != null) {
                    info.addAction(AccessibilityAction(R.id.folder_accessibility_ungroup, context.getText(R.string.folder_ungroup)))
                }
            }
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        when (action) {
            R.id.workspace_accessibility_add_to_dock -> {
                if (isEnabled && workspaceCanAddToDock?.invoke() == true) {
                    workspaceAddToDock?.let { it(); return true }
                }
                return false
            }
            R.id.workspace_accessibility_move_to_page -> {
                if (isEnabled && workspaceCanMoveToPage?.invoke() == true) {
                    workspaceMoveToPage?.let { it(); return true }
                }
                return false
            }
        }
        val folderAction = when (action) {
            R.id.folder_accessibility_open -> folderOpenAction
            R.id.folder_accessibility_swipe_up -> folderUpAction
            R.id.folder_accessibility_swipe_down -> folderDownAction
            R.id.folder_accessibility_rename -> folderRenameAction.takeIf { folderEditingAllowed?.invoke() == true }
            R.id.folder_accessibility_ungroup -> folderUngroupAction.takeIf { folderEditingAllowed?.invoke() == true }
            else -> null
        }
        if (isEnabled && folderAction != null) {
            folderAction.invoke()
            return true
        }
        if (action == AccessibilityAction.ACTION_LONG_CLICK.id && openOptions()) return true
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isEnabled && showOptions != null &&
            (keyCode == KeyEvent.KEYCODE_MENU || (keyCode == KeyEvent.KEYCODE_F10 && event.isShiftPressed))
        ) {
            if (event.repeatCount == 0) event.startTracking()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_F10) &&
            event.isTracking && !event.isCanceled && openOptions()
        ) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun openOptions(): Boolean {
        val action = showOptions ?: return false
        if (!isEnabled) return false
        action(this)
        return true
    }

    fun bind(app: LauncherApp) {
        onPopupArtworkRebound?.invoke()
        if (boundAppKey != app.key) popupLabelRestore?.invoke()
        boundAppKey = app.key
        bindContentValues(
            icon = freshDrawable(app.icon),
            label = app.label,
            description = app.accessibilityLabel,
        )
        refreshNotificationBadge(app.key)
    }

    internal fun refreshNotificationBadge(key: AppKey) {
        renderNotificationBadge(key, NotificationBadges.badge(key))
    }

    internal fun refreshFolderNotificationBadge(members: List<FolderPin>) {
        if (!NotificationBadges.enabled) {
            renderNotificationBadge(null, null)
            return
        }
        val seen = mutableSetOf<Pair<String, Long>>()
        val notifiedMembers = if (NotificationBadges.style == BadgeStyle.DYNAMIC) mutableListOf<FolderPin>() else null
        var total = 0L
        var imageKey: AppKey? = null
        var image: Icon? = null
        var badgeColor: Int? = null
        for (member in members) {
            val key = member.app.key
            if (!seen.add(key.packageName to key.userSerial)) continue
            val badge = NotificationBadges.badge(key) ?: continue
            if (notifiedMembers != null && notifiedMembers.size < 4) notifiedMembers.add(member)
            total = (total + badge.count).coerceAtMost(Int.MAX_VALUE.toLong())
            if (badgeColor == null) badgeColor = badge.color
            if (image == null && badge.image != null) {
                image = badge.image
                imageKey = key
            }
        }
        val folderImage = if (notifiedMembers != null && notifiedMembers.size > 1) {
            FolderPreviewDrawable(resources, notifiedMembers).apply { applyPreferences(context) }
        } else null
        renderNotificationBadge(imageKey, if (total > 0) BadgeData(total.toInt(), image, color = badgeColor) else null, folderImage)
    }

    private fun renderNotificationBadge(key: AppKey?, badge: BadgeData?, folderImage: Drawable? = null) {
        notificationBadgeCount = badge?.count
        notificationBadgeStyle = badge?.let { NotificationBadges.style }
        val notificationImage = if (folderImage == null && notificationBadgeStyle == BadgeStyle.DYNAMIC && key != null) badge?.image?.let { icon ->
            val ownSerial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
            val localImage = key.userSerial == ownSerial ||
                (Build.VERSION.SDK_INT >= 28 && (icon.type == Icon.TYPE_BITMAP || icon.type == Icon.TYPE_ADAPTIVE_BITMAP || icon.type == Icon.TYPE_DATA))
            if (!localImage) null else try {
                icon.loadDrawable(context)
            } catch (_: SecurityException) {
                null
            } catch (_: Resources.NotFoundException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        } else null
        iconView.foreground = badge?.let {
            val color = when (notificationBadgeStyle) {
                BadgeStyle.DYNAMIC -> it.color ?: context.getColor(R.color.notification_dot)
                BadgeStyle.NUMERIC -> NotificationBadges.numericSurfaceColor ?: context.getColor(R.color.notification_dot)
                else -> context.getColor(R.color.notification_dot)
            }
            val isNumeric = notificationBadgeStyle == BadgeStyle.NUMERIC
            NotificationBadgeDrawable(color, it.count,
                notificationBadgeStyle!!, NotificationBadges.size, NotificationBadges.position, folderImage ?: notificationImage,
                cornerRadius = if (isNumeric) NotificationBadges.numericCornerRadius else 100,
                outline = if (isNumeric) NotificationBadges.numericOutline else false,
                textColor = if (isNumeric) NotificationBadges.numericTextColor else null,
                accentColor = if (isNumeric) NotificationBadges.numericAccentColor else null,
                minimumTextContrast = if (isNumeric) NotificationBadges.numericMinimumTextContrast else MIN_STYLE_TEXT_CONTRAST,
                minimumTextToneDifference = if (isNumeric) NotificationBadges.numericMinimumTextToneDifference else MIN_STYLE_TEXT_TONE_DIFFERENCE,
                minimumAccentContrast = if (isNumeric) NotificationBadges.numericMinimumAccentContrast else MIN_STYLE_ACCENT_CONTRAST)
        }
    }

    /**
     * #173: sets the Home/dock label typography — the text size as a percent
     * of the layout default and the font face. Icons, cells and touch targets
     * are never affected.
     */
    fun setLabelTypography(scalePercent: Int, font: LabelFont) {
        // setTextSize(float) reads SP units; the base size was captured in px, so
        // pass it back as px or every scale above 0 blows the labels up ~2.6x.
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_PX, baseLabelTextSizePx * scalePercent / 100f)
        labelView.typeface = when (font) {
            LabelFont.NORMAL, LabelFont.MEDIUM, LabelFont.CONDENSED, LabelFont.LIGHT ->
                systemLabelTypefaces.getValue(font)
            LabelFont.INTER_MEDIUM -> ResourcesCompat.getFont(context, R.font.inter_medium)
                ?: systemLabelTypefaces.getValue(LabelFont.MEDIUM)
            LabelFont.INTER_REGULAR -> ResourcesCompat.getFont(context, R.font.inter_regular)
                ?: systemLabelTypefaces.getValue(LabelFont.NORMAL)
            LabelFont.NUNITO_REGULAR -> ResourcesCompat.getFont(context, R.font.nunito_regular)
                ?: systemLabelTypefaces.getValue(LabelFont.NORMAL)
        }
    }

    /** Test/inspection hook: whether the badge dot foreground is present. */
    internal val notificationDotShowing: Boolean
        get() = iconView.foreground != null

    /** Low-level bind for non-app content (folders). */
    fun bindContent(icon: Drawable?, label: String, description: String) {
        onPopupArtworkRebound?.invoke()
        popupLabelRestore?.invoke()
        boundAppKey = null
        bindContentValues(icon, label, description)
    }

    private fun bindContentValues(icon: Drawable?, label: String, description: String) {
        (icon as? FolderPreviewDrawable)?.applyPreferences(context)
        iconView.setImageDrawable(freshDrawable(icon))
        labelView.text = label
        contentDescription = description
        // A tile recycled from a dotted app must not keep its dot as a folder.
        notificationBadgeCount = null
        notificationBadgeStyle = null
        iconView.foreground = null
    }

    private fun freshDrawable(drawable: Drawable?): Drawable? {
        return shapedIconDrawable(drawable, IconShape.mode, IconShape.custom)
    }
}
