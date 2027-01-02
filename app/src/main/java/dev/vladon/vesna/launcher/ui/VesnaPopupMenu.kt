package dev.vladon.vesna.launcher.ui

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runInterruptible
import android.os.UserManager
import android.widget.ImageView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.paletteColors
import dev.vladon.vesna.launcher.settings.popupSurfaceColor
import dev.vladon.vesna.launcher.settings.popupSurface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Layout
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.CheckedTextView
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_TONE_DIFFERENCE
import dev.vladon.vesna.launcher.settings.PopupMenuAppearance
import dev.vladon.vesna.launcher.settings.PopupMenuPreferences
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Use the visible icon rather than its larger label and touch cell for popup placement. */
internal fun View.popupArtworkAnchor(): View =
    findViewById<View>(R.id.app_icon)?.takeIf { it.isShown && it.width > 0 && it.height > 0 } ?: this

internal suspend fun snapshotPopupArtwork(drawable: Drawable?): Bitmap? {
    if (drawable == null) return null
    fun draw(source: Drawable, canvas: Canvas) {
        val oldBounds = Rect(source.bounds)
        if (oldBounds.isEmpty) source.setBounds(0, 0, source.intrinsicWidth.coerceAtLeast(1), source.intrinsicHeight.coerceAtLeast(1))
        val bounds = Rect(source.bounds)
        try {
            canvas.scale(64f / bounds.width(), 64f / bounds.height())
            canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            source.draw(canvas)
        } finally {
            if (oldBounds.isEmpty) source.bounds = oldBounds
        }
    }
    fun unavailable(error: RuntimeException) =
        error is SecurityException || error is Resources.NotFoundException ||
            ((error is IllegalArgumentException || error is IllegalStateException) &&
                error.message?.contains("recycled", ignoreCase = true) == true)
    fun unsupportedHardware(error: RuntimeException) =
        (error is IllegalArgumentException || error is IllegalStateException) &&
            error.message?.contains("hardware", ignoreCase = true) == true
    val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    try {
        draw(drawable, Canvas(bitmap))
        return bitmap
    } catch (error: RuntimeException) {
        bitmap.recycle()
        if (unavailable(error)) return null
        if (!unsupportedHardware(error)) throw error
    }
    val independentDrawable = try {
        val constantState = drawable.constantState ?: return null
        val copy = constantState.newDrawable().mutate()
        if (copy === drawable) return null
        copy.bounds = Rect(drawable.bounds)
        copy.state = drawable.state.copyOf()
        copy.level = drawable.level
        copy.alpha = drawable.alpha
        copy.layoutDirection = drawable.layoutDirection
        copy.setVisible(drawable.isVisible, false)
        copy
    } catch (_: SecurityException) {
        return null
    } catch (_: Resources.NotFoundException) {
        return null
    }
    val pixels = withContext(Dispatchers.IO) {
        val thread = HandlerThread("popup-artwork-readback").apply { start() }
        try {
            val reader = try { ImageReader.newInstance(64, 64, PixelFormat.RGBA_8888, 1) } catch (_: IllegalArgumentException) { return@withContext null } catch (_: IllegalStateException) { return@withContext null } catch (_: UnsupportedOperationException) { return@withContext null }
            reader.use { reader ->
                val ready = CountDownLatch(1)
                reader.setOnImageAvailableListener({ ready.countDown() }, Handler(thread.looper))
                val surface = reader.surface
                val canvas = try { surface.lockHardwareCanvas() } catch (_: IllegalStateException) { return@withContext null } catch (_: UnsupportedOperationException) { return@withContext null }
                try {
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    draw(independentDrawable, canvas)
                } catch (error: RuntimeException) {
                    if (unavailable(error) || unsupportedHardware(error)) return@withContext null
                    throw error
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                if (!runInterruptible { ready.await(3, TimeUnit.SECONDS) }) return@withContext null
                val image = reader.acquireNextImage() ?: return@withContext null
                image.use {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val start = buffer.position()
                    IntArray(64 * 64) { index ->
                        val offset = start + (index / 64) * plane.rowStride + (index % 64) * plane.pixelStride
                        val alpha = buffer.get(offset + 3).toInt() and 0xff
                        if (alpha == 0) Color.TRANSPARENT else {
                            fun component(channel: Int) =
                                (((buffer.get(offset + channel).toInt() and 0xff) * 255 + alpha / 2) / alpha).coerceAtMost(255)
                            Color.argb(alpha, component(0), component(1), component(2))
                        }
                    }
                }
            }
        } finally {
            thread.quitSafely()
        }
    } ?: return null
    return Bitmap.createBitmap(pixels, 64, 64, Bitmap.Config.ARGB_8888)
}

internal fun popupArtworkAvailable(context: Context, key: AppKey): Boolean {
    return try {
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return false
        val users = context.getSystemService(UserManager::class.java) ?: return false
        val launcher = context.getSystemService(LauncherApps::class.java) ?: return false
        val profile = users.getUserForSerialNumber(key.userSerial) ?: return false
        !keyguard.isDeviceLocked && profile in users.userProfiles && profile in launcher.profiles &&
            users.isUserUnlocked(profile) && !users.isQuietModeEnabled(profile)
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    }
}

/** An anchored, scrollable menu whose rows grow to fit localized action labels. */
internal class VesnaPopupMenu(
    private val anchor: View,
    private val appMenu: Boolean = false,
    private val iconPalette: Boolean = appMenu,
    private var paletteTarget: LauncherApp? = null,
    private val artworkCurrent: () -> Boolean = { true },
    private val feedColors: FeedColors? = null,
    private val showDividers: Boolean = true,
) {
    private data class Row(
        val label: CharSequence,
        val description: CharSequence?,
        val checked: Boolean?,
        val icon: Drawable?,
        @DrawableRes val iconResource: Int,
        @DrawableRes val endIcon: Int,
        val shortcut: Boolean,
        val reverseWithAnchor: Boolean,
        val onDrag: ((View) -> Boolean)?,
        val onAlternate: (() -> Unit)?,
        val onClick: () -> Unit,
    )

    private data class IconAction(
        val label: CharSequence,
        @DrawableRes val icon: Int,
        val onClick: () -> Unit,
    )

    private val rows = ArrayList<Row>()
    private val iconActions = ArrayList<IconAction>()
    internal var containsNotificationContent: Boolean = false
    internal var appActionState: PopupAppMenuState? = null
    private val context = ContextThemeWrapper(anchor.context, R.style.ThemeOverlay_Vesna_PopupMenu)
    private var surfaceColor = 0
    private var foregroundColor = 0
    private var stripColor = 0
    private var stripForegroundColor = 0
    private var dividerColor = 0
    private var tintCheckMark = false
    private var appearance = PopupMenuAppearance()
    private var previewMode = false
    private val popup = PopupWindow(context)
    @androidx.annotation.VisibleForTesting internal val popupForTesting: PopupWindow get() = popup
    private val paletteScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var paletteJob: Job? = null
    private var finishPopup: (() -> Unit)? = null
    private var updatePopupColors: ((SurfaceStyle, () -> Boolean) -> Unit)? = null
    private val anchorListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = dismiss()
    }

    fun add(@StringRes label: Int, @DrawableRes icon: Int = 0, reverseWithAnchor: Boolean = false, onClick: () -> Unit) =
        rows.add(Row(context.getText(label), null, null, null, icon, 0, false, reverseWithAnchor, null, null, onClick))

    fun add(
        label: CharSequence,
        description: CharSequence? = null,
        checked: Boolean? = null,
        icon: Drawable? = null,
        @DrawableRes endIcon: Int = 0,
        shortcut: Boolean = false,
        onDrag: ((View) -> Boolean)? = null,
        onAlternate: (() -> Unit)? = null,
        onClick: () -> Unit,
    ) {
        rows.add(Row(label, description, checked, icon, 0, endIcon, shortcut, false, onDrag, onAlternate, onClick))
    }

    fun addIconAction(@StringRes label: Int, @DrawableRes icon: Int, onClick: () -> Unit) {
        iconActions.add(IconAction(context.getText(label), icon, onClick))
    }

    fun show(onDismiss: () -> Unit) {
        val frame = Rect()
        anchor.getWindowVisibleDisplayFrame(frame)
        if (!anchor.isShown || !anchor.isAttachedToWindow || frame.isEmpty ||
            (rows.isEmpty() && iconActions.isEmpty())
        ) {
            onDismiss()
            return
        }
        val style = SurfaceStylePreferences(context).get(StyleSurface.POPUP)
        val tile = anchor as? AppIconView
        val anchorKey = tile?.popupBoundAppKey
        val key = paletteTarget?.key ?: anchorKey
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
        var receiver: BroadcastReceiver? = null
        var packageReceiver: BroadcastReceiver? = null
        var artworkTree: ViewTreeObserver? = null
        var artworkObserver: ViewTreeObserver.OnPreDrawListener? = null
        val lifecycle = anchor.findViewTreeLifecycleOwner()?.lifecycle
        var lifecycleObserver: LifecycleEventObserver? = null
        val rebound: () -> Unit = { dismiss() }
        var finished = false
        fun finish() {
            if (finished) return
            finished = true
            paletteTarget = null
            paletteJob?.cancel()
            paletteJob = null
            paletteScope.cancel()
            anchor.removeOnAttachStateChangeListener(anchorListener)
            listener?.let { preferences.unregisterOnSharedPreferenceChangeListener(it) }
            receiver?.let { context.unregisterReceiver(it) }
            packageReceiver?.let { context.unregisterReceiver(it) }
            artworkTree?.let { tree ->
                artworkObserver?.let { observer ->
                    if (tree.isAlive) tree.removeOnPreDrawListener(observer)
                }
            }
            tile?.let { if (it.onPopupArtworkRebound === rebound) it.onPopupArtworkRebound = null }
            lifecycleObserver?.let { lifecycle?.removeObserver(it) }
            finishPopup = null
            surfaceColor = 0
            foregroundColor = 0
            stripColor = 0
            stripForegroundColor = 0
            dividerColor = 0
            updatePopupColors = null
            popup.setTouchInterceptor(null)
            popup.contentView = null
            onDismiss()
        }
        finishPopup = ::finish
        anchor.addOnAttachStateChangeListener(anchorListener)
        val position = style.popupIconPaletteIndex
        if (position != null && tile != null && iconPalette) tile.onPopupArtworkRebound = rebound
        listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed.startsWith("style_popup_") ||
                (feedColors != null && changed.startsWith("style_feed_") && !changed.startsWith("style_feed_search_"))
            ) dismiss()
        }.also { preferences.registerOnSharedPreferenceChangeListener(it) }
        if (position == null) {
            showResolved(style, ::finish)
            return
        }
        if (!iconPalette || tile == null || anchorKey == null) {
            showResolved(style.copy(surface = style.popupSurface(null)), ::finish)
            return
        }
        lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) dismiss()
        }.also { lifecycle?.addObserver(it) }
        if (lifecycle != null && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            finish()
            return
        }
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { dismiss() }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_USER_UNLOCKED)
            addAction("android.intent.action.PROFILE_INACCESSIBLE")
            addAction("android.intent.action.PROFILE_ACCESSIBLE")
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        packageReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { dismiss() }
        }
        val packageFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_DATA_CLEARED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, packageReceiver, packageFilter, ContextCompat.RECEIVER_EXPORTED)
        if (iconPalette && !artworkCurrent()) {
            finish()
            return
        }
        val drawable = if (iconPalette && anchorKey != null && key != null && key.userSerial == anchorKey.userSerial && popupArtworkAvailable(context, key)) {
            if (paletteTarget != null) paletteTarget?.icon else tile?.findViewById<ImageView>(R.id.app_icon)?.drawable
        } else null
        val iconView = tile?.findViewById<ImageView>(R.id.app_icon)
        val anchorDrawable = iconView?.drawable
        if (iconPalette && tile != null) {
            val tree = anchor.viewTreeObserver
            val observer = ViewTreeObserver.OnPreDrawListener {
                if (!artworkCurrent() || tile.popupBoundAppKey != anchorKey ||
                    (paletteTarget == null && iconView?.drawable !== anchorDrawable)
                ) dismiss()
                true
            }
            artworkTree = tree
            artworkObserver = observer
            tree.addOnPreDrawListener(observer)
        }
        if (drawable == null) {
            receiver?.let { context.unregisterReceiver(it) }
            receiver = null
            packageReceiver?.let { context.unregisterReceiver(it) }
            packageReceiver = null
            showResolved(style.copy(surface = style.popupSurface(null)), ::finish)
            return
        }
        showResolved(style.copy(surface = style.popupSurface(null)), ::finish)
        if (!popup.isShowing) return
        paletteJob = paletteScope.launch {
            try {
                val bitmap = snapshotPopupArtwork(drawable)
                val color = if (bitmap == null) null else try {
                    withContext(Dispatchers.Default) {
                        IconPopupPalette.seedFromBitmap(bitmap)?.let { IconPopupPalette.colorFromSeed(it, position) }
                    }
                } finally {
                    bitmap.recycle()
                }
                fun current(): Boolean =
                    anchor.isAttachedToWindow && anchor.isShown && tile?.popupBoundAppKey == anchorKey &&
                        (lifecycle == null || lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) &&
                        artworkCurrent() && (paletteTarget != null || iconView?.drawable === drawable) &&
                        key != null && popupArtworkAvailable(context, key) &&
                        SurfaceStylePreferences(context).get(StyleSurface.POPUP) == style
                if (!current()) {
                    dismiss()
                } else if (color != null) {
                    updatePopupColors?.invoke(style.copy(surface = style.popupSurface(color)), ::current)
                }
            } finally {
                if (!popup.isShowing) finish()
            }
        }
    }

    private fun showResolved(style: SurfaceStyle, onDismiss: () -> Unit) {
        val frame = Rect()
        anchor.getWindowVisibleDisplayFrame(frame)
        if (!anchor.isShown || !anchor.isAttachedToWindow || frame.isEmpty ||
            (rows.isEmpty() && iconActions.isEmpty())
        ) {
            onDismiss()
            return
        }

        appearance = if (appMenu) PopupMenuPreferences(context).get() else PopupMenuAppearance()
        applyColors(style)

        val margin = dp(8)
        val arrowHeight = if (feedColors != null) 0 else dp(8)
        val stripHeight = if (iconActions.isEmpty()) 0 else dp(56)
        val (width, rowHeight) = measureMenu((frame.width() - margin * 2).coerceAtLeast(1), frame.height())
        val desiredHeight = stripHeight + rowHeight + arrowHeight
        val location = IntArray(2)
        val artwork = anchor.popupArtworkAnchor()
        artwork.getLocationOnScreen(location)
        val centerX = location[0] + artwork.width / 2
        val aboveHeight = location[1] - frame.top - margin
        val belowTop = location[1] + artwork.height + margin
        val belowHeight = frame.bottom - belowTop
        val above = aboveHeight >= desiredHeight || (belowHeight < desiredHeight && aboveHeight >= belowHeight)
        val availableHeight = if (feedColors != null && !above) frame.bottom - margin - location[1]
            else if (above) aboveHeight else belowHeight
        val height = desiredHeight.coerceAtMost(availableHeight)
        if (height <= arrowHeight) {
            onDismiss()
            return
        }
        val idealLeft = if (centerX <= frame.centerX()) centerX - dp(26) else centerX + dp(26) - width
        val left = if (feedColors != null) {
            if (anchor.layoutDirection == View.LAYOUT_DIRECTION_RTL) frame.left + margin else frame.right - margin - width
        } else idealLeft.coerceIn(frame.left + margin, (frame.right - margin - width).coerceAtLeast(frame.left + margin))
        val top = if (feedColors != null && !above) location[1] else if (above) location[1] - margin - height else belowTop
        val appIcon = (anchor as? AppIconView).takeIf { appMenu && !above }
        var restoreLabel: (() -> Unit)? = null

        val order = if (above && iconActions.isEmpty() && rows.any { it.reverseWithAnchor }) {
            val reversed = rows.asReversed().filter { it.reverseWithAnchor }.iterator()
            rows.map { if (it.reverseWithAnchor) reversed.next() else it }
        } else rows
        var card = createCard(order, stripHeight)
        val panel = MenuPanel(above, centerX - left, arrowHeight, width).apply {
            addView(card, FrameLayout.LayoutParams(MATCH_PARENT, height - arrowHeight).apply {
                topMargin = if (above) 0 else arrowHeight
            })
            layoutDirection = anchor.layoutDirection
        }
        if (style.popupIconPaletteIndex != null && iconPalette) {
            var touching = false
            var keyboard = false
            var waiting: Pair<SurfaceStyle, () -> Boolean>? = null
            fun applyUpdate(value: SurfaceStyle, current: () -> Boolean) {
                if (!popup.isShowing) return
                if (!current()) { dismiss(); return }
                val oldList = card.getChildAt(if (iconActions.isEmpty()) 0 else 1) as? ListView
                val first = oldList?.firstVisiblePosition ?: 0
                val top = oldList?.getChildAt(0)?.top ?: 0
                val selected = oldList?.selectedItemPosition ?: -1
                val hadFocus = oldList?.hasFocus() == true
                applyColors(value)
                val next = createCard(order, stripHeight)
                panel.removeView(card)
                panel.addView(next, FrameLayout.LayoutParams(MATCH_PARENT, height - arrowHeight).apply {
                    topMargin = if (above) 0 else arrowHeight
                })
                card = next
                val newList = card.getChildAt(if (iconActions.isEmpty()) 0 else 1) as? ListView
                newList?.setSelectionFromTop(first, top)
                if (hadFocus) {
                    newList?.requestFocus()
                    if (selected >= 0) newList?.setSelection(selected)
                }
                panel.updateArrowColor()
            }
            fun flushUpdate() {
                panel.post {
                    if (!touching && !keyboard && popup.isShowing) {
                        val pending = waiting
                        waiting = null
                        if (pending != null) applyUpdate(pending.first, pending.second)
                    }
                }
            }
            updatePopupColors = { value, current ->
                if (touching || keyboard) waiting = value to current else applyUpdate(value, current)
            }
            popup.setTouchInterceptor { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> touching = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { touching = false; flushUpdate() }
                }
                false
            }
            panel.onKeyboardInteraction = { active -> keyboard = active; if (!active) flushUpdate() }
        }
        var parent: View? = anchor
        while (parent != null && parent !is DialogWindowProvider) parent = parent.parent as? View
        val dialogAttributes = (parent as? DialogWindowProvider)?.window?.attributes
        // Floating dialogs must not clip the popup to their frame; geometry is already constrained to the visible display frame.
        popup.isClippingEnabled = dialogAttributes == null ||
            (dialogAttributes.width == MATCH_PARENT && dialogAttributes.height == MATCH_PARENT)
        popup.contentView = panel
        popup.width = width
        popup.height = height
        popup.isFocusable = true
        popup.isOutsideTouchable = true
        popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        if (appMenu && appearance.cardBackground) {
            // Keep the pointer's transparent gutter out of the card shadow.
            val radius = dp(appearance.cornerRadiusDp).toFloat()
            popup.elevation = dp(3).toFloat()
            popup.setBackgroundDrawable(object : ColorDrawable(Color.TRANSPARENT) {
                override fun getOutline(outline: android.graphics.Outline) {
                    val topInset = if (above) 0 else arrowHeight
                    outline.setRoundRect(0, topInset, width, topInset + height - arrowHeight, radius)
                    outline.alpha = 1f
                }
            })
        } else {
            popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        var finished = false
        fun finish() {
            if (finished) return
            finished = true
            restoreLabel?.invoke()
            restoreLabel = null
            anchor.removeOnAttachStateChangeListener(anchorListener)
            onDismiss()
        }
        popup.setOnDismissListener { finish() }
        anchor.addOnAttachStateChangeListener(anchorListener)
        anchor.getLocationOnScreen(location)
        // Framework offsets are relative to the bottom-left of the actual anchor.
        var showReturned = false
        try {
            popup.showAsDropDown(anchor, left - location[0], top - location[1] - anchor.height, Gravity.LEFT)
            showReturned = true
            if (popup.isShowing && appIcon != null) {
                restoreLabel = appIcon.hideLabelForPopup(panel.visibleRegion(left, top, height))
            }
        } finally {
            if (!showReturned || !popup.isShowing) finish()
        }
    }

    fun dismiss() {
        if (popup.isShowing) popup.dismiss() else finishPopup?.invoke()
    }

    private fun applyColors(style: SurfaceStyle, paletteOverride: LauncherPalette? = null, darkOverride: Boolean? = null) {
        if (feedColors != null) {
            surfaceColor = style.surface ?: ColorUtils.blendARGB(feedColors.canvas, feedColors.card, 0.5f)
            foregroundColor = style.readableText(style.text ?: feedColors.text(Color.WHITE, surfaceColor), surfaceColor)
            stripColor = surfaceColor
            stripForegroundColor = foregroundColor
            dividerColor = feedColors.accent(surfaceColor)
            tintCheckMark = true
            return
        }
        val preferences = AppearancePreferences(context)
        val palette = paletteOverride ?: preferences.palette
        val dark = darkOverride ?: preferences.resolveTheme().isDark(
            (context.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        )
        val scheme = if (!palette.isLegacy && (style.surface == null || style.text == null))
            context.paletteColors(palette).scheme(dark) else null
        surfaceColor = popupSurfaceColor(context, style, dark, palette) {
            scheme?.surfaceContainerHigh?.toArgb() ?: context.getColor(R.color.vesna_popup_surface)
        }
        val requested = style.text ?: scheme?.onSurface?.toArgb() ?: context.getColor(R.color.vesna_popup_foreground)
        foregroundColor = style.readableText(requested, surfaceColor)
        stripColor = if (style.surface == null) scheme?.surfaceContainerHighest?.toArgb()
            ?: context.getColor(R.color.vesna_popup_action_strip)
            else ColorUtils.blendARGB(surfaceColor, foregroundColor, 0.09f)
        stripForegroundColor = style.readableText(requested, stripColor)
        val customColors = style.surface != null || style.text != null || !palette.isLegacy
        tintCheckMark = customColors || style.minimumTextContrast > MIN_STYLE_TEXT_CONTRAST ||
            style.minimumTextToneDifference > MIN_STYLE_TEXT_TONE_DIFFERENCE
        dividerColor = if (customColors) ColorUtils.blendARGB(surfaceColor, foregroundColor, 0.30f)
            else context.getColor(R.color.vesna_popup_divider)
    }

    private fun roundedBackground(color: Int, radii: FloatArray, border: Boolean = false) = GradientDrawable().apply {
        setColor(color)
        if (radii.all { it == radii[0] }) cornerRadius = radii[0] else cornerRadii = radii
        if (border) setStroke(dp(1).coerceAtLeast(1), dividerColor)
    }

    private fun radii(top: Boolean = true, bottom: Boolean = true): FloatArray {
        val radius = dp(appearance.cornerRadiusDp).toFloat()
        return floatArrayOf(
            if (top) radius else 0f, if (top) radius else 0f,
            if (top) radius else 0f, if (top) radius else 0f,
            if (bottom) radius else 0f, if (bottom) radius else 0f,
            if (bottom) radius else 0f, if (bottom) radius else 0f,
        )
    }

    private fun createCard(order: List<Row>, stripHeight: Int, preview: Boolean = false) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        if (!appMenu) {
            if (feedColors != null) {
                background = GradientDrawable().apply {
                    setColor(surfaceColor)
                    cornerRadius = dp(8).toFloat()
                    setStroke(dp(2), dividerColor)
                }
            } else {
                setBackgroundResource(R.drawable.vesna_popup_menu_background)
                backgroundTintList = ColorStateList.valueOf(surfaceColor)
            }
            clipToOutline = true
        } else if (appearance.cardBackground) {
            background = roundedBackground(surfaceColor, radii())
            clipToOutline = true
        }
        if (iconActions.isNotEmpty()) {
            val strip = createActionStrip()
            val stripView = if (appMenu) HorizontalScrollView(context).apply {
                isFillViewport = true
                isHorizontalScrollBarEnabled = false
                isFocusable = false
                background = if (appearance.cardBackground) ColorDrawable(stripColor) else roundedBackground(stripColor, radii())
                clipToOutline = !appearance.cardBackground
                addView(strip, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            } else strip
            addView(stripView, LinearLayout.LayoutParams(MATCH_PARENT, stripHeight))
        }
        if (order.isNotEmpty()) {
            if (preview) {
                val column = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    order.forEachIndexed { index, row ->
                        addView(RowView(row.checked != null).apply { bind(row, index, order) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                    }
                }
                addView(column, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            } else {
                val list = ListView(context).apply {
                    divider = null
                    dividerHeight = 0
                    if (appMenu && (!appearance.cardBackground || appearance.groupShortcuts)) setDrawSelectorOnTop(true)
                    adapter = RowAdapter(order)
                    setOnItemClickListener { _, _, position, _ -> activate(order[position].onClick) }
                    setOnKeyListener { _, keyCode, event ->
                        if (keyCode == KeyEvent.KEYCODE_MENU || (keyCode == KeyEvent.KEYCODE_F10 && event.isShiftPressed)) {
                            val alternate = order.getOrNull(selectedItemPosition)?.onAlternate
                            if (alternate != null && (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP)) {
                                if (event.action == KeyEvent.ACTION_UP) activate(alternate)
                                true
                            } else false
                        } else false
                    }
                }
                addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            }
        }
    }

    internal fun preview(
        value: PopupMenuAppearance,
        iconColor: Int? = null,
        previewStyle: SurfaceStyle? = null,
        palette: LauncherPalette? = null,
        dark: Boolean? = null
    ): View {
        previewMode = true
        appearance = value
        val style = previewStyle ?: SurfaceStylePreferences(context).get(StyleSurface.POPUP)
        applyColors(style.copy(surface = style.popupSurface(iconColor)), palette, dark)
        addIconAction(R.string.icon_swipe_edit, R.drawable.ic_folder_edit) {}
        addIconAction(R.string.menu_app_info, R.drawable.ic_popup_info) {}
        addIconAction(R.string.home_edit_widgets, R.drawable.ic_home_edit_widgets) {}
        addIconAction(R.string.menu_remove, R.drawable.ic_popup_remove) {}
        val placeholderColor = ColorUtils.blendARGB(surfaceColor, foregroundColor, 0.10f)
        repeat(3) {
            add("", icon = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(placeholderColor) }, shortcut = true) {}
        }
        add("", icon = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(placeholderColor) }) {}
        return createCard(rows, dp(56), preview = true).apply {
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }

    private fun activate(onClick: () -> Unit) {
        dismiss()
        onClick()
    }

    private fun createActionStrip() = LinearLayout(context).apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(4), 0, dp(4), 0)
        if (!appMenu) setBackgroundColor(stripColor)
        for ((index, action) in iconActions.asReversed().withIndex()) {
            val button = ImageButton(context, null, android.R.attr.borderlessButtonStyle).apply {
                setImageDrawable(menuIcon(action.icon, stripForegroundColor))
                contentDescription = action.label
                tooltipText = if (previewMode) null else action.label
                isClickable = !previewMode
                isFocusable = !previewMode
                if (!previewMode) setOnClickListener { activate(action.onClick) }
            }
            addView(button, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                if (index != 0) marginStart = dp(5)
            })
        }
    }

    private fun measureMenu(availableWidth: Int, heightLimit: Int): Pair<Int, Int> {
        var width = maxOf(dp(if (feedColors != null) 120 else 216), dp(8 + iconActions.size * 53)).coerceAtMost(availableWidth)
        if (rows.isEmpty()) return width to 0
        val normal = RowView(checkable = false)
        val checkable = if (rows.any { it.checked != null }) RowView(checkable = true) else normal
        for ((index, row) in rows.withIndex()) {
            if (width >= availableWidth) break
            val view = if (row.checked == null) normal else checkable
            view.bind(row, index, rows, divided = false)
            width = maxOf(width, view.desiredWidth()).coerceAtMost(availableWidth)
        }
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        var height = 0
        for ((index, row) in rows.withIndex()) {
            val view = if (row.checked == null) normal else checkable
            view.bind(row, index, rows, divided = false)
            view.measure(widthSpec, View.MeasureSpec.UNSPECIFIED)
            height += view.measuredHeight
            if (height >= heightLimit) return width to heightLimit
        }
        return width to height
    }

    private fun createLabel(checkable: Boolean): TextView {
        val text = if (checkable) {
            CheckedTextView(context).apply {
                val indicator = TypedValue()
                context.theme.resolveAttribute(android.R.attr.listChoiceIndicatorSingle, indicator, true)
                setCheckMarkDrawable(indicator.resourceId)
                if (tintCheckMark) {
                    checkMarkTintList = ColorStateList.valueOf(foregroundColor)
                }
            }
        } else if (previewMode) {
            object : TextView(context) {
                private val skeleton = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ColorUtils.blendARGB(surfaceColor, foregroundColor, 0.10f)
                }
                override fun onDraw(canvas: Canvas) {
                    super.onDraw(canvas)
                    val available = (width - compoundPaddingLeft - compoundPaddingRight).coerceAtLeast(0)
                    val barWidth = dp(120).coerceAtMost(available)
                    if (barWidth == 0) return
                    val left = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                        width - compoundPaddingRight - barWidth
                    } else {
                        compoundPaddingLeft
                    }.toFloat()
                    val center = height / 2f
                    val radius = dp(7).toFloat()
                    canvas.drawRoundRect(left, center - radius, left + barWidth, center + radius, radius, radius, skeleton)
                }
            }
        } else {
            TextView(context)
        }
        return text.apply {
            setTextAppearance(R.style.TextAppearance_Vesna_PopupMenu)
            setTextColor(foregroundColor)
            layoutDirection = anchor.layoutDirection
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minHeight = dp(56)
            compoundDrawablePadding = dp(12)
        }
    }

    private fun menuIcon(@DrawableRes id: Int, color: Int = foregroundColor): Drawable? =
        if (id == 0) null else context.getDrawable(id)?.mutate()?.apply { setTint(color) }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()

    private inner class MenuPanel(
        private val above: Boolean,
        arrowOffset: Int,
        private val arrowHeight: Int,
        private val panelWidth: Int,
    ) : FrameLayout(context) {
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (!above && iconActions.isNotEmpty()) stripColor else surfaceColor
        }
        var onKeyboardInteraction: ((Boolean) -> Unit)? = null

        fun updateArrowColor() {
            arrowPaint.color = if (!above && iconActions.isNotEmpty()) stripColor else surfaceColor
            invalidate()
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN) onKeyboardInteraction?.invoke(true)
            val result = super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP) onKeyboardInteraction?.invoke(false)
            return result
        }

        private val inset = dp(14).coerceAtMost(panelWidth / 2)
        private val center = arrowOffset.coerceIn(inset, panelWidth - inset).toFloat()
        private val halfWidth = dp(6).toFloat()
        private val arrow = Path()

        private fun makeArrow(panelHeight: Int) {
            val base = (if (above) panelHeight - arrowHeight - 1 else arrowHeight + 1).toFloat()
            val tip = if (above) panelHeight.toFloat() else 0f
            arrow.rewind()
            arrow.moveTo(center - halfWidth, base)
            val shoulder = if (above) tip - dp(2) else tip + dp(2)
            arrow.lineTo(center - dp(2), shoulder)
            arrow.quadTo(center, tip, center + dp(2), shoulder)
            arrow.lineTo(center + halfWidth, base)
            arrow.close()
        }

        fun visibleRegion(left: Int, top: Int, panelHeight: Int): Region {
            makeArrow(panelHeight)
            val path = Path(arrow).apply { offset(left.toFloat(), top.toFloat()) }
            val region = Region()
            region.setPath(path, Region(Rect(left, top, left + panelWidth, top + panelHeight)))
            region.union(Rect(left, top + arrowHeight, left + panelWidth, top + panelHeight))
            return region
        }

        override fun dispatchDraw(canvas: Canvas) {
            if (arrowHeight > 0) {
                makeArrow(height)
                canvas.drawPath(arrow, arrowPaint)
            }
            super.dispatchDraw(canvas)
        }
    }

    private inner class RowView(checkable: Boolean) : FrameLayout(context) {
        private val label = createLabel(checkable)
        private val divider = View(context).apply {
            setBackgroundColor(dividerColor)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val content = object : FrameLayout(context) {
            var corners: FloatArray? = null
            private val clip = Path()
            private val bounds = RectF()
            override fun dispatchDraw(canvas: Canvas) {
                val current = corners
                if (current == null) { super.dispatchDraw(canvas); return }
                clip.rewind()
                bounds.set(0f, 0f, width.toFloat(), height.toFloat())
                clip.addRoundRect(bounds, current, Path.Direction.CW)
                val save = canvas.save()
                canvas.clipPath(clip)
                super.dispatchDraw(canvas)
                canvas.restoreToCount(save)
            }
        }
        private lateinit var boundRow: Row
        private var pointerDown = false

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> pointerDown = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pointerDown = false
            }
            return super.dispatchTouchEvent(event)
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            label.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            if (!previewMode) setOnClickListener { activate(boundRow.onClick) }
            isFocusable = false
            content.addView(label, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            content.addView(divider, LayoutParams(MATCH_PARENT, 1, Gravity.BOTTOM))
            addView(content, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            layoutParams = AbsListView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }

        fun bind(row: Row, position: Int, order: List<Row>, divided: Boolean = position < order.lastIndex) {
            boundRow = row
            if (row.onDrag != null || row.onAlternate != null) {
                setOnLongClickListener {
                    if (pointerDown) {
                        row.onDrag?.invoke(this) == true
                    } else {
                        val alternate = row.onAlternate
                        if (alternate != null) {
                            activate(alternate)
                            true
                        } else false
                    }
                }
            } else {
                setOnLongClickListener(null)
                isLongClickable = false
            }
            label.text = row.label
            contentDescription = row.description
            val shortcut = row.shortcut || row.endIcon != 0
            val iconSize = dp(if (shortcut) 32 else 24)
            val leading = (menuIcon(row.iconResource) ?: row.icon?.let {
                it.constantState?.newDrawable(context.resources)?.mutate() ?: it
            })?.apply { setBounds(0, 0, iconSize, iconSize) }
            val trailing = menuIcon(row.endIcon)?.apply { setBounds(0, 0, dp(20), dp(20)) }
            label.setPaddingRelative(dp(if (shortcut) 10 else 16), dp(8), dp(16), dp(8))
            label.setCompoundDrawablesRelative(leading, null, trailing, null)
            if (label is CheckedTextView) label.isChecked = row.checked == true
            val previousShortcut = position > 0 && order[position - 1].shortcut
            val nextShortcut = position < order.lastIndex && order[position + 1].shortcut
            val grouped = appMenu && appearance.groupShortcuts && row.shortcut
            val separate = appMenu && !appearance.cardBackground
            val gap = separate && (position > 0 || iconActions.isNotEmpty()) && !(grouped && previousShortcut)
            setPadding(0, if (gap) dp(4) else 0, 0, 0)
            val corners = if (separate || grouped) radii(!grouped || !previousShortcut, !grouped || !nextShortcut) else null
            content.corners = corners
            content.background = if (corners != null) roundedBackground(surfaceColor, corners, border = grouped && appearance.cardBackground) else null
            val showDivider = showDividers && divided && (!separate || (grouped && nextShortcut))
            divider.visibility = if (showDivider) VISIBLE else GONE
            if (showDivider) divider.layoutParams = (divider.layoutParams as LayoutParams).apply {
                marginStart = if (grouped && nextShortcut) 0 else if (leading == null) dp(16) else dp(42)
            }
        }

        fun desiredWidth(): Int =
            ceil(Layout.getDesiredWidth(label.text, label.paint)).toInt() +
                label.compoundPaddingLeft + label.compoundPaddingRight

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
            val alternate = boundRow.onAlternate
            if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK && alternate != null) {
                activate(alternate)
                return true
            }
            return super.performAccessibilityAction(action, arguments)
        }

        @Suppress("DEPRECATION") // The boolean setter is available on every supported Android version.
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.text = label.text
            if (boundRow.onAlternate != null) {
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getText(R.string.shortcut_options)
                ))
            }
            if (label is CheckedTextView) {
                info.className = CheckedTextView::class.java.name
                info.isCheckable = true
                info.isChecked = label.isChecked
            }
        }
    }

    private inner class RowAdapter(private val order: List<Row>) : BaseAdapter() {
        override fun getCount() = order.size
        override fun getItem(position: Int) = order[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (getItem(position).checked == null) 0 else 1

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = getItem(position)
            return ((convertView as? RowView) ?: RowView(checkable = row.checked != null)).apply {
                bind(row, position, order)
            }
        }
    }
}
