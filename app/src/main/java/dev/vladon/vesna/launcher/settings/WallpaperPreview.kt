package dev.vladon.vesna.launcher.settings

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.graphics.Color as AndroidColor

internal fun needsFolderWallpaperPreview(
    iconsPage: Boolean,
    mode: FolderMode,
    cardBackground: Boolean,
): Boolean = iconsPage || mode != FolderMode.IMMERSIVE || cardBackground

internal fun supportsFolderWallpaperPreview(sdk: Int, wallpaperSupported: Boolean, hasBackground: Boolean): Boolean =
    sdk >= 34 && wallpaperSupported && hasBackground

internal data class WallpaperPreviewWindowState(
    val format: Int,
    val showWallpaper: Boolean,
    val wallpaperTouches: Boolean,
)

internal interface WallpaperPreviewWindow {
    fun snapshot(): WallpaperPreviewWindowState
    fun setTransparentBackground(enabled: Boolean)
    fun setAttributes(format: Int, showWallpaper: Boolean, wallpaperTouches: Boolean)
}

internal class WallpaperPreviewSession(private val window: WallpaperPreviewWindow) : AutoCloseable {
    private val previous = window.snapshot()
    private var closed = false

    init {
        // Touch forwarding must be disabled before the wallpaper becomes a target.
        window.setAttributes(previous.format, previous.showWallpaper, false)
        window.setTransparentBackground(true)
        window.setAttributes(PixelFormat.TRANSLUCENT, true, false)
    }

    override fun close() {
        if (closed) return
        closed = true
        window.setTransparentBackground(false)
        window.setAttributes(previous.format, previous.showWallpaper, previous.wallpaperTouches)
    }
}

@RequiresApi(34)
private class AndroidWallpaperPreviewWindow(
    private val window: Window,
    private val background: ColorDrawable,
    private val ownedBackground: Boolean,
) : WallpaperPreviewWindow {
    override fun snapshot(): WallpaperPreviewWindowState {
        val attributes = window.attributes
        return WallpaperPreviewWindowState(
            attributes.format,
            attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0,
            attributes.areWallpaperTouchEventsEnabled(),
        )
    }

    override fun setTransparentBackground(enabled: Boolean) {
        if (ownedBackground) {
            background.alpha = if (enabled) 0 else 255
            window.decorView.invalidate()
        } else {
            window.setBackgroundDrawable(if (enabled) ColorDrawable(AndroidColor.TRANSPARENT) else background)
        }
    }

    override fun setAttributes(format: Int, showWallpaper: Boolean, wallpaperTouches: Boolean) {
        val attributes = window.attributes
        attributes.format = format
        attributes.flags = if (showWallpaper) {
            attributes.flags or WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
        } else {
            attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER.inv()
        }
        attributes.setWallpaperTouchEventsEnabled(wallpaperTouches)
        window.attributes = attributes
    }
}

@Composable
internal fun rememberFolderWallpaperPreview(): Boolean {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val window = remember(activity) { activity?.window }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var active by remember(window) { mutableStateOf(false) }
    DisposableEffect(context, activity, window, lifecycle) {
        if (Build.VERSION.SDK_INT >= 34 && window != null &&
            WallpaperManager.getInstance(context).isWallpaperSupported
        ) {
            val decor = window.decorView
            var session: WallpaperPreviewSession? = null
            var destroyed = lifecycle.currentState == Lifecycle.State.DESTROYED
            var observedTree: ViewTreeObserver? = null
            lateinit var preDrawListener: ViewTreeObserver.OnPreDrawListener

            fun removePreDrawListener() {
                observedTree?.let { tree ->
                    if (tree.isAlive) tree.removeOnPreDrawListener(preDrawListener)
                }
                observedTree = null
            }

            fun attachPreDrawListener() {
                if (destroyed || session != null || !decor.isAttachedToWindow) return
                val tree = decor.viewTreeObserver
                if (!tree.isAlive || observedTree === tree) return
                removePreDrawListener()
                tree.addOnPreDrawListener(preDrawListener)
                observedTree = tree
            }

            preDrawListener = ViewTreeObserver.OnPreDrawListener {
                val decorBackground = decor.background
                var terminal: Drawable? = decorBackground
                while (terminal is InsetDrawable) {
                    terminal = terminal.drawable
                }
                val owned = (activity as? SettingsActivity)?.wallpaperPreviewBackground
                val isOwned = owned != null && terminal === owned
                val background = if (isOwned) {
                    owned?.takeIf { it.alpha == 255 }
                } else {
                    decorBackground as? ColorDrawable
                }
                if (!destroyed && session == null && background != null) {
                    session = WallpaperPreviewSession(
                        AndroidWallpaperPreviewWindow(window, background, isOwned),
                    )
                    active = true
                    removePreDrawListener()
                    decor.postInvalidateOnAnimation()
                    false
                } else {
                    true
                }
            }
            val attachListener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) {
                    attachPreDrawListener()
                }

                override fun onViewDetachedFromWindow(view: View) {
                    removePreDrawListener()
                }
            }
            val lifecycleObserver = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) {
                    destroyed = true
                    removePreDrawListener()
                    session?.close()
                    active = false
                }
            }
            decor.addOnAttachStateChangeListener(attachListener)
            lifecycle.addObserver(lifecycleObserver)
            attachPreDrawListener()
            onDispose {
                destroyed = true
                lifecycle.removeObserver(lifecycleObserver)
                decor.removeOnAttachStateChangeListener(attachListener)
                removePreDrawListener()
                session?.close()
                active = false
            }
        } else {
            active = false
            onDispose { }
        }
    }
    return active
}

private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        val base = context.baseContext
        if (base === context) break
        context = base
    }
    return context as? Activity
}

internal fun wallpaperPreviewOpening(
    bounds: Rect?,
    rootPosition: Offset,
    visible: Boolean,
): Rect? = if (visible) bounds?.translate(Offset(-rootPosition.x, -rootPosition.y)) else null

internal fun DrawScope.drawWallpaperPreviewMask(color: Color, opening: Rect?) {
    if (opening == null || opening.width <= 0f || opening.height <= 0f) {
        drawRect(color)
    } else {
        clipRect(opening.left, opening.top, opening.right, opening.bottom, ClipOp.Difference) {
            drawRect(color)
        }
        // Clear pixels retained from the previously opaque window.
        drawRect(
            Color.Transparent,
            topLeft = Offset(opening.left, opening.top),
            size = Size(opening.width, opening.height),
            blendMode = BlendMode.Clear,
        )
    }
}
